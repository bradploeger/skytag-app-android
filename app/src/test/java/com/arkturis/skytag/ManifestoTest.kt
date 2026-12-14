package com.arkturis.skytag

import com.arkturis.skytag.ui.ManifestoBlock
import com.arkturis.skytag.ui.parseManifesto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ManifestoTest {
    private val md = File("src/main/assets/manifesto.md").readText()
    private val blocks = parseManifesto(md)

    @Test fun startsWithTheTitle() {
        assertEquals(ManifestoBlock.Title("A Personal Manifesto"), blocks.first())
    }

    @Test fun hasEverySection() {
        val headings = blocks.filterIsInstance<ManifestoBlock.Heading>().map { it.text }
        assertEquals(
            listOf("Why I am writing this", "The promise", "The bait", "Four values, one idea",
                "Hope is not a strategy", "Being the change", "What I am asking for"),
            headings,
        )
    }

    @Test fun hasSixNumberedCommitments() {
        val numbered = blocks.filterIsInstance<ManifestoBlock.Item>().filter { it.mark.endsWith(".") }
        assertEquals((1..6).map { "$it." }, numbered.map { it.mark })
    }

    @Test fun matchesTheCopyAtTheTopOfTheRepository() {
        assertTrue(File("../MANIFESTO.md").readText() == md)
    }
}
