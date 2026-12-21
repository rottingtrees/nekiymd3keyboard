package dev.neki

import android.media.AudioManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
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
fun KeyHost(p: Preferences, content: @Composable () -> Unit) {
    val view = LocalView.current
    val host = remember(view,p) { KeySurface(view,p) }
    CompositionLocalProvider(LocalKeys provides host) {
        Box(Modifier.fillMaxWidth().onGloballyPositioned { host.coordinates = it }) {
            content()
            KeyPreview(host)
        }
    }
}

@Composable
private fun KeyPreview(host: KeySurface) {
    val value = host.bubble ?: return
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Row(Modifier.offset { IntOffset(value.left,value.top) }.background(c.inverseSurface,shape)) {
        value.text.forEachIndexed { i, ch ->
            val chosen = i == value.selected
            Box(Modifier.size(38.dp,44.dp).background(if (chosen) c.primary else Color.Transparent,shape),
                contentAlignment = Alignment.Center) {
                Text(ch.toString(), fontSize = 23.sp, color = if (chosen) c.onPrimary else c.inverseOnSurface)
            }
        }
    }
}

@Composable
fun RowScope.Key(label: String, p: Preferences, size: Dp, width: Float = 1f,
    special: Boolean = false, alternatives: String = "", gesture: String = "",
    move: (Int) -> Unit = { error("Unexpected gesture") }, tap: (String) -> Unit) {
    val host = LocalKeys.current
    val anchor = remember { Anchor() }
    val colors = MaterialTheme.colorScheme
    val currentLabel by rememberUpdatedState(label)
    val currentOptions by rememberUpdatedState(alternatives)
    val action by rememberUpdatedState(tap)
    val drag by rememberUpdatedState(move)
    var down by remember { mutableStateOf(false) }
    val scale = animateFloatAsState(if (down) .95f else 1f, spring(.64f,1000f), label = "pressure")
    val rounding = (p[radius] ?: 32).coerceIn(0,50)
    val shape = RoundedCornerShape(if (special) (rounding * 1.6f).roundToInt().coerceAtMost(50) else rounding)
    val gap = (p[spacing] ?: 3) / 2f
    val activeShift = label == "⬆" || label == "⇪"
    val bg = when {
        down -> colors.primary
        gesture == "enter" || activeShift -> colors.primary
        special -> colors.primaryContainer
        else -> colors.surfaceVariant
    }
    val offsetY = (p[touchOffset] ?: 1).coerceIn(-2, 2)
    val fontScale = LocalDensity.current.fontScale
    val showHint = alternatives.isNotEmpty() && size.value - gap * 2 >= 39f
    val maxLetter = ((size.value - gap * 2 - if (showHint) 17 else 6) / 1.2f).coerceAtLeast(13f)
    val letterSize = minOf((p[keyFont] ?: 21).toFloat(), maxLetter / fontScale)
    Box(Modifier.weight(width).height(size)
        .onGloballyPositioned { anchor.coordinates = it }
        .semantics { onClick { host.order.settle(); action(label); true } }
        .pointerInput(label.lowercase(), alternatives.lowercase(), host, gesture) {
            awaitEachGesture {
                var first = awaitFirstDown()
                first.consume()
                val printable = !special || gesture == "space"
                val owner = Any()
                val cell = 38.dp.roundToPx()
                val keyPosition = anchor.coordinates?.positionInRoot()
                val origin = host.coordinates?.positionInRoot()
                val left = (keyPosition?.x ?: 0f) - (origin?.x ?: 0f)
                val center = left + this.size.width / 2f
                val top = ((keyPosition?.y ?: 0f) - (origin?.y ?: 0f) - 44.dp.toPx()).roundToInt().coerceAtLeast(0)
                fun bubbleLeft(length: Int): Int {
                    val limit = (host.coordinates?.size?.width ?: 0) - length * cell
                    return (center - length * cell / 2f).roundToInt().coerceIn(0,limit.coerceAtLeast(0))
                }
                fun press(): PressOrder.Press? {
                    host.order.settle()
                    down = true
                    val key = currentLabel
                    if (!special && p.enabled(11)) host.bubble = Bubble(owner,bubbleLeft(1),top,key,-1)
                    host.feedback()
                    return if (printable) host.order.begin {
                        down = false
                        host.hide(owner)
                        action(key)
                    } else null
                }
                var ticket = press()
                var choices = ""
                var choice = -1
                var repeats = 0
                val hold = (p[holdTime] ?: 370).toLong()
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
                                deadline = SystemClock.uptimeMillis() + repeatDelay(repeats++,p[deleteSpeed] ?: 100)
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
                            if (!moved && repeats == 0) {
                                val selected = if (choice >= 0) choices[choice].toString() else currentLabel
                                val pending = ticket
                                if (pending == null) action(selected) else pending.finish { action(selected) }
                            }
                            break
                        }
                    }
                } finally {
                    ticket?.finish()
                    down = false
                    host.hide(owner)
                }
            }
        }, contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize()
            .padding(start = gap.dp, end = gap.dp, top = (gap + .5f - offsetY).coerceAtLeast(0f).dp,
                bottom = (gap + .5f + offsetY).coerceAtLeast(0f).dp)
            .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
            .background(bg,shape)
            .then(if (p.enabled(1)) Modifier.border(.65.dp,colors.outline.copy(alpha=.46f),shape) else Modifier),
            contentAlignment = Alignment.Center) {
            val tint = contentColorFor(bg)
            Box(Modifier.offset(y = if (showHint) 4.dp else 0.dp)) {
                KeyLabel(label, tint, if (special) 19.sp else letterSize.sp)
            }
            if (showHint) Text(alternatives.first().toString(),
                Modifier.align(Alignment.TopCenter).padding(top = 3.dp),
                fontSize = (9f / fontScale).sp, lineHeight = (10f / fontScale).sp, color = tint.copy(alpha=.78f))
        }
    }
}
