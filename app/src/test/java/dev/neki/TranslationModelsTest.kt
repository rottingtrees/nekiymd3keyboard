package dev.neki

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class TranslationModelsTest {
    @Test fun onlyLanguagesInTheChosenEngineAreOffered() {
        val supported = setOf("en","ru","ja","fr")
        assertEquals("ru:en",Direction.load("kk:en",Language.KK,supported).code)
        assertEquals("ja:fr",Direction.load("ja:fr",Language.RU,supported).code)
        assertEquals(setOf("ja","fr"),missingModels(Direction("fr","ja"),supported,emptySet()))
        assertEquals(setOf("ru"),missingModels(Direction("ru","en"),supported,emptySet()))
        assertTrue(missingModels(Direction("en","ru"),supported,setOf("ru")).isEmpty())
        assertThrows(TranslationError::class.java) { missingModels(Direction("ru","kk"),supported,emptySet()) }
        assertFalse("kk" in deepLanguages)
        assertNull(modelProvider) // debug must not link the online SDK
    }

    private class TestProvider : ModelProvider {
        override val languages = setOf("en","ru","ja")
        val saved = mutableSetOf("ja")
        val started = CompletableDeferred<Boolean>()
        val complete = CompletableDeferred<Unit>()
        var fail = false
        override suspend fun installed() = saved.toSet()
        override suspend fun download(code: String,wifi: Boolean) {
            started.complete(wifi)
            complete.await()
            if (fail) throw java.io.IOException()
            saved.add(code)
        }
        override suspend fun delete(code: String) { saved.remove(code) }
        override suspend fun translate(pair: Direction,input: String): String = error("No translation during model management")
    }

    private suspend fun TranslationPackages.waitForIdle() = withTimeout(3000) {
        while (state.value.busy != null) delay(10)
    }

    @Test fun explicitDownloadAndCancellationDoNotTouchExistingPackages() = runBlocking {
        val provider = TestProvider()
        val controller = TranslationPackages(provider,this)
        controller.refresh()
        controller.waitForIdle()
        assertFalse(provider.started.isCompleted)
        controller.download("ru",true)
        assertTrue(withTimeout(3000) { provider.started.await() })
        controller.cancel()
        provider.complete.complete(Unit)
        controller.waitForIdle()
        assertEquals(setOf("ja"),controller.state.value.installed)
        controller.download("ru",false)
        controller.waitForIdle()
        assertEquals(setOf("ja","ru"),controller.state.value.installed)
        controller.remove("ru")
        controller.waitForIdle()
        assertEquals(setOf("ja"),provider.saved)
    }

    @Test fun retryAfterProviderFailure() = runBlocking {
        val provider = TestProvider()
        provider.fail = true
        provider.complete.complete(Unit)
        val controller = TranslationPackages(provider,this)
        controller.download("ru",true)
        controller.waitForIdle()
        assertEquals(modelFailure,controller.state.value.message)
        provider.fail = false
        controller.download("ru",true)
        controller.waitForIdle()
        assertTrue("ru" in controller.state.value.installed)
    }
}
