package com.connected.palm.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class PalmDbHelper(context: Context) : SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE users (
                user_id      TEXT PRIMARY KEY,
                name         TEXT NOT NULL,
                template_enc BLOB NOT NULL,
                algo_version TEXT NOT NULL DEFAULT '',
                created_utc  INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // v1 -> nothing to migrate yet.
    }

    companion object {
        private const val DB_NAME = "palm.db"
        private const val DB_VERSION = 1
    }
}
