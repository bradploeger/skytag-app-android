package com.arkturis.skytag.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.arkturis.skytag.geo.CloudLayer
import com.arkturis.skytag.geo.CloudReport
import com.arkturis.skytag.geo.Clouds
import com.arkturis.skytag.geo.EnuFrame
import com.arkturis.skytag.geo.FlightCategory
import com.arkturis.skytag.geo.GeoPoint
import com.arkturis.skytag.geo.NM_TO_M
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** An airport's report with where it is from here. [grayed]: how many aircraft it's graying out. [haze]: the haze check goes by it. */
internal class StationWeather(
    val report: CloudReport, val distM: Double, val bearingDeg: Double, val grayed: Int = 0, val haze: Boolean = false,
) {
    val category = FlightCategory.of(report)
}

/** The airports nearest [me], and any farther ones in use, nearest first. */
internal fun stationsNear(me: GeoPoint, reports: List<CloudReport>, grayed: Map<String, Int>, hazeStation: String?): List<StationWeather> {
    val frame = EnuFrame(me)
    val all = reports.map { r ->
        val e = frame.toEnu(GeoPoint(r.lat, r.lon, me.hM))
        StationWeather(r, e.groundDistM, e.bearingDeg, grayed[r.station] ?: 0, r.station == hazeStation)
    }.sortedBy { it.distM }
    return all.filterIndexed { i, s -> i < NEAREST || s.grayed > 0 || s.haze }
}

private const val NEAREST = 8

/** The airport weather the cloud and haze checks go by: which way each airport is, its conditions, and what it's being used for. */
@Composable
internal fun WeatherSheet(
    me: GeoPoint?, reports: List<CloudReport>, nowMs: Long, frame: OverlayFrame, frameTick: State<Long>,
    checksOn: Boolean, hazeStation: String?, imcReduction: Boolean, onImcReduction: (Boolean) -> Unit, onDismiss: () -> Unit,
) {
    val c = LocalPfd.current
    val sideways = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    PfdSheet("Weather", onDismiss, "The latest reports from airports around you.") {
        SwitchRow(
            "IMC reduction", imcReduction,
            note = "When a nearby airport reports visibility under 10 miles, leaves out aircraft you probably can't see through it " +
                "(the far, low ones first) and asks for less traffic. A note at the top says so. Emergencies still show. " +
                "On again each time SkyTag opens, and it never changes your range in Setup.",
        ) { onImcReduction(it) }
        val grayed = frame.items.mapNotNull { p -> p.clouds?.takeIf { it.hidden }?.station }.groupingBy { it }.eachCount()
        val list = if (me == null) emptyList() else stationsNear(me, reports, grayed, hazeStation)
        if (list.isEmpty()) {
            Text(
                when {
                    !checksOn -> "Weather reports are off. To get them, turn on IMC reduction above, or Gray out traffic above clouds in Setup."
                    me == null -> "Waiting for your location."
                    else -> "No airport reports nearby yet."
                },
                style = condensedText(13, c.text),
            )
            return@PfdSheet
        }
        val current = list.filter { nowMs - it.report.timeMs <= Clouds.MAX_AGE_MS && it.category != null }
        val imc = current.count { it.category?.imc == true }
        Text(
            when {
                current.isEmpty() -> "NO CURRENT REPORTS"
                imc == 0 -> "NO IMC AT THESE AIRPORTS"
                else -> "IMC AT $imc OF ${current.size} AIRPORTS"
            },
            style = monoText(14, if (imc > 0) c.warning else c.value),
        )
        StationDial(
            list.take(NEAREST), frame, frameTick,
            Modifier.align(Alignment.CenterHorizontally).widthIn(max = if (sideways) 290.dp else 400.dp).fillMaxWidth().aspectRatio(1.12f).clearAndSetSemantics {},
        )
        list.forEach { StationRow(it, nowMs) }
        Text(
            "IMC means a ceiling under 1,000 ft or visibility under 3 miles (IFR), or worse (LIFR). MVFR is marginal and VFR is good. " +
                "Cloud heights are above the airport. The sky where you are can differ. Not for flight planning.",
            style = condensedText(11, c.text.copy(alpha = 0.7f)),
        )
    }
}

private fun categoryColor(k: FlightCategory?, c: PfdColors) = when (k) {
    FlightCategory.VFR -> c.value
    FlightCategory.MVFR -> c.advisory
    FlightCategory.IFR -> c.warning
    FlightCategory.LIFR -> c.special
    null -> c.text.copy(alpha = 0.7f)
}

@Composable
private fun StationRow(s: StationWeather, nowMs: Long) {
    val c = LocalPfd.current
    val color = categoryColor(s.category, c)
    val ageMin = ((nowMs - s.report.timeMs) / 60_000).coerceAtLeast(0)
    val old = nowMs - s.report.timeMs > Clouds.MAX_AGE_MS
    Row(
        Modifier.fillMaxWidth().pfdPanel(c, highlight = c.border.copy(alpha = 0.6f)).padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        SkyColumn(s.report, c, Modifier.size(34.dp, 50.dp).clearAndSetSemantics {})
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(s.report.station, style = monoText(15, c.target))
                Text("${Fmt.distShort(s.distM)} ${Fmt.cardinal(s.bearingDeg)}", Modifier.weight(1f), style = monoText(12, c.text), maxLines = 1)
                // Filled in for IMC, so it doesn't take the color to tell.
                val imc = s.category?.imc == true
                Text(
                    s.category?.name ?: "—", style = monoText(12, if (imc) Color.Black else color),
                    modifier = Modifier.clip(TagShape).background(if (imc) color else Color.Transparent).border(1.dp, color, TagShape).padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            Text(Fmt.sky(s.report.layers), style = condensedText(12, c.text))
            Text("Visibility ${Fmt.visibility(s.report.visSm)}, $ageMin min ago", style = condensedText(12, c.text.copy(alpha = 0.7f)))
            if (old) Text("Too old to use", style = condensedText(12, c.advisory))
            if (s.haze) Text("Used for the haze check", style = condensedText(12, c.target))
            if (s.grayed > 0) Text("Graying out ${s.grayed} aircraft", style = condensedText(12, c.target))
        }
    }
}

/** You in the middle, north up, with an arrow toward each airport: the longer, the farther. The tick on the edge is where the phone points. */
@Composable
private fun StationDial(stations: List<StationWeather>, frame: OverlayFrame, frameTick: State<Long>, modifier: Modifier) {
    val c = LocalPfd.current
    val measurer = rememberTextMeasurer()
    Canvas(modifier) {
        if (frameTick.value < 0L) return@Canvas   // reading the tick keeps the pointing tick moving
        val mid = center
        val labelR = size.height / 2 - 17 * density
        val r = labelR - 34 * density
        val far = stations.maxOf { it.distM }.coerceAtLeast(5 * NM_TO_M)
        // Close airports would all crowd the middle at true scale, so distances are drawn by their square root.
        fun len(m: Double) = (r * sqrt(m / far)).toFloat()
        fun at(deg: Double, d: Float) = Offset(mid.x + d * sin(Math.toRadians(deg)).toFloat(), mid.y - d * cos(Math.toRadians(deg)).toFloat())

        for (nm in RINGS_NM) if (nm * NM_TO_M <= far) {
            drawCircle(c.border.copy(alpha = 0.55f), len(nm * NM_TO_M), mid, style = Stroke(1 * density))
        }
        drawCircle(c.border, r, mid, style = Stroke(1 * density))
        for (d in 0 until 360 step 30) drawLine(c.border, at(d.toDouble(), r), at(d.toDouble(), r - (if (d % 90 == 0) 8 else 4) * density), 1 * density)
        val north = measurer.measure("N", monoText(10, c.text))
        drawText(north, topLeft = at(0.0, r - 15 * density) - Offset(north.size.width / 2f, north.size.height / 2f))

        // Held flat, the phone points at the ground and its direction means nothing.
        val aim = frame.aimAzDeg
        if (aim != null && abs(frame.aimElDeg ?: 90.0) < 65) {
            drawPath(triangle(at(aim, r - 9 * density), at(aim - 3.5, r + 3 * density), at(aim + 3.5, r + 3 * density)), c.selected)
        }

        val spread = spreadAngles(stations.map { it.bearingDeg }, MIN_LABEL_GAP_DEG)
        stations.forEachIndexed { i, s ->
            val color = categoryColor(s.category, c)
            val d = len(s.distM).coerceAtLeast(14 * density)
            val tip = at(s.bearingDeg, d)
            drawLine(color.copy(alpha = 0.3f), tip, at(spread[i], r + 6 * density), 1 * density)
            drawLine(color, at(s.bearingDeg, 7 * density), at(s.bearingDeg, d - 6 * density), 2 * density)
            val side = Math.toDegrees(4.0 * density / d)
            drawPath(triangle(tip, at(s.bearingDeg - side, d - 9 * density), at(s.bearingDeg + side, d - 9 * density)), color)
            drawLabel(measurer, s, at(spread[i], labelR), color, c)
        }
        drawCircle(c.selected, 3.5f * density, mid)
    }
}

private val RINGS_NM = listOf(5, 10, 20, 40)
private const val MIN_LABEL_GAP_DEG = 27.0

private fun triangle(a: Offset, b: Offset, c: Offset) = Path().apply { moveTo(a.x, a.y); lineTo(b.x, b.y); lineTo(c.x, c.y); close() }

private fun DrawScope.drawLabel(measurer: TextMeasurer, s: StationWeather, at: Offset, color: Color, c: PfdColors) {
    val name = measurer.measure(s.report.station, monoText(12, color))
    val dist = measurer.measure(Fmt.distShort(s.distM), condensedText(10, c.text))
    val h = name.size.height + dist.size.height * 0.85f
    val w = maxOf(name.size.width, dist.size.width).toFloat()
    val x = at.x.coerceIn(w / 2, size.width - w / 2)
    val y = (at.y - h / 2).coerceIn(0f, (size.height - h).coerceAtLeast(0f))
    drawText(name, topLeft = Offset(x - name.size.width / 2f, y))
    drawText(dist, topLeft = Offset(x - dist.size.width / 2f, y + name.size.height * 0.88f))
}

/** Moves directions apart, as little as it can, until neighbors are at least [gap] degrees from each other all the way around. */
internal fun spreadAngles(deg: List<Double>, gap: Double): List<Double> {
    if (deg.size < 2) return deg
    val g = minOf(gap, 360.0 / deg.size)
    val order = deg.indices.sortedBy { deg[it] }
    val a = order.map { deg[it] }.toDoubleArray()
    for (round in 0 until 200) {
        var moved = false
        for (i in a.indices) {
            val j = (i + 1) % a.size
            val between = a[j] - a[i] + if (j == 0) 360.0 else 0.0
            if (between < g - 0.01) {
                val push = (g - between) / 2
                a[i] -= push; a[j] += push; moved = true
            }
        }
        if (!moved) break
    }
    val out = DoubleArray(deg.size)
    order.forEachIndexed { k, i -> out[i] = a[k] }
    return out.toList()
}

/** A slice of the sky over an airport: its cloud layers by height, each as wide as it covers the sky, over the ground. Haze fills the bottom. */
@Composable
private fun SkyColumn(r: CloudReport, c: PfdColors, modifier: Modifier) {
    Canvas(modifier) {
        val ground = size.height - 2 * density
        val vis = r.visSm
        if (vis != null && vis < 7) drawRect(c.text.copy(alpha = (0.45f - 0.05f * vis.toFloat())), Offset(0f, ground * 0.55f), Size(size.width, ground * 0.45f))
        drawLine(c.border, Offset(0f, ground), Offset(size.width, ground), 2 * density)
        for (l in r.layers.sortedByDescending { it.baseFt }) {
            // Low clouds matter most, so the scale is stretched at the bottom.
            val y = ground - 5 * density - (ground - 11 * density) * sqrt((l.baseFt / TOP_FT).coerceIn(0f, 1f))
            val puffs = when (l.cover) { CloudLayer.Cover.FEW -> 1; CloudLayer.Cover.SCT -> 2; CloudLayer.Cover.BKN -> 3; CloudLayer.Cover.OVC -> 4 }
            val w = size.width / 4
            val left = (size.width - puffs * w) / 2
            val color = c.text.copy(alpha = if (l.cover >= CloudLayer.Cover.BKN) 1f else 0.6f)
            // A dark copy a little bigger goes under each layer, so ones close together don't run into each other.
            for ((ink, grow) in listOf(c.panel.copy(alpha = 1f) to 1.5f * density, color.compositeOver(c.panel.copy(alpha = 1f)) to 0f)) {
                for (i in 0 until puffs) drawCircle(ink, w * 0.42f + grow, Offset(left + (i + 0.5f) * w, y))
                drawRect(ink, Offset(left + w * 0.08f - grow, y + w * 0.08f), Size(puffs * w - w * 0.16f + 2 * grow, w * 0.34f + grow))
            }
        }
    }
}

private const val TOP_FT = 25_000f
