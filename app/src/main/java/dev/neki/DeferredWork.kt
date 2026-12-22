package dev.neki

import android.os.Handler
import android.os.SystemClock

/** Coalesces rapid updates without scanning the main message queue on every keystroke. */
internal class DeferredWork(private val handler: Handler, private val action: () -> Unit) : Runnable {
    private var deadline = 0L
    private var scheduled = -1L

    fun schedule(delay: Long) {
        deadline = SystemClock.uptimeMillis() + delay
        if (scheduled >= 0 && scheduled <= deadline) return
        cancel()
        enqueue()
    }

    private fun enqueue() {
        scheduled = deadline
        handler.postAtTime(this,scheduled)
    }

    override fun run() {
        scheduled = -1L
        if (SystemClock.uptimeMillis() < deadline) enqueue()
        else action()
    }

    fun cancel() {
        if (scheduled < 0) return
        scheduled = -1L
        handler.removeCallbacks(this)
    }
}
