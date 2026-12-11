package site.code4j.liteqr.history

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Zero-ORM SQLite helper: single-transaction upsert + cap to 100 rows,
 * lazily opened on IO thread so cold start does zero database work.
 */
class HistoryDatabaseHelper(
    context: Context,
    dbName: String = DB_NAME,
) : SQLiteOpenHelper(context, dbName, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_HISTORY (
                $COL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_DEDUP_KEY TEXT NOT NULL UNIQUE,
                $COL_KIND TEXT NOT NULL,
                $COL_STORED_RAW TEXT,
                $COL_PRIMARY_TITLE TEXT NOT NULL,
                $COL_SECONDARY_SUBTITLE TEXT NOT NULL,
                $COL_META_PAYLOAD TEXT,
                $COL_SCANNED_AT INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX idx_history_scanned_at ON $TABLE_HISTORY ($COL_SCANNED_AT DESC, $COL_ID DESC)",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // v1 initial schema
    }

    fun upsertAndTrim(
        dedupKey: String,
        kind: HistoryKind,
        storedRaw: String?,
        primaryTitle: String,
        secondarySubtitle: String,
        metaPayload: String?,
        scannedAtMillis: Long,
        maxRows: Int = MAX_HISTORY_ROWS,
    ): Long {
        val db = writableDatabase
        db.beginTransaction()
        try {
            // Delete existing duplicate so re-scan moves cleanly to top with a fresh auto-increment id
            db.delete(TABLE_HISTORY, "$COL_DEDUP_KEY = ?", arrayOf(dedupKey))
            val values = ContentValues().apply {
                put(COL_DEDUP_KEY, dedupKey)
                put(COL_KIND, kind.name)
                if (storedRaw != null) put(COL_STORED_RAW, storedRaw) else putNull(COL_STORED_RAW)
                put(COL_PRIMARY_TITLE, primaryTitle)
                put(COL_SECONDARY_SUBTITLE, secondarySubtitle)
                if (metaPayload != null) put(COL_META_PAYLOAD, metaPayload) else putNull(COL_META_PAYLOAD)
                put(COL_SCANNED_AT, scannedAtMillis)
            }
            val newId = db.insertOrThrow(TABLE_HISTORY, null, values)

            db.execSQL(
                """
                DELETE FROM $TABLE_HISTORY
                WHERE $COL_ID NOT IN (
                    SELECT $COL_ID FROM $TABLE_HISTORY
                    ORDER BY $COL_SCANNED_AT DESC, $COL_ID DESC
                    LIMIT ?
                )
                """.trimIndent(),
                arrayOf(maxRows),
            )
            db.setTransactionSuccessful()
            return newId
        } finally {
            db.endTransaction()
        }
    }

    fun restoreItem(item: HistoryItem, maxRows: Int = MAX_HISTORY_ROWS) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete(TABLE_HISTORY, "$COL_DEDUP_KEY = ?", arrayOf(item.dedupKey))
            val values = ContentValues().apply {
                put(COL_ID, item.id)
                put(COL_DEDUP_KEY, item.dedupKey)
                put(COL_KIND, item.kind.name)
                if (item.storedRaw != null) put(COL_STORED_RAW, item.storedRaw) else putNull(COL_STORED_RAW)
                put(COL_PRIMARY_TITLE, item.primaryTitle)
                put(COL_SECONDARY_SUBTITLE, item.secondarySubtitle)
                if (item.metaPayload != null) put(COL_META_PAYLOAD, item.metaPayload) else putNull(COL_META_PAYLOAD)
                put(COL_SCANNED_AT, item.scannedAtMillis)
            }
            db.insertWithOnConflict(TABLE_HISTORY, null, values, SQLiteDatabase.CONFLICT_REPLACE)
            db.execSQL(
                """
                DELETE FROM $TABLE_HISTORY
                WHERE $COL_ID NOT IN (
                    SELECT $COL_ID FROM $TABLE_HISTORY
                    ORDER BY $COL_SCANNED_AT DESC, $COL_ID DESC
                    LIMIT ?
                )
                """.trimIndent(),
                arrayOf(maxRows),
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun deleteById(id: Long) {
        writableDatabase.delete(TABLE_HISTORY, "$COL_ID = ?", arrayOf(id.toString()))
    }

    fun clearAll() {
        writableDatabase.delete(TABLE_HISTORY, null, null)
    }

    fun queryAll(): List<HistoryItem> {
        val list = mutableListOf<HistoryItem>()
        readableDatabase.query(
            TABLE_HISTORY,
            arrayOf(
                COL_ID,
                COL_DEDUP_KEY,
                COL_KIND,
                COL_STORED_RAW,
                COL_PRIMARY_TITLE,
                COL_SECONDARY_SUBTITLE,
                COL_META_PAYLOAD,
                COL_SCANNED_AT,
            ),
            null,
            null,
            null,
            null,
            "$COL_SCANNED_AT DESC, $COL_ID DESC",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val kindName = cursor.getString(2)
                val kind = runCatching { HistoryKind.valueOf(kindName) }.getOrDefault(HistoryKind.PLAIN_TEXT)
                list += HistoryItem(
                    id = cursor.getLong(0),
                    dedupKey = cursor.getString(1),
                    kind = kind,
                    storedRaw = if (cursor.isNull(3)) null else cursor.getString(3),
                    primaryTitle = cursor.getString(4),
                    secondarySubtitle = cursor.getString(5),
                    metaPayload = if (cursor.isNull(6)) null else cursor.getString(6),
                    scannedAtMillis = cursor.getLong(7),
                )
            }
        }
        return list
    }

    companion object {
        const val DB_NAME = "liteqr_history.db"
        const val DB_VERSION = 1
        const val MAX_HISTORY_ROWS = 100

        private const val TABLE_HISTORY = "scan_history"
        private const val COL_ID = "id"
        private const val COL_DEDUP_KEY = "dedup_key"
        private const val COL_KIND = "kind"
        private const val COL_STORED_RAW = "stored_raw"
        private const val COL_PRIMARY_TITLE = "primary_title"
        private const val COL_SECONDARY_SUBTITLE = "secondary_subtitle"
        private const val COL_META_PAYLOAD = "meta_payload"
        private const val COL_SCANNED_AT = "scanned_at"
    }
}
