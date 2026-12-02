package com.lunar.music.audio

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Exercises the sliding page cache against a real loopback HTTP server that honours
 * Range requests, so both the byte plumbing and the LRU eviction policy are covered.
 */
class ChunkedHttpMediaDataSourceTest {

    private val pageSize = 262_144
    private val pageCount = 9
    private val payload = ByteArray(pageSize * pageCount) { i -> ((i * 31 + 7) and 0xFF).toByte() }
    private val ranges = CopyOnWriteArrayList<String>()

    private lateinit var server: ServerSocket
    private var port = 0
    private val running = AtomicBoolean(true)
    private lateinit var worker: Thread

    @Before
    fun startServer() {
        server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        port = server.localPort
        worker = Thread {
            while (running.get()) {
                try {
                    server.accept().use { socket -> handle(socket) }
                } catch (_: Exception) {
                    if (!running.get()) return@Thread
                }
            }
        }.apply { isDaemon = true; start() }
    }

    @After
    fun stopServer() {
        running.set(false)
        try { server.close() } catch (_: Exception) {}
        worker.join(2000)
        ranges.clear()
    }

    private fun handle(socket: java.net.Socket) {
        val input = BufferedInputStream(socket.getInputStream())
        val header = StringBuilder()
        var state = 0
        while (state < 4) {
            val b = input.read()
            if (b == -1) return
            header.append(b.toChar())
            state = when {
                (state == 0 || state == 2) && b == '\r'.code -> state + 1
                (state == 1 || state == 3) && b == '\n'.code -> state + 1
                else -> 0
            }
        }
        val lines = header.toString().split("\r\n")
        val rangeLine = lines.firstOrNull { it.startsWith("Range:", ignoreCase = true) }
        val rangeValue = rangeLine?.substringAfter(':')?.trim()
        ranges.add(rangeValue ?: "none")

        val (start, end) = if (rangeValue != null && rangeValue.startsWith("bytes=")) {
            val spec = rangeValue.removePrefix("bytes=").split("-")
            val s = spec.getOrNull(0)?.toLongOrNull() ?: 0L
            val e = spec.getOrNull(1)?.toLongOrNull() ?: (payload.size - 1).toLong()
            s to minOf(e, payload.size - 1L)
        } else {
            0L to payload.size - 1L
        }
        val length = (end - start + 1).toInt().coerceAtLeast(0)
        val out = socket.getOutputStream()
        val response = buildString {
            append("HTTP/1.1 206 Partial Content\r\n")
            append("Content-Range: bytes $start-$end/${payload.size}\r\n")
            append("Accept-Ranges: bytes\r\n")
            append("Content-Length: $length\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(response.toByteArray())
        out.write(payload, start.toInt(), length)
        out.flush()
    }

    private fun url(clen: Boolean = true): String {
        val base = "http://127.0.0.1:$port/audio"
        return if (clen) "$base?clen=${payload.size}" else base
    }

    @Test
    fun reportsDeclaredSizeWithoutAnyRequest() {
        val source = ChunkedHttpMediaDataSource(url())
        try {
            assertEquals(payload.size.toLong(), source.getSize())
            assertEquals(0, ranges.size)
        } finally {
            source.close()
        }
    }

    @Test
    fun readsExactBytesAtPageStartAndInsideAPage() {
        val source = ChunkedHttpMediaDataSource(url())
        try {
            val buffer = ByteArray(4096)
            assertEquals(4096, source.readAt(0L, buffer, 0, buffer.size))
            assertArrayEquals(payload.copyOfRange(0, 4096), buffer)

            val midOffset = pageSize + 1234L
            val mid = ByteArray(512)
            assertEquals(512, source.readAt(midOffset, mid, 0, mid.size))
            assertArrayEquals(payload.copyOfRange(midOffset.toInt(), midOffset.toInt() + 512), mid)
        } finally {
            source.close()
        }
    }

    @Test
    fun shortReadAtPageBoundaryThenContinuesIntoNextPage() {
        val source = ChunkedHttpMediaDataSource(url())
        try {
            val buffer = ByteArray(100)
            val position = pageSize - 10L
            assertEquals(10, source.readAt(position, buffer, 0, buffer.size))
            assertArrayEquals(payload.copyOfRange(pageSize - 10, pageSize), buffer.copyOf(10))

            val next = ByteArray(100)
            assertEquals(100, source.readAt(position + 10, next, 0, next.size))
            assertArrayEquals(payload.copyOfRange(pageSize, pageSize + 100), next)
        } finally {
            source.close()
        }
    }

    @Test
    fun keepsOnlyEightPagesAndRefetchesTheEvictedOne() {
        val source = ChunkedHttpMediaDataSource(url())
        try {
            val one = ByteArray(1)
            for (page in 0 until pageCount) {
                assertEquals(1, source.readAt(page * pageSize.toLong(), one, 0, 1))
            }
            assertEquals(pageCount, ranges.size)

            assertEquals(1, source.readAt((pageCount - 1) * pageSize.toLong(), one, 0, 1))
            assertEquals(pageCount, ranges.size)

            assertEquals(1, source.readAt(0L, one, 0, 1))
            assertEquals(pageCount + 1, ranges.size)
            assertEquals("bytes=0-${pageSize - 1}", ranges.last())
        } finally {
            source.close()
        }
    }

    @Test
    fun learnsSizeFromContentRangeWhenClenIsAbsent() {
        val source = ChunkedHttpMediaDataSource(url(clen = false))
        try {
            assertEquals(payload.size.toLong(), source.getSize())
            assertEquals(1, ranges.size)
            assertEquals(payload.size.toLong(), source.getSize())
            assertEquals(1, ranges.size)
        } finally {
            source.close()
        }
    }

    @Test
    fun closeReleasesPagesAndStopsServing() {
        val source = ChunkedHttpMediaDataSource(url(clen = false))
        assertEquals(payload.size.toLong(), source.getSize())
        source.close()

        assertEquals(-1, source.readAt(0L, ByteArray(16), 0, 16))
        assertEquals(-1L, source.getSize())
    }

    @Test
    fun zeroLengthReadTouchesNoNetwork() {
        val source = ChunkedHttpMediaDataSource(url())
        try {
            assertEquals(0, source.readAt(0L, ByteArray(8), 0, 0))
            assertEquals(0, ranges.size)
        } finally {
            source.close()
        }
    }

    @Test
    fun readsPastEndReturnMinusOne() {
        val source = ChunkedHttpMediaDataSource(url())
        try {
            assertEquals(-1, source.readAt(payload.size.toLong(), ByteArray(8), 0, 8))
            assertEquals(-1, source.readAt(-1L, ByteArray(8), 0, 8))
        } finally {
            source.close()
        }
    }
}
