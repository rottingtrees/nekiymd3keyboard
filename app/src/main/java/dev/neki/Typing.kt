package dev.neki

fun sentenceStart(before: String): Boolean {
    if (before.isEmpty() || before.endsWith('\n')) return true
    if (!before.last().isWhitespace()) return false
    return before.trimEnd().lastOrNull()?.let { it in ".!?…" } ?: true
}

fun doubleSpace(before: String, elapsed: Long) =
    elapsed in 0..400 && before.endsWith(' ') && before.dropLast(1).lastOrNull()?.isLetterOrDigit() == true

fun repeatDelay(count: Int, speed: Int = 100): Long {
    val base = (115L - count * 6L).coerceAtLeast(32L)
    return (base * 100 / speed.coerceIn(50, 175)).coerceAtLeast(20L)
}

// Defer dictionary work while a continuous burst is in progress.
class TypingCadence {
    private var previous = -1L
    private var consecutive = 0

    fun reset() {
        previous = -1L
        consecutive = 0
    }

    fun record(now: Long) {
        consecutive = if (previous >= 0 && now - previous in 0L..105L) consecutive + 1 else 1
        previous = now
    }

    fun hintDelay(normal: Long) = if (consecutive >= 3) maxOf(120L,normal) else normal
}

data class Correction(val original: String, val replacement: String, val before: String) {
    fun matches(context: String) = context.endsWith(before + replacement + " ")
}

// No unbounded wait for a previous finger. A second press settles the earlier
// ordinary tap. The original release is then ignored, even after cancellation.
class PressOrder {
    // Commit on down only when no long-press choice or drag can take over.
    fun immediate(fast: Boolean, label: String, alternatives: String, special: Boolean) =
        fast && !special && alternatives.isEmpty() && label.singleOrNull()?.isLetter() == true

    private var pending: Press? = null

    inner class Press(private val onOverlap: () -> Unit) {
        var open = true
            private set

        fun finish(commit: (() -> Unit)? = null) {
            if (!open) return
            open = false
            if (pending === this) pending = null
            commit?.invoke()
        }

        fun detach() {
            if (pending === this) pending = null
        }

        fun settle() = finish(onOverlap)
    }

    fun settle() = pending?.settle()

    fun begin(onOverlap: () -> Unit): Press {
        settle()
        return Press(onOverlap).also { pending = it }
    }
}

// A short suffix is enough for casing, suggestions and word boundaries.
// Some editors coalesce several selections into a single acknowledgement.
class EditorBuffer {
    var before: String? = null
        private set
    var cursor = -1
        private set
    var version = 0L
        private set
    private val expected = ArrayDeque<Int>()

    fun reset(position: Int, text: String?) {
        cursor = position
        before = text?.takeLast(LIMIT)
        expected.clear()
        version++
    }

    fun edit(removed: Int, inserted: String) {
        val old = before.orEmpty()
        before = (old.dropLast(removed) + inserted.takeLast(LIMIT)).takeLast(LIMIT)
        if (cursor >= 0) {
            cursor = (cursor - removed).coerceAtLeast(0) + inserted.length
            expected.addLast(cursor)
            if (expected.size > 64) expected.removeFirst()
        }
        version++
    }

    fun acknowledge(start: Int, end: Int): Boolean {
        if (start < 0 || start != end) return false
        val index = expected.indexOf(start)
        if (index >= 0) repeat(index + 1) { expected.removeFirst() }
        return index >= 0 || start == cursor
    }

    companion object { const val LIMIT = 160 }
}

fun canCorrect(before: String, word: String): Boolean {
    if (word.isEmpty()) return false
    val start = before.length - word.length
    if (start == 0) return true
    val delimiter = before[start - 1]
    return delimiter.isWhitespace() || delimiter in "«“(\""
}
