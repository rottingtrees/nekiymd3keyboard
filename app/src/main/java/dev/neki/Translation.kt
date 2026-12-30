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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.*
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
    navigate: (TranslationPage?) -> Unit,draft: TranslationDraft,update: (TranslationDraft) -> Unit,
    typing: Boolean,edit: () -> Unit,back: () -> Unit,exitLabel: String,close: () -> Unit) {
    if (!ime.allowHistory) {
        Column {
            PanelIcon(R.drawable.ic_back,exitLabel,click = back)
            Text("В защищённом поле и инкогнито перевод отключён")
        }
        return
    }
    val input = draft.text
    fun setInput(value: String) = update(TranslationDraft(value))
    val sourceScroll = rememberScrollState()
    val resultScroll = rememberScrollState()
    LaunchedEffect(resultScroll,input) { resultScroll.scrollTo(0) }
    val session = ime.session
    val engines = if (onlineBuild) Engine.entries.toList() else listOf(Engine.SYSTEM)
    var engine by remember(session) { mutableStateOf(engines.find { it.name == p[engineKey] } ?: engines.first()) }
    val manager = if (engine == Engine.ML) packages else null
    LaunchedEffect(manager) { manager?.refresh() }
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
    var job by remember(session,input,engine,pair) { mutableStateOf<Job?>(null) }
    var result by remember(session,engine,pair,input) { mutableStateOf("") }
    DisposableEffect(input,engine,pair) { onDispose { job?.cancel() } }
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
    val c = LocalKeyColors.current
    val ink = c.board.ink()
    val highlight = lerp(c.key,c.action,.28f)
    val font = (p[interfaceSize] ?: 18).coerceIn(14,24)
    val fieldStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = font.sp,lineHeight = (font*1.24f).sp)
    val dark = c.board.luminance() < .32f
    val badge = if (engine != Engine.ML || result.isEmpty()) null else if (dark) modelProvider?.darkBadge else modelProvider?.badge
    val hint = when {
        notice.isNotEmpty() -> notice
        job != null -> "Переводим…"
        engine == Engine.SYSTEM && Build.VERSION.SDK_INT < 31 -> "Системный перевод доступен с Android 12."
        engine == Engine.SYSTEM && system?.isEmpty() == true -> "Нет доступных системных языковых пар"
        engine == Engine.ML && available.isEmpty() -> modelFailure
        engine == Engine.ML && installed?.busy != null -> installed.message
        missing.isNotEmpty() -> "Нужны пакеты: " + missing.joinToString { languageTitle(it) }
        engine == Engine.DEEPL -> "Отправка в DeepL только по нажатию"
        else -> "Перевод"
    }
    LaunchedEffect(input,engine,pair,typing,page,missing) {
        if (typing && page == null && engine == Engine.ML && missing.isEmpty() &&
            input.isNotBlank() && result.isEmpty()) {
            delay(450)
            translate()
        }
    }
    fun selectedText() {
        if (!valid()) return
        val selected = ime.currentInputConnection?.getSelectedText(0)?.toString()
        if (selected.isNullOrBlank()) notice = "Сначала выделите текст в приложении"
        else { stop(); setInput(selected); notice = "" }
    }
    fun insert() { if (valid() && result.isNotEmpty() && ime.send(result)) close() }
    fun more(next: TranslationPage) { stop(); navigate(next) }
    Column(Modifier.fillMaxWidth().height(area).padding(horizontal = 5.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)) {
        if (page != null) {
            PanelBar(36.dp,when (page) {
                TranslationPage.PACKAGES -> "Языковые пакеты"
                TranslationPage.SOURCE -> "Исходный язык"
                TranslationPage.TARGET -> "Язык перевода"
                TranslationPage.ENGINES -> "Движок перевода"
                TranslationPage.ACTIONS -> "Действия"
                TranslationPage.INFO -> "О машинном переводе"
            },back,"К переводчику")
        }
        if (page == TranslationPage.INFO) {
            Text("Перевод может содержать ошибки.\nTHIS SERVICE MAY CONTAIN TRANSLATIONS POWERED BY GOOGLE. GOOGLE DISCLAIMS ALL WARRANTIES RELATED TO THE TRANSLATIONS, EXPRESS OR IMPLIED, INCLUDING ANY WARRANTIES OF ACCURACY, RELIABILITY, AND ANY IMPLIED WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT.",
                Modifier.verticalScroll(rememberScrollState()),style = MaterialTheme.typography.bodySmall)
            return@Column
        }
        if (page == TranslationPage.ENGINES) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                engines.forEach { option ->
                    PanelChip(option.title,Modifier.fillMaxWidth(),option == engine) {
                        engine = option
                        ime.boardSetting(engineKey,option.name)
                        navigate(null)
                    }
                }
            }
            return@Column
        }
        if (page == TranslationPage.ACTIONS) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (engine == Engine.ML) PanelChip("О машинном переводе",Modifier.fillMaxWidth()) { navigate(TranslationPage.INFO) }
                if (typing) PanelChip("Новая строка",Modifier.fillMaxWidth()) { update(ime.typeOriginal(draft,"\n")); navigate(null) }
                PanelChip("Из выделения",Modifier.fillMaxWidth()) { navigate(null); selectedText() }
                if (input.isNotEmpty()) {
                    PanelChip("Копировать оригинал",Modifier.fillMaxWidth()) { if (valid()) ime.copyTranslation(input); navigate(null) }
                    PanelChip("Очистить",Modifier.fillMaxWidth()) { setInput(""); navigate(null) }
                }
                if (result.isNotEmpty()) PanelChip("Копировать",Modifier.fillMaxWidth()) { if (valid()) ime.copyTranslation(result); navigate(null) }
                if (input.isNotBlank() && input.length <= 32000) PanelChip("В другое приложение",Modifier.fillMaxWidth()) {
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
            return@Column
        }
        if (page == TranslationPage.PACKAGES && manager != null) {
            PackageManagerPanel(manager,available,pair)
            return@Column
        }
        if (page == TranslationPage.SOURCE || page == TranslationPage.TARGET) {
            val source = page == TranslationPage.SOURCE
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
        Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            PanelIcon(R.drawable.ic_back,if (typing) "Назад к панели" else exitLabel,click = back)
            if (available.isNotEmpty()) {
                PanelChip(languageTitle(pair.from)+"  ⌄",Modifier.weight(1f)) { more(TranslationPage.SOURCE) }
                if (engine != Engine.SYSTEM || pair.swap() in system.orEmpty())
                    PanelChip("⇄",description = "Сменить направление",modifier = Modifier.width(36.dp)) { change(pair.swap()) }
                PanelChip(languageTitle(pair.to)+"  ⌄",Modifier.weight(1f)) { more(TranslationPage.TARGET) }
            } else Text("Переводчик",Modifier.weight(1f),color = ink)
            PanelChip("⋮",Modifier.width(32.dp),description = "Действия перевода") { more(TranslationPage.ACTIONS) }
        }
        // Retain the keys even at the smallest floating/landscape height.
        val compact = area < 194.dp
        Column(Modifier.weight(1f).then(if (area < 188.dp) Modifier.verticalScroll(rememberScrollState()).height(150.dp) else Modifier),
            verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (onlineBuild) Surface(shape = RoundedCornerShape(18.dp),color = lerp(c.board,c.key,.65f),contentColor = c.ink) {
                Row(Modifier.fillMaxWidth().height(31.dp),verticalAlignment = Alignment.CenterVertically) {
                    Text(engine.title+"  ⌄",Modifier.weight(1f).clickable { more(TranslationPage.ENGINES) }
                        .semantics { contentDescription = engine.title }.padding(horizontal = 10.dp,vertical = 5.dp),
                        style = MaterialTheme.typography.labelMedium,maxLines = 1,overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    if (manager != null) {
                        VerticalDivider(Modifier.height(16.dp))
                        Text("Пакеты",Modifier.clickable { more(TranslationPage.PACKAGES) }.padding(horizontal = 12.dp,vertical = 5.dp),
                            style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            var layout by remember(input) { mutableStateOf<TextLayoutResult?>(null) }
            var viewport by remember { mutableIntStateOf(0) }
            val caret = layout?.getCursorRect(draft.cursor)
            LaunchedEffect(caret,typing,viewport,sourceScroll.maxValue) {
                if (typing && caret != null && viewport > 0) {
                    val top = sourceScroll.value
                    if (caret.top < top) sourceScroll.scrollTo(caret.top.toInt())
                    else if (caret.bottom > top+viewport)
                        sourceScroll.scrollTo(kotlin.math.ceil(caret.bottom).toInt()-viewport)
                }
            }
            Surface(Modifier.fillMaxWidth().weight(1f),shape = RoundedCornerShape(18.dp,18.dp,7.dp,7.dp),
                color = c.key,contentColor = c.ink) {
                Row(Modifier.padding(horizontal = 6.dp),verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).fillMaxHeight().clickable(enabled = !typing) { stop(); edit() }
                        .padding(horizontal = 5.dp,vertical = 2.dp),verticalArrangement = Arrangement.Center) {
                        if (!compact) Text("Оригинал",style = MaterialTheme.typography.labelSmall,color = c.ink.copy(alpha = .76f))
                        val position = if (typing) Modifier.pointerInput(layout,draft) {
                            detectTapGestures { point ->
                                layout?.let { update(draft.at(it.getOffsetForPosition(point))) }
                            }
                        } else Modifier
                        Text(input.ifEmpty { "Ввести текст" },Modifier.fillMaxWidth().onSizeChanged { viewport = it.height }
                            .verticalScroll(sourceScroll).padding(end = 2.dp).then(position)
                            .drawWithContent {
                                drawContent()
                                if (typing) caret?.let { drawLine(c.ink,it.topLeft,it.bottomLeft,1.5.dp.toPx()) }
                            },onTextLayout = { layout = it },style = fieldStyle)
                    }
                    if (!typing) PanelIcon(R.drawable.ic_edit,"Редактировать оригинал") { stop(); edit() }
                    if (!typing && input.isNotEmpty() && area >= 215.dp)
                        PanelIcon(R.drawable.ic_clipboard,"Копировать оригинал") { if (valid()) ime.copyTranslation(input) }
                    if (input.isNotEmpty()) PanelIcon(R.drawable.ic_close,if (typing) "Очистить поиск" else "Очистить оригинал") {
                        stop(); setInput("")
                    }
                }
            }
            Surface(Modifier.fillMaxWidth().weight(if (typing) .92f else 1.1f),shape = RoundedCornerShape(7.dp,7.dp,18.dp,18.dp),
                color = highlight,contentColor = highlight.ink()) {
                Row(Modifier.padding(horizontal = 8.dp),verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 2.dp),verticalArrangement = Arrangement.Center) {
                        if (!compact && result.isNotEmpty()) Text("Перевод",style = MaterialTheme.typography.labelSmall)
                        key(result,hint) {
                            Text(result.ifEmpty { hint },Modifier.fillMaxWidth().verticalScroll(resultScroll),
                                style = if (result.isEmpty()) MaterialTheme.typography.bodySmall else fieldStyle)
                        }
                    }
                    if (result.isNotEmpty()) {
                        if (typing) PanelIcon(R.drawable.ic_done,"Вставить перевод",true,::insert)
                        else PanelIcon(R.drawable.ic_clipboard,"Копировать") { if (valid()) ime.copyTranslation(result) }
                    } else if (typing && job == null && engine != Engine.ML && available.isNotEmpty())
                        PanelChip("Перевести",active = true,click = ::translate)
                    if (job != null) PanelChip("Отмена",click = ::stop)
                }
            }
            if (!typing) Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (result.isNotEmpty()) PanelChip("Вставить перевод",Modifier.weight(1.3f),true,click = ::insert)
                else if (missing.isEmpty() && available.isNotEmpty() && job == null)
                    PanelChip(if (engine == Engine.ML) "Перевести с Google" else "Перевести",
                        Modifier.weight(1.35f),input.isNotBlank(),click = ::translate)
                PanelChip("Из выделения",Modifier.weight(1f),click = ::selectedText)
            }
            if (engine == Engine.ML) Row(Modifier.fillMaxWidth().height(22.dp),verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly) {
                if (badge != null) Image(androidx.compose.ui.res.painterResource(badge),"Powered by Google Translate",
                    Modifier.background(if (dark) Color.Black else Color.White,RoundedCornerShape(6.dp)).clickable {
                        try {
                            ime.startActivity(Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://translate.google.com/"))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (_: RuntimeException) { notice = "Не удалось открыть Google Translate" }
                    }.padding(horizontal = 4.dp,vertical = 3.dp))
            }
        }
    }
}
