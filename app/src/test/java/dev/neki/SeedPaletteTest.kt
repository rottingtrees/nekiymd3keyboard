package dev.neki

import org.junit.Assert.*
import org.junit.Test

class SeedPaletteTest {
    @Test fun savedLightAndDarkThemesRetainOriginalTones() {
        val seed = 0xff6556ba.toInt()
        for ((dark,expected) in listOf(
            false to listOf(0xff5e4fb3,0xff5f5c71,0xff7c5264,0xfffffbff),
            true to listOf(0xffc9bfff,0xffc9c3dc,0xffedb8cd,0xff1c1b1f)
        )) {
            val p = SeedPalette(seed,dark)
            assertEquals(expected.map { it.toInt() },listOf(p.primary,p.secondary,p.tertiary,p.background))
            assertEquals(p.primary,SeedPalette(seed,!dark).inversePrimary)
        }
    }

    @Test fun neutralSeedsStillProduceReadableSurfaces() {
        for (color in listOf(0xff000000,0xff888888,0xffffffff)) {
            for (dark in listOf(false,true)) {
                val p = SeedPalette(color.toInt(),dark)
                assertNotEquals(p.primary,p.onPrimary)
                assertNotEquals(p.surface,p.onSurface)
                assertNotEquals(p.surfaceDim,p.surfaceBright)
                assertNotEquals(p.surfaceContainerLow,p.surfaceContainerLowest)
            }
        }
    }
}
