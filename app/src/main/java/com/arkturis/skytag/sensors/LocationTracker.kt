package com.arkturis.skytag.sensors

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.GeomagneticField
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper

/**
 * The user's position, held in memory only. Never written to storage, never logged, never sent
 * anywhere: the network code only ever sees [com.arkturis.skytag.privacy.CoarseCell].
 */
data class UserPosition(
    val lat: Double,
    val lon: Double,
    /** Height above the WGS84 ellipsoid, metres (0 when the fix has no altitude). */
    val heightM: Double,
    val hasAltitude: Boolean,
    val accuracyM: Float?,
    /** Ellipsoid height minus sea-level height at this spot, metres, when Android knows it (API 34+). */
    val geoidSepM: Double,
    /** Magnetic declination here, degrees east of true north (computed on the phone from the built-in model). */
    val declinationDeg: Double,
    /** Ground speed from GPS, m/s, when the fix has one (used to recognise the aircraft you're riding in). */
    val speedMps: Double? = null,
)

/**
 * Uses the platform LocationManager directly (GPS, network and the platform fused provider) rather
 * than Google Play services, to keep third-party SDKs out of the app.
 */
class LocationTracker(context: Context, private val onUpdate: (UserPosition) -> Unit) : LocationListener {
    private val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private var best: Location? = null

    @SuppressLint("MissingPermission") // callers check permission first
    /**
     * Starts updates every 10 s (60 s in low power mode). Uses the platform's fused provider alone when
     * there is one (Android 12+): it already blends GPS, Wi-Fi and cell, so also asking GPS and network
     * directly would keep two or three location engines running for the same answer.
     */
    fun start(lowPower: Boolean = false) {
        val enabled = runCatching { lm.getProviders(true) }.getOrDefault(emptyList())
        val fused = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && LocationManager.FUSED_PROVIDER in enabled
        val wanted = if (fused) listOf(LocationManager.FUSED_PROVIDER)
        else listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).filter { it in enabled }
        val intervalMs = if (lowPower) 60_000L else 10_000L
        for (p in wanted) {
            runCatching { lm.getLastKnownLocation(p) }.getOrNull()?.let { consider(it) }
            runCatching { lm.requestLocationUpdates(p, intervalMs, 5f, this, Looper.getMainLooper()) }
        }
    }

    fun stop() {
        lm.removeUpdates(this)
        best = null
    }

    override fun onLocationChanged(location: Location) = consider(location)

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    private fun consider(loc: Location) {
        val cur = best
        val ageMs = (loc.time - (cur?.time ?: 0L))
        val better = cur == null ||
            ageMs > 30_000 ||
            (loc.hasAccuracy() && (!cur.hasAccuracy() || loc.accuracy <= cur.accuracy + 10f)) ||
            (ageMs > 0 && !cur.hasAccuracy())
        if (!better) return
        // Network fixes usually lack altitude; keep the last GPS altitude rather than dropping to 0.
        val prevAlt = cur?.takeIf { it.hasAltitude() }?.altitude
        best = loc
        if (!loc.hasAltitude() && prevAlt != null) loc.altitude = prevAlt
        val h = if (loc.hasAltitude()) loc.altitude else 0.0
        val sep = if (Build.VERSION.SDK_INT >= 34 && loc.hasAltitude() && loc.hasMslAltitude()) {
            loc.altitude - loc.mslAltitudeMeters
        } else 0.0
        val decl = GeomagneticField(
            loc.latitude.toFloat(), loc.longitude.toFloat(), h.toFloat(), System.currentTimeMillis(),
        ).declination.toDouble()
        onUpdate(
            UserPosition(
                lat = loc.latitude, lon = loc.longitude, heightM = h, hasAltitude = loc.hasAltitude(),
                accuracyM = if (loc.hasAccuracy()) loc.accuracy else null,
                geoidSepM = sep, declinationDeg = decl,
                speedMps = if (loc.hasSpeed()) loc.speed.toDouble() else null,
            ),
        )
    }
}
