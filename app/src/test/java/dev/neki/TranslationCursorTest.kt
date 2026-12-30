package dev.neki

import org.junit.Assert.assertEquals
import org.junit.Test

class TranslationCursorTest {
    @Test fun movementAndDeletionRespectCharacterBoundaries() {
        for (unit in listOf("е\u0301","a\u0308\u0301","😀","\r\n")) {
            val draft = TranslationDraft("X${unit}Y")
            for (index in 1 until unit.length) assertEquals(1,draft.at(1+index).cursor)
            assertEquals(1,draft.move(-2).cursor)
            assertEquals(1+unit.length,draft.at(1).move(1).cursor)
            assertEquals("XY",draft.move(-1).erase(false).text)
            assertEquals(0,draft.move(-20).cursor)
            assertEquals(draft.text.length,draft.at(0).move(20).cursor)
        }
    }

    @Test fun insertionCanJoinTheFollowingAccent() {
        val draft = TranslationDraft("\u0301!").at(0).type("е",0,false,{ false },{ null })
        assertEquals(2,draft.cursor)
        assertEquals("!",draft.erase(false).text)
    }
}
