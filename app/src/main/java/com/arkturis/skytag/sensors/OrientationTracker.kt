package com.arkturis.skytag.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.view.Surface
import kotlin.math.sqrt

/**
 * Tracks which way the phone is pointing, from the fused rotation-vector sensor
 * (accelerometer + magnetometer + gyroscope where present). Readings live in memory only.
 */
class OrientationTracker(context: Context) : SensorEventListener {
    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val sensor: Sensor? = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    val available: Boolean get() = sensor != null

    // Smoothed quaternion (x, y, z, w), written on the sensor thread, read on the UI thread.
    @Volatile private var q: FloatArray? = null

    /** Sensor accuracy (SensorManager.SENSOR_STATUS_*). */
    @Volatile var accuracy: Int = SensorManager.SENSOR_STATUS_ACCURACY_HIGH
        private set

    /** Estimated heading accuracy in degrees, when the sensor reports one. */
    @Volatile var headingAccuracyDeg: Float? = null
        private set

    // The magnetometer's own calibration status is what decides the "calibrate the compass" advisory.
    // (The fused rotation sensor's status isn't used: many phones never report it as high, however
    // well the compass is calibrated, which left the advisory stuck on.)
    private val mag: Sensor? = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    /** Magnetometer accuracy (SensorManager.SENSOR_STATUS_*), or [ACCURACY_UNKNOWN] before it reports. */
    @Volatile var magAccuracy: Int = ACCURACY_UNKNOWN
        private set

    private val magListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) { magAccuracy = event.accuracy }
        override fun onAccuracyChanged(s: Sensor, acc: Int) { magAccuracy = acc }
    }

    private var poorSinceMs = 0L
    private var goodSinceMs = 0L
    private var calibrationFlag = false

    /** True when the compass is reading poorly right now (no time filtering). */
    fun compassPoor(): Boolean {
        val m = magAccuracy
        val magPoor = m == SensorManager.SENSOR_STATUS_UNRELIABLE || m == SensorManager.SENSOR_STATUS_ACCURACY_LOW
        val h = headingAccuracyDeg
        return magPoor || (h != null && h > HEADING_POOR_DEG)
    }

    /**
     * Whether to show the calibration advisory: turns on after the compass has read poorly for 3 s and
     * off after 1 s of good readings, so it doesn't flicker.
     */
    fun needsCalibration(nowMs: Long = SystemClock.elapsedRealtime()): Boolean {
        if (compassPoor()) {
            goodSinceMs = 0L
            if (poorSinceMs == 0L) poorSinceMs = nowMs
            if (nowMs - poorSinceMs >= FLAG_ON_MS) calibrationFlag = true
        } else {
            poorSinceMs = 0L
            if (goodSinceMs == 0L) goodSinceMs = nowMs
            if (nowMs - goodSinceMs >= FLAG_OFF_MS) calibrationFlag = false
        }
        return calibrationFlag
    }

    fun start() {
        // ~30 Hz, matching the overlay's redraw rate (SENSOR_DELAY_GAME would be ~50 Hz).
        sensor?.let { sm.registerListener(this, it, SAMPLE_US) }
        mag?.let { sm.registerListener(magListener, it, SensorManager.SENSOR_DELAY_UI) }
    }

    fun stop() {
        sm.unregisterListener(this)
        sm.unregisterListener(magListener)
        q = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        val v = event.values
        val x = v[0]; val y = v[1]; val z = v[2]
        val w = if (v.size >= 4) v[3] else sqrt((1f - x * x - y * y - z * z).coerceAtLeast(0f))
        if (v.size >= 5 && v[4] >= 0f) headingAccuracyDeg = Math.toDegrees(v[4].toDouble()).toFloat()
        val prev = q
        if (prev == null) {
            q = floatArrayOf(x, y, z, w)
            return
        }
        // Normalised lerp toward the new reading: light smoothing that removes jitter without lag.
        var nx = x; var ny = y; var nz = z; var nw = w
        if (prev[0] * x + prev[1] * y + prev[2] * z + prev[3] * w < 0) { nx = -x; ny = -y; nz = -z; nw = -w }
        val a = SMOOTHING
        val rx = prev[0] + a * (nx - prev[0]); val ry = prev[1] + a * (ny - prev[1])
        val rz = prev[2] + a * (nz - prev[2]); val rw = prev[3] + a * (nw - prev[3])
        val len = sqrt(rx * rx + ry * ry + rz * rz + rw * rw)
        q = floatArrayOf(rx / len, ry / len, rz / len, rw / len)
    }

    override fun onAccuracyChanged(s: Sensor, acc: Int) {
        accuracy = acc
    }

    /**
     * Current screen-to-world rotation matrix (row-major 3x3) for the given display rotation
     * (Surface.ROTATION_*), or null before the first reading.
     */
    fun screenToWorld(displayRotation: Int, out: FloatArray = FloatArray(9)): FloatArray? {
        val cur = q ?: return null
        val device = FloatArray(9)
        SensorManager.getRotationMatrixFromVector(device, cur)
        val (ax, ay) = when (displayRotation) {
            Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
            Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
            Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
            else -> return device.copyInto(out)
        }
        SensorManager.remapCoordinateSystem(device, ax, ay, out)
        return out
    }

    companion object {
        private const val SMOOTHING = 0.3f
        private const val SAMPLE_US = 33_000
        const val ACCURACY_UNKNOWN = -100
        /** Heading accuracy worse than this (when the phone reports one) counts as a poor compass. */
        const val HEADING_POOR_DEG = 30f
        private const val FLAG_ON_MS = 3_000L
        private const val FLAG_OFF_MS = 1_000L

        fun accuracyLabel(acc: Int): String = when (acc) {
            SensorManager.SENSOR_STATUS_ACCURACY_HIGH -> "HIGH"
            SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM -> "MEDIUM"
            SensorManager.SENSOR_STATUS_ACCURACY_LOW -> "LOW"
            SensorManager.SENSOR_STATUS_UNRELIABLE -> "UNRELIABLE"
            SensorManager.SENSOR_STATUS_NO_CONTACT -> "NO CONTACT"
            else -> "WAITING"
        }
    }
}
