package dev.neki

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.datastore.preferences.core.Preferences

@Composable
fun NekiTheme(p: Preferences, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = nekiScheme(p),content = content)
}

@Composable
internal fun nekiScheme(p: Preferences): ColorScheme {
    val ctx = LocalContext.current
    val dark = when (p[mode]) {
        1 -> false
        2, 3 -> true
        else -> isSystemInDarkTheme()
    }
    val base = p[seed] ?: 0xff6556ba.toInt()
    val colors = if (Build.VERSION.SDK_INT >= 31 && p.enabled(0)) {
        val config = androidx.compose.ui.platform.LocalConfiguration.current
        remember(ctx, dark, config) {
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        }
    } else remember(base, dark) {
        val s = SeedPalette(base,dark)
        val defaults = if (dark) darkColorScheme() else lightColorScheme()
        defaults.copy(
            primary = Color(s.primary),
            onPrimary = Color(s.onPrimary),
            primaryContainer = Color(s.primaryContainer),
            onPrimaryContainer = Color(s.onPrimaryContainer),
            secondary = Color(s.secondary),
            onSecondary = Color(s.onSecondary),
            secondaryContainer = Color(s.secondaryContainer),
            onSecondaryContainer = Color(s.onSecondaryContainer),
            tertiary = Color(s.tertiary),
            onTertiary = Color(s.onTertiary),
            tertiaryContainer = Color(s.tertiaryContainer),
            onTertiaryContainer = Color(s.onTertiaryContainer),
            error = Color(s.error),
            onError = Color(s.onError),
            errorContainer = Color(s.errorContainer),
            onErrorContainer = Color(s.onErrorContainer),
            background = Color(s.background),
            onBackground = Color(s.onBackground),
            surface = Color(s.surface),
            onSurface = Color(s.onSurface),
            surfaceVariant = Color(s.surfaceVariant),
            onSurfaceVariant = Color(s.onSurfaceVariant),
            outline = Color(s.outline),
            outlineVariant = Color(s.outlineVariant),
            inversePrimary = Color(s.inversePrimary),
            inverseSurface = Color(s.inverseSurface),
            inverseOnSurface = Color(s.inverseOnSurface),
            scrim = Color(s.scrim),
            surfaceTint = Color(s.primary),
            surfaceDim = Color(s.surfaceDim),
            surfaceBright = Color(s.surfaceBright),
            surfaceContainerLow = Color(s.surfaceContainerLow),
            surfaceContainerLowest = Color(s.surfaceContainerLowest),
            surfaceContainer = Color(s.surfaceVariant),
            surfaceContainerHigh = Color(s.secondaryContainer),
            surfaceContainerHighest = Color(s.surfaceVariant)
        )
    }
    return if (p[mode] == 3) colors.copy(
        background = Color.Black, surface = Color.Black) else colors
}
