package com.arkturis.skytag.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * A display colour scheme, modelled on glass-cockpit conventions: one colour for traffic, a distinct
 * "bug" colour for the selected target (magenta on the G1000), readout values, yellow advisories, red
 * warnings, and translucent black panels with grey borders.
 */
@Immutable
data class PfdColors(
    val id: String,
    val name: String,
    /** Traffic brackets, tape tick marks for traffic. */
    val target: Color,
    /** Selected target and its bugs on the tapes. */
    val selected: Color,
    /** Labels and tape scale text. */
    val text: Color,
    /** Readout values (data fields, tape readout boxes). */
    val value: Color,
    val advisory: Color,
    val warning: Color,
    /** Military traffic. */
    val special: Color,
    /** Centre boresight symbol. */
    val boresight: Color,
    val horizon: Color,
    val panel: Color,
    val tape: Color,
    val border: Color,
)

object PfdPalettes {
    val G1000 = PfdColors(
        id = "g1000", name = "G1000",
        target = Color(0xFF00E5FF), selected = Color(0xFFFF3CFF), text = Color.White, value = Color(0xFF3DFF6E),
        advisory = Color(0xFFFFE81A), warning = Color(0xFFFF3B30), special = Color(0xFFFFB300),
        boresight = Color(0xFFFFE81A), horizon = Color.White.copy(alpha = 0.55f),
        panel = Color(0xD9000000), tape = Color(0x8C303030), border = Color(0xFF9A9A9A),
    )
    val Night = PfdColors(
        id = "night", name = "Night (red)",
        target = Color(0xFFFF4A2E), selected = Color(0xFFFFB4A3), text = Color(0xFFFF8F7A), value = Color(0xFFFF6A50),
        advisory = Color(0xFFFFC2B3), warning = Color(0xFFFF1A1A), special = Color(0xFFFF7A1A),
        boresight = Color(0xFFFF8F7A), horizon = Color(0x99FF4A2E),
        panel = Color(0xE0000000), tape = Color(0x8C200805), border = Color(0xFF7A2A20),
    )
    val Phosphor = PfdColors(
        id = "phosphor", name = "Green phosphor",
        target = Color(0xFF39FF14), selected = Color.White, text = Color(0xFFB9FFB0), value = Color(0xFF39FF14),
        advisory = Color(0xFFE6FF00), warning = Color(0xFFFF3B30), special = Color(0xFFE6FF00),
        boresight = Color(0xFFB9FFB0), horizon = Color(0x9939FF14),
        panel = Color(0xD9000A00), tape = Color(0x8C0A200A), border = Color(0xFF2E7D32),
    )
    val Amber = PfdColors(
        id = "amber", name = "Amber",
        target = Color(0xFFFFB000), selected = Color.White, text = Color(0xFFFFE0A0), value = Color(0xFFFFB000),
        advisory = Color(0xFFFFFF66), warning = Color(0xFFFF3B30), special = Color(0xFFFF7043),
        boresight = Color(0xFFFFE0A0), horizon = Color(0x99FFB000),
        panel = Color(0xD9000000), tape = Color(0x8C2A1C00), border = Color(0xFF8D6E00),
    )
    val HighContrast = PfdColors(
        id = "contrast", name = "High contrast",
        target = Color.White, selected = Color(0xFFFFFF00), text = Color.White, value = Color(0xFFFFFF00),
        advisory = Color(0xFFFFFF00), warning = Color(0xFFFF3B30), special = Color(0xFFFF9100),
        boresight = Color(0xFFFFFF00), horizon = Color.White.copy(alpha = 0.8f),
        panel = Color(0xF0000000), tape = Color(0xCC000000), border = Color.White,
    )

    val all = listOf(G1000, Night, Phosphor, Amber, HighContrast)
    fun byId(id: String) = all.firstOrNull { it.id == id } ?: G1000
}

val LocalPfd = staticCompositionLocalOf { PfdPalettes.G1000 }

/** Display layouts. The colour scheme (PfdPalettes) applies to all of them. */
enum class Skin(val id: String, val title: String, val blurb: String) {
    SCOPE("scope", "Vector Scope", "3D scope at the bottom: elevation stalks, arc sweep, lock markers"),
    MINIMAL("minimal", "Minimal", "Brackets, labels and a data bar, no scope"),
    ;

    companion object {
        /** Unknown ids, including the retired "pfd" (G1000) skin, fall back to the Vector Scope. */
        fun byId(id: String) = entries.firstOrNull { it.id == id } ?: SCOPE
    }
}

/** Fixed-width lettering for the Vector Scope skin. */
fun monoText(size: Int, color: Color, bold: Boolean = true) =
    TextStyle(fontFamily = FontFamily.Monospace, fontSize = size.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, color = color)

/** Avionics-style lettering: bold, condensed-looking sans with tabular feel. */
val PfdFont = FontFamily.SansSerif
fun pfdText(size: Int, color: Color, bold: Boolean = true) =
    TextStyle(fontFamily = PfdFont, fontSize = size.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium, color = color)

@Composable
fun SkyTagTheme(colors: PfdColors = PfdPalettes.G1000, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPfd provides colors) {
        MaterialTheme(
            colorScheme = darkColorScheme(
                primary = colors.target,
                onPrimary = Color.Black,
                secondary = colors.selected,
                background = Color.Black,
                surface = Color(0xFF080808),
                onSurface = colors.text,
                onBackground = colors.text,
                outline = colors.border,
            ),
            content = content,
        )
    }
}

/** A black data window with a thin grey border, like a G1000 inset window. */
fun Modifier.pfdPanel(colors: PfdColors, highlight: Color? = null) =
    this.background(colors.panel).border(1.dp, highlight ?: colors.border)

/** A softkey: black key, grey frame, white caps label; inverted when [active]. */
@Composable
fun Softkey(label: String, modifier: Modifier = Modifier, active: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val c = LocalPfd.current
    val bg = if (active) c.target else c.panel
    val fg = when {
        !enabled -> c.text.copy(alpha = 0.35f)
        active -> Color.Black
        else -> c.text
    }
    Box(
        modifier
            .background(bg)
            .border(1.dp, c.border)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label.uppercase(), style = pfdText(13, fg), maxLines = 1)
    }
}
