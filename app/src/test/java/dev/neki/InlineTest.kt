package dev.neki

import androidx.datastore.preferences.core.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime

class InlineTest {
    @Test fun defaultCorrectionHonorsExplicitOptOut() {
        assertTrue(emptyPreferences().enabled(6))
        assertFalse(preferencesOf(booleanPreferencesKey("Автоисправление") to false).enabled(6))
    }
    @Test fun arithmetic() {
        for ((input,expected) in mapOf("1250+380" to "1630","4500−15%" to "3825",
            "100+5%" to "105","1200/3" to "400","2*(15+5)" to "40",
            "0.1 + 0,2" to "0,3","2+3×4" to "14","-5÷2" to "-2,5","50%" to "0,5")) {
            assertEquals(input,InlineOffer(input,expected),calculation("Итого $input"))
        }
    }
    @Test fun invalidExpressions() {
        for (s in listOf("1/0","2+","7","-3","1..2+3","x1+2","1 2+3","(4+5","1+2)","2+".repeat(50)+"2"))
            assertNull(s,calculation(s))
    }

    private val m = Macro("/тест","Пример","{date} {time} {random:7-7} «{cursor}»","Личное",true,true)
    @Test fun variablesAndCursor() {
        val prefix = "05.03.2026 09:03 7 «"
        assertEquals(Expansion(prefix+"»",prefix.length),
            m.expand(LocalDateTime.of(2026,3,5,9,3)) { error("unexpected clipboard read") })
        assertNull(m.copy(body = "{random:5-2}").expand { null })
    }
    @Test fun clipboardIsLiteralAndManual() {
        val clip = m.copy(body = "{clipboard}{clipboard}")
        assertNotNull(clip.error())
        var calls = 0
        assertEquals(Expansion("{date}{date}",null),clip.copy(auto = false).expand { calls++; "{date}" })
        assertEquals(1,calls)
        assertNull(clip.expand { null })
    }
    @Test fun commands() {
        val items = MacroCatalog(listOf(m.copy(command = "/тест2"),m))
        assertEquals(m,items.offers("слово /ТЕСТ").first().macro)
        assertEquals(2,items.offers("/").size)
        assertTrue(items.offers("https://тест").isEmpty())
        assertThrows(IllegalArgumentException::class.java) { Macro.decode(Macro.encode(listOf(m,m))) }
    }
    @Test fun selectiveBackup() {
        val p = mutablePreferencesOf(macroData to Macro.encode(listOf(m,m.copy(command = "тест"))),calculate to false)
        val settings = Backup.snapshot(p,setOf("settings"))
        assertFalse(settings.toString().contains(m.command))
        assertEquals(p[macroData],Backup.merged(settings,p)[macroData])
        val restored = Backup.merged(Backup.snapshot(p,setOf("macros")),emptyPreferences())
        assertEquals(listOf(m,m.copy(command = "тест")),Macro.decode(restored[macroData]))
        assertNull(restored[calculate])
    }
}
