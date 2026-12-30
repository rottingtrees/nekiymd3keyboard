package dev.neki

import android.content.Context
import android.content.Intent
import android.icu.util.ULocale
import android.os.Build
import android.os.CancellationSignal
import android.view.translation.*
import androidx.annotation.RequiresApi
import androidx.compose.foundation.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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

@RequiresApi(31)
private suspend fun Context.translateLocally(pair: Direction,input: String): String? {
    val manager = getSystemService(TranslationManager::class.java) ?: return null
    fun spec(language: String) = TranslationSpec(ULocale.forLanguageTag(language),TranslationSpec.DATA_FORMAT_TEXT)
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


private val engineKey = stringPreferencesKey("translationEngine")
private val translationPair = stringPreferencesKey("translationPair")

@RequiresApi(31)
private suspend fun Context.systemDirections(): Set<Direction> = withContext(Dispatchers.IO) {
    val manager = getSystemService(TranslationManager::class.java) ?: return@withContext emptySet()
    manager.getOnDeviceTranslationCapabilities(TranslationSpec.DATA_FORMAT_TEXT,TranslationSpec.DATA_FORMAT_TEXT)
        .mapNotNull { capability ->
            val from = capability.sourceSpec.locale.toLanguageTag()
            val to = capability.targetSpec.locale.toLanguageTag()
            if (from == to || from == "und" || to == "und") null else Direction(from,to)
        }.toSet()
}

private fun Keyboard.copyTranslation(text: String) {
    val clip = android.content.ClipData.newPlainText("Перевод",text)
    // A deliberate copy is still private to clipboard history and previews.
    clip.description.extras = android.os.PersistableBundle().apply {
        putBoolean("android.content.extra.IS_SENSITIVE",true)
    }
    getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(clip)
}

@Composable
internal fun TranslationPanel(ime: Keyboard,p: Preferences,area: Dp,page: TranslationPage?,
    navigate: (TranslationPage?) -> Unit,input: String,setInput: (String) -> Unit,edit: () -> Unit,close: () -> Unit) {
    if (!ime.allowHistory) {
        Box(Modifier.fillMaxWidth().height(area),contentAlignment = Alignment.Center) {
            Text("В защищённом поле и инкогнито перевод отключён")
        }
        return
    }
    val session = ime.session
    val engines = if (onlineBuild) Engine.entries.toList() else listOf(Engine.SYSTEM)
    var engine by remember(session) { mutableStateOf(engines.find { it.name == p[engineKey] } ?: engines.first()) }
    val manager = if (engine == Engine.ML) packages else null
    LaunchedEffect(manager,page) { manager?.refresh() }
    val system by rememberLoaded<Set<Direction>?>(null,engine) {
        if (engine != Engine.SYSTEM || Build.VERSION.SDK_INT < 31) emptySet() else try {
            ime.systemDirections()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { emptySet() }
    }
    val available = remember(engine,system) {
        when (engine) {
            Engine.ML -> try { modelProvider?.languages.orEmpty() } catch (_: LinkageError) { emptySet() }
            Engine.DEEPL -> deepLanguages
            Engine.SYSTEM -> system.orEmpty().flatMap { listOf(it.from,it.to) }.toSet()
        }
    }
    val pairKey = if (engine == Engine.SYSTEM) translationPair else stringPreferencesKey("translationPair."+engine.name)
    var pair by remember(session,engine,available) {
        val wanted = Direction.load(p[pairKey] ?: p[translationPair],ime.layout.language,available)
        mutableStateOf(if (engine == Engine.SYSTEM && !system.isNullOrEmpty() && wanted !in system.orEmpty())
            system.orEmpty().firstOrNull { it.from == wanted.from } ?: system.orEmpty().first() else wanted)
    }
    val installed = manager?.state?.collectAsState()?.value
    val missing = if (engine == Engine.ML && available.isNotEmpty()) pair.required() - installed?.installed.orEmpty() else emptySet()
    val scope = rememberCoroutineScope()
    var job by remember(session) { mutableStateOf<Job?>(null) }
    var result by remember(session,engine,pair,input) { mutableStateOf("") }
    var showTerms by remember(engine) { mutableStateOf(false) }
    var notice by remember(session,engine,pair,input) { mutableStateOf("") }
    fun valid() = ime.allowHistory && ime.session == session && ime.isInputViewShown
    fun stop() { job?.cancel(); job = null }
    fun change(next: Direction) {
        stop()
        pair = next
        ime.boardSetting(pairKey,next.code)
        navigate(null)
    }
    fun translate() {
        if (!valid() || job != null || input.isBlank()) return
        val request = pair
        val selected = engine
        notice = ""
        result = ""
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val value = withTimeout(30000) {
                    when (selected) {
                        Engine.ML -> modelProvider?.translate(request,input)
                        Engine.SYSTEM -> if (Build.VERSION.SDK_INT >= 31) ime.translateLocally(request,input) else null
                        Engine.DEEPL -> DeepL.translate(ime,request,input)
                    }
                }
                ensureActive()
                if (valid() && selected == engine && request == pair) {
                    if (value.isNullOrBlank()) notice = "Перевод недоступен. Проверьте язык и службу перевода."
                    else result = value
                }
            } catch (_: TimeoutCancellationException) {
                notice = "Время ожидания истекло. Попробуйте ещё раз."
            } catch (e: CancellationException) { throw e }
            catch (e: TranslationError) { notice = e.message.orEmpty() }
            catch (_: LinkageError) { notice = modelFailure }
            catch (_: Exception) {
                notice = when (selected) {
                    Engine.ML -> "Не удалось перевести. Проверьте пакеты и доступность ML Kit на устройстве."
                    Engine.SYSTEM -> "Системный перевод недоступен"
                    Engine.DEEPL -> "Не удалось связаться с DeepL"
                }
            } finally { if (job === coroutineContext[Job]) job = null }
        }
        job?.start()
    }
    Column(Modifier.fillMaxWidth().height(area).padding(horizontal = 6.dp),verticalArrangement = Arrangement.spacedBy(3.dp)) {
        if (page == TranslationPage.PACKAGES && manager != null) {
            PackageManagerPanel(manager,available,pair)
            return@Column
        }
        if (page == TranslationPage.SOURCE || page == TranslationPage.TARGET) {
            val source = page == TranslationPage.SOURCE
            PanelSection(if (source) "Исходный язык" else "Язык перевода")
            val choices = remember(available,source,pair) {
                (if (engine != Engine.SYSTEM) available else if (source) system.orEmpty().map { it.from }
                else system.orEmpty().filter { it.from == pair.from }.map { it.to })
                    .distinct().sortedBy(::languageTitle)
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(choices,key = { it }) { code ->
                    TextButton({
                        val next = pair.choose(source,code)
                        change(if (engine == Engine.SYSTEM && next !in system.orEmpty())
                            system.orEmpty().first { it.from == code } else next)
                    },Modifier.fillMaxWidth()) { Text(languageTitle(code)) }
                }
            }
            return@Column
        }
        if (onlineBuild) Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            engines.forEach { option ->
                PanelChip(option.title,active = option == engine) {
                    stop()
                    engine = option
                    ime.boardSetting(engineKey,option.name)
                }
            }
        }
        if (available.isNotEmpty()) Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
            PanelChip(languageTitle(pair.from),Modifier.weight(1f)) { stop(); navigate(TranslationPage.SOURCE) }
            if (engine != Engine.SYSTEM || pair.swap() in system.orEmpty())
                PanelChip("⇄",description = "Сменить направление") { change(pair.swap()) }
            PanelChip(languageTitle(pair.to),Modifier.weight(1f)) { stop(); navigate(TranslationPage.TARGET) }
            if (manager != null) PanelChip("Пакеты") { stop(); navigate(TranslationPage.PACKAGES) }
        }
        if (job != null) LinearProgressIndicator(Modifier.fillMaxWidth())
        val scroll = rememberScrollState()
        LaunchedEffect(result,notice,engine) { scroll.scrollTo(0) }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)) {
            if (result.isNotEmpty()) {
                Surface(Modifier.fillMaxWidth(),shape = RoundedCornerShape(14.dp),color = MaterialTheme.colorScheme.secondaryContainer) {
                    Column(Modifier.padding(8.dp)) {
                        if (engine == Engine.ML) modelProvider?.badge?.let { badge ->
                            Image(androidx.compose.ui.res.painterResource(badge),"Powered by Google Translate",
                                Modifier.background(androidx.compose.ui.graphics.Color.White).clickable {
                                    try {
                                        ime.startActivity(Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://translate.google.com/"))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    } catch (_: RuntimeException) { notice = "Не удалось открыть Google Translate" }
                                }.padding(4.dp))
                        }
                        Text(result)
                        if (engine == Engine.ML) {
                            TextButton({ showTerms = !showTerms }) { Text("О машинном переводе") }
                            if (showTerms) Text("Перевод может содержать ошибки.\nTHIS SERVICE MAY CONTAIN TRANSLATIONS POWERED BY GOOGLE. GOOGLE DISCLAIMS ALL WARRANTIES RELATED TO THE TRANSLATIONS, EXPRESS OR IMPLIED, INCLUDING ANY WARRANTIES OF ACCURACY, RELIABILITY, AND ANY IMPLIED WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT.",
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            if (notice.isNotEmpty()) Text(notice,style = MaterialTheme.typography.bodySmall)
            Surface(onClick = { stop(); edit() },shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,modifier = Modifier.fillMaxWidth()) {
                Text(input.ifEmpty { "Ввести текст" },Modifier.padding(8.dp))
            }
            val hint = when {
                engine == Engine.SYSTEM && Build.VERSION.SDK_INT < 31 -> "Для системного перевода нужен Android 12 или новее."
                engine == Engine.SYSTEM && system?.isEmpty() == true -> "Система не сообщила о доступных языковых парах."
                engine == Engine.ML && available.isEmpty() -> modelFailure
                engine == Engine.ML && installed?.busy != null -> installed.message
                missing.isNotEmpty() -> "Нужны пакеты: " + missing.joinToString { languageTitle(it) }
                engine == Engine.DEEPL -> "Текст будет отправлен в DeepL только по нажатию."
                else -> ""
            }
            if (hint.isNotEmpty()) Text(hint,style = MaterialTheme.typography.bodySmall)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (job != null) {
                PanelChip("Отмена",click = ::stop)
                return@Row
            }
            if (result.isNotEmpty()) {
                PanelChip("Вставить перевод",active = true) { if (valid() && ime.send(result)) close() }
                PanelChip("Копировать") { if (valid()) ime.copyTranslation(result) }
            } else if (missing.isNotEmpty()) {
                PanelChip("Управление пакетами",active = true) { navigate(TranslationPage.PACKAGES) }
            } else if (available.isNotEmpty()) {
                PanelChip(when (engine) {
                    Engine.ML -> "Перевести с Google"
                    Engine.DEEPL -> "Отправить в DeepL"
                    Engine.SYSTEM -> "Перевести"
                },active = input.isNotBlank(),click = ::translate)
            }
            PanelChip("Из выделения") {
                if (valid()) {
                    val selected = ime.currentInputConnection?.getSelectedText(0)?.toString()
                    if (selected.isNullOrBlank()) notice = "Сначала выделите текст в приложении"
                    else { setInput(selected); notice = "" }
                }
            }
            if (input.isNotEmpty()) PanelChip("Очистить") { setInput("") }
            if (input.isNotBlank() && input.length <= 32000) PanelChip("В другое приложение") {
                if (valid()) {
                    val intent = Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain")
                        .putExtra(Intent.EXTRA_PROCESS_TEXT,input).putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY,true)
                    try {
                        ime.startActivity(Intent.createChooser(intent,"Передать текст переводчику")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: RuntimeException) { notice = "Не удалось открыть другое приложение" }
                }
            }
        }
    }
}
