package dev.neki

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.roundToInt

class PanelMotionTest {
    @Test fun editFitsFourRowsWithIndependentlyRoundedHeaders() {
        for (density in listOf(1f,2.625f,2.75f,3f)) {
            fun px(dp: Int) = (dp*density).roundToInt()
            for (area in listOf(192,232)) {
                val gap = px(if (area < 220) 2 else 3)
                val row = editRowPixels(px(area),false,px(17),gap,px(32),px(55))
                assertTrue(row >= px(32))
                assertTrue(3*px(17) + 6*gap + 4*row <= px(area))
            }
        }
    }

    @Test fun shortFloatingViewportScrollsInsteadOfCrushingActions() {
        assertEquals(32,editRowPixels(146,false,22,2,32,55))
        assertEquals(51,editRowPixels(152,true,22,2,32,55))
    }
}
