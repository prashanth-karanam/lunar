package com.lunar.music.sources

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.lunar.music.model.AudioSource
import com.lunar.music.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

class LocalLibraryScanner(private val context: Context) {

    suspend fun scanAudioTracks(): List<Track> = withContext(Dispatchers.IO) {
        val tracks = mutableListOf<Track>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.DATA,
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 25000"
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        try {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                null,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)

                val artBase = Uri.parse("content://media/external/audio/albumart")
                while (cursor.moveToNext()) {
                    val filePath = if (dataCol >= 0) cursor.getString(dataCol).orEmpty() else ""
                    val title = cursor.getString(titleCol) ?: "Unknown Track"
                    if (isNonMusicVoiceOrSystemClip(filePath, title)) continue

                    val id = cursor.getLong(idCol)
                    val artist = cursor.getString(artistCol)?.takeIf { it != "<unknown>" } ?: "Unknown Artist"
                    val album = cursor.getString(albumCol) ?: "Local Library"
                    val duration = cursor.getLong(durCol).coerceAtLeast(0L)
                    val albumId = cursor.getLong(albumIdCol)
                    val mime = cursor.getString(mimeCol) ?: "audio/*"

                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id
                    )
                    val artUri = if (albumId > 0L) {
                        ContentUris.withAppendedId(artBase, albumId).toString()
                    } else null

                    val badge = when {
                        mime.contains("flac", true) -> "FLAC"
                        mime.contains("mp4", true) || mime.contains("m4a", true) -> "M4A"
                        mime.contains("opus", true) -> "Opus"
                        else -> "MP3"
                    }

                    tracks += Track(
                        id = "local:$id",
                        title = title,
                        artist = artist,
                        album = album,
                        durationMs = duration,
                        source = AudioSource.LOCAL,
                        mediaUri = contentUri.toString(),
                        artworkUri = artUri,
                        bitrateLabel = badge,
                    )
                }
            }
        } catch (_: SecurityException) {
            // Permission not granted yet
        } catch (_: Exception) {
        }
        tracks
    }

    private fun isNonMusicVoiceOrSystemClip(path: String, title: String): Boolean {
        val p = path.lowercase(Locale.ROOT)
        val t = title.lowercase(Locale.ROOT)
        if (t.startsWith("aud-") && t.contains("-wa")) return true
        if (t.startsWith("ptt-") && t.contains("-wa")) return true
        return p.contains("/whatsapp voice notes/") ||
            p.contains("/whatsapp audio/") ||
            p.contains("/recordings/") ||
            p.contains("/record/") ||
            p.contains("/call") ||
            p.contains("/ringtones/") ||
            p.contains("/notifications/") ||
            p.contains("/alarms/")
    }
}
