package dev.neki

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Test

class ClipSearchTest {
    private val long = ClipPreview(Clip(1,folder = "Работа"),"x".repeat(180))
    private val short = ClipPreview(Clip(2,folder = "Дом"),"https://example.org/neki")

    @Test fun folderNavigationDoesNotChangeTheFilterOrMoveOnCancel() {
        val filters = ClipFilters().apply { folder = "Дом"; expanded = 10; destination = "Работа" }
        filters.back()
        assertNull(filters.destination)
        assertEquals("Дом",filters.folder)
        assertEquals(10L,filters.expanded)
        filters.back()
        assertFalse(filters.nested)
        assertFalse(validFolderName("   "))
        assertFalse(validFolderName("a\nb"))
        assertFalse(validFolderName("я".repeat(33)))
        assertTrue(validFolderName("Мои фото"))
    }

    @Test fun oneObservationHandlesTypingFiltersAndHistoryChanges() = runBlocking {
        withTimeout(5000) {
            var observations = 0
            val history = MutableStateFlow(listOf(long,short))
            val requests = MutableStateFlow(ClipSearch(ClipKind.ALL,"",""))
            val reads = mutableListOf<Long>()
            val results = Channel<ClipResults>()
            val job = history.onStart { observations++ }.searchClips(requests) {
                reads.add(it)
                long.preview + " Неки"
            }.onEach { results.send(it) }.launchIn(this)
            assertEquals(listOf(long,short),results.receive().visible)
            requests.value = ClipSearch(ClipKind.LINKS,"Дом","ne")
            assertEquals(listOf(short),results.receive().visible)
            requests.value = requests.value.copy(query = "neki")
            assertEquals(listOf(short),results.receive().visible)
            assertTrue(reads.isEmpty())
            requests.value = ClipSearch(ClipKind.TEXT,"Работа","неки")
            assertEquals(listOf(long),results.receive().visible)
            assertEquals(listOf(1L),reads)
            history.value = listOf(short)
            assertTrue(results.receive().visible.isEmpty())
            assertEquals(1,observations)
            job.cancelAndJoin()
        }
    }

    @Test fun changingQueryCancelsReadAndRecoversFromReadError() = runBlocking {
        withTimeout(5000) {
            val started = CompletableDeferred<Unit>()
            val cancelled = CompletableDeferred<Unit>()
            val requests = MutableStateFlow(ClipSearch(ClipKind.ALL,"","old"))
            val results = Channel<ClipResults>()
            val job = flowOf(listOf(long,short)).searchClips(requests) {
                if (started.complete(Unit)) {
                    try { awaitCancellation() } finally { cancelled.complete(Unit) }
                }
                throw java.io.IOException()
            }.onEach { results.send(it) }.launchIn(this)
            started.await()
            requests.value = requests.value.copy(query = "next")
            cancelled.await()
            val error = results.receive()
            assertTrue(error.failed)
            assertEquals(requests.value,error.request)
            requests.value = ClipSearch(ClipKind.ALL,"Дом","neki")
            assertEquals(listOf(short),results.receive().visible)
            job.cancelAndJoin()
        }
    }
}
