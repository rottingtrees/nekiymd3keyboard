package dev.neki

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.*
import kotlin.math.roundToInt

internal fun finishBrush(id: Int, accent: Color, size: Size): Brush? = when (id) {
    1 -> Brush.verticalGradient(0f to Color.White.copy(alpha=.30f),
        .46f to Color.White.copy(alpha=.06f),.48f to Color.Transparent,1f to Color.Black.copy(alpha=.12f))
    2 -> Brush.radialGradient(listOf(Color.Transparent,accent.copy(alpha=.34f)),radius = size.minDimension*.73f)
    3 -> Brush.linearGradient(listOf(Color(0x33000000),Color(0x66ffffff),Color(0x18000000),
        Color(0x44ffffff),Color(0x29000000)))
    4 -> Brush.linearGradient(listOf(Color(0x66ff99cc),Color(0x55fff0ad),Color(0x667fffe2),Color(0x669994ff)))
    5 -> Brush.verticalGradient(0f to Color(0x66ffffff),.22f to Color.Transparent,
        .77f to Color.Transparent,1f to Color(0x50000000))
    6 -> Brush.linearGradient(0f to Color.Transparent,.32f to Color(0x1c000000),
        .48f to Color(0x60ffffff),.68f to Color.Transparent,1f to Color(0x22000000),
        start = androidx.compose.ui.geometry.Offset(0f,size.height),
        end = androidx.compose.ui.geometry.Offset(size.width,0f))
    else -> null
}

internal class KeyStyle(p: Preferences, val colors: KeyColors, val face: FontFamily, val small: FontFamily) {
    val form = p[shapeKey] ?: 0
    val gap = (p[spacing] ?: 3) / 2f
    private val calibration = (p[touchOffset] ?: 1).coerceIn(-2,2)
    val pads = PaddingValues(start = gap.dp, end = gap.dp,
        top = (gap + .5f - calibration).coerceAtLeast(0f).dp,
        bottom = (gap + .5f + calibration).coerceAtLeast(0f).dp)
    val compactGap = minOf(gap,1f)
    val compactPads = PaddingValues(horizontal = gap.dp,vertical = compactGap.dp)
    val size = (p[keyFont] ?: 21).toFloat()
    val smallSize = (p[hintSize] ?: 9).toFloat()
    val transform = if (p[slanted] == true) TextGeometricTransform(skewX = -.18f) else null
    private val rounding = (p[radius] ?: 34).coerceIn(0,50)
    val normal = when (p[shapeKey]) { 1 -> 0; 2 -> 50; else -> rounding }
    private val commonAction = actionKeyOutline(p[actionShapeKey] ?: 0)
    private val actions = actionGestures.mapIndexed { i,name ->
        val form = p[overrides[i]]
        name to if (form == null) commonAction else actionKeyOutline(form)
    }.toMap()
    fun actionOutline(gesture: String) = actions.getOrDefault(gesture,commonAction)
    val finishStrength = (p[finishOpacity] ?: 100) / 100f
    val finish = if (form == 3) 0 else p[finishKey] ?: 0
    val wave = if (p[waveKey] == true && p[animations] != false &&
        android.animation.ValueAnimator.areAnimatorsEnabled()) KeyWave(p.profile() == Profile.SAVER) else null
    val outline = if (form >= 4) keyOutline(form,normal,p) else null
    val offsetX = (p[labelX] ?: 0).dp
    val offsetY = (p[labelY] ?: 0).dp
    val tinyX = (p[hintX] ?: 0).dp
    val tinyY = (p[hintY] ?: 0).dp
    val edge = (p[edgeWidth] ?: 1).dp
    val shadow = (p[keyShadow] ?: 0).dp
    val function = p[actionRadius] ?: when (p[shapeKey]) {
        1,2 -> normal
        else -> (rounding * 1.65f).roundToInt().coerceAtMost(50)
    }
    val transparent = p[shapeKey] == 3
    val border = p.enabled(1) && !transparent
    val opacity = if (transparent) 0f else (p[keyOpacity] ?: 100) / 100f
    val specialOpacity = if (transparent) 0f else p[actionOpacity]?.div(100f) ?: opacity
    val glow = p[pressLight] != false
    val depth = if (!p.animateKeys) 0f else (p[pressDepth] ?: 5) / 100f
    private val speed = p[pressSpeed] ?: 55
    val instant = speed == 100
    val press = androidx.compose.animation.core.tween<Float>(p[pressTime] ?: 48)
    val release = spring<Float>(dampingRatio = 1f - (p[bounce] ?: 45) * .008f,
        stiffness = 240f + speed * 16f, visibilityThreshold = .0025f)
}

// One clock per board. Only nearby graphics layers subscribe to its progress.
internal class KeyWave(private val saver: Boolean) {
    private var origin by mutableStateOf(androidx.compose.ui.geometry.Offset.Unspecified)
    private var progress by mutableFloatStateOf(1f)
    private var job: Job? = null
    private var generation = 0

    fun start(scope: CoroutineScope, at: androidx.compose.ui.geometry.Offset) {
        val id = ++generation
        job?.cancel()
        origin = at
        progress = 0f
        job = scope.launch {
            try {
                animate(0f,1f,animationSpec = androidx.compose.animation.core.tween(
                    if (saver) 160 else 240,easing = androidx.compose.animation.core.LinearEasing)) { t,_ -> progress = t }
            } finally {
                if (generation == id) progress = 1f
            }
        }
    }

    fun scaleAt(center: androidx.compose.ui.geometry.Offset, density: Float): Float {
        if (origin == androidx.compose.ui.geometry.Offset.Unspecified) return 1f
        val dist = (center-origin).getDistance()/density
        val reach = if (saver) 70f else 110f
        if (dist < 1f || dist > reach) return 1f
        val phase = progress * 2f - dist/reach
        return if (phase in 0f..1f) 1f - .24f * phase * (1f-phase) else 1f
    }
}

internal val LocalKeyStyle = staticCompositionLocalOf<KeyStyle> { error("Missing key style") }

// The spring can overshoot. Keep the resting outline cached during that
// part of the bounce while the graphics layer continues to scale.
internal class KeyPress(private val scope: CoroutineScope, private val style: KeyStyle) {
    var center = androidx.compose.ui.geometry.Offset.Zero
    var pressed by mutableStateOf(false)
        private set
    var scale by mutableFloatStateOf(1f)
        private set
    var shapeProgress by mutableFloatStateOf(0f)
        private set
    private var job: Job? = null

    private fun updateScale(position: Float) {
        scale = position
        shapeProgress = ((1f - position) / style.depth).coerceIn(0f,1f)
    }

    fun set(value: Boolean) {
        if (value == pressed) return
        pressed = value
        if (value) style.wave?.start(scope,center)
        if (style.depth == 0f) return
        job?.cancel()
        val target = if (value) 1f - style.depth else 1f
        if (style.instant) {
            updateScale(target)
            return
        }
        if (value) updateScale(minOf(scale,1f - style.depth * .55f))
        val spec = if (value) style.press else style.release
        job = scope.launch {
            animate(scale,target,animationSpec = spec) { position,_ -> updateScale(position) }
        }
    }
}

@Composable
internal fun KeyFace(label: String, alternatives: String, size: Dp, special: Boolean,
                     gesture: String, touch: KeyPress) {
    val change = LocalKeyTransition.current
    if (change != null) {
        PaintKey(label,alternatives,size,special,gesture,touch,change.previous,
            Modifier.clearAndSetSemantics { }.graphicsLayer { alpha = 1f - change.fraction.value })
    }
    PaintKey(label,alternatives,size,special,gesture,touch,LocalKeyStyle.current,
        if (change == null) Modifier else Modifier.graphicsLayer { alpha = change.fraction.value })
}

@Composable
private fun PaintKey(label: String,alternatives: String,size: Dp,special: Boolean,gesture: String,
                     touch: KeyPress,style: KeyStyle,modifier: Modifier) {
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
    val rounding = if (special) style.function else style.normal
    val fontScale = LocalDensity.current.fontScale
    val compact = size.value <= 39f && androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val usable = size.value - if (compact) style.compactGap * 2 else style.gap * 2 + 1f
    // Reserve the same baseline for every letter, including those without a hint.
    val hintBand = !special && usable >= 37f && (alternatives.isNotEmpty() || label.firstOrNull()?.isLetter() == true)
    val smallSize = minOf(style.smallSize,usable * .23f)
    val band = if (hintBand) smallSize + 3f else 0f
    val letterSize = minOf(style.size, ((usable - band - 3f) / (1.16f * fontScale)).coerceAtLeast(12f))
    Box(modifier.fillMaxSize().padding(if (compact) style.compactPads else style.pads)
        .then(if (style.depth > 0f || style.glow || style.wave != null) Modifier.graphicsLayer {
            val waveScale = style.wave?.scaleAt(touch.center,density) ?: 1f
            scaleX = touch.scale * waveScale
            scaleY = scaleX
        } else Modifier)
        .drawWithCache {
            val custom = (if (special) style.actionOutline(gesture) else style.outline)
                ?.createOutline(this.size,layoutDirection,this)
            val resting = this.size.minDimension * rounding / 100f
            val delta = if (resting == 0f) this.size.minDimension * .18f else -resting * .55f
            val idle = faceColor.copy(alpha = if (special) style.specialOpacity else style.opacity)
            val flash = lerp(idle,c.active,if (style.transparent) .44f else .36f)
            val stroke = Stroke(style.edge.toPx())
            val drop = style.shadow.toPx()
            val strength = idle.alpha * style.finishStrength
            val sheen = if (strength == 0f) null else finishBrush(style.finish,c.enter,this.size)
            val shade = Color.Black.copy(alpha = .18f * idle.alpha)
            onDrawBehind {
                if (custom != null) {
                    if (drop > 0 && idle.alpha > 0) translate(top = drop) { drawOutline(custom,shade) }
                    drawOutline(custom,if (style.glow && touch.pressed) flash else idle)
                    if (sheen != null) drawOutline(custom,sheen,alpha = strength)
                    if (style.border) drawOutline(custom,c.edge,style = stroke)
                    return@onDrawBehind
                }
                val corner = CornerRadius(resting + delta * touch.shapeProgress)
                if (drop > 0 && idle.alpha > 0) translate(top = drop) { drawRoundRect(shade,cornerRadius = corner) }
                drawRoundRect(if (style.glow && touch.pressed) flash else idle,cornerRadius = corner)
                if (sheen != null) drawRoundRect(sheen,cornerRadius = corner,alpha = strength)
                if (style.border) drawRoundRect(c.edge,cornerRadius = corner,style = stroke)
            }
        }, contentAlignment = Alignment.Center) {
        KeyLabel(label,tint,if (special) (usable*.51f).coerceIn(12f,22f).sp else letterSize.sp,style.face,style.transform,
            if (special) Modifier else Modifier.offset(style.offsetX,(band * .38f).dp + style.offsetY))
        if (hintBand && alternatives.isNotEmpty()) {
            // A hint is an alternative action on the key, not a separate tap target.
            Text(alternatives.first().toString(),Modifier.align(Alignment.TopCenter).padding(top = 2.dp)
                .offset(style.tinyX,style.tinyY).clearAndSetSemantics { },
                fontFamily = style.small, fontSize = (smallSize / fontScale).sp,
                lineHeight = ((smallSize + 1f) / fontScale).sp, color = c.hint, maxLines = 1)
        }
    }
}

internal fun gradientBrush(base: Color, end: Color, degrees: Int?): Brush {
    if (degrees == null) return Brush.linearGradient(listOf(base,end))
    return object : ShaderBrush() {
        override fun createShader(size: Size): Shader {
            val (dx,dy) = gradientVector(size.width,size.height,degrees)
            val cx = size.width / 2
            val cy = size.height / 2
            return android.graphics.LinearGradient(cx-dx,cy-dy,cx+dx,cy+dy,
                base.toArgb(),end.toArgb(),android.graphics.Shader.TileMode.CLAMP)
        }
    }
}

@Composable
fun BoardBackground(p: Preferences, modifier: Modifier = Modifier, animate: Boolean = true,
                    paused: State<Boolean>? = null, content: @Composable () -> Unit) {
    val change = LocalKeyTransition.current
    Box(modifier) {
        BackgroundPaint(p,change?.target ?: LocalKeyColors.current,Modifier.matchParentSize(),animate,paused)
        if (change != null) {
            BackgroundPaint(change.look,change.previous.colors,
                Modifier.matchParentSize().graphicsLayer { alpha = 1f - change.fraction.value },false,null)
        }
        content()
    }
}

@Composable
private fun BackgroundPaint(p: Preferences,c: KeyColors,modifier: Modifier,animate: Boolean,paused: State<Boolean>?) {
    val opacity = (p[boardOpacity] ?: 100) / 100f
    val id = p[picture]
    val ctx = LocalContext.current.applicationContext
    val mix = (p[gradientMix] ?: 0)/100f
    val end = p[gradientEnd]?.let { Color(it) } ?: c.action
    val base = c.board.copy(alpha = opacity)
    val angle = p[gradientAngle]
    val brush = remember(base,end,mix,angle) {
        if (mix == 0f) SolidColor(base)
        else gradientBrush(base,lerp(base,end.copy(alpha = opacity),mix),angle)
    }
    Box(modifier.background(brush)) {
        if (id != null) key(id) {
            val bitmap by rememberLoaded(Pictures.cached(id)) {
                Pictures.cached(id) ?: withContext(Dispatchers.IO) { Pictures.load(ctx,id) }
            }
            bitmap?.let { image ->
                val amount = p[photoBlur] ?: 0
                val modern = android.os.Build.VERSION.SDK_INT >= 31
                val preview = if (amount == 0 || modern) image else rememberLoaded<android.graphics.Bitmap?>(null,image,amount) {
                    withContext(Dispatchers.Default) {
                        val scale = (image.width.coerceAtLeast(image.height) / (1500f / amount)).coerceAtLeast(1f)
                        android.graphics.Bitmap.createScaledBitmap(image,(image.width/scale).roundToInt().coerceAtLeast(1),
                            (image.height/scale).roundToInt().coerceAtLeast(1),true)
                    }
                }.value
                if (preview != null) Image(remember(preview) { preview.asImageBitmap() }, null, Modifier.matchParentSize()
                    .then(if (modern && amount > 0) Modifier.blur(amount.dp,BlurredEdgeTreatment.Rectangle) else Modifier),
                    contentScale = ContentScale.Crop, alpha = opacity)
                if (mix > 0) Box(Modifier.matchParentSize().background(brush,alpha = mix))
                Box(Modifier.matchParentSize().background(c.board.copy(alpha = (p[pictureShade] ?: 42) / 100f * opacity)))
            }
        }
        if (animate && p[animations] != false && (p[backgroundMotion] ?: 0) != 0) {
            MovingBackground(p,opacity,Modifier.matchParentSize(),paused)
        }
    }
}
