package com.autometrics.ferrumobd.service

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class PendingUpload(
    val id: Long,
    val createdMs: Long,
    val baseUrl: String,
    val query: String,
)

interface UploadSpool {
    fun enqueue(baseUrl: String, query: String, nowMs: Long = System.currentTimeMillis()): Long
    fun peekBatch(limit: Int = 20): List<PendingUpload>
    fun deleteById(id: Long)
    fun count(): Int
    fun close()
}

/**
 * Crash-safe, zero-dependency SQLite WAL offline queue for AutoMetrics / OBDLog telemetry.
 *
 * Uses Android's built-in SQLite (no Room/ORM overhead) with a bounded FIFO ring cap
 * (`maxRows = 50_000`, ~14 hours at 1 Hz) so an Android 10 1 GB RAM head unit never
 * exhausts RAM or flash storage while driving through areas without internet signal.
 */
class SqliteUploadSpool(
    context: Context,
    private val maxRows: Int = DEFAULT_MAX_ROWS,
) : SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION), UploadSpool {

    private var insertsSinceTrim = 0

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
        db.rawQuery("PRAGMA synchronous=NORMAL", null).use { }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_NAME (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                created_ms INTEGER NOT NULL,
                base_url TEXT NOT NULL,
                query TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Schema v1
    }

    @Synchronized
    override fun enqueue(baseUrl: String, query: String, nowMs: Long): Long {
        val db = writableDatabase
        val values = ContentValues(3).apply {
            put("created_ms", nowMs)
            put("base_url", baseUrl)
            put("query", query)
        }
        val rowId = db.insert(TABLE_NAME, null, values)
        insertsSinceTrim++
        if (insertsSinceTrim >= TRIM_INTERVAL) {
            insertsSinceTrim = 0
            trimExcessRows(db)
        }
        return rowId
    }

    @Synchronized
    override fun peekBatch(limit: Int): List<PendingUpload> {
        val db = readableDatabase
        val out = ArrayList<PendingUpload>(limit)
        db.rawQuery(
            "SELECT id, created_ms, base_url, query FROM $TABLE_NAME ORDER BY id ASC LIMIT ?",
            arrayOf(limit.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                out.add(
                    PendingUpload(
                        id = cursor.getLong(0),
                        createdMs = cursor.getLong(1),
                        baseUrl = cursor.getString(2),
                        query = cursor.getString(3),
                    )
                )
            }
        }
        return out
    }

    @Synchronized
    override fun deleteById(id: Long) {
        writableDatabase.delete(TABLE_NAME, "id = ?", arrayOf(id.toString()))
    }

    @Synchronized
    override fun count(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM $TABLE_NAME", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    private fun trimExcessRows(db: SQLiteDatabase) {
        val total = db.rawQuery("SELECT COUNT(*) FROM $TABLE_NAME", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
        val excess = total - maxRows
        if (excess > 0) {
            db.execSQL(
                "DELETE FROM $TABLE_NAME WHERE id IN (SELECT id FROM $TABLE_NAME ORDER BY id ASC LIMIT ?)",
                arrayOf(excess.toString()),
            )
        }
    }

    companion object {
        private const val DB_NAME = "ferrum_offline_spool.db"
        private const val DB_VERSION = 1
        private const val TABLE_NAME = "pending_uploads"
        const val DEFAULT_MAX_ROWS = 50_000
        private const val TRIM_INTERVAL = 64
    }
}

/**
 * Pure-JVM bounded FIFO spool logic (used by unit tests and flush orchestration).
 */
class InMemoryUploadSpool(private val maxRows: Int = SqliteUploadSpool.DEFAULT_MAX_ROWS) : UploadSpool {
    private val rows = ArrayDeque<PendingUpload>()
    private var nextId = 1L

    @Synchronized
    override fun enqueue(baseUrl: String, query: String, nowMs: Long): Long {
        val id = nextId++
        rows.addLast(PendingUpload(id, nowMs, baseUrl, query))
        while (rows.size > maxRows) {
            rows.removeFirst()
        }
        return id
    }

    @Synchronized
    override fun peekBatch(limit: Int): List<PendingUpload> = rows.take(limit)

    @Synchronized
    override fun deleteById(id: Long) {
        val iter = rows.iterator()
        while (iter.hasNext()) {
            if (iter.next().id == id) {
                iter.remove()
                break
            }
        }
    }

    @Synchronized
    override fun count(): Int = rows.size

    override fun close() {
        rows.clear()
    }
}

/**
 * Drains a batch from [UploadSpool] in strict FIFO order using [sendFn].
 * Stops immediately on the first network failure so remaining samples stay queued
 * for automatic retry once connectivity returns.
 */
object SpoolFlusher {
    data class FlushResult(val sent: Int, val failed: Boolean)

    fun drainBatch(
        spool: UploadSpool,
        batchSize: Int = 20,
        sendFn: (PendingUpload) -> Boolean,
    ): FlushResult {
        val batch = spool.peekBatch(batchSize)
        var sent = 0
        for (item in batch) {
            if (sendFn(item)) {
                spool.deleteById(item.id)
                sent++
            } else {
                return FlushResult(sent = sent, failed = true)
            }
        }
        return FlushResult(sent = sent, failed = false)
    }
}
