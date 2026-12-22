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
    private val centers = buildMap<Char,Knot> {
        for (layout in listOf(english,russian)) layout.forEachIndexed { y,row ->
            val inset = if (y != 2) 0f else if (layout == russian) 1.18f else 1.45f
            row.forEachIndexed { i,c -> put(c,Knot(11f*(i+inset+.5f)/(row.length+2*inset),y.toFloat())) }
        }
        put('ё',getValue('е'))
        put('ъ',getValue('ь'))
    }
    fun center(c: Char) = centers[c.lowercaseChar()]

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

    fun decode(trace: List<Knot>, ru: Boolean, index: WordIndex, personal: Set<String>): List<String> {
        if (trace.size < 2) return emptyList()
        val raw = FloatArray(48)
        val length = sample(trace,raw)
        if (length < .65f) return emptyList()
        val template = FloatArray(raw.size)
        val points = ArrayList<Knot>(24)
        val best = ArrayList<Pair<String,Float>>(4)
        fun score(word: String,prior: Float) {
            if (word.length !in 2..24 || (word.first() in 'a'..'z') == ru) return
            val finish = center(word.last())?.distance(trace.last()) ?: return
            if (finish > 1.34f) return
            val first = center(word.first())?.distance(trace.first()) ?: return
            if (first > 1.28f) return
            points.clear()
            for (c in word) {
                if ((c in 'a'..'z') == ru) return
                val point = center(c) ?: return
                if (point != points.lastOrNull()) points.add(point)
            }
            if (points.size < 2) return
            val model = sample(points,template)
            if (model > length*2+2 || model < length*.4f) return
            var error = 0f
            for (i in raw.indices) {
                val diff = raw[i]-template[i]
                error += diff*diff
            }
            val cost = error/24f + .38f*(first*first+finish*finish) +
                .14f*abs(model-length)/(length+1f) + prior
            if (cost > 2.25f || (best.size == 3 && best.last().second <= cost)) return
            if (best.any { it.first == word }) return
            val slot = best.indexOfFirst { it.second > cost }
            best.add(if (slot < 0) best.size else slot,word to cost)
            if (best.size > 3) best.removeAt(3)
        }
        for (word in personal) score(word,-.08f)
        for ((initial,groups) in index.byEndpoints) {
            if ((initial in 'a'..'z') == ru) continue
            val origin = center(initial) ?: continue
            if (origin.distance(trace.first()) > 1.28f) continue
            for ((end,words) in groups) {
                if ((center(end) ?: continue).distance(trace.last()) > 1.34f) continue
                for (word in words) score(word,.14f * index.rank.getValue(word)/index.rank.size)
            }
        }
        return best.map { it.first }
    }
}
