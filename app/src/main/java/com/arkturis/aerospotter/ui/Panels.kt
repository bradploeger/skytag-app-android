package com.arkturis.aerospotter.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.arkturis.aerospotter.Settings
import com.arkturis.aerospotter.data.Aircraft
import com.arkturis.aerospotter.geo.Enu
import java.util.Locale
import kotlin.math.roundToInt

/** Details for the tapped aircraft. A card rather than a modal sheet, so the camera view stays usable. */
@Composable
fun DetailsCard(ac: Aircraft, enu: Enu?, nowMs: Long, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val maxH = (LocalConfiguration.current.screenHeightDp * 0.45f).dp
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        modifier = Modifier.fillMaxWidth().heightIn(max = maxH),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(ac.label, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = Highlight)
                    val sub = listOfNotNull(
                        ac.typeDescription ?: ac.typeCode,
                        ac.operator,
                    ).joinToString(" · ")
                    if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodyMedium)
                }
                TextButton(onClick = onClose) { Text("Close") }
            }
            val emergency = when {
                ac.squawk == "7700" || ac.emergency == "general" -> "Emergency (7700)"
                ac.squawk == "7600" || ac.emergency == "nordo" -> "Radio failure (7600)"
                ac.squawk == "7500" || ac.emergency == "unlawful" -> "Unlawful interference (7500)"
                ac.emergency != null -> "Emergency: ${ac.emergency}"
                else -> null
            }
            if (emergency != null) Text(emergency, color = Alert, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.padding(4.dp))

            if (enu != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Big("Distance", Fmt.distNm(enu.groundDistM))
                    Big("Direction", "${Fmt.cardinal(enu.bearingDeg)} ${Fmt.deg(enu.bearingDeg)}")
                    Big("Elevation", Fmt.elev(enu.elevationDeg))
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = Color.White.copy(alpha = 0.15f))
            }
            InfoRow("Altitude", if (ac.onGround) "On the ground" else Fmt.alt(ac.altBaroFt ?: ac.altGeomFt))
            if (ac.altGeomFt != null && ac.altBaroFt != null && !ac.onGround) InfoRow("GPS altitude", Fmt.alt(ac.altGeomFt))
            InfoRow("Vertical", Fmt.vrate(ac.verticalRateFpm))
            InfoRow("Ground speed", Fmt.speed(ac.groundSpeedKt))
            InfoRow("Track", ac.trackDeg?.let { "${Fmt.deg(it)} (${Fmt.cardinal(it)})" } ?: "—")
            InfoRow("Registration", ac.registration ?: "—")
            InfoRow("Type code", ac.typeCode ?: "—")
            ac.year?.let { InfoRow("Built", it) }
            InfoRow("Squawk", ac.squawk ?: "—")
            InfoRow("ICAO address", ac.hex.uppercase(Locale.US))
            InfoRow("Position from", Fmt.source(ac.source))
            InfoRow("Data age", "${((nowMs - ac.positionTimeMs) / 1000.0).roundToInt().coerceAtLeast(0)} s")
            if (ac.military) InfoRow("Flag", "Military")
            TextButton(onClick = {
                // Opens the public tracker for this aircraft only. The link carries the aircraft's
                // ICAO address, never the user's location.
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://globe.adsb.lol/?icao=${ac.hex}")))
            }) { Text("Track on globe.adsb.lol") }
        }
    }
}

@Composable
private fun Big(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.6f))
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, Modifier.width(130.dp), color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NearbySheet(items: List<Projected>, selectedHex: String?, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            "Nearby aircraft",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        Text(
            "Pick one and an arrow will point you to it.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        val sorted = items.sortedBy { it.enu.groundDistM }
        if (sorted.isEmpty()) {
            Text("No aircraft in range right now.", Modifier.padding(20.dp))
        }
        LazyColumn(Modifier.padding(bottom = 24.dp)) {
            items(sorted, key = { it.ac.hex }) { p ->
                val ac = p.ac
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onPick(ac.hex) }
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                ) {
                    Text(
                        ac.label,
                        fontWeight = FontWeight.SemiBold,
                        color = if (ac.hex == selectedHex) Highlight else Color.Unspecified,
                    )
                    Text(
                        listOfNotNull(
                            ac.typeDescription ?: ac.typeCode,
                            if (ac.onGround) "ground" else Fmt.alt(ac.displayAltFt),
                            Fmt.distNm(p.enu.groundDistM) + " " + Fmt.cardinal(p.enu.bearingDeg),
                            "${Fmt.elev(p.enu.elevationDeg)} up",
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(settings: Settings, onChange: (Settings) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Settings", style = MaterialTheme.typography.titleLarge)
            Text(
                "Settings reset when you close the app: it doesn't save anything on your phone.",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.6f),
            )

            Spacer(Modifier.padding(4.dp))
            Text("Range: ${settings.rangeNm.roundToInt()} nm")
            Slider(
                value = settings.rangeNm,
                onValueChange = { onChange(settings.copy(rangeNm = (it / 5f).roundToInt() * 5f)) },
                valueRange = 5f..55f, steps = 9,
            )

            Text("Calibration", style = MaterialTheme.typography.titleMedium)
            Text(
                "Point at a plane you can see. If its label sits to one side, adjust the compass. " +
                    "If labels are right in the middle but drift apart toward the edges, adjust the scale.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("Compass correction: ${String.format(Locale.getDefault(), "%+.0f", settings.headingOffsetDeg)}°")
            Slider(
                value = settings.headingOffsetDeg,
                onValueChange = { onChange(settings.copy(headingOffsetDeg = it.roundToInt().toFloat())) },
                valueRange = -30f..30f,
            )
            Text("Scale: ${String.format(Locale.getDefault(), "%.2f", settings.scale)}×")
            Slider(
                value = settings.scale,
                onValueChange = { onChange(settings.copy(scale = (it * 100).roundToInt() / 100f)) },
                valueRange = 0.75f..1.35f,
            )
            TextButton(onClick = { onChange(settings.copy(headingOffsetDeg = 0f, scale = 1f)) }) { Text("Reset calibration") }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Show aircraft on the ground", Modifier.weight(1f))
                Switch(checked = settings.showGround, onCheckedChange = { onChange(settings.copy(showGround = it)) })
            }

            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Text("Privacy", style = MaterialTheme.typography.titleMedium)
            Text(
                "Your exact location stays on this phone. To fetch traffic, the app sends only your area rounded " +
                    "to 0.1° (about 11 km) to the Arkturis ADS-B relay, which passes it to the public feeds " +
                    "adsb.lol and airplanes.live. The app has no accounts, analytics, ads or crash reporting, " +
                    "saves nothing, and records nothing from the camera.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "Flight data comes from volunteer ADS-B receivers and can be missing, delayed or wrong. " +
                    "Not for navigation.",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.6f),
            )
        }
    }
}
