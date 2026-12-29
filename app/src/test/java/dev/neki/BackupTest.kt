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
    @Test fun toolbarPresetsLeaveHiddenToolsInOrderAndKeepTheButtonCount() {
        val original = Tool.entries.reversed()
        for (preset in ToolPreset.entries) for (count in 3..6) {
            val updated = preset.applyTo(original,count)
            assertEquals(preset.tools.take(count),updated.take(count))
            assertEquals(original.filterNot { it in updated.take(count) },updated.drop(count))
            assertEquals(original.size,updated.distinct().size)
            val settings = mutablePreferencesOf(toolbarOrder to updated.encoded(),quickCount to count)
            val restored = Backup.decode(Backup.encode(settings))
            assertEquals(count,restored[quickCount])
            assertEquals(updated,toolSequence(restored[toolbarOrder]))
        }
    }

    @Test fun wordGesturesUseWiderStepsAndLegacyAssignmentsRemainValid() {
        assertEquals(12,UpAction.HIDE.ordinal)
        val word = UpGesture(UpAction.MOVE_WORDS) {}
        val select = UpGesture(UpAction.SELECT_WORDS) {}
        val single = UpGesture(UpAction.SELECT) {}
        assertEquals(1,single.steps(13f,13f,0))
        assertEquals(0,word.steps(13f,13f,0))
        assertEquals(-2,select.steps(-52f,13f,0))
        assertEquals(-2,select.steps(-50f,13f,-2))
        assertEquals(-1,select.steps(-30f,13f,-2))
        for (action in UpAction.entries) {
            val settings = mutablePreferencesOf(Shortcut.SPACE.key to action.ordinal)
            assertEquals(action,Shortcut.SPACE.action(Backup.decode(Backup.encode(settings))))
        }
    }

    @Test fun dockedAndFloatingSettingsRemainIndependent() {
        val order = "BOARD,CLIPS,EMOJI,SIGNS,HAND,SETTINGS,FONTS,FAVORITES"
        val source = mutablePreferencesOf(toolbarOrder to order,quickCount to 4,dualHints to true,wideCustom to true,
            wideDigits to false,wideHeight to 36,portraitMode.mode to 2,portraitMode.hand to 75,
            landscapeMode.mode to 3,landscapeMode.width to 60,landscapeMode.x to 90,landscapeMode.y to 0)
        val restored = Backup.decode(Backup.encode(source))
        source.asMap().forEach { (key,value) -> assertEquals(value,restored.asMap()[key]) }
        val tools = toolSequence(restored[toolbarOrder])
        assertEquals(listOf(Tool.EDIT,Tool.FLOAT,Tool.TRANSLATE,Tool.NUMPAD,Tool.MACROS,Tool.THEMES),tools.takeLast(6))
        val moved = tools.moving(tools.lastIndex,1)
        assertEquals(Tool.THEMES,moved[1])
        assertEquals(moved,toolSequence(moved.encoded()))
        assertEquals(tools,moved.moving(1,tools.lastIndex))
        source[landscapeMode.x] = 101
        assertThrows(IllegalArgumentException::class.java) { Backup.decode(Backup.encode(source)) }
    }

    @Test fun splitAndUpwardActionsHaveIndependentRanges() {
        val p = mutablePreferencesOf(landscapeMode.mode to 4,landscapeMode.gap to 30,
            portraitMode.mode to 1,Shortcut.SPACE.key to UpAction.SELECT.ordinal,
            Shortcut.GLOBE.key to UpAction.EMOJI.ordinal)
        val restored = Backup.decode(Backup.encode(p))
        p.asMap().forEach { (key,value) -> assertEquals(value,restored.asMap()[key]) }
        assertEquals(UpAction.NONE,Shortcut.ENTER.action(restored))
        assertEquals(UpAction.SELECT,Shortcut.SPACE.action(restored))
        p[landscapeMode.gap] = 80
        assertThrows(IllegalArgumentException::class.java) { Backup.decode(Backup.encode(p)) }
        p.remove(landscapeMode.gap)
        p[Shortcut.SPACE.key] = UpAction.entries.size
        assertThrows(IllegalArgumentException::class.java) { Backup.decode(Backup.encode(p)) }
    }

    @Test fun touchAndGesturePreferencesSurviveBackup() {
        val p = mutablePreferencesOf(smartEdges to false,languageDistance to 62,eraseStep to 42,
            upwardDistance to 20,cursorStep to 10,glideThreshold to 65)
        val restored = Backup.decode(Backup.encode(p))
        p.asMap().forEach { (key,value) -> assertEquals(value,restored.asMap()[key]) }
        for (key in listOf(languageDistance,eraseStep,upwardDistance)) {
            val invalid = p.toMutablePreferences().apply { this[key] = 0 }
            assertThrows(IllegalArgumentException::class.java) { Backup.decode(Backup.encode(invalid)) }
        }
    }

    @Test fun languagesAndCustomLayoutSurviveBackup() {
        val key = rowKeys.getValue(Language.EN)
        val p = mutablePreferencesOf(languageOrder to "fr,en",key to "qwertzuiop/asdfghjkl/yxcvbnm",
            correctionLevel to 2,fixLayout to true)
        val restored = Backup.decode(Backup.encode(p))
        assertEquals("fr,en",restored[languageOrder])
        assertEquals(p[key],restored[key])
        assertEquals(true,restored[fixLayout])
        assertEquals(2,restored[correctionLevel])
        p[key] = "abc/abc/abc"
        assertThrows(IllegalArgumentException::class.java) { Backup.decode(Backup.encode(p)) }
    }
    @Test fun allLooksSurviveExport() {
        Look.entries.forEach { look ->
            val p = mutablePreferencesOf(labelX to -2, hintY to 3,edgeWidth to 2)
            p.applyLook(look)
            assertEquals(p,ThemeFiles.decode(JSONObject(ThemeFiles.encode(p).toString())))
        }
    }

    @Test fun restoreInputSettingsAndWordsWithoutHistory() {
        val order = Tool.entries.reversed().joinToString(",") { it.name }
        val source = mutablePreferencesOf(toolbarOrder to order, animations to false, panelMotion to false, themeMotion to true, powerMode to 2, traceWidth to 11,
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

    @Test fun selectiveNekiFilePreservesOtherSections() {
        val original = mutablePreferencesOf(personalWords to setOf("новое"), powerMode to 2,
            favorites to setOf("★","👩🏾‍🚀"), collections to """{"Космос":["★"]}""")
        val current = mutablePreferencesOf(powerMode to 0, personalWords to setOf("было"),recent to "old")
        val file = Backup.snapshot(original,setOf("symbols","words")).put("themes",JSONObject()).put("fonts",JSONObject())
        val bytes = ByteArrayOutputStream()
        Backup.writeFile(bytes,file,folder.root)
        val restored = Backup.merged(Backup.readFile(bytes.toByteArray().inputStream(),folder.root),current)
        assertEquals(0,restored[powerMode])
        assertEquals(original[personalWords],restored[personalWords])
        assertEquals(original[collections],restored[collections])
        assertEquals(original[favorites],restored[favorites])
        assertEquals("old",restored[recent])
        val onlySettings = Backup.merged(Backup.snapshot(original,setOf("settings")),current)
        assertEquals(2,onlySettings[powerMode])
        assertEquals(current[personalWords],onlySettings[personalWords])
    }

    @Test fun oldZipSupportedAndBadHeaderRejected() {
        val bytes = ByteArrayOutputStream()
        Backup.pack(bytes,manifest(),folder.root)
        val old = Backup.readFile(bytes.toByteArray().inputStream(),folder.root)
        assertEquals(setOf("Пример"),Backup.decode(old)[personalWords])
        assertThrows(IllegalArgumentException::class.java) {
            Backup.readFile("NEKI-7".byteInputStream(),folder.root)
        }
    }

    @Test fun decoratedTextAndMultiCodepointLabels() {
        assertEquals("𝐀𝐛𝟏 Привет",decorate("Ab1 Привет",0))
        assertEquals("U+1F44D U+1F3FD",codeLabel("👍🏽"))
    }

    @Test fun hiddenBoardStaysRoundTrippableAndNewCollectionsDoNotReplaceOldOnes() {
        val order = Tool.entries.reversed()
        val visible = visibleTools(order.encoded())
        assertEquals(order.filterNot { it == Tool.BOARD },visible)
        assertEquals(visible,visibleTools(visible.toolbarValue()))
        assertTrue(Tool.BOARD in toolSequence(visible.toolbarValue()))
        val p = mutablePreferencesOf()
        p.createCollection(" Личное ","👩🏽‍💻")
        p.createCollection("Личное","★")
        p.createCollection("Пустая")
        p.createCollection("   ")
        val groups = JSONObject(p[collections]!!)
        assertEquals(2,groups.length())
        assertEquals("👩🏽‍💻",groups.getJSONArray("Личное").getString(0))
        assertEquals(0,groups.getJSONArray("Пустая").length())
    }
}
