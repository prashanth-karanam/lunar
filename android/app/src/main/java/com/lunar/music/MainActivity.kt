package com.lunar.music

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.lunar.music.service.FloatingMiniPillService
import com.lunar.music.service.LunarPlayerCoordinator
import com.lunar.music.ui.components.LunarArtworkThumbnail
import com.lunar.music.ui.components.LunarDynamicBackdrop
import com.lunar.music.ui.components.LunarGlassSurface
import com.lunar.music.ui.screens.BrainScreen
import com.lunar.music.ui.screens.HomeFeedScreen
import com.lunar.music.ui.screens.LibrarySearchScreen
import com.lunar.music.ui.screens.NowPlayingScreen
import com.lunar.music.ui.screens.SettingsThemesScreen
import com.lunar.music.ui.theme.LunarPalette
import com.lunar.music.ui.theme.LunarThemeConfig
import com.lunar.music.ui.theme.LunarThemePreset
import com.lunar.music.ui.theme.rememberAnimatedLunarPalette
import kotlinx.coroutines.flow.StateFlow

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val coordinator = (application as LunarApp).coordinator

        setContent {
            LunarRootApp(coordinator = coordinator)
        }
    }
}

@Composable
private fun LunarRootApp(coordinator: LunarPlayerCoordinator) {
    val context = LocalContext.current
    val playbackState by coordinator.playbackState.collectAsState()
    val homeFeed by coordinator.homeFeed.collectAsState()
    val homeMood by coordinator.homeMood.collectAsState()
    val likedTracks by coordinator.likedTracks.collectAsState()
    val recentTracks by coordinator.recentTracks.collectAsState()
    val openedPlaylist by coordinator.openedPlaylist.collectAsState()
    val isLoadingPlaylist by coordinator.isLoadingPlaylist.collectAsState()
    val localTracks by coordinator.localLibrary.collectAsState()
    val searchResults by coordinator.searchResults.collectAsState()
    val searchSortMode by coordinator.searchSortMode.collectAsState()
    val isSearching by coordinator.isSearching.collectAsState()
    val themeConfig by coordinator.themeConfig.collectAsState()
    val lyricsState by coordinator.lyricsState.collectAsState()
    val isLoadingLyrics by coordinator.isLoadingLyrics.collectAsState()

    val likedIds = remember(likedTracks) { likedTracks.map { it.id }.toSet() }

    val palette = rememberAnimatedLunarPalette(
        artworkUri = playbackState.currentTrack?.artworkUri,
        config = themeConfig
    )

    val audioPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    var hasAudioPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, audioPerm) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        hasAudioPerm = grants[audioPerm] == true ||
            ContextCompat.checkSelfPermission(context, audioPerm) == PackageManager.PERMISSION_GRANTED
        if (hasAudioPerm) {
            coordinator.refreshLibrary()
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            coordinator.updateSmartSettings { it.copy(conversationAwareness = true) }
        }
    }

    // Only scan local tracks silently if permission already granted; never pester with storage dialog on launch
    LaunchedEffect(Unit) {
        if (hasAudioPerm) {
            coordinator.refreshLibrary()
        }
    }

    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Spotify-style Streaming Home
    var showFullPlayer by remember { mutableStateOf(false) }

    LaunchedEffect(showFullPlayer) {
        coordinator.setSpectrumObserverActive(showFullPlayer)
    }

    BackHandler(enabled = showFullPlayer || (selectedTab == 0 && openedPlaylist != null) || selectedTab != 0) {
        when {
            showFullPlayer -> showFullPlayer = false
            selectedTab == 0 && openedPlaylist != null -> coordinator.closeEditorialPlaylist()
            selectedTab != 0 -> selectedTab = 0
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LunarDynamicBackdrop(
            config = themeConfig,
            palette = palette,
            artworkUri = playbackState.currentTrack?.artworkUri,
            spectrumBands = emptyList(),
            isPlaying = playbackState.isPlaying,
            animate = false,
            modifier = Modifier.fillMaxSize()
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            when (selectedTab) {
                0 -> HomeFeedScreen(
                    feed = homeFeed,
                    selectedMood = homeMood,
                    recentTracks = recentTracks,
                    likedIds = likedIds,
                    currentTrackId = playbackState.currentTrack?.id,
                    dsp = playbackState.dsp,
                    openedPlaylist = openedPlaylist,
                    isLoadingPlaylist = isLoadingPlaylist,
                    palette = palette,
                    themeConfig = themeConfig,
                    onSelectMood = { mood -> coordinator.refreshHomeFeed(mood) },
                    onRefreshFeed = { coordinator.refreshHomeFeed(forceRefresh = true) },
                    onOpenSearch = { selectedTab = 1 },
                    onPlayTrack = { track, queue -> coordinator.playTrack(track, queue) },
                    onQueueNext = { track -> coordinator.queueNext(track) },
                    onToggleLike = { track -> coordinator.toggleLikeTrack(track) },
                    onOpenPlaylist = { pl -> coordinator.openEditorialPlaylist(pl) },
                    onClosePlaylist = { coordinator.closeEditorialPlaylist() },
                    onToggleAutoHd = { coordinator.toggleAutoHd() },
                    onCycleSpatial = { coordinator.cycleSpatialMode() },
                    onToggleVocal = { coordinator.toggleVocalMode() },
                )

                1, 2 -> LibrarySearchScreen(
                    isSearchTab = selectedTab == 1,
                    likedTracks = likedTracks,
                    recentTracks = recentTracks,
                    localTracks = localTracks,
                    searchResults = searchResults,
                    isSearching = isSearching,
                    sortMode = searchSortMode,
                    likedIds = likedIds,
                    currentTrackId = playbackState.currentTrack?.id,
                    dsp = playbackState.dsp,
                    hasAudioPermission = hasAudioPerm,
                    palette = palette,
                    themeConfig = themeConfig,
                    onRequestAudioPermission = { permLauncher.launch(arrayOf(audioPerm)) },
                    onRefreshLocal = { coordinator.refreshLibrary() },
                    onSearch = { q -> coordinator.searchUnified(q) },
                    onChangeSortMode = { mode -> coordinator.setSearchSortMode(mode) },
                    onPlayTrack = { track, queue, q -> coordinator.playTrack(track, queue, q) },
                    onQueueNext = { track -> coordinator.queueNext(track) },
                    onToggleLike = { track -> coordinator.toggleLikeTrack(track) },
                    onToggleAutoHd = { coordinator.toggleAutoHd() },
                    onCycleSpatial = { coordinator.cycleSpatialMode() },
                    onToggleVocal = { coordinator.toggleVocalMode() },
                )

                3 -> BrainScreen(
                    brain = coordinator.brain,
                    palette = palette,
                    themeConfig = themeConfig,
                    onBuildPlaylistPreview = { prompt -> coordinator.requestBrainPlaylistDraft(prompt) },
                    onNextSongPreview = { coordinator.requestBrainNextPreview() },
                    onPlayTracks = { track, list -> coordinator.playTrack(track, list) },
                )

                4 -> SettingsThemesScreen(
                    themeConfig = themeConfig,
                    palette = palette,
                    dsp = playbackState.dsp,
                    smart = playbackState.smart,
                    aaudioActive = playbackState.aaudioActive,
                    onSelectPreset = { coordinator.setThemePreset(it) },
                    onUpdateTheme = { coordinator.updateTheme(it) },
                    onUpdateDsp = { coordinator.updateDsp(it) },
                    onToggleAwarenessConversation = { enabled ->
                        if (enabled && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                            != PackageManager.PERMISSION_GRANTED
                        ) {
                            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        } else {
                            coordinator.updateSmartSettings { it.copy(conversationAwareness = enabled) }
                        }
                    },
                    onToggleHazardDucking = { enabled ->
                        if (enabled && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                            != PackageManager.PERMISSION_GRANTED
                        ) {
                            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        } else {
                            coordinator.updateSmartSettings { it.copy(hazardDucking = enabled) }
                        }
                    },
                    onTogglePocketDoubleTap = { en ->
                        coordinator.updateSmartSettings { it.copy(pocketDoubleTap = en) }
                    },
                    onToggleFaceDownMute = { en ->
                        coordinator.updateSmartSettings { it.copy(faceDownMute = en) }
                    },
                    onSetSleepTimerMinutes = { mins ->
                        coordinator.updateSmartSettings { it.copy(sleepFadeMinutes = mins) }
                    },
                    onToggleFloatingMiniPill = { en ->
                        if (en && !Settings.canDrawOverlays(context)) {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(intent)
                        } else {
                            coordinator.updateSmartSettings { it.copy(floatingMiniPill = en) }
                            FloatingMiniPillService.setEnabled(context, en)
                        }
                    }
                )
            }
        }

        // Docked Clean Mini-Player Widget + Bottom Nav with solid dark glass scrim
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.18f to palette.backdropDeep.copy(alpha = 0.92f),
                        1.0f to palette.backdropDeep.copy(alpha = 0.99f),
                    )
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                playbackState.currentTrack?.let { current ->
                    DockedGlassMiniPlayer(
                        track = current,
                        isPlaying = playbackState.isPlaying,
                        positionMsFlow = coordinator.positionMs,
                        durationMs = playbackState.durationMs,
                        palette = palette,
                        themeConfig = themeConfig,
                        onClickOpen = { showFullPlayer = true },
                        onTogglePlayPause = { coordinator.togglePlayPause() },
                        onSkipNext = { coordinator.skipNext() },
                    )
                }

                LunarGlassNavBar(
                    selectedTab = selectedTab,
                    palette = palette,
                    themeConfig = themeConfig,
                    onSelectTab = { selectedTab = it },
                )
            }
        }

        // Fullscreen Now Playing Overlay
        AnimatedVisibility(
            visible = showFullPlayer,
            enter = fadeIn() + slideInVertically { it / 3 },
            exit = fadeOut() + slideOutVertically { it / 3 }
        ) {
            val currentTrack = playbackState.currentTrack
            NowPlayingScreen(
                state = playbackState,
                positionMsFlow = coordinator.positionMs,
                spectrumBandsFlow = coordinator.spectrumBands,
                lyricsState = lyricsState,
                isLoadingLyrics = isLoadingLyrics,
                isLiked = currentTrack != null && likedIds.contains(currentTrack.id),
                themeConfig = themeConfig,
                palette = palette,
                onCollapse = { showFullPlayer = false },
                onTogglePlayPause = { coordinator.togglePlayPause() },
                onNext = { coordinator.skipNext() },
                onPrevious = { coordinator.skipPrevious() },
                onSeek = { coordinator.seekTo(it) },
                onToggleLike = { t -> coordinator.toggleLikeTrack(t) },
                onToggleShuffle = { coordinator.toggleShuffle() },
                onCycleRepeat = { coordinator.cycleRepeatMode() },
                onToggleAutoHd = { coordinator.toggleAutoHd() },
                onCycleSpatial = { coordinator.cycleSpatialMode() },
                onToggleVocal = { coordinator.toggleVocalMode() },
                onToggleAwareness = {
                    val next = !playbackState.smart.conversationAwareness
                    if (next && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                        != PackageManager.PERMISSION_GRANTED
                    ) {
                        micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    } else {
                        coordinator.updateSmartSettings { it.copy(conversationAwareness = next) }
                    }
                },
                onCycleThemePreset = {
                    val all = LunarThemePreset.entries
                    val nextIdx = (all.indexOf(themeConfig.preset) + 1) % all.size
                    coordinator.setThemePreset(all[nextIdx])
                },
                onSelectQueueTrack = { qTrack ->
                    coordinator.playTrack(qTrack, playbackState.queue)
                }
            )
        }
    }
}

@Composable
private fun DockedGlassMiniPlayer(
    track: com.lunar.music.model.Track,
    isPlaying: Boolean,
    positionMsFlow: StateFlow<Long>,
    durationMs: Long,
    palette: LunarPalette,
    themeConfig: LunarThemeConfig,
    onClickOpen: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
) {
    LunarGlassSurface(
        palette = palette,
        config = themeConfig,
        cornerRadius = 18.dp,
        minFillAlpha = 0.94f,
        useGradient = false,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClickOpen)
    ) {
        Column {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LunarArtworkThumbnail(
                    artworkUri = track.artworkUri,
                    title = track.title,
                    palette = palette,
                    isCurrent = isPlaying,
                    iconSize = 20.dp,
                    decodeSizePx = 160,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                )

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        color = palette.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist,
                        color = palette.onSurfaceMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(palette.primary.copy(alpha = 0.18f))
                        .clickable(onClick = onTogglePlayPause),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = "Play/Pause",
                        tint = palette.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onSkipNext, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Next",
                        tint = palette.onSurface,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            MiniPlayerProgressBar(
                positionMsFlow = positionMsFlow,
                durationMs = durationMs,
                accentColor = palette.primary,
            )
        }
    }
}

@Composable
private fun MiniPlayerProgressBar(
    positionMsFlow: StateFlow<Long>,
    durationMs: Long,
    accentColor: Color,
) {
    val positionMs by positionMsFlow.collectAsState()
    val progress = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    LinearProgressIndicator(
        progress = { progress },
        color = accentColor,
        trackColor = Color.White.copy(alpha = 0.08f),
        modifier = Modifier
            .fillMaxWidth()
            .height(2.5.dp)
    )
}

@Composable
private fun LunarGlassNavBar(
    selectedTab: Int,
    palette: LunarPalette,
    themeConfig: LunarThemeConfig,
    onSelectTab: (Int) -> Unit,
) {
    val items: List<Pair<String, ImageVector>> = listOf(
        "Home" to Icons.Rounded.Home,
        "Search" to Icons.Rounded.Search,
        "Library" to Icons.Rounded.LibraryMusic,
        "Brain" to Icons.Rounded.Psychology,
        "Themes" to Icons.Rounded.Palette,
    )

    LunarGlassSurface(
        palette = palette,
        config = themeConfig,
        cornerRadius = 22.dp,
        minFillAlpha = 0.92f,
        useGradient = true,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            items.forEachIndexed { idx, (label, icon) ->
                val active = idx == selectedTab
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (active) palette.primary.copy(alpha = 0.18f) else Color.Transparent)
                        .clickable { onSelectTab(idx) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = if (active) palette.primary else palette.onSurfaceMuted,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = label,
                        color = if (active) palette.onSurface else palette.onSurfaceMuted,
                        fontSize = 10.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }
    }
}
