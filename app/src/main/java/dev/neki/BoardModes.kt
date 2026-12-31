package dev.neki

import android.content.res.Configuration
import android.view.KeyEvent
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.*
import kotlin.math.roundToInt

internal val quickCount = intPreferencesKey("quickCount")
internal const val DEFAULT_WIDE_HEIGHT = 39
internal val wideHeight = intPreferencesKey("wideHeight")
internal val wideBottom = intPreferencesKey("wideBottom")
internal val wideInset = intPreferencesKey("wideInset")
internal val wideDigits = booleanPreferencesKey("wideDigits")
internal val wideCustom = booleanPreferencesKey("wideCustom")

internal class BoardMode(val wide: Boolean) {
    private fun setting(name: String) = intPreferencesKey(if (wide) "wide.$name" else name)
    val mode = setting("boardMode")
    val gap = setting("splitSpace")
    val hand = setting("handWidth")
    val width = setting("floatingWidth")
    val row = setting("floatingRow")
    val x = setting("floatingX")
    val y = setting("floatingY")
    val defaultWidth = if (wide) 56 else 86
    val defaultHand = if (wide) 65 else 82
    val defaultRow = if (wide) 35 else 48
    val widthRange = (if (wide) 40 else 65)..98
    val handRange = (if (wide) 45 else 65)..86
    val ranges = mapOf(mode to 0..4,gap to 8..36,hand to handRange,width to widthRange,row to 30..64,x to 0..100,y to 0..100)
}

internal val portraitMode = BoardMode(false)
internal val landscapeMode = BoardMode(true)
internal val modeRanges = portraitMode.ranges + landscapeMode.ranges + mapOf(
    quickCount to 3..6,wideHeight to 30..60,wideBottom to 0..28,wideInset to 0..80
)

@Composable
internal fun Editor.ModeSettings() {
    SectionTitle("Размер и положение")
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val searchTab = LocalSearch.current?.hit?.tab
    var wide by remember(landscape) { mutableStateOf(if (searchTab != null) searchTab == 1 else landscape) }
    Options(listOf("Вертикально","Горизонтально"),if (wide) 1 else 0) { wide = it == 1 }
    val keys = if (wide) landscapeMode else portraitMode
    Group {
        Options(listOf("Обычная","Справа","Слева","Плавающая","Раздельная"),p[keys.mode] ?: 0) { save(keys.mode,it) }
        if (p[keys.mode] == 4) {
            Slide("Промежуток",keys.gap,22,8..36,"%")
            Note("Две половины и два пробела при ширине от 480 dp. В узком окне автоматически используется обычная клавиатура.")
        }
        Slide("Одна рука · ширина",keys.hand,keys.defaultHand,keys.handRange,"%")
        Slide("Плавающая · ширина",keys.width,keys.defaultWidth,keys.widthRange,"%")
        Slide("Плавающая · высота ряда",keys.row,keys.defaultRow,30..64)
        if (wide) {
            Toggle("Отдельные настройки при повороте",wideCustom,true)
            if (p[wideCustom] != false) {
                Slide("Высота обычного ряда",wideHeight,DEFAULT_WIDE_HEIGHT,30..60)
                Slide("Боковые поля",wideInset,12,0..80)
                Slide("Нижний отступ",wideBottom,0,0..28)
                Toggle("Цифры в горизонтальном режиме",wideDigits,false)
            }
        }
        TextButton({ change {
            keys.ranges.keys.forEach { remove(it) }
            if (wide) {
                remove(wideHeight); remove(wideBottom); remove(wideInset)
                remove(wideCustom); remove(wideDigits)
            }
        } }) { Text("Сбросить для этой ориентации") }
    }
}

@Composable
internal fun BoardFrame(ime: Keyboard,p: Preferences,content: @Composable (BoardMode,Int) -> Unit) {
    val config = LocalConfiguration.current
    val keys = if (config.orientation == Configuration.ORIENTATION_LANDSCAPE) landscapeMode else portraitMode
    val mode = p[keys.mode] ?: 0
    if (mode != 3) {
        content(keys,mode)
        return
    }
    DisposableEffect(ime) { onDispose { ime.setFloatingBounds(null) } }
    val safeBottom = bottomInset()
    BoxWithConstraints(Modifier.fillMaxWidth().height(config.screenHeightDp.dp)
        .windowInsetsPadding(WindowInsets.displayCutout).padding(top = 12.dp,bottom = safeBottom)) {
        var boardSize by remember(keys) { mutableStateOf(IntSize.Zero) }
        var position by remember(keys,p[keys.x],p[keys.y]) {
            mutableStateOf(Offset((p[keys.x] ?: 50)/100f,(p[keys.y] ?: 88)/100f))
        }
        val dx = (constraints.maxWidth-boardSize.width).coerceAtLeast(0)
        val dy = (constraints.maxHeight-boardSize.height).coerceAtLeast(0)
        val width = (maxWidth*((p[keys.width] ?: keys.defaultWidth)/100f)).coerceAtLeast(238.dp).coerceAtMost(maxWidth)
        val colors = keyboardColors(p,MaterialTheme.colorScheme)
        Column(Modifier.absoluteOffset { IntOffset((position.x*dx).roundToInt(),(position.y*dy).roundToInt()) }
            .width(width).onGloballyPositioned {
                boardSize = it.size
                ime.setFloatingBounds(it.boundsInWindow())
            }.clip(RoundedCornerShape(22.dp)).background(colors.board)) {
            val controlSize = minOf(width.value/15f,(p[keys.row] ?: keys.defaultRow)*.5f,22f).coerceAtLeast(15f)
            Row(Modifier.fillMaxWidth().height(38.dp),verticalAlignment = Alignment.CenterVertically) {
                IconButton({ ime.resizeFloating(keys,-1) },Modifier.size(38.dp)) {
                    Text("−",color = colors.board.ink(),fontSize = controlSize.sp)
                }
                Box(Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = "Переместить клавиатуру" }
                    .pointerInput(dx,dy) {
                        detectDragGestures(onDragEnd = { ime.savePosition(keys,position) }) { change,delta ->
                            change.consume()
                            position = Offset(if (dx == 0) position.x else (position.x+delta.x/dx).coerceIn(0f,1f),
                                if (dy == 0) position.y else (position.y+delta.y/dy).coerceIn(0f,1f))
                        }
                    },contentAlignment = Alignment.Center) {
                    Box(Modifier.width(52.dp).height(6.dp).background(colors.board.ink().copy(alpha=.56f),RoundedCornerShape(50)))
                }
                IconButton({ ime.resizeFloating(keys,1) },Modifier.size(38.dp)) {
                    Text("+",color = colors.board.ink(),fontSize = controlSize.sp)
                }
                IconButton({ ime.boardSetting(keys.mode,0) },Modifier.size(38.dp)) {
                    Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_keyboard),"Закрепить клавиатуру",
                        Modifier.size(controlSize.dp),tint = colors.board.ink())
                }
            }
            content(keys,mode)
        }
    }
}

// Round the headers and gaps independently, as Column does at layout time.
internal fun editRowPixels(available: Int,wide: Boolean,header: Int,gap: Int,minimum: Int,maximum: Int): Int {
    val rows = if (wide) 2 else 4
    val headers = if (wide) 2 else 3
    return ((available - headers*header - (headers+rows-1)*gap)/rows).coerceIn(minimum,maximum)
}

// At the lower scroll stop the selection and clipboard groups share
// the viewport. Sacrifice leading before shrinking targets or glyphs.
internal fun editHeadingPixels(available: Int,row: Int,gap: Int,preferred: Int,minimum: Int): Int =
    ((available - row*4 - gap*5)/2).coerceIn(minOf(minimum,preferred),preferred)

@Composable
internal fun TextTools(ime: Keyboard,area: Dp) {
    var selecting by remember { mutableStateOf(false) }
    val c = LocalKeyColors.current
    BoxWithConstraints(Modifier.fillMaxWidth().height(area).padding(horizontal = 4.dp)) {
        val wide = maxWidth >= 690.dp && area < 218.dp
        val groupWidth = if (wide) (maxWidth-8.dp)/2 else maxWidth
        val label = if (groupWidth < 370.dp) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium
        val titleStyle = MaterialTheme.typography.labelSmall
        val scale = maxOf(1f,lineSpace(label)/17.dp)
        val paired = groupWidth < 310.dp*scale
        val minimum = maxOf(32.dp,lineSpace(label)+6.dp)
        val tight = paired && !wide && area < minimum*4 + lineSpace(titleStyle)*2 + 10.dp
        val gap = if (tight) 1.dp else if (area < 220.dp) 2.dp else 3.dp
        val density = LocalDensity.current
        val heading = if (!tight) titleStyle else with(density) {
            val pixels = editHeadingPixels(constraints.maxHeight,minimum.roundToPx(),gap.roundToPx(),
                titleStyle.lineHeight.toDp().roundToPx(),(titleStyle.fontSize*1.17f).toDp().roundToPx())
            titleStyle.copy(lineHeight = pixels.toDp().toSp())
        }
        val header = lineSpace(heading)
        val measure = rememberTextMeasurer()
        val cursorLabel = remember(label,measure,density) {
            with(density) {
                listOf("В начало","В конец","‹ слово","слово ›").maxOf {
                    measure.measure(it,label,softWrap = false).size.width.toDp()
                } + 6.dp
            }
        }
        val cursorWidth = cursorLabel*2 + 34.dp*3 + 16.dp
        val cursorWeight = cursorLabel / 34.dp
        val row = with(LocalDensity.current) {
            editRowPixels(constraints.maxHeight,wide,header.roundToPx(),gap.roundToPx(),
                minimum.roundToPx(),maxOf(55.dp,minimum).roundToPx()).toDp()
        }
        @Composable fun title(text: String) {
            Text(text,Modifier.height(header).padding(start = 5.dp),style = heading,
                color = c.board.ink().copy(alpha = .82f),maxLines = 1)
        }
        @Composable fun RowScope.action(text: String,weight: Float = 1f,active: Boolean = false,click: () -> Unit) {
            val touch = remember { MutableInteractionSource() }
            Surface(onClick = click,interactionSource = touch,modifier = Modifier.weight(weight).height(row).respond(touch),
                color = uiColor(if (active) c.enter else c.key),contentColor = if (active) c.enter.ink() else c.ink,
                shape = activeShape(active)) {
                Box(Modifier.padding(horizontal = 2.dp),contentAlignment = Alignment.Center) {
                    Text(text,style = label,fontSize = if (text.length == 1) 20.sp else label.fontSize,
                        textAlign = TextAlign.Center,maxLines = 1)
                }
            }
        }
        @Composable fun buttons(minWidth: Dp,content: @Composable RowScope.() -> Unit) {
            val bounds = if (minWidth <= groupWidth) Modifier.fillMaxWidth() else
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).width(minWidth)
            Row(bounds,horizontalArrangement = Arrangement.spacedBy(4.dp),content = content)
        }
        @Composable fun cursor() {
            title("Курсор")
            buttons(cursorWidth) {
                action("↶") { selecting = false; ime.editorAction(android.R.id.undo) }
                action("В начало",cursorWeight) { ime.navigate(KeyEvent.KEYCODE_MOVE_HOME,selecting) }
                action("↑") { ime.navigate(KeyEvent.KEYCODE_DPAD_UP,selecting) }
                action("В конец",cursorWeight) { ime.navigate(KeyEvent.KEYCODE_MOVE_END,selecting) }
                action("↷") { selecting = false; ime.editorAction(android.R.id.redo) }
            }
            buttons(cursorWidth) {
                action("‹ слово",cursorWeight) { ime.navigate(KeyEvent.KEYCODE_DPAD_LEFT,selecting,byWord = true) }
                action("←") { ime.navigate(KeyEvent.KEYCODE_DPAD_LEFT,selecting) }
                action("↓") { ime.navigate(KeyEvent.KEYCODE_DPAD_DOWN,selecting) }
                action("→") { ime.navigate(KeyEvent.KEYCODE_DPAD_RIGHT,selecting) }
                action("слово ›",cursorWeight) { ime.navigate(KeyEvent.KEYCODE_DPAD_RIGHT,selecting,byWord = true) }
            }
        }
        @Composable fun pairs(first: @Composable RowScope.() -> Unit,second: @Composable RowScope.() -> Unit) {
            if (!paired) buttons(groupWidth) { first(); second() }
            else {
                buttons(182.dp*scale,first)
                buttons(182.dp*scale,second)
            }
        }
        @Composable fun actions() {
            title(if (selecting) "Выделение включено" else "Выделение")
            pairs({
                action("Выделять",1.25f,selecting) { selecting = !selecting }
                if (ime.allowsTypingAssistance) action("Слово") { selecting = false; ime.selectWord() }
            }, {
                if (ime.allowsTypingAssistance) action("Строка") { selecting = false; ime.selectLine() }
                action("Выбрать всё",1.55f) { selecting = false; ime.editorAction(android.R.id.selectAll) }
            })
            title("Буфер обмена")
            pairs({
                action("Копировать",1.2f) { selecting = false; ime.editorAction(android.R.id.copy) }
                action("Вырезать") { selecting = false; ime.editorAction(android.R.id.cut) }
            }, {
                action("Вставить") { selecting = false; ime.editorAction(android.R.id.paste) }
                action("Без стиля",1.1f) { selecting = false; ime.editorAction(android.R.id.pasteAsPlainText) }
            })
        }
        val spacing = Arrangement.spacedBy(gap)
        if (wide) Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement = spacing) { cursor() }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement = spacing) { actions() }
        } else Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = spacing) {
            cursor()
            actions()
        }
    }
}
