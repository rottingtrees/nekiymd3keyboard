package dev.neki

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CrashJournalTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun retentionPrivacyAndOptOut() {
        var now = 1700000000000L
        val dir = temp.newFolder()
        val journal = CrashJournal(dir) { now }
        val error = IllegalArgumentException("private input")
        error.stackTrace = arrayOf(
            StackTraceElement("dev.neki.Keyboard", "start", "Keyboard.kt", 42),
            StackTraceElement("dev.neki.Other", "call", "/private/file.kt", 3)
        )
        repeat(51) {
            now += 2000
            journal.record(error, "1.8.2", 35, true)
        }
        val list = journal.read()
        assertEquals(50, list.size)
        assertEquals(now, list.first().getLong("time"))
        assertFalse(list.toString().contains("private"))
        val frames = list.first().getJSONArray("frames")
        assertEquals(42, frames.getJSONObject(1).getInt("lineno"))
        journal.enable(false)
        assertFalse(CrashJournal(dir).enabled)
        now += 31L * 86400000
        journal.record(error, "1.8.2", 35, true)
        assertTrue(journal.read().isEmpty())
        journal.enable(true)
        journal.record(error, "1.8.2", 35, true)
        assertEquals(1, journal.read().size)
        journal.clear()
        assertTrue(journal.read().isEmpty())
    }
}
