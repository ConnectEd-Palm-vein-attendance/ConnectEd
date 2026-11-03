package com.connected.palm.data

import android.content.ContentValues
import android.content.Context
import java.util.UUID

/**
 * Local system-of-record for enrolled palm templates (SQLite, per-app private storage).
 * Templates are AES-GCM encrypted with a Keystore key before they ever touch disk;
 * everything else is plain metadata. Mirrors the Windows build's PalmDatabase.
 */
class PalmRepository(context: Context) {
    private val helper = PalmDbHelper.get(context)

    fun getAll(): List<EnrolledUser> {
        val db = helper.readableDatabase
        db.rawQuery(
            "SELECT user_id, name, template_enc, algo_version, created_utc FROM users ORDER BY name;",
            null
        ).use { c ->
            val list = ArrayList<EnrolledUser>(c.count)
            while (c.moveToNext()) {
                val enc = c.getBlob(2)
                val template = runCatching { TemplateCrypto.decrypt(enc) }.getOrDefault(ByteArray(0))
                list.add(
                    EnrolledUser(
                        userId = c.getString(0),
                        name = c.getString(1),
                        template = template,
                        algoVersion = c.getString(3),
                        createdUtcMillis = c.getLong(4),
                    )
                )
            }
            return list
        }
    }

    fun nameExists(name: String): Boolean {
        val db = helper.readableDatabase
        db.rawQuery("SELECT 1 FROM users WHERE name = ? COLLATE NOCASE LIMIT 1;", arrayOf(name)).use {
            return it.moveToFirst()
        }
    }

    fun add(name: String, template: ByteArray, algoVersion: String): EnrolledUser {
        val user = EnrolledUser(
            userId = UUID.randomUUID().toString(),
            name = name,
            template = template,
            algoVersion = algoVersion,
            createdUtcMillis = System.currentTimeMillis(),
        )
        val values = ContentValues().apply {
            put("user_id", user.userId)
            put("name", user.name)
            put("template_enc", TemplateCrypto.encrypt(template))
            put("algo_version", algoVersion)
            put("created_utc", user.createdUtcMillis)
        }
        helper.writableDatabase.insertOrThrow("users", null, values)
        return user
    }

    fun remove(userId: String) {
        helper.writableDatabase.delete("users", "user_id = ?", arrayOf(userId))
    }

    fun clear() {
        helper.writableDatabase.delete("users", null, null)
    }
}
