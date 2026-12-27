package dev.neki

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// One gesture, one worker. Pointer updates and the scope share the UI thread.
// Only the snapshot leaves that thread, even if more samples arrive during decoding.
internal class GlidePreview(
    scope: CoroutineScope,
    private val decode: (List<Knot>) -> String?,
    private val display: (String) -> Unit
) {
    private val paths = Channel<List<Knot>>(Channel.CONFLATED)
    private val worker = scope.launch {
        for (path in paths) {
            val snapshot = path.toList()
            val word = withContext(Dispatchers.Default) { decode(snapshot) }
            display(word.orEmpty())
            delay(40)
        }
    }

    fun update(path: List<Knot>) {
        paths.trySend(path)
    }

    fun close() {
        if (paths.close()) {
            worker.cancel()
            display("")
        }
    }
}
