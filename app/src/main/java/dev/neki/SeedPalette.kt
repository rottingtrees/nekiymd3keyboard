package dev.neki

import com.materialkolor.palettes.CorePalette

// Keep the original Material 3 tones so imported Neki themes retain their colours.
internal class SeedPalette(seed: Int, dark: Boolean) {
    private val core = CorePalette.of(seed)
    private val main = if (dark) 80 else 40
    private val ink = if (dark) 20 else 100
    private val container = if (dark) 30 else 90
    private val onContainer = if (dark) 90 else 10

    val primary = core.a1.tone(main)
    val onPrimary = core.a1.tone(ink)
    val primaryContainer = core.a1.tone(container)
    val onPrimaryContainer = core.a1.tone(onContainer)
    val secondary = core.a2.tone(main)
    val onSecondary = core.a2.tone(ink)
    val secondaryContainer = core.a2.tone(container)
    val onSecondaryContainer = core.a2.tone(onContainer)
    val tertiary = core.a3.tone(main)
    val onTertiary = core.a3.tone(ink)
    val tertiaryContainer = core.a3.tone(container)
    val onTertiaryContainer = core.a3.tone(onContainer)
    val error = core.error.tone(main)
    val onError = core.error.tone(ink)
    val errorContainer = core.error.tone(container)
    val onErrorContainer = core.error.tone(if (dark) 80 else 10)
    val background = core.n1.tone(if (dark) 10 else 99)
    val onBackground = core.n1.tone(onContainer)
    val surface = background
    val onSurface = onBackground
    val surfaceVariant = core.n2.tone(container)
    val onSurfaceVariant = core.n2.tone(if (dark) 80 else 30)
    val outline = core.n2.tone(if (dark) 60 else 50)
    val outlineVariant = core.n2.tone(if (dark) 30 else 80)
    val inversePrimary = core.a1.tone(if (dark) 40 else 80)
    val inverseSurface = core.n1.tone(if (dark) 90 else 20)
    val inverseOnSurface = core.n1.tone(if (dark) 20 else 95)
    val scrim = core.n1.tone(0)
    val surfaceDim = core.n1.tone(if (dark) 6 else 87)
    val surfaceBright = core.n1.tone(if (dark) 24 else 98)
    val surfaceContainerLowest = core.n1.tone(if (dark) 4 else 100)
    val surfaceContainerLow = core.n1.tone(if (dark) 10 else 96)
    val surfaceContainer = core.n1.tone(if (dark) 14 else 94)
    val surfaceContainerHigh = core.n1.tone(if (dark) 18 else 92)
    val surfaceContainerHighest = core.n1.tone(if (dark) 22 else 90)
}
