package com.connected.palm.data

import android.content.Context
import android.util.Base64

/** The cloud service this phone was set up for, and the one school it syncs. */
data class CloudSettings(val url: String, val schoolId: String, val schoolName: String?)

sealed interface CloudConfig {
    data object NotConfigured : CloudConfig
    class Ready(val settings: CloudSettings, val apiKey: String) : CloudConfig
    /** Settings are stored but the key can no longer be decrypted: it has to be entered again. */
    data class KeyUnreadable(val settings: CloudSettings) : CloudConfig
    /**
     * Left by an earlier version (its sync server, its learner-only cloud upload, or both): nothing is
     * sent until the setup is confirmed again. Whatever carries over is given here to fill the form in.
     */
    class Outdated(val url: String?, val schoolId: String?, val apiKey: String?) : CloudConfig
}

/**
 * Cloud sync (AWS AppSync) settings in `sync_meta`: the GraphQL URL and school in plain text, the API
 * key only as AES-256-GCM ciphertext under a Keystore key of its own (same scheme as [TemplateCrypto]).
 * The key is typed in on the phone and is never in source, the APK or logs.
 * Blocking (database, Keystore): call off the main thread.
 */
class CloudConfigStore(context: Context) {
    private val helper = PalmDbHelper.get(context)
    private val secret = KeystoreText("connected_cloud_api_key")

    fun load(): CloudConfig {
        val values = HashMap<String, String>()
        helper.readableDatabase.rawQuery(
            "SELECT key, value FROM sync_meta WHERE key IN (?, ?, ?, ?, ?, ?);",
            arrayOf(URL_KEY, API_KEY, SCHOOL_KEY, SCHOOL_NAME_KEY, OLD_URL_KEY, OLD_SCHOOL_KEY)
        ).use { c -> while (c.moveToNext()) values[c.getString(0)] = c.getString(1) }
        val url = values[URL_KEY]
        if (url == null && values[OLD_URL_KEY] == null) return CloudConfig.NotConfigured
        val key = try {
            values[API_KEY]?.let { secret.decrypt(Base64.decode(it, Base64.NO_WRAP)) }
        } catch (e: Exception) {
            null // lost or invalidated Keystore key, or damaged value
        }
        val school = values[SCHOOL_KEY]
        if (url == null || school == null) return CloudConfig.Outdated(url, school ?: values[OLD_SCHOOL_KEY], key)
        val settings = CloudSettings(url, school, values[SCHOOL_NAME_KEY])
        return if (key == null) CloudConfig.KeyUnreadable(settings) else CloudConfig.Ready(settings, key)
    }

    /** Replaces whatever was saved, an earlier version's settings included. Throws if the Keystore
     *  can't encrypt; nothing changes in that case. */
    fun save(settings: CloudSettings, apiKey: String) {
        val sealed = Base64.encodeToString(secret.encrypt(apiKey), Base64.NO_WRAP)
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            clear()
            val rows = listOf(
                URL_KEY to settings.url, API_KEY to sealed, SCHOOL_KEY to settings.schoolId,
                SCHOOL_NAME_KEY to settings.schoolName.orEmpty(),
            )
            for ((k, v) in rows) db.execSQL("INSERT OR REPLACE INTO sync_meta (key, value) VALUES (?, ?);", arrayOf<Any>(k, v))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Removes the settings and keys. Queued marks and learners are not touched. */
    fun clear() {
        for (k in ALL_KEYS) helper.writableDatabase.delete("sync_meta", "key = ?", arrayOf(k))
    }

    private companion object {
        const val URL_KEY = "cloud_url"
        const val API_KEY = "cloud_api_key_enc"
        const val SCHOOL_KEY = "cloud_school_id"
        const val SCHOOL_NAME_KEY = "cloud_school_name"
        /** The earlier sync server's settings. */
        const val OLD_URL_KEY = "hub_url"
        const val OLD_SCHOOL_KEY = "hub_school_id"
        val ALL_KEYS = listOf(
            URL_KEY, API_KEY, SCHOOL_KEY, SCHOOL_NAME_KEY, OLD_URL_KEY, OLD_SCHOOL_KEY, "hub_school_name", "hub_device_key_enc",
            // state of the earlier learner-only upload
            "cloud_blocked", "cloud_not_before", "cloud_not_before_strict", "cloud_failures", "cloud_last_error",
        )
    }
}
