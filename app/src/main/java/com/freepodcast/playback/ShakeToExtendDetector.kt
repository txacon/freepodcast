package com.freepodcast.playback

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import kotlin.math.sqrt

/**
 * Battery-conscious accelerometer detector activated ONLY during the final 30-second sleep
 * timer window so the user can extend the timer by shaking the device.
 */
class ShakeToExtendDetector(context: Context) {

    private val sensorManager =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelerometer: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var isActive: Boolean = false
    private var onShakeCallback: (() -> Unit)? = null
    private var firstPeakElapsedMs: Long = 0L
    private var peakCount: Int = 0
    private var lastTriggerElapsedMs: Long = 0L

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent?) {
            if (!isActive || event == null || event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
            if (event.values.size < 3) return

            val gx = event.values[0] / GRAVITY_EARTH
            val gy = event.values[1] / GRAVITY_EARTH
            val gz = event.values[2] / GRAVITY_EARTH
            val gForce = sqrt(gx * gx + gy * gy + gz * gz)
            if (gForce <= SHAKE_THRESHOLD_G) return

            val nowMs = SystemClock.elapsedRealtime()
            if (lastTriggerElapsedMs > 0L && nowMs - lastTriggerElapsedMs < SHAKE_COOLDOWN_MS) {
                return
            }

            if (peakCount == 0 || nowMs - firstPeakElapsedMs > SHAKE_WINDOW_MS) {
                firstPeakElapsedMs = nowMs
                peakCount = 1
            } else if (nowMs - firstPeakElapsedMs >= MIN_PEAK_SPACING_MS) {
                peakCount = 0
                firstPeakElapsedMs = 0L
                lastTriggerElapsedMs = nowMs
                onShakeCallback?.invoke()
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    fun start(onShake: () -> Unit) {
        if (isActive) return
        val manager = sensorManager ?: return
        val sensor = accelerometer ?: return
        firstPeakElapsedMs = 0L
        peakCount = 0
        lastTriggerElapsedMs = 0L
        onShakeCallback = onShake
        val registered = manager.registerListener(
            sensorListener,
            sensor,
            SensorManager.SENSOR_DELAY_NORMAL,
        )
        if (registered) {
            isActive = true
        } else {
            onShakeCallback = null
        }
    }

    fun stop() {
        isActive = false
        onShakeCallback = null
        firstPeakElapsedMs = 0L
        peakCount = 0
        lastTriggerElapsedMs = 0L
        runCatching { sensorManager?.unregisterListener(sensorListener) }
    }

    companion object {
        private const val GRAVITY_EARTH = 9.80665f
        private const val SHAKE_THRESHOLD_G = 2.15f
        private const val SHAKE_WINDOW_MS = 800L
        private const val MIN_PEAK_SPACING_MS = 120L
        private const val SHAKE_COOLDOWN_MS = 3_000L
    }
}
