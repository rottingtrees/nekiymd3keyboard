package dev.neki

import org.junit.Assert.*
import org.junit.Test

class ColorMathTest {
    @Test fun channelsRetainOtherBytesAndClamp() {
        var rgb = 0xff123456.toInt()
        assertEquals(listOf(18,52,86),(0..2).map { rgbChannel(rgb,it) })
        rgb = withChannel(rgb,0,300)
        rgb = withChannel(rgb,1,8)
        rgb = withChannel(rgb,2,-1)
        assertEquals(0xffff0800.toInt(),rgb)
    }

    @Test fun gradientDirectionRespectsRectangularBoards() {
        fun check(angle: Int,x: Float,y: Float) {
            val (dx,dy) = gradientVector(360f,180f,angle)
            assertEquals(x,dx,.001f)
            assertEquals(y,dy,.001f)
        }
        check(0,180f,0f)
        check(45,135f,135f)
        check(90,0f,90f)
        check(180,-180f,0f)
        check(270,0f,-90f)
        check(360,180f,0f)
    }
}
