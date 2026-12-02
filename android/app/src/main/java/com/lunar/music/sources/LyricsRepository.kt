package com.lunar.music.sources

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.LinkedHashMap
import java.util.concurrent.TimeUnit

data class LyricLine(
    val timestampMs: Long,
    val text: String,
)

data class LyricsResult(
    val lines: List<LyricLine>,
    val isSynced: Boolean,
)

/**
 * Fetches time-synced LRC lyrics from LRCLIB (free open public API, zero keys).
 */
class LyricsRepository {

    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
        .build()

    // Bounded LRU: parsed LRC timelines are heavy and were previously kept forever.
    private val cacheLock = Any()
    private val cache = object : LinkedHashMap<String, LyricsResult>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LyricsResult>?): Boolean =
            size > MAX_CACHED_LYRICS
    }

    fun clearCache() {
        synchronized(cacheLock) { cache.clear() }
    }

    suspend fun fetchLyrics(title: String, artist: String): LyricsResult = withContext(Dispatchers.IO) {
        val cleanTitle = cleanTrackMetadata(title)
        val cleanArtist = artist
            .replace(Regex("(?i)\\s+(feat\\.?|ft\\.?).*"), "")
            .substringBefore(",")
            .substringBefore("&")
            .substringBefore("•")
            .trim()
        val key = "$cleanTitle|$cleanArtist"
        synchronized(cacheLock) { cache[key] }?.let { return@withContext it }

        val direct = tryGetExact(cleanTitle, cleanArtist)
            ?: trySearchFallback("$cleanTitle $cleanArtist")
            ?: trySearchFallback(cleanTitle)

        val result = direct ?: LyricsResult(emptyList(), isSynced = false)
        synchronized(cacheLock) { cache[key] = result }
        result
    }

    private fun tryGetExact(title: String, artist: String): LyricsResult? {
        if (title.isBlank()) return null
        return try {
            val t = URLEncoder.encode(title, "UTF-8")
            val a = URLEncoder.encode(artist, "UTF-8")
            val req = Request.Builder()
                .url("https://lrclib.net/api/get?track_name=$t&artist_name=$a")
                .header("User-Agent", "LunarMusic/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                parseLyricsJson(JSONObject(body))
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun trySearchFallback(query: String): LyricsResult? {
        if (query.isBlank()) return null
        return try {
            val q = URLEncoder.encode(query, "UTF-8")
            val req = Request.Builder()
                .url("https://lrclib.net/api/search?q=$q")
                .header("User-Agent", "LunarMusic/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                val arr = JSONArray(body)
                for (i in 0 until minOf(arr.length(), 5)) {
                    val parsed = parseLyricsJson(arr.optJSONObject(i) ?: continue)
                    if (parsed != null && parsed.isSynced) return parsed
                }
                for (i in 0 until minOf(arr.length(), 5)) {
                    val parsed = parseLyricsJson(arr.optJSONObject(i) ?: continue)
                    if (parsed != null) return parsed
                }
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseLyricsJson(obj: JSONObject): LyricsResult? {
        val synced = obj.optString("syncedLyrics", "").trim()
        if (synced.isNotEmpty()) {
            val parsed = parseLrcLines(synced)
            if (parsed.isNotEmpty()) {
                return LyricsResult(parsed, isSynced = true)
            }
        }
        val plain = obj.optString("plainLyrics", "").trim()
        if (plain.isNotEmpty()) {
            val lines = plain.lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .mapIndexed { idx, line -> LyricLine(timestampMs = idx * 3500L, text = line) }
            if (lines.isNotEmpty()) {
                return LyricsResult(lines, isSynced = false)
            }
        }
        return null
    }

    private fun parseLrcLines(lrc: String): List<LyricLine> {
        val regex = Regex("""\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?](.*)""")
        return lrc.lines().mapNotNull { raw ->
            val m = regex.find(raw) ?: return@mapNotNull null
            val min = m.groupValues[1].toLongOrNull() ?: return@mapNotNull null
            val sec = m.groupValues[2].toLongOrNull() ?: return@mapNotNull null
            val fracRaw = m.groupValues[3]
            val millis = when (fracRaw.length) {
                0 -> 0L
                1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                else -> (fracRaw.take(3).toLongOrNull() ?: 0L)
            }
            val text = m.groupValues[4].trim()
            if (text.isEmpty()) return@mapNotNull null
            LyricLine(timestampMs = (min * 60_000L) + (sec * 1_000L) + millis, text = text)
        }.sortedBy { it.timestampMs }
    }

    private fun cleanTrackMetadata(raw: String): String =
        raw.replace(Regex("""\([^)]*\)"""), "")
            .replace(Regex("""\[[^]]*]"""), "")
            .replace(Regex("""\|.*$"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()

    private companion object {
        const val MAX_CACHED_LYRICS = 48
    }
}
