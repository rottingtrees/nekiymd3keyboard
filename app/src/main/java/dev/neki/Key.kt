package dev.neki

import android.media.AudioManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.Preferences
import kotlin.math.abs
import kotlin.math.roundToInt

private data class Bubble(
    val owner: Any, val left: Int, val top: Int, val text: String, val selected: Int
)

private class KeySurface(val view: View, p: Preferences) {
    val order = PressOrder()
    val fast = p.profile() == Profile.FAST
    private var returning: KeyPress? = null

    fun startPress(touch: KeyPress) {
        returning?.finishReturn()
        returning = null
        touch.set(true)
    }

    fun release(touch: KeyPress) {
        if (!touch.pressed) return
        returning?.finishReturn()
        touch.set(false)
        returning = touch
    }
    val preview = p.enabled(11)
    val holdMillis = (p[holdTime] ?: 370).toLong()
    val repeatSpeed = p[deleteSpeed] ?: 100
    var coordinates: LayoutCoordinates? = null
    var bubble by mutableStateOf<Bubble?>(null)
    private val vibrator = if (p.enabled(3)) view.context.getSystemService(Vibrator::class.java) else null
    private val audio = if (p.enabled(4)) view.context.getSystemService(AudioManager::class.java) else null
    private val effect = vibrator?.takeIf { it.hasVibrator() }?.let {
        val level = (p[strength] ?: 35).coerceIn(1,100)
        val amplitude = if (it.hasAmplitudeControl()) 1 + level * 209 / 100 else VibrationEffect.DEFAULT_AMPLITUDE
        VibrationEffect.createOneShot(4L + level / 12, amplitude)
    }

    fun feedback() {
        if (vibrator != null && view.isHapticFeedbackEnabled) {
            if (effect != null) vibrator.vibrate(effect)
            else view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
        audio?.playSoundEffect(AudioManager.FX_KEY_CLICK)
    }

    fun hide(owner: Any) {
        if (bubble?.owner === owner) bubble = null
    }
}

private class Anchor { var coordinates: LayoutCoordinates? = null }
private val LocalKeys = staticCompositionLocalOf<KeySurface> { error("Key outside KeyHost") }

// A single in-tree overlay. Showing a key never creates a WindowManager popup.
@Composable
fun KeyHost(p: Preferences, session: Int = 0, content: @Composable () -> Unit) {
    val view = LocalView.current
    val host = remember(view,p,session) { KeySurface(view,p) }
    val weight = p[letterWeight] ?: 500
    val family = p[mainFace] ?: "system"
    val face = rememberFace(family,weight)
    val small = p[smallFace]?.let { rememberFace(it,weight) } ?: face
    val scheme = MaterialTheme.colorScheme
    val colors = remember(p,scheme) { keyboardColors(p,scheme) }
    val style = remember(p,colors,face,small) { KeyStyle(p,colors,face,small) }
    CompositionLocalProvider(LocalKeys provides host, LocalKeyStyle provides style, LocalKeyColors provides colors) {
        Box(Modifier.fillMaxWidth().onGloballyPositioned { host.coordinates = it }) {
            content()
            KeyPreview(host)
        }
    }
}

// The preview stays mounted. A fast sequence of presses invalidates this
// drawing layer only, without inserting, measuring or disposing any keys.
@Composable
private fun BoxScope.KeyPreview(host: KeySurface) {
    val c = MaterialTheme.colorScheme
    val style = TextStyle(fontFamily = LocalKeyStyle.current.face, fontSize = 23.sp)
    val measurer = rememberTextMeasurer(cacheSize = 64)
    // Bound damage to the popup instead of a transparent keyboard-sized
    // layer. The longest alternate strip has four cells on either layout.
    Canvas(Modifier.align(AbsoluteAlignment.TopLeft).size(152.dp,44.dp).graphicsLayer {
        val bubble = host.bubble
        translationX = bubble?.left?.toFloat() ?: 0f
        translationY = bubble?.top?.toFloat() ?: 0f
    }) {
        val bubble = host.bubble ?: return@Canvas
        val start = Offset.Zero
        val cell = Size(38.dp.roundToPx().toFloat(),44.dp.toPx())
        val corner = CornerRadius(16.dp.toPx())
        drawRoundRect(c.inverseSurface,start,Size(cell.width * bubble.text.length,cell.height),corner)
        bubble.text.forEachIndexed { i, ch ->
            val pos = Offset(start.x + i * cell.width,start.y)
            val selected = i == bubble.selected
            if (selected) drawRoundRect(c.primary,pos,cell,corner)
            val glyph = measurer.measure(ch.toString(),style = style,softWrap = false,maxLines = 1)
            drawText(glyph,color = if (selected) c.onPrimary else c.inverseOnSurface,
                topLeft = pos + Offset((cell.width - glyph.size.width) * .5f,(cell.height - glyph.size.height) * .5f))
        }
    }
}

@Composable
fun RowScope.Key(label: String, size: Dp, width: Float = 1f,
    special: Boolean = false, alternatives: String = "", gesture: String = "",
    move: (Int) -> Unit = { error("Unexpected gesture") }, tap: (String) -> Unit) {
    val host = LocalKeys.current
    val anchor = remember { Anchor() }
    val currentLabel by rememberUpdatedState(label)
    val currentOptions by rememberUpdatedState(alternatives)
    val action by rememberUpdatedState(tap)
    val drag by rememberUpdatedState(move)
    val scope = rememberCoroutineScope()
    val style = LocalKeyStyle.current
    val touch = remember(style) { KeyPress(scope,style) }
    Box(Modifier.weight(width).height(size)
        .onGloballyPositioned { anchor.coordinates = it }
        .semantics { onClick { host.order.settle(); action(label); true } }
        .pointerInput(label.lowercase(), alternatives.lowercase(), host, gesture, touch) {
            val direct = host.order.immediate(host.fast,label,alternatives,special)
            val cell = 38.dp.roundToPx()
            val rise = 44.dp.toPx()
            awaitEachGesture {
                var first = awaitFirstDown()
                first.consume()
                val printable = !special || gesture == "space"
                val owner = Any()
                val position = if (!special && (host.preview || alternatives.isNotEmpty())) {
                    val parent = host.coordinates
                    val key = anchor.coordinates
                    if (parent != null && key != null) parent.localPositionOf(key,Offset.Zero) else Offset.Zero
                } else Offset.Zero
                val center = position.x + this.size.width / 2f
                val top = (position.y - rise).roundToInt().coerceAtLeast(0)
                fun bubbleLeft(length: Int): Int {
                    val limit = (host.coordinates?.size?.width ?: 0) - length * cell
                    return (center - length * cell / 2f).roundToInt().coerceIn(0,limit.coerceAtLeast(0))
                }
                fun press(): PressOrder.Press? {
                    host.order.settle()
                    host.startPress(touch)
                    val key = currentLabel
                    if (direct) action(key)
                    if (!special && host.preview) host.bubble = Bubble(owner,bubbleLeft(1),top,key,-1)
                    host.feedback()
                    return if (printable && !direct) host.order.begin {
                        host.release(touch)
                        host.hide(owner)
                        action(key)
                    } else null
                }
                var ticket = press()
                var choices = ""
                var choice = -1
                var repeats = 0
                val hold = host.holdMillis
                var deadline = first.uptimeMillis + hold
                var steps = 0
                var moved = false
                try {
                    while (ticket?.open != false) {
                        val timed = choices.isEmpty() && !moved && (alternatives.isNotEmpty() || gesture == "delete")
                        val event = if (timed) {
                            val leftMs = deadline - SystemClock.uptimeMillis()
                            withTimeoutOrNull(leftMs.coerceAtLeast(1L)) { awaitPointerEvent() }
                        } else awaitPointerEvent()
                        if (ticket?.open == false) break
                        if (event == null) {
                            if (gesture == "delete") {
                                action(currentLabel)
                                deadline = SystemClock.uptimeMillis() + repeatDelay(repeats++,host.repeatSpeed)
                            } else {
                                ticket?.detach()
                                choices = currentOptions
                                val start = bubbleLeft(choices.length)
                                choice = ((center - start) / cell).toInt().coerceIn(choices.indices)
                                host.bubble = Bubble(owner,start,top,choices,choice)
                            }
                            continue
                        }
                        // A second thumb can hit the same letter before the first lifts.
                        val second = event.changes.firstOrNull { it.id != first.id && it.changedToDown() }
                        if (second != null && printable && !moved && choices.isEmpty()) {
                            second.consume()
                            first = second
                            ticket = press()
                            deadline = first.uptimeMillis + hold
                            continue
                        }
                        val change = event.changes.firstOrNull { it.id == first.id } ?: break
                        if (change.isConsumed) break
                        val dx = change.position.x - first.position.x
                        if (choices.isNotEmpty()) {
                            val start = bubbleLeft(choices.length)
                            choice = ((center + dx - start) / cell).toInt().coerceIn(choices.indices)
                            host.bubble = Bubble(owner,start,top,choices,choice)
                        } else if (gesture == "space") {
                            if (change.uptimeMillis - first.uptimeMillis < 250 && !moved) {
                                if (abs(dx) >= 38.dp.toPx()) {
                                    ticket?.detach()
                                    drag(0)
                                    moved = true
                                    steps = Int.MAX_VALUE
                                }
                            } else if (steps != Int.MAX_VALUE) {
                                val target = (dx / 13.dp.toPx()).toInt()
                                if (target != steps) {
                                    ticket?.detach()
                                    drag(target - steps)
                                    moved = true
                                    steps = target
                                }
                            }
                        } else if (gesture == "delete" && repeats == 0) {
                            while (-dx >= (steps + 1) * 36.dp.toPx()) {
                                drag(-1)
                                moved = true
                                steps++
                            }
                        }
                        change.consume()
                        if (!change.pressed) {
                            if (!direct && !moved && repeats == 0) {
                                val selected = if (choice >= 0) choices[choice].toString() else currentLabel
                                val pending = ticket
                                if (pending == null) action(selected) else pending.finish { action(selected) }
                            }
                            break
                        }
                    }
                } finally {
                    ticket?.finish()
                    host.release(touch)
                    host.hide(owner)
                }
            }
        }, contentAlignment = Alignment.Center) {
        KeyFace(label,alternatives,size,special,gesture,touch)
    }
}
