package dev.neki

import androidx.datastore.preferences.core.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ThemeFilesTest {
    @Test fun roundTripAllBuiltInDesigns() {
        for (design in designs) {
            val source = mutablePreferencesOf()
            source.applyDesign(design)
            source[smallFace] = "rubik"
            source[mainFace] = "c".repeat(64)
            source[picture] = "a".repeat(64)
            source[pressLight] = false
            source[pressDepth] = 14
            source[slanted] = true
            source[hintSize] = 11
            val saved = ThemeFiles.encode(source).toString()
            assertEquals(source,ThemeFiles.decode(JSONObject(saved)))
        }
    }

    @Test fun applyOnlyChangesAppearance() {
        val active = mutablePreferencesOf(
            personalWords to setOf("личное"),
            recent to "recent emoji", powerMode to Profile.FAST.ordinal,
            booleanPreferencesKey(flags[7]) to false, height to 48, mainFace to "rubik")
        val clean = ThemeFiles.encode(active)
        for (sensitive in listOf("личное","recent emoji",flags[7],powerMode.name)) {
            assertFalse(clean.toString().contains(sensitive))
        }
        val other = ThemeFiles.encode(mutablePreferencesOf(pressDepth to 0))
        other.getJSONObject("look").put(flags[7],true).put(powerMode.name,0)
        ThemeFiles.apply(active,ThemeFiles.decode(other))
        assertEquals(0,active[pressDepth])
        assertNull(active[height])
        assertNull(active[mainFace])
        assertFalse(active.enabled(7))
        assertEquals(Profile.FAST,active.profile())
        assertEquals(setOf("личное"),active[personalWords])
        assertEquals("recent emoji",active[recent])
    }

    @Test fun invalidFilesAndSettingsAreRejected() {
        fun reject(key: String, value: Any) {
            val data = ThemeFiles.encode(emptyPreferences())
            data.getJSONObject("look").put(key,value)
            assertThrows(IllegalArgumentException::class.java) { ThemeFiles.decode(data) }
        }
        reject(height.name,0)
        reject(pressDepth.name,-1)
        reject(pressSpeed.name,101)
        reject(bounce.name,500)
        reject(picture.name,"../private")
        reject(picture.name,"manrope")
        reject(mainFace.name,"https://example.org")
        reject(smallFace.name,"/sdcard/f.ttf")
        val future = ThemeFiles.encode(emptyPreferences()).put("format","other")
        assertThrows(IllegalArgumentException::class.java) { ThemeFiles.decode(future) }
    }
}
