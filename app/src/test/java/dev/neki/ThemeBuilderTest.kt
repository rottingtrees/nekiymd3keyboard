package dev.neki

import androidx.datastore.preferences.core.*
import org.junit.Assert.*
import org.junit.Test

class ThemeBuilderTest {
    @Test fun newEffectsRoundTripAndStayInTheirSection() {
        val fx = mutablePreferencesOf(pressTime to 96,particleWind to -74,
            particleFade to 35,particleSpread to 165)
        val restored = Backup.decode(Backup.encode(fx))
        val draft = mutablePreferencesOf(shapeKey to 35)
        draft.borrow(restored,ThemeSection.FX)
        assertEquals(35,draft[shapeKey])
        fx.asMap().forEach { (key,value) -> assertEquals(value,draft.asMap()[key]) }
        draft.borrow(emptyPreferences(),ThemeSection.FX)
        assertEquals(mutablePreferencesOf(shapeKey to 35),draft)
    }

    @Test fun mixingKeepsOtherSectionsAndPrivateSettings() {
        val look = mutablePreferencesOf(picture to "a".repeat(64),shapeKey to 5,mainFace to "rubik",
            powerMode to 2,personalWords to setOf("личное"))
        val source = mutablePreferencesOf(powerMode to 1,personalWords to setOf("другое"))
        source.applyLook(Look.SAKURA)
        look.borrow(source,ThemeSection.PALETTE)
        assertEquals(source[PaintPart.KEY.key],look[PaintPart.KEY.key])
        assertEquals(5,look[shapeKey])
        assertEquals("a".repeat(64),look[picture])
        look.borrow(source,ThemeSection.SHAPE)
        assertEquals(Look.SAKURA.form,look[shapeKey])
        assertEquals("rubik",look[mainFace])
        look.borrow(source,ThemeSection.BACKDROP)
        assertNull(look[picture])
        look.borrow(source,ThemeSection.ALL)
        assertEquals(2,look[powerMode])
        assertEquals(setOf("личное"),look[personalWords])
        assertEquals(ThemeFiles.snapshot(source),ThemeFiles.snapshot(look))
    }

    @Test fun previewAndUndoDoNotWriteToOriginal() {
        val original = mutablePreferencesOf(radius to 23,keyFont to 19)
        val history = ThemeHistory(original)
        val draft = history.current.toMutablePreferences().apply { applyLook(Look.TAPE) }
        history.record(draft)
        assertEquals(23,original[radius])
        assertEquals(23,history.step(false)[radius])
        assertEquals(Look.TAPE.round,history.step(true)[radius])
        assertEquals(history.current,ThemeFiles.decode(ThemeFiles.encode(history.current)))
    }

    @Test fun absentFieldsRestoreAutomaticValuesOnlyWithinSelectedSection() {
        val target = mutablePreferencesOf(keyFont to 22,mainFace to "rubik",particles to true)
        target.borrow(emptyPreferences(),ThemeSection.TYPE)
        assertNull(target[keyFont])
        assertNull(target[mainFace])
        assertEquals(true,target[particles])
        target.borrow(emptyPreferences(),ThemeSection.FX)
        assertNull(target[particles])
    }

    @Test fun contrastMatchesLuminanceExtremes() {
        assertEquals(21f,contrastRatio(0f,1f),.001f)
        assertEquals(1f,contrastRatio(.4f,.4f),.001f)
        assertEquals(contrastRatio(.2f,.9f),contrastRatio(.9f,.2f),.001f)
    }
}
