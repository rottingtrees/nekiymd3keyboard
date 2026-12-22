package dev.neki

import androidx.datastore.preferences.core.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Rule
import org.junit.rules.TemporaryFolder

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

    @get:Rule val folder = TemporaryFolder()

    private fun manifest(): JSONObject {
        val p = mutablePreferencesOf(personalWords to setOf("Пример"), glideEnabled to true)
        p.applyLook(Look.CLASSIC)
        return Backup.encode(p).put("themes",JSONObject().put("Моя тема",ThemeFiles.encode(p)))
            .put("fonts",JSONObject())
    }

    @Test fun archiveRoundTrip() {
        val output = ByteArrayOutputStream()
        val original = manifest()
        Backup.pack(output,original,folder.root)
        val restored = Backup.unpack(output.toByteArray().inputStream(),folder.root)
        assertEquals(Backup.decode(original),Backup.decode(restored))
        assertEquals(ThemeFiles.decode(original.getJSONObject("theme")),
            ThemeFiles.decode(restored.getJSONObject("themes").getJSONObject("Моя тема")))
    }

    @Test fun refusesOutsideFilesAndMissingImages() {
        fun archive(root: JSONObject, extra: String?): ByteArray {
            val bytes = ByteArrayOutputStream()
            ZipOutputStream(bytes).use { zip ->
                zip.putNextEntry(ZipEntry("neki.json"))
                zip.write(root.toString().toByteArray())
                if (extra != null) zip.putNextEntry(ZipEntry(extra))
            }
            return bytes.toByteArray()
        }
        val root = manifest()
        assertThrows(IllegalArgumentException::class.java) {
            Backup.unpack(archive(root,"../unexpected").inputStream(),folder.root)
        }
        root.getJSONObject("theme").getJSONObject("look").put("picture","a".repeat(64))
        assertThrows(IllegalArgumentException::class.java) {
            Backup.unpack(archive(root,null).inputStream(),folder.root)
        }
    }
}
