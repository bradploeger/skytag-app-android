package com.arkturis.skytag.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arkturis.skytag.R

/**
 * SkyTag's look: a warship's sensor console. Dark blue-black panels with cut corners and thin glowing edges,
 * fixed-width lettering for readouts and condensed lettering for everything else. The scope, the camera view, the
 * panels and the 3D view all use the pieces in this file; the fonts are the ones Airspace 3D uses.
 *
 * A colour scheme has one colour for contacts, a distinct one for the selected contact, pale readouts, amber
 * advisories and red warnings.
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
) {
    /** Aircraft that are probably out of sight. Dim red at night, so it doesn't spoil night vision. */
    val muted: Color get() = if (id == "night") Color(0xFFBE7365) else Color(0xFFA3ABB3)
}

object PfdPalettes {
    /** The default. Its id is the old default's, so phones that saved that move to this look. */
    val Glass = PfdColors(
        id = "g1000", name = "Glass",
        target = Color(0xFF35DCFF), selected = Color(0xFFFF4DF5), text = Color(0xFFD5E0EA), value = Color(0xFFC4F3FF),
        advisory = Color(0xFFFFC24A), warning = Color(0xFFFF4B3E), special = Color(0xFFFF8A3C),
        boresight = Color(0xFFFFC24A), horizon = Color(0x8C35DCFF),
        panel = Color(0xE6070C13), tape = Color(0x8C1F2D3E), border = Color(0xFF2F6680),
    )
    /**
     * Blue-grays with cyan and red accents: the Constitution-III colours from LCARS Launcher. Contacts are its cyan, the
     * selected one white, and its red marks the boresight and warnings. Replaces "Glass cockpit", whose saved id it takes.
     */
    val Space = PfdColors(
        id = "space", name = "Space",
        target = Color(0xFF6EC6E0), selected = Color.White, text = Color(0xFFC3C9DD), value = Color(0xFFD5DAE8),
        advisory = Color(0xFFE7A34A), warning = Color(0xFFE7432A), special = Color(0xFFFF8A3C),
        boresight = Color(0xFFE7432A), horizon = Color(0x999FA5BD),
        panel = Color(0xE60B0D14), tape = Color(0x8C2A2F40), border = Color(0xFF7A82A0),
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

    val all = listOf(Glass, Space, Night, Phosphor, Amber, HighContrast)
    /** "glass" was Glass cockpit, which Space replaced. */
    fun byId(id: String) = if (id == "glass") Space else all.firstOrNull { it.id == id } ?: Glass
}

val LocalPfd = staticCompositionLocalOf { PfdPalettes.Glass }

/** Display layouts. The colour scheme (PfdPalettes) applies to all of them. */
enum class Skin(val id: String, val title: String, val blurb: String) {
    SCOPE("scope", "Vector Scope", "3D scope at the bottom, with lock markers on the sky"),
    MINIMAL("minimal", "Minimal", "Brackets, labels and a data bar, no scope"),
    ;

    companion object {
        /** Unknown ids, including the retired "pfd" (G1000) skin, fall back to the Vector Scope. */
        fun byId(id: String) = entries.firstOrNull { it.id == id } ?: SCOPE
    }
}

private val Mono = FontFamily(Font(R.font.jetbrains_regular, FontWeight.Normal), Font(R.font.jetbrains_semibold, FontWeight.SemiBold))
private val Condensed = FontFamily(Font(R.font.barlow_medium, FontWeight.Medium), Font(R.font.barlow_semibold, FontWeight.SemiBold))

/** Fixed-width lettering: readouts, titles, keys and labels in the camera view. */
fun monoText(size: Int, color: Color, bold: Boolean = true) =
    TextStyle(fontFamily = Mono, fontSize = size.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal, color = color)

/** Condensed lettering: names, field labels and sentences. It's narrow, so it's set slightly larger than [size]. */
fun condensedText(size: Int, color: Color, strong: Boolean = false) =
    TextStyle(fontFamily = Condensed, fontSize = (size + 1).sp, lineHeight = (size * 1.3f + 1).sp, fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Medium, color = color)

/** The usual choice: readouts and titles in [monoText], and with [bold] off, labels and sentences in [condensedText]. */
fun pfdText(size: Int, color: Color, bold: Boolean = true) = if (bold) monoText(size, color) else condensedText(size, color)

@Composable
fun SkyTagTheme(colors: PfdColors = PfdPalettes.Glass, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPfd provides colors) {
        MaterialTheme(
            colorScheme = darkColorScheme(
                primary = colors.target,
                onPrimary = Color.Black,
                secondary = colors.selected,
                background = Color(0xFF070C13),
                surface = Color(0xFF070C13),
                onSurface = colors.text,
                onBackground = colors.text,
                outline = colors.border,
            ),
            content = content,
        )
    }
}

/** Panels and sheets have their corners cut off. */
val PanelShape = CutCornerShape(9.dp)
internal val KeyShape = CutCornerShape(6.dp)

/** A data window: dark, with cut corners and a thin edge. */
fun Modifier.pfdPanel(colors: PfdColors, highlight: Color? = null) =
    this.clip(PanelShape).background(colors.panel).border(1.dp, highlight ?: colors.border, PanelShape)

/** The small cut-corner shape, for strips and swatches inside a panel. */
internal val TagShape = CutCornerShape(4.dp)

/**
 * The backing for a label drawn over the camera view: see-through, with the same cut corners and thin edge as the keys.
 * Every label with a backing uses this. [color] is the edge; a [selected] one is darker, with a solid edge.
 */
internal fun DrawScope.drawTag(topLeft: Offset, size: Size, color: Color, selected: Boolean = false) {
    val cut = minOf(5 * density, size.height * 0.3f)
    val l = topLeft.x; val t = topLeft.y; val r = l + size.width; val b = t + size.height
    val shape = Path().apply {
        moveTo(l + cut, t); lineTo(r - cut, t); lineTo(r, t + cut); lineTo(r, b - cut)
        lineTo(r - cut, b); lineTo(l + cut, b); lineTo(l, b - cut); lineTo(l, t + cut); close()
    }
    drawPath(shape, Color.Black.copy(alpha = if (selected) 0.65f else 0.42f))
    drawPath(shape, if (selected) color else color.copy(alpha = color.alpha * 0.55f), style = Stroke(1 * density))
}

/** A key with an all-caps label, filled when [active]. */
@Composable
fun Softkey(label: String, modifier: Modifier = Modifier, active: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val c = LocalPfd.current
    val fg = when {
        !enabled -> c.text.copy(alpha = 0.35f)
        active -> Color.Black
        else -> c.target
    }
    Box(
        modifier
            .clip(KeyShape)
            .background(if (active) c.target else c.panel)
            .border(1.dp, c.border, KeyShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 44.dp)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label.uppercase(), style = monoText(13, fg), maxLines = 1)
    }
}

/** A sheet that slides up over the view, with a title. All of the app's sheets use this. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PfdSheet(title: String, onDismiss: () -> Unit, subtitle: String? = null, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val c = LocalPfd.current
    ModalBottomSheet(
        onDismissRequest = onDismiss, containerColor = c.panel.copy(alpha = 0.97f), contentColor = c.text,
        shape = CutCornerShape(topStart = 18.dp, topEnd = 18.dp),
        dragHandle = { Box(Modifier.padding(vertical = 10.dp).size(44.dp, 3.dp).background(c.border)) },
    ) {
        Column(
            (if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(horizontal = 16.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column {
                Text(title.uppercase(), style = monoText(17, c.target))
                if (subtitle != null) Text(subtitle, style = condensedText(12, c.text.copy(alpha = 0.7f)))
            }
            content()
        }
    }
}

/** A label over a readout. A unit after the number, as in "4,500 ft", is set smaller. */
@Composable
fun Readout(label: String, value: String, modifier: Modifier = Modifier, color: Color = LocalPfd.current.value) {
    val c = LocalPfd.current
    val unitAt = Regex("(?<=[0-9]) [a-z/]+$").find(value)?.range?.first ?: value.length
    Column(modifier) {
        Text(label, style = condensedText(10, c.text.copy(alpha = 0.7f)), maxLines = 1)
        Text(
            buildAnnotatedString {
                append(value.substring(0, unitAt))
                withStyle(condensedText(11, color).toSpanStyle()) { append(value.substring(unitAt)) }
            },
            style = monoText(16, color), maxLines = 1,
        )
    }
}
