package com.orca.browser

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

data class HistoryEntry(
    val id: Long,
    val url: String,
    val title: String,
    val lastVisit: Long,
    val visitCount: Int
)

class HistoryStore private constructor(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DATABASE_NAME,
    null,
    DATABASE_VERSION
) {

    // Incognito (Phase 2.2) will turn recording off.
    @Volatile
    var recordingEnabled: Boolean = true

    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE history (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                url TEXT NOT NULL UNIQUE,
                title TEXT NOT NULL,
                last_visit INTEGER NOT NULL,
                visit_count INTEGER NOT NULL DEFAULT 1
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_history_last_visit ON history(last_visit DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS history")
        onCreate(db)
    }

    fun record(url: String, title: String) {
        if (!recordingEnabled) return
        val cleanUrl = stripFragment(url.trim())
        if (!cleanUrl.startsWith("http://", ignoreCase = true) &&
            !cleanUrl.startsWith("https://", ignoreCase = true)
        ) {
            return
        }

        val resolvedTitle = resolveTitle(cleanUrl, title)
        executor.execute {
            if (!recordingEnabled) return@execute
            try {
                val db = writableDatabase
                db.beginTransaction()
                try {
                    val now = System.currentTimeMillis()
                    val stmt = db.compileStatement(
                        "UPDATE history SET title = ?, last_visit = ?, visit_count = visit_count + 1 WHERE url = ?"
                    )
                    val rowsUpdated = try {
                        stmt.bindString(1, resolvedTitle)
                        stmt.bindLong(2, now)
                        stmt.bindString(3, cleanUrl)
                        stmt.executeUpdateDelete()
                    } finally {
                        stmt.close()
                    }

                    if (rowsUpdated == 0) {
                        val values = ContentValues().apply {
                            put("url", cleanUrl)
                            put("title", resolvedTitle)
                            put("last_visit", now)
                            put("visit_count", 1)
                        }
                        db.insert("history", null, values)
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            } catch (_: Exception) {
                // Keep browsing working if storage write fails.
            }
        }
    }

    fun query(
        searchText: String? = null,
        limit: Int = DEFAULT_QUERY_LIMIT,
        callback: (List<HistoryEntry>) -> Unit
    ) {
        val trimmed = searchText?.trim().orEmpty()
        executor.execute {
            val results = mutableListOf<HistoryEntry>()
            try {
                val db = readableDatabase
                val cursor = if (trimmed.isEmpty()) {
                    db.query(
                        TABLE_HISTORY,
                        COLUMNS,
                        null,
                        null,
                        null,
                        null,
                        "last_visit DESC",
                        limit.toString()
                    )
                } else {
                    val escaped = trimmed
                        .replace("\\", "\\\\")
                        .replace("%", "\\%")
                        .replace("_", "\\_")
                    val pattern = "%$escaped%"
                    db.query(
                        TABLE_HISTORY,
                        COLUMNS,
                        "title LIKE ? ESCAPE '\\' OR url LIKE ? ESCAPE '\\'",
                        arrayOf(pattern, pattern),
                        null,
                        null,
                        "last_visit DESC",
                        limit.toString()
                    )
                }
                cursor.use { c ->
                    val idIdx = c.getColumnIndexOrThrow("id")
                    val urlIdx = c.getColumnIndexOrThrow("url")
                    val titleIdx = c.getColumnIndexOrThrow("title")
                    val visitIdx = c.getColumnIndexOrThrow("last_visit")
                    val countIdx = c.getColumnIndexOrThrow("visit_count")
                    while (c.moveToNext()) {
                        results.add(
                            HistoryEntry(
                                id = c.getLong(idIdx),
                                url = c.getString(urlIdx),
                                title = c.getString(titleIdx),
                                lastVisit = c.getLong(visitIdx),
                                visitCount = c.getInt(countIdx)
                            )
                        )
                    }
                }
            } catch (_: Exception) {
                // Return empty list on read failure.
            }
            mainHandler.post { callback(results) }
        }
    }

    fun delete(id: Long, onDone: (() -> Unit)? = null) {
        executor.execute {
            try {
                writableDatabase.delete(TABLE_HISTORY, "id = ?", arrayOf(id.toString()))
            } catch (_: Exception) {
                // Ignore delete error.
            }
            if (onDone != null) {
                mainHandler.post(onDone)
            }
        }
    }

    fun clearAll(onDone: (() -> Unit)? = null) {
        executor.execute {
            try {
                writableDatabase.delete(TABLE_HISTORY, null, null)
            } catch (_: Exception) {
                // Ignore clear error.
            }
            if (onDone != null) {
                mainHandler.post(onDone)
            }
        }
    }

    fun prune() {
        executor.execute {
            try {
                val db = writableDatabase
                val cutoff = System.currentTimeMillis() - RETENTION_MILLIS
                db.delete(TABLE_HISTORY, "last_visit < ?", arrayOf(cutoff.toString()))
                db.execSQL(
                    "DELETE FROM history WHERE id NOT IN (" +
                        "SELECT id FROM history ORDER BY last_visit DESC LIMIT $MAX_ROWS" +
                        ")"
                )
            } catch (_: Exception) {
                // Ignore prune error.
            }
        }
    }

    private fun resolveTitle(cleanUrl: String, rawTitle: String): String {
        val trimmed = rawTitle.trim()
        if (trimmed.isNotEmpty()) {
            return trimmed
        }
        val host = try {
            Uri.parse(cleanUrl).host
        } catch (_: Exception) {
            null
        }
        return if (!host.isNullOrBlank()) host else cleanUrl
    }

    companion object {
        private const val DATABASE_NAME = "orca_history.db"
        private const val DATABASE_VERSION = 1
        private const val TABLE_HISTORY = "history"
        private val COLUMNS = arrayOf("id", "url", "title", "last_visit", "visit_count")

        const val DEFAULT_QUERY_LIMIT = 300
        private const val MAX_ROWS = 5000
        private const val RETENTION_MILLIS = 90L * 24L * 60L * 60L * 1000L

        @Volatile
        private var instance: HistoryStore? = null

        fun getInstance(context: Context): HistoryStore {
            return instance ?: synchronized(this) {
                instance ?: HistoryStore(context).also { instance = it }
            }
        }

        fun stripFragment(rawUrl: String): String {
            val hashIndex = rawUrl.indexOf('#')
            return if (hashIndex >= 0) rawUrl.substring(0, hashIndex) else rawUrl
        }
    }
}
