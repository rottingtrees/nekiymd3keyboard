package dev.neki

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class SymbolCatalogTest {
    @Test fun personalTabsPartitionValuesWithoutRewritingSequences() {
        val items = listOf("←","★","👩🏽‍💻","❤️","(◕‿◕)","\u200D")
        assertEquals(items.slice(2..4), items.filter { matchesPersonal(it,true,emoji) })
        assertEquals(listOf("←","★","\u200D"),items.filter { matchesPersonal(it,false,emoji) })
        assertEquals("Чёрная звезда",symbolDescription("★",emptyMap(),null))
        assertEquals("Стрелка влево",symbolDescription("←",mapOf("←" to "стрелка влево"),null))
    }

    @Test fun selectorsDoNotHideTranslationsOrChangeTheInsertedValue() {
        val labels = mapOf("❤" to "сердце")
        for (suffix in listOf("\uFE0E","\uFE0F")) {
            val item = Symbol("❤"+suffix)
            assertEquals("Сердце",symbolDescription(item.value,labels,null))
            assertEquals("❤"+suffix,item.value)
        }
        assertNull(symbolDescription("𐍈",emptyMap(),null))
        assertEquals(6,tones.distinct().size)
    }

    @Test fun expandedQuickGroupsUseCatalogCodePoints() {
        val assigned = root.resolve("unicode.tsv").useLines { lines ->
            lines.map { it.substringAfter('\t').substringBefore('\t').toInt(16) }.toSet()
        }
        for (group in symbolFilters.values) for (symbols in group.values)
            for (cp in symbols.codePoints().toArray()) assertTrue("Missing U+${cp.toString(16)}",cp in assigned)
        assertTrue(symbolFilters.getValue("Декор").getValue("Музыка").length > 70)
        assertEquals("₿",symbolFilters.getValue("Валюты")["Биткоин"])
    }

    @Test fun moodNamesAndTagsStayWithinKaomoji() {
        assertEquals(kaomojiResults(ALL_EMOJI,"радость"),kaomojiResults(ALL_EMOJI,"happy"))
        assertEquals("Любовь",kaomojiResults(ALL_EMOJI,"hea").first().name)
        assertEquals("(◕‿◕)",kaomojiResults(ALL_EMOJI,"(◕‿◕)").first().value)
        assertTrue(kaomojiResults("Злость","happy").isEmpty())
        assertTrue(kaomojiResults(ALL_EMOJI,"U+2605").isEmpty())
    }

    @Test fun subcategoriesAndMoodsCoverEachCatalog() {
        assertEquals(quickGroups.keys,symbolFilters.keys)
        assertEquals(8,symbolFilters.size)
        assertTrue(symbolFilters.values.all { it.size >= 3 && it.values.all(String::isNotBlank) })
        val faces = moods.values.flatten().distinct()
        assertTrue(faces.size in 290..320)
        assertTrue("(づ｡◕‿‿◕｡)づ" in faces)
    }

    private val root = File("src/main/assets/catalog")
    private val emoji by lazy { root.resolve("emoji.tsv").useLines { EmojiIndex(it) } }
    private val blocks by lazy { root.resolve("blocks.tsv").useLines { BlockIndex(it) } }

    @Test fun localSearchScopesApplyBeforeRankingAndExactShortcuts() = runBlocking {
        assertTrue(emoji.search("thumb",0,"Лица").isEmpty())
        assertTrue(emoji.search("thumb",0,"Люди").any { it.value == "👍" })
        assertTrue(emoji.search("U+1F44D",0,"Лица").isEmpty())
        assertTrue(emoji.search("👩🏽‍💻",0,allowed = emptySet()).isEmpty())
        assertEquals("👩🏽‍💻",emoji.search("technologist",0,allowed = setOf("👩🏽‍💻")).single().value)
        val category = BlockInfo("Cyrillic","Кириллица","Письменности",0x400..0x4ff)
        assertTrue(category.matches("U+0410","Письменности"))
        assertFalse(category.matches("U+0410","Математика"))
        val onlyDouble = arrows.getValue("Двойные")
        fun allowed(value: String) = value in onlyDouble
        assertTrue(blocks.search("U+2605",accept = ::allowed) { error("exact") }.isEmpty())
        var early = listOf<Symbol>()
        val results = blocks.search("arrow",{ early = it },accept = ::allowed) {
            root.resolve("unicode.tsv").bufferedReader()
        }
        assertTrue(early.any { it.value == "⇔" })
        assertTrue((early+results).all { allowed(it.value) })
        assertTrue(blocks.search("star",accept = ::allowed) { error("already indexed") }.isEmpty())
        assertFalse(blocks.inBlock("Basic Latin","★"))
        assertTrue(blocks.inBlock("Basic Latin","A"))
    }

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
        for (q in listOf("👩🏽‍💻","U+1F469 U+1F3FD U+200D U+1F4BB")) {
            assertEquals("👩🏽‍💻",blocks.search(q,emoji = emoji) { error("unnecessary scan") }.single().value)
        }
        assertEquals("❤",blocks.search("U+2764",emoji = emoji) { error("unnecessary scan") }.single().value)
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

    @Test fun namesAndBlockMetadataCoverTheShippedCatalog() {
        val labels = root.resolve("names-ru.tsv").readLines().associate { it.substringBefore('\t') to it.substringAfter('\t') }
        for (item in emoji.sections(6).flatMap { it.cells }) {
            assertFalse(item.value,labels[item.value.replace("\uFE0F","")].isNullOrBlank())
        }
        val catalog = root.resolve("block-info.tsv").readLines().map(BlockInfo::parse)
        assertEquals(blocks.titles.toSet(),catalog.map { it.name }.toSet())
        assertEquals(338,catalog.size)
        for (block in catalog) {
            assertTrue(block.title.isNotBlank() && block.category.isNotBlank())
            val values = blocks.symbols(block.name)
            assertTrue(values.first().value.codePointAt(0) in block.range)
            assertTrue(values.last().value.codePointAt(0) in block.range)
        }
        for (query in listOf("кириллица","Cyrillic","U+044F","0400..04FF","U+0400–U+04FF")) {
            assertTrue(catalog.single { it.name == "Cyrillic" }.matches(query))
        }
        assertFalse(catalog.first { it.name == "Basic Latin" }.matches("U+044F"))
    }

    @Test fun separateHistoryUsesWholeSequencesAndNeverFabricatesEntries() {
        val legacy = listOf("","★","👩🏽‍💻","★","❤\uFE0F","🇷🇺","\u200D","🫱🏻‍🫲🏽","👩abc")
        fun values(isEmoji: Boolean) = personalHistory(emptyList(),legacy,isEmoji,emoji).map { it.value }
        assertEquals(listOf("👩🏽‍💻","❤️","🇷🇺","🫱🏻‍🫲🏽"),values(true))
        assertEquals(listOf("★","\u200D","👩abc"),values(false))
        assertTrue(personalHistory(emptyList(),emptyList(),true,emoji).isEmpty())
        val merged = personalHistory(listOf("👍🏾","★","🇷🇺"),legacy,true,emoji)
        assertEquals(listOf("👍🏾","🇷🇺","👩🏽‍💻","❤️","🫱🏻‍🫲🏽"),merged.map { it.value })
    }

    @Test fun exactSequenceAndNameRanking() {
        assertEquals("👩‍💻",emoji.search("U+1F469 U+200D U+1F4BB",0).single().value)
        assertEquals("👩🏽‍💻",emoji.search("U+1F469 U+1F3FD U+200D U+1F4BB",0).single().value)
        assertTrue(emoji.search("U+1F469 unknown",0).isEmpty())
        assertTrue(emoji.search("👩несовпадение",0).isEmpty())
        val test = EmojiIndex(sequenceOf("A\t1\trockstar","A\t2\tnight star light","A\t3\tstar","star\t4\tmoon"))
        assertEquals(listOf("3","2","4","1"),test.search("star",0).map { it.value })
    }

    @Test fun symbolLookupsReuseIndexAndKeepInvisibleCharacters() = runBlocking {
        val rows = "Arrows\t2190\tLEFTWARDS ARROW\nArrows\t2191\tUPWARDS ARROW\n"
        var opens = 0
        for (query in listOf("leftwards","upwards","leftwards")) {
            assertTrue(blocks.search(query) { opens++; rows.reader().buffered() }.isNotEmpty())
        }
        assertEquals(1,opens)
        val joiner = blocks.search("U+200D") { error("exact code should not scan") }.single()
        assertEquals("ZWJ",displaySymbol(joiner.value))
        assertEquals("\u200D",joiner.value)
        assertEquals("◌\u0301",displaySymbol("\u0301"))
        assertEquals("👩🏽‍💻",displaySymbol("👩🏽‍💻"))
        assertTrue(blocks.search("←x") { error("already indexed") }.isEmpty())
    }

    @Test fun cancelledIndexBuildDoesNotPublishAPartialCatalog() = runBlocking {
        val job = launch {
            val parent = currentCoroutineContext().job
            blocks.prepare {
                parent.cancel()
                "Arrows\t2190\tLEFTWARDS ARROW\n".reader().buffered()
            }
        }
        job.join()
        assertTrue(job.isCancelled)
        assertEquals("↑",blocks.search("upwards") {
            "Arrows\t2191\tUPWARDS ARROW\n".reader().buffered()
        }.single().value)
    }
}
