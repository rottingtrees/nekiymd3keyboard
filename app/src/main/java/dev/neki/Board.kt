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

import android.view.KeyEvent
import android.os.SystemClock
import androidx.compose.ui.platform.LocalConfiguration


@Composable
fun Board(ime: Keyboard, p: Preferences) {
    BoardFrame(ime,p) { keys,mode ->
        KeyHost(p,ime.session) { KeyboardBody(ime,p,keys,mode) }
    }
}

@Composable
private fun KeyboardBody(ime: Keyboard, p: Preferences, keys: BoardMode, mode: Int) {
    var panel by remember(ime.session) { mutableStateOf("") }
    var query by remember(ime.session) { mutableStateOf("") }
    val floating = mode == 3
    val hand = if (floating) 0 else mode
    val handFraction = (p[keys.hand] ?: keys.defaultHand)/100f
    val wide = keys.wide && p[wideCustom] != false
    val barHeight = if (wide) 36.dp else 46.dp
    fun changeMode(next: Int) = ime.boardSetting(keys.mode,next)
    var style by remember(ime.session) { mutableStateOf<Int?>(null) }
    val layout = if (style == null) ime.layout else remember { LetterLayout(Language.EN) }
    val lang = layout.language
    var layer by remember(ime.session) { mutableIntStateOf(0) }
    val autoCaps = p.enabled(8)
    var shift by remember(ime.session,autoCaps) { mutableIntStateOf(0) }
    var last by remember(ime.session,autoCaps) { mutableLongStateOf(0L) }
    var target by remember(ime.session) { mutableStateOf("clips") }
    var group by remember(ime.session) { mutableStateOf("Стрелки") }
    val search = panel == "search"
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
        layer = 0
    }
    var suppressAuto by remember(ime.session,autoCaps) { mutableStateOf(false) }
    fun upper() = layer == 0 && (shift > 0 ||
        (!search && autoCaps && ime.capitalize && !suppressAuto))
    val displayShift = if (shift == 2) 2 else if (upper()) 1 else 0
    val panelMs = p.panelDuration
    val pageMs = p.pageDuration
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
            axis.animateTo(0f,tween(panelMs))
        }
    }
    val showDigits = if (wide) p[wideDigits] == true else p.enabled(2)
    val digits = layer == 0 && pad == null && showDigits
    fun enter() {
        if (search) panel = target
        else {
            ime.resetEdits()
            suppressAuto = false
            if (!ime.sendDefaultEditorAction(true)) ime.sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
    }
    val rowCount = if (digits) 5 else 4
    val screen = LocalConfiguration.current.screenHeightDp
    val bottom = if (floating) 4.dp else bottomInset() + (if (wide) p[wideBottom] ?: 0 else p[bottomSpace] ?: 6).dp
    val inset = when {
        floating -> 2
        wide -> p[wideInset] ?: 12
        else -> p[sideInset] ?: 2
    }
    val available = if (floating) screen*.90f - 98 - bottomInset().value else screen * .78f - 52 - bottom.value
    val desired = when {
        floating -> p[keys.row] ?: keys.defaultRow
        wide -> p[wideHeight] ?: DEFAULT_WIDE_HEIGHT
        else -> p[height] ?: DEFAULT_ROW_HEIGHT
    }
    val size = minOf(desired,(available/rowCount).toInt().coerceAtLeast(30)).dp
    // A local callable reference can compare equal across input sessions even
    // when it closes over a different Shift state. Share the current lambda.
    val type: (String) -> Unit = { text ->
        val value = if (layer != 0) text else if (upper()) text.keyUpper() else text.lowercase()
        when {
            search -> if (target == "clips" || target == "translate" || query.length < 256) query += value
            text.length == 1 && text[0] in punctuationMarks -> ime.typePunctuation(text[0])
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
        if (style == null) ime.nextLanguage() else style = null
        layer = 0
        shift = 0
    }
    BoardBackground(p,Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 22.dp,topEnd = 22.dp))) {
        Box(Modifier.fillMaxWidth().padding(horizontal = inset.dp).padding(top = 3.dp, bottom = bottom),
            contentAlignment = when (hand) {
                1 -> AbsoluteAlignment.CenterRight
                2 -> AbsoluteAlignment.CenterLeft
                else -> Alignment.Center
            }) {
            if (hand != 0) {
                val right = hand == 1
                Column(
                    Modifier.align(if (right) AbsoluteAlignment.CenterLeft else AbsoluteAlignment.CenterRight)
                        .fillMaxWidth(1f-handFraction),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    FilledTonalIconButton({ changeMode(if (right) 2 else 1) }) {
                        Glyph(if (right) R.drawable.ic_left else R.drawable.ic_right,
                            if (right) "Переместить влево" else "Переместить вправо")
                    }
                    for (delta in listOf(3,-3)) {
                        val width = p[keys.hand] ?: keys.defaultHand
                        FilledTonalIconButton({
                            ime.boardSetting(keys.hand,(width+delta).coerceIn(keys.handRange))
                        },modifier = Modifier.size(36.dp),enabled = width+delta.coerceIn(-1,1) in keys.handRange) {
                            Text(if (delta > 0) "+" else "−",fontSize = 19.sp)
                        }
                    }
                    FilledTonalIconButton({ changeMode(0) }) {
                        Glyph(R.drawable.ic_keyboard, "На всю ширину")
                    }
                }
            }
            Column(Modifier.fillMaxWidth(if (hand == 0) 1f else handFraction)) {
                val activeStyle = style
                if (activeStyle != null) {
                    Row(Modifier.fillMaxWidth().height(barHeight).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(decorate("Abc 123",activeStyle),Modifier.weight(1f),
                            color = LocalKeyColors.current.board.ink(),maxLines = 1)
                        FilledTonalButton({ style = null }) { Text("Обычный") }
                    }
                } else Toolbar(ime, barHeight, panel, query, target, hand, p[toolbarOrder],p[quickCount] ?: 5) { id ->
                    when (id) {
                        "float" -> changeMode(if (floating) 0 else 3)
                        "hand" -> changeMode((hand + 1) % 3)
                        "settings" -> ime.startActivity(Intent(ime,MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        "return" -> panel = target
                        "favorites" -> {
                            query = ""
                            group = "Избранное"
                            panel = "unicode"
                        }
                        else -> {
                            query = ""
                            group = if (id == "emoji") ALL_EMOJI else "Стрелки"
                            panel = if (panel == id) "" else id
                        }
                    }
                }
                val area = size * rowCount
                Column(Modifier.fillMaxWidth().then(if (panelMs > 0) Modifier.graphicsLayer {
                    translationX = shiftX.value.dp.toPx()
                    translationY = shiftY.value.dp.toPx()
                    alpha = 1f - (kotlin.math.abs(shiftX.value) + kotlin.math.abs(shiftY.value)) * .021f
                } else Modifier)) {
                    when (panel) {
                        "macros" -> Surface(shape = RoundedCornerShape(20.dp)) {
                            QuickMacros(ime,area) { panel = "" }
                        }
                        "themes" -> Surface(shape = RoundedCornerShape(20.dp)) {
                            QuickThemes(ime,p,area) { panel = "" }
                        }
                        "translate" -> Surface(shape = RoundedCornerShape(20.dp)) {
                            TranslationPanel(ime,p,area,query,{ query = it },::startSearch) {
                                query = ""
                                panel = ""
                            }
                        }
                        "edit" -> Surface(shape = RoundedCornerShape(20.dp)) {
                            TextTools(ime,area) { panel = "" }
                        }
                        "tools" -> Surface(shape = RoundedCornerShape(20.dp)) {
                            ToolGrid(area,p[toolbarOrder],p[quickCount] ?: 5,{ ime.boardSetting(toolbarOrder,it) }) { tool ->
                                query = ""
                                when (tool) {
                                    Tool.FLOAT -> { panel = ""; changeMode(if (floating) 0 else 3) }
                                    Tool.HAND -> { changeMode((hand + 1) % 3); panel = "" }
                                    Tool.SETTINGS -> ime.startActivity(Intent(ime,MainActivity::class.java)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    Tool.FAVORITES -> { group = "Избранное"; panel = "unicode" }
                                    else -> {
                                        group = if (tool == Tool.EMOJI) ALL_EMOJI else "Стрелки"
                                        panel = tool.id
                                    }
                                }
                            }
                        }
                        "fonts" -> Surface(shape = RoundedCornerShape(20.dp)) {
                            DecorativePanel(area,query,::startSearch,{ query = "" },{ ime.send(it) }) {
                                style = it
                                query = ""
                                panel = ""
                                layer = 0
                            }
                        }
                        "clips" -> Surface(shape = RoundedCornerShape(18.dp)) {
                            Clips(ime,area,query,::startSearch,{ query = "" })
                        }
                        "unicode","emoji" -> key(panel) {
                            Surface(shape = RoundedCornerShape(18.dp)) {
                                Characters(ime,p,area,panel == "emoji",query,group,{ group = it },::startSearch,{ query = "" })
                            }
                        }
                        else -> if (pad != null) {
                            PageSlide(if (extra) 1 else 0,pageMs) { page ->
                                NumberPad(ime,pad,page == 1,size,{ extra = !extra },::enter)
                            }
                        } else PageSlide(layer,pageMs) { page ->
                            val rows = if (page == 0) layout.rows else symbolRows(page,lang)
                            if (page == 0 && showDigits) Row {
                                "1234567890".forEach { Key(it.toString(),size,alternatives = keyVariants(1,it),tap = type) }
                            }
                            rows.forEachIndexed { i, row ->
                                val sideWeight = if (page == 0) layout.side else 1.45f
                                Row(Modifier.fillMaxWidth()) {
                                    if (i == 2) Key(if (page > 0) {
                                        if (page == 1) "=\\<" else "?123"
                                    } else listOf("⇧","⬆","⇪")[displayShift],size,sideWeight,true) {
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
                                        val options = if (page == 0) layout.options(i,j,ch) else keyVariants(page,ch)
                                        Key(if (displayShift > 0) ch.toString().keyUpper() else ch.toString(),size,
                                            alternatives = if (displayShift > 0) options.keyUpper() else options,
                                            layout = layout,
                                            swipe = if (page == 0 && !search && style == null && p[glideEnabled] == true && ime.canGlide) {
                                                { path ->
                                                    val accepted = ime.glide(path,upper(),shift == 2)
                                                    if (accepted) {
                                                        if (shift == 1) shift = 0
                                                        suppressAuto = false
                                                        last = 0L
                                                    }
                                                    accepted
                                                }
                                            } else null, tap = type)
                                    }
                                    if (i == 2) Key("⌫",size,sideWeight,true,gesture = "delete",move = { delta ->
                                        if (search) repeat(-delta) { query = query.trimEnd().dropLastWhile { !it.isWhitespace() } }
                                        else ime.eraseWord(-delta)
                                    }) {
                                        if (search) query = query.withoutLastCodePoint()
                                        else ime.backspace()
                                    }
                                }
                            }
                            Row {
                                Key(if (page == 0) "?123" else "ABC",size,1.5f,true) {
                                    layer = if (page == 0) 1 else 0
                                    shift = 0
                                }
                                Key("🌐",size,1.1f,true) { language() }
                                Key(",",size,alternatives = ";:«»",tap = type)
                                Key(lang.title,size,4.5f,true,
                                    gesture = "space",move = { n ->
                                        if (n == 0) language()
                                        else if (!search) ime.moveCursor(n)
                                    }) { type(" ") }
                                Key(".",size,alternatives = "!?…–",tap = type)
                                Key(if (search) "✓" else ime.actionLabel,size,1.6f,true,gesture = "enter") { enter() }
                            }
                        }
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

@Composable
private fun Toolbar(ime: Keyboard, barHeight: Dp, panel: String, query: String, target: String, hand: Int, order: String?, count: Int, select: (String) -> Unit) {
    val c = LocalKeyColors.current
    val ink = c.board.ink()
    val hints = ime.hints
    val clip = ime.pastePreview
    val offers = ime.offers
    val offerPaste = clip.isNotBlank() && offers.isEmpty()
    val hasContent = panel.isEmpty() && (offerPaste || offers.isNotEmpty() || hints.words.isNotEmpty())
    Row(Modifier.fillMaxWidth().height(barHeight).padding(horizontal = 5.dp,vertical = if (barHeight < 46.dp) 1.dp else 3.dp)
        .background(lerp(c.board,ink,.065f).copy(alpha = .86f),RoundedCornerShape(50)),
        verticalAlignment = Alignment.CenterVertically) {
        when {
            panel == "search" -> {
                IconButton({ select("return") }) { KeyLabel(if (target == "clips") "▤" else "⌕",ink) }
                Text((if (target == "translate") query.takeLast(32) else query).ifEmpty { when (target) { "clips" -> "Поиск в буфере"; "fonts" -> "Введите фразу"; "translate" -> "Введите текст для перевода"; else -> "Название, код или текст" } }, Modifier.weight(1f).clickable { select("return") }, color = ink,
                    maxLines = 1,overflow = TextOverflow.Ellipsis)
                IconButton({ select("return") }) { KeyLabel("✓",ink) }
            }
            hasContent -> {
                FilledTonalIconButton({ select("tools") }, Modifier.size(38.dp),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = c.action, contentColor = c.symbol)) {
                    KeyLabel("⋯",LocalContentColor.current)
                }
                if (offers.isNotEmpty()) {
                    for (offer in offers) {
                        Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(50))
                            .background(c.action).clickable { ime.accept(offer) }.padding(horizontal = 6.dp),
                            contentAlignment = Alignment.Center) {
                            Text(if (offer.macro == null) "= " + offer.label else offer.macro.command + " · " + offer.label,
                                color = c.symbol,maxLines = 1,overflow = TextOverflow.Ellipsis)
                        }
                    }
                } else if (offerPaste) {
                    Surface(onClick = ime::paste, modifier = Modifier.weight(1f).padding(start = 6.dp),
                        shape = RoundedCornerShape(50), color = c.action, contentColor = c.symbol) {
                        Row(Modifier.padding(horizontal = 12.dp,vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            if (ime.previewImage.isEmpty()) KeyLabel("▤",LocalContentColor.current)
                            else ClipPhoto(ime.previewImage,Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)))
                            Text(clip,Modifier.padding(start = 8.dp),maxLines = 1,overflow = TextOverflow.Ellipsis)
                        }
                    }
                    IconButton(ime::dismissPaste) { KeyLabel("✕",ink) }
                } else {
                    hints.words.forEach { word ->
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
                val pinned = remember(order,count) { toolSequence(order).take(count) }
                val showBack = panel.isNotEmpty() && panel != "tools" && Tool.BOARD !in pinned
                if (showBack) {
                    FilledTonalIconButton({ select("") },Modifier.size(38.dp)) {
                        KeyLabel("⌨",LocalContentColor.current)
                    }
                }
                pinned.take(if (showBack) count-1 else count).forEach { tool ->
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
                            KeyLabel(title,LocalContentColor.current)
                        }
                    }
                }
                FilledIconButton({ select(if (panel == "tools") "" else "tools") },
                    Modifier.padding(start = 4.dp).size(38.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = c.enter,contentColor = c.enter.ink())) {
                    KeyLabel(if (panel == "tools") "✕" else "⋯",LocalContentColor.current)
                }
            }
        }
    }
}

@Composable
private fun DecorativePanel(area: Dp, query: String, search: () -> Unit, clear: () -> Unit,
                            insert: (String) -> Unit, select: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().height(area).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (query.isEmpty()) "Латиница и цифры" else "Вставить фразу",Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium)
            TextButton(search) { Text(if (query.isEmpty()) "Ввести текст" else "Изменить") }
            if (query.isNotEmpty()) IconButton(clear) { Glyph(R.drawable.ic_close,"Сбросить фразу") }
        }
        listOf("Жирный","Рукописный","Готика","Моно").forEachIndexed { index,title ->
            val sample = remember(index,query) { decorate(query.ifEmpty { "Abc 123" },index) }
            Surface(onClick = { if (query.isEmpty()) select(index) else insert(sample) },
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                shape = RoundedCornerShape(16.dp),color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(Modifier.height(46.dp).padding(horizontal = 14.dp),verticalAlignment = Alignment.CenterVertically) {
                    Text(sample,Modifier.weight(1f),maxLines = 1,overflow = TextOverflow.Ellipsis)
                    Text(title,style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
