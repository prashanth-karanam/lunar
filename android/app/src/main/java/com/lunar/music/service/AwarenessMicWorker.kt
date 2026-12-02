package com.lunar.music.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.lunar.music.audio.LunarAudioEngineController
import com.lunar.music.model.AwarenessStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Opt-in RAM-only mic listener for Conversation & Hazard Awareness.
 * Never touches disk; releases AudioRecord immediately when stopped, paused, or unplugged.
 */
class AwarenessMicWorker(
    private val context: Context,
    private val engine: LunarAudioEngineController,
    private val onStatusChanged: (AwarenessStatus) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var runningConversation = false
    private var runningHazard = false

    fun updateState(
        shouldRun: Boolean,
        enableConversation: Boolean,
        enableHazard: Boolean,
    ) {
        if (!shouldRun || (!enableConversation && !enableHazard)) {
            stop()
            return
        }
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) {
            stop()
            return
        }
        if (job?.isActive == true) {
            // Only restart when the flags actually change. This used to tear down and
            // rebuild AudioRecord on every notification refresh, glitching playback.
            if (runningConversation == enableConversation && runningHazard == enableHazard) return
            stop()
        }
        start(enableConversation, enableHazard)
    }

    private fun start(enableConversation: Boolean, enableHazard: Boolean) {
        runningConversation = enableConversation
        runningHazard = enableHazard
        job = scope.launch {
            val sampleRate = 16_000
            val frameSize = 320 // 20 ms
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(frameSize * 4)

            var recorder: AudioRecord? = null
            try {
                recorder = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf
                )
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    onStatusChanged(AwarenessStatus.INACTIVE)
                    return@launch
                }
                recorder.startRecording()
                onStatusChanged(AwarenessStatus.LISTENING)

                val buf = ShortArray(frameSize)
                var lastStatus = AwarenessStatus.LISTENING
                while (isActive) {
                    val read = recorder.read(buf, 0, buf.size)
                    if (read > 0) {
                        val code = engine.analyzeMicAwareness(
                            buf,
                            read,
                            enableConversation,
                            enableHazard
                        )
                        val st = when (code) {
                            1 -> AwarenessStatus.SPEECH_DUCKING
                            2 -> AwarenessStatus.HAZARD_DUCKING
                            else -> AwarenessStatus.LISTENING
                        }
                        if (st != lastStatus) {
                            lastStatus = st
                            onStatusChanged(st)
                        }
                    }
                }
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            } finally {
                engine.setDuckGain(1.0f)
                onStatusChanged(AwarenessStatus.INACTIVE)
                try {
                    recorder?.stop()
                } catch (_: Throwable) {
                }
                try {
                    recorder?.release()
                } catch (_: Throwable) {
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        runningConversation = false
        runningHazard = false
        engine.setDuckGain(1.0f)
        onStatusChanged(AwarenessStatus.INACTIVE)
    }
}
