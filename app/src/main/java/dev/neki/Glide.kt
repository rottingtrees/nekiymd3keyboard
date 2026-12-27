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

    // Decimate old samples instead of dropping every subsequent bend on high-rate screens.
    internal fun append(samples: MutableList<Knot>, point: Knot) {
        if (samples.size == 384) {
            for (i in 1..191) samples[i] = samples[i*2]
            samples.subList(192,384).clear()
        }
        samples.add(point)
    }

    internal fun pathLength(word: String, layout: LetterLayout? = null): Float {
        fun center(c: Char) = if (layout == null) Glide.center(c) else layout.center(c)
        var last = center(word.first()) ?: return 0f
        var total = 0f
        for (i in 1 until word.length) {
            val next = center(word[i]) ?: return 0f
            total += next.distance(last)
            last = next
        }
        return total
    }

    // Smooth dense motion samples without changing the first/last key or sparse turns.
    private fun filtered(path: List<Knot>): List<Knot> {
        if (path.size < 8) return path
        return List(path.size) { i ->
            val p = path[i]
            if (i == 0) return@List p
            if (i == path.lastIndex) {
                val prev = path[i-1]
                val earlier = path[i-2]
                // Lift-off can add a short sideways flick. Retain deliberate straight endings.
                val dx = p.x-prev.x
                val dy = p.y-prev.y
                if (earlier.distance(prev) < .65f && prev.distance(p) < 1.3f && dx*(prev.x-earlier.x)+dy*(prev.y-earlier.y) <= 0f)
                    return@List Knot(prev.x+.35f*dx,prev.y+.35f*dy)
                return@List p
            }
            val a = path[i-1]
            val b = path[i+1]
            if (a.distance(p) > .62f || p.distance(b) > .62f) p
            else Knot((a.x + 2*p.x + b.x)*.25f,(a.y + 2*p.y + b.y)*.25f)
        }
    }

    // Sample once for the finger trace. Compare each candidate as it is sampled,
    // stopping as soon as its partial squared error cannot make the top three.
    private inline fun sample(count: Int, length: Float, point: (Int) -> Knot,
                              visit: (Int,Float,Float) -> Unit) {
        var edge = 1
        var a = point(0)
        var b = point(1)
        var start = 0f
        var segment = a.distance(b)
        for (i in 0 until 24) {
            val target = length*i/23
            while (edge < count-1 && (start+segment < target || segment == 0f)) {
                start += segment
                a = b
                b = point(++edge)
                segment = a.distance(b)
            }
            val t = if (segment == 0f) 1f else ((target-start)/segment).coerceIn(0f,1f)
            visit(2*i,a.x+(b.x-a.x)*t,(a.y+(b.y-a.y)*t)*1.45f)
        }
    }

    fun decode(trace: List<Knot>, ru: Boolean, index: WordIndex, personal: Set<String>,
               learned: Set<String> = emptySet(), context: List<String> = emptyList()): List<String> {
        val layout = index.layout
        fun center(c: Char) = if (layout == null) Glide.center(c) else layout.center(c)
        fun accepts(c: Char) = if (layout == null) (c in 'a'..'z') != ru else layout.center(c) != null
        if (trace.size < 2) return emptyList()
        val raw = FloatArray(48)
        val path = filtered(trace)
        var length = 0f
        for (i in 1 until path.size) length += path[i].distance(path[i-1])
        if (!length.isFinite() || length < .65f) return emptyList()
        sample(path.size,length,{ path[it] }) { i,x,y ->
            raw[i] = x
            raw[i+1] = y
        }
        val best = ArrayList<Pair<String,Float>>(4)
        val origin = trace.first()
        val destination = path.last()
        val contextWords = context.take(6).toSet()
        fun score(word: String,prior: Float, model: Float, endpointCost: Float) {
            if (word.length !in 2..24) return
            if (model <= 0f || model > length*2+2 || model < length*.4f) return
            val boost = if (word in contextWords) .16f else 0f
            val base = endpointCost + prior - boost + .19f*abs(model-length)/(length+1f)
            val budget = ((if (best.size == 3) best.last().second else 2.25f) - base)*24f
            if (budget <= 0f) return
            var error = 0f
            sample(word.length,model,{ center(word[it]) ?: return }) { i,x,y ->
                val dx = raw[i] - x
                val dy = raw[i+1] - y
                val direct = dx*dx + dy*dy
                var local = direct
                // Rounded corners shift the time at which a bend is reached.
                if (i in 2..44 && direct > .06f) {
                    val ax = raw[i-2]-x
                    val ay = raw[i-1]-y
                    val bx = raw[i+2]-x
                    val by = raw[i+3]-y
                    local = minOf(direct,ax*ax+ay*ay+.06f,bx*bx+by*by+.06f)
                }
                error += .32f*direct + .68f*local
                if (error > budget) return
            }
            val cost = error/24f + base
            if (cost > 2.25f || (best.size == 3 && best.last().second <= cost)) return
            if (best.any { it.first == word }) return
            val slot = best.indexOfFirst { it.second > cost }
            best.add(if (slot < 0) best.size else slot,word to cost)
            if (best.size > 3) best.removeAt(3)
        }
        fun endpoints(first: Char,last: Char): Float? {
            val start = center(first)?.distance(origin) ?: return null
            if (start > 1.28f) return null
            val end = center(last)?.distance(destination) ?: return null
            if (end > 1.5f) return null
            return .28f*(start*start + end*end)
        }
        fun local(word: String,prior: Float) {
            if (word.length !in 2..24 || !accepts(word.first())) return
            val cost = endpoints(word.first(),word.last()) ?: return
            score(word,prior,pathLength(word,layout),cost)
        }
        for (word in personal) local(word,-.08f)
        for (word in learned) if (word !in personal) local(word,-.05f)
        // Visit the closest endpoint pairs first to tighten the early exit budget.
        val buckets = ArrayList<Pair<Float,WordIndex.Bucket>>()
        for ((initial,groups) in index.byEndpoints) {
            if (!accepts(initial)) continue
            val start = (center(initial) ?: continue).distance(origin)
            if (start > 1.28f) continue
            for ((end,bucket) in groups) {
                val finish = (center(end) ?: continue).distance(destination)
                if (finish > 1.5f) continue
                buckets.add(.28f*(start*start + finish*finish) to bucket)
            }
        }
        buckets.sortBy { it.first }
        val custom = personal.isNotEmpty() || learned.isNotEmpty()
        val maxBoost = if (contextWords.isEmpty()) 0f else .16f
        for ((cost,bucket) in buckets) {
            if (best.size == 3 && cost - maxBoost >= best.last().second) break
            for (i in bucket.words.indices) {
                val word = bucket.words[i]
                if (!custom || word !in personal && word !in learned)
                    score(word,bucket.priority[i],bucket.length[i],cost)
            }
        }
        return best.map { it.first }
    }
}
