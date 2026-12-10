package com.orca.browser

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Handler
import android.os.Looper
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class DownloadStore(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DATABASE_NAME,
    null,
    DATABASE_VERSION
) {

    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE downloads (
                id TEXT PRIMARY KEY,
                url TEXT NOT NULL,
                file_name TEXT NOT NULL,
                mime TEXT NOT NULL,
                total_bytes INTEGER NOT NULL,
                downloaded_bytes INTEGER NOT NULL,
                state TEXT NOT NULL,
                etag TEXT NOT NULL,
                last_modified TEXT NOT NULL,
                user_agent TEXT NOT NULL,
                referer TEXT NOT NULL,
                final_location TEXT NOT NULL,
                dm_id INTEGER NOT NULL DEFAULT -1,
                error_message TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_downloads_created_at ON downloads(created_at DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS downloads")
        onCreate(db)
    }

    fun loadAndPauseInterrupted(callback: (List<DownloadTask>) -> Unit) {
        executor.execute {
            val tasks = mutableListOf<DownloadTask>()
            try {
                val db = writableDatabase
                val pauseValues = ContentValues().apply {
                    put("state", DownloadState.PAUSED.name)
                }
                db.update(
                    TABLE_DOWNLOADS,
                    pauseValues,
                    "state IN (?, ?)",
                    arrayOf(DownloadState.RUNNING.name, DownloadState.QUEUED.name)
                )

                val cursor = db.query(
                    TABLE_DOWNLOADS,
                    null,
                    null,
                    null,
                    null,
                    null,
                    "created_at DESC"
                )
                cursor.use { c ->
                    val idIdx = c.getColumnIndexOrThrow("id")
                    val urlIdx = c.getColumnIndexOrThrow("url")
                    val nameIdx = c.getColumnIndexOrThrow("file_name")
                    val mimeIdx = c.getColumnIndexOrThrow("mime")
                    val totalIdx = c.getColumnIndexOrThrow("total_bytes")
                    val downIdx = c.getColumnIndexOrThrow("downloaded_bytes")
                    val stateIdx = c.getColumnIndexOrThrow("state")
                    val etagIdx = c.getColumnIndexOrThrow("etag")
                    val lastModIdx = c.getColumnIndexOrThrow("last_modified")
                    val uaIdx = c.getColumnIndexOrThrow("user_agent")
                    val refIdx = c.getColumnIndexOrThrow("referer")
                    val locIdx = c.getColumnIndexOrThrow("final_location")
                    val dmIdIdx = c.getColumnIndexOrThrow("dm_id")
                    val errIdx = c.getColumnIndexOrThrow("error_message")
                    val createdIdx = c.getColumnIndexOrThrow("created_at")

                    while (c.moveToNext()) {
                        val stateName = c.getString(stateIdx)
                        val parsedState = try {
                            DownloadState.valueOf(stateName)
                        } catch (_: Exception) {
                            DownloadState.PAUSED
                        }
                        tasks.add(
                            DownloadTask(
                                id = c.getString(idIdx),
                                url = c.getString(urlIdx),
                                fileName = c.getString(nameIdx),
                                mime = c.getString(mimeIdx),
                                totalBytes = c.getLong(totalIdx),
                                downloadedBytes = c.getLong(downIdx),
                                state = parsedState,
                                etag = c.getString(etagIdx),
                                lastModified = c.getString(lastModIdx),
                                userAgent = c.getString(uaIdx),
                                referer = c.getString(refIdx),
                                finalLocation = c.getString(locIdx),
                                dmId = c.getLong(dmIdIdx),
                                errorMessage = c.getString(errIdx),
                                createdAt = c.getLong(createdIdx)
                            )
                        )
                    }
                }
            } catch (_: Exception) {
                // Return whatever was loaded safely.
            }
            mainHandler.post { callback(tasks) }
        }
    }

    fun upsert(task: DownloadTask) {
        val snapshot = task.copy()
        executor.execute {
            try {
                val db = writableDatabase
                val values = ContentValues().apply {
                    put("id", snapshot.id)
                    put("url", snapshot.url)
                    put("file_name", snapshot.fileName)
                    put("mime", snapshot.mime)
                    put("total_bytes", snapshot.totalBytes)
                    put("downloaded_bytes", snapshot.downloadedBytes)
                    put("state", snapshot.state.name)
                    put("etag", snapshot.etag)
                    put("last_modified", snapshot.lastModified)
                    put("user_agent", snapshot.userAgent)
                    put("referer", snapshot.referer)
                    put("final_location", snapshot.finalLocation)
                    put("dm_id", snapshot.dmId)
                    put("error_message", snapshot.errorMessage)
                    put("created_at", snapshot.createdAt)
                }
                val updated = db.update(
                    TABLE_DOWNLOADS,
                    values,
                    "id = ?",
                    arrayOf(snapshot.id)
                )
                if (updated == 0) {
                    db.insert(TABLE_DOWNLOADS, null, values)
                }
            } catch (_: Exception) {
                // Ignore storage errors to keep downloader resilient.
            }
        }
    }

    fun delete(id: String) {
        executor.execute {
            try {
                writableDatabase.delete(TABLE_DOWNLOADS, "id = ?", arrayOf(id))
            } catch (_: Exception) {
                // Ignore delete error.
            }
        }
    }

    fun clearFinished() {
        executor.execute {
            try {
                writableDatabase.delete(
                    TABLE_DOWNLOADS,
                    "state IN (?, ?)",
                    arrayOf(DownloadState.COMPLETED.name, DownloadState.FAILED.name)
                )
            } catch (_: Exception) {
                // Ignore clear error.
            }
        }
    }

    companion object {
        private const val DATABASE_NAME = "orca_downloads.db"
        private const val DATABASE_VERSION = 1
        private const val TABLE_DOWNLOADS = "downloads"
    }
}
