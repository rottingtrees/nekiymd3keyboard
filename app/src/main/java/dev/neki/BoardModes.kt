package dev.neki

import android.content.res.Configuration
import android.view.KeyEvent
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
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
    var wide by remember(landscape) { mutableStateOf(landscape || searchTab == 1) }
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
            Row(Modifier.fillMaxWidth().height(38.dp),verticalAlignment = Alignment.CenterVertically) {
                IconButton({ ime.resizeFloating(keys,-1) },Modifier.size(38.dp)) {
                    Text("−",color = colors.board.ink(),fontSize = 22.sp)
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
                    Text("+",color = colors.board.ink(),fontSize = 22.sp)
                }
                IconButton({ ime.boardSetting(keys.mode,0) },Modifier.size(38.dp)) {
                    Glyph(R.drawable.ic_keyboard,"Закрепить клавиатуру",colors.board.ink())
                }
            }
            content(keys,mode)
        }
    }
}

@Composable
internal fun TextTools(ime: Keyboard,area: Dp,close: () -> Unit) {
    var selecting by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    @Composable fun RowScope.item(text: String,active: Boolean = false,click: () -> Unit) {
        Surface(onClick = click,modifier = Modifier.weight(1f).fillMaxHeight(),
            color = if (active) colors.primary else colors.surfaceContainerHigh,
            shape = RoundedCornerShape(16.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Text(text,fontSize = if (text.length == 1) 22.sp else 12.sp,textAlign = TextAlign.Center,maxLines = 2)
            }
        }
    }
    Column(Modifier.height(area).padding(4.dp),verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.weight(1f),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            item("↶") { selecting = false; ime.editorAction(android.R.id.undo) }
            item("В начало") { ime.navigate(KeyEvent.KEYCODE_MOVE_HOME,selecting) }
            item("↑") { ime.navigate(KeyEvent.KEYCODE_DPAD_UP,selecting) }
            item("В конец") { ime.navigate(KeyEvent.KEYCODE_MOVE_END,selecting) }
            item("↷") { selecting = false; ime.editorAction(android.R.id.redo) }
        }
        Row(Modifier.weight(1f),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            item("‹ слово") { ime.navigate(KeyEvent.KEYCODE_DPAD_LEFT,selecting,byWord = true) }
            item("←") { ime.navigate(KeyEvent.KEYCODE_DPAD_LEFT,selecting) }
            item("↓") { ime.navigate(KeyEvent.KEYCODE_DPAD_DOWN,selecting) }
            item("→") { ime.navigate(KeyEvent.KEYCODE_DPAD_RIGHT,selecting) }
            item("слово ›") { ime.navigate(KeyEvent.KEYCODE_DPAD_RIGHT,selecting,byWord = true) }
        }
        Row(Modifier.weight(1f),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            item("Выделять",selecting) { selecting = !selecting }
            if (ime.allowsTypingAssistance) {
                item("Слово") { selecting = false; ime.selectWord() }
                item("Строка") { selecting = false; ime.selectLine() }
            }
            item("Выбрать всё") { selecting = false; ime.editorAction(android.R.id.selectAll) }
            item("К буквам",true,close)
        }
        Row(Modifier.weight(1f),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            item("Копировать") { selecting = false; ime.editorAction(android.R.id.copy) }
            item("Вырезать") { selecting = false; ime.editorAction(android.R.id.cut) }
            item("Вставить") { selecting = false; ime.editorAction(android.R.id.paste) }
            item("Без стиля") { selecting = false; ime.editorAction(android.R.id.pasteAsPlainText) }
        }
    }
}
