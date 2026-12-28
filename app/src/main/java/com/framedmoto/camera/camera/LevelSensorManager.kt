package com.framedmoto.camera.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Computes smoothed horizon roll angle (degrees) and pitch tilt using accelerometer
 * so the viewfinder can display a live horizon level and confirm steady framing.
 */
class LevelSensorManager(
    context: Context,
    private val onAngleChanged: (rollDeg: Float, pitchDeg: Float, isLevel: Boolean) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accelSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var smoothedRoll = 0f
    private var smoothedPitch = 0f
    private val alpha = 0.16f

    fun start() {
        accelSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]

        // Portrait roll around Z-axis (0 deg when vertical and level)
        val roll = Math.toDegrees(atan2(-x.toDouble(), y.toDouble())).toFloat()
        val normXY = sqrt((x * x + y * y).toDouble()).toFloat().coerceAtLeast(0.001f)
        val pitch = Math.toDegrees(atan2(z.toDouble(), normXY.toDouble())).toFloat()

        smoothedRoll += alpha * (roll - smoothedRoll)
        smoothedPitch += alpha * (pitch - smoothedPitch)

        val isLevel = abs(smoothedRoll) < 2.2f
        onAngleChanged(smoothedRoll, smoothedPitch, isLevel)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
