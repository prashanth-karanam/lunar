package com.lunar.music.sources

import android.util.Base64
import com.lunar.music.model.AudioSource
import com.lunar.music.model.HomeFeedData
import com.lunar.music.model.HomeShelfPlaylist
import com.lunar.music.model.SearchSortMode
import com.lunar.music.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.LinkedHashMap
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.DESKeySpec

/**
 * Unified Multi-Source Ad-Free Audio Resolver & Spotify-Style Feed Engine:
 * 1. JioSaavn Home Charts / Editorial Playlists / 320 -> 160 -> 96 kbps streams
 * 2. YouTube Music (music.youtube.com InnerTube WEB_REMIX -> iOS high-bitrate audio)
 * 3. YouTube Audio Covers / Mixes / Lofi (youtube.com InnerTube -> iOS audio + Piped fallback)
 * 4. Local MediaStore (FLAC / MP3 / M4A / Opus)
 */
class UnifiedStreamResolver {

    private val client = OkHttpClient.Builder()
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(7, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=UTF-8".toMediaType()

    private data class ResolvedAudio(
        val primaryUrl: String,
        val fallbackUrls: List<String>,
        val bitrateLabel: String,
        val cachedAtMs: Long = System.currentTimeMillis(),
    )

    // Bounded LRU. This map used to grow for every track ever resolved in the process
    // lifetime, pinning signed CDN URLs (and their query strings) in RAM forever.
    private val streamCacheLock = Any()
    private val streamCache = object : LinkedHashMap<String, ResolvedAudio>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ResolvedAudio>?): Boolean =
            size > MAX_STREAM_CACHE_ENTRIES
    }

    private val pipedInstances = listOf(
        "https://pipedapi.kavin.rocks",
        "https://pipedapi.tokhmi.xyz",
        "https://pipedapi.adminforge.de",
    )

    // -------------------------------------------------------------------------
    // Spotify-Style Home Feed & Editorial Charts
    // -------------------------------------------------------------------------
    suspend fun fetchHomeFeed(moodFilter: String): HomeFeedData = coroutineScope {
        try {
            val launchDeferred = async { fetchSaavnLaunchPlaylists() }
            val trendingQuery = when (moodFilter) {
                "Lo-Fi & Chill" -> "lofi chill late night beats"
                "Telugu & India" -> "telugu latest hit songs"
                "Global Hits" -> "global top english pop hits"
                "Phonk & Gym" -> "phonk workout gym motivation"
                else -> "top trending hits 2026"
            }
            val chillQuery = when (moodFilter) {
                "Phonk & Gym" -> "high energy remix gym music"
                "Global Hits" -> "chill r&b pop hits"
                else -> "late night acoustic chill songs"
            }

            val ytTrendingDef = async { searchYouTubeMusicSongs(trendingQuery) }
            val saavnQuickDef = async { searchJioSaavn(trendingQuery) }
            val chillDef = async { searchYouTubeMusicSongs(chillQuery) }

            val playlists = launchDeferred.await()
            val firstChartTracks = playlists.firstOrNull()?.let {
                fetchSaavnPlaylistTracks(it.queryOrListId)
            } ?: emptyList()

            val ytTrending = ytTrendingDef.await()
            val saavnQuick = saavnQuickDef.await()
            val chill = chillDef.await()

            val quickPicks = sortTracksByPopularity(
                (ytTrending.take(6) + saavnQuick.take(6) + firstChartTracks.take(6))
                    .distinctBy { canonicalTrackKey(it) }
            ).take(6)

            val trendingShelf = sortTracksByPopularity(
                (firstChartTracks.take(10) + ytTrending + saavnQuick)
                    .distinctBy { canonicalTrackKey(it) }
            ).take(14)

            val chillShelf = sortTracksByPopularity(
                chill.distinctBy { canonicalTrackKey(it) }
            ).take(12)

            HomeFeedData(
                quickPicks = quickPicks,
                editorialPlaylists = playlists,
                trendingTracks = trendingShelf,
                chillTracks = chillShelf,
                isLoading = false,
                errorNote = if (quickPicks.isEmpty() && playlists.isEmpty()) {
                    "Connect to the internet to browse trending streams"
                } else null,
            )
        } catch (e: Exception) {
            HomeFeedData(isLoading = false, errorNote = e.message ?: "Feed unavailable")
        }
    }

    private suspend fun fetchSaavnLaunchPlaylists(): List<HomeShelfPlaylist> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("https://www.jiosaavn.com/api.php?__call=webapi.getLaunchData&_format=json&_marker=0&ctx=web6dot0")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) Lunar/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val raw = resp.body?.string() ?: return@withContext emptyList()
                val root = JSONObject(raw)
                val out = mutableListOf<HomeShelfPlaylist>()

                val charts = root.optJSONArray("charts") ?: JSONArray()
                for (i in 0 until minOf(charts.length(), 8)) {
                    val obj = charts.optJSONObject(i) ?: continue
                    val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val title = decodeHtmlEntities(obj.optString("title", "Top Chart"))
                    val count = obj.optString("count", "")
                    val sub = if (count.isNotBlank()) "Chart • $count tracks" else "Top Chart"
                    val img = obj.optString("image").replace("150x150", "500x500").takeIf { it.isNotBlank() }
                    out += HomeShelfPlaylist(
                        id = "chart:$id",
                        title = title,
                        subtitle = sub,
                        imageUrl = img,
                        sourceType = "saavn_playlist",
                        queryOrListId = id,
                    )
                }

                val topPlaylists = root.optJSONArray("top_playlists") ?: JSONArray()
                for (i in 0 until minOf(topPlaylists.length(), 10)) {
                    val obj = topPlaylists.optJSONObject(i) ?: continue
                    val id = obj.optString("listid").takeIf { it.isNotBlank() } ?: continue
                    val title = decodeHtmlEntities(obj.optString("listname", "Featured Playlist"))
                    val sub = decodeHtmlEntities(obj.optString("secondary_subtitle", "Curated Mix"))
                        .ifBlank { "Curated Mix" }
                    val img = obj.optString("image").replace("150x150", "500x500").takeIf { it.isNotBlank() }
                    out += HomeShelfPlaylist(
                        id = "pl:$id",
                        title = title,
                        subtitle = sub,
                        imageUrl = img,
                        sourceType = "saavn_playlist",
                        queryOrListId = id,
                    )
                }
                out.distinctBy { it.queryOrListId }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun fetchSaavnPlaylistTracks(listId: String): List<Track> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("https://www.jiosaavn.com/api.php?__call=playlist.getDetails&_format=json&_marker=0&ctx=web6dot0&listid=$listId")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) Lunar/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val raw = resp.body?.string() ?: return@withContext emptyList()
                val songs = JSONObject(raw).optJSONArray("songs") ?: return@withContext emptyList()
                buildList {
                    for (i in 0 until songs.length()) {
                        songs.optJSONObject(i)?.let { obj ->
                            parseSaavnSongJson(obj, "saavn_pl_$i")?.let(::add)
                        }
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    // -------------------------------------------------------------------------
    // Unified Search & Stream Resolution
    // -------------------------------------------------------------------------
    suspend fun searchAll(
        query: String,
        localTracks: List<Track>,
        sortMode: SearchSortMode = SearchSortMode.SMART_POPULAR,
    ): List<Track> = coroutineScope {
        val clean = query.trim()
        if (clean.isEmpty()) return@coroutineScope localTracks

        val ytMixFirst = preferYouTubeMixFirst(clean)

        val localDeferred = async(Dispatchers.Default) {
            localTracks.filter {
                it.title.contains(clean, ignoreCase = true) ||
                    it.artist.contains(clean, ignoreCase = true) ||
                    it.album.contains(clean, ignoreCase = true)
            }
        }
        val ytMusicDeferred = async { searchYouTubeMusicSongs(clean) }
        val saavnDeferred = async { searchJioSaavn(clean) }
        val ytVideoDeferred = async { searchYouTubeTracks(clean) }

        val local = localDeferred.await()
        val ytMusic = ytMusicDeferred.await()
        val saavn = saavnDeferred.await()
        val ytVideos = ytVideoDeferred.await()

        val orderedOnline = if (ytMixFirst) {
            ytVideos + ytMusic + saavn
        } else {
            ytMusic + saavn + ytVideos
        }
        val combined = (orderedOnline + local).distinctBy { it.id }
        sortSearchTracks(combined, clean, sortMode)
    }

    fun sortSearchTracks(
        tracks: List<Track>,
        query: String,
        sortMode: SearchSortMode,
    ): List<Track> = when (sortMode) {
        SearchSortMode.RELEVANCE -> tracks
        SearchSortMode.MOST_PLAYED -> tracks.sortedWith(
            compareByDescending<Track> { it.playCount }
                .thenByDescending { it.isVerifiedArtist }
        )
        SearchSortMode.SMART_POPULAR -> rankTracksSmartPopular(tracks, query)
    }

    private fun sortTracksByPopularity(tracks: List<Track>): List<Track> =
        tracks.sortedWith(
            compareByDescending<Track> { it.playCount }
                .thenByDescending { it.isVerifiedArtist }
        )

    private fun rankTracksSmartPopular(tracks: List<Track>, query: String): List<Track> {
        val terms = query.lowercase(Locale.ROOT)
            .split(Regex("\\s+"))
            .filter { it.length >= 2 }

        val deduped = tracks
            .groupBy { canonicalTrackKey(it) }
            .values
            .map { group ->
                group.maxWith(
                    compareBy<Track> { it.playCount > 0L }
                        .thenBy { it.playCount }
                        .thenBy { if (it.source == AudioSource.YT_MUSIC || it.source == AudioSource.JIOSAAVN) 1 else 0 }
                )
            }

        val preferLong = preferYouTubeMixFirst(query)
        return deduped.sortedByDescending { track ->
            val titleLow = track.title.lowercase(Locale.ROOT)
            val artistLow = track.artist.lowercase(Locale.ROOT)
            val matchHits = terms.count { titleLow.contains(it) || artistLow.contains(it) }
            val matchRatio = if (terms.isNotEmpty()) matchHits.toDouble() / terms.size.toDouble() else 1.0
            val titleExactBonus = if (query.isNotBlank() && titleLow.contains(query.lowercase(Locale.ROOT))) 14.0 else 0.0
            val popScore = if (track.playCount > 0L) kotlin.math.log10(track.playCount.toDouble() + 10.0) * 18.0 else 0.0
            val verifiedBonus = if (track.isVerifiedArtist) 10.0 else 0.0
            val audioSourceBonus = when (track.source) {
                AudioSource.YT_MUSIC, AudioSource.JIOSAAVN -> 10.0
                AudioSource.YOUTUBE -> 0.0
                AudioSource.LOCAL -> 4.0
            }
            // Demote ultra-long compilation mixes (> 15 min) unless user explicitly searched mix/1hr/lofi/playlist
            val compilationPenalty = if (!preferLong && track.durationMs > 15 * 60_000L) -85.0 else 0.0
            (matchRatio * 24.0) + titleExactBonus + popScore + verifiedBonus + audioSourceBonus + compilationPenalty
        }
    }

    private fun canonicalTrackKey(track: Track): String {
        val cleanTitle = track.title.lowercase(Locale.ROOT)
            .replace(Regex("\\([^)]*\\)|\\[[^\\]]*\\]"), " ")
            .replace(Regex("[^a-z0-9]"), "")
        val firstArtist = track.artist.lowercase(Locale.ROOT)
            .substringBefore(",")
            .substringBefore("&")
            .substringBefore("feat")
            .replace(Regex("[^a-z0-9]"), "")
            .take(16)
        return "${cleanTitle}_$firstArtist"
    }

    suspend fun fetchRadioRecommendations(seedTrack: Track, excludeIds: Set<String>): List<Track> =
        coroutineScope {
            val cleanArtist = seedTrack.artist.substringBefore(",").substringBefore("•").trim()
            val query = if (cleanArtist.isNotBlank() && !cleanArtist.equals("Unknown Artist", true)) {
                "$cleanArtist top hits songs"
            } else {
                "${seedTrack.title} similar songs"
            }
            val ytDef = async { searchYouTubeMusicSongs(query) }
            val saavnDef = async { searchJioSaavn(query) }
            (ytDef.await() + saavnDef.await())
                .distinctBy { it.id }
                .filter { it.id !in excludeIds }
                .take(10)
        }

    suspend fun resolvePlayableUri(track: Track): Track = withContext(Dispatchers.IO) {
        if (track.source == AudioSource.LOCAL || track.mediaUri.startsWith("http")) {
            return@withContext track
        }
        val videoId = track.streamResolveId
        if (!videoId.isNullOrBlank() &&
            (track.source == AudioSource.YT_MUSIC || track.source == AudioSource.YOUTUBE)
        ) {
            val cached = cacheGet(videoId)?.takeIf {
                System.currentTimeMillis() - it.cachedAtMs < 30 * 60 * 1000L
            }
            val resolved = cached
                ?: resolveYouTubeAudioInnerTube(videoId)
                ?: resolvePipedAudioFallback(videoId)

            if (resolved != null && resolved.primaryUrl.isNotBlank()) {
                cachePut(videoId, resolved)
                return@withContext track.copy(
                    mediaUri = resolved.primaryUrl,
                    fallbackUris = resolved.fallbackUrls,
                    bitrateLabel = resolved.bitrateLabel,
                )
            }
        }
        track
    }

    private fun preferYouTubeMixFirst(query: String): Boolean {
        val q = " ${query.lowercase(Locale.ROOT)} "
        return Regex(
            """\b(cover|1\s*hr|1hr|1\s*hrs|1\s*hour|hours?|phonk|lofi|lo-fi|slowed|reverb|mashup|nightcore|8d|16d|remix|mix|bgm|live|unplugged|acoustic|concert|karaoke|instrumental|youtube|yt)\b"""
        ).containsMatchIn(q)
    }

    private suspend fun searchYouTubeMusicSongs(query: String): List<Track> = withContext(Dispatchers.IO) {
        try {
            val clientObj = JSONObject().apply {
                put("clientName", "WEB_REMIX")
                put("clientVersion", "1.20241127.01.00")
                put("hl", "en")
                put("gl", "IN")
            }
            val body = JSONObject().apply {
                put("context", JSONObject().put("client", clientObj))
                put("query", query)
                put("params", "EgWKAQIIAWoKEAMQBBAJEAoQBQ%3D%3D")
            }
            val req = Request.Builder()
                .url("https://music.youtube.com/youtubei/v1/search?prettyPrint=false")
                .post(body.toString().toRequestBody(jsonMediaType))
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                .header("Origin", "https://music.youtube.com")
                .header("Referer", "https://music.youtube.com/")
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val raw = resp.body?.string() ?: return@withContext emptyList()
                val out = mutableListOf<Track>()
                collectYtMusicItems(JSONObject(raw), out)
                out
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun collectYtMusicItems(node: Any?, out: MutableList<Track>) {
        if (node == null || out.size >= 14) return
        when (node) {
            is JSONObject -> {
                if (node.has("musicResponsiveListItemRenderer")) {
                    parseYtMusicRenderer(node.optJSONObject("musicResponsiveListItemRenderer"))?.let {
                        out += it
                    }
                    return
                }
                val names = node.names() ?: return
                for (i in 0 until names.length()) {
                    if (out.size >= 14) break
                    collectYtMusicItems(node.opt(names.optString(i)), out)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    if (out.size >= 14) break
                    collectYtMusicItems(node.opt(i), out)
                }
            }
        }
    }

    private fun parseYtMusicRenderer(renderer: JSONObject?): Track? {
        if (renderer == null) return null
        val vid = renderer.optJSONObject("playlistItemData")?.optString("videoId")?.takeIf { it.isNotBlank() }
            ?: renderer.optJSONObject("overlay")
                ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                ?.optJSONObject("content")
                ?.optJSONObject("musicPlayButtonRenderer")
                ?.optJSONObject("playNavigationEndpoint")
                ?.optJSONObject("watchEndpoint")
                ?.optString("videoId")
                ?.takeIf { it.isNotBlank() }
            ?: return null

        val flexCols = renderer.optJSONArray("flexColumns") ?: return null
        val title = flexCols.optJSONObject(0)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")
            ?.let { extractRunsText(it) }
            ?.trim()
            ?.takeIf { it.isNotBlank() } ?: return null

        val subLine = flexCols.optJSONObject(1)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")
            ?.let { extractRunsText(it) }
            ?.trim()
            .orEmpty()

        val parts = subLine.split("•").map { it.trim() }.filter { it.isNotEmpty() }
        val nonDurParts = parts.filter { !it.equals("Song", true) && !it.equals("Video", true) && !it.contains(":") }
        val artist = nonDurParts.firstOrNull() ?: "Unknown Artist"
        val album = nonDurParts.getOrNull(1)
            ?.takeIf { !it.contains("play", true) && !it.contains("view", true) }
            ?: ""
        val durText = parts.lastOrNull { it.contains(":") } ?: ""
        val durSec = parseDurationTextToSec(durText)

        var plays = 0L
        for (idx in 1 until flexCols.length()) {
            val colTxt = flexCols.optJSONObject(idx)
                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")
                ?.let { extractRunsText(it) }
                .orEmpty()
            val parsed = parseCompactMetricCount(colTxt)
            if (parsed > plays) plays = parsed
        }

        val thumbRaw = renderer.optJSONObject("thumbnail")
            ?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails")
            ?.let { arr ->
                if (arr.length() > 0) arr.optJSONObject(arr.length() - 1)?.optString("url") else null
            }
        val hqThumb = thumbRaw
            ?.replace(Regex("=w\\d+-h\\d+"), "=w544-h544")
            ?.takeIf { it.isNotBlank() }
            ?: "https://i.ytimg.com/vi/$vid/hqdefault.jpg"

        return Track(
            id = "ytm:$vid",
            title = decodeHtmlEntities(title),
            artist = decodeHtmlEntities(artist),
            album = decodeHtmlEntities(album),
            durationMs = durSec * 1000L,
            source = AudioSource.YT_MUSIC,
            mediaUri = "",
            artworkUri = hqThumb,
            bitrateLabel = "Hi-Fi AAC",
            streamResolveId = vid,
            playCount = plays,
            isVerifiedArtist = true,
        )
    }

    private suspend fun searchYouTubeTracks(query: String): List<Track> = withContext(Dispatchers.IO) {
        try {
            val clientObj = JSONObject().apply {
                put("clientName", "WEB")
                put("clientVersion", "2.20241126.01.00")
                put("hl", "en")
                put("gl", "IN")
            }
            val body = JSONObject().apply {
                put("context", JSONObject().put("client", clientObj))
                put("query", query)
            }
            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
                .post(body.toString().toRequestBody(jsonMediaType))
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val raw = resp.body?.string() ?: return@withContext emptyList()
                val out = mutableListOf<Track>()
                collectYtVideoRenderers(JSONObject(raw), out)
                if (out.isNotEmpty()) return@withContext out
            }
        } catch (_: Exception) {
        }
        searchPipedFallback(query)
    }

    private fun collectYtVideoRenderers(node: Any?, out: MutableList<Track>) {
        if (node == null || out.size >= 14) return
        when (node) {
            is JSONObject -> {
                if (node.has("videoRenderer")) {
                    val vr = node.optJSONObject("videoRenderer")
                    if (vr != null) {
                        val vid = vr.optString("videoId", "")
                        val title = decodeHtmlEntities(extractRunsText(vr.optJSONObject("title"))).trim()
                        val owner = decodeHtmlEntities(extractRunsText(vr.optJSONObject("ownerText"))).trim()
                            .ifEmpty { "Unknown Artist" }
                        val durSec = parseDurationTextToSec(extractRunsText(vr.optJSONObject("lengthText")))
                        val viewsText = extractRunsText(vr.optJSONObject("viewCountText"))
                            .ifBlank { extractRunsText(vr.optJSONObject("shortViewCountText")) }
                        val views = parseCompactMetricCount(viewsText)
                        val badges = vr.optJSONArray("ownerBadges")
                        var verified = false
                        if (badges != null) {
                            for (b in 0 until badges.length()) {
                                val style = badges.optJSONObject(b)
                                    ?.optJSONObject("metadataBadgeRenderer")
                                    ?.optString("style", "")
                                    .orEmpty()
                                if (style.contains("VERIFIED")) verified = true
                            }
                        }
                        if (vid.isNotEmpty() && title.isNotEmpty() && (durSec == 0L || durSec >= 20L)) {
                            out += Track(
                                id = "yt:$vid",
                                title = title,
                                artist = owner,
                                album = "",
                                durationMs = durSec * 1000L,
                                source = AudioSource.YOUTUBE,
                                mediaUri = "",
                                artworkUri = "https://i.ytimg.com/vi/$vid/hqdefault.jpg",
                                bitrateLabel = "Hi-Fi Audio",
                                streamResolveId = vid,
                                playCount = views,
                                isVerifiedArtist = verified,
                            )
                        }
                    }
                    return
                }
                val names = node.names() ?: return
                for (i in 0 until names.length()) {
                    if (out.size >= 14) break
                    collectYtVideoRenderers(node.opt(names.optString(i)), out)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    if (out.size >= 14) break
                    collectYtVideoRenderers(node.opt(i), out)
                }
            }
        }
    }

    private fun resolveYouTubeAudioInnerTube(videoId: String): ResolvedAudio? {
        try {
            val clientObj = JSONObject().apply {
                put("clientName", "IOS")
                put("clientVersion", "20.10.4")
                put("deviceMake", "Apple")
                put("deviceModel", "iPhone16,2")
                put("hl", "en")
                put("gl", "IN")
            }
            val body = JSONObject().apply {
                put("context", JSONObject().put("client", clientObj))
                put("videoId", videoId)
                put("contentCheckOk", true)
                put("racyCheckOk", true)
            }
            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                .post(body.toString().toRequestBody(jsonMediaType))
                .header(
                    "User-Agent",
                    "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
                )
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val raw = resp.body?.string() ?: return null
                val root = JSONObject(raw)
                val status = root.optJSONObject("playabilityStatus")?.optString("status", "")
                if (!status.equals("OK", ignoreCase = true)) return null
                val sd = root.optJSONObject("streamingData") ?: return null

                data class Candidate(val url: String, val score: Int, val kbps: Int, val codec: String)
                val candidates = mutableListOf<Candidate>()

                listOf(sd.optJSONArray("adaptiveFormats"), sd.optJSONArray("formats")).forEach { arr ->
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val fmt = arr.optJSONObject(i) ?: continue
                            val u = fmt.optString("url", "")
                            val mime = fmt.optString("mimeType", "").lowercase(Locale.ROOT)
                            val brate = fmt.optInt("bitrate", 0)
                            if (u.startsWith("http") && mime.contains("audio/")) {
                                val mp4Bonus = if (mime.contains("audio/mp4")) 100_000 else 0
                                val label = if (mime.contains("opus") || mime.contains("webm")) "Opus" else "AAC"
                                candidates += Candidate(u, brate + mp4Bonus, (brate / 1000).coerceAtLeast(64), label)
                            }
                        }
                    }
                }
                val sorted = candidates.sortedByDescending { it.score }
                val best = sorted.firstOrNull() ?: return null
                return ResolvedAudio(
                    primaryUrl = best.url,
                    fallbackUrls = sorted.drop(1).map { it.url }.take(3),
                    bitrateLabel = "${best.codec} ${best.kbps}k",
                )
            }
        } catch (_: Exception) {
            return null
        }
    }

    private suspend fun searchJioSaavn(query: String): List<Track> = withContext(Dispatchers.IO) {
        try {
            val enc = URLEncoder.encode(query, "UTF-8")
            val url =
                "https://www.jiosaavn.com/api.php?__call=search.getResults&_format=json&_marker=0&ctx=web6dot0&n=16&p=1&q=$enc"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) Lunar/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val body = resp.body?.string() ?: return@withContext emptyList()
                val results = JSONObject(body).optJSONArray("results") ?: return@withContext emptyList()
                buildList {
                    for (i in 0 until results.length()) {
                        results.optJSONObject(i)?.let { obj ->
                            parseSaavnSongJson(obj, "saavn_$i")?.let(::add)
                        }
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseSaavnSongJson(obj: JSONObject, fallbackId: String): Track? {
        val more = obj.optJSONObject("more_info")
        val encMedia = more?.optString("encrypted_media_url")?.takeIf { it.isNotBlank() }
            ?: obj.optString("encrypted_media_url")
        if (encMedia.isBlank()) return null

        val has320 = obj.optString("320kbps").equals("true", true) ||
            obj.optBoolean("320kbps", false) ||
            more?.optString("320kbps").equals("true", true) ||
            more?.optBoolean("320kbps", false) == true

        val s320 = if (has320) decryptSaavnUrl(encMedia, true, 320) else ""
        val s160 = decryptSaavnUrl(encMedia, has320, 160)
        val s96 = decryptSaavnUrl(encMedia, has320, 96)
        val urls = listOf(s320, s160, s96).filter { it.isNotBlank() }.distinct()
        val primary = urls.firstOrNull() ?: return null

        val id = obj.optString("id", fallbackId)
        val title = decodeHtmlEntities(obj.optString("song", obj.optString("title", "Unknown")))
        val artist = decodeHtmlEntities(
            obj.optString("primary_artists")
                .takeIf { it.isNotBlank() }
                ?: more?.optJSONObject("artistMap")
                    ?.optJSONArray("primary_artists")
                    ?.let { arr ->
                        (0 until arr.length()).mapNotNull { idx ->
                            arr.optJSONObject(idx)?.optString("name")
                        }.joinToString(", ")
                    }
                    ?.takeIf { it.isNotBlank() }
                ?: obj.optString("singers").takeIf { it.isNotBlank() }
                ?: obj.optString("subtitle", "Unknown Artist")
        )
        val album = decodeHtmlEntities(more?.optString("album") ?: obj.optString("album", ""))
        val durSec = more?.optString("duration")?.toLongOrNull()
            ?: obj.optString("duration").toLongOrNull() ?: 0L
        val playCount = obj.optString("play_count")
            .replace(",", "")
            .toLongOrNull()
            ?: more?.optString("play_count")?.replace(",", "")?.toLongOrNull()
            ?: 0L
        val art = obj.optString("image")
            .replace("-150x150.", "-500x500.")
            .replace("150x150", "500x500")
            .takeIf { it.isNotBlank() }

        return Track(
            id = "saavn:$id",
            title = title,
            artist = artist,
            album = album,
            durationMs = durSec * 1000L,
            source = AudioSource.JIOSAAVN,
            mediaUri = primary,
            fallbackUris = urls.drop(1),
            artworkUri = art,
            bitrateLabel = if (s320.isNotBlank()) "320 kbps" else "160 kbps",
            playCount = playCount,
            isVerifiedArtist = playCount >= 500_000L,
        )
    }

    private fun decryptSaavnUrl(encrypted: String, is320: Boolean, targetBitrate: Int): String {
        return try {
            val keySpec = DESKeySpec("38346591".toByteArray(Charsets.UTF_8))
            val key = SecretKeyFactory.getInstance("DES").generateSecret(keySpec)
            val cipher = Cipher.getInstance("DES/ECB/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, key)
            val decoded = Base64.decode(encrypted.trim(), Base64.DEFAULT)
            var plain = String(cipher.doFinal(decoded), Charsets.UTF_8).trim()
            if (plain.startsWith("http://")) {
                plain = "https://" + plain.substring(7)
            }
            val kbps = if (targetBitrate == 320 && !is320) 160 else targetBitrate
            when (kbps) {
                320 -> plain.replace("_96.mp4", "_320.mp4").replace("_160.mp4", "_320.mp4")
                160 -> plain.replace("_96.mp4", "_160.mp4").replace("_320.mp4", "_160.mp4")
                else -> plain.replace("_320.mp4", "_96.mp4").replace("_160.mp4", "_96.mp4")
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun searchPipedFallback(query: String): List<Track> {
        val enc = URLEncoder.encode(query, "UTF-8")
        for (base in pipedInstances) {
            try {
                val req = Request.Builder()
                    .url("$base/search?q=$enc&filter=music_songs")
                    .header("User-Agent", "LunarMusic/1.0")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val body = resp.body?.string() ?: return@use
                    val items = JSONObject(body).optJSONArray("items") ?: JSONArray()
                    val parsed = buildList {
                        for (i in 0 until minOf(items.length(), 10)) {
                            val obj = items.optJSONObject(i) ?: continue
                            val videoId = obj.optString("url").substringAfter("v=", "")
                            if (videoId.isNotBlank()) {
                                add(
                                    Track(
                                        id = "yt:$videoId",
                                        title = obj.optString("title", "Audio Track"),
                                        artist = obj.optString("uploaderName", "Unknown Artist"),
                                        album = "",
                                        durationMs = obj.optLong("duration", 0L).coerceAtLeast(0L) * 1000L,
                                        source = AudioSource.YOUTUBE,
                                        mediaUri = "",
                                        artworkUri = obj.optString("thumbnail").takeIf { it.isNotBlank() },
                                        bitrateLabel = "Hi-Fi Audio",
                                        streamResolveId = videoId,
                                        playCount = obj.optLong("views", 0L).coerceAtLeast(0L),
                                    )
                                )
                            }
                        }
                    }
                    if (parsed.isNotEmpty()) return parsed
                }
            } catch (_: Exception) {
            }
        }
        return emptyList()
    }

    private fun resolvePipedAudioFallback(videoId: String): ResolvedAudio? {
        for (base in pipedInstances) {
            try {
                val req = Request.Builder()
                    .url("$base/streams/$videoId")
                    .header("User-Agent", "LunarMusic/1.0")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val body = resp.body?.string() ?: return@use
                    val streams = JSONObject(body).optJSONArray("audioStreams") ?: return@use
                    val urls = mutableListOf<Pair<Int, String>>()
                    for (i in 0 until streams.length()) {
                        val s = streams.optJSONObject(i) ?: continue
                        val url = s.optString("url").takeIf { it.startsWith("http") } ?: continue
                        val mime = s.optString("mimeType")
                        val bitrate = s.optInt("bitrate", 0)
                        val bonus = if (mime.contains("mp4", true)) 50_000 else 0
                        urls += (bitrate + bonus) to url
                    }
                    val sorted = urls.sortedByDescending { it.first }
                    val best = sorted.firstOrNull() ?: return@use
                    return ResolvedAudio(
                        primaryUrl = best.second,
                        fallbackUrls = sorted.drop(1).map { it.second }.take(2),
                        bitrateLabel = "Audio HQ",
                    )
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun extractRunsText(obj: JSONObject?): String {
        if (obj == null) return ""
        if (obj.has("simpleText")) return obj.optString("simpleText", "")
        val runs = obj.optJSONArray("runs") ?: return ""
        return buildString {
            for (i in 0 until runs.length()) {
                runs.optJSONObject(i)?.optString("text")?.let { append(it) }
            }
        }
    }

    private fun parseDurationTextToSec(durText: String): Long {
        if (durText.isBlank()) return 0L
        return try {
            var sec = 0L
            for (part in durText.trim().split(":")) {
                val clean = part.replace(Regex("[^0-9]"), "")
                if (clean.isNotEmpty()) {
                    sec = sec * 60L + clean.toLong()
                }
            }
            sec
        } catch (_: Exception) {
            0L
        }
    }

    private fun cacheGet(key: String): ResolvedAudio? = synchronized(streamCacheLock) { streamCache[key] }

    private fun cachePut(key: String, value: ResolvedAudio) {
        synchronized(streamCacheLock) { streamCache[key] = value }
    }

    /**
     * Drops every resolved stream URL. Cheap to rebuild on the next play, expensive to keep
     * resident when the system is asking for memory.
     */
    fun clearTransientCaches() {
        synchronized(streamCacheLock) { streamCache.clear() }
    }

    private fun parseCompactMetricCount(text: String): Long {
        if (text.isBlank()) return 0L
        val trimmed = text.trim()
        // Compact formats: "5.7B plays", "445M views", "8.1M plays", "420K views"
        val compact = Regex("([0-9]+(?:\\.[0-9]+)?)\\s*([KMBkmb])\\b").find(trimmed)
        if (compact != null) {
            val value = compact.groupValues[1].toDoubleOrNull() ?: return 0L
            val mult = when (compact.groupValues[2].uppercase(Locale.ROOT)) {
                "B" -> 1_000_000_000.0
                "M" -> 1_000_000.0
                "K" -> 1_000.0
                else -> 1.0
            }
            return (value * mult).toLong().coerceAtLeast(0L)
        }
        // Full integer formats: "4,570,717,336 views"
        if (trimmed.contains("view", ignoreCase = true) || trimmed.contains("play", ignoreCase = true)) {
            val digits = Regex("([0-9][0-9,]{2,})").find(trimmed)?.groupValues?.getOrNull(1)
            return digits?.replace(",", "")?.toLongOrNull() ?: 0L
        }
        return 0L
    }

    private fun decodeHtmlEntities(input: String): String =
        input.replace("&quot;", "\"")
            .replace("&amp;", "&")
            .replace("&#039;", "'")
            .replace("&#39;", "'")
            .replace("&apos;", "'")

    private companion object {
        const val MAX_STREAM_CACHE_ENTRIES = 160
    }
}
