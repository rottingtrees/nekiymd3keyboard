package dev.neki

import org.junit.Assert.*
import org.junit.Test

class TypingTest {
    private val dictionary = LocalDictionary(listOf("привет", "приветствую", "приз", "пригласить", "hello"))

    @Test fun sentenceBoundaries() {
        listOf("", "Текст. ", "How? ", "Да!  ", "abc\n").forEach { assertTrue(sentenceStart(it)) }
        listOf("Слово ", "hi", "123.", "текст, ").forEach { assertFalse(sentenceStart(it)) }
    }

    @Test fun periodOnlyOnQuickSecondSpace() {
        assertTrue(doubleSpace("да ", 400))
        assertTrue(doubleSpace("one ", 50))
        assertFalse(doubleSpace("one ", 401))
        assertFalse(doubleSpace("Что? ", 80))
        assertFalse(doubleSpace(" ", 100))
    }

    @Test fun undoOnlyAtTheCorrection() {
        val edit = Correction("превет", "привет", "Это ")
        assertTrue(edit.matches("Текст. Это привет "))
        assertFalse(edit.matches("Это привет я"))
        assertFalse(edit.matches("То привет "))
    }

    @Test fun personalPriorityAndCase() {
        dictionary.personal = setOf("Призма", "helo")
        assertEquals(listOf("Призма","Привет","Приветствую"), dictionary.complete("При"))
        assertEquals("HELLO", dictionary.complete("HE").last())
        assertNull(dictionary.correct("Helo"))
        assertEquals("Привет", dictionary.correct("Превет"))
        assertEquals("THE", dictionary.correct("TEH"))
        assertTrue(dictionary.complete("").isEmpty())
    }

    @Test fun overlappingTapsCommitInOrder() {
        val queue = PressQueue()
        val first = queue.reserve()
        val second = queue.reserve()
        val third = queue.reserve()
        var text = ""
        second { text += "б" }
        second(null)
        third { text += "в" }
        assertEquals("",text)
        first { text += "а" }
        assertEquals("абв",text)
    }

    @Test fun cancelledTapDoesNotBlockNext() {
        val queue = PressQueue()
        val first = queue.reserve()
        val second = queue.reserve()
        var fired = false
        second { fired = true }
        first(null)
        assertTrue(fired)
    }

    @Test fun repeatAcceleratesWithFloor() {
        assertTrue(repeatDelay(0) > repeatDelay(10))
        assertEquals(32L,repeatDelay(1000))
    }
}
