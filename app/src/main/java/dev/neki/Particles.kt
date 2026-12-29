package dev.neki

import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.*
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlin.math.*
import kotlin.random.Random

internal val particles = booleanPreferencesKey("particles")
internal val particleShape = intPreferencesKey("particleShape")
internal val particleSize = intPreferencesKey("particleSize")
internal val particleCount = intPreferencesKey("particleCount")
internal val particleMotion = intPreferencesKey("particleMotion")
internal val particleTint = intPreferencesKey("particleTint")
internal val particleAngle = intPreferencesKey("particleAngle")
internal val particlePalette = intPreferencesKey("particlePalette")
internal val particleImage = stringPreferencesKey("particleImage")

internal val particleMix = intPreferencesKey("particleMix")
internal val particleSpeed = intPreferencesKey("particleSpeed")
internal val particleSpread = intPreferencesKey("particleSpread")
internal val particleWind = intPreferencesKey("particleWind")
internal val particleFade = intPreferencesKey("particleFade")
internal val particleGravity = intPreferencesKey("particleGravity")
internal val particleSpin = intPreferencesKey("particleSpin")
internal val particleOpacity = intPreferencesKey("particleOpacity")
internal val particleNames = listOf("Звёзды","Круги","Конфетти","Кольца","Своя","Сердца",
    "Ромбы","Искры","Листья","Треугольники","Молнии","Цветы","Полумесяцы","Капли","Солнца",
    "Лапки","Бабочки","Снежинки","Ноты","Лепестки")
internal val particleMotions = listOf("Падение","Всплеск","Струя","Вихрь","Волна","Фонтан","Бумеранг")

internal fun Preferences.selectedParticles(): List<Int> {
    val mask = this[particleMix] ?: 0
    val single = this[particleShape] ?: 0
    return particleNames.indices.filter { i ->
        (i != 4 || this[particleImage] != null) &&
            (if (mask == 0) i == single else mask and (1 shl i) != 0)
    }.ifEmpty { listOf(0) }
}

private fun particlePath(shape: Int) = Path().apply {
    when (shape) {
        15 -> {
            addOval(androidx.compose.ui.geometry.Rect(-.32f,-.06f,.32f,.44f))
            for (i in 0..3) {
                val x = (i-1.5f)*.245f
                val y = if (i == 0 || i == 3) -.14f else -.32f
                addOval(androidx.compose.ui.geometry.Rect(x-.10f,y-.15f,x+.10f,y+.15f))
            }
        }
        16 -> {
            for (side in listOf(-1f,1f)) {
                moveTo(0f,0f)
                cubicTo(.48f*side,-.82f,.68f*side,-.22f,.32f*side,.08f)
                cubicTo(.58f*side,.42f,.14f*side,.65f,0f,0f)
                close()
            }
        }
        17 -> {
            for (i in 0 until 24) {
                val a = i * PI.toFloat()/12f
                val r = when (i%4) { 0 -> .5f; 2 -> .12f; else -> .28f }
                if (i == 0) moveTo(r,0f) else lineTo(r*cos(a),r*sin(a))
            }
        }
        18 -> {
            moveTo(-.04f,.32f)
            cubicTo(-.04f,.58f,-.54f,.55f,-.42f,.26f)
            cubicTo(-.38f,.15f,-.24f,.14f,-.17f,.16f)
            lineTo(-.17f,-.5f)
            cubicTo(.05f,-.32f,.48f,-.42f,.34f,.03f)
            lineTo(-.04f,-.19f)
        }
        19 -> {
            moveTo(-.32f,.44f)
            cubicTo(-.51f,-.07f,-.13f,-.69f,.15f,-.37f)
            lineTo(.21f,-.24f)
            lineTo(.35f,-.3f)
            cubicTo(.57f,-.04f,.17f,.46f,-.32f,.44f)
        }
        5 -> {
            moveTo(0f,.48f)
            cubicTo(-1f,-.2f,-.38f,-.74f,0f,-.28f)
            cubicTo(.38f,-.74f,1f,-.2f,0f,.48f)
        }
        6 -> { moveTo(0f,-.5f); lineTo(.36f,0f); lineTo(0f,.5f); lineTo(-.36f,0f) }
        8 -> {
            moveTo(-.4f,.4f)
            cubicTo(-.42f,-.3f,-.25f,-.4f,.4f,-.4f)
            cubicTo(.42f,.3f,.25f,.4f,-.4f,.4f)
        }
        9 -> { moveTo(0f,-.5f); lineTo(.48f,.38f); lineTo(-.48f,.38f) }
        10 -> {
            moveTo(.28f,-.5f); lineTo(-.38f,.1f); lineTo(-.06f,.1f)
            lineTo(-.26f,.5f); lineTo(.38f,-.1f); lineTo(.06f,-.1f)
        }
        11,14 -> {
            val lobes = if (shape == 11) 5 else 12
            for (i in 0..60) {
                val angle = i*PI.toFloat()/30
                val r = .38f + .12f*cos(lobes*angle)
                if (i == 0) moveTo(r,0f) else lineTo(r*cos(angle),r*sin(angle))
            }
        }
        12 -> {
            moveTo(.22f,-.46f)
            cubicTo(-.64f,-.55f,-.64f,.65f,.4f,.38f)
            cubicTo(-.16f,.33f,-.2f,-.27f,.22f,-.46f)
        }
        13 -> {
            moveTo(0f,-.5f)
            cubicTo(-.23f,-.17f,-.64f,.4f,0f,.5f)
            cubicTo(.64f,.4f,.23f,-.17f,0f,-.5f)
        }
        else -> {
            val tips = if (shape == 7) 4 else 5
            for (i in 0 until tips*2) {
                val a = (i*PI/tips - PI/2).toFloat()
                val r = if (i%2 == 0) .5f else if (tips == 4) .12f else .22f
                if (i == 0) moveTo(0f,-r) else lineTo(cos(a)*r,sin(a)*r)
            }
        }
    }
    close()
}

internal val touchEffect = intPreferencesKey("touchEffect")
internal val touchRadius = intPreferencesKey("touchRadius")
internal val touchTime = intPreferencesKey("touchTime")
internal val touchIntensity = intPreferencesKey("touchIntensity")
internal val touchNames = listOf("Выкл.","Рябь","Лучи","Орбита","Ромбы")
internal val Preferences.hasParticles get() = this[particles] == true && (this[particleOpacity] ?: 100) > 0
internal val Preferences.hasReaction get() = (this[touchEffect] ?: 0) > 0 && (this[touchIntensity] ?: 65) > 0

private class Pulse {
    var origin = Offset.Zero
    var born = 0L
}

internal fun Preferences.particleSettings() = listOf(
    this[particles],this[animations],this[particleShape],this[particleMix],this[particleImage],
    this[particleSpeed],this[particleCount],this[particleSize],this[particleMotion],
    this[particleGravity],this[particleSpin],this[particleOpacity],this[particlePalette],
    this[particleSpread],this[particleWind],this[particleFade],
    this[particleTint],this[particleAngle],this[powerMode],this[touchEffect],this[touchRadius],this[touchTime],this[touchIntensity]
)

private class Speck {
    var shape = 0
    var color = 0
    var born = -1L
    var origin = Offset.Zero
    var drift = Offset.Zero
    var spin = 0f
    var scale = 1f
}

private fun DrawScope.diamond(center: Offset, radius: Float, color: Color, alpha: Float, width: Float) {
    val x = Offset(radius,0f)
    val y = Offset(0f,radius)
    drawLine(color,center - x,center - y,width,StrokeCap.Round,alpha = alpha)
    drawLine(color,center - y,center + x,width,StrokeCap.Round,alpha = alpha)
    drawLine(color,center + x,center + y,width,StrokeCap.Round,alpha = alpha)
    drawLine(color,center + y,center - x,width,StrokeCap.Round,alpha = alpha)
}

// The frame clock sleeps between bursts.
internal class Burst(val prefs: Preferences) {
    private var colorIndex = 0
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var clock by mutableLongStateOf(0L)
    private var until = 0L
    private val duration = 62000L / (prefs[particleSpeed] ?: 100)
    // 16 particles per tap, 20 taps/s for the longest (2.48 s) animation.
    private val pool = ParticlePool(duration,800,::Speck)
    private val shapes = if (prefs.hasParticles) prefs.selectedParticles() else emptyList()
    private var next = 0
    private val spinScale = (prefs[particleSpin] ?: 100)/100f
    private val opacity = (prefs[particleOpacity] ?: 100)/100f
    private val gravity = 1.85f*(prefs[particleGravity] ?: 100)
    private val motion = prefs[particleMotion] ?: 0
    private val angleRad = (prefs[particleAngle] ?: 0) * PI.toFloat() / 180f
    private val directionX = sin(angleRad)
    private val directionY = -cos(angleRad)
    private val spread = (prefs[particleSpread] ?: 100) / 100f
    private val wind = (prefs[particleWind] ?: 0).toFloat()
    private val fade = 100f / (prefs[particleFade] ?: 50)
    private val saver = prefs.profile() == Profile.SAVER
    private val count = burstCount(if (prefs.hasParticles) prefs[particleCount] ?: 6 else 0,saver)
    private val pulseTime = (prefs[touchTime] ?: 420).toLong()
    private val pulses = if (prefs.hasReaction) ParticlePool(pulseTime,20,::Pulse) else null
    private val lifetime = maxOf(if (count > 0) duration else 0L, if (pulses != null) pulseTime else 0L)
    private val pulseRadius = (prefs[touchRadius] ?: 76).dp
    private val intensity = (prefs[touchIntensity] ?: 65) / 100f
    private val effect = prefs[touchEffect]
    private val rays = if (effect == 2) Array(10) {
        val angle = it * PI.toFloat() / 5f
        Offset(cos(angle),sin(angle))
    } else null
    private val particleDiameter = (prefs[particleSize] ?: 10).dp

    fun emit(origin: Offset) {
        val now = SystemClock.uptimeMillis()
        pulses?.acquire(now)?.let {
            it.origin = origin
            it.born = now
        }
        repeat(count) {
            val s = pool.acquire(now) ?: return@repeat
            s.color = colorIndex
            colorIndex = (colorIndex + 1) % 12
            s.shape = shapes[next]
            next = (next+1)%shapes.size
            s.born = now
            s.origin = origin
            s.scale = .65f + Random.nextFloat() * .55f
            s.spin = Random.nextFloat() * 440f - 220f
            val angle = Random.nextFloat() * 2f * PI.toFloat()
            val speed = 34f + Random.nextFloat() * 56f
            s.drift = when (motion) {
                1 -> Offset(cos(angle),sin(angle)) * speed
                2 -> {
                    val lateral = cos(angle)*24f
                    Offset(speed*directionX-lateral*directionY,speed*directionY+lateral*directionX)
                }
                3,6 -> Offset(cos(angle)*speed,sin(angle)*speed)
                4 -> Offset(cos(angle)*36f,-speed*1.25f)
                5 -> Offset(cos(angle)*54f,-speed*2.2f)
                else -> Offset(cos(angle)*49f,-speed*1.35f)
            }
        }
        // An active frame loop already observes the extended deadline.
        val idle = now >= until
        until = now + lifetime
        if (idle) wake.trySend(Unit)
    }

    @Composable
    fun Layer(modifier: Modifier) {
        val c = LocalKeyColors.current
        val image = particleBitmap(if (4 in shapes) prefs[particleImage] else null)
        val colors = remember(c,prefs) {
            when (prefs[particlePalette]) {
                1 -> listOf(Color(0xffff739b),Color(0xff7be9f2),Color(0xffffd75e),Color(0xffae94ff))
                2 -> listOf(c.board.ink())
                3 -> listOf(prefs[particleTint]?.let { Color(it) } ?: c.enter)
                else -> listOf(c.enter,c.ink,c.symbol)
            }
        }
        // Circles, rings and confetti use primitives. Keep a fallback star for
        // a custom bitmap while it loads.
        val paths = remember(shapes) {
            Array(particleNames.size) { i ->
                if (i in shapes && i !in 1..3) particlePath(i) else null
            }
        }
        val owner = LocalView.current.findViewTreeLifecycleOwner()
        LaunchedEffect(this,owner) {
            owner?.lifecycle?.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                // A pause may have interrupted a burst after consuming its wake signal.
                clock = SystemClock.uptimeMillis()
                while (isActive) {
                    while (clock < until) {
                        withFrameNanos { clock = SystemClock.uptimeMillis() }
                        if (saver && clock < until) delay(minOf(24L,until - clock))
                    }
                    wake.receive()
                }
            }
        }
        val displayDensity = androidx.compose.ui.platform.LocalDensity.current
        val ring = remember(displayDensity) { Stroke(with(displayDensity) { 1.6.dp.toPx() }) }
        Canvas(modifier.clipToBounds().graphicsLayer()) {
            val now = clock
            pulses?.let { active ->
                active.expire(now)
                val reach = pulseRadius.toPx()
                for (i in 0 until active.count) {
                    val pulse = active[i]
                    if (now < pulse.born) break
                    val t = (now - pulse.born).toFloat() / pulseTime
                    val alpha = intensity * (1f - t)
                    val radius = reach * (.1f + .9f * t * (2f - t))
                    val center = pulse.origin
                    when {
                        effect == 3 -> {
                            val angle = t * 4.7f
                            val x = radius * cos(angle)
                            val y = radius * sin(angle)
                            val a = Offset(x,y)
                            val b = Offset(-y,x)
                            val dot = ring.width * (2.2f - t)
                            drawCircle(c.enter,dot,center + a,alpha)
                            drawCircle(c.enter,dot,center - a,alpha)
                            drawCircle(c.ink,dot * .7f,center + b,alpha)
                            drawCircle(c.ink,dot * .7f,center - b,alpha)
                        }
                        effect == 4 -> {
                            diamond(center,radius,c.enter,alpha,ring.width)
                            diamond(center,radius * .6f,c.ink,alpha * .6f,ring.width)
                        }
                        rays == null -> {
                            drawCircle(c.enter,radius,center,alpha,style = ring)
                            drawCircle(c.enter,radius * .72f,center,alpha * .45f,style = ring)
                        }
                        else -> for (ray in rays) {
                            val end = ray * radius
                            drawLine(c.enter,center + end * (.55f + .45f*t),center + end,
                                ring.width,StrokeCap.Round,alpha = alpha)
                        }
                    }
                }
            }
            val diameter = particleDiameter.toPx()
            pool.expire(now)
            // The pool is chronological. All specks emitted together share
            // these values, even when the circular buffer wraps around.
            var lastAge = -1L
            var t = 0f
            var alpha = 0f
            var shrink = 0f
            var distance = 0f
            var windShift = 0f
            var fall = 0f
            var sway = 0f
            var sine = 0f
            var cosine = 1f
            for (i in 0 until pool.count) {
                val s = pool[i]
                val age = now - s.born
                if (age < 0L) break
                if (age != lastAge) {
                    lastAge = age
                    t = age.toFloat() / duration
                    shrink = 1f-.28f*t
                    val travel = density*t
                    distance = spread*travel
                    windShift = wind*t*travel
                    when (motion) {
                        0,5 -> fall = gravity*t*travel
                        4 -> sway = sin(t*9f)*18f*density*spread
                        6 -> distance = density*spread*sin(t*PI.toFloat())
                    }
                    alpha = opacity * ((1f-t)*fade).coerceIn(0f,1f)
                    if (motion == 3) {
                        val angle = 4.5f*t
                        sine = sin(angle)
                        cosine = cos(angle)
                    }
                }
                val radius = diameter*s.scale*.5f
                val drift = if (motion == 3) {
                    Offset(s.drift.x*cosine - s.drift.y*sine,s.drift.x*sine + s.drift.y*cosine)
                } else s.drift
                val x = particleAxis(s.origin.x,drift.x*distance + sway + windShift,size.width,radius)
                val y = particleAxis(s.origin.y,drift.y*distance + fall,
                    size.height,radius)
                val width = radius*2f*shrink
                val tint = colors[s.color%colors.size].copy(alpha = alpha)
                // Circular shapes are invariant under rotation. Other shapes share one canvas save.
                if (s.shape == 1 || s.shape == 3) {
                    if (s.shape == 1) drawCircle(tint,width*.5f,Offset(x,y))
                    else drawCircle(tint,width*.43f,Offset(x,y),style = Stroke(width*.14f))
                    continue
                }
                val bitmap = if (s.shape == 4) image else null
                withTransform({
                    translate(x,y)
                    if (spinScale != 0f) rotate(s.spin*spinScale*t,Offset.Zero)
                    if (bitmap == null && s.shape != 2) scale(width,width,Offset.Zero)
                }) {
                    when {
                        bitmap != null -> {
                            val ratio = width / max(bitmap.width,bitmap.height)
                            val w = (bitmap.width*ratio).roundToInt().coerceAtLeast(1)
                            val h = (bitmap.height*ratio).roundToInt().coerceAtLeast(1)
                            drawImage(bitmap,dstOffset = IntOffset(-w/2,-h/2),dstSize = IntSize(w,h),alpha = alpha)
                        }
                        s.shape == 2 -> drawRect(tint,Offset(-width*.5f,-width*.28f),
                            androidx.compose.ui.geometry.Size(width,width*.56f))
                        else -> drawPath(checkNotNull(paths[s.shape]),tint)
                    }
                }
            }
        }
    }
}

@Composable
private fun particleBitmap(id: String?): ImageBitmap? {
    if (id == null) return null
    val ctx = LocalContext.current.applicationContext
    return key(id) {
        val bitmap by rememberLoaded<ImageBitmap?>(null) {
            withContext(Dispatchers.IO) {
                BitmapFactory.decodeFile(ctx.assetFile(id,"png").path)?.asImageBitmap()
            }
        }
        bitmap
    }
}

@Composable
internal fun Editor.ParticleEditor() {
    var busy by remember { mutableStateOf(false) }
    fun load(uri: Uri?) {
        if (uri == null || busy) return
        busy = true
        scope.launch {
            try {
                val id = withContext(Dispatchers.IO) {
                    val data = requireNotNull(ctx.contentResolver.openInputStream(uri)).readBounded(16*1024*1024)
                    Pictures.saveParticle(ctx,data)
                }
                change { this[particleImage] = id; this[particleShape] = 4; remove(particleMix) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                message("Не удалось загрузить картинку. Выберите изображение до 16 МБ.")
            } finally { busy = false }
        }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia(),::load)
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(),::load)
    Group {
        Toggle("Частицы при нажатии",particles,false)
        if (p[particles] == true) {
            if (p[animations] == false) Note("Чтобы увидеть частицы, включите анимации.")
            val id = p[particleImage]
            val selected = p.selectedParticles()
            val mask = p[particleMix] ?: 0
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                particleNames.forEachIndexed { i,name ->
                    if (i != 4 || id != null) FilterChip(i in selected,{
                        if (mask == 0) save(particleShape,i)
                        else {
                            val updated = mask xor (1 shl i)
                            if (updated != 0) save(particleMix,updated)
                        }
                    },{ Text(name) })
                }
            }
            FilterChip(mask != 0,{ change {
                if (mask == 0) this[particleMix] = (1 shl selected.first()) or
                    (if (selected.first() == 0) 2 else 1)
                else {
                    this[particleShape] = selected.first()
                    remove(particleMix)
                }
            } },{ Text("Смешивать формы") })
            Options(particleMotions,p[particleMotion] ?: 0) { save(particleMotion,it) }
            if (p[particleMotion] == 2) {
                Slide("Направление струи",particleAngle,0,0..355,"°",5)
                Note("0° — вверх, 90° — вправо, 180° — вниз, 270° — влево.")
            }
            if (selected != listOf(4)) {
                var editColor by remember { mutableStateOf(false) }
                val tint = p[particleTint]?.let { Color(it) } ?: MaterialTheme.colorScheme.primary
                Options(listOf("Цвета темы","Радуга","Контраст","Свой цвет"),p[particlePalette] ?: 0) {
                    if (it == 3) editColor = true else save(particlePalette,it)
                }
                if (editColor) PickColor("Цвет частиц",tint,{ editColor = false }) { rgb ->
                    if (rgb == null) { remove(particleTint); remove(particlePalette) }
                    else { this[particleTint] = rgb; this[particlePalette] = 3 }
                }
            }
            Slide("Скорость",particleSpeed,100,25..250,"%")
            Slide("Разлёт",particleSpread,100,0..200,"%")
            Slide("Ветер",particleWind,0,-100..100,"dp")
            Slide("Затухание",particleFade,50,5..100,"%")
            Note("Отрицательный ветер сносит частицы влево. Затухание задаёт долю полёта, на которой они исчезают.")
            if ((p[particleMotion] ?: 0) == 0 || p[particleMotion] == 5) Slide("Гравитация",particleGravity,100,0..200,"%")
            Slide("Вращение",particleSpin,100,0..300,"%")
            Slide("Непрозрачность",particleOpacity,100,0..100,"%")
            Slide("Размер",particleSize,10,4..36)
            Slide("Количество",particleCount,6,1..16,"шт.")
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    enabled = !busy) { Text("Галерея") }
                TextButton({ file.launch(arrayOf("image/*")) },enabled = !busy) { Text("Из файла") }
                particleBitmap(id)?.let { Image(it,"Своя частица",Modifier.size(32.dp)) }
                if (id != null) IconButton({ change {
                    remove(particleImage)
                    if (this[particleShape] == 4) remove(particleShape)
                    if (mask != 0) this[particleMix] = mask and (1 shl 4).inv()
                } }) { Glyph(R.drawable.ic_close,"Убрать картинку") }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Note("Картинка до 16 МБ. Прозрачный PNG сохранит контур. Копия войдёт в экспорт темы.")
        }
    }
}
