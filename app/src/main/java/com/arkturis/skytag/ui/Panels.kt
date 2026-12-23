package com.arkturis.skytag.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import android.hardware.SensorManager
import com.arkturis.skytag.Settings
import com.arkturis.skytag.geo.TrafficFilter
import com.arkturis.skytag.sensors.OrientationTracker
import com.arkturis.skytag.data.Aircraft
import com.arkturis.skytag.data.Names
import com.arkturis.skytag.geo.Enu
import java.util.Locale
import kotlin.math.roundToInt

/** Inset window for the selected target, styled like a G1000 traffic/info window. Not modal, so the view stays live. */
@Composable
fun DetailsWindow(ac: Aircraft, enu: Enu?, nowMs: Long, onClose: () -> Unit, modifier: Modifier = Modifier, on3d: (() -> Unit)? = null) {
    val c = LocalPfd.current
    val ctx = LocalContext.current
    val flight = Names.flight(ac.callsign)
    val maxH = (LocalConfiguration.current.screenHeightDp * 0.42f).dp
    Column(modifier.fillMaxWidth().heightIn(max = maxH).pfdPanel(c, highlight = c.selected)) {
        // Title bar
        Row(
            Modifier.fillMaxWidth().background(c.border.copy(alpha = 0.35f)).padding(start = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("TARGET", style = pfdText(11, c.text, bold = false))
            Spacer(Modifier.width(8.dp))
            Text(flight ?: ac.label, style = pfdText(17, trafficColor(ac, true, c)), modifier = Modifier.weight(1f))
            Softkey("CLR", Modifier.width(64.dp), onClick = onClose)
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(Names.type(ac), style = pfdText(15, c.text))
            if (flight == null && ac.operator != null) Text(ac.operator.uppercase(), style = pfdText(12, c.text, bold = false))
            val emergency = when {
                ac.squawk == "7700" || ac.emergency == "general" -> "EMERGENCY 7700"
                ac.squawk == "7600" || ac.emergency == "nordo" -> "RADIO FAILURE 7600"
                ac.squawk == "7500" || ac.emergency == "unlawful" -> "UNLAWFUL INTERFERENCE 7500"
                ac.emergency != null -> "EMERGENCY ${ac.emergency.uppercase()}"
                else -> null
            }
            if (emergency != null) {
                Text(emergency, style = pfdText(13, Color.Black), modifier = Modifier.padding(top = 4.dp).background(c.warning).padding(horizontal = 6.dp, vertical = 2.dp))
            }
            if (enu != null) {
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    BigField("DIST", Fmt.distShort(enu.groundDistM))
                    BigField("AZ", Fmt.azLabel(enu.bearingDeg.roundToInt()).let { if (it.first().isDigit()) "$it°" else "$it ${Fmt.deg(enu.bearingDeg)}" })
                    BigField("EL", Fmt.elLabel(enu.elevationDeg.roundToInt()) + "°")
                }
            }
            DataRow("ALT", if (ac.onGround) "GROUND" else Fmt.alt(ac.altBaroFt ?: ac.altGeomFt))
            if (ac.altGeomFt != null && ac.altBaroFt != null && !ac.onGround) DataRow("GPS ALT", Fmt.alt(ac.altGeomFt))
            DataRow("VS", Fmt.vrate(ac.verticalRateFpm).uppercase())
            DataRow("GS", Fmt.speed(ac.groundSpeedKt).uppercase())
            DataRow("TRK", ac.trackDeg?.let { "${Fmt.deg(it)} ${Fmt.cardinal(it)}" } ?: "---")
            if (flight != null) DataRow("CALL", ac.label)
            DataRow("REG", ac.registration ?: "---")
            DataRow("TYPE", ac.typeCode ?: "---")
            ac.year?.let { DataRow("BUILT", it) }
            DataRow("SQK", ac.squawk ?: "---")
            DataRow("ICAO", ac.hex.uppercase(Locale.US))
            DataRow("SRC", Fmt.source(ac.source).uppercase())
            DataRow("AGE", "${((nowMs - ac.reportTimeMs) / 1000.0).roundToInt().coerceAtLeast(0)}S")
            if (ac.military) DataRow("FLAG", "MILITARY")
            Spacer(Modifier.height(6.dp))
            if (on3d != null) {
                Softkey("VIEW IN 3D", Modifier.fillMaxWidth(), onClick = on3d)
                Spacer(Modifier.height(4.dp))
            }
            Softkey("TRACK ON GLOBE.ADSB.LOL", Modifier.fillMaxWidth()) {
                // Opens the public tracker for this aircraft only. The link carries the aircraft's
                // ICAO address, never the user's location.
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://globe.adsb.lol/?icao=${ac.hex}")))
            }
        }
    }
}

@Composable
private fun BigField(label: String, value: String) {
    val c = LocalPfd.current
    Column {
        Text(label, style = pfdText(10, c.text, bold = false))
        Text(value, style = pfdText(18, c.value))
    }
}

@Composable
private fun DataRow(label: String, value: String) {
    val c = LocalPfd.current
    Row(Modifier.fillMaxWidth().padding(vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(72.dp), style = pfdText(12, c.text, bold = false))
        Text(value, style = pfdText(14, c.value))
    }
}

/** Nearest-traffic list, laid out like a G1000 NRST page. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NearbySheet(items: List<Projected>, selectedHex: String?, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val c = LocalPfd.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xF2050505), shape = RectangleShape) {
        Column(Modifier.padding(horizontal = 12.dp)) {
            Text("NEAREST TRAFFIC", style = pfdText(16, c.target))
            Text("SELECT A TARGET AND THE DISPLAY WILL POINT YOU TO IT", style = pfdText(11, c.text, bold = false))
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().background(c.border.copy(alpha = 0.3f)).padding(horizontal = 6.dp, vertical = 3.dp)) {
                listOf("IDENT" to 1.3f, "TYPE" to 1f, "ALT" to 1f, "DIST" to 0.9f, "AZ / EL" to 1.1f).forEach { (h, w) ->
                    Text(h, Modifier.weight(w), style = pfdText(11, c.text, bold = false))
                }
            }
        }
        val sorted = items.sortedBy { it.enu.groundDistM }
        if (sorted.isEmpty()) {
            Text("NO TRAFFIC IN RANGE", Modifier.padding(16.dp), style = pfdText(13, c.advisory))
        }
        LazyColumn(Modifier.padding(horizontal = 12.dp).padding(bottom = 24.dp)) {
            items(sorted, key = { it.ac.hex }) { p ->
                val ac = p.ac
                val sel = ac.hex == selectedHex
                Row(
                    Modifier
                        .fillMaxWidth()
                        .then(if (sel) Modifier.border(1.dp, c.selected) else Modifier)
                        .clickable { onPick(ac.hex) }
                        .padding(horizontal = 6.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(ac.label, Modifier.weight(1.3f), style = pfdText(14, trafficColor(ac, sel, c)), maxLines = 1)
                    Text(ac.typeCode ?: "---", Modifier.weight(1f), style = pfdText(13, c.text), maxLines = 1)
                    Text(if (ac.onGround) "GND" else Fmt.altShort(ac.displayAltFt), Modifier.weight(1f), style = pfdText(13, c.value), maxLines = 1)
                    Text(Fmt.distShort(p.enu.groundDistM), Modifier.weight(0.9f), style = pfdText(13, c.value), maxLines = 1)
                    Text(
                        "${Fmt.deg(p.enu.bearingDeg)} ${Fmt.elLabel(p.enu.elevationDeg.roundToInt())}°",
                        Modifier.weight(1.1f), style = pfdText(13, c.value), maxLines = 1,
                    )
                }
            }
        }
    }
}

/** Range choices in Setup, in nautical miles. */
private val RANGE_PRESETS = listOf(5f, 10f, 15f, 20f, 25f, 30f, 40f)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    settings: Settings,
    onChange: (Settings) -> Unit,
    onDismiss: () -> Unit,
    onReset: () -> Unit = {},
    onCompassHelp: () -> Unit = {},
    gpsAccuracyM: Float? = null,
    onSight: () -> Unit = {},
    onManifesto: () -> Unit = {},
    systemPowerSave: Boolean = false,
) {
    val c = LocalPfd.current
    val sliderColors = SliderDefaults.colors(thumbColor = c.target, activeTrackColor = c.target, inactiveTrackColor = c.border)
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xF2050505), shape = RectangleShape) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("SETUP", style = pfdText(18, c.target))
            Text(
                "SETTINGS ARE SAVED ON THIS PHONE ONLY AND NEVER SENT ANYWHERE.",
                style = pfdText(11, c.text.copy(alpha = 0.7f), bold = false),
            )

            Section("STATUS")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("GPS ACCURACY", Modifier.weight(1f), style = pfdText(13, c.text))
                Text(
                    gpsAccuracyM?.let { "\u00B1${it.roundToInt()} M" } ?: "NO FIX",
                    style = pfdText(13, if (gpsAccuracyM == null || gpsAccuracyM > 200f) c.advisory else c.value),
                )
            }

            Section("POWER")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("LOW POWER MODE", style = pfdText(13, c.text))
                    Text(
                        if (systemPowerSave) "On now because Battery Saver is on." else
                            "Checks for traffic every 20 s instead of 5 s and takes a location fix every 60 s " +
                                "instead of 10 s. Turns on by itself with Battery Saver.",
                        style = pfdText(11, if (systemPowerSave) c.advisory else c.text.copy(alpha = 0.7f), bold = false),
                    )
                }
                Switch(
                    checked = settings.lowPower || systemPowerSave, enabled = !systemPowerSave,
                    onCheckedChange = { onChange(settings.copy(lowPower = it)) },
                    colors = SwitchDefaults.colors(checkedTrackColor = c.target, checkedThumbColor = Color.Black),
                )
            }

            Section("TRAFFIC")
            Text("RANGE  ${settings.rangeNm.roundToInt()}NM", style = pfdText(13, c.value))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                RANGE_PRESETS.forEach { r ->
                    Softkey("${r.roundToInt()}", Modifier.weight(1f), active = settings.rangeNm.roundToInt() == r.roundToInt()) {
                        onChange(settings.copy(rangeNm = r))
                    }
                }
            }
            Text(
                "HIDE TRAFFIC BELOW  " + if (settings.minElevationDeg <= 0f) "OFF" else "${settings.minElevationDeg.roundToInt()}°",
                style = pfdText(13, c.value),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TrafficFilter.MIN_ELEVATION_STEPS.forEach { e ->
                    Softkey(if (e <= 0f) "OFF" else "${e.roundToInt()}°", Modifier.weight(1f), active = settings.minElevationDeg == e) {
                        onChange(settings.copy(minElevationDeg = e))
                    }
                }
            }
            Text(
                "Leaves off aircraft lower in the sky than this, such as traffic near the horizon hidden behind " +
                    "buildings or trees. A selected aircraft still shows, and the NRST list shows everything.",
                style = pfdText(11, c.text.copy(alpha = 0.7f), bold = false),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("SHOW TRAFFIC ON THE GROUND", Modifier.weight(1f), style = pfdText(13, c.text))
                Switch(
                    checked = settings.showGround, onCheckedChange = { onChange(settings.copy(showGround = it)) },
                    colors = SwitchDefaults.colors(checkedTrackColor = c.target, checkedThumbColor = Color.Black),
                )
            }

            Section("DISPLAY SKIN")
            Skin.entries.forEach { sk ->
                SkinRow(sk, selected = sk.id == settings.skinId) { onChange(settings.copy(skinId = sk.id)) }
            }

            Section("DISPLAY COLORS")
            PfdPalettes.all.forEach { p ->
                PaletteRow(p, selected = p.id == settings.paletteId) { onChange(settings.copy(paletteId = p.id)) }
            }

            Section("CALIBRATION")
            Text(
                "The most accurate way: sight the sun or moon. The app works out exactly where it is from your " +
                    "position and the time, and you line its marker up with the real one. This sets the compass " +
                    "and the scale.",
                style = pfdText(12, c.text, bold = false),
            )
            Softkey("SIGHT THE SUN OR MOON", Modifier.fillMaxWidth(), onClick = onSight)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("SHOW SUN AND MOON", style = pfdText(13, c.text))
                    Text(
                        "Marks them in the main view. If a marker isn't on the real sun or moon, aircraft labels " +
                            "are off by the same amount: time to sight again.",
                        style = pfdText(11, c.text.copy(alpha = 0.7f), bold = false),
                    )
                }
                Switch(
                    checked = settings.showSunMoon, onCheckedChange = { onChange(settings.copy(showSunMoon = it)) },
                    colors = SwitchDefaults.colors(checkedTrackColor = c.target, checkedThumbColor = Color.Black),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("ASK TO SIGHT WHEN THE APP OPENS", Modifier.weight(1f), style = pfdText(13, c.text))
                Switch(
                    checked = settings.askSightOnLaunch, onCheckedChange = { onChange(settings.copy(askSightOnLaunch = it)) },
                    colors = SwitchDefaults.colors(checkedTrackColor = c.target, checkedThumbColor = Color.Black),
                )
            }
            Text(
                "Or adjust by hand: point at an aircraft you can see. If its marker sits to one side, adjust the " +
                    "compass. If markers are right in the middle but drift apart toward the edges, adjust the scale.",
                style = pfdText(12, c.text, bold = false),
            )
            Text("COMPASS  ${String.format(Locale.US, "%+.0f", settings.headingOffsetDeg)}°", style = pfdText(13, c.value))
            Slider(
                value = settings.headingOffsetDeg,
                onValueChange = { onChange(settings.copy(headingOffsetDeg = it.roundToInt().toFloat())) },
                valueRange = -30f..30f, colors = sliderColors,
            )
            Text("SCALE  ${String.format(Locale.US, "%.2f", settings.scale)}×", style = pfdText(13, c.value))
            Slider(
                value = settings.scale,
                onValueChange = { onChange(settings.copy(scale = (it * 100).roundToInt() / 100f)) },
                valueRange = 0.75f..1.35f, colors = sliderColors,
            )
            Softkey("HOW TO CALIBRATE THE COMPASS", Modifier.fillMaxWidth(), onClick = onCompassHelp)
            Softkey("RESET CALIBRATION", Modifier.fillMaxWidth()) { onChange(settings.copy(headingOffsetDeg = 0f, scale = 1f)) }

            Section("PRIVACY")
            Text(
                "Your exact location stays on this phone. To fetch traffic, the app sends only your area, rounded " +
                    "to 0.1° (about 11 km), to the Arkturis aircraft position forecaster. The forecaster gathers " +
                    "aircraft positions and flight plans from several public sources, including adsb.lol, and " +
                    "answers from its own data, so your request isn't passed on to them.",
                style = pfdText(12, c.text, bold = false),
            )
            Text(
                "The 3D view also loads maps, airspace and terrain for that same rounded area from the FAA, Esri, the U.S. " +
                    "Geological Survey and Amazon Web Services, which can see your IP address. It asks before the first " +
                    "use. Its map cache is wiped when you leave it.",
                style = pfdText(12, c.text, bold = false),
            )
            Text(
                "Each request also carries a code that proves it comes from SkyTag. It's a time-based code (TOTP) " +
                    "that changes every 30 seconds and is the same for every copy of the app at that moment, so it " +
                    "can't identify you or your phone. It only lets the forecaster spend its limited data budget on " +
                    "areas SkyTag users are looking at.",
                style = pfdText(12, c.text, bold = false),
            )
            Text(
                "The app has no accounts, analytics, ads or crash reporting, and records nothing from the camera. " +
                    "The only thing it saves is these settings and your compass calibration, on this phone; they " +
                    "aren't sent anywhere or included in phone backups, and uninstalling the app deletes them.",
                style = pfdText(12, c.text, bold = false),
            )
            Text(
                "Positions come from volunteer ADS-B receivers and other public data and can be missing, delayed " +
                    "or wrong. Forecast paths are shown only for aircraft with flight-plan data; other aircraft are " +
                    "shown where they were last reported. Not for navigation.",
                style = pfdText(12, c.advisory, bold = false),
            )
            Section("ABOUT")
            Text(
                "I built SkyTag on one belief: your personal data is not a product. My manifesto explains why, " +
                    "in full. —Brad Ploeger",
                style = pfdText(12, c.text, bold = false),
            )
            Softkey("READ MY MANIFESTO  ›", Modifier.fillMaxWidth(), onClick = onManifesto)
            Spacer(Modifier.height(10.dp))
            Softkey("RESET ALL SETTINGS", Modifier.fillMaxWidth(), onClick = onReset)
        }
    }
}

/** Brad's manifesto in full. The app links to it rather than bundling a copy that can fall behind. */
internal const val MANIFESTO_URL = "https://bradploeger.com/manifesto/"

@Composable
private fun Section(title: String) {
    val c = LocalPfd.current
    Text(
        title, style = pfdText(13, c.target),
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp).background(c.border.copy(alpha = 0.25f)).padding(horizontal = 6.dp, vertical = 3.dp),
    )
}

/** One display skin option. */
@Composable
private fun SkinRow(sk: Skin, selected: Boolean, onClick: () -> Unit) {
    val c = LocalPfd.current
    Row(
        Modifier
            .fillMaxWidth()
            .border(1.dp, if (selected) c.selected else c.border.copy(alpha = 0.5f))
            .background(Color.Black)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(sk.title.uppercase(), style = if (sk == Skin.SCOPE) monoText(14, c.target) else pfdText(14, c.target))
            Text(sk.blurb, style = pfdText(11, c.text.copy(alpha = 0.7f), bold = false))
        }
        Text(if (selected) "ACTIVE" else "", style = pfdText(11, c.selected), textAlign = TextAlign.End)
    }
}

/** One colour scheme option: a miniature bracket in its colours plus swatches. */
@Composable
private fun PaletteRow(p: PfdColors, selected: Boolean, onClick: () -> Unit) {
    val c = LocalPfd.current
    Row(
        Modifier
            .fillMaxWidth()
            .border(1.dp, if (selected) c.selected else c.border.copy(alpha = 0.5f))
            .background(Color.Black)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(p.target, p.selected, p.value, p.advisory).forEach { col ->
            Box(Modifier.padding(end = 4.dp).size(14.dp).background(col))
        }
        Spacer(Modifier.width(10.dp))
        Text(p.name.uppercase(), Modifier.weight(1f), style = pfdText(14, p.target))
        Text(if (selected) "ACTIVE" else "", style = pfdText(11, c.selected), textAlign = TextAlign.End)
    }
}

/**
 * How to calibrate the compass, with the phone's own compass status shown live so you can see when
 * it has worked.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompassHelpSheet(orientation: OrientationTracker, nowMs: Long, onDismiss: () -> Unit, onSight: () -> Unit = {}) {
    val c = LocalPfd.current
    @Suppress("UNUSED_VARIABLE") val tick = nowMs   // recompose once a second for the live status
    val acc = orientation.magAccuracy
    val heading = orientation.headingAccuracyDeg
    val poor = orientation.compassPoor()
    val statusColor = when {
        acc == SensorManager.SENSOR_STATUS_ACCURACY_HIGH && !poor -> c.value
        poor -> c.warning
        else -> c.advisory
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xF2050505), shape = RectangleShape) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("CALIBRATING THE COMPASS", style = pfdText(18, c.target))
            Column(Modifier.fillMaxWidth().pfdPanel(c, highlight = statusColor).padding(10.dp)) {
                Text("LIVE STATUS", style = pfdText(10, c.text, bold = false))
                Text("COMPASS  ${OrientationTracker.accuracyLabel(acc)}", style = pfdText(16, statusColor))
                Text(
                    "HEADING ACCURACY  " + (heading?.let { "\u00B1${it.roundToInt()}\u00B0" } ?: "NOT REPORTED"),
                    style = pfdText(13, if (heading != null && heading > OrientationTracker.HEADING_POOR_DEG) c.warning else c.value),
                )
                Text(
                    if (poor) "Still reading poorly. Keep going, or move somewhere else." else "Good. The advisory clears by itself.",
                    style = pfdText(12, c.text, bold = false),
                )
            }
            HelpStep("1  GET AWAY FROM MAGNETS AND METAL",
                "Take the phone out of any magnetic case, wallet or ring mount, and keep it away from car " +
                    "dashboards, laptops, speakers, steel tables and railings. Indoors, steel framing and wiring " +
                    "throw compasses off, so go outside if you can.")
            HelpStep("2  TRACE A FIGURE 8",
                "Hold the phone and slowly draw a large figure 8 in the air, three or four times, rolling your " +
                    "wrist so the phone turns face-up, sideways and on end along the way. Take 10 to 15 seconds. " +
                    "Watch the live status above: you want MEDIUM or HIGH.")
            HelpStep("3  IF IT WON'T CLEAR",
                "Repeat the figure 8 somewhere else outside; a nearby car or buried pipe can be enough to " +
                    "spoil it. Some phones also offer compass calibration in Google Maps (tap the blue dot) or in " +
                    "their own settings.")
            HelpStep("4  SIGHT THE SUN OR MOON",
                "Once the compass reads well, sight the sun or moon to correct what's left. SkyTag works out " +
                    "exactly where it is, draws a marker there, and you drag the marker onto the real one. A " +
                    "second sighting near the edge of the screen sets the scale. Both are saved on this phone.")
            Softkey("SIGHT THE SUN OR MOON", Modifier.fillMaxWidth(), onClick = onSight)
            Text(
                "The advisory comes from the phone's own report of how well its compass is calibrated. It appears " +
                    "after 3 seconds of poor readings and clears after 1 second of good ones.",
                style = pfdText(11, c.text.copy(alpha = 0.7f), bold = false),
            )
            Softkey("CLOSE", Modifier.fillMaxWidth(), onClick = onDismiss)
        }
    }
}

@Composable
private fun HelpStep(title: String, body: String) {
    val c = LocalPfd.current
    Column {
        Text(title, style = pfdText(13, c.value))
        Text(body, style = pfdText(12, c.text, bold = false))
    }
}
