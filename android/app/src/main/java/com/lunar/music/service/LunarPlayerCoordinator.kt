package com.lunar.music.service

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.core.content.ContextCompat
import com.lunar.music.audio.LunarAudioEngineController
import com.lunar.music.brain.BrainNextDecision
import com.lunar.music.brain.BrainPlaylistDraft
import com.lunar.music.brain.BrainSnapshot
import com.lunar.music.brain.ExitReason
import com.lunar.music.brain.LunarTelemetryDb
import com.lunar.music.brain.PlaceholderBrain
import com.lunar.music.brain.TelemetryEvent
import com.lunar.music.data.LunarUserStore
import com.lunar.music.model.AwarenessStatus
import com.lunar.music.model.DspSettings
import com.lunar.music.model.HomeFeedData
import com.lunar.music.model.HomeShelfPlaylist
import com.lunar.music.model.PlaybackUiState
import com.lunar.music.model.RepeatMode
import com.lunar.music.model.SearchSortMode
import com.lunar.music.model.SmartSettings
import com.lunar.music.model.SpatialMode
import com.lunar.music.model.Track
import com.lunar.music.sources.LocalLibraryScanner
import com.lunar.music.sources.LyricsRepository
import com.lunar.music.sources.LyricsResult
import com.lunar.music.sources.UnifiedStreamResolver
import com.lunar.music.ui.theme.LunarThemeConfig
import com.lunar.music.ui.theme.LunarThemePreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * Central coordinator connecting Lunar's Rust audio core, multi-source resolver,
 * theme engine, sensors, and the dedicated `brain` placeholder slot.
 */
class LunarPlayerCoordinator(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val userStore = LunarUserStore(appContext)
    val telemetryDb = LunarTelemetryDb(appContext)
    val brain = PlaceholderBrain(telemetryDb)
    val engine = LunarAudioEngineController(appContext)
    private val localScanner = LocalLibraryScanner(appContext)
    private val streamResolver = UnifiedStreamResolver()
    private val lyricsRepo = LyricsRepository()

    private val _playbackState = MutableStateFlow(
        PlaybackUiState(
            dsp = userStore.loadDspSettings(),
            smart = userStore.loadSmartSettings(),
        )
    )
    val playbackState: StateFlow<PlaybackUiState> = _playbackState.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _spectrumBands = MutableStateFlow(List(24) { 0f })
    val spectrumBands: StateFlow<List<Float>> = _spectrumBands.asStateFlow()

    private val _homeFeed = MutableStateFlow(HomeFeedData(isLoading = true))
    val homeFeed: StateFlow<HomeFeedData> = _homeFeed.asStateFlow()

    private val _homeMood = MutableStateFlow("All")
    val homeMood: StateFlow<String> = _homeMood.asStateFlow()

    private val _likedTracks = MutableStateFlow<List<Track>>(emptyList())
    val likedTracks: StateFlow<List<Track>> = _likedTracks.asStateFlow()

    private val _recentTracks = MutableStateFlow<List<Track>>(emptyList())
    val recentTracks: StateFlow<List<Track>> = _recentTracks.asStateFlow()

    private val _openedPlaylist = MutableStateFlow<Pair<HomeShelfPlaylist, List<Track>>?>(null)
    val openedPlaylist: StateFlow<Pair<HomeShelfPlaylist, List<Track>>?> = _openedPlaylist.asStateFlow()

    private val _isLoadingPlaylist = MutableStateFlow(false)
    val isLoadingPlaylist: StateFlow<Boolean> = _isLoadingPlaylist.asStateFlow()

    private val _localLibrary = MutableStateFlow<List<Track>>(emptyList())
    val localLibrary: StateFlow<List<Track>> = _localLibrary.asStateFlow()

    private val _searchResults = MutableStateFlow<List<Track>>(emptyList())
    val searchResults: StateFlow<List<Track>> = _searchResults.asStateFlow()

    private val _searchSortMode = MutableStateFlow(SearchSortMode.SMART_POPULAR)
    val searchSortMode: StateFlow<SearchSortMode> = _searchSortMode.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _themeConfig = MutableStateFlow(userStore.loadThemeConfig())
    val themeConfig: StateFlow<LunarThemeConfig> = _themeConfig.asStateFlow()

    private val _lyricsState = MutableStateFlow(LyricsResult(emptyList(), isSynced = false))
    val lyricsState: StateFlow<LyricsResult> = _lyricsState.asStateFlow()

    private val _isLoadingLyrics = MutableStateFlow(false)
    val isLoadingLyrics: StateFlow<Boolean> = _isLoadingLyrics.asStateFlow()

    private var lyricsJob: Job? = null
    private var radioExtendJob: Job? = null
    private var searchJob: Job? = null
    private var homeFeedJob: Job? = null
    private var playTrackJob: Job? = null
    private var lastRawSearchResults: List<Track> = emptyList()
    private var lastSearchQuery: String = ""
    private val homeFeedCache = LinkedHashMap<String, HomeFeedData>()
    @Volatile
    private var spectrumObserverActive: Boolean = false
    @Volatile
    private var playbackSessionId: Long = 0L

    // Active track pinpoint telemetry counters (forwarded into `brain` slot on exit)
    private var sessionStartWallMs: Long = 0L
    private var accumulatedListenMs: Long = 0L
    private var seekBackCount: Int = 0
    private var seekForwardCount: Int = 0
    private var repeatCount: Int = 0
    private var lastSearchOrigin: String? = null
    private var lastManualQueueAfterTrackId: String? = null
    private var telemetryFinalizedForCurrentTrack: Boolean = true

    private var prebufferingTriggeredForIndex: Int = -1
    private var spectrumJob: Job? = null
    private var sleepFadeJob: Job? = null
    private var faceDownMuted: Boolean = false
    private var lastAudioMotionMs: Long = System.currentTimeMillis()

    init {
        refreshEarphonesConnected()
        startSpectrumMeterLoop()
        scope.launch {
            _likedTracks.value = userStore.loadLikedTracks()
            _recentTracks.value = userStore.loadRecentTracks()
        }
        refreshHomeFeed()
    }

    fun refreshHomeFeed(mood: String = _homeMood.value, forceRefresh: Boolean = false) {
        _homeMood.value = mood
        val cached = if (!forceRefresh) homeFeedCache[mood] else null
        if (cached != null) {
            _homeFeed.value = cached
            return
        }
        homeFeedJob?.cancel()
        homeFeedJob = scope.launch {
            _homeFeed.update { it.copy(isLoading = true, errorNote = null) }
            val feed = streamResolver.fetchHomeFeed(mood)
            if (feed.quickPicks.isNotEmpty() || feed.editorialPlaylists.isNotEmpty()) {
                homeFeedCache[mood] = feed
            }
            _homeFeed.value = feed
        }
    }

    fun openEditorialPlaylist(playlist: HomeShelfPlaylist) {
        scope.launch {
            _isLoadingPlaylist.value = true
            _openedPlaylist.value = playlist to emptyList()
            val tracks = if (playlist.sourceType == "saavn_playlist") {
                streamResolver.fetchSaavnPlaylistTracks(playlist.queryOrListId)
            } else {
                streamResolver.searchAll(playlist.queryOrListId, emptyList())
            }
            _openedPlaylist.value = playlist to tracks
            _isLoadingPlaylist.value = false
        }
    }

    fun closeEditorialPlaylist() {
        _openedPlaylist.value = null
    }

    fun toggleLikeTrack(track: Track) {
        scope.launch {
            userStore.toggleLike(track)
            _likedTracks.value = userStore.loadLikedTracks()
        }
    }

    fun refreshLibrary() {
        scope.launch {
            val scanned = localScanner.scanAudioTracks()
            _localLibrary.value = scanned
        }
    }

    fun searchUnified(query: String) {
        searchJob?.cancel()
        val trimmed = query.trim()
        lastSearchQuery = trimmed
        if (trimmed.isEmpty()) {
            lastRawSearchResults = emptyList()
            _searchResults.value = emptyList()
            _isSearching.value = false
            return
        }
        searchJob = scope.launch {
            _isSearching.value = true
            brain.recordSearch(trimmed, null)
            val raw = streamResolver.searchAll(trimmed, _localLibrary.value, SearchSortMode.RELEVANCE)
            lastRawSearchResults = raw
            _searchResults.value = streamResolver.sortSearchTracks(raw, trimmed, _searchSortMode.value)
            _isSearching.value = false
        }
    }

    fun setSearchSortMode(mode: SearchSortMode) {
        _searchSortMode.value = mode
        if (lastRawSearchResults.isNotEmpty()) {
            _searchResults.value = streamResolver.sortSearchTracks(lastRawSearchResults, lastSearchQuery, mode)
        }
    }

    fun setSpectrumObserverActive(active: Boolean) {
        spectrumObserverActive = active
    }

    fun playTrack(
        track: Track,
        newQueue: List<Track>? = null,
        fromSearchQuery: String? = null,
    ) {
        val requestSession = ++playbackSessionId
        playTrackJob?.cancel()
        playTrackJob = scope.launch {
            finalizeCurrentTrackTelemetry(ExitReason.PAUSED_OR_REPLACED, skipAtMs = _positionMs.value)

            if (!fromSearchQuery.isNullOrBlank()) {
                lastSearchOrigin = fromSearchQuery
                brain.recordSearch(fromSearchQuery, track.id)
            } else {
                lastSearchOrigin = null
            }

            val queue = newQueue ?: _playbackState.value.queue.ifEmpty { listOf(track) }
            val idx = queue.indexOfFirst { it.id == track.id }.let {
                if (it >= 0) it else 0
            }

            _positionMs.value = 0L
            _playbackState.update {
                it.copy(
                    currentTrack = track,
                    queue = if (queue.contains(track)) queue else listOf(track) + queue,
                    queueIndex = idx,
                    isBuffering = true,
                    durationMs = track.durationMs,
                    statusBanner = null,
                )
            }

            val resolved = streamResolver.resolvePlayableUri(track)
            if (requestSession != playbackSessionId) return@launch
            if (resolved.mediaUri.isBlank()) {
                _playbackState.update {
                    it.copy(
                        isBuffering = false,
                        isPlaying = false,
                        statusBanner = "Stream unavailable offline or unreachable",
                    )
                }
                return@launch
            }

            // Update queue item with resolved URI
            _playbackState.update { st ->
                val updatedQueue = st.queue.map { if (it.id == resolved.id) resolved else it }
                st.copy(currentTrack = resolved, queue = updatedQueue)
            }

            scope.launch {
                userStore.recordRecentPlay(resolved)
                _recentTracks.value = userStore.loadRecentTracks()
            }

            fetchLyricsForTrack(resolved)
            maybeExtendRadioQueue(resolved)

            ensureServiceStarted()
            startTrackPlayback(resolved, startAtMs = 0L, existingSession = requestSession)
        }
    }

    private fun startTrackPlayback(
        track: Track,
        startAtMs: Long,
        fallbackIndex: Int = -1,
        resetTelemetry: Boolean = true,
        existingSession: Long = ++playbackSessionId,
    ) {
        val sessionToken = existingSession
        playbackSessionId = sessionToken
        if (resetTelemetry) {
            accumulatedListenMs = 0L
            seekBackCount = 0
            seekForwardCount = 0
            repeatCount = 0
            telemetryFinalizedForCurrentTrack = false
        }
        sessionStartWallMs = System.currentTimeMillis()
        prebufferingTriggeredForIndex = -1

        val activeUri = if (fallbackIndex < 0) track.mediaUri else track.fallbackUris.getOrElse(fallbackIndex) { "" }
        if (activeUri.isBlank()) {
            _playbackState.update {
                it.copy(isBuffering = false, isPlaying = false, statusBanner = "Stream unavailable")
            }
            return
        }

        val dsp = _playbackState.value.dsp
        engine.playUriImmediate(
            mediaUri = activeUri,
            startAtMs = startAtMs,
            dsp = dsp,
            onDurationKnown = { dur ->
                if (sessionToken != playbackSessionId) return@playUriImmediate
                _playbackState.update { it.copy(durationMs = dur.coerceAtLeast(it.durationMs)) }
            },
            onProgressSampled = { pos ->
                if (sessionToken != playbackSessionId) return@playUriImmediate
                _positionMs.value = pos
                val st = _playbackState.value
                if (st.isBuffering || st.aaudioActive != engine.usingAAudio) {
                    _playbackState.update { cur ->
                        cur.copy(isBuffering = false, aaudioActive = engine.usingAAudio)
                    }
                }
            },
            onNearEndForCrossfade = {
                if (sessionToken == playbackSessionId) {
                    triggerPrebufferNextForCrossfade(sessionToken)
                }
            },
            onCompleted = {
                if (sessionToken == playbackSessionId) {
                    scope.launch {
                        if (sessionToken == playbackSessionId) {
                            onTrackFinishedNormally()
                        }
                    }
                }
            },
            onError = { msg ->
                if (sessionToken != playbackSessionId) return@playUriImmediate
                val nextFallback = fallbackIndex + 1
                if (nextFallback < track.fallbackUris.size) {
                    scope.launch {
                        if (sessionToken == playbackSessionId) {
                            startTrackPlayback(track, startAtMs, nextFallback, resetTelemetry = false, existingSession = sessionToken)
                        }
                    }
                } else {
                    _playbackState.update {
                        it.copy(isBuffering = false, isPlaying = false, statusBanner = msg)
                    }
                }
            },
        )
        _playbackState.update {
            it.copy(isPlaying = true, isBuffering = false, aaudioActive = engine.usingAAudio)
        }
        LunarPlaybackService.notifyStateChanged(appContext)
    }

    private fun triggerPrebufferNextForCrossfade(expectedSession: Long) {
        val st = _playbackState.value
        val nextIdx = st.queueIndex + 1
        if (nextIdx !in st.queue.indices || prebufferingTriggeredForIndex == nextIdx) return
        prebufferingTriggeredForIndex = nextIdx

        val nextTrack = st.queue[nextIdx]
        scope.launch {
            if (expectedSession != playbackSessionId) return@launch
            val resolved = streamResolver.resolvePlayableUri(nextTrack)
            if (expectedSession != playbackSessionId || resolved.mediaUri.isBlank()) return@launch
            val nextSession = ++playbackSessionId
            engine.prebufferAndCrossfadeNext(
                mediaUri = resolved.mediaUri,
                dsp = st.dsp,
                onDurationKnown = { dur ->
                    if (nextSession == playbackSessionId) {
                        _playbackState.update { cur -> cur.copy(durationMs = dur) }
                    }
                },
                onProgressSampled = { pos ->
                    if (nextSession == playbackSessionId) {
                        _positionMs.value = pos
                    }
                },
                onNearEndForCrossfade = {
                    if (nextSession == playbackSessionId) {
                        triggerPrebufferNextForCrossfade(nextSession)
                    }
                },
                onCompleted = {
                    if (nextSession == playbackSessionId) {
                        scope.launch {
                            if (nextSession == playbackSessionId) {
                                onTrackFinishedNormally()
                            }
                        }
                    }
                },
                onError = {},
            )
            finalizeCurrentTrackTelemetry(ExitReason.AUTO_CROSSFADE, skipAtMs = null)
            sessionStartWallMs = System.currentTimeMillis()
            accumulatedListenMs = 0L
            seekBackCount = 0
            seekForwardCount = 0
            repeatCount = 0
            telemetryFinalizedForCurrentTrack = false
            _positionMs.value = 0L
            _playbackState.update { cur ->
                cur.copy(
                    currentTrack = resolved,
                    queueIndex = nextIdx,
                    durationMs = resolved.durationMs,
                )
            }
            fetchLyricsForTrack(resolved)
            maybeExtendRadioQueue(resolved)
            LunarPlaybackService.notifyStateChanged(appContext)
        }
    }

    private suspend fun onTrackFinishedNormally() {
        val st = _playbackState.value
        val curTrack = st.currentTrack
        if (st.repeatMode == RepeatMode.ONE && curTrack != null) {
            repeatCount++
            startTrackPlayback(curTrack, startAtMs = 0L, resetTelemetry = false)
            return
        }
        finalizeCurrentTrackTelemetry(ExitReason.COMPLETED, skipAtMs = null)
        advanceToNextInQueueOrBrain()
    }

    private suspend fun advanceToNextInQueueOrBrain() {
        val st = _playbackState.value
        if (st.shuffleEnabled && st.queue.size > 1) {
            val choices = st.queue.indices.filter { it != st.queueIndex }
            val pick = choices.randomOrNull()
            if (pick != null) {
                playTrack(st.queue[pick], st.queue)
                return
            }
        }
        val nextIdx = st.queueIndex + 1
        if (nextIdx in st.queue.indices) {
            playTrack(st.queue[nextIdx], st.queue)
        } else if (st.repeatMode == RepeatMode.ALL && st.queue.isNotEmpty()) {
            playTrack(st.queue.first(), st.queue)
        } else {
            val pool = (_homeFeed.value.trendingTracks + _homeFeed.value.quickPicks + _searchResults.value + _localLibrary.value)
                .distinctBy { it.id }
            val decision = brain.pickBestNextSong(
                currentTrack = st.currentTrack,
                snapshot = currentBrainSnapshot(),
                candidates = pool,
            )
            if (decision != null && decision.track.id != st.currentTrack?.id) {
                playTrack(decision.track, st.queue + decision.track)
            } else if (st.currentTrack != null) {
                val radio = streamResolver.fetchRadioRecommendations(
                    st.currentTrack,
                    st.queue.map { it.id }.toSet()
                )
                if (radio.isNotEmpty()) {
                    playTrack(radio.first(), st.queue + radio)
                } else {
                    engine.setPlaying(false)
                    _positionMs.value = 0L
                    _playbackState.update { it.copy(isPlaying = false) }
                    LunarPlaybackService.notifyStateChanged(appContext)
                }
            }
        }
    }

    private fun fetchLyricsForTrack(track: Track) {
        lyricsJob?.cancel()
        _lyricsState.value = LyricsResult(emptyList(), isSynced = false)
        _isLoadingLyrics.value = true
        lyricsJob = scope.launch {
            val res = lyricsRepo.fetchLyrics(track.title, track.artist)
            _lyricsState.value = res
            _isLoadingLyrics.value = false
        }
    }

    private fun maybeExtendRadioQueue(seed: Track) {
        val st = _playbackState.value
        if (st.queue.size - st.queueIndex > 2) return
        if (radioExtendJob?.isActive == true) return
        radioExtendJob = scope.launch {
            val existingIds = _playbackState.value.queue.map { it.id }.toSet()
            val more = streamResolver.fetchRadioRecommendations(seed, existingIds)
            if (more.isNotEmpty()) {
                _playbackState.update { cur ->
                    val dedup = (cur.queue + more).distinctBy { it.id }
                    cur.copy(queue = dedup)
                }
            }
        }
    }

    fun toggleShuffle() {
        _playbackState.update { it.copy(shuffleEnabled = !it.shuffleEnabled) }
    }

    fun cycleRepeatMode() {
        _playbackState.update {
            val next = when (it.repeatMode) {
                RepeatMode.OFF -> RepeatMode.ALL
                RepeatMode.ALL -> RepeatMode.ONE
                RepeatMode.ONE -> RepeatMode.OFF
            }
            it.copy(repeatMode = next)
        }
    }

    fun togglePlayPause() {
        val st = _playbackState.value
        if (st.currentTrack == null) {
            val pool = (_homeFeed.value.quickPicks + _homeFeed.value.trendingTracks + _recentTracks.value + _localLibrary.value)
            val first = pool.firstOrNull()
            if (first != null) playTrack(first, pool)
            return
        }
        val nextPlaying = !st.isPlaying
        if (nextPlaying) {
            sessionStartWallMs = System.currentTimeMillis()
            ensureServiceStarted()
        } else {
            accumulatedListenMs += (System.currentTimeMillis() - sessionStartWallMs).coerceAtLeast(0L)
        }
        engine.setPlaying(nextPlaying)
        _playbackState.update { it.copy(isPlaying = nextPlaying) }
        LunarPlaybackService.notifyStateChanged(appContext)
    }

    /** Explicit resume for MediaSession onPlay. Never toggles (that paused on 'play'). */
    fun resumePlayback() {
        val st = _playbackState.value
        if (st.isPlaying) return
        if (st.currentTrack == null) {
            togglePlayPause()
            return
        }
        sessionStartWallMs = System.currentTimeMillis()
        ensureServiceStarted()
        engine.setPlaying(true)
        _playbackState.update { it.copy(isPlaying = true, isBuffering = false) }
        LunarPlaybackService.notifyStateChanged(appContext)
    }

    fun pausePlayback() {
        if (!_playbackState.value.isPlaying) return
        accumulatedListenMs += (System.currentTimeMillis() - sessionStartWallMs).coerceAtLeast(0L)
        engine.setPlaying(false)
        _playbackState.update { it.copy(isPlaying = false) }
        LunarPlaybackService.notifyStateChanged(appContext)
    }

    fun seekTo(targetMs: Long) {
        val st = _playbackState.value
        val track = st.currentTrack ?: return
        val curPos = _positionMs.value
        val dur = st.durationMs.coerceAtLeast(track.durationMs).coerceAtLeast(1L)
        val clamped = targetMs.coerceIn(0L, (dur - 400L).coerceAtLeast(0L))
        if (clamped < curPos) seekBackCount++ else seekForwardCount++
        accumulatedListenMs += (System.currentTimeMillis() - sessionStartWallMs).coerceAtLeast(0L)
        sessionStartWallMs = System.currentTimeMillis()
        _positionMs.value = clamped
        if (!engine.seekInPlace(clamped)) {
            startTrackPlayback(track, startAtMs = clamped, resetTelemetry = false)
        } else {
            _playbackState.update { it.copy(isPlaying = true, isBuffering = false) }
            LunarPlaybackService.notifyStateChanged(appContext)
        }
    }

    fun skipNext() {
        val st = _playbackState.value
        val pos = _positionMs.value
        val exit = classifySkipReason(pos, st.durationMs)
        scope.launch {
            finalizeCurrentTrackTelemetry(exit, skipAtMs = pos)
            advanceToNextInQueueOrBrain()
        }
    }

    fun skipPrevious() {
        val st = _playbackState.value
        val track = st.currentTrack ?: return
        if (_positionMs.value > 4000L) {
            repeatCount++
            seekTo(0L)
            return
        }
        val prevIdx = (st.queueIndex - 1).coerceAtLeast(0)
        if (prevIdx in st.queue.indices && prevIdx != st.queueIndex) {
            playTrack(st.queue[prevIdx], st.queue)
        } else {
            seekTo(0L)
        }
    }

    fun queueNext(track: Track) {
        lastManualQueueAfterTrackId = _playbackState.value.currentTrack?.id
        _playbackState.update { st ->
            val list = st.queue.toMutableList()
            val insertAt = (st.queueIndex + 1).coerceIn(0, list.size)
            list.add(insertAt, track)
            st.copy(queue = list, statusBanner = "Queued next: ${track.title}")
        }
    }

    fun updateDsp(transform: (DspSettings) -> DspSettings) {
        val updated = transform(_playbackState.value.dsp)
        _playbackState.update { it.copy(dsp = updated) }
        userStore.saveDspSettings(updated)
        engine.applyDsp(updated)
    }

    fun toggleAutoHd() = updateDsp { it.copy(autoHd = !it.autoHd) }

    fun cycleSpatialMode() = updateDsp {
        val next = when (it.spatialMode) {
            SpatialMode.OFF -> SpatialMode.MODE_8D
            SpatialMode.MODE_8D -> SpatialMode.MODE_16D
            SpatialMode.MODE_16D -> SpatialMode.OFF
        }
        it.copy(spatialMode = next)
    }

    fun setSpatialMode(mode: SpatialMode) = updateDsp { it.copy(spatialMode = mode) }

    fun toggleVocalMode() = updateDsp { it.copy(vocalMode = !it.vocalMode) }

    fun updateSmartSettings(transform: (SmartSettings) -> SmartSettings) {
        val updated = transform(_playbackState.value.smart)
        _playbackState.update { it.copy(smart = updated) }
        userStore.saveSmartSettings(updated)
        configureSleepFade(updated.sleepFadeMinutes)
        LunarPlaybackService.notifyStateChanged(appContext)
    }

    fun updateTheme(transform: (LunarThemeConfig) -> LunarThemeConfig) {
        val updated = transform(_themeConfig.value)
        _themeConfig.value = updated
        userStore.saveThemeConfig(updated)
    }

    fun setThemePreset(preset: LunarThemePreset) = updateTheme { it.copy(preset = preset) }

    fun updateAwarenessStatus(status: AwarenessStatus) {
        _playbackState.update { it.copy(awarenessStatus = status) }
    }

    fun setFaceDownMuted(muted: Boolean) {
        faceDownMuted = muted
        engine.setDuckGain(if (muted) 0.0f else 1.0f)
        _playbackState.update {
            it.copy(statusBanner = if (muted) "Face-Down Quick Mute" else null)
        }
    }

    fun onUserMotionDetected() {
        lastAudioMotionMs = System.currentTimeMillis()
    }

    fun refreshEarphonesConnected() {
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val connected = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
        }
        _playbackState.update { it.copy(earphonesConnected = connected) }
    }

    /**
     * Called from Application.onTrimMemory / onLowMemory. Everything dropped here is
     * re-derivable: resolved stream URLs, feed snapshots, search hits, the scanned library.
     * Trading one network round-trip for not being killed in the background is the right deal
     * for a player that can sit paused behind other apps for hours.
     */
    fun onMemoryPressure(level: Int) {
        streamResolver.clearTransientCaches()
        lyricsRepo.clearCache()

        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            _searchResults.value = emptyList()
            lastRawSearchResults = emptyList()
        }
        if (level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE) {
            val keepMood = _homeMood.value
            val keepFeed = homeFeedCache[keepMood]
            homeFeedCache.clear()
            if (keepFeed != null) homeFeedCache[keepMood] = keepFeed
        }
        if (level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE) {
            _localLibrary.value = emptyList()
        }
    }

    suspend fun requestBrainPlaylistDraft(prompt: String): BrainPlaylistDraft {
        val st = _playbackState.value
        val pool = (_localLibrary.value + _searchResults.value + st.queue).distinctBy { it.id }
        return brain.buildPlaylist(prompt, st.currentTrack, pool)
    }

    suspend fun requestBrainNextPreview(): BrainNextDecision? {
        val st = _playbackState.value
        val pool = (_localLibrary.value + _searchResults.value).distinctBy { it.id }
        return brain.pickBestNextSong(st.currentTrack, currentBrainSnapshot(), pool)
    }

    private fun configureSleepFade(minutes: Int) {
        sleepFadeJob?.cancel()
        if (minutes <= 0) {
            engine.setMasterGain(1.0f)
            _playbackState.update { it.copy(sleepRemainingSeconds = null) }
            return
        }
        val totalSeconds = minutes * 60
        _playbackState.update { it.copy(sleepRemainingSeconds = totalSeconds) }
        sleepFadeJob = scope.launch {
            var remaining = totalSeconds
            while (isActive && remaining > 0) {
                delay(1000)
                if (_playbackState.value.isPlaying) {
                    remaining--
                    if (remaining <= 45) {
                        engine.setMasterGain((remaining / 45f).coerceIn(0f, 1f))
                    }
                    _playbackState.update { it.copy(sleepRemainingSeconds = remaining) }
                }
            }
            if (isActive && remaining <= 0) {
                pausePlayback()
                engine.setMasterGain(1.0f)
                _playbackState.update {
                    it.copy(
                        sleepRemainingSeconds = null,
                        smart = it.smart.copy(sleepFadeMinutes = 0),
                        statusBanner = "Sleep fade-out complete",
                    )
                }
            }
        }
    }

    private fun startSpectrumMeterLoop() {
        spectrumJob?.cancel()
        spectrumJob = scope.launch {
            val raw = FloatArray(24)
            while (isActive) {
                if (_playbackState.value.isPlaying && spectrumObserverActive) {
                    engine.readSpectrumBands(raw)
                    _spectrumBands.value = raw.toList()
                    delay(45)
                } else {
                    if (_spectrumBands.value.any { it > 0.01f }) {
                        _spectrumBands.update { cur -> cur.map { (it * 0.7f).coerceAtLeast(0f) } }
                    }
                    delay(180)
                }
            }
        }
    }

    private suspend fun finalizeCurrentTrackTelemetry(reason: ExitReason, skipAtMs: Long?) {
        if (telemetryFinalizedForCurrentTrack) return
        val st = _playbackState.value
        val track = st.currentTrack ?: return
        val activeSlice = if (st.isPlaying) {
            (System.currentTimeMillis() - sessionStartWallMs).coerceAtLeast(0L)
        } else 0L
        val totalListened = (accumulatedListenMs + activeSlice).coerceAtLeast(0L)
        if (totalListened < 500L && reason == ExitReason.PAUSED_OR_REPLACED) return
        telemetryFinalizedForCurrentTrack = true

        brain.recordTelemetry(
            TelemetryEvent(
                trackId = track.id,
                trackTitle = track.title,
                artist = track.artist,
                source = track.source.name,
                trackDurationMs = st.durationMs.coerceAtLeast(track.durationMs),
                listenedMs = totalListened,
                skipAtMs = skipAtMs,
                exitReason = reason,
                seekBackCount = seekBackCount,
                seekForwardCount = seekForwardCount,
                repeatCount = repeatCount,
                searchQueryOrigin = lastSearchOrigin,
                manualQueueAfterTrackId = lastManualQueueAfterTrackId,
                hourBucket = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
                earphonesConnected = st.earphonesConnected,
                activeDspLabel = st.dsp.summaryTag(),
            )
        )
        lastManualQueueAfterTrackId = null
    }

    private fun classifySkipReason(posMs: Long, durMs: Long): ExitReason {
        if (posMs < 15_000L) return ExitReason.SKIP_EARLY
        val ratio = if (durMs > 0L) posMs.toFloat() / durMs.toFloat() else 0.5f
        return if (ratio < 0.55f) ExitReason.SKIP_MID else ExitReason.SKIP_LATE
    }

    private fun currentBrainSnapshot(): BrainSnapshot {
        val st = _playbackState.value
        return BrainSnapshot(
            hourOfDay = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
            earphonesConnected = st.earphonesConnected,
            activeDspLabel = st.dsp.summaryTag(),
            recentTrackIds = st.queue.take((st.queueIndex + 1).coerceAtLeast(0)).map { it.id },
        )
    }

    private fun ensureServiceStarted() {
        val intent = Intent(appContext, LunarPlaybackService::class.java)
        ContextCompat.startForegroundService(appContext, intent)
    }
}
