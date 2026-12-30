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
        var lastWifi = false
        var removed = ""
        override fun errorCode(error: Throwable) = if (error is java.io.IOException) 13 else null
        override suspend fun installed() = saved.toSet()
        override suspend fun download(code: String,wifi: Boolean) {
            lastWifi = wifi
            started.complete(wifi)
            complete.await()
            if (fail) throw java.io.IOException("sensitive-key")
            saved.add(code)
        }
        override suspend fun delete(code: String) { removed = code; saved.remove(code) }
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
        assertEquals("$modelFailure MlKitException.errorCode=13",controller.state.value.message)
        assertEquals("ru",controller.state.value.retry)
        provider.fail = false
        controller.download("ru",true)
        controller.waitForIdle()
        assertTrue("ru" in controller.state.value.installed)
    }

    @Test fun stalledTransferCanRetryWithoutWifiRestriction() = runBlocking {
        val provider = TestProvider()
        val controller = TranslationPackages(provider,this,150L)
        controller.download("ru",true)
        controller.waitForIdle()
        assertEquals("ru",controller.state.value.retry)
        assertTrue(controller.state.value.message.contains("Нет прогресса"))
        assertEquals("ru",provider.removed)
        assertTrue(provider.lastWifi)
        provider.complete.complete(Unit)
        controller.download("ru",false)
        controller.waitForIdle()
        assertFalse(provider.lastWifi)
        assertNull(controller.state.value.retry)
        assertEquals(setOf("ja","ru"),controller.state.value.installed)
    }

    @Test fun androidWifiQueueIsDistinctFromMissingNetwork() {
        assertTrue(downloadStage(4,3).contains("большого файла"))
        assertTrue(downloadStage(4,2).contains("ждёт сеть"))
        assertEquals(.25f,ModelProgress("",25,100).fraction)
        assertNull(ModelProgress("",0,-1).fraction)
    }
}
