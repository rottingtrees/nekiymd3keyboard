package dev.neki

import kotlin.math.abs
import kotlin.math.sqrt

internal val english = listOf("qwertyuiop","asdfghjkl","zxcvbnm")
val russian = listOf("йцукенгшщзх","фывапролджэ","ячсмитьбю")

data class Knot(val x: Float,val y: Float) {
    fun distance(other: Knot): Float {
        val dx = x - other.x
        val dy = (y - other.y) * 1.45f
        return sqrt(dx*dx + dy*dy)
    }
}

// Coordinates use the full letter row as the unit of width, so a resized
// keyboard and the one-handed layout share the same word index.
object Glide {
    // Avoid boxing a Cyrillic character on each candidate lookup.
    private val centers = arrayOfNulls<Knot>('ё'.code + 1)
    private val pitches = FloatArray(centers.size)
    init {
        for (layout in listOf(english,russian)) layout.forEachIndexed { y,row ->
            val inset = if (y != 2) 0f else if (layout == russian) 1.18f else 1.45f
            val pitch = 11f/(row.length + 2*inset)
            row.forEachIndexed { i,c ->
                pitches[c.code] = pitch
                centers[c.code] = Knot(pitch*(i+inset+.5f),y.toFloat())
            }
        }
        centers['ё'.code] = centers['е'.code]
        centers['ъ'.code] = centers['ь'.code]
        pitches['ё'.code] = pitches['е'.code]
        pitches['ъ'.code] = pitches['ь'.code]
    }
    fun center(c: Char) = centers.getOrNull(c.lowercaseChar().code)
    fun pitch(c: Char) = pitches.getOrNull(c.lowercaseChar().code)?.takeIf { it > 0f } ?: 1f

    // Uniform arc-length sampling makes scores independent of finger speed.
    private fun sample(path: List<Knot>, out: FloatArray): Float {
        var length = 0f
        for (i in 1 until path.size) length += path[i].distance(path[i-1])
        if (length < .01f) return 0f
        var edge = 1
        var start = 0f
        var segment = path[0].distance(path[1])
        for (i in 0 until out.size/2) {
            val target = length*i/(out.size/2-1)
            while (edge < path.lastIndex && (start+segment < target || segment == 0f)) {
                start += segment
                edge++
                segment = path[edge-1].distance(path[edge])
            }
            val t = if (segment == 0f) 1f else ((target-start)/segment).coerceIn(0f,1f)
            val a = path[edge-1]
            val b = path[edge]
            out[2*i] = a.x+(b.x-a.x)*t
            out[2*i+1] = (a.y+(b.y-a.y)*t)*1.45f
        }
        return length
    }

    fun decode(trace: List<Knot>, ru: Boolean, index: WordIndex, personal: Set<String>,
               learned: Set<String> = emptySet(), context: List<String> = emptyList()): List<String> {
        if (trace.size < 2) return emptyList()
        val raw = FloatArray(48)
        val length = sample(trace,raw)
        if (length < .65f) return emptyList()
        val template = FloatArray(raw.size)
        val points = ArrayList<Knot>(24)
        val best = ArrayList<Pair<String,Float>>(4)
        val origin = trace.first()
        val destination = trace.last()
        val contextWords = context.take(6).toSet()
        fun score(word: String,prior: Float) {
            if (word.length !in 2..24 || (word.first() in 'a'..'z') == ru) return
            val finish = center(word.last())?.distance(destination) ?: return
            if (finish > 1.34f) return
            val first = center(word.first())?.distance(origin) ?: return
            if (first > 1.28f) return
            val boost = if (word in contextWords) .16f else 0f
            val minimum = .38f*(first*first+finish*finish) + prior - boost
            if (best.size == 3 && minimum >= best.last().second) return
            points.clear()
            for (c in word) {
                if ((c in 'a'..'z') == ru) return
                val point = center(c) ?: return
                if (point != points.lastOrNull()) points.add(point)
            }
            if (points.size < 2) return
            val model = sample(points,template)
            if (model > length*2+2 || model < length*.4f) return
            val base = minimum + .14f*abs(model-length)/(length+1f)
            val budget = ((if (best.size == 3) best.last().second else 2.25f) - base)*24f
            var error = 0f
            for (i in raw.indices) {
                val diff = raw[i]-template[i]
                error += diff*diff
                if (error > budget) return
            }
            val cost = error/24f + base
            if (cost > 2.25f || (best.size == 3 && best.last().second <= cost)) return
            if (best.any { it.first == word }) return
            val slot = best.indexOfFirst { it.second > cost }
            best.add(if (slot < 0) best.size else slot,word to cost)
            if (best.size > 3) best.removeAt(3)
        }
        for (word in personal) score(word,-.08f)
        for (word in learned) if (word !in personal) score(word,-.05f)
        for ((initial,groups) in index.byEndpoints) {
            if ((initial in 'a'..'z') == ru) continue
            val first = center(initial) ?: continue
            if (first.distance(origin) > 1.28f) continue
            for ((end,words) in groups) {
                if ((center(end) ?: continue).distance(destination) > 1.34f) continue
                for (word in words) {
                    if (word !in personal && word !in learned) {
                        score(word,.14f * index.rank.getValue(word)/index.rank.size)
                    }
                }
            }
        }
        return best.map { it.first }
    }
}
