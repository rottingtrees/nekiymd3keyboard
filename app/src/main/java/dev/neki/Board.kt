package dev.neki

import android.content.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.launch
import android.view.KeyEvent
import android.os.SystemClock
import androidx.compose.ui.platform.LocalConfiguration


private val english = listOf("qwertyuiop","asdfghjkl","zxcvbnm")
val russian = listOf("йцукенгшщзх","фывапролджэ","ячсмитьбю")
private val symbols = listOf("1234567890","@#₽%&-*+()", "!?/:;’\"")
private val extra = listOf("~`|•√π÷×¶∆","£€$¢^°={}","\\<>[]_©")
private val variants = mapOf('е' to "ё", 'ь' to "ъ", 'х' to "ъ", 'а' to "á", 'и' to "й",
    'a' to "äáà", 's' to "ß", 'e' to "éèë", 'o' to "öó", 'u' to "üú",
    'n' to "ñ", '-' to "–—", '?' to "¿", '"' to "«»", 'л' to ":", 'д' to ";",
    'м' to "!", 'б' to "?", 'm' to "?", 'v' to "!")

@Composable
fun Board(ime: Keyboard, p: Preferences) {
    val queue = remember { PressQueue() }
    CompositionLocalProvider(LocalPressQueue provides queue) { KeyboardBody(ime,p) }
}

@Composable
private fun KeyboardBody(ime: Keyboard, p: Preferences) {
    var panel by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var hand by remember { mutableIntStateOf(0) }
    var layer by remember { mutableIntStateOf(if (ime.numeric) 1 else 0) }
    var shift by remember { mutableIntStateOf(0) }
    var last by remember { mutableLongStateOf(0L) }
    val search = panel == "search"
    var suppressAuto by remember { mutableStateOf(false) }
    fun upper() = layer == 0 && (shift > 0 ||
        (!search && p.enabled(8) && ime.capitalize && !suppressAuto))
    val displayShift = if (shift == 2) 2 else if (upper()) 1 else 0
    val transition = remember { Animatable(1f) }
    LaunchedEffect(panel, layer, ime.russian) {
        transition.snapTo(0f)
        transition.animateTo(1f, tween(145))
    }
    val rows = when (layer) {
        1 -> symbols
        2 -> extra
        else -> if (ime.russian) russian else english
    }
    val digits = layer == 0 && p.enabled(2)
    val rowCount = if (digits) 5 else 4
    val screen = LocalConfiguration.current.screenHeightDp
    val size = minOf(p[height] ?: DEFAULT_ROW_HEIGHT, ((screen * .78f - 80) / rowCount).toInt().coerceAtLeast(30)).dp
    fun type(text: String) {
        val value = if (layer != 0) text else if (upper()) text.uppercase() else text.lowercase()
        when {
            search -> query += value
            text == " " -> ime.typeSpace()
            else -> ime.send(value)
        }
        if (shift == 1) shift = 0
        last = 0L
        suppressAuto = false
    }
    fun language() {
        ime.russian = !ime.russian
        layer = 0
        shift = 0
    }
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(topStart = 22.dp,topEnd = 22.dp)) {
        Box(Modifier.navigationBarsPadding().padding(vertical = 4.dp),
            contentAlignment = when (hand) {
                1 -> Alignment.CenterEnd
                2 -> Alignment.CenterStart
                else -> Alignment.Center
            }) {
            Column(Modifier.fillMaxWidth(if (hand == 0) 1f else .82f)) {
                Row(Modifier.fillMaxWidth().height(42.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf("⌨" to "", "▤" to "clips", "☺" to "emoji", "Ω" to "unicode",
                        listOf("◫","→","←")[hand] to "hand", "⚙" to "settings").forEach { (title,id) ->
                        Surface(onClick = {
                            when (id) {
                                "hand" -> hand = (hand + 1) % 3
                                "settings" -> ime.startActivity(Intent(ime,MainActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                else -> panel = if (panel == id) "" else id
                            }
                        }, modifier = Modifier.weight(1f).padding(2.dp), shape = RoundedCornerShape(50),
                            color = if (panel == id) MaterialTheme.colorScheme.secondaryContainer
                                else MaterialTheme.colorScheme.surface) {
                            Box(Modifier.height(38.dp), contentAlignment = Alignment.Center) {
                                KeyLabel(title, LocalContentColor.current)
                            }
                        }
                    }
                }
                val area = size * rowCount + 34.dp
                Column(Modifier.fillMaxWidth().graphicsLayer {
                    alpha = .45f + .55f * transition.value
                    translationY = (1f - transition.value) * 9.dp.toPx()
                }) {
                    when (panel) {
                        "clips" -> Clips(ime,area,query,{ panel = "search" },{ query = "" })
                        "unicode","emoji" -> key(panel) { Characters(ime,p,area,panel == "emoji") }
                        else -> {
                            Row(Modifier.fillMaxWidth().height(34.dp), horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically) {
                                if (search) Text("Поиск  ·  " + query.takeLast(24) + "│   ✓",
                                    Modifier.clickable { panel = "clips" })
                                else if (ime.suggestions.isEmpty() && ime.pastePreview.isNotBlank()) {
                                    Surface(onClick = ime::paste, modifier = Modifier.weight(1f).padding(start = 10.dp),
                                        shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.secondaryContainer) {
                                        Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically) {
                                            KeyLabel("▤", LocalContentColor.current)
                                            Text(ime.pastePreview, Modifier.padding(start = 8.dp),
                                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    IconButton(ime::dismissPaste) { KeyLabel("✕", LocalContentColor.current) }
                                } else ime.suggestions.forEach {
                                    Text(it,Modifier.weight(1f).clickable { ime.replace(it) }.padding(horizontal = 5.dp),
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                        color = MaterialTheme.colorScheme.primary)
                                }
                            }
                            if (digits) Row {
                                "1234567890".forEach { Key(it.toString(),p,size,tap = ::type) }
                            }
                            rows.forEachIndexed { i, row ->
                                val sideWeight = if (layer == 0 && ime.russian) 1.18f else 1.45f
                                Row(Modifier.fillMaxWidth()) {
                                    if (i == 2) Key(if (layer > 0) {
                                        if (layer == 1) "=\\<" else "?123"
                                    } else listOf("⇧","⬆","⇪")[displayShift],p,size,sideWeight,true) {
                                        if (layer > 0) layer = 3 - layer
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
                                        val options = (if (layer == 0 && i == 0)
                                            "1234567890-+".getOrNull(j)?.toString().orEmpty() else "") +
                                            variants[ch].orEmpty()
                                        Key(if (displayShift > 0) ch.uppercase() else ch.toString(),p,size,
                                            alternatives = if (displayShift > 0) options.uppercase() else options, tap = ::type)
                                    }
                                    if (i == 2) Key("⌫",p,size,sideWeight,true,gesture = "delete",move = {
                                        if (search) query = query.trimEnd().dropLastWhile { !it.isWhitespace() }
                                        else ime.eraseWord()
                                    }) {
                                        if (search) query = query.dropLast(1)
                                        else ime.backspace()
                                    }
                                }
                            }
                            Row {
                                Key(if (layer == 0) "?123" else "ABC",p,size,1.5f,true) {
                                    layer = if (layer == 0) 1 else 0
                                    shift = 0
                                }
                                Key("🌐",p,size,1.1f,true) { language() }
                                Key(",",p,size,alternatives = ";:«»",tap = ::type)
                                Key(if (ime.russian) "Русский" else "English",p,size,4.5f,true,
                                    gesture = "space",move = { n ->
                                        if (n == 0) language()
                                        else if (!search) repeat(kotlin.math.abs(n)) {
                                            ime.resetEdits()
                                            ime.sendDownUpKeyEvents(if (n < 0) KeyEvent.KEYCODE_DPAD_LEFT
                                                else KeyEvent.KEYCODE_DPAD_RIGHT)
                                        }
                                    }) { type(" ") }
                                Key(".",p,size,alternatives = "!?…–",tap = ::type)
                                Key(if (search) "✓" else ime.actionLabel,p,size,1.6f,true,gesture = "enter") {
                                    if (search) panel = "clips"
                                    else {
                                        ime.resetEdits()
                                        suppressAuto = false
                                        if (!ime.sendDefaultEditorAction(true)) ime.sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
