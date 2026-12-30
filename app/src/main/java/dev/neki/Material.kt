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
    val id = p[interfaceFace] ?: "system"
    val face = when (id) {
        FOLLOW_KEYS -> rememberFace(p[mainFace] ?: "system",p[letterWeight] ?: 500)
        "system" -> androidx.compose.ui.text.font.FontFamily.Default
        else -> rememberFace(id,400)
    }
    val base = MaterialTheme.typography
    val scale = (p[interfaceSize] ?: 18).coerceIn(14,24)/18f
    val typography = remember(base,face,scale) {
        fun ui(style: androidx.compose.ui.text.TextStyle) = style.copy(fontFamily = face,
            fontSize = style.fontSize * scale,lineHeight = style.lineHeight * scale)
        base.copy(bodyLarge = ui(base.bodyLarge),bodyMedium = ui(base.bodyMedium),bodySmall = ui(base.bodySmall),
            labelLarge = ui(base.labelLarge),labelMedium = ui(base.labelMedium),labelSmall = ui(base.labelSmall),
            titleLarge = ui(base.titleLarge),titleMedium = ui(base.titleMedium),titleSmall = ui(base.titleSmall))
    }
    MaterialTheme(colorScheme = nekiScheme(p),typography = typography,content = content)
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
