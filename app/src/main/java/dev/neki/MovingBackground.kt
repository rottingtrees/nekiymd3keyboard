package dev.neki

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*
import kotlin.math.*

internal val Preferences.pauseIdleBackground get() = profile() == Profile.SAVER &&
    this[animations] != false && (this[backgroundMotion] ?: 0) != 0 &&
    (this[backgroundStrength] ?: 35) > 0 && (this[boardOpacity] ?: 100) > 0

internal val backgroundMotion = intPreferencesKey("backgroundMotion")
internal val backgroundSpeed = intPreferencesKey("backgroundSpeed")
internal val backgroundStrength = intPreferencesKey("backgroundStrength")

@Composable
internal fun MovingBackground(p: Preferences, opacity: Float, modifier: Modifier, paused: State<Boolean>?) {
    val alpha = opacity * (p[backgroundStrength] ?: 35) / 100f
    if (alpha == 0f) return
    val owner = LocalView.current.findViewTreeLifecycleOwner() ?: return
    val speed = (p[backgroundSpeed] ?: 100) / 100f
    val effect = p[backgroundMotion]
    val colors = LocalKeyColors.current
    var phase by remember { mutableFloatStateOf(0f) }
    val frameDelay = if (p.profile() == Profile.SAVER) 64L else 32L
    val frozen = paused?.value == true
    LaunchedEffect(owner,speed,frameDelay,frozen) {
        if (frozen) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = 0L
            while (isActive && android.animation.ValueAnimator.areAnimatorsEnabled()) {
                withFrameNanos { now ->
                    if (last != 0L) phase = (phase + (now-last)*speed/16_000_000_000f) % 1f
                    last = now
                }
                delay(frameDelay)
            }
        }
    }
    Box(modifier.clipToBounds().graphicsLayer().drawWithCache {
        val w = size.width
        val h = size.height
        val radius = size.maxDimension.coerceAtLeast(1f)*.48f
        val tones = listOf(colors.enter,colors.board.ink(),colors.action)
        val glows = if (effect != 1) emptyList() else tones.map { Brush.radialGradient(listOf(it,it.copy(alpha = 0f)),Offset.Zero,radius) }
        val path = if (effect == 2) Path() else null
        val line = Stroke(3.dp.toPx())
        val dot = 2.dp.toPx()
        onDrawBehind {
            val t = phase
            val a = t*2f*PI.toFloat()
            when (effect) {
                1 -> for (i in 0..2) {
                    val b = a+i*2.0944f
                    drawContext.canvas.save()
                    drawContext.canvas.translate(w*(.5f+.42f*cos(b)),h*(.5f+.38f*sin(2*b)))
                    drawCircle(glows[i],radius,Offset.Zero,alpha)
                    drawContext.canvas.restore()
                }
                2 -> if (path != null) for (i in 0..5) {
                    val b = a+i*.64f
                    val y = h*(.1f+i*.16f)
                    path.reset()
                    path.moveTo(0f,y+h*.13f*sin(b))
                    path.cubicTo(w*.36f,y+h*.52f*cos(b),w*.64f,y-h*.52f*cos(b),w,y-h*.13f*sin(b))
                    drawPath(path,tones[i%3],alpha,style = line)
                }
                3 -> for (i in 0 until 48) {
                    val y = (i*.618034f+t*(1+i%3))%1f
                    drawCircle(tones[i%2],dot*(.5f+i%4*.3f),Offset(w*((i*37%97)/97f),h*y),
                        alpha*(.65f+.35f*sin(a*3+i)))
                }
            }
        }
    })
}
