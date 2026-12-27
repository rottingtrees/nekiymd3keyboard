package dev.neki

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.junit.Assert.*
import org.junit.Test

class GlidePreviewTest {
    @Test fun keepsOnlyLatestPendingTraceAndDecodesASnapshot() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val resume = CountDownLatch(1)
        val results = Channel<String>(Channel.UNLIMITED)
        val preview = GlidePreview(this,decode = {
            entered.complete(Unit)
            check(resume.await(5,TimeUnit.SECONDS))
            it.size.toString()
        },display = { results.trySend(it) })
        try {
            val path = mutableListOf(Knot(0f,0f),Knot(1f,0f))
            preview.update(path)
            withTimeout(5000) { entered.await() }
            repeat(10) {
                path.add(Knot(it.toFloat(),1f))
                preview.update(path)
            }
            resume.countDown()
            withTimeout(5000) {
                assertEquals("2",results.receive())
                assertEquals("12",results.receive())
            }
        } finally {
            resume.countDown()
            preview.close()
        }
    }

    @Test fun releaseClearsPreviewAndDiscardsLateResults() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val resume = CountDownLatch(1)
        val shown = mutableListOf<String>()
        coroutineScope {
            val preview = GlidePreview(this,decode = {
                entered.complete(Unit)
                check(resume.await(5,TimeUnit.SECONDS))
                "stale"
            },display = { shown.add(it) })
            try {
                preview.update(listOf(Knot(0f,0f),Knot(1f,1f)))
                withTimeout(5000) { entered.await() }
            } finally {
                preview.close()
                preview.close()
                resume.countDown()
            }
        }
        assertEquals(listOf(""),shown)
    }
}
