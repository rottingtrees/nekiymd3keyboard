package dev.neki

import android.content.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import android.os.Build
import android.view.WindowInsets as AndroidInsets
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.*

import androidx.compose.ui.input.pointer.motionEventSpy
import android.view.KeyEvent
import android.os.SystemClock
import androidx.compose.ui.platform.LocalConfiguration


@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun Board(ime: Keyboard, p: Preferences) {
    BoardFrame(ime,p) { keys,mode ->
        val monitor = if (p.profile() == Profile.FAST || p.pauseIdleBackground) Modifier.motionEventSpy(ime::onBoardMotion) else Modifier
        KeyHost(p,ime.session,monitor) { KeyboardBody(ime,p,keys,mode) }
    }
}

@Composable
private fun KeyboardBody(ime: Keyboard, p: Preferences, keys: BoardMode, mode: Int) {
    var panel by remember(ime.session) { mutableStateOf("") }
    val clipFilters = remember(ime.session,panel == "clips" || panel == "search") { ClipFilters() }
    var fromTools by remember(ime.session,panel.isEmpty()) { mutableStateOf(false) }
    var query by remember(ime.session) { mutableStateOf("") }
    val floating = mode == 3
    val hand = mode.takeIf { it == 1 || it == 2 } ?: 0
    val handFraction = (p[keys.hand] ?: keys.defaultHand)/100f
    val wide = keys.wide && p[wideCustom] != false
    val barHeight = if (wide) 36.dp else if (panel.isNotEmpty()) 40.dp else 46.dp
    fun changeMode(next: Int) = ime.boardSetting(keys.mode,next)
    var style by remember(ime.session) { mutableStateOf<Int?>(null) }
    val followLanguage = panel == "search" || (style?.let(::usesCurrentLayout) ?: true)
    val layout = if (followLanguage) ime.layout else remember { LetterLayout(Language.EN) }
    val lang = layout.language
    // Never carry a query's symbol page or Shift state back to the editor.
    val search = panel == "search"
    var layer by remember(ime.session,search) { mutableIntStateOf(0) }
    val autoCaps = p.enabled(8)
    var shift by remember(ime.session,autoCaps,search) { mutableIntStateOf(0) }
    var last by remember(ime.session,autoCaps,search) { mutableLongStateOf(0L) }
    var target by remember(ime.session) { mutableStateOf("clips") }
    var group by remember(ime.session) { mutableStateOf(UNICODE_HOME) }
    var cyrillic by remember(ime.session) { mutableStateOf(false) }
    var draft by remember(ime.session) { mutableStateOf<TemplateDraft?>(null) }
    // Back from a sub-panel keeps the position. A new visit starts at the pinned tools.
    val toolScroll = remember(ime.session,panel.isEmpty()) { ScrollState(0) }
    var translationPage by remember(ime.session,panel) { mutableStateOf<TranslationPage?>(null) }
    val editing = draft
    fun closePanel() { draft = null; query = ""; panel = "" }
    fun backToPanel() {
        draft = null
        if (target != "translate") query = ""
        panel = target
    }
    val catalog = if (search) target else panel
    val namingFolder = catalog == "clips" && search && clipFilters.destination != null
    fun acceptFolderName() {
        if (validFolderName(query)) {
            clipFilters.destination = query.trim()
            backToPanel()
        }
    }
    val translating = catalog == "translate"
    var original by remember(ime.session,translating,ime.allowHistory) { mutableStateOf(TranslationDraft()) }
    val symbols = catalog == "emoji" || catalog == "unicode"
    val searchable = catalog == "clips" || catalog == "macros" || catalog == "fonts"
    var macroCategory by remember(ime.session,catalog) { mutableStateOf("") }
    val clipDetail = catalog == "clips" && !search && clipFilters.nested
    fun back() {
        when {
            translationPage != null -> translationPage = null
            search -> backToPanel()
            clipDetail -> clipFilters.back()
            fromTools && panel != "tools" -> { query = ""; panel = "tools" }
            else -> closePanel()
        }
    }
    var originalSearch by remember(ime.session) { mutableStateOf<String?>(null) }
    fun finishDraft() {
        draft = null
        panel = if (originalSearch == null) "macros" else "search"
        query = originalSearch.orEmpty()
    }
    fun editMacro(original: Macro?) {
        originalSearch = if (search) query else null
        val next = TemplateDraft(original,macroCategory)
        draft = next
        target = "macros"
        query = next.value.name
        panel = "search"
    }
    val pad = when {
        search -> null
        ime.pad != null -> ime.pad
        panel == "numpad" -> Pad.MANUAL
        else -> null
    }
    var extra by remember(ime.session,pad) { mutableStateOf(false) }
    fun startSearch() {
        target = panel
        panel = "search"
    }
    var suppressAuto by remember(ime.session,autoCaps,search) { mutableStateOf(false) }
    fun upper() = layer == 0 && (shift > 0 ||
        (autoCaps && !suppressAuto && (if (translating) sentenceStart(original.before) else !search && ime.capitalize)))
    val panelMs = LocalUiMotion.current
    val pageMs = p.pageDuration
    val transition = p[transitionKey] ?: 0
    var priorPanel by remember(ime.session) { mutableStateOf(panel) }
    var priorLanguage by remember(ime.session) { mutableStateOf(lang) }
    val shiftX = remember(ime.session) { Animatable(0f) }
    val shiftY = remember(ime.session) { Animatable(0f) }
    LaunchedEffect(panel, lang, ime.session, panelMs, pageMs) {
        val opening = panel != priorPanel
        val horizontal = when {
            opening || pageMs == 0 -> 0f
            lang != priorLanguage -> if (!lang.latin) -18f else 18f
            else -> 0f
        }
        priorPanel = panel
        priorLanguage = lang
        shiftX.snapTo(0f)
        shiftY.snapTo(0f)
        if (panelMs > 0 && (opening || horizontal != 0f)) {
            val axis = if (opening) shiftY else shiftX
            axis.snapTo(if (!opening) horizontal else if (panel.isEmpty()) -10f else 14f)
            axis.animateTo(0f,spatial(if (opening) panelMs else pageMs))
        }
    }
    val showDigits = if (wide) p[wideDigits] == true else p.enabled(2)
    val digits = layer == 0 && pad == null && showDigits
    fun enter() {
        if (editing != null) {
            if (editing.field != 2) query = editing.select(editing.field+1,query)
            else if (query.length < 4096) query += "\n"
        }
        else if (namingFolder) acceptFolderName()
        else if (search) panel = target
        else {
            ime.resetEdits()
            suppressAuto = false
            if (!ime.sendDefaultEditorAction(true)) ime.sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
    }
    val rowCount = if (digits) 5 else 4
    val screen = LocalConfiguration.current.screenHeightDp
    // Android's hide/switch buttons have larger touch bounds than the
    // gesture bar inset, particularly at the ends of a landscape footer.
    val bottom = if (floating) 4.dp else {
        val configured = if (wide) p[wideBottom] ?: 0 else p[bottomSpace] ?: 6
        val safe = bottomInset() + configured.dp
        if (keys.wide) maxOf(safe,48.dp) else safe
    }
    val inset = when {
        floating -> 2
        wide -> p[wideInset] ?: 12
        else -> p[sideInset] ?: 2
    }
    val usableWidth = LocalConfiguration.current.screenWidthDp - 2*inset
    val gap = if (mode == 4 && usableWidth >= 480) (usableWidth*(p[keys.gap] ?: 22)/100f).dp else 0.dp
    val available = if (floating) screen*.90f - 98 - bottomInset().value else screen * .78f - 52 - bottom.value
    val desired = when {
        floating -> p[keys.row] ?: keys.defaultRow
        wide -> p[wideHeight] ?: DEFAULT_WIDE_HEIGHT
        else -> p[height] ?: DEFAULT_ROW_HEIGHT
    }
    // Keep the search keys stationary as results arrive and respect the IME height cap.
    val inlineTranslation = translating && search && translationPage == null
    val resultsHeight = if (inlineTranslation)
        (available - 30*rowCount).coerceIn(96f,180f).dp
    else if ((symbols || searchable) && search)
        (available - 30*rowCount).coerceIn(40f,if (wide) 48f else 96f).dp else 0.dp
    val size = minOf(desired,((available-resultsHeight.value)/rowCount).toInt().coerceAtLeast(
        if (resultsHeight > 0.dp) 26 else 30)).dp
    // A local callable reference can compare equal across input sessions even
    // when it closes over a different Shift state. Share the current lambda.
    val limit = if (namingFolder) 32 else if (editing != null || target == "fonts") 4096 else if (target == "clips" || target == "translate") Int.MAX_VALUE else 256
    val type: (String) -> Unit = { text ->
        val value = if (layer != 0) text else if (upper()) text.keyUpper() else text.lowercase()
        when {
            translating -> original = ime.typeOriginal(original,value)
            search -> if (query.length + value.length <= limit) query += value
            text.length == 1 && (text[0] in punctuationMarks || text[0] in closingMarks) -> ime.typePunctuation(text[0])
            text == " " -> ime.typeSpace()
            style != null -> ime.send(decorate(value,requireNotNull(style)))
            layer == 0 && value.length == 1 && value[0].isLetter() -> ime.typeLetter(value)
            else -> ime.send(value)
        }
        if (shift == 1) shift = 0
        last = 0L
        suppressAuto = false
    }
    fun language() {
        if (followLanguage) ime.nextLanguage() else style = null
        layer = 0
        shift = 0
    }
    fun upAction(key: Shortcut): UpGesture? {
        val action = key.action(p)
        if (search || action == UpAction.NONE) return null
        return UpGesture(action) { delta ->
            if (delta != 0 && (action == UpAction.SELECT || action == UpAction.SELECT_WORDS || action == UpAction.MOVE_WORDS)) {
                val direction = if (delta < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
                repeat(kotlin.math.abs(delta).coerceAtMost(32)) {
                    ime.navigate(direction,action != UpAction.MOVE_WORDS,byWord = action != UpAction.SELECT)
                }
            } else if (delta == 0) {
                query = ""
                when (action) {
                    UpAction.EDIT -> panel = "edit"
                    UpAction.CLIPS -> panel = "clips"
                    UpAction.EMOJI -> { group = ALL_EMOJI; panel = "emoji" }
                    UpAction.SYMBOLS -> { group = UNICODE_HOME; panel = "unicode" }
                    UpAction.MACROS -> panel = "macros"
                    UpAction.LANGUAGE -> language()
                    UpAction.UNDO -> ime.editorAction(android.R.id.undo)
                    UpAction.REDO -> ime.editorAction(android.R.id.redo)
                    UpAction.HOME -> ime.navigate(KeyEvent.KEYCODE_MOVE_HOME,false)
                    UpAction.END -> ime.navigate(KeyEvent.KEYCODE_MOVE_END,false)
                    UpAction.HIDE -> ime.requestHideSelf(0)
                    UpAction.WORD -> ime.selectWord()
                    UpAction.LINE -> ime.selectLine()
                    UpAction.TOOLS -> panel = "tools"
                    UpAction.THEMES -> panel = "themes"
                    UpAction.PLAIN -> ime.editorAction(android.R.id.pasteAsPlainText)
                    UpAction.NONE,UpAction.SELECT,UpAction.MOVE_WORDS,UpAction.SELECT_WORDS -> Unit
                }
            }
        }
    }
    BoardBackground(p,Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 22.dp,topEnd = 22.dp)),
        paused = ime.backgroundPaused) {
        Box(Modifier.fillMaxWidth().padding(horizontal = inset.dp).padding(top = 3.dp, bottom = bottom),
            contentAlignment = when (hand) {
                1 -> AbsoluteAlignment.CenterRight
                2 -> AbsoluteAlignment.CenterLeft
                else -> Alignment.Center
            }) {
            if (hand != 0) {
                val right = hand == 1
                val control = minOf(46.dp,(barHeight + size*rowCount - 9.dp)/4)
                Column(
                    Modifier.align(if (right) AbsoluteAlignment.CenterLeft else AbsoluteAlignment.CenterRight)
                        .fillMaxWidth(1f-handFraction),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    FilledTonalIconButton({ changeMode(if (right) 2 else 1) },Modifier.size(control)) {
                        Glyph(if (right) R.drawable.ic_left else R.drawable.ic_right,
                            if (right) "Переместить влево" else "Переместить вправо")
                    }
                    for (delta in listOf(3,-3)) {
                        val width = p[keys.hand] ?: keys.defaultHand
                        FilledTonalIconButton({
                            ime.boardSetting(keys.hand,(width+delta).coerceIn(keys.handRange))
                        },modifier = Modifier.size(control),enabled = width+delta.coerceIn(-1,1) in keys.handRange) {
                            Text(if (delta > 0) "+" else "−",fontSize = 19.sp)
                        }
                    }
                    Row {
                        if (usableWidth >= 480) FilledTonalIconButton({ changeMode(4) },Modifier.size(control)) {
                            Glyph(R.drawable.ic_split,"Разделить клавиатуру")
                        }
                        FilledTonalIconButton({ changeMode(0) },Modifier.size(control)) {
                            Glyph(R.drawable.ic_keyboard, "На всю ширину")
                        }
                    }
                }
            }
            Column(Modifier.fillMaxWidth(if (hand == 0) 1f else handFraction)) {
                val activeStyle = style
                if (symbols) key(ime.session,catalog) {
                    Characters(ime,p,barHeight,if (search) resultsHeight else size * rowCount,
                        catalog == "emoji",search,query,group,
                        choose = { group = it; query = ""; panel = catalog },
                        search = ::startSearch,clear = { query = "" },
                        rootBack = ::back,fromTools = fromTools)
                } else if (translating) key(ime.session) {
                    val height = barHeight + if (inlineTranslation) resultsHeight else size * rowCount
                    PanelSurface(height) {
                        TranslationPanel(ime,p,height,translationPage,{ translationPage = it },original,{ original = it },
                            search,::startSearch,::back,if (fromTools) "К инструментам" else "К буквам",::closePanel)
                    }
                } else if (namingFolder) {
                    PanelBar(barHeight,query.ifEmpty { "Новая папка" },::backToPanel,"Отменить название",
                        openSearch = {},searchLabel = "Название папки",editing = true,cursor = query.isNotEmpty(),
                        clear = if (query.isNotEmpty()) ({ query = "" }) else null)
                } else if (editing != null) {
                    PanelBar(barHeight,editing.label,{ editing.cancel(query,::finishDraft) },"Отменить шаблон") {
                        if (!editing.discard) PanelChip("Сохранить",active = true) { editing.save(ime,query,::finishDraft) }
                    }
                } else if (panel.isNotEmpty()) {
                    val title = when (catalog) {
                        "tools" -> "Инструменты"
                        "fonts" -> "Ввести фразу"
                        "clips" -> "Поиск в буфере"
                        "macros" -> "Поиск шаблонов"
                        else -> Tool.entries.firstOrNull { it.id == catalog }?.title.orEmpty()
                    }
                    val canSearch = !clipDetail && (search || searchable)
                    PanelBar(barHeight,(if (catalog == "fonts") query else query.takeLast(32)).takeIf { canSearch && it.isNotEmpty() } ?: if (clipFilters.destination != null && clipDetail) "Папка" else if (clipDetail) "Буфер обмена" else title,
                        back = ::back,
                        backLabel = when { translationPage != null -> "К переводчику"; search -> "Назад к панели"; clipDetail && clipFilters.destination != null -> "К записи"; clipDetail -> "К записям"; fromTools && panel != "tools" -> "К инструментам"; else -> "К буквам" },
                        openSearch = if (canSearch) ({ if (!search) startSearch() }) else null,
                        editing = catalog == "fonts",cursor = catalog == "fonts" && search,searchLabel = title,clear = if (canSearch && query.isNotEmpty()) ({ query = "" }) else null) {
                        if (catalog == "clips" && !search && !clipDetail)
                            PanelChip("•••",description = "Ещё действия") { clipFilters.more = true }
                        if (catalog == "macros" && !search && ime.supportsMacros && ime.availableMacros.size < 100)
                            PanelIcon(R.drawable.ic_plus,"Создать шаблон",true) { editMacro(null) }
                    }
                } else if (activeStyle != null) {
                    Row(Modifier.fillMaxWidth().height(barHeight).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        val sample = remember(activeStyle) { decorate(writingSample(activeStyle),activeStyle) }
                        Text(sample,Modifier.weight(1f),
                            color = LocalKeyColors.current.board.ink(),maxLines = 1)
                        FilledTonalButton({ style = null }) { Text("Обычный") }
                    }
                } else BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val scale = minOf(maxWidth.value/365f,barHeight.value/44f,size.value/48f).coerceIn(.76f,1f)
                    val density = LocalDensity.current
                    CompositionLocalProvider(LocalDensity provides Density(density.density,density.fontScale*scale)) {
                        Toolbar(ime, barHeight,scale, panel, if (gap > 0.dp) 4 else hand, p[toolbarOrder],p[quickCount] ?: 5) { id ->
                            when (id) {
                                "float" -> changeMode(if (floating) 0 else 3)
                                "hand" -> changeMode(if (gap > 0.dp) 0 else (hand + 1) % 3)
                                "settings" -> ime.startActivity(Intent(ime,MainActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                "favorites" -> {
                                    query = ""
                                    group = "Избранное"
                                    panel = "unicode"
                                }
                                else -> {
                                    query = ""
                                    group = if (id == "emoji") ALL_EMOJI else UNICODE_HOME
                                    panel = if (panel == id) "" else id
                                }
                            }
                        }
                    }
                }
                val area = size * rowCount
                Column(Modifier.fillMaxWidth().then(if (panelMs > 0) Modifier.graphicsLayer {
                    translationX = if (transition == 0) shiftX.value.dp.toPx() else 0f
                    translationY = (shiftY.value + if (transition == 1) shiftX.value else 0f).dp.toPx()
                    scaleX = if (transition == 2) 1f - kotlin.math.abs(shiftX.value)*.009f else 1f
                    scaleY = scaleX
                    alpha = 1f - (kotlin.math.abs(shiftX.value) + kotlin.math.abs(shiftY.value)) * .021f
                } else Modifier)) {
                    if (searchable) {
                        // Keep the same source, filters and insertion handlers when the keys appear.
                        val viewport = if (search) resultsHeight else area
                        PanelSurface(viewport) {
                            when (catalog) {
                                "clips" -> Clips(ime,viewport,query,clipFilters,search,::startSearch,::acceptFolderName)
                                "macros" -> if (editing != null) TemplateFields(editing,query,::finishDraft) { query = it } else QuickMacros(ime,viewport,query,macroCategory,
                                    { macroCategory = it },search,::editMacro,::closePanel)
                                "fonts" -> DecorativePanel(viewport,query,cyrillic,{ cyrillic = it },search,{ ime.send(it) }) {
                                    style = it
                                    layer = 0
                                    closePanel()
                                }
                                else -> Unit
                            }
                        }
                    }
                    when (if (translating && translationPage != null) "translate" else panel) {
                        "themes" -> PanelSurface(area) {
                            QuickThemes(ime,p,area,::closePanel)
                        }
                        "translate" -> Unit
                        "edit" -> PanelSurface(area) {
                            TextTools(ime,area)
                        }
                        "tools" -> PanelSurface(area) {
                            ToolGrid(area,hand != 0,toolScroll,p[toolbarOrder],p[quickCount] ?: 5,{ ime.boardSetting(toolbarOrder,it) }) { tool ->
                                query = ""
                                fromTools = true
                                when (tool) {
                                    Tool.FLOAT -> { panel = ""; changeMode(if (floating) 0 else 3) }
                                    Tool.HAND -> { changeMode(if (gap > 0.dp) 0 else (hand + 1) % 3); panel = "" }
                                    Tool.SETTINGS -> ime.startActivity(Intent(ime,MainActivity::class.java)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    Tool.FAVORITES -> { group = "Избранное"; panel = "unicode" }
                                    else -> {
                                        group = if (tool == Tool.EMOJI) ALL_EMOJI else UNICODE_HOME
                                        panel = tool.id
                                    }
                                }
                            }
                        }
                        "unicode","emoji","fonts","clips","macros" -> Unit
                        else -> if (pad != null) {
                            PageSlide(if (extra) 1 else 0,pageMs,transition) { page ->
                                NumberPad(ime,pad,page == 1,size,{ extra = !extra },::enter)
                            }
                        } else key(ime.session,search) { PageSlide(layer,pageMs,transition) { page ->
                            val displayShift = if (page != 0) 0 else if (shift == 2) 2 else if (upper()) 1 else 0
                            val edges = if (page == 0 && ime.allowsTypingAssistance && !search && p[smartEdges] != false)
                                remember(layout,gap > 0.dp) { TouchEdges(layout,gap > 0.dp) } else null
                            val rows = if (page == 0) layout.rows else symbolRows(page,lang)
                            if (page == 0 && showDigits) Row {
                                "1234567890".forEachIndexed { j,ch ->
                                    if (gap > 0.dp && j == 5) Spacer(Modifier.width(gap))
                                    Key(ch.toString(),size,alternatives = keyVariants(1,ch),tap = type)
                                }
                            }
                            rows.forEachIndexed { i, row ->
                                val sideWeight = if (page == 0) layout.side else 1.45f
                                val split = if (gap > 0.dp) SplitRow(row.length,if (i == 2) sideWeight else 0f) else null
                                Row(Modifier.fillMaxWidth()) {
                                    if (i == 2) Key(if (page > 0) {
                                        if (page == 1) "=\\<" else "?123"
                                    } else listOf("⇧","⬆","⇪")[displayShift],size,sideWeight*(split?.leftScale ?: 1f),true,
                                        gesture = if (page == 0) "shift" else "",
                                        edge = edges?.shift,adjacentTap = type,
                                        up = if (page == 0) upAction(Shortcut.SHIFT) else null) {
                                        if (page > 0) layer = 3 - page
                                        else {
                                            val now = SystemClock.uptimeMillis()
                                            val wasUpper = upper()
                                            shift = when {
                                                p.enabled(5) && last != 0L && now - last < 370 -> 2
                                                !wasUpper -> 1
                                                else -> 0
                                            }
                                            suppressAuto = shift == 0
                                            last = if (shift == 2) 0L else now
                                        }
                                    }
                                    row.forEachIndexed { j,ch ->
                                        if (j == split?.left) Spacer(Modifier.width(gap))
                                        val options = if (page == 0) layout.options(i,j,ch) else keyVariants(page,ch)
                                        Key(if (displayShift > 0) ch.toString().keyUpper() else ch.toString(),size,
                                            width = split?.scale(j) ?: 1f,splitGap = gap,
                                            alternatives = if (displayShift > 0) options.keyUpper() else options,
                                            layout = layout,edge = edges?.rows?.get(i)?.get(j),
                                            previewSwipe = if (search) null else { { ime.beginGlidePreview(upper(),shift == 2) } },
                                            swipe = if (page == 0 && (search || style == null) && p[glideEnabled] == true && (search || ime.allowsTypingAssistance)) {
                                                { path ->
                                                    val accepted = if (translating) {
                                                        val next = ime.swipeOriginal(original,path,upper(),shift == 2)
                                                        if (next != null) original = next
                                                        next != null
                                                    } else if (search) {
                                                        val word = ime.glideQuery(path,query,upper(),shift == 2)
                                                        if (word != null) query = query.withSearchWord(word,limit)
                                                        word != null
                                                    } else ime.glide(path,upper(),shift == 2)
                                                    if (accepted) {
                                                        if (shift == 1) shift = 0
                                                        suppressAuto = false
                                                        last = 0L
                                                    }
                                                }
                                            } else null, tap = type)
                                    }
                                    if (i == 2) Key("⌫",size,sideWeight*(split?.rightScale ?: 1f),true,
                                        gesture = "delete",edge = edges?.delete,adjacentTap = type,up = upAction(Shortcut.DELETE),move = { delta ->
                                        if (translating) repeat((-delta).coerceAtLeast(0)) { original = original.erase(false,word = true) }
                                        else if (search) repeat((-delta).coerceAtLeast(0)) { query = query.trimEnd().dropLastWhile { !it.isWhitespace() } }
                                        else ime.eraseWord(-delta)
                                    }) {
                                        if (translating) original = original.erase(p[eraseGlide] != false)
                                        else if (search) query = query.withoutLastCodePoint()
                                        else ime.backspace()
                                    }
                                }
                            }
                            Row {
                                Key(if (page == 0) "?123" else "ABC",size,MODE_WEIGHT,true) {
                                    layer = if (page == 0) 1 else 0
                                    shift = 0
                                }
                                Key("🌐",size,GLOBE_WEIGHT,true,up = upAction(Shortcut.GLOBE)) { language() }
                                Key(",",size,alternatives = ";:«»",tap = type)
                                val spaceGesture: (Int) -> Unit = { n ->
                                    if (n == 0) language() else if (translating) original = original.move(n) else if (!search) ime.moveCursor(n)
                                }
                                Key(lang.title,size,if (gap > 0.dp) SPACE_LEFT else SPACE_WEIGHT,true,
                                    edge = edges?.space,adjacentTap = type,
                                    gesture = "space",up = upAction(Shortcut.SPACE),move = spaceGesture) { type(" ") }
                                if (gap > 0.dp) {
                                    Spacer(Modifier.width(gap))
                                    Key(lang.title,size,SPACE_RIGHT,true,gesture = "space",up = upAction(Shortcut.SPACE),
                                        edge = edges?.rightSpace,adjacentTap = type,
                                        move = spaceGesture) { type(" ") }
                                }
                                Key(".",size,alternatives = "!?…–",tap = type)
                                Key(if (search) "✓" else ime.actionLabel,size,ENTER_WEIGHT,true,gesture = "enter",up = upAction(Shortcut.ENTER)) { enter() }
                            }
                        } }
                    }
                }
            }
        }
    }
}

// Insets delivered to the attached IME can change from zero to the full
// three-button bar after the first keystroke. Resolve them once per view
// and display configuration so that a typing burst cannot move the keys.
@Composable
internal fun bottomInset(): Dp {
    val view = LocalView.current
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val bars = WindowInsets.navigationBars
    return remember(view, density, config.orientation, config.screenWidthDp, config.screenHeightDp) {
        val raw = if (Build.VERSION.SDK_INT >= 30) {
            val window = view.context.getSystemService(android.view.WindowManager::class.java)
            val metrics = window?.currentWindowMetrics?.windowInsets
            (metrics ?: view.rootWindowInsets)?.getInsetsIgnoringVisibility(AndroidInsets.Type.navigationBars())?.bottom
        } else view.rootWindowInsets?.stableInsetBottom
        with(density) { maxOf(raw ?: 0,bars.getBottom(density)).toDp().coerceAtLeast(24.dp) }
    }
}

private val emptyHints = Hints()

@Composable
private fun Toolbar(ime: Keyboard, barHeight: Dp, scale: Float, panel: String, hand: Int, order: String?, count: Int, select: (String) -> Unit) {
    val c = LocalKeyColors.current
    val ink = c.board.ink()
    val preview = if (panel.isEmpty()) ime.previewWord else ""
    if (preview.isNotEmpty()) {
        Box(Modifier.fillMaxWidth().height(barHeight).padding(horizontal = 12.dp,vertical = 2.dp),
            contentAlignment = Alignment.Center) {
            Text(preview, Modifier.background(c.action,RoundedCornerShape(50))
                .padding(horizontal = 20.dp,vertical = 3.dp), color = c.action.ink(),
                style = MaterialTheme.typography.titleMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        return
    }
    if (panel.isEmpty() && ime.canRestoreWords) {
        Row(Modifier.fillMaxWidth().height(barHeight).padding(horizontal = 5.dp),
            verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton({ select("tools") },Modifier.size(38.dp)) {
                KeyLabel("⋯",LocalContentColor.current,(21*scale).sp)
            }
            Surface(onClick = ime::restoreWords, modifier = Modifier.weight(1f).fillMaxHeight().padding(vertical = 3.dp),
                shape = RoundedCornerShape(50),color = c.action,contentColor = c.symbol) {
                Box(contentAlignment = Alignment.Center) {
                    Text("Вернуть удалённое",maxLines = 1,overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(ime::dismissDeletion) { KeyLabel("✕",ink) }
        }
        return
    }
    // Hidden tools do not subscribe to changes of the suggestion strip.
    val offers = if (panel.isEmpty()) ime.offers else emptyList()
    val clip = if (panel.isEmpty() && offers.isEmpty()) ime.pastePreview else ""
    val offerPaste = clip.isNotBlank()
    val hints = if (panel.isEmpty() && (offers.isEmpty() || offers.first().tail.isNotEmpty()) && !offerPaste) ime.hints else emptyHints
    val hasContent = panel.isEmpty() && (offerPaste || offers.isNotEmpty() || hints.words.isNotEmpty())
    Row(Modifier.fillMaxWidth().height(barHeight).padding(horizontal = 5.dp,vertical = if (barHeight < 46.dp) 1.dp else 3.dp)
        .background(lerp(c.board,ink,.065f).copy(alpha = .86f),RoundedCornerShape(50)),
        verticalAlignment = Alignment.CenterVertically) {
        when {
            hasContent -> {
                FilledTonalIconButton({ select("tools") }, Modifier.size(38.dp),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = c.action, contentColor = c.symbol)) {
                    KeyLabel("⋯",LocalContentColor.current,(21*scale).sp)
                }
                if (offers.isNotEmpty()) {
                    for (offer in offers) {
                        Box(Modifier.weight(if (offer.punctuation != null) 2f else 1f).fillMaxHeight().clip(RoundedCornerShape(50))
                            .background(c.action).clickable { ime.accept(offer) }.padding(horizontal = 6.dp),
                            contentAlignment = Alignment.Center) {
                            Text(when {
                                offer.punctuation != null -> offer.label
                                offer.macro != null -> offer.macro.command + " · " + offer.label
                                else -> "= " + offer.label
                            },
                                color = c.symbol,maxLines = 1,overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (offerPaste) {
                    Surface(onClick = ime::paste, modifier = Modifier.weight(1f).padding(start = 6.dp),
                        shape = RoundedCornerShape(50), color = c.action, contentColor = c.symbol) {
                        Row(Modifier.fillMaxHeight().padding(horizontal = 12.dp*scale),
                            verticalAlignment = Alignment.CenterVertically) {
                            if (ime.previewImage.isEmpty()) Glyph(R.drawable.ic_clipboard,"Буфер обмена")
                            else ClipPhoto(ime.previewImage,Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)))
                            Text(clip,Modifier.padding(start = 8.dp),style = MaterialTheme.typography.bodyMedium,maxLines = 1,overflow = TextOverflow.Ellipsis)
                        }
                    }
                    IconButton(ime::dismissPaste) { KeyLabel("✕",ink) }
                } else {
                    hints.words.take(if (offers.isEmpty()) 3 else 2).forEach { word ->
                        val highlight = hints.correction == word
                        Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(50))
                            .background(if (highlight) c.action else Color.Transparent).clickable { ime.replace(word) }
                            .padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                            Text(word, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = if (highlight) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center, color = if (highlight) c.symbol else ink)
                        }
                    }
                }
            }
            else -> {
                val pinned = remember(order,count) { visibleTools(order).take(count) }
                pinned.forEach { tool ->
                    val id = tool.id
                    val title = tool.icon(hand)
                    val active = panel == id || (tool == Tool.HAND && hand != 0)
                    val fill = when {
                        active -> c.action
                        else -> lerp(c.board,ink,.09f)
                    }
                    Surface(onClick = {
                        select(id)
                    }, modifier = Modifier.weight(1f).padding(2.dp),
                        shape = RoundedCornerShape(if (active) 50 else 28),
                        color = fill,contentColor = if (active) c.symbol else ink.copy(alpha=.90f)) {
                        Box(Modifier.height(38.dp),contentAlignment = Alignment.Center) {
                            KeyLabel(title,LocalContentColor.current,(21*scale).sp)
                        }
                    }
                }
                FilledIconButton({ select(if (panel == "tools") "" else "tools") },
                    Modifier.padding(start = 4.dp).size(38.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = c.enter,contentColor = c.enter.ink())) {
                    KeyLabel(if (panel == "tools") "✕" else "⋯",LocalContentColor.current,(21*scale).sp)
                }
            }
        }
    }
}
