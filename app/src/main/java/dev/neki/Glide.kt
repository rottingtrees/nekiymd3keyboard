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
    private const val LONG_TRACE = 21f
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
    internal fun append(samples: MutableList<Knot>, point: Knot, release: Boolean = false) {
        // ACTION_UP can repeat the last move with subpixel drift. A duplicate
        // endpoint hides the lift-off flick from filtered() and changes smoothing.
        if (release && samples.size >= 2 && samples.last().distance(point) < .04f) return
        if (samples.size == 384) {
            // Prefer a turn over its straight neighbour. Keep both endpoints,
            // including the last sample just before the new finger position.
            val turns = turningPoints(samples,.40f)
            var write = 1
            for (i in 1 until samples.lastIndex step 2) {
                samples[write++] = samples[if (turns[i]) i else i+1]
            }
            samples[write++] = samples.last()
            samples.subList(write,samples.size).clear()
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

    // A short out-and-back entirely inside the release key adds distance
    // without visiting a letter. Only trim when both halves retrace each
    // other, so a closed circle or a turn toward a neighbour stays intact.
    private fun trimRetrace(trace: List<Knot>): List<Knot> {
        val last = trace.lastIndex
        if (last < 5 || trace[last-1].distance(trace[last]) > .44f) return trace
        for (half in minOf(6,(last-1)/2) downTo 2) {
            val start = last - 2*half
            if (trace[start].distance(trace[last]) > .08f) continue
            var travel = 0f
            var valid = true
            for (i in 1..half) {
                val point = trace[start+i]
                if (point.distance(trace[last]) > .44f || point.distance(trace[last-i]) > .09f) {
                    valid = false
                    break
                }
                travel += point.distance(trace[start+i-1])
            }
            if (valid && travel > .50f) return trace.subList(0,start+1)
        }
        return trace
    }

    // Smooth dense motion samples without changing the first/last key or sparse turns.
    private fun filtered(path: List<Knot>): List<Knot> {
        if (path.size < 8) return path
        // On sparse swipes a single sample can be the entire turn. Dense
        // traces often reverse briefly from jitter, so keep smoothing them.
        var distance = 0f
        for (i in 1 until path.size) distance += path[i-1].distance(path[i])
        val sparse = distance > .54f * path.lastIndex
        val radius = if (sparse) .40f else .62f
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
            if (a.distance(p) > radius || p.distance(b) > radius ||
                sparse && (p.x-a.x)*(b.x-p.x) + (p.y-a.y)*(b.y-p.y)*2.1f < 0f) p
            else {
                val x = (a.x + 2*p.x + b.x)*.25f
                val y = (a.y + 2*p.y + b.y)*.25f
                if (x == p.x && y == p.y) p else Knot(x,y)
            }
        }
    }

    // Sample once for the finger trace. Compare each candidate as it is sampled,
    // stopping as soon as its partial squared error cannot reach the shortlist.
    private inline fun sample(count: Int, length: Float, point: (Int) -> Knot, samples: Int = 24,
                              visit: (Int,Float,Float) -> Unit) {
        var edge = 1
        var a = point(0)
        var b = point(1)
        var start = 0f
        var segment = a.distance(b)
        for (i in 0 until samples) {
            val target = length*i/(samples-1)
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
               learned: Set<String> = emptySet(), context: List<String> = emptyList(),
               related: List<String> = emptyList(),
               preferences: Map<String,List<String>> = emptyMap()): List<String> {
        val layout = index.layout
        fun center(c: Char) = if (layout == null) Glide.center(c) else layout.center(c)
        fun accepts(c: Char) = if (layout == null) (c in 'a'..'z') != ru else layout.center(c) != null
        if (trace.size < 2) return emptyList()
        val raw = FloatArray(48)
        val loop = if (layout != null && trace.size >= 5) findLoops(trace,layout) else null
        val path = filtered(loop?.path ?: trimRetrace(trace))
        var length = 0f
        for (i in 1 until path.size) length += path[i].distance(path[i-1])
        if (!length.isFinite()) return emptyList()
        if (length < .65f) return listOfNotNull(layout?.let { traceLetters(trace,it) })
        // Long paths lose detail in the 24-point pass. Give the finer
        // alignment two more candidates without widening short gestures.
        val wide = length >= LONG_TRACE && (layout?.language == Language.RU || layout?.language == Language.EN)
        val capacity = if (loop != null) 8 else if (wide) 5 else 3
        val best = ArrayList<Pair<String,Float>>(capacity + 1)
        // A periodic gesture deliberately revisits the same turns. Crossed keys
        // between turns must not inflate the repeated unit on fast swipes.
        if (layout != null && loop == null && trace.size >= 4) {
            val literal = traceLetters(trace,layout,turnsOnly = true)
            if (literal != null && literal.length >= 4 && literal.length < 64) {
                for (period in 2..literal.length / 2) {
                    if ((period until literal.length).all { literal[it] == literal[it-period] }) {
                        // Leave room for two alternatives if the gesture was ambiguous.
                        best.add(literal to -1f)
                        break
                    }
                }
            }
        }
        sample(path.size,length,{ path[it] }) { i,x,y ->
            raw[i] = x
            raw[i+1] = y
        }
        // A looser shape match is only used when the normal shortlist is empty.
        val limit = if (layout == null) 2.25f else 3.25f
        val origin = path.first()
        val destination = path.last()
        // Preserve phrase order when two spellings have identical paths
        // (e.g. to/too). Corpus pairs are weaker than explicit continuations.
        val boosts = if (context.isEmpty() && related.isEmpty()) emptyMap() else buildMap {
            for (i in 0 until minOf(6,context.size)) put(context[i],.16f - .02f*i)
            for (i in 0 until minOf(3,related.size)) if (related[i] !in this) put(related[i],.05f - .01f*i)
        }
        fun score(word: String,prior: Float, model: Float, endpointCost: Float) {
            if (word.length !in 2..24) return
            if (model <= 0f || model > length*2+2 || model < length*.4f) return
            val boost = boosts[word] ?: 0f
            val base = endpointCost + prior - boost + .19f*abs(model-length)/(length+1f)
            val budget = ((if (best.size == capacity) best.last().second else limit) - base)*24f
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
            if (cost > limit || (best.size == capacity && best.last().second <= cost)) return
            if (best.any { it.first == word }) return
            val slot = best.indexOfFirst { it.second > cost }
            best.add(if (slot < 0) best.size else slot,word to cost)
            if (best.size > capacity) best.removeAt(capacity)
        }
        // The initial key is anchored by the touch handler. The release point
        // can drift during lift-off, so let the complete path outweigh it.
        val releaseWeight = when (layout?.language) {
            Language.RU, Language.EN -> .10f
            else -> .28f
        }
        fun endpointCost(start: Float, end: Float) = .28f*start*start + releaseWeight*end*end
        fun endpoints(first: Char,last: Char): Float? {
            val start = center(first)?.distance(origin) ?: return null
            if (start > 1.28f) return null
            val end = center(last)?.distance(destination) ?: return null
            if (end > 1.5f) return null
            return endpointCost(start,end)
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
                buckets.add(endpointCost(start,finish) to bucket)
            }
        }
        buckets.sortBy { it.first }
        val custom = personal.isNotEmpty() || learned.isNotEmpty()
        val maxBoost = if (boosts.isEmpty()) 0f else .16f
        for ((cost,bucket) in buckets) {
            if (best.size == capacity && cost - maxBoost >= best.last().second) break
            for (i in bucket.words.indices) {
                val word = bucket.words[i]
                if (!custom || word !in personal && word !in learned)
                    score(word,bucket.priority[i],bucket.length[i],cost)
            }
        }
        if (layout == null) return best.map { it.first }
        if (best.isEmpty() || best.first().second > 2.25f) {
            val letters = traceLetters(trace,layout)
            return (best.take(2).map { it.first } + listOfNotNull(letters)).distinct()
        }
        while (best.last().second > 2.25f) best.removeAt(best.lastIndex)
        val top = best.first()
        if (best.size == 1) return listOf(top.first)
        if (top.second == -1f) return best.take(3).map { it.first }
        // Keep the original cost scale for the dedicated reflexive ending check.
        val reflexive = layout.language == Language.RU && (0 until minOf(3,best.size)).any {
            val word = best[it].first
            word.endsWith("лось") || word.endsWith("лись") || word.endsWith("лась")
        }
        if (!reflexive && length >= 8f && top.second >= 0f &&
            (layout.language == Language.RU || layout.language == Language.EN)) {
            align(best,path,length,layout)
        }
        // Equal paths can have more than three spellings. Resolve deliberate
        // loops before truncating, without letting a distant word win.
        if (loop != null) {
            val match = best.indexOfFirst { (word,cost) ->
                cost <= best.first().second + .35f && loop.matches(word)
            }
            if (match >= 0) {
                if (match > 0) best.add(0,best.removeAt(match))
                return best.take(3).map { it.first }
            }
        }
        while (best.size > 3) best.removeAt(best.lastIndex)
        val result = resolveEndings(best,path,layout)
        // A small loop over a doubled key is stronger evidence than frequency.
        if (loop != null) {
            val i = result.indexOfFirst { loop.matches(it,allowExtra = true) }
            if (i > 0) result.add(0,result.removeAt(i))
            if (i >= 0) return result
        }
        // Apply explicit choices only to close alternatives. Keep a strong
        // contextual match or a resolved grammatical ending in first place.
        if (preferences.isNotEmpty() && result.first() == best.first().first && result.first() !in context) {
            val choices = preferences[result.first()] ?: return result
            for (choice in choices) {
                val i = result.indexOf(choice)
                if (i > 0 && best[i].second-best[0].second <= .09f) {
                    result.add(0,result.removeAt(i))
                    break
                }
            }
        }
        return result
    }

    private class Loops(val path: List<Knot>,val keys: String) {
        fun matches(word: String,allowExtra: Boolean = false): Boolean {
            var next = 0
            for (i in 1 until word.length) {
                if (word[i] != word[i-1]) continue
                if (next < keys.length && word[i] == keys[next]) next++
                else if (!allowExtra) return false
            }
            return next == keys.length
        }
    }

    // Collapse a small closed turn before comparing word paths. Otherwise
    // the extra distance distorts the entire trace, especially on short words.
    private fun findLoops(trace: List<Knot>,layout: LetterLayout): Loops? {
        var collapsed: ArrayList<Knot>? = null
        var keys = ""
        var copied = 0
        for (start in 0 until trace.size-4) {
            if (start < copied) continue
            val origin = trace[start]
            var left = origin.x
            var right = left
            var top = origin.y
            var bottom = top
            var area = 0f
            for (end in start+1..minOf(trace.lastIndex,start+32)) {
                val p = trace[end]
                left = minOf(left,p.x)
                right = maxOf(right,p.x)
                top = minOf(top,p.y)
                bottom = maxOf(bottom,p.y)
                val width = right-left
                val height = (bottom-top)*1.45f
                if (width > 1.1f || height > 1.1f) break
                val prev = trace[end-1]
                area += (prev.x-origin.x)*(p.y-origin.y) - (prev.y-origin.y)*(p.x-origin.x)
                if (end-start < 4 || width < .50f || height < .50f ||
                    minOf(width,height) < .64f*maxOf(width,height)) continue
                if (end-start == 4) {
                    // A circle sampled at quarter turns can cover only half its
                    // bounding box. Require opposite points to share a midpoint
                    // and comparable diameters to reject a backtrack or a hook.
                    if (origin.distance(p) > .09f || abs(area)*1.45f < width*height*.91f) continue
                    val a = trace[start+1]
                    val b = trace[start+2]
                    val c = trace[start+3]
                    val u = origin.distance(b)
                    val v = a.distance(c)
                    if (minOf(u,v) < .72f*maxOf(u,v) ||
                        abs(origin.x+b.x-a.x-c.x) > .18f || abs(origin.y+b.y-a.y-c.y) > .13f) continue
                } else if (abs(area)*1.45f < width*height*1.31f) continue
                // Sparse arcs need tighter closure to distinguish a loop from a turn.
                val closure = if (end-start < 7) .13f else .23f
                if (origin.distance(p) > closure) continue
                val center = Knot((left+right)*.5f,(top+bottom)*.5f)
                val row = layout.rows[(center.y+.5f).toInt().coerceIn(0,layout.rows.lastIndex)]
                val key = row.minBy { abs(layout.center(it)!!.x-center.x) }
                val target = layout.center(key)!!
                if (target.distance(center) > .32f) continue
                val path = collapsed ?: ArrayList<Knot>(trace.size).also { collapsed = it }
                for (i in copied until start) path.add(trace[i])
                path.add(target)
                keys += key
                copied = end+1
                break
            }
        }
        val path = collapsed ?: return null
        for (i in copied until trace.size) path.add(trace[i])
        return if (path.size >= 2) Loops(path,keys) else null
    }

    // Rounded turns shorten parts of the trace unevenly. Align just the
    // finalists, allowing small changes in speed without skipping a turn.
    private fun align(best: ArrayList<Pair<String,Float>>, path: List<Knot>, length: Float, layout: LetterLayout) {
        // Keep the alignment window near 11% of the trace. Give the
        // coarse pass less weight when it spans almost a key per sample.
        val long = length >= LONG_TRACE
        val n = if (long) 64 else 48
        val band = if (long) 7 else 5
        val coarseWeight = if (long) .16f else .26f
        val trace = FloatArray(n*2)
        sample(path.size,length,{ path[it] },n) { i,x,y -> trace[i] = x; trace[i+1] = y }
        val row = FloatArray(n+1)
        for (k in best.indices) {
            val (word,score) = best[k]
            val model = pathLength(word,layout)
            row.fill(Float.POSITIVE_INFINITY)
            row[0] = 0f
            sample(word.length,model,{ layout.center(word[it])!! },n) { i,x,y ->
                val from = maxOf(0,i/2-band)
                val to = minOf(n-1,i/2+band)
                var diagonal = row[from]
                row[from] = Float.POSITIVE_INFINITY
                for (j in from..to) {
                    val dx = trace[2*j]-x
                    val dy = trace[2*j+1]-y
                    val above = row[j+1]
                    row[j+1] = dx*dx + dy*dy + minOf(diagonal,.08f + minOf(above,row[j]))
                    diagonal = above
                }
            }
            val shortfall = maxOf(0f,length-model)/length
            best[k] = word to (score*coarseWeight + row[n]/n + shortfall*.75f)
        }
        best.sortBy { it.second }
    }

    // Global path similarity can hide a short turn at the end of a long verb.
    // Compare the two actual vowel keys in the final part of the gesture.
    private fun resolveEndings(matches: List<Pair<String,Float>>, path: List<Knot>, layout: LetterLayout): MutableList<String> {
        val result = matches.mapTo(ArrayList(3)) { it.first }
        val top = result.first()
        if (layout.language != Language.RU || result.size < 2 || top.length < 6 ||
            !(top.endsWith("лось") || top.endsWith("лись") || top.endsWith("лась"))) return result
        val pos = top.length-3
        fun alternative(word: String) = word.length == top.length && word.regionMatches(0,top,0,pos) &&
            word.endsWith("сь") && word[pos] in "оаи"
        if ((1..result.lastIndex).none { alternative(result[it]) }) return result
        val start = layout.center('л') ?: return result
        val finish = layout.center('с') ?: return result
        val last = layout.center('ь') ?: return result
        val turns = turningPoints(path,.08f)
        fun distance(word: String): Float {
            val vowel = layout.center(word[pos]) ?: return Float.MAX_VALUE
            val offset = last.distance(finish)+finish.distance(vowel)
            val span = start.distance(vowel)+1f
            var travelled = 0f
            var minimum = Float.MAX_VALUE
            for (i in path.lastIndex downTo 0) {
                if (i < path.lastIndex) travelled += path[i].distance(path[i+1])
                if (travelled > offset+span) break
                val passing = !turns[i] && path[i].distance(path[i-1]) < .8f
                val score = path[i].distance(vowel)+.12f*abs(travelled-offset) + if (passing) .39f else 0f
                minimum = minOf(minimum,score)
            }
            return minimum
        }
        var winner = 0
        var score = distance(top)
        for (i in 1..result.lastIndex) {
            val other = result[i]
            if (!alternative(other)) continue
            val cost = distance(other) + (matches[i].second-matches[0].second)
            if (cost+.15f < score) {
                score = cost
                winner = i
            }
        }
        if (winner > 0) result.add(0,result.removeAt(winner))
        return result
    }

    // Preserve turns, not every key crossed on a straight segment. Sparse
    // samples already represent individual positions. Work in layout units.
    internal fun traceLetters(trace: List<Knot>, layout: LetterLayout, turnsOnly: Boolean = false): String? {
        if (trace.size < 2 || trace.any { !it.x.isFinite() || !it.y.isFinite() }) return null
        val keep = turningPoints(trace,.40f)
        val text = StringBuilder()
        for (i in trace.indices) {
            if (!keep[i] && (turnsOnly || trace[i].distance(trace[i-1]) < .8f || trace[i].distance(trace[i+1]) < .8f)) continue
            val point = trace[i]
            val row = layout.rows[(point.y+.5f).toInt().coerceIn(0,layout.rows.lastIndex)]
            val letter = row.minBy { abs(layout.center(it)!!.x-point.x) }
            if (text.lastOrNull() != letter) text.append(letter)
            if (text.length == 64) break
        }
        return text.toString().takeIf { it.length >= 2 }
    }

    private fun turningPoints(trace: List<Knot>, tolerance: Float): BooleanArray {
        val keep = BooleanArray(trace.size)
        keep[0] = true
        keep[trace.lastIndex] = true
        fun simplify(a: Int,b: Int,depth: Int) {
            if (b <= a+1 || depth == 0) return
            val start = trace[a]
            val dx = trace[b].x-start.x
            val dy = (trace[b].y-start.y)*1.45f
            val square = (dx*dx+dy*dy).coerceAtLeast(.0001f)
            var farthest = tolerance*tolerance
            var pivot = -1
            for (i in a+1 until b) {
                val x = trace[i].x-start.x
                val y = (trace[i].y-start.y)*1.45f
                val t = ((x*dx+y*dy)/square).coerceIn(0f,1f)
                val error = (x-t*dx)*(x-t*dx)+(y-t*dy)*(y-t*dy)
                if (error > farthest) { farthest = error; pivot = i }
            }
            if (pivot < 0) return
            keep[pivot] = true
            simplify(a,pivot,depth-1)
            simplify(pivot,b,depth-1)
        }
        // A reversal along a straight row has zero perpendicular error.
        // Split at a U-turn before simplifying the remaining curves.
        var begin = 0
        for (i in 1 until trace.lastIndex) {
            val a = trace[i-1]
            val b = trace[i]
            val c = trace[i+1]
            val dot = (b.x-a.x)*(c.x-b.x)+(b.y-a.y)*(c.y-b.y)
            // Dense samples on adjacent keys have tiny vectors even at a full reversal.
            val reversal = dot < 0f && dot < -.65f * a.distance(b) * b.distance(c)
            if ((dot < -.015f || reversal) && b.distance(trace[begin]) > tolerance) {
                keep[i] = true
                simplify(begin,i,32)
                begin = i
            }
        }
        simplify(begin,trace.lastIndex,32)
        return keep
    }
}
