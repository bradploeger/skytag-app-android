package com.arkturis.skytag.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import android.hardware.SensorManager
import com.arkturis.skytag.ContactAlert
import com.arkturis.skytag.Settings
import com.arkturis.skytag.geo.TrafficFilter
import com.arkturis.skytag.sensors.OrientationTracker
import com.arkturis.skytag.data.Aircraft
import com.arkturis.skytag.data.Models
import com.arkturis.skytag.data.Names
import com.arkturis.skytag.geo.CloudCheck
import com.arkturis.skytag.geo.Enu
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The selected aircraft. Not modal, so the view behind stays live. The 3D view leaves out [on3d], and with it the
 * model, since the scene already shows the aircraft.
 */
@Composable
fun DetailsWindow(ac: Aircraft, enu: Enu?, nowMs: Long, onClose: () -> Unit, modifier: Modifier = Modifier, clouds: CloudCheck? = null, on3d: (() -> Unit)? = null) {
    val c = LocalPfd.current
    val ctx = LocalContext.current
    val color = trafficColor(ac, true, c)
    val flight = Names.flight(ac.callsign)
    Window(flight ?: ac.label, color, onClose, modifier) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(Names.type(ac), style = condensedText(15, c.text, strong = true))
                    if (flight == null && ac.operator != null) Text(ac.operator, style = condensedText(12, c.text))
                    if (ac.departure != null || ac.arrival != null) FlightRoute(ac.departure, ac.arrival)
                    if (ac.military) Text("MILITARY", style = monoText(12, c.special))
                    val age = ((nowMs - ac.reportTimeMs) / 1000.0).roundToInt().coerceAtLeast(0)
                    Text("Reported $age s ago", style = condensedText(11, c.text.copy(alpha = 0.7f)))
                    emergencyText(ac)?.let {
                        Text(it, style = monoText(12, Color.Black), modifier = Modifier.padding(top = 4.dp).clip(TagShape).background(c.warning).padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
                if (on3d != null) ModelView(Models.shapeOf(ac), color, c, Modifier.size(168.dp, 100.dp))
            }
            if (enu != null) {
                Row(Modifier.fillMaxWidth()) {
                    val f = Modifier.weight(1f)
                    Readout("DISTANCE", Fmt.distShort(enu.groundDistM), f)
                    Readout("BEARING", "${Fmt.cardinal(enu.bearingDeg)} ${Fmt.deg(enu.bearingDeg)}", f)
                    Readout("ELEVATION", Fmt.elLabel(enu.elevationDeg.roundToInt()) + "°", f)
                }
            }
            Row(Modifier.fillMaxWidth()) {
                val f = Modifier.weight(1f)
                Readout("ALTITUDE", if (ac.onGround) "Ground" else Fmt.alt(ac.displayAltFt), f)
                Readout("VERTICAL SPEED", if (ac.onGround) "—" else Fmt.vrate(ac.verticalRateFpm), f)
                Readout("GROUND SPEED", Fmt.speed(ac.groundSpeedKt), f)
            }
            if (clouds != null) Text(Fmt.clouds(clouds, nowMs), style = condensedText(12, if (clouds.hidden) c.advisory else c.text))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (on3d != null) Softkey("VIEW IN 3D", Modifier.weight(1f), onClick = on3d)
                Softkey("GLOBE.ADSB.LOL", Modifier.weight(1f)) {
                    // Opens the public tracker for this aircraft only. The link carries the aircraft's
                    // ICAO address, never the user's location.
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://globe.adsb.lol/?icao=${ac.hex}")))
                }
            }
        }
    }
}

/** Where the flight is from and going to, by its flight plan: LGA → ATL, with the cities under it. */
@Composable
private fun FlightRoute(from: String?, to: String?) {
    val c = LocalPfd.current
    val a = from?.let(Names::airport)
    val b = to?.let(Names::airport)
    val inWords = when {
        a == null -> "To ${b?.city ?: b?.code}"
        b == null -> "From ${a.city ?: a.code}"
        else -> "${a.city ?: a.code} to ${b.city ?: b.code}"
    }
    Column(Modifier.padding(vertical = 3.dp).clearAndSetSemantics { contentDescription = inWords }) {
        Text("${a?.code ?: "?"} → ${b?.code ?: "?"}", style = monoText(15, c.value))
        if (a?.city != null || b?.city != null) Text(inWords, style = condensedText(12, c.text))
    }
}

private fun emergencyText(ac: Aircraft): String? = when {
    ac.squawk == "7700" || ac.emergency == "general" -> "EMERGENCY 7700"
    ac.squawk == "7600" || ac.emergency == "nordo" -> "RADIO FAILURE 7600"
    ac.squawk == "7500" || ac.emergency == "unlawful" -> "UNLAWFUL INTERFERENCE 7500"
    ac.emergency != null -> "EMERGENCY ${ac.emergency.uppercase()}"
    else -> null
}

/** The key in the corner of a window that closes it. */
@Composable
private fun CloseKey(onClose: () -> Unit) {
    val c = LocalPfd.current
    Box(Modifier.clickable(role = Role.Button, onClick = onClose).padding(horizontal = 14.dp).heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
        Text("CLOSE", style = monoText(12, c.text))
    }
}

/** Everything in range, nearest first. Opens in the same place as the details, so the sky above stays in view. */
@Composable
fun ContactsWindow(items: List<Projected>, selectedHex: String?, nowMs: Long, onPick: (String) -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalPfd.current
    val sorted = remember(nowMs) { items.sortedBy { it.enu.groundDistM } }   // once a second
    Window("CONTACTS", c.target, onClose, modifier) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
            listOf("CONTACT" to 1.35f, "TYPE" to 0.8f, "ALTITUDE" to 1f, "DISTANCE" to 1.05f, "BRG / ELEV" to 1.2f).forEach { (h, w) ->
                Text(h, Modifier.weight(w), style = condensedText(10, c.text.copy(alpha = 0.7f)))
            }
        }
        if (sorted.isEmpty()) Text("NO CONTACTS IN RANGE", Modifier.padding(12.dp), style = pfdText(13, c.advisory))
        LazyColumn {
            items(sorted, key = { it.ac.hex }) { p ->
                val ac = p.ac
                val sel = ac.hex == selectedHex
                Row(
                    Modifier
                        .fillMaxWidth()
                        .then(if (sel) Modifier.background(c.selected.copy(alpha = 0.15f)) else Modifier)
                        .clickable { onPick(ac.hex) }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(ac.label, Modifier.weight(1.35f), style = pfdText(13, trafficColor(ac, sel, c, p.hidden)), maxLines = 1)
                    Text(ac.typeCode ?: "—", Modifier.weight(0.8f), style = monoText(12, c.text, bold = false), maxLines = 1)
                    Text(if (ac.onGround) "GND" else Fmt.altShort(ac.displayAltFt), Modifier.weight(1f), style = pfdText(12, c.value), maxLines = 1)
                    Text(Fmt.distShort(p.enu.groundDistM), Modifier.weight(1.05f), style = pfdText(12, c.value), maxLines = 1)
                    Text(
                        "${Fmt.deg(p.enu.bearingDeg)} ${Fmt.elLabel(p.enu.elevationDeg.roundToInt())}°",
                        Modifier.weight(1.2f), style = pfdText(12, c.value), maxLines = 1,
                    )
                }
            }
        }
    }
}

/** A card over the sky, with a title bar and a key to close it. */
@Composable
internal fun Window(title: String, color: Color, onClose: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    // Upright it leaves more than half the height for the sky. Sideways it's off to one side, so it can be taller.
    val maxH = LocalConfiguration.current.let { (it.screenHeightDp * if (it.screenWidthDp > it.screenHeightDp) 0.9f else 0.42f).dp }
    // The empty pointerInput keeps taps on the card from reaching what's behind it.
    Column(modifier.fillMaxWidth().heightIn(max = maxH).pointerInput(Unit) {}.pfdPanel(LocalPfd.current, highlight = color)) {
        Row(Modifier.fillMaxWidth().background(color.copy(alpha = 0.12f)).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = monoText(15, color), modifier = Modifier.weight(1f).padding(vertical = 4.dp))
            CloseKey(onClose)
        }
        content()
    }
}

/** Range choices in Setup, in nautical miles. */
private val RANGE_PRESETS = listOf(5f, 10f, 15f, 20f, 25f, 30f, 40f)

@Composable
fun SettingsSheet(
    settings: Settings,
    onChange: (Settings) -> Unit,
    onDismiss: () -> Unit,
    onReset: () -> Unit = {},
    onCompassHelp: () -> Unit = {},
    gpsAccuracyM: Float? = null,
    onSight: () -> Unit = {},
    /** The phone has a gyro, so the stable platform is in use. */
    hasGyro: Boolean = false,
    /** How the platform is aligned now, in words. */
    platformStatus: String = "",
    onAlign: () -> Unit = {},
    onManifesto: () -> Unit = {},
    systemPowerSave: Boolean = false,
    canVibrate: Boolean = true,
    /** Plays the chosen alert once, so you know what you picked. */
    onAlert: (ContactAlert, long: Boolean) -> Unit = { _, _ -> },
) {
    val c = LocalPfd.current
    val ctx = LocalContext.current
    val sliderColors = SliderDefaults.colors(thumbColor = c.target, activeTrackColor = c.target, inactiveTrackColor = c.border)
    PfdSheet("Setup", onDismiss, "Saved on this phone only and never sent anywhere.") {
            Section("STATUS")
            ValueRow(
                "GPS accuracy", gpsAccuracyM?.let { "\u00B1${it.roundToInt()} m" } ?: "NO FIX",
                if (gpsAccuracyM == null || gpsAccuracyM > 200f) c.advisory else c.value,
            )

            Section("POWER")
            SwitchRow(
                "Low power mode", settings.lowPower || systemPowerSave, enabled = !systemPowerSave,
                note = if (systemPowerSave) "On now because Battery Saver is on." else
                    "Checks for traffic every 20 s instead of 5 s and takes a location fix every 60 s " +
                        "instead of 10 s. Turns on by itself with Battery Saver.",
                noteColor = if (systemPowerSave) c.advisory else null,
            ) { onChange(settings.copy(lowPower = it)) }

            Section("TRAFFIC")
            ValueRow("Range", "${settings.rangeNm.roundToInt()} nm")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                RANGE_PRESETS.forEach { r ->
                    Softkey("${r.roundToInt()}", Modifier.weight(1f), active = settings.rangeNm.roundToInt() == r.roundToInt()) {
                        onChange(settings.copy(rangeNm = r))
                    }
                }
            }
            ValueRow("Hide traffic below", if (settings.minElevationDeg <= 0f) "OFF" else "${settings.minElevationDeg.roundToInt()}°")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TrafficFilter.MIN_ELEVATION_STEPS.forEach { e ->
                    Softkey(if (e <= 0f) "OFF" else "${e.roundToInt()}°", Modifier.weight(1f), active = settings.minElevationDeg == e) {
                        onChange(settings.copy(minElevationDeg = e))
                    }
                }
            }
            Text(
                "Leaves off aircraft lower in the sky than this, such as traffic near the horizon hidden behind " +
                    "buildings or trees. A selected aircraft still shows, and the contact list still has them.",
                style = pfdText(11, c.text.copy(alpha = 0.7f), bold = false),
            )
            SwitchRow(
                "Gray out traffic above clouds", settings.cloudCheck,
                note = "Grays out aircraft that are probably hidden above an overcast, going by the latest reports from nearby " +
                    "airports. The sky where you are can differ.",
            ) { onChange(settings.copy(cloudCheck = it)) }
            ValueRow("New contact alert", settings.contactAlert.name + if (settings.contactAlert == ContactAlert.OFF) "" else if (settings.alertLong) ", LONG" else ", SHORT")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ContactAlert.entries.filter { it != ContactAlert.VIBRATE || canVibrate }.forEach { a ->
                    Softkey(a.name, Modifier.weight(1f), active = settings.contactAlert == a) {
                        onChange(settings.copy(contactAlert = a))
                        onAlert(a, settings.alertLong)
                    }
                }
            }
            if (settings.contactAlert != ContactAlert.OFF) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("SHORT" to false, "LONG" to true).forEach { (name, long) ->
                    Softkey(name, Modifier.weight(1f), active = settings.alertLong == long) {
                        onChange(settings.copy(alertLong = long))
                        onAlert(settings.contactAlert, long)
                    }
                }
            }
            Text(
                "Tells you when a new aircraft comes into range, at most every 5 seconds. The sound stays quiet when the " +
                    "phone is on silent.",
                style = pfdText(11, c.text.copy(alpha = 0.7f), bold = false),
            )
            SwitchRow("Show traffic on the ground", settings.showGround) { onChange(settings.copy(showGround = it)) }

            Section("DISPLAY")
            Skin.entries.forEach { sk ->
                SkinRow(sk, selected = sk.id == settings.skinId) { onChange(settings.copy(skinId = sk.id)) }
            }

            SwitchRow(
                "Show your view in 3D", settings.showViewIn3d,
                note = "The 3D view marks where you are and the part of the sky your phone is pointed at. Your position is only " +
                    "drawn on this phone, but it will be in any screenshot you share.",
            ) { onChange(settings.copy(showViewIn3d = it)) }

            Section("COLORS")
            PfdPalettes.all.forEach { p ->
                PaletteRow(p, selected = p.id == PfdPalettes.byId(settings.paletteId).id) { onChange(settings.copy(paletteId = p.id)) }
            }

            Section("CALIBRATION")
            if (hasGyro) {
                ValueRow("Platform", platformStatus)
                Text(
                    "SkyTag holds direction with the phone's gyros. It takes the compass once at the start; a sun or " +
                        "moon sighting, or facing a known direction, replaces that. After that the compass isn't read, so " +
                        "steel nearby can't move the labels. The sighting also sets the scale.",
                    style = pfdText(12, c.text, bold = false),
                )
                Softkey("SIGHT THE SUN OR MOON", Modifier.fillMaxWidth(), onClick = onSight)
                Softkey("ALIGN THE PLATFORM", Modifier.fillMaxWidth(), onClick = onAlign)
            } else {
                Text(
                    "The most accurate way: sight the sun or moon. The app works out exactly where it is from your " +
                        "position and the time, and you line its marker up with the real one. This sets the compass " +
                        "and the scale.",
                    style = pfdText(12, c.text, bold = false),
                )
                Softkey("SIGHT THE SUN OR MOON", Modifier.fillMaxWidth(), onClick = onSight)
            }
            SwitchRow(
                "Show the sun and moon", settings.showSunMoon,
                note = "Marks them in the main view. If a marker isn't on the real sun or moon, aircraft labels " +
                    "are off by the same amount: time to sight again.",
            ) { onChange(settings.copy(showSunMoon = it)) }
            SwitchRow(if (hasGyro) "Ask to align when the app opens" else "Ask to sight when the app opens", settings.askSightOnLaunch) {
                onChange(settings.copy(askSightOnLaunch = it))
            }
            Text(
                if (hasGyro) "Compass trim corrects the compass for the first alignment at start, and a sighting soon " +
                    "after a compass alignment sets it. It does nothing once the platform is aligned by a sighting or a " +
                    "direction. If markers are right in the middle but drift apart toward the edges, adjust the scale."
                else "Or adjust by hand: point at an aircraft you can see. If its marker sits to one side, adjust the " +
                    "compass. If markers are right in the middle but drift apart toward the edges, adjust the scale.",
                style = pfdText(12, c.text, bold = false),
            )
            ValueRow("Compass", "${String.format(Locale.US, "%+.0f", settings.headingOffsetDeg)}°")
            Slider(
                value = settings.headingOffsetDeg,
                onValueChange = { onChange(settings.copy(headingOffsetDeg = it.roundToInt().toFloat())) },
                valueRange = -30f..30f, colors = sliderColors,
            )
            ValueRow("Scale", "${String.format(Locale.US, "%.2f", settings.scale)}×")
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
                    "answers from its own data, so your request isn't passed on to them. Cloud and visibility reports come the same way, " +
                    "from the National Weather Service.",
                style = pfdText(12, c.text, bold = false),
            )
            Text(
                "The 3D view also loads maps, airspace and terrain from the FAA, Esri, the U.S. Geological Survey and Amazon " +
                    "Web Services. It asks for the area around the aircraft you picked, not yours, but they can see your IP " +
                    "address. It asks you before the first use. Its map cache is wiped when you leave it.",
                style = pfdText(12, c.text, bold = false),
            )
            Text(
                "The app has no accounts, analytics, ads or crash reporting, and records nothing from the camera. " +
                    "The only thing it saves is these settings and your compass calibration, on this phone; they " +
                    "aren't sent anywhere or included in phone backups, and uninstalling the app deletes them.",
                style = pfdText(12, c.text, bold = false),
            )
            Text(
                "For its public status page, the forecaster counts how many requests of each type it answers each " +
                    "hour, and keeps nothing else about them: no location, IP address or exact time. You can see " +
                    "exactly what it counts, live.",
                style = pfdText(12, c.text, bold = false),
            )
            Softkey("SEE WHAT THE FORECASTER COUNTS  ›", Modifier.fillMaxWidth()) {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(STATUS_URL))) }
            }
            Text(
                "Positions come from volunteer ADS-B receivers and other public data and can be missing, delayed " +
                    "or wrong. Forecast paths are shown only for aircraft with flight-plan data; other aircraft are " +
                    "moved on from their last report along its track and speed, which is a guess if they've turned. " +
                    "Not for navigation.",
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

/** Brad's manifesto in full. The app links to it rather than bundling a copy that can fall behind. */
internal const val MANIFESTO_URL = "https://bradploeger.com/manifesto/"

/** The forecaster's public status page: everything it counts, live. */
internal const val STATUS_URL = "https://ads-b.arkturis.com/status"

@Composable
private fun Section(title: String) {
    val c = LocalPfd.current
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = monoText(12, c.target))
        Box(Modifier.padding(start = 8.dp).weight(1f).height(1.dp).background(c.border))
    }
}

/** A setting that's on or off. */
@Composable
internal fun SwitchRow(title: String, checked: Boolean, enabled: Boolean = true, note: String? = null, noteColor: Color? = null, onChange: (Boolean) -> Unit) {
    val c = LocalPfd.current
    Row(
        Modifier.toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange).heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = condensedText(14, c.text, strong = true))
            if (note != null) Text(note, style = condensedText(11, noteColor ?: c.text.copy(alpha = 0.7f)))
        }
        // Cut corners like the keys, instead of the stock rounded switch.
        val edge = if (checked) c.target else c.border
        Box(
            Modifier.alpha(if (enabled) 1f else 0.4f).size(50.dp, 26.dp).clip(KeyShape)
                .background(if (checked) c.target.copy(alpha = 0.25f) else Color.Transparent).border(1.dp, edge, KeyShape).padding(4.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
        ) { Box(Modifier.size(20.dp, 18.dp).clip(TagShape).background(edge)) }
    }
}

/** A setting's name with its value at the right. */
@Composable
private fun ValueRow(title: String, value: String, color: Color = LocalPfd.current.value) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = condensedText(14, LocalPfd.current.text, strong = true))
        Text(value, style = monoText(13, color))
    }
}

/** One display skin option. */
@Composable
private fun SkinRow(sk: Skin, selected: Boolean, onClick: () -> Unit) {
    val c = LocalPfd.current
    Row(
        Modifier
            .fillMaxWidth()
            .pfdPanel(c, highlight = if (selected) c.target else c.border.copy(alpha = 0.6f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(sk.title.uppercase(), style = monoText(13, c.target))
            Text(sk.blurb, style = pfdText(11, c.text.copy(alpha = 0.7f), bold = false))
        }
        Text(if (selected) "ACTIVE" else "", style = pfdText(11, c.target), textAlign = TextAlign.End)
    }
}

/** One colour scheme option: a miniature bracket in its colours plus swatches. */
@Composable
private fun PaletteRow(p: PfdColors, selected: Boolean, onClick: () -> Unit) {
    val c = LocalPfd.current
    Row(
        Modifier
            .fillMaxWidth()
            .pfdPanel(c, highlight = if (selected) c.target else c.border.copy(alpha = 0.6f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(p.target, p.selected, p.value, p.advisory).forEach { col ->
            Box(Modifier.padding(end = 4.dp).size(14.dp).clip(TagShape).background(col))
        }
        Spacer(Modifier.width(10.dp))
        Text(p.name.uppercase(), Modifier.weight(1f), style = monoText(13, p.target))
        Text(if (selected) "ACTIVE" else "", style = pfdText(11, c.target), textAlign = TextAlign.End)
    }
}

/**
 * How to calibrate the compass, with the phone's own compass status shown live so you can see when
 * it has worked.
 */
@Composable
fun CompassHelpSheet(orientation: OrientationTracker, nowMs: Long, onDismiss: () -> Unit, onSight: () -> Unit = {}, onAlign: (() -> Unit)? = null) {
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
    PfdSheet("Calibrating the compass", onDismiss) {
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
            if (onAlign != null) {
                HelpStep("OR SKIP THE COMPASS",
                    "No sun or moon? Align the platform by facing a known direction (N, E, S or W) instead. The " +
                        "compass is then not used at all.")
                Softkey("ALIGN TO A DIRECTION", Modifier.fillMaxWidth(), onClick = onAlign)
            }
            Text(
                "The advisory comes from the phone's own report of how well its compass is calibrated. It appears " +
                    "after 3 seconds of poor readings and clears after 1 second of good ones.",
                style = pfdText(11, c.text.copy(alpha = 0.7f), bold = false),
            )
            Softkey("CLOSE", Modifier.fillMaxWidth(), onClick = onDismiss)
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
