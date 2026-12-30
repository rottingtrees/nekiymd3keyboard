package dev.neki

import androidx.datastore.preferences.core.mutablePreferencesOf
import org.junit.Assert.*
import org.junit.Test

class TranslationDraftTest {
    @Test fun caretAndDeletionKeepTheSuffixAndCodePoints() {
        val draft = TranslationDraft("Я😀Z").move(-1)
        assertEquals(3,draft.cursor)
        assertEquals(1,draft.at(2).cursor)
        val next = draft.erase(false).type("б",0,false,{ false },{ null })
        assertEquals("ЯбZ",next.text)
        assertEquals(2,next.cursor)
        assertEquals("Я😀Z",draft.text)
    }

    @Test fun correctionCanBeUndoneAndDoesNotOverrideManualEdits() {
        val fixed = TranslationDraft("превет").type(" ",1,true,{ false },{ "привет" })
        assertEquals("привет ",fixed.text)
        val original = fixed.erase(false)
        assertEquals("превет ",original.type(" ",2,true,{ false },{ error("reapplied") }).text)
        assertEquals("т ест",TranslationDraft("тест",1).type(" ",1,true,{ false },{ error("inside") }).text)
    }

    @Test fun glidePunctuationAndSpacingStayLocal() {
        val draft = TranslationDraft("one").swipe("two",true,{ false },{ _,_ -> false })
        assertEquals("one two ",draft.text)
        assertEquals("one",draft.erase(true).text)
        assertEquals("one two",draft.erase(false).text)
        val comma = draft.type(",",0,true,{ true },{ error("second correction") })
        assertEquals("one two, ",comma.text)
        assertEquals(comma.text,comma.type(" ",1,true,{ false },{ null }).text)
        assertEquals("one two, three",comma.swipe("three",false,{ false },{ _,_ -> false }).text)
        assertEquals("кто-то ",TranslationDraft("кто ").swipe("то",true,{ false },{ a,b -> RussianParticles.separated(a,b) != null }).text)
    }

    @Test fun compactKeyLegendsFitAndScaleDown() {
        assertTrue(labelScale(32,25,34,16,true,false) < labelScale(58,46,34,16,true,false))
        assertTrue(labelScale(20,26,14,24,false,true) < .7f)
        assertEquals(1f,labelScale(50,50,15,23,false,false),0f)
    }

    @Test fun independentTypographySurvivesBackup() {
        for (face in listOf("system",FOLLOW_KEYS,"manrope")) {
            val settings = mutablePreferencesOf(mainFace to "lobster",interfaceFace to face,interfaceSize to 22)
            val restored = Backup.decode(Backup.encode(settings))
            assertEquals(face,restored[interfaceFace])
            assertEquals(22,restored[interfaceSize])
            assertEquals("lobster",restored[mainFace])
        }
    }
}
