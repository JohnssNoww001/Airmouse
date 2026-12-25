package com.airmouse.input

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs

/**
 * Converts phone gyroscope angular velocity into smooth cursor deltas with
 * low-pass filtering, deadzone, and instant recenter offset.
 */
class GyroController(
    context: Context,
    private val onMove: (dx: Float, dy: Float) -> Unit
) : SensorEventListener {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val gyro: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    val isAvailable: Boolean get() = gyro != null

    var sensitivity: Float = 1.5f
    var smoothing: Float = 0.35f // 0 = snappy, 0.85 = very smooth

    private var active = false
    private var lastTimestampNs = 0L
    private var smoothX = 0f
    private var smoothY = 0f
    private var biasZ = 0f
    private var biasX = 0f
    private var lastRawZ = 0f
    private var lastRawX = 0f

    fun start() {
        if (active || gyro == null) return
        active = true
        lastTimestampNs = 0L
        smoothX = 0f
        smoothY = 0f
        sensorManager.registerListener(this, gyro, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        if (!active) return
        active = false
        sensorManager.unregisterListener(this)
    }

    /** Zeroes current drift/resting angle so pointer feels centered immediately. */
    fun recenter() {
        biasZ = lastRawZ
        biasX = lastRawX
        smoothX = 0f
        smoothY = 0f
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_GYROSCOPE) return
        if (lastTimestampNs == 0L) {
            lastTimestampNs = event.timestamp
            lastRawX = event.values[0]
            lastRawZ = event.values[2]
            return
        }

        val dt = ((event.timestamp - lastTimestampNs) / 1_000_000_000f).coerceIn(0f, 0.08f)
        lastTimestampNs = event.timestamp

        lastRawX = event.values[0]
        lastRawZ = event.values[2]

        // Yaw (Z) moves horizontally, Pitch (X) moves vertically
        val rawDx = -(event.values[2] - biasZ)
        val rawDy = -(event.values[0] - biasX)

        val alpha = (1f - smoothing.coerceIn(0f, 0.88f)).coerceIn(0.12f, 1f)
        smoothX += (rawDx - smoothX) * alpha
        smoothY += (rawDy - smoothY) * alpha

        val deadzone = 0.018f
        val vx = if (abs(smoothX) < deadzone) 0f else smoothX
        val vy = if (abs(smoothY) < deadzone) 0f else smoothY

        val scale = sensitivity * 520f * dt
        val dx = vx * scale
        val dy = vy * scale
        if (dx != 0f || dy != 0f) {
            onMove(dx, dy)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
