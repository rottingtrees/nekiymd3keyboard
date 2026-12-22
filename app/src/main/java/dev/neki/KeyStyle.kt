package dev.neki

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.*
import kotlin.math.roundToInt

internal class KeyStyle(p: Preferences, val colors: KeyColors, val face: FontFamily, val small: FontFamily) {
    val gap = (p[spacing] ?: 3) / 2f
    private val calibration = (p[touchOffset] ?: 1).coerceIn(-2,2)
    val pads = PaddingValues(start = gap.dp, end = gap.dp,
        top = (gap + .5f - calibration).coerceAtLeast(0f).dp,
        bottom = (gap + .5f + calibration).coerceAtLeast(0f).dp)
    val size = (p[keyFont] ?: 21).toFloat()
    val smallSize = (p[hintSize] ?: 9).toFloat()
    val transform = if (p[slanted] == true) TextGeometricTransform(skewX = -.18f) else null
    private val rounding = (p[radius] ?: 28).coerceIn(0,50)
    val normal = RoundedCornerShape(when (p[shapeKey]) { 1 -> 0; 2 -> 50; else -> rounding })
    val function = when (p[shapeKey]) {
        1,2 -> normal
        else -> RoundedCornerShape((rounding * 1.65f).roundToInt().coerceAtMost(50))
    }
    val transparent = p[shapeKey] == 3
    val border = p.enabled(1) && !transparent
    val opacity = if (transparent) 0f else (p[keyOpacity] ?: 100) / 100f
    val glow = p[pressLight] != false
    private val profile = p.profile()
    val depth = if (profile == Profile.SAVER || p[motion] == false) 0f else (p[pressDepth] ?: 5) / 100f
    private val speed = p[pressSpeed] ?: 55
    val instant = speed == 100 || profile == Profile.FAST
    val release = spring<Float>(dampingRatio = 1f - (p[bounce] ?: 45) * .008f,
        stiffness = 240f + speed * 16f, visibilityThreshold = .001f)
}

internal val LocalKeyStyle = staticCompositionLocalOf<KeyStyle> { error("Missing key style") }

// Only a key returning to rest needs an animation coroutine. Both state
// variables are consumed during drawing, outside layout and composition.
internal class KeyPress(private val scope: CoroutineScope, private val style: KeyStyle) {
    var pressed by mutableStateOf(false)
        private set
    var scale by mutableFloatStateOf(1f)
        private set
    private var job: Job? = null

    fun finishReturn() {
        if (pressed) return
        job?.cancel()
        job = null
        scale = 1f
    }

    fun set(value: Boolean) {
        if (value == pressed) return
        pressed = value
        if (style.depth == 0f) return
        job?.cancel()
        if (value || style.instant) {
            scale = if (value) 1f - style.depth else 1f
        } else {
            job = scope.launch {
                animate(scale,1f,animationSpec = style.release) { position,_ -> scale = position }
            }
        }
    }
}

@Composable
internal fun KeyFace(label: String, alternatives: String, size: Dp, special: Boolean,
                     gesture: String, touch: KeyPress) {
    val style = LocalKeyStyle.current
    val c = style.colors
    val accent = gesture == "enter" || label == "⬆" || label == "⇪"
    val faceColor = when {
        accent -> c.enter
        gesture == "space" -> c.space
        special -> c.action
        else -> c.key
    }
    val tint = when {
        !special -> c.ink
        style.transparent -> if (accent) c.enter else c.symbol
        accent || (gesture == "space" && c.action != c.space) -> faceColor.ink()
        else -> c.symbol
    }
    val shape = if (special) style.function else style.normal
    val fontScale = LocalDensity.current.fontScale
    val usable = size.value - style.gap * 2 - 1f
    // Reserve the same baseline for every letter, including those without a hint.
    val hintBand = !special && usable >= 37f
    val smallSize = minOf(style.smallSize,usable * .23f)
    val band = if (hintBand) smallSize + 3f else 0f
    val letterSize = minOf(style.size, ((usable - band - 3f) / (1.16f * fontScale)).coerceAtLeast(12f))
    Box(Modifier.fillMaxSize().padding(style.pads)
        .then(if (style.depth > 0f || style.glow) Modifier.graphicsLayer {
            scaleX = touch.scale
            scaleY = touch.scale
        } else Modifier)
        .drawWithCache {
            val outline = shape.createOutline(this.size, layoutDirection, this)
            val idle = faceColor.copy(alpha = style.opacity)
            val flash = lerp(idle,c.active,if (style.transparent) .44f else .36f)
            val stroke = Stroke(.9.dp.toPx())
            onDrawBehind {
                drawOutline(outline,if (style.glow && touch.pressed) flash else idle)
                if (style.border) drawOutline(outline,c.edge,style = stroke)
            }
        }, contentAlignment = Alignment.Center) {
        Box(Modifier.offset(y = (band * .3f).dp)) {
            KeyLabel(label,tint,if (special) 19.sp else letterSize.sp,style.face,style.transform)
        }
        if (hintBand && alternatives.isNotEmpty()) {
            Text(alternatives.first().toString(),Modifier.align(Alignment.TopCenter).padding(top = 3.dp),
                fontFamily = style.small, fontSize = (smallSize / fontScale).sp,
                lineHeight = ((smallSize + 1f) / fontScale).sp, color = c.hint, maxLines = 1)
        }
    }
}

@Composable
fun BoardBackground(p: Preferences, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val c = LocalKeyColors.current
    val opacity = (p[boardOpacity] ?: 100) / 100f
    val id = p[picture]
    val ctx = LocalContext.current.applicationContext
    Box(modifier.background(c.board.copy(alpha = opacity))) {
        if (id != null) key(id) {
            val bitmap by produceState(Pictures.cached(id)) {
                if (value == null) value = withContext(Dispatchers.IO) { Pictures.load(ctx,id) }
            }
            bitmap?.let { image ->
                Image(remember(image) { image.asImageBitmap() }, null, Modifier.matchParentSize(),
                    contentScale = ContentScale.Crop, alpha = opacity)
                Box(Modifier.matchParentSize().background(c.board.copy(alpha = (p[pictureShade] ?: 42) / 100f * opacity)))
            }
        }
        content()
    }
}
