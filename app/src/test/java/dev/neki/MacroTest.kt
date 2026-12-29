package dev.neki

import org.junit.Assert.*
import org.junit.Test

class MacroTest {
    private val bare = Macro("спс","Ответ","Спасибо!",auto = true)
    private val slash = bare.copy(command = "/спс",pinned = true)
    private val catalog = MacroCatalog(listOf(bare,slash))

    @Test fun searchKeepsCategoryEvenForBlankAndMultiwordQueries() {
        val work = bare.copy(category = "Работа")
        assertTrue(work.matchesQuery("","Работа"))
        assertTrue(work.matchesQuery("СПС спасибо","Работа"))
        assertTrue(work.matchesQuery("ответ",""))
        assertFalse(work.matchesQuery("","Дом"))
        assertFalse(work.matchesQuery("спс","Дом"))
        assertFalse(work.matchesQuery("спс ошибка","Работа"))
    }

    @Test fun localAndRemoteEditorsAccountForEachCursorChangeOnlyOnce() {
        for (immediate in listOf(true,false)) {
            val buffer = EditorBuffer()
            buffer.reset(0,"")
            val updates = SelectionUpdates { start,end ->
                if (!buffer.acknowledge(start,end)) buffer.reset(start,null)
            }
            fun replace(count: Int, text: String, cursor: Int) {
                updates.writing {
                    if (immediate) updates.report(cursor,cursor)
                    buffer.edit(count,text)
                }
                if (!immediate) updates.report(cursor,cursor)
                assertEquals(cursor,buffer.cursor)
            }
            replace(0,"t",1)
            replace(0,"y",2)
            assertTrue(matchesCommand(buffer.before.orEmpty(),null,buffer.cursor,"ty"))
            replace(2,"Thank you",9)
            val undo = MacroUndo("ty","","Thank you",9,buffer.cursor)
            assertTrue(undo.matches(buffer.before.orEmpty(),"",buffer.cursor))
            replace(9,"ty",2)
            assertEquals("ty",buffer.before)
        }
    }

    @Test fun exactAbbreviationsAndSlashPrefixesCoexist() {
        assertEquals(bare,catalog.offers("Спс").single().macro)
        assertEquals("СпС",catalog.offers("текст\nСпС").single().suffix)
        assertEquals(slash,catalog.offers("/").single().macro)
        assertEquals(slash,catalog.offers("слово /СП").single().macro)
        assertTrue(catalog.offers("сп").isEmpty())
        assertEquals(listOf(bare,slash),Macro.decode(Macro.encode(listOf(bare,slash))))
        assertNull(bare.copy(command = "addr_42").error())
        assertNull(bare.copy(command = "Я".repeat(32)).error())
        assertNull(slash.copy(command = "/" + "ё".repeat(32)).error())
        for (word in listOf("", "/", "два слова", "a/b", "//hi", "ab!", "ё".repeat(33))) {
            assertNotNull(word,bare.copy(command = word).error())
        }
        assertThrows(IllegalArgumentException::class.java) {
            Macro.decode(Macro.encode(listOf(bare,bare.copy(command = "СПС"))))
        }
    }

    @Test fun exactCommandWinsOverPinnedCompletions() {
        val items = (1..8).map { slash.copy(command = "/спс$it") } + slash.copy(pinned = false)
        val offered = MacroCatalog(items).offers("/спс")
        assertEquals(3,offered.size)
        assertEquals("/спс",offered.first().macro?.command)
        assertEquals("/спс1",offered[1].macro?.command)
    }

    @Test fun neverExpandPartialTokensOrReadClipboardAutomatically() {
        for (s in listOf("", " ", "спс ", "автоспс", "спс_", "/спс/", "@спс", "user@спс", "https://спс",
            "https://site/спс","слово.спс","v/спс","k=спс","_спс","a".repeat(170)+"спс")) {
            assertTrue(s,catalog.offers(s).isEmpty())
        }
        assertNotNull(bare.copy(body = "{clipboard}").error())
        assertEquals("Спасибо!",bare.expand { error("unrequested clipboard access") }?.text)
    }

    @Test fun staleOrEmbeddedCommandIsRejectedInTheActualField() {
        assertTrue(matchesCommand("Спс",null,3,"Спс"))
        assertTrue(matchesCommand("\nспс",' ',42,"спс"))
        assertFalse(matchesCommand("xспс",null,4,"спс"))
        assertFalse(matchesCommand("спс",null,22,"спс"))
        assertFalse(matchesCommand("Спс",null,3,"спс"))
        for (ch in listOf('x','_','@','/','1','.')) assertFalse(matchesCommand("спс",ch,3,"спс"))
    }

    @Test fun undoChecksCursorSurroundingTextAndBothSidesOfTemplate() {
        val undo = MacroUndo("Спс","до ","⭐️«🙂»",3,6)
        assertEquals(6,undo.beforeLength)
        assertEquals(3,undo.afterLength)
        assertTrue(undo.matches("до ⭐️«","🙂»",6))
        assertFalse(undo.matches("да ⭐️«","🙂»",6))
        assertFalse(undo.matches("до ⭐️«","🙂)",6))
        assertFalse(undo.matches("до ⭐️«","🙂»",8))
        val long = "ё".repeat(4096)
        assertTrue(MacroUndo("txt","",long,long.length,long.length).matches(long,"",long.length))
    }
}
