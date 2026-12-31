package dev.neki

import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.datastore.preferences.core.Preferences

// Previews nest NekiTheme. Derive from a stable baseline, never from a scaled parent.
private val base = Typography()
private val uiShapes = Shapes(extraSmall = RoundedCornerShape(6.dp),small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),large = RoundedCornerShape(18.dp),extraLarge = RoundedCornerShape(28.dp))

@Composable
fun NekiTheme(p: Preferences, content: @Composable () -> Unit) {
    val id = p[interfaceFace] ?: "system"
    val face = when (id) {
        FOLLOW_KEYS -> rememberFace(p[mainFace] ?: "system",p[letterWeight] ?: 500)
        "system" -> androidx.compose.ui.text.font.FontFamily.Default
        else -> rememberFace(id,400)
    }
    val scale = (p[interfaceSize] ?: 18).coerceIn(14,24)/18f
    val typography = remember(face,scale) {
        fun ui(style: androidx.compose.ui.text.TextStyle,size: Int,height: Int) =
            style.copy(fontFamily = face,
                platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
                    androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
                    androidx.compose.ui.text.style.LineHeightStyle.Trim.None),
                fontSize = (size*scale).sp,lineHeight = (height*scale).sp)
        base.copy(
            displayLarge = ui(base.displayLarge,57,64),displayMedium = ui(base.displayMedium,45,52),
            displaySmall = ui(base.displaySmall,36,44),headlineLarge = ui(base.headlineLarge,32,40),
            headlineMedium = ui(base.headlineMedium,28,36),headlineSmall = ui(base.headlineSmall,24,32),
            titleLarge = ui(base.titleLarge,22,28).copy(fontWeight = FontWeight.SemiBold),
            titleMedium = ui(base.titleMedium,16,22).copy(fontWeight = FontWeight.SemiBold),
            titleSmall = ui(base.titleSmall,15,20),bodyLarge = ui(base.bodyLarge,18,23),
            bodyMedium = ui(base.bodyMedium,15,20),bodySmall = ui(base.bodySmall,13,18),
            labelLarge = ui(base.labelLarge,14,19),labelMedium = ui(base.labelMedium,13,17),
            labelSmall = ui(base.labelSmall,12,16))
    }
    val target = nekiScheme(p)
    val enabled = android.animation.ValueAnimator.areAnimatorsEnabled()
    val ms = if (enabled) p.panelDuration else 0
    val palette = if (enabled && p.animateTheme) ((p[pageTime] ?: 160)*2 + 60).coerceIn(240,550) else 0
    CompositionLocalProvider(LocalUiMotion provides ms,LocalTargetScheme provides target,LocalPaletteMotion provides palette) {
        MaterialTheme(colorScheme = target.motionColors(),typography = typography,shapes = uiShapes,content = content)
    }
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
            surfaceContainer = Color(s.surfaceContainer),
            surfaceContainerHigh = Color(s.surfaceContainerHigh),
            surfaceContainerHighest = Color(s.surfaceContainerHighest)
        )
    }
    return if (p[mode] == 3) colors.copy(
        background = Color.Black, surface = Color.Black) else colors
}
