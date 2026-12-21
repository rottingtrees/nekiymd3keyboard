package dev.neki

import android.content.*
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.*

import android.media.AudioManager
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.*
import androidx.compose.ui.draw.scale
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.window.*
import kotlin.math.*

val LocalPressQueue = staticCompositionLocalOf<PressQueue?> { null }

private class AboveKey(private val shift: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
        layoutDirection: LayoutDirection, popupContentSize: IntSize) =
        IntOffset(anchorBounds.center.x + shift - popupContentSize.width / 2,
            anchorBounds.top - popupContentSize.height)
}

@Composable
fun RowScope.Key(label: String, p: Preferences, size: Dp, width: Float = 1f,
    special: Boolean = false, alternatives: String = "", gesture: String = "",
    move: (Int) -> Unit = { error("Unexpected gesture") }, tap: (String) -> Unit) {
    val view = LocalView.current
    val colors = MaterialTheme.colorScheme
    val queue = LocalPressQueue.current
    val currentLabel by rememberUpdatedState(label)
    val currentOptions by rememberUpdatedState(alternatives)
    val vibrator = remember(view) { view.context.getSystemService(Vibrator::class.java) }
    val action by rememberUpdatedState(tap)
    val drag by rememberUpdatedState(move)
    var down by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    var index by remember { mutableIntStateOf(0) }
    var center by remember { mutableFloatStateOf(0f) }
    var offset by remember { mutableIntStateOf(0) }
    val scale by animateFloatAsState(if (down) .94f else 1f, spring(.46f,650f), label = "pressure")
    val rounding = p[radius] ?: 32
    val shape = RoundedCornerShape(if (special) (rounding * 1.6f).roundToInt().coerceAtMost(50) else rounding)
    val gap = (p[spacing] ?: 3) / 2f
    val activeShift = label == "⬆" || label == "⇪"
    val bg = when {
        down -> colors.tertiary
        gesture == "enter" || activeShift -> colors.primary
        gesture == "space" -> colors.tertiaryContainer
        special -> colors.primaryContainer
        else -> colors.surfaceVariant
    }
    // Adjacent cells meet halfway across the visible gap. Keep the entire
    // cell interactive even while the key face shrinks under a finger.
    val offsetY = (p[touchOffset] ?: 1).coerceIn(-2, 2)
    Box(Modifier.weight(width).height(size)
        .onGloballyPositioned { center = it.positionInWindow().x + it.size.width / 2f }
        .semantics { onClick { action(label); true } }
        .pointerInput(label.lowercase(), alternatives.lowercase(), p, queue) {
            awaitEachGesture {
                val first = awaitFirstDown()
                first.consume()
                down = true
                if (p.enabled(3) && view.isHapticFeedbackEnabled) {
                    val level = p[strength] ?: 45
                    if (vibrator != null && vibrator.hasVibrator()) {
                        val amplitude = if (vibrator.hasAmplitudeControl()) (level * 255 / 100).coerceIn(1,255)
                            else VibrationEffect.DEFAULT_AMPLITUDE
                        vibrator.vibrate(VibrationEffect.createOneShot(5L + level / 8, amplitude))
                    } else view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                }
                if (p.enabled(4)) view.context.getSystemService(AudioManager::class.java)
                    ?.playSoundEffect(AudioManager.FX_KEY_CLICK)
                val ticket = if (!special || gesture == "space") queue?.reserve() else null
                var repeats = 0
                var deadline = first.uptimeMillis + (p[holdTime] ?: 370)
                var steps = 0
                var moved = false
                val cell = 38.dp.toPx()
                try {
                    while (true) {
                        val timed = !choosing && !moved && (alternatives.isNotEmpty() || gesture == "delete")
                        val event = if (timed) {
                            val left = deadline - android.os.SystemClock.uptimeMillis()
                            withTimeoutOrNull(left.coerceAtLeast(1L)) { awaitPointerEvent() }
                        } else awaitPointerEvent()
                        if (event == null) {
                            if (gesture == "delete") {
                                action(currentLabel)
                                deadline = android.os.SystemClock.uptimeMillis() + repeatDelay(repeats++)
                                continue
                            }
                            choosing = true
                            val half = alternatives.length * cell / 2
                            val max = (view.rootView.width - half).coerceAtLeast(half)
                            offset = (center.coerceIn(half,max) - center).roundToInt()
                            index = ((alternatives.length - 1) / 2f - offset / cell)
                                .roundToInt().coerceIn(alternatives.indices)
                            continue
                        }
                        val change = event.changes.firstOrNull { it.id == first.id } ?: break
                        if (change.isConsumed) break
                        val dx = change.position.x - first.position.x
                        if (choosing) {
                            index = ((alternatives.length - 1) / 2f + (dx - offset) / cell)
                                .roundToInt().coerceIn(alternatives.indices)
                        } else if (gesture == "space") {
                            if (change.uptimeMillis - first.uptimeMillis < 250 && !moved) {
                                if (abs(dx) >= 38.dp.toPx()) {
                                    drag(0)
                                    moved = true
                                    steps = Int.MAX_VALUE
                                }
                            } else if (steps != Int.MAX_VALUE) {
                                val target = (dx / 13.dp.toPx()).toInt()
                                if (target != steps) {
                                    drag(target - steps)
                                    moved = true
                                    steps = target
                                }
                            }
                        } else if (gesture == "delete") {
                            while (-dx >= (steps + 1) * 36.dp.toPx()) {
                                drag(-1)
                                moved = true
                                steps++
                            }
                        }
                        change.consume()
                        if (!change.pressed) {
                            if (!moved && repeats == 0) {
                                val selected = if (choosing) index else -1
                                val submit = {
                                    action(if (selected >= 0) currentOptions[selected].toString() else currentLabel)
                                }
                                if (ticket == null) submit() else ticket(submit)
                            }
                            break
                        }
                    }
                } finally {
                    ticket?.invoke(null)
                    down = false
                    choosing = false
                }
            }
        }, contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize()
            // A low tap needs the hit centre below the printed character.
            .padding(start = gap.dp, end = gap.dp, top = (gap + .5f - offsetY).coerceAtLeast(0f).dp,
                bottom = (gap + .5f + offsetY).coerceAtLeast(0f).dp)
            .scale(scale).background(bg,shape)
            .then(if (p.enabled(1)) Modifier.border(1.dp,colors.outline,shape) else Modifier),
            contentAlignment = Alignment.Center) {
            KeyLabel(label, contentColorFor(bg))
            if (alternatives.isNotEmpty()) Text(alternatives.first().toString(),
                Modifier.align(Alignment.TopEnd).padding(end = 4.dp), fontSize = 9.sp,
                lineHeight = 10.sp, color = contentColorFor(bg))
        }
        if (down && (!special || choosing)) {
            Popup(AboveKey(if (choosing) offset else 0),
                properties = PopupProperties(focusable = false, clippingEnabled = false)) {
                Row(Modifier.background(colors.inverseSurface,RoundedCornerShape(18.dp))) {
                    val values = if (choosing) alternatives else label
                    values.forEachIndexed { n, ch ->
                        val chosen = choosing && n == index
                        Box(Modifier.size(38.dp,52.dp).background(
                            if (chosen) colors.primary else Color.Transparent, shape),
                            contentAlignment = Alignment.Center) {
                            Text(ch.toString(), fontSize = 24.sp,
                                color = if (chosen) colors.onPrimary else colors.inverseOnSurface)
                        }
                    }
                }
            }
        }
    }
}
