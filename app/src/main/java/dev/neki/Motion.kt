package dev.neki

import androidx.compose.animation.*
import androidx.datastore.preferences.core.Preferences
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.geometry.CornerRadius
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.*

// Spatial springs may settle past the target. Opacity and colour never overshoot.
// Compose's animation clock also applies Android's animator duration scale.
internal fun <T> spatial(ms: Int, fast: Boolean = false): FiniteAnimationSpec<T> =
    if (ms == 0) snap() else spring(if (fast) .78f else .86f,
        (if (fast) 1500f else 480f) * (160f/ms) * (160f/ms))

// A lazy grid can emit Press and Release together after its scroll timeout.
// A sampled Boolean loses that pulse. Drive the paint from the actual events,
// keeping click dispatch, accessibility bounds and pointer ownership unchanged.
@Composable
internal fun Modifier.respond(source: MutableInteractionSource,depth: Float = .065f,
                              accent: Color = Color.Unspecified): Modifier {
    val ms = LocalUiMotion.current
    if (ms == 0) return this
    val amount = remember(source) { Animatable(0f) }
    LaunchedEffect(source,ms) {
        source.interactions.collectLatest { event ->
            when (event) {
                is PressInteraction.Press -> {
                    amount.snapTo(.68f)
                    amount.animateTo(1f,spatial(ms,true))
                }
                is PressInteraction.Release -> {
                    amount.snapTo(1f)
                    amount.animateTo(.92f,tween((ms/3).coerceIn(46,86)))
                    amount.animateTo(0f,spatial(ms))
                }
                is PressInteraction.Cancel -> amount.animateTo(0f,spatial(ms,true))
            }
        }
    }
    return drawWithContent {
        val t = amount.value
        if (t == 0f) drawContent() else scale(1f - depth*t) {
            this@drawWithContent.drawContent()
            if (accent != Color.Unspecified) {
                drawRoundRect(accent,cornerRadius = CornerRadius(12.dp.toPx()),alpha = .25f*t.coerceIn(0f,1f))
            }
        }
    }
}

// Set the initial displacement during composition, before the first draw.
// Motion is confined to the drawing pass, including the return trip. No second
// copy of the editor or IME is kept alive, and the tap targets don't travel.
@Composable
internal fun Modifier.arrive(route: Any?, distance: Dp = 12.dp, zoom: Boolean = false,
                             horizontal: Boolean = false,initial: Boolean = true): Modifier {
    val ms = LocalUiMotion.current
    if (ms == 0) return this
    val mounted = remember { mutableStateOf(false) }
    val progress = remember(route) { Animatable(if (initial || mounted.value) 0f else 1f) }
    LaunchedEffect(progress,ms) {
        mounted.value = true
        if (progress.value != 1f) progress.animateTo(1f,spatial(ms))
    }
    return graphicsLayer {
        alpha = .55f + .45f*progress.value.coerceIn(0f,1f)
    }.drawWithContent {
        val remaining = 1f - progress.value
        if (remaining == 0f) drawContent() else {
            val offset = distance.toPx()*remaining
            translate(if (horizontal) offset else 0f,if (horizontal) 0f else offset) {
                scale(if (zoom) 1f - .065f*remaining else 1f) { this@drawWithContent.drawContent() }
            }
        }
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
internal val LocalPaletteMotion = staticCompositionLocalOf { 0 }
internal val LocalTargetScheme = compositionLocalOf<ColorScheme?> { null }

@Composable
internal fun KeyColors.motionColors(): KeyColors {
    if (LocalPaletteMotion.current == 0) return this
    return KeyColors(paletteColor(board),paletteColor(key),paletteColor(ink),paletteColor(hint),paletteColor(action),
        paletteColor(symbol),paletteColor(space),paletteColor(enter),paletteColor(active),paletteColor(edge))
}

@Composable
internal fun ColorScheme.motionColors(): ColorScheme {
    if (LocalPaletteMotion.current == 0) return this
    return copy(
        primary = paletteColor(primary),
        onPrimary = paletteColor(onPrimary),
        primaryContainer = paletteColor(primaryContainer),
        onPrimaryContainer = paletteColor(onPrimaryContainer),
        secondary = paletteColor(secondary),
        onSecondary = paletteColor(onSecondary),
        secondaryContainer = paletteColor(secondaryContainer),
        onSecondaryContainer = paletteColor(onSecondaryContainer),
        tertiary = paletteColor(tertiary),
        onTertiary = paletteColor(onTertiary),
        tertiaryContainer = paletteColor(tertiaryContainer),
        onTertiaryContainer = paletteColor(onTertiaryContainer),
        background = paletteColor(background),
        onBackground = paletteColor(onBackground),
        surface = paletteColor(surface),
        onSurface = paletteColor(onSurface),
        surfaceVariant = paletteColor(surfaceVariant),
        onSurfaceVariant = paletteColor(onSurfaceVariant),
        surfaceContainerLowest = paletteColor(surfaceContainerLowest),
        surfaceContainerLow = paletteColor(surfaceContainerLow),
        surfaceContainer = paletteColor(surfaceContainer),
        surfaceContainerHigh = paletteColor(surfaceContainerHigh),
        surfaceContainerHighest = paletteColor(surfaceContainerHighest),
        surfaceTint = paletteColor(surfaceTint),
        surfaceDim = paletteColor(surfaceDim),
        surfaceBright = paletteColor(surfaceBright),
        error = paletteColor(error),
        errorContainer = paletteColor(errorContainer),
        onError = paletteColor(onError),
        onErrorContainer = paletteColor(onErrorContainer),
        outline = paletteColor(outline),
        outlineVariant = paletteColor(outlineVariant))
}

@Composable
private fun paletteColor(color: Color) =
    animateColorAsState(color,tween(LocalPaletteMotion.current),label = "palette").value

// Only outgoing appearance data is retained. The same clock blends the
// background and key faces. No bitmap of an editor or second input tree.
internal class KeyTransition(val look: Preferences,val previous: KeyStyle,val target: KeyColors,
                             val fraction: State<Float>)
internal val LocalKeyTransition = compositionLocalOf<KeyTransition?> { null }

@Composable
internal fun keyTransition(p: Preferences,style: KeyStyle): KeyTransition? {
    val ms = LocalPaletteMotion.current
    if (ms == 0) return null
    val look = remember(p) { ThemeFiles.snapshot(p) }
    var settled by remember { mutableStateOf(look) }
    var previous by remember { mutableStateOf(style) }
    if (settled == look && previous.colors == style.colors) return null
    val progress = remember(look,style.colors) { Animatable(0f) }
    LaunchedEffect(progress) {
        progress.animateTo(1f,tween(ms))
        settled = look
        previous = style
    }
    return remember(progress) { KeyTransition(settled,previous,style.colors,progress.asState()) }
}
