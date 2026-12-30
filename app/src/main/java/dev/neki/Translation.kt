package dev.neki

import android.content.Context
import android.content.Intent
import android.icu.util.ULocale
import android.os.Build
import android.os.CancellationSignal
import android.view.translation.*
import androidx.annotation.RequiresApi
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.*
import kotlin.coroutines.resume

internal fun String.withoutLastCodePoint() =
    if (isEmpty()) this else substring(0,offsetByCodePoints(length,-1))

internal data class Direction(val from: Language,val to: Language) {
    fun swap() = Direction(to,from)
    fun choose(source: Boolean,language: Language) = when {
        source && language == to || !source && language == from -> swap()
        source -> copy(from = language)
        else -> copy(to = language)
    }
    val code get() = "${from.code}:${to.code}"

    companion object {
        fun load(raw: String?,current: Language): Direction {
            val from = Language.entries.find { it.code == raw?.substringBefore(':') } ?: current
            val to = Language.entries.find { it.code == raw?.substringAfter(':') && it != from }
                ?: if (from == Language.EN) Language.RU else Language.EN
            return Direction(from,to)
        }
    }
}

private val translationPair = stringPreferencesKey("translationPair")

@RequiresApi(31)
private suspend fun Context.translateLocally(pair: Direction,input: String): String? {
    val manager = getSystemService(TranslationManager::class.java) ?: return null
    fun spec(language: Language) = TranslationSpec(ULocale.forLanguageTag(language.code),TranslationSpec.DATA_FORMAT_TEXT)
    val context = TranslationContext.Builder(spec(pair.from),spec(pair.to)).build()
    val request = TranslationRequest.Builder().setTranslationRequestValues(
        listOf(TranslationRequestValue.forText(input))).build()
    val cancel = CancellationSignal()
    var session: Translator? = null
    try {
        return suspendCancellableCoroutine { continuation ->
            manager.createOnDeviceTranslator(context,mainExecutor) { translator ->
                if (!continuation.isActive) {
                    translator?.destroy()
                    return@createOnDeviceTranslator
                }
                session = translator
                if (translator == null) {
                    continuation.resume(null)
                    return@createOnDeviceTranslator
                }
                try {
                    translator.translate(request,cancel,mainExecutor) { response ->
                        if (continuation.isActive) {
                            val result = response.translationResponseValues.get(0)
                            continuation.resume(result?.text?.toString()?.takeIf { it.isNotBlank() })
                        }
                    }
                } catch (_: RuntimeException) {
                    if (continuation.isActive) continuation.resume(null)
                }
            }
        }
    } finally {
        cancel.cancel()
        session?.destroy()
    }
}

@Composable
internal fun TranslationPanel(ime: Keyboard,p: Preferences,area: Dp,input: String,
                              setInput: (String) -> Unit,edit: () -> Unit,close: () -> Unit) {
    if (!ime.allowHistory) {
        Box(Modifier.fillMaxWidth().height(area),contentAlignment = Alignment.Center) {
            Text("В защищённом поле перевод отключён")
        }
        return
    }
    var pair by remember { mutableStateOf(Direction.load(p[translationPair],ime.layout.language)) }
    var selecting by remember { mutableStateOf<Boolean?>(null) }
    val session = ime.session
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var result by remember(input,pair) { mutableStateOf("") }
    var notice by remember(input,pair) { mutableStateOf("") }
    fun change(next: Direction) {
        pair = next
        ime.boardSetting(translationPair,next.code)
        selecting = null
    }
    fun valid() = ime.allowHistory && ime.session == session && ime.isInputViewShown
    fun translate(cloud: Boolean) {
        if (!valid() || job != null) return
        notice = ""
        result = ""
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val value = when {
                    cloud -> DeepL.translate(ime,pair,input)
                    Build.VERSION.SDK_INT >= 31 -> withTimeoutOrNull(12000) { ime.translateLocally(pair,input) }
                    else -> null
                }
                if (valid()) {
                    if (value == null) notice = "Перевод недоступен. Выберите другую пару или откройте приложение."
                    else result = value
                }
            } catch (e: TranslationError) {
                notice = e.message.orEmpty()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                notice = if (cloud) "Не удалось связаться с DeepL" else "Системный перевод недоступен"
            } finally { job = null }
        }
        job?.start()
    }
    Column(Modifier.fillMaxWidth().height(area).padding(horizontal = 8.dp)) {
        val source = selecting
        if (source != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (source) "Исходный язык" else "Язык перевода",Modifier.weight(1f))
                TextButton({ selecting = null }) { Text("Назад") }
            }
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Language.entries.chunked(2).forEach { row ->
                    Row {
                        row.forEach { language ->
                            TextButton({ change(pair.choose(source,language)) },Modifier.weight(1f)) {
                                Text(language.title)
                            }
                        }
                    }
                }
            }
            return@Column
        }
        val idle = job == null
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({ selecting = true },Modifier.weight(1f),enabled = idle) { Text(pair.from.title,maxLines = 1) }
            IconButton({ change(pair.swap()) },enabled = idle) { Text("⇄",fontSize = 22.sp) }
            TextButton({ selecting = false },Modifier.weight(1f),enabled = idle) { Text(pair.to.title,maxLines = 1) }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (!idle) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (result.isNotEmpty()) {
                PanelSection("Перевод · " + pair.to.title)
                Text(result,Modifier.padding(8.dp),color = MaterialTheme.colorScheme.primary)
            }
            if (notice.isNotEmpty()) Text(notice,Modifier.padding(6.dp),style = MaterialTheme.typography.bodySmall)
            PanelSection("Оригинал · " + pair.from.title)
            Surface(onClick = edit,enabled = idle,shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,modifier = Modifier.fillMaxWidth()) {
                Text(input.ifEmpty { "Ввести текст" },Modifier.padding(10.dp))
            }
            if (Build.VERSION.SDK_INT < 31) Text("Системный перевод требует Android 12 и системной службы перевода.",
                style = MaterialTheme.typography.bodySmall)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment = Alignment.CenterVertically) {
            if (!idle) {
                TextButton({ job?.cancel() }) { Text("Отмена") }
                return@Row
            }
            if (result.isNotEmpty()) Button({
                if (valid() && ime.send(result)) close()
            }) { Text("Вставить") }
            else {
                if (Build.VERSION.SDK_INT >= 31) Button({ translate(false) },enabled = input.isNotBlank()) {
                    Text(if (onlineBuild) "Система" else "Перевести")
                }
                if (onlineBuild) FilledTonalButton({ translate(true) },enabled = input.isNotBlank()) {
                    Text("Отправить в DeepL")
                }
            }
            if (result.isNotEmpty()) TextButton({
                if (valid()) ime.getSystemService(android.content.ClipboardManager::class.java)
                    ?.setPrimaryClip(android.content.ClipData.newPlainText("Перевод",result))
            }) { Text("Копировать") }
            TextButton({
                if (!valid()) return@TextButton
                val selected = ime.currentInputConnection?.getSelectedText(0)?.toString()
                if (selected.isNullOrBlank()) notice = "Сначала выделите текст в приложении"
                else { setInput(selected); notice = "" }
            }) { Text("Из выделения") }
            if (result.isNotEmpty()) TextButton({
                if (valid()) ime.getSystemService(android.content.ClipboardManager::class.java)
                    ?.setPrimaryClip(android.content.ClipData.newPlainText("Перевод",result))
            }) { Text("Копировать") }
            TextButton({
                if (!valid()) return@TextButton
                val intent = Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain")
                    .putExtra(Intent.EXTRA_PROCESS_TEXT,input).putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY,true)
                try {
                    ime.startActivity(Intent.createChooser(intent,"Передать текст переводчику")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: RuntimeException) { notice = "Не удалось открыть другое приложение" }
            },enabled = input.isNotBlank() && input.length <= 32000) { Text("В другое приложение") }
            if (input.isNotEmpty()) TextButton({ setInput("") }) { Text("Очистить") }
        }
    }
}
