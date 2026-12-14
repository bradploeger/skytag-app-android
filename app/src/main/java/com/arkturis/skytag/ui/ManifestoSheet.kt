package com.arkturis.skytag.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

/**
 * Brad's manifesto, in full, as its own screen. The text lives in assets/manifesto.md, a copy of
 * MANIFESTO.md at the top of the repository, so the app and the repository always say the same thing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManifestoSheet(onDismiss: () -> Unit) {
    val c = LocalPfd.current
    val ctx = LocalContext.current
    val blocks = remember {
        parseManifesto(ctx.assets.open("manifesto.md").bufferedReader().use { it.readText() })
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xF2050505),
        shape = RectangleShape,
    ) {
        LazyColumn(
            Modifier.padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(blocks) { b ->
                when (b) {
                    is ManifestoBlock.Title -> Text(b.text.uppercase(), style = pfdText(18, c.target))
                    is ManifestoBlock.Heading -> Text(
                        b.text.uppercase(), style = pfdText(14, c.target),
                        modifier = Modifier.padding(top = 10.dp),
                    )
                    is ManifestoBlock.Para -> Text(inline(b.text, c.target), style = pfdText(13, c.text, bold = false))
                    is ManifestoBlock.Item -> Row {
                        Text(b.mark, Modifier.width(22.dp), style = pfdText(13, c.value))
                        Text(inline(b.text, c.target), style = pfdText(13, c.text, bold = false))
                    }
                }
            }
            item { Softkey("CLOSE", Modifier.fillMaxWidth().padding(top = 12.dp), onClick = onDismiss) }
        }
    }
}

/** One line of the manifesto's Markdown: the title, a section heading, a paragraph or a list item. */
internal sealed interface ManifestoBlock {
    data class Title(val text: String) : ManifestoBlock
    data class Heading(val text: String) : ManifestoBlock
    data class Para(val text: String) : ManifestoBlock
    data class Item(val mark: String, val text: String) : ManifestoBlock
}

private val NUMBERED = Regex("""^(\d+)\.\s+""")

/** Reads the small set of Markdown the manifesto uses: #, ##, "- " bullets and "1. " numbered items. */
internal fun parseManifesto(md: String): List<ManifestoBlock> =
    md.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { line ->
        val num = NUMBERED.find(line)
        when {
            line.startsWith("## ") -> ManifestoBlock.Heading(line.removePrefix("## "))
            line.startsWith("# ") -> ManifestoBlock.Title(line.removePrefix("# "))
            line.startsWith("- ") -> ManifestoBlock.Item("•", line.removePrefix("- "))
            num != null -> ManifestoBlock.Item("${num.groupValues[1]}.", line.substring(num.range.last + 1))
            else -> ManifestoBlock.Para(line)
        }
    }

private val INLINE = Regex("""\*\*(.+?)\*\*|\[([^\]]+)]\(([^)]+)\)|\*(.+?)\*""")

/** Bold, italics and links inside one block. Links open in the browser. */
private fun inline(s: String, linkColor: Color): AnnotatedString = buildAnnotatedString {
    var at = 0
    for (m in INLINE.findAll(s)) {
        append(s.substring(at, m.range.first))
        val g = m.groupValues
        when {
            g[1].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(g[1]) }
            g[2].isNotEmpty() -> withLink(
                LinkAnnotation.Url(g[3], TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))),
            ) { append(g[2]) }
            else -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(g[4]) }
        }
        at = m.range.last + 1
    }
    append(s.substring(at))
}
