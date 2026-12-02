package com.lunar.music.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.lunar.music.model.AudioSource
import com.lunar.music.model.DspSettings
import com.lunar.music.model.SmartSettings
import com.lunar.music.model.SpatialMode
import com.lunar.music.model.Track
import com.lunar.music.ui.theme.GlassDensity
import com.lunar.music.ui.theme.LunarThemeConfig
import com.lunar.music.ui.theme.LunarThemePreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Local persistence for Spotify-style Liked Songs, Recently Played history,
 * and user theme / DSP / smart settings across app restarts.
 */
class LunarUserStore(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "lunar_user_data.db", null, 2) {

    private val prefs = context.applicationContext.getSharedPreferences("lunar_prefs", Context.MODE_PRIVATE)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS liked_tracks (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                artist TEXT NOT NULL,
                album TEXT NOT NULL,
                duration_ms INTEGER NOT NULL,
                source TEXT NOT NULL,
                media_uri TEXT NOT NULL,
                artwork_uri TEXT,
                bitrate_label TEXT NOT NULL,
                stream_resolve_id TEXT,
                play_count INTEGER NOT NULL DEFAULT 0,
                liked_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS recent_tracks (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                artist TEXT NOT NULL,
                album TEXT NOT NULL,
                duration_ms INTEGER NOT NULL,
                source TEXT NOT NULL,
                media_uri TEXT NOT NULL,
                artwork_uri TEXT,
                bitrate_label TEXT NOT NULL,
                stream_resolve_id TEXT,
                play_count INTEGER NOT NULL DEFAULT 0,
                played_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            runCatching { db.execSQL("ALTER TABLE liked_tracks ADD COLUMN play_count INTEGER NOT NULL DEFAULT 0") }
            runCatching { db.execSQL("ALTER TABLE recent_tracks ADD COLUMN play_count INTEGER NOT NULL DEFAULT 0") }
        }
    }

    suspend fun toggleLike(track: Track): Boolean = withContext(Dispatchers.IO) {
        val db = writableDatabase
        val exists = db.rawQuery(
            "SELECT 1 FROM liked_tracks WHERE id = ? LIMIT 1",
            arrayOf(track.id)
        ).use { it.moveToFirst() }

        if (exists) {
            db.delete("liked_tracks", "id = ?", arrayOf(track.id))
            false
        } else {
            val cv = trackToValues(track).apply {
                put("liked_at_ms", System.currentTimeMillis())
            }
            db.insertWithOnConflict("liked_tracks", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            true
        }
    }

    suspend fun loadLikedTracks(): List<Track> = withContext(Dispatchers.IO) {
        readTracksTable("SELECT id, title, artist, album, duration_ms, source, media_uri, artwork_uri, bitrate_label, stream_resolve_id, play_count FROM liked_tracks ORDER BY liked_at_ms DESC")
    }

    suspend fun recordRecentPlay(track: Track) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        val cv = trackToValues(track).apply {
            // Do not persist short-lived signed googlevideo URLs; re-resolve on play via streamResolveId
            if (track.source == AudioSource.YT_MUSIC || track.source == AudioSource.YOUTUBE) {
                put("media_uri", "")
            }
            put("played_at_ms", System.currentTimeMillis())
        }
        db.insertWithOnConflict("recent_tracks", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        db.execSQL(
            "DELETE FROM recent_tracks WHERE id NOT IN (SELECT id FROM recent_tracks ORDER BY played_at_ms DESC LIMIT 40)"
        )
    }

    suspend fun loadRecentTracks(): List<Track> = withContext(Dispatchers.IO) {
        readTracksTable("SELECT id, title, artist, album, duration_ms, source, media_uri, artwork_uri, bitrate_label, stream_resolve_id, play_count FROM recent_tracks ORDER BY played_at_ms DESC LIMIT 30")
    }

    private fun readTracksTable(sql: String): List<Track> {
        val out = mutableListOf<Track>()
        readableDatabase.rawQuery(sql, null).use { c ->
            while (c.moveToNext()) {
                val sourceStr = c.getString(5)
                val source = runCatching { AudioSource.valueOf(sourceStr) }.getOrDefault(AudioSource.JIOSAAVN)
                out += Track(
                    id = c.getString(0),
                    title = c.getString(1),
                    artist = c.getString(2),
                    album = c.getString(3),
                    durationMs = c.getLong(4),
                    source = source,
                    mediaUri = c.getString(6),
                    artworkUri = c.getString(7),
                    bitrateLabel = c.getString(8),
                    streamResolveId = c.getString(9),
                    playCount = c.getLong(10),
                )
            }
        }
        return out
    }

    private fun trackToValues(track: Track): ContentValues = ContentValues().apply {
        put("id", track.id)
        put("title", track.title)
        put("artist", track.artist)
        put("album", track.album)
        put("duration_ms", track.durationMs)
        put("source", track.source.name)
        put("media_uri", track.mediaUri)
        put("artwork_uri", track.artworkUri)
        put("bitrate_label", track.bitrateLabel)
        put("stream_resolve_id", track.streamResolveId)
        put("play_count", track.playCount)
    }

    fun loadThemeConfig(): LunarThemeConfig {
        val presetName = prefs.getString("theme_preset", LunarThemePreset.LUNAR_ECLIPSE.name)
        val densityName = prefs.getString("theme_density", GlassDensity.FROSTED.name)
        return LunarThemeConfig(
            preset = runCatching { LunarThemePreset.valueOf(presetName ?: "") }
                .getOrDefault(LunarThemePreset.LUNAR_ECLIPSE),
            dynamicAlbumTint = prefs.getBoolean("theme_dynamic_tint", true),
            glassDensity = runCatching { GlassDensity.valueOf(densityName ?: "") }
                .getOrDefault(GlassDensity.FROSTED),
            cornerRadiusDp = prefs.getInt("theme_radius", 26),
            showVisualizer = prefs.getBoolean("theme_visualizer", true),
        )
    }

    fun saveThemeConfig(config: LunarThemeConfig) {
        prefs.edit()
            .putString("theme_preset", config.preset.name)
            .putString("theme_density", config.glassDensity.name)
            .putBoolean("theme_dynamic_tint", config.dynamicAlbumTint)
            .putInt("theme_radius", config.cornerRadiusDp)
            .putBoolean("theme_visualizer", config.showVisualizer)
            .apply()
    }

    fun loadDspSettings(): DspSettings {
        val spCode = prefs.getInt("dsp_spatial", 0)
        val spatial = SpatialMode.entries.firstOrNull { it.code == spCode } ?: SpatialMode.OFF
        return DspSettings(
            autoHd = prefs.getBoolean("dsp_auto_hd", true),
            spatialMode = spatial,
            vocalMode = prefs.getBoolean("dsp_vocal", false),
            crossfadeSeconds = prefs.getInt("dsp_crossfade", 3).coerceIn(1, 10),
            silenceTrim = prefs.getBoolean("dsp_silence_trim", true),
        )
    }

    fun saveDspSettings(dsp: DspSettings) {
        prefs.edit()
            .putBoolean("dsp_auto_hd", dsp.autoHd)
            .putInt("dsp_spatial", dsp.spatialMode.code)
            .putBoolean("dsp_vocal", dsp.vocalMode)
            .putInt("dsp_crossfade", dsp.crossfadeSeconds)
            .putBoolean("dsp_silence_trim", dsp.silenceTrim)
            .apply()
    }

    fun loadSmartSettings(): SmartSettings = SmartSettings(
        conversationAwareness = prefs.getBoolean("smart_conv_aware", false),
        hazardDucking = prefs.getBoolean("smart_hazard", false),
        pocketDoubleTap = prefs.getBoolean("smart_pocket_tap", false),
        faceDownMute = prefs.getBoolean("smart_face_down", false),
        sleepFadeMinutes = 0,
        floatingMiniPill = false,
    )

    fun saveSmartSettings(smart: SmartSettings) {
        prefs.edit()
            .putBoolean("smart_conv_aware", smart.conversationAwareness)
            .putBoolean("smart_hazard", smart.hazardDucking)
            .putBoolean("smart_pocket_tap", smart.pocketDoubleTap)
            .putBoolean("smart_face_down", smart.faceDownMute)
            .apply()
    }
}
