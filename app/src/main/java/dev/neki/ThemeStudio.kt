package dev.neki

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.compose.runtime.*
import androidx.datastore.preferences.core.Preferences
import kotlin.math.hypot

// Only appearance keys belong in history. The clipboard, vocabulary and live
// editor contents must never be restored by an undo in the theme editor.
class ThemeHistory(initial: Preferences) {
    private val entries = mutableStateListOf(ThemeFiles.snapshot(initial))
    private var position by mutableIntStateOf(0)
    val current get() = entries[position]
    val previous get() = entries.getOrNull(position - 1)
    val next get() = entries.getOrNull(position + 1)
    fun record(value: Preferences) {
        val look = ThemeFiles.snapshot(value)
        if (current == look) return
        while (entries.lastIndex > position) entries.removeAt(entries.lastIndex)
        entries.add(look)
        if (entries.size > 31) entries.removeAt(0)
        position = entries.lastIndex
    }
    fun step(forward: Boolean): Preferences {
        position = (position + if (forward) 1 else -1).coerceIn(0,entries.lastIndex)
        return current
    }
}

// Keep a transient, downscaled copy of the outgoing settings screen only
// while applying a theme. The keyboard window is never captured.
class ThemeReveal(private val view: View) {
    private var old: Bitmap? = null
    private var running: ValueAnimator? = null
    fun clear() {
        running?.cancel()
        old = null
    }
    private var origin: Pair<Float,Float>? = null
    fun capture(point: Pair<Float,Float>?) {
        origin = point
        clear()
        if (!ValueAnimator.areAnimatorsEnabled() || !view.isLaidOut || view.width <= 0 || view.height <= 0) return
        val scale = minOf(1f,1440f / maxOf(view.width,view.height))
        old = try {
            val bitmap = Bitmap.createBitmap((view.width * scale).toInt().coerceAtLeast(1),
                (view.height * scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap).apply { scale(scale,scale) })
            bitmap
        } catch (_: RuntimeException) {
            // Software canvases cannot render some hardware-backed images.
            null
        }
    }
    fun play() {
        val bitmap = old ?: return
        old = null
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        val x = origin?.let { (it.first - location[0]).coerceIn(0f,view.width.toFloat()) } ?: view.width * .5f
        val y = origin?.let { (it.second - location[1]).coerceIn(0f,view.height.toFloat()) } ?: view.height * .32f
        val radius = hypot(maxOf(x,view.width - x),maxOf(y,view.height - y)) + 1f
        val overlay = object : BitmapDrawable(view.resources,bitmap) {
            private val mask = Path()
            fun expand(progress: Float) {
                mask.rewind()
                mask.addCircle(x,y,radius * progress,Path.Direction.CW)
                invalidateSelf()
            }
            override fun draw(canvas: Canvas) {
                val saved = canvas.save()
                canvas.clipOutPath(mask)
                super.draw(canvas)
                canvas.restoreToCount(saved)
            }
        }
        overlay.setBounds(0,0,view.width,view.height)
        overlay.paint.isFilterBitmap = true
        view.overlay.add(overlay)
        running = ValueAnimator.ofFloat(0f,1f).apply {
            duration = 440
            interpolator = DecelerateInterpolator()
            addUpdateListener { overlay.expand(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    view.overlay.remove(overlay)
                    running = null
                }
            })
            start()
        }
    }
}

// Quantize a small sample into RGB buckets, then keep visually distinct seeds.
internal fun photoSeeds(pixels: IntArray): List<Int> {
    val counts = IntArray(512)
    val colors = IntArray(512)
    for (rgb in pixels) {
        val bucket = ((rgb ushr 15) and 448) or ((rgb ushr 10) and 56) or ((rgb ushr 5) and 7)
        counts[bucket]++
        colors[bucket] = rgb or 0xff000000.toInt()
    }
    val seeds = mutableListOf<Int>()
    for (i in counts.indices.filter { counts[it] > 0 }.sortedByDescending { counts[it] }) {
        val rgb = colors[i]
        if (seeds.all { other ->
            var distance = 0
            for (shift in 0..16 step 8) {
                val delta = ((rgb ushr shift) and 255) - ((other ushr shift) and 255)
                distance += delta * delta
            }
            distance >= 48 * 48
        }) seeds.add(rgb)
        if (seeds.size == 6) break
    }
    return seeds
}
