package dev.neki

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class SymbolCatalogTest {
    private val root = File("src/main/assets/catalog")
    private val emoji by lazy { root.resolve("emoji.tsv").useLines { EmojiIndex(it) } }
    private val blocks by lazy { root.resolve("blocks.tsv").useLines { BlockIndex(it) } }

    @Test fun categoriesAndAnchors() {
        val all = emoji.sections(6)
        assertEquals(3944,all.sumOf { it.cells.size })
        assertEquals(9,all.size)
        for (section in all) assertEquals(section.cells.size,section.cells.distinctBy { it.value }.size)
        for (prefix in listOf(emptyList(),listOf(Section(HISTORY,listOf(Symbol("🌷")))))) {
            val sections = prefix + all
            val starts = sectionStarts(sections)
            sections.forEachIndexed { i,section ->
                assertEquals(i,starts.sectionAt(starts[i]))
                assertEquals(i,starts.sectionAt(starts[i]+section.cells.size))
            }
        }
    }

    @Test fun toneSelectionUsesCatalogSequences() {
        val variants = emoji.variants("👩🏽‍💻")
        assertEquals(tones.map { "👩"+it+"‍💻" },variants.map { it.value })
        assertTrue(emoji.variants("🌸").isEmpty())
        assertEquals("👩🏽‍💻",emoji.search("woman technologist",3).first().value)
        assertEquals("👩🏽‍💻",emoji.search("👩🏽‍💻",0).first().value)
        assertTrue(emoji.sections(6).any { s -> s.cells.any { it.value == "🫱🏻‍🫲🏽" } })
        assertTrue(emoji.search("Цветок",0).any { it.value == "🌸" })
        assertTrue(emoji.search("U+1F44D",0).any { it.value == "👍" })
    }

    @Test fun blocksAndExactSearch() = runBlocking {
        assertEquals(338,blocks.titles.size)
        val all = blocks.titles.map { blocks.symbols(it) }
        assertEquals(159629,all.sumOf { it.size })
        assertTrue(all.all { it.isNotEmpty() && it.first().value.isNotEmpty() && it.last().value.isNotEmpty() })
        for ((query,result) in mapOf("U+2605" to "★","0x1F600" to "😀","𠀀" to "𠀀")) {
            assertEquals(result,blocks.search(query) { error("unnecessary scan") }.single().value)
        }
        assertTrue(blocks.search("U+D800") { error("surrogate") }.isEmpty())
    }

    @Test fun streamingNames() = runBlocking {
        val first = mutableListOf<String>()
        val hits = blocks.search("звезда",{ first.add(it.first().value) }) { root.resolve("unicode.tsv").bufferedReader() }
        assertEquals("★",first.first())
        assertTrue(hits.any { it.value == "☆" })
        assertEquals(hits.size,hits.distinctBy { it.value }.size)
        assertTrue(blocks.search("black star") { root.resolve("unicode.tsv").bufferedReader() }.any { it.value == "★" })
    }
}
