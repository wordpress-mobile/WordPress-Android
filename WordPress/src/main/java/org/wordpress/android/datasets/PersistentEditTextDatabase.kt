package org.wordpress.android.datasets

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.wordpress.android.util.AppLog
import org.wordpress.android.util.AppLog.T

/**
 * Key-value store for unsent comment reply drafts. Formerly the PersistentEditText library.
 */
class PersistentEditTextDatabase(context: Context) :
    SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {
    override fun onCreate(db: SQLiteDatabase) {
        createTables(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        AppLog.i(T.DB, "resetting $TABLE table")
        db.execSQL("DROP TABLE IF EXISTS $TABLE")
        createTables(db)
    }

    fun put(key: String, value: String) {
        val values = ContentValues().apply {
            put("key", key)
            put("value", value)
        }
        writableDatabase.insertWithOnConflict(TABLE, null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun get(key: String, defaultResult: String): String =
        readableDatabase.query(TABLE, arrayOf("value"), "key=?", arrayOf(key), null, null, null).use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) ?: defaultResult else defaultResult
        }

    fun remove(key: String) {
        writableDatabase.delete(TABLE, "key=?", arrayOf(key))
        // Keep only the newest entries.
        writableDatabase.delete(
            TABLE,
            "_id NOT IN (SELECT _id FROM $TABLE ORDER BY _id DESC LIMIT $MAX_ENTRIES)",
            null
        )
    }

    private fun createTables(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS $TABLE (" +
                "_id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "key TEXT UNIQUE," +
                "value TEXT)"
        )
    }

    companion object {
        private const val MAX_ENTRIES = 100
        private const val DATABASE_NAME = "persistentedittext.db"
        private const val DATABASE_VERSION = 1
        private const val TABLE = "persistentedittext"
    }
}
