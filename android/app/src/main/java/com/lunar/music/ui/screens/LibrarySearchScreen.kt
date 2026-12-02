package com.lunar.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddToQueue
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lunar.music.model.AudioSource
import com.lunar.music.model.DspSettings
import com.lunar.music.model.SearchSortMode
import com.lunar.music.model.Track
import com.lunar.music.model.formatCompactCount
import com.lunar.music.ui.components.DspQuickPillsRow
import com.lunar.music.ui.components.LunarArtworkThumbnail
import com.lunar.music.ui.components.LunarGlassSurface
import com.lunar.music.ui.theme.LunarPalette
import com.lunar.music.ui.theme.LunarThemeConfig

private data class BrowseCategory(
    val title: String,
    val query: String,
    val startColor: Color,
    val endColor: Color,
)

private val spotifyBrowseCategories = listOf(
    BrowseCategory("Top Charts", "top trending hits 2026", Color(0xFFE11D48), Color(0xFF881337)),
    BrowseCategory("Telugu Hits", "telugu latest melody hits", Color(0xFF0284C7), Color(0xFF1E3A8A)),
    BrowseCategory("Bollywood Love", "arijit singh romantic hits", Color(0xFFD97706), Color(0xFF78350F)),
    BrowseCategory("Late Night Lo-Fi", "lofi chill beats midnight", Color(0xFF7C3AED), Color(0xFF3B0764)),
    BrowseCategory("Phonk & Gym", "phonk workout bass mix", Color(0xFFDC2626), Color(0xFF450A0A)),
    BrowseCategory("English Pop", "global english pop hits", Color(0xFF059669), Color(0xFF064E3B)),
    BrowseCategory("Acoustic Covers", "unplugged acoustic cover", Color(0xFFEA580C), Color(0xFF7C2D12)),
    BrowseCategory("8D Spatial", "8d audio slowed reverb songs", Color(0xFF2563EB), Color(0xFF172554)),
)

@Composable
fun LibrarySearchScreen(
    isSearchTab: Boolean,
    likedTracks: List<Track>,
    recentTracks: List<Track>,
    localTracks: List<Track>,
    searchResults: List<Track>,
    isSearching: Boolean,
    sortMode: SearchSortMode,
    likedIds: Set<String>,
    currentTrackId: String?,
    dsp: DspSettings,
    hasAudioPermission: Boolean,
    palette: LunarPalette,
    themeConfig: LunarThemeConfig,
    onRequestAudioPermission: () -> Unit,
    onRefreshLocal: () -> Unit,
    onSearch: (String) -> Unit,
    onChangeSortMode: (SearchSortMode) -> Unit,
    onPlayTrack: (Track, List<Track>, String?) -> Unit,
    onQueueNext: (Track) -> Unit,
    onToggleLike: (Track) -> Unit,
    onToggleAutoHd: () -> Unit,
    onCycleSpatial: () -> Unit,
    onToggleVocal: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var lastLiveQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableIntStateOf(0) } // 0 = All, 1 = Songs, 2 = Mixes, 3 = Local
    var librarySegment by remember { mutableIntStateOf(0) } // 0 = Liked, 1 = Recent, 2 = On Device

    // Real-time live search while typing (debounced)
    LaunchedEffect(query, isSearchTab) {
        if (!isSearchTab) return@LaunchedEffect
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            if (lastLiveQuery.isNotEmpty()) {
                lastLiveQuery = ""
                onSearch("")
            }
            return@LaunchedEffect
        }
        if (trimmed.length >= 2 && trimmed != lastLiveQuery) {
            kotlinx.coroutines.delay(280)
            lastLiveQuery = trimmed
            onSearch(trimmed)
        }
    }

    val libraryList = when (librarySegment) {
        0 -> likedTracks
        1 -> recentTracks
        else -> localTracks
    }

    val baseList = if (isSearchTab) searchResults else libraryList
    val filtered = remember(baseList, selectedCategory, query, isSearchTab) {
        val byCategory = if (isSearchTab) {
            when (selectedCategory) {
                1 -> baseList.filter { it.source == AudioSource.YT_MUSIC || it.source == AudioSource.JIOSAAVN }
                2 -> baseList.filter { it.source == AudioSource.YOUTUBE }
                3 -> baseList.filter { it.source == AudioSource.LOCAL }
                else -> baseList
            }
        } else {
            baseList
        }
        if (!isSearchTab && query.isNotBlank()) {
            byCategory.filter {
                it.title.contains(query, ignoreCase = true) ||
                    it.artist.contains(query, ignoreCase = true)
            }
        } else {
            byCategory
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = if (isSearchTab) "Search" else "Your Library",
                    color = palette.onSurface,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (isSearchTab) {
                        "Millions of tracks, mixes & live lyrics"
                    } else {
                        "${likedTracks.size} liked • ${recentTracks.size} recent • ${localTracks.size} on device"
                    },
                    color = palette.onSurfaceMuted,
                    fontSize = 12.sp
                )
            }
            if (!isSearchTab && librarySegment == 2) {
                IconButton(onClick = onRefreshLocal) {
                    Icon(Icons.Rounded.Refresh, "Rescan On-Device", tint = palette.primary)
                }
            }
        }

        // Search input
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = {
                Text(
                    text = if (isSearchTab) "What do you want to listen to?" else "Filter your library...",
                    color = palette.onSurfaceMuted,
                    fontSize = 14.sp
                )
            },
            leadingIcon = {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = palette.primary)
            },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isSearching) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(end = 10.dp)
                                .size(18.dp),
                            strokeWidth = 2.dp,
                            color = palette.primary
                        )
                    }
                    if (query.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                query = ""
                                if (isSearchTab) {
                                    lastLiveQuery = ""
                                    onSearch("")
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear",
                                tint = palette.onSurfaceMuted
                            )
                        }
                    }
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                val trimmed = query.trim()
                if (isSearchTab && trimmed.isNotEmpty()) {
                    lastLiveQuery = trimmed
                    onSearch(trimmed)
                }
            }),
            shape = RoundedCornerShape(18.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = palette.primary,
                unfocusedBorderColor = Color.White.copy(alpha = 0.16f),
                focusedTextColor = palette.onSurface,
                unfocusedTextColor = palette.onSurface,
                focusedContainerColor = palette.glassTint.copy(alpha = 0.45f),
                unfocusedContainerColor = palette.glassTint.copy(alpha = 0.32f),
            ),
            modifier = Modifier.fillMaxWidth()
        )

        if (isSearchTab) {
            if (searchResults.isNotEmpty() || query.isNotBlank()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SearchSortMode.entries) { mode ->
                        FilterPill(
                            label = mode.label,
                            active = sortMode == mode,
                            palette = palette,
                            onClick = { onChangeSortMode(mode) }
                        )
                    }
                    val categories = listOf(0 to "All", 1 to "Songs", 2 to "Mixes", 3 to "Local")
                    items(categories) { (idx, label) ->
                        FilterPill(
                            label = label,
                            active = selectedCategory == idx,
                            palette = palette,
                            onClick = { selectedCategory = idx }
                        )
                    }
                }
            }
        } else {
            // Library segment pills: Liked Songs | Recent | On Device
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val tabs = listOf(0 to "Liked Songs", 1 to "Recently Played", 2 to "On Device")
                items(tabs) { (idx, label) ->
                    FilterPill(
                        label = label,
                        active = librarySegment == idx,
                        palette = palette,
                        onClick = {
                            librarySegment = idx
                            if (idx == 2 && !hasAudioPermission) {
                                onRequestAudioPermission()
                            } else if (idx == 2 && localTracks.isEmpty()) {
                                onRefreshLocal()
                            }
                        }
                    )
                }
            }

            DspQuickPillsRow(
                dsp = dsp,
                palette = palette,
                onToggleAutoHd = onToggleAutoHd,
                onCycleSpatial = onCycleSpatial,
                onToggleVocal = onToggleVocal,
            )
        }

        if (!isSearchTab && librarySegment == 2 && !hasAudioPermission) {
            LunarGlassSurface(
                palette = palette,
                config = themeConfig,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onRequestAudioPermission)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "Grant Audio Storage Permission",
                        color = palette.primary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Optional: tap here only if you also want to play local MP3/FLAC files.",
                        color = palette.onSurfaceMuted,
                        fontSize = 12.sp
                    )
                }
            }
        }

        // Content: Spotify Browse Grid on Empty Search OR Track List
        if (isSearchTab && filtered.isEmpty() && query.isBlank()) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 170.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Text(
                        text = "Browse All",
                        color = palette.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                items(spotifyBrowseCategories.chunked(2)) { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        pair.forEach { cat ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(84.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Brush.linearGradient(listOf(cat.startColor, cat.endColor)))
                                    .clickable {
                                        lastLiveQuery = cat.query
                                        query = cat.query
                                        onSearch(cat.query)
                                    }
                                    .padding(14.dp),
                                contentAlignment = Alignment.BottomStart
                            ) {
                                Text(
                                    text = cat.title,
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        } else if (filtered.isEmpty()) {
            LunarGlassSurface(
                palette = palette,
                config = themeConfig,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = palette.primary,
                        modifier = Modifier.size(34.dp)
                    )
                    Text(
                        text = when {
                            isSearchTab -> "No matching tracks found"
                            librarySegment == 0 -> "No Liked Songs yet"
                            librarySegment == 1 -> "No Recently Played tracks yet"
                            else -> "No on-device audio tracks found"
                        },
                        color = palette.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = when {
                            isSearchTab -> "Press Search or tap Go to discover trending tracks."
                            librarySegment == 0 -> "Tap the heart icon on any playing song to save it here."
                            librarySegment == 1 -> "Start streaming from Home or Search to build your history."
                            else -> "Add MP3/FLAC/M4A files or switch to Liked / Recent."
                        },
                        color = palette.onSurfaceMuted,
                        fontSize = 12.sp
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 170.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered, key = { it.id }) { track ->
                    val playing = track.id == currentTrackId
                    val liked = likedIds.contains(track.id)
                    TrackGlassRow(
                        track = track,
                        isCurrent = playing,
                        isLiked = liked,
                        palette = palette,
                        themeConfig = themeConfig,
                        onPlay = { onPlayTrack(track, filtered, if (isSearchTab) query else null) },
                        onToggleLike = { onToggleLike(track) },
                        onQueueNext = { onQueueNext(track) }
                    )
                }
            }
        }
    }
}

@Composable
private fun FilterPill(
    label: String,
    active: Boolean,
    palette: LunarPalette,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) palette.primary else palette.glassTint)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            color = if (active) Color(0xFF07080B) else palette.onSurfaceMuted,
            fontSize = 12.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun TrackGlassRow(
    track: Track,
    isCurrent: Boolean,
    isLiked: Boolean,
    palette: LunarPalette,
    themeConfig: LunarThemeConfig,
    onPlay: () -> Unit,
    onToggleLike: () -> Unit,
    onQueueNext: () -> Unit,
) {
    LunarGlassSurface(
        palette = palette,
        config = themeConfig,
        cornerRadius = 16.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay)
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            LunarArtworkThumbnail(
                artworkUri = track.artworkUri,
                title = track.title,
                palette = palette,
                isCurrent = isCurrent,
                iconSize = 24.dp,
                decodeSizePx = 192,
                modifier = Modifier
                    .size(50.dp)
                    .clip(RoundedCornerShape(12.dp))
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = if (isCurrent) palette.primary else palette.onSurface,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val albumSuffix = if (track.album.isNotBlank() && !track.album.equals(track.title, true)) {
                    " • ${track.album}"
                } else ""
                Text(
                    text = "${track.artist}$albumSuffix",
                    color = palette.onSurfaceMuted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                val plays = formatCompactCount(track.playCount)
                val metric = if (plays.isNotEmpty()) plays else track.bitrateLabel
                val dur = if (track.durationMs > 0L) " • ${formatDurationMs(track.durationMs)}" else ""
                Text(
                    text = "$metric$dur",
                    color = if (plays.isNotEmpty()) palette.primary else palette.secondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(onClick = onToggleLike, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = "Like",
                    tint = if (isLiked) palette.primary else palette.onSurfaceMuted,
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(onClick = onQueueNext, modifier = Modifier.size(34.dp)) {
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
