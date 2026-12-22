package dev.neki

import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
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
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlin.math.*
import kotlin.random.Random

internal val particles = booleanPreferencesKey("particles")
internal val particleShape = intPreferencesKey("particleShape")
internal val particleSize = intPreferencesKey("particleSize")
internal val particleCount = intPreferencesKey("particleCount")
internal val particleMotion = intPreferencesKey("particleMotion")
internal val particlePalette = intPreferencesKey("particlePalette")
internal val particleImage = stringPreferencesKey("particleImage")

private class Speck {
    var born = -1L
    var origin = Offset.Zero
    var drift = Offset.Zero
    var spin = 0f
    var scale = 1f
}

// One reusable pool per visible keyboard. The frame clock sleeps between bursts.
internal class Burst(val prefs: Preferences) {
    private val pool = Array(64) { Speck() }
    private var cursor = 0
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var clock by mutableLongStateOf(0L)
    private var until = 0L
    private val duration = 620L
    private val motion = prefs[particleMotion] ?: 0

    fun emit(origin: Offset) {
        val now = SystemClock.uptimeMillis()
        repeat(prefs[particleCount] ?: 6) {
            val s = pool[cursor]
            cursor = (cursor + 1) % pool.size
            s.born = now
            s.origin = origin
            s.scale = .65f + Random.nextFloat() * .55f
            s.spin = Random.nextFloat() * 440f - 220f
            val angle = Random.nextFloat() * 2f * PI.toFloat()
            val speed = 34f + Random.nextFloat() * 56f
            s.drift = when (motion) {
                1 -> Offset(cos(angle),sin(angle)) * speed
                2 -> Offset(cos(angle)*24f,-speed)
                else -> Offset(cos(angle)*49f,-speed*1.35f)
            }
        }
        until = now + duration
        wake.trySend(Unit)
    }

    @Composable
    fun Layer(modifier: Modifier) {
        val c = LocalKeyColors.current
        val shape = prefs[particleShape] ?: 0
        val image = particleBitmap(if (shape == 4) prefs[particleImage] else null)
        val colors = remember(c,prefs) {
            when (prefs[particlePalette]) {
                1 -> listOf(Color(0xffff739b),Color(0xff7be9f2),Color(0xffffd75e),Color(0xffae94ff))
                2 -> listOf(c.board.ink())
                else -> listOf(c.enter,c.ink,c.symbol)
            }
        }
        val star = remember {
            Path().apply {
                for (i in 0..9) {
                    val a = (i * PI / 5 - PI/2).toFloat()
                    val r = if (i % 2 == 0) .5f else .22f
                    if (i == 0) moveTo(0f,-r) else lineTo(cos(a)*r,sin(a)*r)
                }
                close()
            }
        }
        LaunchedEffect(this) {
            for (signal in wake) {
                do { withFrameNanos { clock = SystemClock.uptimeMillis() } } while (clock < until)
            }
        }
        Canvas(modifier.clipToBounds().graphicsLayer()) {
            val now = clock
            val diameter = (prefs[particleSize] ?: 10).dp.toPx()
            for (i in pool.indices) {
                val s = pool[i]
                val age = now - s.born
                if (s.born < 0 || age !in 0L until duration) continue
                val t = age.toFloat() / duration
                val point = s.origin + s.drift * (density*t) +
                    Offset(0f,if (motion == 0) density*185f*t*t else 0f)
                val width = diameter*s.scale*(1f-.28f*t)
                val alpha = min(1f,(1f-t)*2f)
                val tint = colors[i%colors.size].copy(alpha = alpha)
                translate(point.x,point.y) {
                    rotate(s.spin*t,Offset.Zero) {
                        when {
                            image != null -> {
                                val ratio = width / max(image.width,image.height)
                                val w = (image.width*ratio).roundToInt().coerceAtLeast(1)
                                val h = (image.height*ratio).roundToInt().coerceAtLeast(1)
                                drawImage(image,dstOffset = IntOffset(-w/2,-h/2),dstSize = IntSize(w,h),alpha = alpha)
                            }
                            shape == 1 -> drawCircle(tint,width*.5f,Offset.Zero)
                            shape == 2 -> drawRect(tint,Offset(-width*.5f,-width*.28f),
                                androidx.compose.ui.geometry.Size(width,width*.56f))
                            shape == 3 -> drawCircle(tint,width*.43f,Offset.Zero,style = Stroke(width*.14f))
                            else -> scale(width,width,Offset.Zero) { drawPath(star,tint) }
                        }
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
        val bitmap by produceState<ImageBitmap?>(null) {
            value = withContext(Dispatchers.IO) {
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
                change { this[particleImage] = id; this[particleShape] = 4 }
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
            val custom = id != null && p[particleShape] == 4
            Options(listOf("Звёзды","Круги","Конфетти","Кольца") + if (id != null) listOf("Своя") else emptyList(),
                p[particleShape] ?: 0) { save(particleShape,it) }
            Options(listOf("Падение","Всплеск","Вверх"),p[particleMotion] ?: 0) { save(particleMotion,it) }
            if (!custom) Options(listOf("Цвета темы","Радуга","Контраст"),p[particlePalette] ?: 0) { save(particlePalette,it) }
            Slide("Размер",particleSize,10,4..36)
            Slide("Количество",particleCount,6,1..16,"шт.")
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    enabled = !busy) { Text("Галерея") }
                TextButton({ file.launch(arrayOf("image/*")) },enabled = !busy) { Text("Из файла") }
                particleBitmap(id)?.let { Image(it,"Своя частица",Modifier.size(32.dp)) }
                if (id != null) IconButton({ change {
                    remove(particleImage)
                    if (custom) remove(particleShape)
                } }) { Glyph(R.drawable.ic_close,"Убрать картинку") }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Note("Картинка до 16 МБ. Прозрачный PNG сохранит контур. Копия войдёт в экспорт темы.")
        }
    }
}
