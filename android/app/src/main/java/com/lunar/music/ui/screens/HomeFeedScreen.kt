package com.lunar.music.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddToQueue
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lunar.music.model.DspSettings
import com.lunar.music.model.HomeFeedData
import com.lunar.music.model.HomeShelfPlaylist
import com.lunar.music.model.Track
import com.lunar.music.model.formatCompactCount
import com.lunar.music.ui.components.DspQuickPillsRow
import com.lunar.music.ui.components.LunarArtworkThumbnail
import com.lunar.music.ui.components.LunarGlassSurface
import com.lunar.music.ui.theme.LunarPalette
import com.lunar.music.ui.theme.LunarThemeConfig
import java.util.Calendar

@Composable
fun HomeFeedScreen(
    feed: HomeFeedData,
    selectedMood: String,
    recentTracks: List<Track>,
    likedIds: Set<String>,
    currentTrackId: String?,
    dsp: DspSettings,
    openedPlaylist: Pair<HomeShelfPlaylist, List<Track>>?,
    isLoadingPlaylist: Boolean,
    palette: LunarPalette,
    themeConfig: LunarThemeConfig,
    onSelectMood: (String) -> Unit,
    onRefreshFeed: () -> Unit,
    onOpenSearch: () -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onQueueNext: (Track) -> Unit,
    onToggleLike: (Track) -> Unit,
    onOpenPlaylist: (HomeShelfPlaylist) -> Unit,
    onClosePlaylist: () -> Unit,
    onToggleAutoHd: () -> Unit,
    onCycleSpatial: () -> Unit,
    onToggleVocal: () -> Unit,
) {
    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            in 17..21 -> "Good evening"
            else -> "Late night vibes"
        }
    }
    val moods = listOf("All", "Trending", "Telugu & India", "Global Hits", "Lo-Fi & Chill", "Phonk & Gym")

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 170.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Greeting + Search Shortcut + Refresh
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = greeting,
                            color = palette.onSurface,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "Hi-Res Audio • Spatial • Live Lyrics",
                            color = palette.onSurfaceMuted,
                            fontSize = 11.sp
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onOpenSearch) {
                            Icon(Icons.Rounded.Search, "Search", tint = palette.onSurface)
                        }
                        IconButton(onClick = onRefreshFeed) {
                            if (feed.isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = palette.primary
                                )
                            } else {
                                Icon(Icons.Rounded.Refresh, "Refresh Feed", tint = palette.primary)
                            }
                        }
                    }
                }
            }

            // Compact Audio FX Pills
            item {
                DspQuickPillsRow(
                    dsp = dsp,
                    palette = palette,
                    onToggleAutoHd = onToggleAutoHd,
                    onCycleSpatial = onCycleSpatial,
                    onToggleVocal = onToggleVocal,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }

            // Spotify-Style Mood Chips
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(moods) { mood ->
                        val active = mood == selectedMood
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (active) palette.primary
                                    else palette.glassTint
                                )
                                .clickable { onSelectMood(mood) }
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = mood,
                                color = if (active) Color(0xFF07080B) else palette.onSurfaceMuted,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }

            // Spotify 2-Column Quick Picks Grid
            if (feed.quickPicks.isNotEmpty()) {
                item {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Quick Picks",
                            color = palette.onSurface,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        val pairs = feed.quickPicks.chunked(2)
                        pairs.forEach { rowTracks ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowTracks.forEach { tr ->
                                    QuickPickTile(
                                        track = tr,
                                        isCurrent = tr.id == currentTrackId,
                                        palette = palette,
                                        themeConfig = themeConfig,
                                        onClick = { onPlayTrack(tr, feed.quickPicks + feed.trendingTracks) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (rowTracks.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            // Jump Back In (Recently Streamed)
            if (recentTracks.isNotEmpty()) {
                item {
                    HorizontalTrackShelf(
                        title = "Jump Back In",
                        tracks = recentTracks.take(12),
                        currentTrackId = currentTrackId,
                        palette = palette,
                        themeConfig = themeConfig,
                        onPlay = { t -> onPlayTrack(t, recentTracks) }
                    )
                }
            }

            // Editorial Charts & Featured Playlists
            if (feed.editorialPlaylists.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Charts & Featured Playlists",
                            color = palette.onSurface,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(feed.editorialPlaylists, key = { it.id }) { pl ->
                                Column(
                                    modifier = Modifier
                                        .width(148.dp)
                                        .clickable { onOpenPlaylist(pl) }
                                ) {
                                    LunarArtworkThumbnail(
                                        artworkUri = pl.imageUrl,
                                        title = pl.title,
                                        palette = palette,
                                        iconSize = 36.dp,
                                        modifier = Modifier
                                            .size(148.dp)
                                            .clip(RoundedCornerShape(16.dp))
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = pl.title,
                                        color = palette.onSurface,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = pl.subtitle,
                                        color = palette.onSurfaceMuted,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Trending Songs Shelf
            if (feed.trendingTracks.isNotEmpty()) {
                item {
                    HorizontalTrackShelf(
                        title = "Trending Now",
                        tracks = feed.trendingTracks,
                        currentTrackId = currentTrackId,
                        palette = palette,
                        themeConfig = themeConfig,
                        onPlay = { t -> onPlayTrack(t, feed.trendingTracks) }
                    )
                }
            }

            // Chill & Mood Shelf
            if (feed.chillTracks.isNotEmpty()) {
                item {
                    HorizontalTrackShelf(
                        title = if (selectedMood == "All") "Chill & Late Night" else "$selectedMood Mix",
                        tracks = feed.chillTracks,
                        currentTrackId = currentTrackId,
                        palette = palette,
                        themeConfig = themeConfig,
                        onPlay = { t -> onPlayTrack(t, feed.chillTracks) }
                    )
                }
            }

            if (feed.quickPicks.isEmpty() && feed.editorialPlaylists.isEmpty() && !feed.isLoading) {
                item {
                    LunarGlassSurface(
                        palette = palette,
                        config = themeConfig,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clickable(onClick = onRefreshFeed)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = feed.errorNote ?: "Tap to load live streaming charts",
                                color = palette.onSurface,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Tap here to retry, or use Search to stream any song.",
                                color = palette.onSurfaceMuted,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }

        // Spotify-Style Playlist Detail Sheet
        AnimatedVisibility(
            visible = openedPlaylist != null,
            enter = fadeIn() + slideInVertically { it / 4 },
            exit = fadeOut() + slideOutVertically { it / 4 }
        ) {
            openedPlaylist?.let { (pl, tracks) ->
                PlaylistDetailOverlay(
                    playlist = pl,
                    tracks = tracks,
                    isLoading = isLoadingPlaylist,
                    likedIds = likedIds,
                    currentTrackId = currentTrackId,
                    palette = palette,
                    themeConfig = themeConfig,
                    onBack = onClosePlaylist,
                    onPlayAll = {
                        tracks.firstOrNull()?.let { onPlayTrack(it, tracks) }
                    },
                    onShufflePlay = {
                        val shuffled = tracks.shuffled()
                        shuffled.firstOrNull()?.let { onPlayTrack(it, shuffled) }
                    },
                    onPlayTrack = { t -> onPlayTrack(t, tracks) },
                    onQueueNext = onQueueNext,
                    onToggleLike = onToggleLike,
                )
            }
        }
    }
}

@Composable
private fun QuickPickTile(
    track: Track,
    isCurrent: Boolean,
    palette: LunarPalette,
    themeConfig: LunarThemeConfig,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LunarGlassSurface(
        palette = palette,
        config = themeConfig,
        cornerRadius = 12.dp,
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LunarArtworkThumbnail(
                artworkUri = track.artworkUri,
                title = track.title,
                palette = palette,
                isCurrent = isCurrent,
                iconSize = 20.dp,
                modifier = Modifier.size(54.dp)
            )
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = track.title,
                    color = if (isCurrent) palette.primary else palette.onSurface,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    lineHeight = 14.sp,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun HorizontalTrackShelf(
    title: String,
    tracks: List<Track>,
    currentTrackId: String?,
    palette: LunarPalette,
    themeConfig: LunarThemeConfig,
    onPlay: (Track) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = title,
            color = palette.onSurface,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(tracks, key = { "${title}_${it.id}" }) { tr ->
                val active = tr.id == currentTrackId
                Column(
                    modifier = Modifier
                        .width(140.dp)
                        .clickable { onPlay(tr) }
                ) {
                    LunarArtworkThumbnail(
                        artworkUri = tr.artworkUri,
                        title = tr.title,
                        palette = palette,
                        isCurrent = active,
                        iconSize = 34.dp,
                        modifier = Modifier
                            .size(140.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = tr.title,
                        color = if (active) palette.primary else palette.onSurface,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val playsTag = formatCompactCount(tr.playCount)
                    Text(
                        text = if (playsTag.isNotEmpty()) "${tr.artist} • $playsTag" else tr.artist,
                        color = palette.onSurfaceMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaylistDetailOverlay(
    playlist: HomeShelfPlaylist,
    tracks: List<Track>,
    isLoading: Boolean,
    likedIds: Set<String>,
    currentTrackId: String?,
    palette: LunarPalette,
    themeConfig: LunarThemeConfig,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onShufflePlay: () -> Unit,
    onPlayTrack: (Track) -> Unit,
    onQueueNext: (Track) -> Unit,
    onToggleLike: (Track) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.backdropDeep.copy(alpha = 0.99f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .padding(horizontal = 16.dp)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 170.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = palette.onSurface)
                    }
                    Text(
                        text = playlist.subtitle,
                        color = palette.onSurfaceMuted,
                        fontSize = 12.sp
                    )
                }
            }

            item {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LunarArtworkThumbnail(
                        artworkUri = playlist.imageUrl,
                        title = playlist.title,
                        palette = palette,
                        iconSize = 56.dp,
                        modifier = Modifier
                            .size(180.dp)
                            .clip(RoundedCornerShape(22.dp))
                    )
                    Text(
                        text = playlist.title,
                        color = palette.onSurface,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(palette.primary)
                                .clickable(enabled = tracks.isNotEmpty(), onClick = onPlayAll)
                                .padding(horizontal = 22.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, tint = Color(0xFF07080B))
                            Text("Play", color = Color(0xFF07080B), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        }

                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(palette.glassTint)
                                .border(0.8.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                                .clickable(enabled = tracks.isNotEmpty(), onClick = onShufflePlay)
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.Shuffle, null, tint = palette.onSurface, modifier = Modifier.size(18.dp))
                            Text("Shuffle", color = palette.onSurface, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                        }
                    }
                }
            }

            if (isLoading) {
                item {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = palette.primary)
                    }
                }
            } else {
                items(tracks, key = { it.id }) { t ->
                    val isCurrent = t.id == currentTrackId
                    val isLiked = likedIds.contains(t.id)
                    LunarGlassSurface(
                        palette = palette,
                        config = themeConfig,
                        cornerRadius = 16.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPlayTrack(t) }
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            LunarArtworkThumbnail(
                                artworkUri = t.artworkUri,
                                title = t.title,
                                palette = palette,
                                isCurrent = isCurrent,
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = t.title,
                                    color = if (isCurrent) palette.primary else palette.onSurface,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val playsTag = formatCompactCount(t.playCount)
                                Text(
                                    text = if (playsTag.isNotEmpty()) "${t.artist} • $playsTag" else t.artist,
                                    color = palette.onSurfaceMuted,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { onToggleLike(t) }) {
                                Icon(
                                    imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = "Like",
                                    tint = if (isLiked) palette.primary else palette.onSurfaceMuted,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            IconButton(onClick = { onQueueNext(t) }) {
                                Icon(
                                    imageVector = Icons.Rounded.AddToQueue,
                                    contentDescription = "Play Next",
                                    tint = palette.onSurfaceMuted,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
