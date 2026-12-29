package dev.neki

// All particles in a burst share a lifetime. The oldest always expires first.
internal class ParticlePool<T : Any>(private val lifetime: Long, private val capacity: Int, private val create: () -> T) {
    private var slots = arrayOfNulls<Any>(minOf(capacity,64))
    private var starts = LongArray(slots.size)
    private var head = 0
    private var allocated = 0
    var count = 0
        private set

    fun expire(now: Long) {
        while (count > 0 && now - starts[head] >= lifetime) {
            // Keep live objects followed by reusable ones in a single ring.
            // Only grow when the number simultaneously visible reaches a new peak.
            if (allocated < slots.size) {
                slots[(head + allocated) % slots.size] = slots[head]
                slots[head] = null
            }
            head = (head + 1) % slots.size
            count--
        }
    }

    fun acquire(now: Long): T? {
        expire(now)
        if (count == capacity) return null
        if (count == slots.size) {
            // Grow only when every slot is live. Unwrap in birth order so
            // expiry and reuse remain chronological after a dense burst.
            val size = minOf(capacity, count * 2)
            val more = arrayOfNulls<Any>(size)
            val times = LongArray(size)
            for (i in 0 until count) {
                val source = (head + i) % count
                more[i] = slots[source]
                times[i] = starts[source]
            }
            slots = more
            starts = times
            head = 0
        }
        val index = (head + count++) % slots.size
        starts[index] = now
        @Suppress("UNCHECKED_CAST")
        return (slots[index] as T?) ?: create().also { slots[index] = it; allocated++ }
    }

    @Suppress("UNCHECKED_CAST")
    operator fun get(i: Int): T = slots[(head + i) % slots.size] as T
}

// Ease into the last 25% of available space instead of clipping at the edge.
internal fun particleAxis(start: Float, delta: Float, extent: Float, radius: Float): Float {
    val inset = minOf(radius,extent / 2f)
    val origin = start.coerceIn(inset,extent-inset)
    val room = if (delta < 0f) origin-inset else extent-inset-origin
    val excess = kotlin.math.abs(delta) - room*.75f
    if (excess <= 0f) return origin+delta
    val tail = room*.25f
    val distance = room - tail*tail/(tail+excess)
    return if (delta < 0f) origin-distance else origin+distance
}

internal fun burstCount(requested: Int, saver: Boolean) = if (saver) minOf(4,requested) else requested
