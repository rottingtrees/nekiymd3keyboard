package dev.neki

import org.junit.Assert.*
import org.junit.Test

class SplitTest {
    @Test fun sameGapForEveryRowAndLanguage() {
        for (language in Language.entries) {
            val layout = LetterLayout(language)
            layout.rows.forEachIndexed { i,letters ->
                val side = if (i == 2) layout.side else 0f
                val row = SplitRow(letters.length,side)
                val width = (letters.length + 2*side)/2f
                assertEquals(width,(row.left+side)*row.leftScale,.0001f)
                assertEquals(width,(letters.length-row.left+side)*row.rightScale,.0001f)
            }
        }
    }

    @Test fun crossGapTraceMatchesRegularLayoutFromEitherSide() {
        for (language in Language.entries) {
            val layout = LetterLayout(language)
            for (gap in listOf(40f,200f,400f)) {
                val pixelUnit = 800f/11
                fun px(ch: Char): Float {
                    val c = layout.center(ch)!!
                    val i = c.y.toInt()
                    val row = SplitRow(layout.rows[i].length,if (i == 2) layout.side else 0f)
                    return row.fromLayout(c.x,gap/pixelUnit)*pixelUnit
                }
                for ((i,letters) in layout.rows.withIndex()) {
                    val row = SplitRow(letters.length,if (i == 2) layout.side else 0f)
                    for ((index,letter) in letters.withIndex()) {
                        val pitch = layout.pitch(letter)
                        val width = pitch * row.scale(index) * pixelUnit
                        val trace = SplitTrace(layout,layout.center(letter)!!,pitch,width,gap)
                        for (ch in layout.rows.joinToString("")) {
                            val local = px(ch) - px(letter) + width*.5f
                            val expected = layout.center(ch)!!
                            assertEquals("$language $letter to $ch",expected.x,trace.x(local,expected.y),.0001f)
                        }
                    }
                }
            }
        }
    }

    @Test fun deliberateUpwardMovementOnly() {
        assertFalse(isUpGesture(35f,-28f,26f))
        assertFalse(isUpGesture(1f,-25f,26f))
        assertFalse(isUpGesture(1f,50f,26f))
        assertTrue(isUpGesture(-9f,-30f,26f))
    }
}
