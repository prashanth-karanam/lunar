package com.lunar.music.service

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.lunar.music.model.SmartSettings
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Low-power sensor listener active ONLY while playback is active and opt-in modes are on.
 * Handles Pocket Double-Tap, Face-Down Quick Mute, and Sleep Stillness reset.
 */
class ZeroTouchSensorController(
    context: Context,
    private val onPocketDoubleTap: () -> Unit,
    private val onFaceDownChanged: (Boolean) -> Unit,
    private val onMotionDetected: () -> Unit,
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val linearAccelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    private val proxSensor = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY)

    private var registered = false
    private var settings = SmartSettings()
    private var isNearPocket = false
    private var firstTapMs = 0L
    private var lastDoubleTapTriggerMs = 0L
    private var faceDownSinceMs = 0L
    private var isFaceDownMuted = false

    fun update(activePlayback: Boolean, smart: SmartSettings) {
        settings = smart
        val needsSensors = activePlayback && (
            smart.pocketDoubleTap || smart.faceDownMute || smart.sleepFadeMinutes > 0
        )
        if (needsSensors && !registered) {
            registered = true
            accelSensor?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
            }
            if (smart.pocketDoubleTap) {
                linearAccelSensor?.let {
                    sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
                }
                proxSensor?.let {
                    sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
                }
            }
        } else if (!needsSensors && registered) {
            unregister()
        }
    }

    fun unregister() {
        if (registered) {
            sensorManager.unregisterListener(this)
            registered = false
        }
        if (isFaceDownMuted) {
            isFaceDownMuted = false
            onFaceDownChanged(false)
        }
        faceDownSinceMs = 0L
        firstTapMs = 0L
    }

    override fun onSensorChanged(event: SensorEvent) {
        val now = System.currentTimeMillis()
        when (event.sensor.type) {
            Sensor.TYPE_PROXIMITY -> {
                val maxRange = event.sensor.maximumRange
                isNearPocket = event.values[0] < (maxRange * 0.5f).coerceAtMost(3.5f)
            }

            Sensor.TYPE_ACCELEROMETER -> {
                val x = event.values[0]
                val y = event.values[1]
                val z = event.values[2]

                // Face-Down Quick Mute hysteresis
                if (settings.faceDownMute) {
                    if (z < -8.6f && abs(x) < 3.5f && abs(y) < 3.5f) {
                        if (faceDownSinceMs == 0L) faceDownSinceMs = now
                        if (!isFaceDownMuted && now - faceDownSinceMs > 320L) {
                            isFaceDownMuted = true
                            onFaceDownChanged(true)
                        }
                    } else if (z > -4.0f) {
                        faceDownSinceMs = 0L
                        if (isFaceDownMuted) {
                            isFaceDownMuted = false
                            onFaceDownChanged(false)
                        }
                    }
                }

                // Significant motion resets stillness sleep countdown
                val mag = sqrt(x * x + y * y + z * z)
                if (abs(mag - 9.81f) > 1.4f) {
                    onMotionDetected()
                }
            }

            Sensor.TYPE_LINEAR_ACCELERATION -> {
                if (!settings.pocketDoubleTap || !isNearPocket) return
                val mag = sqrt(
                    event.values[0] * event.values[0] +
                        event.values[1] * event.values[1] +
                        event.values[2] * event.values[2]
                )
                if (mag > 9.5f && now - lastDoubleTapTriggerMs > 1200L) {
                    if (firstTapMs == 0L || now - firstTapMs > 580L) {
                        firstTapMs = now
                    } else if (now - firstTapMs >= 110L) {
                        firstTapMs = 0L
                        lastDoubleTapTriggerMs = now
                        onPocketDoubleTap()
                    }
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
