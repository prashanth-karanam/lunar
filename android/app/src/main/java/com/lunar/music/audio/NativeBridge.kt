package com.lunar.music.audio

object NativeBridge {
    @Volatile
    var isLoaded: Boolean = false
        private set

    init {
        try {
            System.loadLibrary("lunar_jni")
            isLoaded = true
        } catch (_: UnsatisfiedLinkError) {
            isLoaded = false
        }
    }

    @JvmStatic external fun nativeInit(sampleRate: Int): Boolean
    @JvmStatic external fun nativeGetSampleRate(): Int
    @JvmStatic external fun nativeSetPlaying(playing: Boolean)
    @JvmStatic external fun nativeWritePcmI16(deck: Int, pcm: ShortArray, length: Int): Int
    @JvmStatic external fun nativeAvailableWriteSamples(deck: Int): Int
    @JvmStatic external fun nativeBufferedSamples(deck: Int): Int
    @JvmStatic external fun nativeSwitchDeckImmediate(deck: Int)
    @JvmStatic external fun nativeClearDeck(deck: Int)
    @JvmStatic external fun nativeTriggerCrossfade(durationMs: Int)
    @JvmStatic external fun nativeSetDspConfig(
        autoHd: Boolean,
        spatialMode: Int,
        vocalMode: Boolean,
        masterGain: Float,
        duckGain: Float,
    )
    @JvmStatic external fun nativeSetDuckGain(duckGain: Float)
    @JvmStatic external fun nativePullAudioFallback(out: ShortArray, length: Int)
    @JvmStatic external fun nativeGetSpectrumBands(out: FloatArray)
    @JvmStatic external fun nativeGetFramesRendered(): Long
    @JvmStatic external fun nativeAnalyzeMicAwareness(
        pcm: ShortArray,
        length: Int,
        enableConversation: Boolean,
        enableHazard: Boolean,
    ): Int
    @JvmStatic external fun nativeFindSilenceTrimStartMs(
        pcm: ShortArray,
        length: Int,
        channels: Int,
        sampleRate: Int,
    ): Int
    @JvmStatic external fun nativeBrainRecordTelemetry(
        trackId: String,
        source: String,
        durationMs: Long,
        listenedMs: Long,
        skipAtMs: Long,
        seekBacks: Int,
        seekForwards: Int,
        searchOrigin: Boolean,
        manualQueue: Boolean,
    ): Int
    @JvmStatic external fun nativeShutdown()

    fun safeRecordBrainTelemetry(
        trackId: String,
        source: String,
        durationMs: Long,
        listenedMs: Long,
        skipAtMs: Long,
        seekBacks: Int,
        seekForwards: Int,
        searchOrigin: Boolean,
        manualQueue: Boolean,
    ) {
        if (!isLoaded) return
        nativeBrainRecordTelemetry(
            trackId, source, durationMs, listenedMs, skipAtMs,
            seekBacks, seekForwards, searchOrigin, manualQueue
        )
    }
}
