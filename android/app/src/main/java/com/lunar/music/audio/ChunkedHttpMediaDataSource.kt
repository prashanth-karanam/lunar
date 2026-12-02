package com.lunar.music.audio

import android.media.MediaDataSource
import java.net.HttpURLConnection
import java.net.URL
import java.util.LinkedHashMap
import java.util.regex.Pattern

/**
 * Sliding 256 KB multi-page LRU HTTP Range MediaDataSource for MediaExtractor.
 * Keeps header/moov blocks cached in RAM across seeks so skipping to middle or scrubbing
 * executes in a single range fetch without losing container metadata.
 */
class ChunkedHttpMediaDataSource(
    private val streamUrl: String,
) : MediaDataSource() {

    private val chunkSize = 262_144L // 256 KB
    private var totalSize: Long = -1L

    // Keep up to 8 pages (~2 MB) hot so header/moov & nearby seek targets stay cached.
    // 12 pages used to be pinned per open stream, on top of the decoder ring buffers.
    private val pageCache = object : LinkedHashMap<Long, ByteArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>?): Boolean =
            size > MAX_CACHED_PAGES
    }

    @Volatile
    private var closed: Boolean = false

    init {
        try {
            val matcher = Pattern.compile("[?&]clen=(\\d+)").matcher(streamUrl)
            if (matcher.find()) {
                totalSize = matcher.group(1)?.toLongOrNull() ?: -1L
            }
        } catch (_: Exception) {
        }
    }

    private fun fetchPage(pageStart: Long): ByteArray? {
        if (closed) return null
        if (totalSize > 0 && pageStart >= totalSize) return null

        for (attempt in 0..1) {
            var conn: HttpURLConnection? = null
            try {
                val endPos = if (totalSize > 0) {
                    minOf(totalSize - 1, pageStart + chunkSize - 1)
                } else {
                    pageStart + chunkSize - 1
                }

                conn = (URL(streamUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 8_000
                    readTimeout = 8_000
                    setRequestProperty("User-Agent", "stagefright/1.2 (Linux;Android 14)")
                    setRequestProperty("Range", "bytes=$pageStart-$endPos")
                }

                val code = conn.responseCode
                if (code != 206 && code != 200) {
                    continue
                }

                val cr = conn.getHeaderField("Content-Range")
                if (cr != null && cr.contains("/")) {
                    val totStr = cr.substringAfterLast("/").trim()
                    if (totStr != "*") {
                        totStr.toLongOrNull()?.let { totalSize = it }
                    }
                } else if (totalSize <= 0 && code == 200) {
                    val cl = conn.contentLengthLong
                    if (cl > 0) totalSize = cl
                }

                // If server ignored Range and returned 200 OK from byte 0 when pageStart > 0, don't misalign cache!
                if (code == 200 && pageStart > 0L) {
                    return null
                }

                // Read straight into the page buffer: the old ByteArrayOutputStream +
                // toByteArray() pair copied every 256 KB page twice.
                val page = ByteArray(chunkSize.toInt())
                var readTotal = 0
                conn.inputStream.use { input ->
                    while (!closed && readTotal < page.size) {
                        val n = input.read(page, readTotal, page.size - readTotal)
                        if (n == -1) break
                        readTotal += n
                    }
                }
                if (readTotal > 0) {
                    val bytes = if (readTotal == page.size) page else page.copyOf(readTotal)
                    pageCache[pageStart] = bytes
                    return bytes
                }
            } catch (_: Exception) {
            } finally {
                try {
                    conn?.disconnect()
                } catch (_: Exception) {
                }
            }
        }
        return null
    }

    @Synchronized
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (closed || position < 0L) return -1
        if (size == 0) return 0
        if (totalSize <= 0L && !pageCache.containsKey(0L)) {
            fetchPage(0L) ?: return -1
        }
        if (totalSize > 0L && position >= totalSize) return -1

        val pageStart = (position / chunkSize) * chunkSize
        val pageBytes = pageCache[pageStart] ?: fetchPage(pageStart) ?: return -1
        val pageOffset = (position - pageStart).toInt()
        if (pageOffset < 0 || pageOffset >= pageBytes.size) return -1

        val avail = minOf(size, pageBytes.size - pageOffset)
        if (avail <= 0) return -1

        System.arraycopy(pageBytes, pageOffset, buffer, offset, avail)
        return avail
    }

    @Synchronized
    override fun getSize(): Long {
        if (closed) return -1L
        if (totalSize <= 0L && !pageCache.containsKey(0L)) {
            fetchPage(0L)
        }
        return if (totalSize > 0L) totalSize else -1L
    }

    @Synchronized
    override fun close() {
        closed = true
        pageCache.clear()
    }

    private companion object {
        const val MAX_CACHED_PAGES = 8
    }
}
