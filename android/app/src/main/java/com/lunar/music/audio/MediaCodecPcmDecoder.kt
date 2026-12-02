package com.lunar.music.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

/**
 * Hardware MediaExtractor + MediaCodec decoder streaming stereo PCM directly
 * into a Rust SPSC ring buffer deck (`0` or `1`).
 * Uses ChunkedHttpMediaDataSource for HTTP/HTTPS streams (YT Music / YouTube / JioSaavn)
 * with direct URL fallback for servers without Range support.
 */
class MediaCodecPcmDecoder(
    private val context: Context,
) {
    suspend fun decodeToDeck(
        mediaUri: String,
        deck: Int,
        targetSampleRate: Int,
        startAtMs: Long,
        silenceTrim: Boolean,
        crossfadeLeadMs: Long,
        pendingSeekMs: AtomicLong,
        onDurationKnown: (Long) -> Unit,
        onProgressSampled: (Long) -> Unit,
        onNearEndForCrossfade: () -> Unit,
        onCompleted: () -> Unit,
        onError: (String) -> Unit,
    ) = withContext(Dispatchers.IO) {
        var extractor = MediaExtractor()
        var chunkedSource: ChunkedHttpMediaDataSource? = null
        var codec: MediaCodec? = null
        try {
            if (mediaUri.startsWith("http://") || mediaUri.startsWith("https://")) {
                val chunked = ChunkedHttpMediaDataSource(mediaUri)
                chunkedSource = chunked
                try {
                    extractor.setDataSource(chunked)
                } catch (_: Exception) {
                    try {
                        chunked.close()
                    } catch (_: Throwable) {
                    }
                    chunkedSource = null
                    extractor.release()
                    extractor = MediaExtractor()
                    extractor.setDataSource(
                        mediaUri,
                        mapOf("User-Agent" to "stagefright/1.2 (Linux;Android 14)")
                    )
                }
            } else {
                extractor.setDataSource(context, Uri.parse(mediaUri), null)
            }

            var audioTrackIndex = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    trackFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || trackFormat == null) {
                onError("No audio stream found")
                return@withContext
            }

            extractor.selectTrack(audioTrackIndex)
            val durationUs = if (trackFormat.containsKey(MediaFormat.KEY_DURATION)) {
                trackFormat.getLong(MediaFormat.KEY_DURATION)
            } else 0L
            val durationMs = durationUs / 1000L
            if (durationMs > 0L) onDurationKnown(durationMs)

            if (startAtMs > 0L) {
                extractor.seekTo(startAtMs * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }

            val mime = trackFormat.getString(MediaFormat.KEY_MIME)!!
            var srcSampleRate = trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var srcChannels = trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(trackFormat, null, null, 0)
                start()
            }

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var trimmedLeadingSilence = !silenceTrim || startAtMs > 0L
            var nearEndSignaled = false
            var lastProgressEmitWallMs = 0L

            while (currentCoroutineContext().isActive && !outputDone) {
                // Fast in-place seek without tearing down MediaExtractor or HTTP moov cache
                val requestedSeek = pendingSeekMs.getAndSet(-1L)
                if (requestedSeek >= 0L) {
                    extractor.seekTo(requestedSeek * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    if (extractor.sampleTime < 0L) {
                        extractor.seekTo(requestedSeek * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    }
                    codec.flush()
                    inputDone = false
                    outputDone = false
                    trimmedLeadingSilence = true
                    nearEndSignaled = false
                    NativeBridge.nativeClearDeck(deck)
                    NativeBridge.nativeSetPlaying(true)
                    onProgressSampled(requestedSeek)
                }

                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(8_000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(
                                inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                        } else {
                            val pts = extractor.sampleTime
                            codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 8_000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            srcSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            srcChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                    }

                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val shortCount = bufferInfo.size / 2
                            val rawShorts = ShortArray(shortCount)
                            outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(rawShorts)

                            var stereoPcm = toStereoAndResample(
                                rawShorts, srcChannels, srcSampleRate, targetSampleRate
                            )

                            if (!trimmedLeadingSilence && stereoPcm.isNotEmpty()) {
                                val trimMs = NativeBridge.nativeFindSilenceTrimStartMs(
                                    stereoPcm, stereoPcm.size, 2, targetSampleRate
                                )
                                val skipSamples = ((trimMs.toLong() * targetSampleRate / 1000L) * 2)
                                    .toInt()
                                    .coerceAtMost(stereoPcm.size)
                                if (skipSamples < stereoPcm.size) {
                                    stereoPcm = stereoPcm.copyOfRange(skipSamples, stereoPcm.size)
                                    trimmedLeadingSilence = true
                                } else {
                                    stereoPcm = ShortArray(0)
                                }
                            }

                            if (stereoPcm.isNotEmpty()) {
                                pushChunkWithBackpressure(deck, stereoPcm)
                            }

                            val ptsMs = bufferInfo.presentationTimeUs / 1000L
                            if (ptsMs > 0L) {
                                val nowWall = android.os.SystemClock.uptimeMillis()
                                if (nowWall - lastProgressEmitWallMs >= 160L) {
                                    lastProgressEmitWallMs = nowWall
                                    onProgressSampled(ptsMs)
                                }
                                // Guard against premature crossfade near stream start or very short clips
                                val remainingMs = durationMs - ptsMs
                                if (!nearEndSignaled &&
                                    durationMs > 20_000L &&
                                    ptsMs > 12_000L &&
                                    crossfadeLeadMs > 0L &&
                                    remainingMs in 400L..crossfadeLeadMs
                                ) {
                                    nearEndSignaled = true
                                    onNearEndForCrossfade()
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)

                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }

                    else -> {
                        // INFO_TRY_AGAIN_LATER / OUTPUT_BUFFERS_CHANGED: yield instead of
                        // hot-spinning a core at 100% (this caused audible stutter/dropouts).
                        delay(2)
                    }
                }
            }

            if (currentCoroutineContext().isActive && outputDone) {
                // Wait for Rust audio ring buffer to drain so song isn't cut off early before speaker finishes
                while (currentCoroutineContext().isActive &&
                    NativeBridge.nativeBufferedSamples(deck) > targetSampleRate / 6
                ) {
                    delay(45)
                }
                if (currentCoroutineContext().isActive) {
                    onCompleted()
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            onError(e.message ?: "Playback decode error")
        } finally {
            try {
                codec?.stop()
            } catch (_: Throwable) {
            }
            try {
                codec?.release()
            } catch (_: Throwable) {
            }
            try {
                extractor.release()
            } catch (_: Throwable) {
            }
            try {
                chunkedSource?.close()
            } catch (_: Throwable) {
            }
        }
    }

    private suspend fun pushChunkWithBackpressure(deck: Int, samples: ShortArray) {
        var offset = 0
        while (offset < samples.size && currentCoroutineContext().isActive) {
            val avail = NativeBridge.nativeAvailableWriteSamples(deck)
            if (avail <= 0) {
                delay(12)
                continue
            }
            val toWrite = min(avail, samples.size - offset)
            val slice = if (offset == 0 && toWrite == samples.size) {
                samples
            } else {
                samples.copyOfRange(offset, offset + toWrite)
            }
            val written = NativeBridge.nativeWritePcmI16(deck, slice, slice.size)
            if (written <= 0) {
                delay(10)
            } else {
                offset += written
            }
        }
    }

    private fun toStereoAndResample(
        input: ShortArray,
        channels: Int,
        srcRate: Int,
        dstRate: Int,
    ): ShortArray {
        if (input.isEmpty() || channels <= 0) return ShortArray(0)
        val srcFrames = input.size / channels
        if (srcFrames == 0) return ShortArray(0)

        val stereo = if (channels == 2) {
            input
        } else {
            ShortArray(srcFrames * 2).also { out ->
                for (f in 0 until srcFrames) {
                    val l = input[f * channels]
                    val r = if (channels > 1) input[f * channels + 1] else l
                    out[f * 2] = l
                    out[f * 2 + 1] = r
                }
            }
        }

        if (srcRate == dstRate || srcRate <= 0 || dstRate <= 0) return stereo

        val dstFrames = ((srcFrames.toLong() * dstRate) / srcRate).toInt().coerceAtLeast(1)
        val out = ShortArray(dstFrames * 2)
        val ratio = srcRate.toDouble() / dstRate.toDouble()
        for (i in 0 until dstFrames) {
            val pos = i * ratio
            val idx0 = pos.toInt().coerceIn(0, srcFrames - 1)
            val idx1 = (idx0 + 1).coerceIn(0, srcFrames - 1)
            val frac = (pos - idx0).toFloat()
            val l0 = stereo[idx0 * 2].toFloat()
            val l1 = stereo[idx1 * 2].toFloat()
            val r0 = stereo[idx0 * 2 + 1].toFloat()
            val r1 = stereo[idx1 * 2 + 1].toFloat()
            out[i * 2] = (l0 + (l1 - l0) * frac).toInt().coerceIn(-32768, 32767).toShort()
            out[i * 2 + 1] = (r0 + (r1 - r0) * frac).toInt().coerceIn(-32768, 32767).toShort()
        }
        return out
    }
}
