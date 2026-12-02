package com.lunar.music.brain

import com.lunar.music.model.Track
import com.lunar.music.sources.UnifiedStreamResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Converts Perchance AI text responses into ranked track lists.
 *
 * The AI generates free-form text with song suggestions. This builder
 * parses the text, resolves each suggestion against the music catalog,
 * and ranks results by relevance to the prompt and available pool.
 */
class PlaylistBuilder(
    private val streamResolver: UnifiedStreamResolver = UnifiedStreamResolver(),
) {

    companion object {
        private val SONG_PATTERN = Regex(
            """(?i)(.+?)\s*[-–—]\s*(.+?)(?:\n|$)""",
            RegexOption.MULTILINE
        )
        private val NUMBERED_PATTERN = Regex(
            """(?m)^\s*\d+[.)]\s*(.+?)\s*[-–—]\s*(.+?)\s*$"""
        )
        private val BULLET_PATTERN = Regex(
            """(?m)^\s*[-*•]\s*(.+?)\s*[-–—]\s*(.+?)\s*$"""
        )
    }

    /**
     * Parse AI-generated text into a list of (title, artist) pairs.
     */
    fun parseSuggestions(aiText: String): List<Pair<String, String>> {
        val results = mutableListOf<Pair<String, String>>()

        // Try numbered format first: "1. Song - Artist"
        NUMBERED_PATTERN.findAll(aiText).forEach { match ->
            val title = match.groupValues[1].trim().trim('"', '\'')
            val artist = match.groupValues[2].trim().trim('"', '\'')
            if (title.isNotBlank() && artist.isNotBlank()) {
                results.add(title to artist)
            }
        }

        if (results.isNotEmpty()) return results.distinct()

        // Try bullet format: "- Song - Artist"
        BULLET_PATTERN.findAll(aiText).forEach { match ->
            val title = match.groupValues[1].trim().trim('"', '\'')
            val artist = match.groupValues[2].trim().trim('"', '\'')
            if (title.isNotBlank() && artist.isNotBlank()) {
                results.add(title to artist)
            }
        }

        if (results.isNotEmpty()) return results.distinct()

        // Fallback: generic "Song - Artist" pattern
        SONG_PATTERN.findAll(aiText).forEach { match ->
            val title = match.groupValues[1].trim().trim('"', '\'')
            val artist = match.groupValues[2].trim().trim('"', '\'')
            if (title.isNotBlank() && artist.isNotBlank() && title.length < 80) {
                results.add(title to artist)
            }
        }

        return results.distinct().take(12)
    }

    /**
     * Build a playlist from AI suggestions by resolving against the music pool.
     *
     * @param aiText Raw AI-generated text
     * @param seedTrack Optional seed track to anchor the playlist
     * @param pool Available tracks to resolve against
     * @return Ordered list of resolved tracks
     */
    suspend fun buildFromAiText(
        aiText: String,
        seedTrack: Track?,
        pool: List<Track>,
    ): List<Track> = withContext(Dispatchers.IO) {
        val suggestions = parseSuggestions(aiText)
        if (suggestions.isEmpty()) {
            // Fallback: return pool tracks
            return@withContext if (seedTrack != null) {
                (listOf(seedTrack) + pool.filter { it.id != seedTrack.id }).take(8)
            } else {
                pool.take(8)
            }
        }

        val resolved = mutableListOf<Track>()
        val usedIds = mutableSetOf<String>()

        // Add seed track first if present
        seedTrack?.let {
            resolved.add(it)
            usedIds.add(it.id)
        }

        // Resolve each AI suggestion against the pool
        for ((title, artist) in suggestions) {
            val match = pool.firstOrNull { track ->
                track.id !in usedIds &&
                    (track.title.contains(title, ignoreCase = true) ||
                            title.contains(track.title, ignoreCase = true)) &&
                    (track.artist.contains(artist, ignoreCase = true) ||
                            artist.contains(track.artist, ignoreCase = true))
            }
            if (match != null && match.id !in usedIds) {
                resolved.add(match)
                usedIds.add(match.id)
            }
        }

        // Fill remaining slots with pool tracks if needed
        if (resolved.size < 8) {
            pool.filter { it.id !in usedIds }
                .take(8 - resolved.size)
                .forEach { resolved.add(it) }
        }

        resolved.take(12)
    }

    /**
     * Rank tracks by relevance to the prompt using simple keyword matching.
     * Used as a fallback when AI is unavailable.
     */
    fun rankByPrompt(prompt: String, pool: List<Track>): List<Track> {
        val keywords = prompt.lowercase().split(Regex("\\s+"))
            .filter { it.length > 2 }
            .toSet()

        return pool.sortedByDescending { track ->
            var score = 0
            val titleLower = track.title.lowercase()
            val artistLower = track.artist.lowercase()
            val albumLower = track.album.lowercase()

            for (kw in keywords) {
                if (titleLower.contains(kw)) score += 3
                if (artistLower.contains(kw)) score += 2
                if (albumLower.contains(kw)) score += 1
            }
            score
        }
    }
}
