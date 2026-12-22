package dev.neki

import androidx.datastore.preferences.core.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BackupTest {
    @Test fun allLooksSurviveExport() {
        Look.entries.forEach { look ->
            val p = mutablePreferencesOf(labelX to -2, hintY to 3,edgeWidth to 2)
            p.applyLook(look)
            assertEquals(p,ThemeFiles.decode(JSONObject(ThemeFiles.encode(p).toString())))
        }
    }

    @Test fun restoreInputSettingsAndWordsWithoutHistory() {
        val order = Tool.entries.reversed().joinToString(",") { it.name }
        val source = mutablePreferencesOf(toolbarOrder to order, powerMode to 2, traceWidth to 11,
            glideEnabled to true, spaceCursor to false, traceColor to -142455, personalWords to setOf("Пример","Neki"),
            booleanPreferencesKey(flags[7]) to false, recent to "secret-history")
        source.applyLook(Look.GLASS)
        val json = Backup.encode(source).toString()
        assertFalse(json.contains("secret-history"))
        source.remove(recent)
        assertEquals(source,Backup.decode(JSONObject(json)))
        assertEquals(Tool.entries.reversed(),toolSequence(order))
    }

    @Test fun rejectCorruptSettings() {
        for ((key,value) in listOf("powerMode" to 7,"toolbarOrder" to "BOARD,BOARD","cursorStep" to 0)) {
            val json = Backup.encode(emptyPreferences())
            json.getJSONObject("settings").put(key,value)
            assertThrows(IllegalArgumentException::class.java) { Backup.decode(json) }
        }
    }
}
