package dev.neki

import androidx.compose.runtime.*
import androidx.datastore.preferences.core.Preferences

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
