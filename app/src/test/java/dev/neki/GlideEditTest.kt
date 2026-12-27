package dev.neki

import androidx.datastore.preferences.core.*
import org.junit.Assert.*
import org.junit.Test

class GlideEditTest {
    @Test fun preservesOnlyManualSpace() {
        val auto = GlideEdit(" hello","Привет",12)
        val manual = GlideEdit("hello","Привет ",12)
        val text = "Привет hello"
        assertTrue(auto.matches(text,12))
        assertTrue(manual.matches(text,12))
        assertEquals("Привет",text.dropLast(auto.inserted.length))
        assertEquals("Привет ",text.dropLast(manual.inserted.length))
    }

    @Test fun changedContextAndMovedCursorDoNotMatch() {
        val swipe = GlideEdit(" мир","Привет",10)
        assertFalse(swipe.matches("Привет мир",9))
        assertFalse(swipe.matches("Привет мир!",11))
        assertFalse(swipe.matches("Другой мир",10))
        assertTrue(GlideEdit("Привет","",6).matches("Привет",6))
    }

    @Test fun alternativeTracksReplacementAndAddedSpace() {
        val swipe = GlideEdit(" hello","Hi",8)
        val chosen = requireNotNull(swipe.alternative("hello","help "))
        assertTrue(chosen.matches("Hi help ",8))
        assertEquals(" help ",chosen.inserted)
        assertNull(swipe.alternative("world","help "))
    }

    @Test fun alternativeIncludesTrailingSpaceInUndo() {
        val swipe = GlideEdit(" hello ","Hi",9)
        val chosen = requireNotNull(swipe.alternative(swipe.replacementSuffix,"help "))
        assertTrue(chosen.matches("Hi help ",8))
        assertEquals("Hi","Hi help ".dropLast(chosen.inserted.length))
    }

    @Test fun pageSwitchLeavesOtherAnimationsOnAndBacksUp() {
        val p = mutablePreferencesOf(pageMotion to false,liveGlide to false,glideSpace to false,eraseGlide to false,pageTime to 210)
        val restored = Backup.decode(Backup.encode(p))
        assertEquals(0,restored.pageDuration)
        assertEquals(210,restored.panelDuration)
        assertTrue(restored.animateKeys && restored.animateTheme)
        assertEquals(false,restored[liveGlide])
        assertEquals(false,restored[glideSpace])
        assertEquals(false,restored[eraseGlide])
        restored[pageMotion] = true
        assertEquals(210,restored.pageDuration)
        restored[animations] = false
        assertEquals(0,restored.pageDuration)
    }
}
