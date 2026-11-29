package com.connected.palm.data

import com.connected.palm.BuildConfig
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URI
import java.net.URISyntaxException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException

// One GraphQL call to the sync API in infra/appsync/template.yaml (AWS AppSync, API-key auth). Every
// failure of the call as a whole comes out as a [SyncUnavailableException] (try again later) or a
// [SyncBlockedException] (a person has to act); failures of single fields are returned to the caller.
// The key only ever goes into the x-api-key header: it is never put in a message, and nothing logs.

/** One entry of a reply's `errors`. [field] is the root field (alias) it belongs to. */
data class GraphQlError(val field: String, val type: String, val message: String)

class GraphQlReply(val data: JSONObject?, private val errors: List<GraphQlError>) {
    fun errorsFor(field: String): List<GraphQlError> = errors.filter { it.field == field }
}

class AppSyncClient(private val url: String, private val apiKey: String) {

    /** Blocking (network). A returned reply may still hold errors for some of its fields. */
    @Throws(IOException::class)
    fun request(query: String, variables: JSONObject): GraphQlReply {
        var connection: HttpURLConnection? = null
        try {
            val body = JSONObject().put("query", query).put("variables", variables)
            val c = open()
            connection = c
            c.connectTimeout = CONNECT_TIMEOUT_MS
            c.readTimeout = READ_TIMEOUT_MS
            c.useCaches = false
            c.instanceFollowRedirects = false // the key must never follow a redirect
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("x-api-key", apiKey)
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.setRequestProperty("Accept", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = c.responseCode
            if (status !in 200..299) throw httpFailure(status, c.getHeaderField("Retry-After"))
            return parse(JSONObject(c.inputStream.use(::readCapped)))
        } catch (e: SyncUnavailableException) {
            throw e
        } catch (e: SyncBlockedException) {
            throw e
        } catch (e: JSONException) {
            throw SyncUnavailableException("The cloud service sent an unreadable reply")
        } catch (e: SSLException) {
            throw SyncUnavailableException("Couldn't make a secure connection to the cloud service (check the address and the phone's date)")
        } catch (e: IOException) {
            throw SyncUnavailableException("Can't reach the cloud service (${e.javaClass.simpleName})")
        } catch (e: RuntimeException) {
            throw SyncUnavailableException("Couldn't contact the cloud service (${e.javaClass.simpleName})")
        } finally {
            connection?.disconnect()
        }
    }

    /** HTTPS to an AppSync address, or in a debug build plain HTTP to this phone's own loopback (never
     *  through a proxy). The key can't be sent anywhere else. */
    private fun open(): HttpURLConnection {
        if (normaliseUrl(url) != url) throw SyncBlockedException("That is not an AppSync GraphQL address.", needsNewSettings = true)
        val target = URL(url)
        if (target.protocol == "http") return target.openConnection(Proxy.NO_PROXY) as HttpURLConnection
        return target.openConnection() as HttpsURLConnection
    }

    /** GraphQL reports failures inside a 200 reply. One that names no field concerns the whole request. */
    private fun parse(reply: JSONObject): GraphQlReply {
        val list = ArrayList<GraphQlError>()
        val errors = reply.optJSONArray("errors")
        for (i in 0 until (errors?.length() ?: 0)) {
            val e = errors?.optJSONObject(i) ?: JSONObject()
            val type = if (e.isNull("errorType")) "" else e.optString("errorType")
            val message = e.optString("message").take(200).ifBlank { "unspecified error" }
            val field = e.optJSONArray("path")?.optString(0).orEmpty()
            if (type.contains("Unauthorized", ignoreCase = true)) {
                throw SyncBlockedException("The cloud service refused the API key: $message", needsNewSettings = true, status = 401)
            }
            if (field.isEmpty()) {
                throw when {
                    type.contains("Throttl", ignoreCase = true) -> busy(DEFAULT_BUSY_MS)
                    // AppSync rejecting the request against its schema, e.g. a stack that wasn't updated.
                    message.startsWith("Validation error") -> SyncBlockedException(
                        "The cloud service doesn't accept this app's requests (is the AWS stack up to date?): $message",
                        needsNewSettings = false,
                    )
                    else -> SyncUnavailableException("The cloud service reported an error: $message")
                }
            }
            list.add(GraphQlError(field, type, message))
        }
        val data = reply.optJSONObject("data")
        if (data == null && list.isEmpty()) throw SyncUnavailableException("The cloud service sent an empty reply")
        return GraphQlReply(data, list)
    }

    private fun busy(waitMs: Long) =
        SyncUnavailableException("The cloud service asked this phone to slow down (429)", retryAfterMs = waitMs, status = 429)

    private fun httpFailure(status: Int, retryAfter: String?): IOException = when {
        status == 401 || status == 403 -> SyncBlockedException(
            "The cloud service refused the API key ($status). It may be wrong or expired.", needsNewSettings = true, status = status,
        )
        status == 429 -> {
            val seconds = retryAfter?.trim()?.toLongOrNull()?.coerceIn(0L, MAX_RETRY_AFTER_S) ?: 0L
            busy(if (seconds > 0) seconds * 1000 else DEFAULT_BUSY_MS)
        }
        status == 408 || status >= 500 -> SyncUnavailableException("The cloud service is unavailable ($status)", status = status)
        status in 300..399 -> SyncUnavailableException("The connection was redirected ($status); the network may need a sign-in")
        else -> SyncBlockedException(
            "The cloud service did not accept the request ($status). Check the URL.", needsNewSettings = false, status = status,
        )
    }

    private fun readCapped(stream: InputStream): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = stream.read(buffer)
            if (n < 0) break
            if (out.size() + n > MAX_REPLY_BYTES) throw SyncUnavailableException("The cloud service's reply is too large")
            out.write(buffer, 0, n)
        }
        return out.toString("UTF-8")
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 60_000
        private const val MAX_REPLY_BYTES = 2 * 1024 * 1024
        private const val MAX_RETRY_AFTER_S = 15 * 60L
        /** The wait after a throttled request that doesn't say how long. */
        private const val DEFAULT_BUSY_MS = 30_000L
        private val HOST = Regex("^[a-z0-9-]+\\.appsync-api\\.[a-z0-9-]+\\.amazonaws\\.com$")
        private val LOOPBACK_HOSTS = setOf("localhost", "127.0.0.1")

        /**
         * "https://<id>.appsync-api.<region>.amazonaws.com/graphql" in canonical form, or null for
         * anything else. When [allowLoopbackHttp] (debug builds, for a test service on the developer's PC
         * reached through `adb reverse`) a typed-out "http://localhost[:port]/graphql" (or 127.0.0.1) is
         * accepted too; the debug network security config limits cleartext to the same two hosts.
         */
        fun normaliseUrl(input: String, allowLoopbackHttp: Boolean = BuildConfig.DEBUG): String? {
            val text = input.trim()
            if (text.isEmpty()) return null
            val uri = try {
                URI(if ("://" in text) text else "https://$text")
            } catch (e: URISyntaxException) {
                return null
            }
            val host = uri.host?.lowercase(java.util.Locale.US) ?: return null
            val scheme = uri.scheme?.lowercase(java.util.Locale.US) ?: return null
            if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return null
            if (uri.rawPath != "/graphql" && uri.rawPath != "/graphql/") return null
            if (scheme == "http") {
                if (!allowLoopbackHttp || host !in LOOPBACK_HOSTS || uri.port > 65535) return null
                return "http://$host" + (if (uri.port == -1 || uri.port == 80) "" else ":${uri.port}") + "/graphql"
            }
            if (scheme != "https" || !HOST.matches(host) || (uri.port != -1 && uri.port != 443)) return null
            return "https://$host/graphql"
        }

        /** API keys are printable ASCII with no spaces; anything else can't go in a header. */
        fun isPlausibleKey(key: String): Boolean = key.length in 1..200 && key.all { it.code in 0x21..0x7e }
    }
}
