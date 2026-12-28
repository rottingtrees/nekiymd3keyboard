package dev.neki

import org.junit.Assert.*
import org.junit.Test

class TouchEdgesTest {
    @Test fun glancingAlongAnEdgeKeepsThePressedLetter() {
        for (split in listOf(false,true)) {
            val key = TouchEdges(LetterLayout(Language.RU),split).rows[1][1]
            assertNull(key.letter(.98f,.40f,1.10f,.65f))
            assertNull(key.letter(.02f,.65f,-.10f,.40f))
            assertNull(key.letter(.50f,.02f,.70f,-.11f))
            assertEquals('в',key.letter(.98f,.40f,1.20f,.45f))
        }
    }

    @Test fun shortVerticalCrossingsMustLandInsideANeighbour() {
        for (split in listOf(false,true)) {
            val rows = TouchEdges(LetterLayout(Language.RU),split).rows
            val key = rows[1][3]
            assertTrue(key.near(.5f,.06f))
            assertEquals('к',key.letter(.5f,.06f,.52f,-.19f))
            assertEquals('с',key.letter(.5f,.96f,.55f,1.18f))
            assertNull(key.letter(.5f,.5f,.52f,-.2f))
            assertNull(key.letter(.5f,.05f,.52f,-.04f))
            assertNull(key.letter(.5f,.05f,.52f,-.45f))
            assertNull(key.letter(.5f,.05f,.9f,-.2f))
            assertNull(rows[1].first().letter(.5f,.96f,.5f,1.18f))
            assertFalse(rows.first().first().near(.5f,.02f))
        }
        val en = TouchEdges(LetterLayout(Language.EN),false)
        assertEquals('w',en.rows[1][1].letter(.5f,.05f,.48f,-.2f))
        assertNull(en.rows[1][4].letter(.5f,.05f,.5f,-.2f))
    }

    @Test fun centersAreImmediateAndOnlyClearCrossingsChangeLetters() {
        val keys = TouchEdges(LetterLayout(Language.RU),false)
        val key = keys.rows[1][1]
        for (row in keys.rows) for (edge in row) assertFalse(edge.near(.5f,.5f))
        assertEquals('ф', key.letter(.06f,.5f,-.21f,.48f))
        assertEquals('в', key.letter(.92f,.5f,1.21f,.51f))
        assertNull(key.letter(.5f,.5f,1.21f,.5f))
        assertNull(key.letter(.97f,.5f,1.04f,.5f))
        assertNull(key.letter(.97f,.5f,1.65f,.5f))
        assertNull(key.letter(.97f,.5f,1.15f,.91f))
        assertFalse(keys.rows[0].first().near(.04f,.5f))
        assertFalse(keys.rows[2].last().near(.97f,.5f))
    }

    @Test fun adjacentLettersCanRescueServiceKeyTapsInEveryLanguage() {
        for (language in Language.entries) for (split in listOf(false,true)) {
            val layout = LetterLayout(language,language.rows.map { it.reversed() })
            val keys = TouchEdges(layout,split)
            val row = layout.rows.last()
            assertEquals(row.first(),keys.shift.letter(.94f,.45f,1.16f,.55f))
            assertEquals(row.last(),keys.delete.letter(.04f,.5f,-.15f,.62f))
            assertNull(keys.delete.letter(.04f,.5f,-1.15f,.5f))
            assertNull(keys.shift.letter(.5f,.5f,1.16f,.5f))
            assertFalse(keys.delete.near(.98f,.5f))
            assertFalse(keys.shift.near(.01f,.5f))
            if (split) {
                val seam = (row.length+1)/2
                assertFalse(keys.rows.last()[seam-1].near(.98f,.5f))
                assertFalse(keys.rows.last()[seam].near(.02f,.5f))
                assertEquals(row[seam-1],keys.space.letter(.75f,.04f,.75f,-.2f))
                assertEquals(row[seam],keys.rightSpace!!.letter(.2f,.05f,.2f,-.15f))
            } else {
                assertNull(keys.rightSpace)
                val center = (row.length/2 + .5f + layout.side)/(row.length + 2f*layout.side)
                val x = (center*10.7f-3.6f)/4.5f
                assertEquals(row[row.length/2],keys.space.letter(x,.06f,x,-.15f))
                if (row.length % 2 == 0) {
                    val seam = (.5f*10.7f-3.6f)/4.5f
                    assertNull(keys.space.letter(seam,.06f,seam,-.15f))
                }
            }
        }
    }

    @Test fun spaceDoesNotTurnHorizontalOrLongGesturesIntoLetters() {
        val bar = TouchEdges(LetterLayout(Language.RU),false).space
        assertNull(bar.letter(.4f,.5f,.4f,-.15f))
        assertNull(bar.letter(.4f,.05f,.4f,.05f))
        assertNull(bar.letter(.4f,.05f,.65f,-.15f))
        assertNull(bar.letter(.4f,.05f,.4f,-.5f))
        assertEquals('и',bar.letter(.4f,.08f,.39f,-.15f))
    }

    @Test fun eachGestureUsesItsOwnThreshold() {
        assertEquals(SWITCH_LANGUAGE,spaceTarget(42f,65L,true,false,true,true,38f,13f))
        assertEquals(3,spaceTarget(42f,65L,true,false,true,true,65f,13f))
        assertEquals(2,spaceTarget(42f,65L,true,false,true,true,65f,20f))
        assertTrue(isUpGesture(6f,-22f,20f))
        assertFalse(isUpGesture(6f,-22f,26f))
    }
}
