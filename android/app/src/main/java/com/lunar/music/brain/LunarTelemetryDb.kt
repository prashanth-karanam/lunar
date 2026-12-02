package com.lunar.music.brain

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Local-only SQLite store preserving pinpoint listening & search telemetry
 * for the `brain` slot once attached. Zero cloud telemetry.
 */
class LunarTelemetryDb(context: Context) :
    SQLiteOpenHelper(context, "lunar_brain_telemetry.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS telemetry_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                track_id TEXT NOT NULL,
                track_title TEXT NOT NULL,
                artist TEXT NOT NULL,
                source TEXT NOT NULL,
                track_duration_ms INTEGER NOT NULL,
                listened_ms INTEGER NOT NULL,
                skip_at_ms INTEGER,
                exit_reason TEXT NOT NULL,
                seek_back_count INTEGER NOT NULL,
                seek_forward_count INTEGER NOT NULL,
                repeat_count INTEGER NOT NULL,
                search_query_origin TEXT,
                manual_queue_after_track_id TEXT,
                hour_bucket INTEGER NOT NULL,
                earphones_connected INTEGER NOT NULL,
                active_dsp_label TEXT NOT NULL,
                recorded_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS search_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                query TEXT NOT NULL,
                selected_track_id TEXT,
                recorded_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_telemetry_track ON telemetry_events(track_id)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun insertTelemetry(event: TelemetryEvent) {
        val values = ContentValues().apply {
            put("track_id", event.trackId)
            put("track_title", event.trackTitle)
            put("artist", event.artist)
            put("source", event.source)
            put("track_duration_ms", event.trackDurationMs)
            put("listened_ms", event.listenedMs)
            if (event.skipAtMs != null) put("skip_at_ms", event.skipAtMs) else putNull("skip_at_ms")
            put("exit_reason", event.exitReason.name)
            put("seek_back_count", event.seekBackCount)
            put("seek_forward_count", event.seekForwardCount)
            put("repeat_count", event.repeatCount)
            put("search_query_origin", event.searchQueryOrigin)
            put("manual_queue_after_track_id", event.manualQueueAfterTrackId)
            put("hour_bucket", event.hourBucket)
            put("earphones_connected", if (event.earphonesConnected) 1 else 0)
            put("active_dsp_label", event.activeDspLabel)
            put("recorded_at_ms", event.recordedAtMs)
        }
        writableDatabase.insert("telemetry_events", null, values)
    }

    fun insertSearch(query: String, selectedTrackId: String?) {
        val values = ContentValues().apply {
            put("query", query)
            put("selected_track_id", selectedTrackId)
            put("recorded_at_ms", System.currentTimeMillis())
        }
        writableDatabase.insert("search_events", null, values)
    }

    fun countTelemetry(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM telemetry_events", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun countSearches(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM search_events", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun recentTelemetrySummaries(limit: Int = 12): List<String> {
        val out = mutableListOf<String>()
        readableDatabase.rawQuery(
            """
            SELECT track_title, listened_ms, track_duration_ms, exit_reason, seek_back_count
            FROM telemetry_events
            ORDER BY id DESC
            LIMIT ?
            """.trimIndent(),
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val title = c.getString(0)
                val listenedSec = c.getLong(1) / 1000L
                val totalSec = (c.getLong(2) / 1000L).coerceAtLeast(1L)
                val reason = c.getString(3)
                val rewinds = c.getInt(4)
                out += "$title • ${listenedSec}s/${totalSec}s • $reason" +
                    if (rewinds > 0) " • ↺$rewinds" else ""
            }
        }
        return out
    }
}
