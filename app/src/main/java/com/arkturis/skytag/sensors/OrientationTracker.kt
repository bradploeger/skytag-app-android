package com.arkturis.skytag.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.arkturis.skytag.geo.CompassAligner
import com.arkturis.skytag.geo.Platform
import kotlin.math.sqrt

/**
 * Tracks which way the phone is pointing. Readings live in memory only.
 *
 * On phones with a gyroscope this is a gyro stable platform ([Platform]): the attitude comes from Android's game
 * rotation vector (gyro and accelerometer, never the magnetometer), turned by one alignment angle. The magnetometer is
 * read only until that first alignment is found, then switched off, so steel railings, decks and overlooks can't pull
 * the picture around. A sun or moon sighting, or facing a known direction, replaces the alignment with a true-north one.
 *
 * Phones without a gyroscope keep the old behaviour: the fused rotation vector (accelerometer and magnetometer), with
 * the compass trim from Settings.
 *
 * All sensor callbacks run on the main thread, like the overlay that reads them.
 */
class OrientationTracker(context: Context) : SensorEventListener {
    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val fusedSensor: Sensor? = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val gameSensor: Sensor? = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
    // The magnetometer's own calibration status is what decides the "calibrate the compass" advisory.
    // (The fused rotation sensor's status isn't used: many phones never report it as high, however
    // well the compass is calibrated, which left the advisory stuck on.)
    private val mag: Sensor? = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
    private val main = Handler(Looper.getMainLooper())

    val available: Boolean get() = gameSensor != null || fusedSensor != null

    /** True when the phone has a gyroscope, so the stable platform is in use. */
    val hasGyro: Boolean get() = gameSensor != null

    private val platform = Platform()
    private val aligner = CompassAligner()

    // Smoothed output quaternion (x, y, z, w), read by the overlay.
    @Volatile private var q: FloatArray? = null
    // Latest unsmoothed gyro reading.
    private var lastGame: FloatArray? = null
    private var lastGameMs = 0L
    private val raw = FloatArray(4)

    /** Where the alignment came from, as Compose state so the screen follows it. */
    var alignment by mutableStateOf(Platform.Source.NONE)
        private set

    /** Sensor accuracy (SensorManager.SENSOR_STATUS_*). */
    @Volatile var accuracy: Int = SensorManager.SENSOR_STATUS_ACCURACY_HIGH
        private set

    /** Estimated heading accuracy in degrees, when the sensor reports one. */
    @Volatile var headingAccuracyDeg: Float? = null
        private set

    /** Magnetometer accuracy (SensorManager.SENSOR_STATUS_*), or [ACCURACY_UNKNOWN] before it reports. */
    @Volatile var magAccuracy: Int = ACCURACY_UNKNOWN
        private set

    /** Milliseconds since the platform was last aligned, or null when it isn't. */
    fun alignedAgoMs(nowMs: Long = SystemClock.elapsedRealtime()): Long? =
        platform.alignedAtMs.takeIf { hasGyro && platform.source != Platform.Source.NONE }?.let { nowMs - it }

    /**
     * Set when a true-north alignment was lost: the sensors were off long enough that Android restarted the gyro
     * platform, so it fell back to the compass. Cleared by realigning or [dismissAlignmentWarning].
     */
    var alignmentLost by mutableStateOf(false)
        private set

    /**
     * Set when the gyro readings stopped for a while (the app was in the background) with a true-north alignment in
     * place. Many phones keep the same frame through that, but not all, so it's worth a glance at the sun or moon marker.
     */
    var alignmentSuspect by mutableStateOf(false)
        private set

    fun dismissAlignmentWarning() { alignmentLost = false; alignmentSuspect = false }

    /**
     * Degrees added to true bearings to put them in the frame the overlay draws in. Zero once the platform is aligned
     * to true north; otherwise the frame is magnetic, so it's the declination plus the user's compass trim.
     */
    fun toSensorDeg(declinationDeg: Double, compassTrimDeg: Float): Double =
        if (hasGyro && platform.trueNorth) 0.0 else declinationDeg + compassTrimDeg

    /** True once the platform is aligned to true north (by a sighting or a known direction). */
    val trueNorth: Boolean get() = hasGyro && platform.trueNorth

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
     * off after 1 s of good readings, so it doesn't flicker. Never once the platform is aligned to true north, since the
     * compass is no longer used. While aligned to the compass, the status at the moment of alignment stands.
     */
    fun needsCalibration(nowMs: Long = SystemClock.elapsedRealtime()): Boolean {
        if (trueNorth) return false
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

    // ---- Alignment ----

    /** The current alignment, to put back if a sighting is cancelled. */
    fun snapshot(): Platform.Snapshot = platform.snapshot()

    fun restore(s: Platform.Snapshot) {
        if (!hasGyro) return
        platform.restore(s)
        alignment = platform.source
        if (platform.source == Platform.Source.NONE) { if (registered) startCompassAlignment() } else stopMagnetometer()
        republish()
    }

    /** Aligns from a sighting: the body's [trueAzDeg] lies at [platformBearingDeg] in the frame drawn now. */
    fun alignToSky(platformBearingDeg: Double, trueAzDeg: Double) = alignTrue(platformBearingDeg, trueAzDeg, Platform.Source.SKY)

    /**
     * Aligns to a known direction, [trueBearingDeg] (0 north, 90 east...), that the back camera is pointing along, or
     * the top edge of the phone when it's lying nearly flat. Returns false when there's no reading to align.
     */
    fun alignToDirection(trueBearingDeg: Double, displayRotation: Int): Boolean {
        if (!hasGyro) return false
        val m = rawScreenToWorld(displayRotation) ?: return false
        // Back camera: screen -z. If that's nearly straight up or down, the top edge (screen +y) instead.
        val at = Platform.bearingOf(-m[2].toDouble(), -m[5].toDouble())
            ?: Platform.bearingOf(m[1].toDouble(), m[4].toDouble(), minHorizontal = 0.2)
            ?: return false
        alignTrue(at, trueBearingDeg, Platform.Source.DIRECTION)
        return true
    }

    private fun alignTrue(platformBearingDeg: Double, trueBearingDeg: Double, source: Platform.Source) {
        if (!hasGyro) return
        platform.alignTo(platformBearingDeg, trueBearingDeg, source, SystemClock.elapsedRealtime())
        alignment = platform.source
        dismissAlignmentWarning()
        stopMagnetometer()
        republish()
    }

    /** Throws away the alignment and takes a fresh one from the compass. */
    fun realignToCompass() {
        if (!hasGyro) return
        platform.reset()
        alignment = platform.source
        dismissAlignmentWarning()
        if (registered) startCompassAlignment()
    }

    // ---- Lifecycle ----

    private var registered = false     // the sensors are running
    private var magOn = false
    private val hardStop = Runnable { unregisterAll() }

    fun start() {
        main.removeCallbacks(hardStop)
        if (registered) return
        registered = true
        if (hasGyro) {
            gameSensor?.let { sm.registerListener(gameListener, it, GAME_SAMPLE_US) }
            if (platform.source != Platform.Source.NONE) {
                // Android restarts the game rotation vector with a new, arbitrary yaw, so the old alignment means nothing now.
                if (platform.trueNorth) alignmentLost = true
                platform.reset()
                alignment = platform.source
            }
            startCompassAlignment()
        } else {
            fusedSensor?.let { sm.registerListener(this, it, FUSED_SAMPLE_US) }
            mag?.let { sm.registerListener(magListener, it, SensorManager.SENSOR_DELAY_UI) }
        }
    }

    /**
     * The screen no longer needs readings. The sensors keep running for [GRACE_MS] first, so turning the phone, a
     * dialog or a quick look at the 3D view doesn't cost the alignment.
     */
    fun stop() {
        main.removeCallbacks(hardStop)
        main.postDelayed(hardStop, GRACE_MS)
    }

    /** Turns everything off now (the screen is gone for good). */
    fun release() {
        main.removeCallbacks(hardStop)
        unregisterAll()
    }

    private fun unregisterAll() {
        if (!registered) return
        registered = false
        sm.unregisterListener(gameListener)
        sm.unregisterListener(this)
        sm.unregisterListener(magListener)
        magOn = false
        q = null
        lastGame = null
        lastGameMs = 0L
    }

    private fun startCompassAlignment() {
        aligner.reset()
        if (magOn) return
        magOn = true
        fusedSensor?.let { sm.registerListener(this, it, FUSED_SAMPLE_US) }
        mag?.let { sm.registerListener(magListener, it, SensorManager.SENSOR_DELAY_UI) }
    }

    private fun stopMagnetometer() {
        if (!magOn || !hasGyro) return
        magOn = false
        sm.unregisterListener(this)
        sm.unregisterListener(magListener)
    }

    // ---- Sensor events ----

    private val magListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) { magAccuracy = event.accuracy }
        override fun onAccuracyChanged(s: Sensor, acc: Int) { magAccuracy = acc }
    }

    private val gameListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val g = quat(event.values)
            val now = SystemClock.elapsedRealtime()
            if (lastGameMs != 0L && now - lastGameMs > GAP_MS && platform.trueNorth) alignmentSuspect = true
            lastGame = g
            lastGameMs = now
            if (platform.source == Platform.Source.NONE) {
                // No magnetometer at all: start from an arbitrary heading; a sighting or a known direction fixes it.
                if (fusedSensor == null) { platform.alignCompass(0.0, now); alignment = platform.source } else return
            }
            push(platform.apply(g, raw))
        }
        override fun onAccuracyChanged(s: Sensor, acc: Int) = Unit
    }

    /** The fused (magnetometer) rotation vector: the whole attitude without a gyro, else only the first alignment. */
    override fun onSensorChanged(event: SensorEvent) {
        val v = event.values
        if (v.size >= 5 && v[4] >= 0f) headingAccuracyDeg = Math.toDegrees(v[4].toDouble()).toFloat()
        val fused = quat(v)
        if (!hasGyro) { push(fused); return }
        val g = lastGame ?: return
        if (platform.source != Platform.Source.NONE) return
        val now = SystemClock.elapsedRealtime()
        val yaw = aligner.offer(Platform.yawBetween(fused, g), now) ?: return
        platform.alignCompass(yaw, now)
        alignment = platform.source
        stopMagnetometer()
        republish()
    }

    override fun onAccuracyChanged(s: Sensor, acc: Int) {
        accuracy = acc
    }

    /** Shows the new alignment at once, without easing into it. */
    private fun republish() {
        val g = lastGame ?: return
        q = if (platform.source == Platform.Source.NONE) null else platform.apply(g, FloatArray(4))
    }

    /** Light smoothing: a normalised lerp toward each new reading, which removes jitter without visible lag. */
    private fun push(target: FloatArray) {
        val prev = q
        if (prev == null) { q = target.copyOf(); return }
        var nx = target[0]; var ny = target[1]; var nz = target[2]; var nw = target[3]
        if (prev[0] * nx + prev[1] * ny + prev[2] * nz + prev[3] * nw < 0) { nx = -nx; ny = -ny; nz = -nz; nw = -nw }
        val a = if (hasGyro) GAME_SMOOTHING else FUSED_SMOOTHING
        val rx = prev[0] + a * (nx - prev[0]); val ry = prev[1] + a * (ny - prev[1])
        val rz = prev[2] + a * (nz - prev[2]); val rw = prev[3] + a * (nw - prev[3])
        val len = sqrt(rx * rx + ry * ry + rz * rz + rw * rw)
        if (!len.isFinite() || len < 1e-6f) return
        q = floatArrayOf(rx / len, ry / len, rz / len, rw / len)
    }

    private fun quat(v: FloatArray): FloatArray {
        val x = v[0]; val y = v[1]; val z = v[2]
        val w = if (v.size >= 4) v[3] else sqrt((1f - x * x - y * y - z * z).coerceAtLeast(0f))
        return floatArrayOf(x, y, z, w)
    }

    // ---- Output ----

    /**
     * Current screen-to-world rotation matrix (row-major 3x3) for the given display rotation
     * (Surface.ROTATION_*), or null before the first reading.
     */
    fun screenToWorld(displayRotation: Int, out: FloatArray = FloatArray(9)): FloatArray? =
        q?.let { toMatrix(it, displayRotation, out) }

    /** The same, unsmoothed, for taking an alignment. */
    private fun rawScreenToWorld(displayRotation: Int): FloatArray? {
        val g = lastGame ?: return null
        if (platform.source == Platform.Source.NONE) return null
        return toMatrix(platform.apply(g, FloatArray(4)), displayRotation, FloatArray(9))
    }

    private fun toMatrix(quat: FloatArray, displayRotation: Int, out: FloatArray): FloatArray {
        val device = FloatArray(9)
        SensorManager.getRotationMatrixFromVector(device, quat)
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
        private const val GAME_SMOOTHING = 0.35f
        private const val FUSED_SMOOTHING = 0.3f
        /** ~50 Hz for the gyro platform, ~30 Hz for the fused sensor. */
        private const val GAME_SAMPLE_US = 20_000
        private const val FUSED_SAMPLE_US = 33_000
        /** How long the sensors keep running after the screen stops asking for them. */
        const val GRACE_MS = 60_000L
        /** A pause in gyro readings longer than this makes a true-north alignment worth checking. */
        private const val GAP_MS = 3_000L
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
