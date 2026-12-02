package com.lunar.music.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.lunar.music.model.DspSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/**
 * Coordinates Rust NativeBridge initialization, AAudio or AudioTrack fallback output,
 * dual-deck MediaCodec decoding, crossfading, and live DSP configuration.
 */
class LunarAudioEngineController(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val decoder = MediaCodecPcmDecoder(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var fallbackAudioTrack: AudioTrack? = null
    private var fallbackJob: Job? = null
    private var decodeJobs = arrayOf<Job?>(null, null)
    private val pendingSeeks = arrayOf(AtomicLong(-1L), AtomicLong(-1L))

    @Volatile
    var engineSampleRate: Int = 48_000
        private set

    @Volatile
    var usingAAudio: Boolean = false
        private set

    @Volatile
    var activeDeck: Int = 0
        private set

    private var masterGain: Float = 1.0f
    private var duckGain: Float = 1.0f
    private var currentDsp: DspSettings = DspSettings()

    fun ensureInitialized() {
        if (!NativeBridge.isLoaded) return
        if (fallbackJob != null || usingAAudio) return

        usingAAudio = NativeBridge.nativeInit(48_000)
        engineSampleRate = NativeBridge.nativeGetSampleRate().coerceAtLeast(8000)
        applyDsp(currentDsp)

        if (!usingAAudio) {
            startAudioTrackFallback()
        }
    }

    private fun startAudioTrackFallback() {
        val minBuf = AudioTrack.getMinBufferSize(
            engineSampleRate,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(engineSampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        fallbackAudioTrack = track
        track.play()

        fallbackJob = scope.launch(Dispatchers.IO) {
            val chunk = ShortArray(2048)
            while (isActive) {
                NativeBridge.nativePullAudioFallback(chunk, chunk.size)
                track.write(chunk, 0, chunk.size)
            }
        }
    }

    fun applyDsp(dsp: DspSettings) {
        currentDsp = dsp
        if (!NativeBridge.isLoaded) return
        NativeBridge.nativeSetDspConfig(
            autoHd = dsp.autoHd,
            spatialMode = dsp.spatialMode.code,
            vocalMode = dsp.vocalMode,
            masterGain = masterGain,
            duckGain = duckGain,
        )
    }

    fun setMasterGain(gain: Float) {
        masterGain = gain.coerceIn(0f, 1.5f)
        applyDsp(currentDsp)
    }

    fun setDuckGain(gain: Float) {
        duckGain = gain.coerceIn(0f, 1.0f)
        if (NativeBridge.isLoaded) {
            NativeBridge.nativeSetDuckGain(duckGain)
        }
    }

    fun setPlaying(playing: Boolean) {
        if (!NativeBridge.isLoaded) return
        NativeBridge.nativeSetPlaying(playing)
    }

    fun seekInPlace(targetMs: Long): Boolean {
        val deck = activeDeck
        val activeJob = decodeJobs.getOrNull(deck) ?: return false
        if (!activeJob.isActive) return false
        pendingSeeks[deck].set(targetMs.coerceAtLeast(0L))
        return true
    }

    fun playUriImmediate(
        mediaUri: String,
        startAtMs: Long,
        dsp: DspSettings,
        onDurationKnown: (Long) -> Unit,
        onProgressSampled: (Long) -> Unit,
        onNearEndForCrossfade: () -> Unit,
        onCompleted: () -> Unit,
        onError: (String) -> Unit,
    ) {
        ensureInitialized()
        cancelAllDecodes()
        pendingSeeks[0].set(-1L)
        pendingSeeks[1].set(-1L)
        if (!NativeBridge.isLoaded) {
            onError("Rust native audio engine not loaded")
            return
        }
        activeDeck = 0
        NativeBridge.nativeSetPlaying(false)
        NativeBridge.nativeClearDeck(0)
        NativeBridge.nativeClearDeck(1)
        NativeBridge.nativeSwitchDeckImmediate(0)
        applyDsp(dsp)

        decodeJobs[0] = scope.launch {
            decoder.decodeToDeck(
                mediaUri = mediaUri,
                deck = 0,
                targetSampleRate = engineSampleRate,
                startAtMs = startAtMs,
                silenceTrim = dsp.silenceTrim,
                crossfadeLeadMs = (dsp.crossfadeSeconds * 1000L).coerceAtLeast(1200L),
                pendingSeekMs = pendingSeeks[0],
                onDurationKnown = onDurationKnown,
                onProgressSampled = onProgressSampled,
                onNearEndForCrossfade = onNearEndForCrossfade,
                onCompleted = onCompleted,
                onError = onError,
            )
        }
        NativeBridge.nativeSetPlaying(true)
    }

    fun prebufferAndCrossfadeNext(
        mediaUri: String,
        dsp: DspSettings,
        onDurationKnown: (Long) -> Unit,
        onProgressSampled: (Long) -> Unit,
        onNearEndForCrossfade: () -> Unit,
        onCompleted: () -> Unit,
        onError: (String) -> Unit,
    ) {
        if (!NativeBridge.isLoaded) return
        val nextDeck = if (activeDeck == 0) 1 else 0
        decodeJobs[nextDeck]?.cancel()
        pendingSeeks[nextDeck].set(-1L)
        NativeBridge.nativeClearDeck(nextDeck)

        val crossfadeMs = (dsp.crossfadeSeconds * 1000).coerceIn(500, 12_000)
        var crossfadeTriggered = false

        decodeJobs[nextDeck] = scope.launch {
            decoder.decodeToDeck(
                mediaUri = mediaUri,
                deck = nextDeck,
                targetSampleRate = engineSampleRate,
                startAtMs = 0L,
                silenceTrim = dsp.silenceTrim,
                crossfadeLeadMs = crossfadeMs.toLong(),
                pendingSeekMs = pendingSeeks[nextDeck],
                onDurationKnown = onDurationKnown,
                onProgressSampled = { ms ->
                    if (!crossfadeTriggered && NativeBridge.nativeBufferedSamples(nextDeck) > engineSampleRate / 2) {
                        crossfadeTriggered = true
                        activeDeck = nextDeck
                        NativeBridge.nativeTriggerCrossfade(crossfadeMs)
                    }
                    onProgressSampled(ms)
                },
                onNearEndForCrossfade = onNearEndForCrossfade,
                onCompleted = onCompleted,
                onError = onError,
            )
        }
    }

    fun readSpectrumBands(out: FloatArray) {
        if (!NativeBridge.isLoaded) return
        NativeBridge.nativeGetSpectrumBands(out)
    }

    fun analyzeMicAwareness(
        samples: ShortArray,
        length: Int,
        conversation: Boolean,
        hazard: Boolean,
    ): Int {
        if (!NativeBridge.isLoaded) return 0
        return NativeBridge.nativeAnalyzeMicAwareness(samples, length, conversation, hazard)
    }

    private fun cancelAllDecodes() {
        decodeJobs[0]?.cancel()
        decodeJobs[1]?.cancel()
        decodeJobs[0] = null
        decodeJobs[1] = null
    }

    fun shutdown() {
        cancelAllDecodes()
        fallbackJob?.cancel()
        fallbackJob = null
        try {
            fallbackAudioTrack?.stop()
            fallbackAudioTrack?.release()
        } catch (_: Throwable) {
        }
        fallbackAudioTrack = null
        if (NativeBridge.isLoaded) {
            NativeBridge.nativeShutdown()
        }
    }
}
