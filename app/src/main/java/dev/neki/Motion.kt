package dev.neki

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.*

// Spatial springs may settle past the target. Opacity and colour never overshoot.
// Compose's animation clock also applies Android's animator duration scale.
internal fun <T> spatial(ms: Int, fast: Boolean = false): FiniteAnimationSpec<T> =
    if (ms == 0) snap() else spring(if (fast) .78f else .86f,
        (if (fast) 1500f else 660f) * (160f/ms) * (160f/ms))

@Composable
internal fun Modifier.arrive(route: Any?, distance: Dp = 9.dp, zoom: Boolean = false): Modifier {
    val ms = LocalUiMotion.current
    if (ms == 0) return this
    val progress = remember(route) { Animatable(0f) }
    LaunchedEffect(progress) { progress.animateTo(1f,spatial(ms)) }
    return graphicsLayer {
        val rest = 1f - progress.value
        translationY = distance.toPx() * rest
        alpha = 1f - .32f * rest.coerceIn(0f,1f)
        if (zoom) { scaleX = 1f - rest*.065f; scaleY = scaleX }
    }
}

@Composable
internal fun activeShape(active: Boolean,index: Int = 0,last: Int = 0): RoundedCornerShape {
    val ms = LocalUiMotion.current
    val corner by animateDpAsState(if (active) 20.dp else 5.dp,spatial(ms,true),label = "corner")
    val outer by animateDpAsState(if (active) 20.dp else 10.dp,spatial(ms,true),label = "outer")
    val left = if (index == 0) outer else corner
    val right = if (index == last) outer else corner
    return RoundedCornerShape(left,right,right,left)
}

@Composable
internal fun PreviewSpace(visible: Boolean,content: @Composable () -> Unit) {
    val ms = LocalUiMotion.current
    if (ms == 0) {
        if (visible) Box(Modifier.clipToBounds().padding(bottom = 6.dp)) { content() }
        return
    }
    AnimatedVisibility(visible,Modifier.clipToBounds(),
        enter = expandVertically(spatial(ms),expandFrom = androidx.compose.ui.Alignment.Top) + fadeIn(tween(ms)),
        exit = shrinkVertically(spatial(ms,true),shrinkTowards = androidx.compose.ui.Alignment.Top) + fadeOut(tween(ms))) {
        Box(Modifier.padding(bottom = 6.dp)) { content() }
    }
}

// Use target roles for the keyboard, so its custom colours don't chase a second
// animation of the same Material palette.
internal val LocalPaletteMotion = staticCompositionLocalOf { true }
internal val LocalTargetScheme = compositionLocalOf<ColorScheme?> { null }

@Composable
internal fun KeyColors.motionColors(): KeyColors {
    if (!LocalPaletteMotion.current || LocalUiMotion.current == 0) return this
    return KeyColors(uiColor(board),uiColor(key),uiColor(ink),uiColor(hint),uiColor(action),
        uiColor(symbol),uiColor(space),uiColor(enter),uiColor(active),uiColor(edge))
}

@Composable
internal fun ColorScheme.motionColors(): ColorScheme {
    if (!LocalPaletteMotion.current || LocalUiMotion.current == 0) return this
    return copy(
        primary = uiColor(primary),
        onPrimary = uiColor(onPrimary),
        primaryContainer = uiColor(primaryContainer),
        onPrimaryContainer = uiColor(onPrimaryContainer),
        secondary = uiColor(secondary),
        onSecondary = uiColor(onSecondary),
        secondaryContainer = uiColor(secondaryContainer),
        onSecondaryContainer = uiColor(onSecondaryContainer),
        tertiary = uiColor(tertiary),
        onTertiary = uiColor(onTertiary),
        tertiaryContainer = uiColor(tertiaryContainer),
        onTertiaryContainer = uiColor(onTertiaryContainer),
        background = uiColor(background),
        onBackground = uiColor(onBackground),
        surface = uiColor(surface),
        onSurface = uiColor(onSurface),
        surfaceVariant = uiColor(surfaceVariant),
        onSurfaceVariant = uiColor(onSurfaceVariant),
        surfaceContainerLowest = uiColor(surfaceContainerLowest),
        surfaceContainerLow = uiColor(surfaceContainerLow),
        surfaceContainer = uiColor(surfaceContainer),
        surfaceContainerHigh = uiColor(surfaceContainerHigh),
        surfaceContainerHighest = uiColor(surfaceContainerHighest),
        outline = uiColor(outline),
        outlineVariant = uiColor(outlineVariant))
}
