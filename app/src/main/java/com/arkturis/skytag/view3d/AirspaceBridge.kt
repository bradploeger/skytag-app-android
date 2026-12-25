package com.arkturis.skytag.view3d

import com.arkturis.skytag.geo.Enu
import com.arkturis.skytag.geo.FT_TO_M
import com.arkturis.skytag.geo.ViewCone
import com.arkturis.skytag.privacy.CoarseCell
import com.arkturis.skytag.privacy.CoarseLocation
import com.arkturis.skytag.sensors.UserPosition
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.hypot

/**
 * What SkyTag and the bundled Airspace 3D page (assets/airspace) say to each other. Commands are JavaScript calls on
 * `window.airspace`; events come back as JSON text. No Android code here, so it can be unit tested.
 * The page's side is described in bradploeger.github.io, tools/airspace/app/README.md.
 */
object AirspaceBridge {
    /** Reserved by Google for apps' own files, so it never resolves on the internet. */
    const val APP_HOST = "appassets.androidplatform.net"
    const val RADIUS_NM = 60

    /**
     * The only servers the 3D view may contact. Everything else is refused, including the page's own traffic,
     * weather and airport lookups, which SkyTag doesn't use.
     */
    val ALLOWED_HOSTS = setOf(
        "services6.arcgis.com",       // FAA airspace and airports
        "tiles.arcgis.com",           // FAA charts
        "basemap.nationalmap.gov",    // USGS satellite imagery
        "s3.amazonaws.com",           // terrain heights
        "tfr.arkturis.com",           // flight restrictions (nationwide list, no location sent)
        "raw.githubusercontent.com",  // fallback copy of the same list
    )

    /**
     * Where to center the area: on the selected aircraft's 0.1-degree cell, never the user's. Stays at [now] until the
     * aircraft is more than half the radius away, so the scene isn't rebuilt every few miles.
     */
    fun center(now: CoarseCell?, lat: Double, lon: Double): CoarseCell {
        if (now != null) {
            val north = (lat - now.lat) * 60
            val east = (((lon - now.lon) + 540) % 360 - 180) * 60 * cos(Math.toRadians(lat))
            if (hypot(north, east) <= RADIUS_NM / 2) return now
        }
        return CoarseLocation.of(lat, lon)
    }

    /** The page, opened on a 0.1-degree cell. */
    fun startUrl(cell: CoarseCell) = "https://$APP_HOST/index.html#${cell.latText},${cell.lonText}/$RADIUS_NM"

    fun goTo(cell: CoarseCell) = "airspace.goTo({lat:${cell.latText},lon:${cell.lonText}});"

    fun setTraffic(body: String) = "airspace.setTraffic(${JSONObject.quote(body)});"

    /** The forecaster's 3D clouds and rain for the area ([com.arkturis.skytag.data.Cloud3d]), or none. Base64 has no characters to escape. */
    fun setClouds(body: ByteArray?) =
        if (body == null) "airspace.setClouds(null);" else "airspace.setClouds(\"${java.util.Base64.getEncoder().encodeToString(body)}\");"

    /** Selects an aircraft and aims the camera at it. [body] is the feed, to tell whether it lists the address with a "~". */
    fun select(hex: String?, body: String?, look: Boolean): String {
        val h = hex?.lowercase()?.takeIf { it.matches(Regex("[0-9a-f]{1,8}")) } ?: return "airspace.select(null);"
        val id = if (body?.contains("\"~$h\"", ignoreCase = true) == true) "~$h" else h
        return "airspace.select({hex:\"$id\",look:$look});"
    }

    /** How much of each edge is covered, so the scene is centered in what's left. */
    fun setInsets(topDp: Int, bottomDp: Int, rightDp: Int) = "airspace.setInsets({top:$topDp,bottom:$bottomDp,right:$rightDp});"

    /**
     * Marks the user and what their phone is pointed at, or nothing for null. This is the one place the exact position goes to the
     * page. The page only draws it: it's in none of its requests (see tools/airspace/app/README.md in the website repo).
     */
    fun setViewer(at: UserPosition?, cone: ViewCone?, rangeNm: Float): String {
        if (at == null || cone == null) return "airspace.setViewer(null);"
        val values = with(cone) { listOf(at.lat, at.lon, at.heightM, look.e, look.n, look.u, up.e, up.n, up.u, tanX, tanY) }
        if (values.any { !it.isFinite() }) return "airspace.setViewer(null);"
        fun n(v: Double, digits: Int = 4) = "%.${digits}f".format(java.util.Locale.US, v)
        fun dir(d: Enu) = "[${n(d.e)},${n(d.n)},${n(d.u)}]"
        val altFt = if (at.hasAltitude) n((at.heightM - at.geoidSepM) / FT_TO_M, 0) else "null"
        return "airspace.setViewer({lat:${n(at.lat, 5)},lon:${n(at.lon, 5)},altFt:$altFt,look:${dir(cone.look)},up:${dir(cone.up)}," +
            "tanX:${n(cone.tanX)},tanY:${n(cone.tanY)},rangeNm:${n(rangeNm.toDouble(), 0)}});"
    }

    fun view(v: View3d) = "airspace.view(\"${v.id}\");"

    fun map(m: Map3d) = "airspace.set({map:\"${m.id}\"});"

    fun maxFps(fps: Int) = "airspace.set({maxFps:$fps});"

    /** The app picks the area: dragging moves the camera but never loads another place. */
    fun options(showGround: Boolean, map: Map3d, fps: Int) =
        "airspace.set({recenterOnDrag:false,groundTraffic:$showGround,map:\"${map.id}\",maxFps:$fps,clouds:true});"

    /** File in assets/ for a request to [APP_HOST], or null if it isn't one of the page's files. */
    fun assetPath(urlPath: String?): String? {
        val p = urlPath.orEmpty().trimStart('/')
        if (p.isEmpty() || p.contains("..") || !p.matches(Regex("[A-Za-z0-9._/-]+"))) return null
        return "airspace/$p"
    }

    fun mimeType(path: String) = when (path.substringAfterLast('.')) {
        "html" -> "text/html"
        "js" -> "text/javascript"
        "json" -> "application/json"
        "woff2" -> "font/woff2"
        else -> "text/plain"
    }

    sealed interface Event {
        data object Ready : Event
        /** The area has been rebuilt; traffic and the selection need sending again. */
        data object Area : Event
        data class Status(val text: String?, val error: Boolean) : Event
        data class Selected(val item: Item?) : Event
    }

    /** Something tapped in the 3D view. [hex] is set for aircraft. */
    data class Item(val hex: String?, val title: String, val lines: List<String>)

    fun parseEvent(json: String): Event? {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
        return when (o.optString("type")) {
            "ready" -> Event.Ready
            "area" -> Event.Area
            "status" -> Event.Status(o.text("text"), o.optBoolean("error"))
            "selection" -> Event.Selected(o.optJSONObject("selection")?.let(::item))
            else -> null
        }
    }

    private fun item(s: JSONObject): Item? = when (s.optString("kind")) {
        "aircraft" -> s.text("hex")?.removePrefix("~")?.let { hex ->
            Item(
                hex, s.text("flight") ?: s.text("callsign") ?: s.text("registration") ?: hex.uppercase(),
                listOfNotNull(s.text("typeName"), if (s.optBoolean("onGround")) "On the ground" else s.feet("altitudeFt")),
            )
        }
        "airspace" -> Item(
            null, s.text("name") ?: "Airspace",
            listOfNotNull(
                s.text("detail"), s.text("floor")?.let { "Floor: $it" }, s.text("ceiling")?.let { "Ceiling: $it" },
                s.text("tfr")?.let { "TFR $it, " + if (s.optBoolean("inEffect")) "in effect" else "not yet in effect" },
            ),
        )
        "airport" -> Item(
            null, listOfNotNull(s.text("id"), s.text("name")).joinToString("  ").ifEmpty { "Airport" },
            listOfNotNull(s.text("city"), s.feet("elevationFt")?.let { "Elevation $it" }),
        )
        else -> null
    }

    private fun JSONObject.text(k: String) = if (isNull(k)) null else optString(k).trim().takeIf { it.isNotEmpty() }
    private fun JSONObject.feet(k: String) = optDouble(k, Double.NaN).takeIf { it.isFinite() }?.let { "%,d ft".format(java.util.Locale.US, Math.round(it)) }
}

enum class View3d(val id: String, val label: String) { OVERVIEW("overview", "WIDE"), TOP("top", "TOP"), SIDE("side", "SIDE") }

enum class Map3d(val id: String, val label: String) { CHART("sec", "CHART"), SATELLITE("sat", "SAT"), NONE("none", "OFF") }
