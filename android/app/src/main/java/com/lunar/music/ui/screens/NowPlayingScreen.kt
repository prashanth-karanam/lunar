package com.lunar.music.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.lunar.music.model.AwarenessStatus
import com.lunar.music.model.PlaybackUiState
import com.lunar.music.model.RepeatMode
import com.lunar.music.model.Track
import com.lunar.music.model.formatCompactCount
import com.lunar.music.sources.LyricsResult
import kotlinx.coroutines.flow.StateFlow
import com.lunar.music.ui.components.DspQuickPillsRow
import com.lunar.music.ui.components.LunarArtworkThumbnail
import com.lunar.music.ui.components.LunarDynamicBackdrop
import com.lunar.music.ui.components.LunarGlassSurface
import com.lunar.music.ui.components.RustSpectrumVisualizer
import com.lunar.music.ui.theme.LunarPalette
import com.lunar.music.ui.theme.LunarThemeConfig
import com.lunar.music.ui.theme.LunarThemePreset

@Composable
fun NowPlayingScreen(
    state: PlaybackUiState,
    positionMsFlow: StateFlow<Long>,
    spectrumBandsFlow: StateFlow<List<Float>>,
    lyricsState: LyricsResult,
    isLoadingLyrics: Boolean,
    isLiked: Boolean,
    themeConfig: LunarThemeConfig,
    palette: LunarPalette,
    onCollapse: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleLike: (Track) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleAutoHd: () -> Unit,
    onCycleSpatial: () -> Unit,
    onToggleVocal: () -> Unit,
    onToggleAwareness: () -> Unit,
    onCycleThemePreset: () -> Unit,
    onSelectQueueTrack: (Track) -> Unit,
) {
    val track = state.currentTrack
    var showQueue by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }

    val duration = state.durationMs.coerceAtLeast(1L)

    val artScale by animateFloatAsState(
        targetValue = if (state.isPlaying) 1.0f else 0.93f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "artScale"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
    ) {
        val bands by spectrumBandsFlow.collectAsState()
        LunarDynamicBackdrop(
            config = themeConfig,
            palette = palette,
            artworkUri = track?.artworkUri,
            spectrumBands = bands,
            isPlaying = state.isPlaying,
            animate = true,
            modifier = Modifier.fillMaxSize()
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onCollapse) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Minimize",
                        tint = palette.onSurface,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = themeConfig.preset.title.uppercase(),
                        color = palette.primary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.4.sp
                    )
                    Text(
                        text = buildString {
                            append(track?.bitrateLabel ?: "Lunar")
                            append(" • ")
                            append(if (state.aaudioActive) "AAudio Rust" else "Rust DSP")
                        },
                        color = palette.onSurfaceMuted,
                        fontSize = 11.sp
                    )
                }

                Row {
                    IconButton(onClick = { showLyrics = !showLyrics }) {
                        Icon(
                            imageVector = Icons.Rounded.Lyrics,
                            contentDescription = "Lyrics",
                            tint = if (showLyrics) palette.primary else palette.onSurface
                        )
                    }
                    IconButton(onClick = onCycleThemePreset) {
                        Icon(
                            imageVector = Icons.Rounded.Palette,
                            contentDescription = "Cycle Theme",
                            tint = palette.onSurface
                        )
                    }
                    IconButton(onClick = { showQueue = !showQueue }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                            contentDescription = "Queue",
                            tint = if (showQueue) palette.primary else palette.onSurface
                        )
                    }
                }
            }

            // Center Area: Artwork Card OR Spotify-Style Live Synced Lyrics
            var totalDrag by remember { mutableFloatStateOf(0f) }
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                if (showLyrics) {
                    SyncedLyricsCard(
                        lyrics = lyricsState,
                        isLoading = isLoadingLyrics,
                        positionMsFlow = positionMsFlow,
                        durationMs = duration,
                        palette = palette,
                        themeConfig = themeConfig,
                        onSeekLine = onSeek,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    val artSize = min(maxWidth * 0.84f, maxHeight * 0.94f).coerceAtLeast(110.dp)
                    val artShape = RoundedCornerShape(
                        if (themeConfig.preset == LunarThemePreset.LUNAR_ECLIPSE) 32.dp
                        else themeConfig.cornerRadiusDp.dp
                    )
                    Box(
                        modifier = Modifier
                            .size(artSize)
                            .scale(artScale)
                            .clip(artShape)
                            .border(1.dp, Color.White.copy(alpha = 0.16f), artShape)
                            .pointerInput(track?.id) {
                                detectHorizontalDragGestures(
                                    onDragStart = { totalDrag = 0f },
                                    onHorizontalDrag = { _, dragAmount -> totalDrag += dragAmount },
                                    onDragEnd = {
                                        if (totalDrag < -90f) onNext()
                                        else if (totalDrag > 90f) onPrevious()
                                    }
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        LunarArtworkThumbnail(
                            artworkUri = track?.artworkUri,
                            title = track?.title,
                            palette = palette,
                            isCurrent = state.isPlaying,
                            iconSize = 86.dp,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }

            // Rust FFT Visualizer
            if (themeConfig.showVisualizer) {
                val spectrumBands by spectrumBandsFlow.collectAsState()
                RustSpectrumVisualizer(
                    bands = spectrumBands,
                    palette = palette,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .padding(horizontal = 8.dp)
                )
            }

            // Track Info + Heart + Earphones
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track?.title ?: "Select a track to play",
                            color = palette.onSurface,
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = track?.artist ?: "Hi-Res Audio • Spatial • Synced Lyrics",
                            color = palette.onSurfaceMuted,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (state.earphonesConnected) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.primary.copy(alpha = 0.18f))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Headphones,
                                    contentDescription = "Earphones",
                                    tint = palette.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                        if (track != null) {
                            IconButton(onClick = { onToggleLike(track) }) {
                                Icon(
                                    imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = "Like",
                                    tint = if (isLiked) palette.primary else palette.onSurface,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                    }
                }

                state.statusBanner?.let { banner ->
                    Text(
                        text = banner,
                        color = palette.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // Scrubbing Slider (isolated telemetry subscriber)
            NowPlayingScrubber(
                positionMsFlow = positionMsFlow,
                durationMs = duration,
                sleepRemainingSeconds = state.sleepRemainingSeconds,
                palette = palette,
                onSeek = onSeek,
            )

            // Open Airy Transport + Clean Minimal FX Strip (Zero Box Clutter)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = onToggleShuffle, modifier = Modifier.size(40.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = "Shuffle",
                            tint = if (state.shuffleEnabled) palette.primary else palette.onSurfaceMuted,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    IconButton(onClick = onPrevious, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = "Previous",
                            tint = palette.onSurface,
                            modifier = Modifier.size(34.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(palette.primary)
                            .clickable(onClick = onTogglePlayPause),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = "Play or Pause",
                            tint = Color(0xFF07080B),
                            modifier = Modifier.size(36.dp)
                        )
                    }

                    IconButton(onClick = onNext, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Next",
                            tint = palette.onSurface,
                            modifier = Modifier.size(34.dp)
                        )
                    }

                    IconButton(onClick = onCycleRepeat, modifier = Modifier.size(40.dp)) {
                        Icon(
                            imageVector = if (state.repeatMode == RepeatMode.ONE) {
                                Icons.Rounded.RepeatOne
                            } else {
                                Icons.Rounded.Repeat
                            },
                            contentDescription = "Repeat",
                            tint = if (state.repeatMode != RepeatMode.OFF) palette.primary else palette.onSurfaceMuted,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                DspQuickPillsRow(
                    dsp = state.dsp,
                    palette = palette,
                    onToggleAutoHd = onToggleAutoHd,
                    onCycleSpatial = onCycleSpatial,
                    onToggleVocal = onToggleVocal,
                )

                val awarenessActive = state.smart.conversationAwareness || state.smart.hazardDucking
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (awarenessActive) palette.primary.copy(alpha = 0.16f)
                            else palette.glassTint.copy(alpha = 0.72f)
                        )
                        .border(
                            0.7.dp,
                            if (awarenessActive) palette.primary.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.08f),
                            RoundedCornerShape(50)
                        )
                        .clickable(onClick = onToggleAwareness)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RecordVoiceOver,
                            contentDescription = null,
                            tint = if (awarenessActive) palette.primary else palette.onSurfaceMuted,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (awarenessActive) {
                                "Awareness: ${state.awarenessStatus.label}"
                            } else {
                                "Earphone Conversation Awareness"
                            },
                            color = if (awarenessActive) palette.onSurface else palette.onSurfaceMuted,
                            fontSize = 12.sp
                        )
                    }
                    if (state.awarenessStatus == AwarenessStatus.SPEECH_DUCKING ||
                        state.awarenessStatus == AwarenessStatus.HAZARD_DUCKING
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(palette.primary)
                        )
                    }
                }
            }
        }

        // Up Next Queue Overlay
        AnimatedVisibility(
            visible = showQueue,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.65f))
                    .clickable { showQueue = false }
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(16.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                LunarGlassSurface(
                    palette = palette,
                    config = themeConfig,
                    minFillAlpha = 0.88f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(420.dp)
                        .clickable(enabled = false) {}
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Up Next Radio (${state.queue.size})",
                                color = palette.onSurface,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Close",
                                color = palette.primary,
                                fontSize = 13.sp,
                                modifier = Modifier.clickable { showQueue = false }
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(state.queue) { idx, qTrack ->
                                val isCurrent = idx == state.queueIndex
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            if (isCurrent) palette.primary.copy(alpha = 0.18f)
                                            else Color.White.copy(alpha = 0.04f)
                                        )
                                        .clickable {
                                            onSelectQueueTrack(qTrack)
                                            showQueue = false
                                        }
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = if (isCurrent) "▶" else "${idx + 1}",
                                        color = if (isCurrent) palette.primary else palette.onSurfaceMuted,
                                        fontSize = 12.sp,
                                        modifier = Modifier.width(22.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = qTrack.title,
                                            color = palette.onSurface,
                                            fontSize = 14.sp,
                                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val playsTag = formatCompactCount(qTrack.playCount)
                                        Text(
                                            text = if (playsTag.isNotEmpty()) "${qTrack.artist} • $playsTag" else qTrack.artist,
                                            color = palette.onSurfaceMuted,
                                            fontSize = 11.sp,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NowPlayingScrubber(
    positionMsFlow: StateFlow<Long>,
    durationMs: Long,
    sleepRemainingSeconds: Int?,
    palette: LunarPalette,
    onSeek: (Long) -> Unit,
) {
    val positionMs by positionMsFlow.collectAsState()
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubValue by remember { mutableFloatStateOf(0f) }
    var trackWidthPx by remember { mutableFloatStateOf(1f) }

    val duration = durationMs.coerceAtLeast(1L)
    val liveRatio = (positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    val sliderPos = if (isScrubbing) scrubValue else liveRatio
    val thumbSize by animateFloatAsState(
        targetValue = if (isScrubbing) 15f else 11f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "thumb"
    )

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .onSizeChanged { trackWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(duration) {
                    detectTapGestures { offset ->
                        val ratio = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                        onSeek((ratio * duration).toLong())
                    }
                }
                .pointerInput(duration) {
                    detectHorizontalDragGestures(
                        onDragStart = { startOffset ->
                            isScrubbing = true
                            scrubValue = (startOffset.x / trackWidthPx).coerceIn(0f, 1f)
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            scrubValue = (change.position.x / trackWidthPx).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            val targetMs = (scrubValue * duration).toLong()
                            isScrubbing = false
                            onSeek(targetMs)
                        },
                        onDragCancel = { isScrubbing = false }
                    )
                },
            contentAlignment = Alignment.CenterStart
        ) {
            // Track background
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.16f))
            )
            // Filled progress bar
            Box(
                modifier = Modifier
                    .fillMaxWidth(sliderPos.coerceIn(0.001f, 1f))
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(palette.primary)
            )
            // Sleek circular glowing thumb dot
            Box(
                modifier = Modifier
                    .fillMaxWidth(sliderPos.coerceIn(0.001f, 1f)),
                contentAlignment = Alignment.CenterEnd
            ) {
                Box(
                    modifier = Modifier
                        .size(thumbSize.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .border(2.dp, palette.primary, CircleShape)
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val displayedMs = if (isScrubbing) (scrubValue * duration).toLong() else positionMs
            Text(formatDurationMs(displayedMs), color = palette.onSurfaceMuted, fontSize = 11.sp)
            sleepRemainingSeconds?.let { rem ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bedtime,
                        contentDescription = null,
                        tint = palette.secondary,
                        modifier = Modifier.size(12.dp)
                    )
                    Text("${rem / 60}m ${rem % 60}s", color = palette.secondary, fontSize = 11.sp)
                }
            }
            Text(formatDurationMs(durationMs), color = palette.onSurfaceMuted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun SyncedLyricsCard(
    lyrics: LyricsResult,
    isLoading: Boolean,
    positionMsFlow: StateFlow<Long>,
    durationMs: Long,
    palette: LunarPalette,
    themeConfig: LunarThemeConfig,
    onSeekLine: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val positionMs by positionMsFlow.collectAsState()
    val listState = rememberLazyListState()
    val activeIdx = remember(lyrics.lines, positionMs, lyrics.isSynced, durationMs) {
        when {
            lyrics.lines.isEmpty() -> -1
            lyrics.isSynced -> lyrics.lines.indexOfLast { it.timestampMs <= positionMs + 350L }
            durationMs > 0L -> {
                val frac = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 0.999f)
                (frac * lyrics.lines.size).toInt().coerceIn(0, lyrics.lines.lastIndex)
            }
            else -> 0
        }
    }

    LaunchedEffect(activeIdx) {
        if (activeIdx >= 0) {
            listState.animateScrollToItem(index = activeIdx, scrollOffset = -210)
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(themeConfig.cornerRadiusDp.dp))
            .background(
                Brush.verticalGradient(
                    listOf(
                        palette.glow.copy(alpha = 0.22f),
                        palette.glassTint.copy(alpha = 0.82f),
                        palette.backdropDeep.copy(alpha = 0.88f),
                    )
                )
            )
            .border(0.8.dp, palette.primary.copy(alpha = 0.18f), RoundedCornerShape(themeConfig.cornerRadiusDp.dp))
    ) {
        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = palette.primary)
            }
        } else if (lyrics.lines.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No synced lyrics found for this track",
                    color = palette.onSurfaceMuted,
                    fontSize = 14.sp
                )
            }
        } else {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 32.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(lyrics.lines) { idx, line ->
                    val isCurrent = idx == activeIdx
                    val targetColor = when {
                        isCurrent -> Color.White
                        idx < activeIdx -> palette.onSurfaceMuted.copy(alpha = 0.42f)
                        else -> palette.onSurface.copy(alpha = 0.62f)
                    }
                    val animColor by animateColorAsState(
                        targetValue = targetColor,
                        animationSpec = tween(360),
                        label = "lyricColor"
                    )
                    val animScale by animateFloatAsState(
                        targetValue = if (isCurrent) 1.04f else 1.0f,
                        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
                        label = "lyricScale"
                    )
                    val highlightBg by animateColorAsState(
                        targetValue = if (isCurrent) palette.primary.copy(alpha = 0.18f) else Color.Transparent,
                        animationSpec = tween(360),
                        label = "lyricBg"
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                scaleX = animScale
                                scaleY = animScale
                                transformOrigin = TransformOrigin(0f, 0.5f)
                            }
                            .clip(RoundedCornerShape(14.dp))
                            .background(highlightBg)
                            .clickable(enabled = lyrics.isSynced) {
                                onSeekLine(line.timestampMs)
                            }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (isCurrent) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(22.dp)
                                    .clip(CircleShape)
                                    .background(palette.primary)
                            )
                        }
                        Text(
                            text = line.text,
                            color = animColor,
                            fontSize = if (isCurrent) 20.sp else 16.sp,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                            lineHeight = if (isCurrent) 26.sp else 22.sp,
                        )
                    }
                }
            }
        }
    }
}

fun formatDurationMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "%d:%02d".format(min, sec)
}
