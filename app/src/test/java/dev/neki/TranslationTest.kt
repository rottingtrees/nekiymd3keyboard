package dev.neki

import org.junit.Assert.*
import org.junit.Test
import androidx.datastore.preferences.core.mutablePreferencesOf

class TranslationTest {
    @Test fun distinctPairsRoundTrip() {
        for (from in Language.entries) for (to in Language.entries) {
            if (from == to) continue
            val pair = Direction(from,to)
            assertEquals(pair,Direction.load(pair.code,Language.EN))
            assertEquals(pair.swap(),pair.choose(false,from))
            assertEquals(pair.swap(),pair.choose(true,to))
        }
    }

    @Test fun defaultsKeepTwoLanguages() {
        assertEquals("en:ru",Direction.load(null,Language.EN).code)
        assertEquals("ru:en",Direction.load("ru:ru",Language.DE).code)
        assertEquals("fr:en",Direction.load(null,Language.FR).code)
    }

    @Test fun editingPreservesSurrogatePairs() {
        assertEquals("я", "я🌳".withoutLastCodePoint())
        assertEquals("", "".withoutLastCodePoint())
    }

    @Test fun oldToolbarKeepsItsOrder() {
        val old = Tool.entries.takeWhile { it != Tool.TRANSLATE }.reversed()
        val prefs = mutablePreferencesOf(toolbarOrder to old.encoded())
        assertEquals(old + Tool.TRANSLATE + Tool.NUMPAD + Tool.MACROS + Tool.THEMES,toolSequence(Backup.decode(Backup.encode(prefs))[toolbarOrder]))
    }
}
