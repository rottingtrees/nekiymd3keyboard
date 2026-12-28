package dev.neki

internal class CatRound private constructor(val count: Int, val original: Int, val misses: Int, val last: Int) {
    constructor() : this(3, (0 until 3).random(), 0, -1)
    val won get() = count == 6

    fun tap(index: Int): CatRound {
        if (won || index !in 0 until count) return this
        if (index != original) return CatRound(count, original, misses + 1, index)
        return CatRound(count + 1, (0..count).random(), misses, -1)
    }
}
