package dev.neki

import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.*
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal val modelProvider: ModelProvider = GoogleModels

private suspend fun <T> Task<T>.awaitSdk(): T = suspendCancellableCoroutine { continuation ->
    addOnCompleteListener { task ->
        if (continuation.isActive) {
            if (task.isSuccessful) continuation.resume(task.result)
            else continuation.resumeWithException(task.exception ?: TranslationError("Операция отменена службой загрузки."))
        }
    }
}

private object GoogleModels : ModelProvider {
    override val badge get() = R.drawable.google_translate
    override val darkBadge get() = R.drawable.google_translate_dark
    override fun errorCode(error: Throwable) = (error as? com.google.mlkit.common.MlKitException)?.errorCode
    override val languages by lazy { TranslateLanguage.getAllLanguages().toSet() - "kk" }
    private val manager get() = RemoteModelManager.getInstance()
    private fun model(code: String): TranslateRemoteModel {
        require(code in languages && code != "en")
        return TranslateRemoteModel.Builder(code).build()
    }
    override suspend fun installed() = manager.getDownloadedModels(TranslateRemoteModel::class.java)
        .awaitSdk().mapTo(mutableSetOf()) { it.language } - "en"

    override suspend fun download(code: String,wifi: Boolean) {
        val conditions = DownloadConditions.Builder().apply { if (wifi) requireWifi() }.build()
        manager.download(model(code),conditions).awaitSdk()
    }

    override suspend fun delete(code: String) {
        manager.deleteDownloadedModel(model(code)).awaitSdk()
    }

    override suspend fun translate(pair: Direction,input: String): String = withContext(Dispatchers.Default) {
        if (missingModels(pair,languages,installed()).isNotEmpty())
            throw TranslationError("Сначала загрузите языки в разделе «Пакеты».")
        ensureActive()
        val options = TranslatorOptions.Builder().setSourceLanguage(pair.from).setTargetLanguage(pair.to).build()
        val translator = Translation.getClient(options)
        // No downloadModelIfNeeded here. Only the package manager may initiate network downloads.
        try { translator.translate(input).awaitSdk() } finally { translator.close() }
    }
}
