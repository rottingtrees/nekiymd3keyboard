package dev.neki

// Room, the preview and InputConnection must all split at the same UTF-16 boundary.
internal fun String.chunkEnd(start: Int, limit: Int = 32000): Int {
    require(start in indices && limit >= 2)
    val end = start + minOf(length - start,limit)
    return if (end < length && this[end-1].isHighSurrogate() && this[end].isLowSurrogate()) end-1 else end
}

internal inline fun String.commitParts(commit: (String) -> Boolean): Int {
    if (length <= 32000) return if (commit(this)) length else -1
    var start = 0
    while (start < length) {
        val end = chunkEnd(start)
        if (!commit(substring(start,end))) break
        start = end
    }
    return start
}
