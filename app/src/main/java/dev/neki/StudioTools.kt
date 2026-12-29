package dev.neki

import androidx.compose.foundation.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.*

@Composable
fun Editor.Gallery(choose: ((Look) -> Unit)? = null) {
    if (choose == null) SectionTitle("Стиль клавиатуры")
    LazyRow(Modifier.semantics { contentDescription = "Готовые стили" },
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(if (choose == null) Look.entries else Look.entries.reversed(),key = { it.name },contentType = { "look" }) { look ->
            val scheme = designs[look.palette]
            val bg = Color(scheme.board)
            val action = Color(scheme.action)
            Surface(onClick = { if (choose != null) choose(look) else applyTheme { applyLook(look) } },shape = RoundedCornerShape(22.dp),
                color = bg,contentColor = bg.ink(),modifier = Modifier.width(156.dp)) {
                Column(Modifier.background(Brush.linearGradient(listOf(bg,lerp(bg,action,look.gradient/100f))))
                    .padding(11.dp),verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(look.title,style = MaterialTheme.typography.titleMedium,maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    val detail = when {
                        look.effect != 0 -> touchNames[look.effect]
                        look.fill == 0 -> "Без заливки"
                        look.form != 0 -> shapeNames[look.form]
                        look == Look.GLASS -> "Стекло"
                        else -> "Скругление ${look.round}%"
                    }
                    Text(detail,style = MaterialTheme.typography.labelSmall,maxLines = 1)
                    listOf("ЙЦУКЕ","ФЫВАП","↑ЯЧС↵").forEachIndexed { n,row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            row.forEachIndexed { i,ch ->
                                val special = n == 2 && (i == 0 || i == 4)
                                val face = if (special) Color(scheme.enter) else Color(scheme.key)
                                val shape = if (special) actionKeyOutline(look.actionForm) ?: RoundedCornerShape(look.special) else keyOutline(look.form,look.round)
                                Box(Modifier.weight(1f).height(24.dp).background(
                                    face.copy(alpha = if (special) 1f else look.fill/100f),shape)
                                    .then(if (look == Look.CLASSIC || look == Look.GLASS)
                                        Modifier.border(1.dp,bg.ink().copy(alpha=.24f),shape) else Modifier),
                                    contentAlignment = Alignment.Center) {
                                    Text(ch.toString(),fontSize = 10.sp,color = if (!special && look.fill == 0) bg.ink() else face.ink())
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (choose == null) Note("Выбор стиля меняет палитру, форму и фон. Glass сохраняет выбранное фото.")
}

@Composable
fun Editor.ToolbarEditor() {
    val sequence = toolSequence(p[toolbarOrder])
    val count = p[quickCount] ?: 5
    val c = keyboardColors(p,MaterialTheme.colorScheme)
    Row(Modifier.fillMaxWidth().background(c.board,RoundedCornerShape(22.dp)).padding(6.dp)) {
        sequence.take(count).forEach { tool ->
            Box(Modifier.weight(1f).height(40.dp).background(
                if (tool == Tool.BOARD) c.action else Color.Transparent,RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center) {
                KeyLabel(tool.glyph,if (tool == Tool.BOARD) c.symbol else c.board.ink())
            }
        }
    }
    Note("Перетащите карточку в меню ⋯ на клавиатуре или измените порядок стрелками здесь. Первые $count инструментов видны сразу.")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Кнопок",Modifier.weight(1f).searchAnchor("Порядок кнопок"))
        Options(listOf("3","4","5","6"),count-3) { save(quickCount,it+3) }
    }
    val activePreset = ToolPreset.entries.indexOfFirst { sequence.take(count) == it.tools.take(count) }
    Options(ToolPreset.entries.map { it.title },activePreset) { index ->
        save(toolbarOrder,ToolPreset.entries[index].applyTo(sequence,count).encoded())
    }
    TextButton({ change { remove(toolbarOrder); remove(quickCount) } }) { Text("Исходный порядок") }
    Group {
        sequence.forEachIndexed { i,tool ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                KeyLabel(tool.glyph,MaterialTheme.colorScheme.primary)
                Text(tool.title,Modifier.searchAnchor("На панели · "+tool.title).weight(1f).padding(start = 10.dp))
                IconButton({
                    val dest = if (i < count) count else count-1
                    save(toolbarOrder,sequence.moving(i,dest).encoded())
                }) {
                    Glyph(if (i < count) R.drawable.ic_close else R.drawable.ic_pin,
                        if (i < count) "Убрать с панели · "+tool.title else "Закрепить · "+tool.title)
                }
                for (step in listOf(-1,1)) {
                    IconButton({
                        save(toolbarOrder,sequence.moving(i,i+step).encoded())
                    },enabled = i+step in sequence.indices) {
                        Glyph(if (step < 0) R.drawable.ic_left else R.drawable.ic_right,
                            tool.title + if (step < 0) " влево" else " вправо")
                    }
                }
            }
        }
    }
    ModeSettings()
}

@OptIn(ExperimentalFoundationApi::class)
internal class SearchDestination(val hit: SettingHit) {
    val requests = mutableMapOf<String,BringIntoViewRequester>()
    var highlight by mutableStateOf<String?>(null)
}

internal val LocalSearch = staticCompositionLocalOf<SearchDestination?> { null }

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.searchAnchor(name: String): Modifier {
    val destination = LocalSearch.current ?: return this
    if (name != destination.hit.anchor && name !in destination.hit.parents) return this
    val requester = remember { BringIntoViewRequester() }
    DisposableEffect(destination,name) {
        destination.requests[name] = requester
        onDispose { destination.requests.remove(name) }
    }
    val target = bringIntoViewRequester(requester)
    return if (destination.highlight == name)
        target.background(MaterialTheme.colorScheme.primary.copy(alpha = .18f),RoundedCornerShape(12.dp))
    else target
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SearchArrival() {
    val destination = LocalSearch.current ?: return
    val density = LocalDensity.current
    val ctx = LocalContext.current
    LaunchedEffect(destination) {
        // Conditional controls register only when their parent setting is enabled.
        withFrameNanos { }
        val hit = destination.hit
        val name = (listOf(hit.anchor) + hit.parents).firstOrNull { it in destination.requests }
            ?: return@LaunchedEffect
        val requester = destination.requests.getValue(name)
        destination.highlight = name
        requester.bringIntoView(with(density) { Rect(0f,-18.dp.toPx(),1f,224.dp.toPx()) })
        if (name != hit.anchor) {
            android.widget.Toast.makeText(ctx,"«${hit.title}» зависит от настройки «$name»",android.widget.Toast.LENGTH_LONG).show()
        }
        kotlinx.coroutines.delay(3000)
        destination.highlight = null
    }
}

@Composable
internal fun SearchSettings(open: (SettingHit) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    IconButton({ visible = true }) { Glyph(R.drawable.ic_search,"Поиск настроек") }
    if (!visible) return
    var query by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = { visible = false },title = { Text("Поиск настроек") },text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(query,{ query = it },Modifier.fillMaxWidth(),singleLine = true,
                placeholder = { Text("Например, вибрация") },shape = RoundedCornerShape(18.dp))
            val results = remember(query) {
                if (query.isBlank()) Page.entries.map { SettingHit(it,it.title,anchor = "") }
                else searchSettings(query)
            }
            if (results.isEmpty()) Text("Ничего не найдено. Попробуйте другое название.")
            key(query) {
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(results) { hit ->
                        Row(Modifier.fillMaxWidth().clickable { visible = false; open(hit) }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Glyph(hit.page.icon,color = MaterialTheme.colorScheme.primary)
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(hit.title,style = MaterialTheme.typography.titleSmall)
                                if (hit.anchor.isNotEmpty()) Text(hit.page.title,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    },confirmButton = { TextButton({ visible = false }) { Text("Закрыть") } })
}
