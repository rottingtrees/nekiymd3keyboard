package dev.neki

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import android.graphics.Paint
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.*
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*
import org.json.*

val favorites = stringSetPreferencesKey("favorites")
val collections = stringPreferencesKey("collections")
val symbolHistory = stringPreferencesKey("symbolHistory")
internal val emojiHistory = stringPreferencesKey("emojiHistory")
internal val unicodeHistory = stringPreferencesKey("unicodeHistory")
val toneKey = intPreferencesKey("emojiTone")
val supportedOnly = booleanPreferencesKey("supportedOnly")

fun codeLabel(value: String) = value.codePoints().toArray().joinToString(" ") { "U+%04X".format(it) }


private val LocalUnicode = staticCompositionLocalOf { false }
// Single characters with standardized text variation sequences. Never
// append a selector to an existing sequence or to the committed text.
private const val textVariants = "©®‼⁉™ℹ↔↕↖↗↘↙↩↪☀☁☂☃☄☎☑☘☝☠☢☣☦☪☮☯☸☹☺♀♂♟♠♣♥♦♨♻⚒⚔⚖⚗⚙⚛⚜⚠⚡✂✈✉✌✍✏✒✔✖✝✡✳✴❄❇❣❤➡"
private val faces = kaomojiValues
private fun strings(raw: String?) = JSONArray(raw ?: "[]").let { a -> List(a.length()) { a.getString(it) } }

private class Catalog(private val ctx: Context,emoji: Boolean) {
    private fun <T> read(name: String,load: (Sequence<String>) -> T) =
        ctx.assets.open("catalog/$name.tsv").bufferedReader().useLines(load)
    // For characters newer than the device ICU, use the shipped Unicode data.
    fun officialName(cp: Int): String? = read("unicode") { rows ->
        val hex = cp.toString(16).uppercase().padStart(4,'0')
        rows.firstOrNull { it.substringAfter('\t').substringBefore('\t') == hex }
            ?.substringAfterLast('\t')?.takeWhile { it !in 'а'..'я' && it != 'ё' }?.trim()
    }
    val labels = read("names-ru") { lines -> lines.associate { it.substringBefore('\t') to it.substringAfter('\t') } }
    val index = read("emoji") { EmojiIndex(it,labels) }
    val blocks = if (emoji) null else read("blocks") { rows ->
        BlockIndex(rows,read("block-info") { it.map(BlockInfo::parse).toList() },labels)
    }
    val local = if (emoji) emptyMap() else {
        val json = JSONObject(ctx.assets.open("unicode_symbols.json").bufferedReader().use { it.readText() })
        val original = json.keys().asSequence().associateWith { json.getString(it) }
        (original + quickGroups.mapValues { (name,chars) ->
            chars + symbolFilters[name].orEmpty().values.joinToString("") + original[if (name == "Линии и рамки") "Линии" else name].orEmpty()
        } + ("Невидимые знаки" to invisibleSigns.keys.joinToString("") { String(Character.toChars(it)) })).mapValues { symbolsOf(it.value) }
    }
}

private fun Paint.supports(value: String) = if (value in faces)
    value.codePoints().toArray().all { hasGlyph(String(Character.toChars(it))) }
else hasGlyph(value)

private suspend fun List<Symbol>.available(filter: Boolean): List<Symbol> {
    if (!filter) return this
    val checker = Paint().apply { textSize = 48f }
    val context = currentCoroutineContext()
    return filterIndexed { i,item ->
        if (i % 128 == 0) context.ensureActive()
        checker.supports(item.value)
    }
}

private val categories = mapOf(HISTORY to "🕘","Лица" to "😊","Люди" to "👍","Природа" to "🌿",
    "Еда" to "🍔","Места" to "🚗","Занятия" to "⚽","Предметы" to "💡","Знаки" to "🔣","Флаги" to "🏁")
private val headings = mapOf("Лица" to "Лица и эмоции","Люди" to "Люди и жесты","Места" to "Путешествия и места")

@Composable
private fun UnicodeHome(area: Dp,choose: (String) -> Unit) {
    val c = LocalKeyColors.current
    Column(Modifier.fillMaxWidth().height(area),verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(HISTORY,STARS,"Коллекции").forEach { name ->
                PanelChip(name,Modifier.weight(1f)) { choose(if (name == "Коллекции") MINE else name) }
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val label = lineSpace(MaterialTheme.typography.labelMedium)
            val minWidth = maxOf(135.dp,label * 7.8f)
            val columns = if (maxWidth < minWidth*2) 1 else if (maxWidth >= minWidth*4) 4 else 2
            val rowHeight = with(LocalDensity.current) {
                val gap = 4.dp.roundToPx()
                ((constraints.maxHeight + gap)/(8/columns) - gap).toDp().coerceIn(35.dp,68.dp).coerceAtLeast(label+6.dp)
            }
            LazyVerticalGrid(GridCells.Fixed(columns),horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(quickGroups.keys.toList()) { title ->
                    val sample = quickGroups.getValue(title)
                    val touch = remember(title) { MutableInteractionSource() }
                    Surface(onClick = { choose(title) },interactionSource = touch,modifier = Modifier.height(rowHeight).respond(touch).semantics { contentDescription = title },
                        color = c.key,contentColor = c.ink,shape = RoundedCornerShape(16.dp)) {
                        Row(Modifier.padding(horizontal = 5.dp),verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(minOf(rowHeight-5.dp,34.dp)).background(c.action,RoundedCornerShape(12.dp)),contentAlignment = Alignment.Center) {
                                Text(sample.first().toString(),color = c.symbol,fontSize = 21.sp)
                            }
                            Column(Modifier.padding(start = 6.dp)) {
                                Text(title,maxLines = 1,style = MaterialTheme.typography.labelMedium,overflow = TextOverflow.Ellipsis)
                                if (rowHeight >= label + lineSpace(MaterialTheme.typography.labelSmall) + 1.dp) Text(sample.take(4).toList().joinToString("  "),maxLines = 1,color = c.ink.copy(alpha=.74f),
                                    style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
        PanelChip(BLOCKS,Modifier.fillMaxWidth(),active = true) { choose(BLOCKS) }
    }
}

private class SymbolPage(val request: Any,val items: List<Symbol>,val failed: Boolean)
private data class Held(val symbol: Symbol,val anchor: Rect)
private val checker by lazy { Paint().apply { textSize = 48f } }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Cell(item: Symbol,height: Dp,insert: (String) -> Unit,hold: (Held) -> Unit,enabled: Boolean = true) {
    val c = LocalKeyColors.current
    val face = item.value in faces
    val unicode = LocalUnicode.current
    val display = remember(item.value,unicode) {
        val label = displaySymbol(item.value)
        when {
            unicode && label.length == 1 && label[0] in textVariants && checker.hasGlyph(item.value) -> label+"\uFE0E"
            face || label != item.value || checker.hasGlyph(item.value) -> label
            else -> "U+\n" + item.value.codePointAt(0).toString(16).uppercase() +
                if (item.value.codePointCount(0,item.value.length) > 1) "…" else ""
        }
    }
    val small = display != item.value && display != item.value+"\uFE0E" && !display.startsWith("◌")
    val font = if (small) 10.sp else if (face) 15.sp else minOf(26f,height.value*.66f).sp
    var anchor by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val touches = remember { MutableInteractionSource() }
    Box(Modifier.fillMaxWidth().height(height).onPlaced { anchor = it }
        .combinedClickable(enabled = enabled,interactionSource = touches,indication = null,
            onClick = { insert(item.value) },onLongClick = {
            val pos = anchor?.takeIf { it.isAttached }?.boundsInRoot() ?: Rect.Zero
            hold(Held(item,pos))
        }).respond(touches,.20f,c.active).clip(RoundedCornerShape(12.dp)).background(c.key),contentAlignment = Alignment.Center) {
        Text(display,fontSize = font,lineHeight = font*1.12f,textAlign = TextAlign.Center,
            color = c.ink,maxLines = if (small) 2 else 1,softWrap = false)
    }
}

@Composable
private fun EmojiFeed(sections: List<Section>,grid: LazyGridState,columns: Int,height: Dp,
                      insert: (String) -> Unit,hold: (Held) -> Unit,choose: (String) -> Unit,
                      select: (String) -> Unit,erase: () -> Unit) {
    val starts = remember(sections) { sectionStarts(sections) }
    val selected by remember(starts,grid) { derivedStateOf { starts.sectionAt(grid.firstVisibleItemIndex) } }
    val strip = rememberLazyListState()
    val motion = LocalUiMotion.current
    val scope = rememberCoroutineScope()
    // Opening the feed alone is a global search. Restrict it after navigation.
    LaunchedEffect(selected,grid.isScrollInProgress) {
        if (grid.isScrollInProgress) sections.getOrNull(selected)?.let { select(it.title) }
    }
    LaunchedEffect(selected,starts) {
        val info = strip.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == selected }
        if (item == null || item.offset < 0 || item.offset+item.size > info.viewportEndOffset)
            strip.scrollToItem((selected-1).coerceAtLeast(0))
    }
    val c = LocalKeyColors.current
    val compact = height <= 164.dp
    val header = lineSpace(if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge) + 2.dp
    val count = if (sections.firstOrNull()?.title == HISTORY) 2 else 1
    val cell = panelRowHeight(height-36.dp,42.dp,36.dp,headers = count,heading = header)
    LazyVerticalGrid(GridCells.Fixed(columns),state = grid,modifier = Modifier.fillMaxWidth()
        .height(height-36.dp).semantics { contentDescription = "Сетка эмодзи" },
        horizontalArrangement = Arrangement.spacedBy(4.dp),verticalArrangement = Arrangement.spacedBy(4.dp)) {
        sections.forEach { section ->
            val title = section.title
            item(key = "header:$title",span = { GridItemSpan(maxLineSpan) },contentType = "header") {
                Row(Modifier.fillMaxWidth().height(header).padding(horizontal = 5.dp),verticalAlignment = Alignment.CenterVertically) {
                    Text(headings[title] ?: title,Modifier.weight(1f),maxLines = 1,
                        style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold)
                    if (title == HISTORY) Text("Все ›",Modifier.clickable { choose(HISTORY) }.padding(horizontal = 6.dp),
                        style = MaterialTheme.typography.labelMedium)
                }
            }
            items(section.cells,key = { "$title:${it.value}" },
                span = { GridItemSpan(1) },
                contentType = { "symbol" }) { Cell(it,cell,insert,hold) }
        }
    }
    Row(Modifier.fillMaxWidth().height(36.dp).background(lerp(c.board,c.board.ink(),.05f),RoundedCornerShape(50)),
        verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        PanelChip("(^‿^)",Modifier.widthIn(min = 54.dp)) { choose(KAOMOJI) }
        LazyRow(Modifier.weight(1f).clipToBounds().semantics {
            contentDescription = "Категории эмодзи · " + sections.getOrNull(selected)?.title.orEmpty()
        },state = strip,contentPadding = PaddingValues(end = 6.dp),horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            items(sections.size) { i ->
                val title = sections[i].title
                PanelChip(categories[title] ?: title,Modifier.width(38.dp).semantics { role = Role.Tab },active = i == selected,description = title) {
                    select(title)
                    scope.launch {
                        if (motion == 0) grid.scrollToItem(starts[i]) else grid.animateScrollToItem(starts[i])
                    }
                }
            }
        }
        PanelIcon(R.drawable.ic_delete,"Удалить символ",click = erase)
    }
}

@Composable
private fun Results(data: List<Symbol>?,enabled: Boolean,height: Dp,columns: Int,live: Boolean,state: LazyGridState,
                    insert: (String) -> Unit,hold: (Held) -> Unit) {
    if (data == null) InitialLoad()
    else if (data.isEmpty()) EmptyState("Нет совпадений. Измените запрос или фильтр.")
    else {
        val label = live && height >= 90.dp
        if (label) Text("Результаты · нажми для вставки",style = MaterialTheme.typography.labelSmall,
            maxLines = 1,overflow = TextOverflow.Ellipsis,modifier = Modifier.padding(start = 5.dp))
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val cellHeight = panelRowHeight(maxHeight,if (live) 38.dp else 41.dp,35.dp)
            val faceGrid = data.first().value in faces && data.all { it.value in faces }
            val half = maxWidth.value / 2
            LazyVerticalGrid(GridCells.Fixed(if (faceGrid) 2 else columns),state = state,
                modifier = Modifier.currentResults(enabled),horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(data.size,span = { GridItemSpan(if (data[it].value in faces && (!faceGrid || data[it].value.length * 15 + 8 > half)) maxLineSpan else 1) }) {
                    key(data[it].value) { Cell(data[it],cellHeight,insert,hold,enabled) }
                }
            }
        }
    }
}

@Composable
private fun BoxScope.ContextCard(held: Held,origin: Offset,catalog: Catalog,sets: JSONObject,
    favorite: Boolean,filter: Boolean,insert: (String) -> Unit,dismiss: () -> Unit,star: () -> Unit,
    toggle: (String) -> Unit,create: () -> Unit) {
    val item = held.symbol
    val c = LocalKeyColors.current
    var expanded by remember(held) { mutableStateOf(false) }
    val code = remember(item) { codeLabel(item.value) }
    val variants = remember(item,filter) { catalog.index.variants(item.value).filter { !filter || checker.supports(it.value) } }
    val base = item.value.removeSuffix("\uFE0E").removeSuffix("\uFE0F").ifEmpty { item.value }
    val single = base.codePointCount(0,base.length) == 1
    val nativeName = remember(base) { if (single) Character.getName(base.codePointAt(0)) else null }
    val official by rememberLoaded(nativeName,item,catalog) {
        if (nativeName != null || !single) nativeName
        else withContext(Dispatchers.IO) { catalog.officialName(item.value.codePointAt(0)) }
    }
    val name = remember(item,catalog,official) {
        // A block or general category describes a range, not a localized character name.
        if (item.value in faces) KAOMOJI else symbolDescription(item.value,catalog.labels,null)
            ?: official ?: item.name.ifBlank { "Название недоступно" }
    }
    Box(Modifier.matchParentSize().clickable(interactionSource = null,indication = null,onClick = dismiss))
    // Position relative to the actual cell, including one-handed and floating offsets.
    Layout(content = {
        Surface(shape = RoundedCornerShape(18.dp),color = lerp(c.board,c.board.ink(),.13f),
            contentColor = c.board.ink(),shadowElevation = 5.dp) {
            Column(Modifier.arrive(expanded,8.dp,initial = false).verticalScroll(rememberScrollState()).padding(5.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(displaySymbol(item.value),Modifier.widthIn(max = 68.dp).padding(horizontal = 5.dp),fontSize = 20.sp,maxLines = 1)
                    Column(Modifier.weight(1f)) {
                        Text(name,style = MaterialTheme.typography.titleSmall)
                        if (LocalUnicode.current && official != null && name != official)
                            Text(official.orEmpty(),style = MaterialTheme.typography.labelSmall)
                        Text(code,Modifier.horizontalScroll(rememberScrollState()),maxLines = 1,style = MaterialTheme.typography.labelSmall)
                    }
                    PanelIcon(R.drawable.ic_close,"Закрыть сведения",click = dismiss)
                }
                if (expanded) {
                    PanelChip("+ Создать коллекцию",Modifier.fillMaxWidth(),click = create)
                    sets.keys().forEach { group ->
                        val included = item.value in strings(sets.getJSONArray(group).toString())
                        PanelChip((if (included) "− " else "+ ")+group,Modifier.fillMaxWidth(),included) { toggle(group) }
                    }
                } else if (variants.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    variants.forEach { variant ->
                        PanelChip(variant.value,Modifier.weight(1f).height(38.dp),variant.value == item.value,
                            description = "Вставить ${variant.value}") { insert(variant.value) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp),verticalAlignment = Alignment.CenterVertically) {
                    PanelChip("Вставить",Modifier.weight(1f),active = true) { insert(item.value) }
                    PanelChip(if (favorite) "★" else "☆",Modifier.width(38.dp),favorite,
                        if (favorite) "Убрать из избранного" else "В избранное",star)
                    PanelChip(if (expanded) "Назад" else "+ Коллекция",Modifier.weight(1.2f),expanded) { expanded = !expanded }
                }
            }
        }
    }) { children,limits ->
        val w = minOf(360.dp.roundToPx(),limits.maxWidth)
        val h = minOf(limits.maxHeight,if (expanded) 212.dp.roundToPx() else 168.dp.roundToPx())
        val child = children.single().measure(Constraints(minWidth = w,maxWidth = w,maxHeight = h))
        val a = held.anchor.translate(-origin)
        val x = (a.center.x.toInt()-w/2).coerceIn(0,limits.maxWidth-w)
        val above = a.top.toInt()-child.height-4.dp.roundToPx()
        val below = a.bottom.toInt()+4.dp.roundToPx()
        val y = if (above >= 0) above else below.coerceAtMost(limits.maxHeight-child.height)
        layout(limits.maxWidth,limits.maxHeight) { child.place(x,y.coerceAtLeast(0)) }
    }
}

@Composable
private fun FontFilter(filter: Boolean,toggle: () -> Unit) {
    PanelChip(if (filter) "✓ Шрифт Android" else "Шрифт Android",
        Modifier.semantics { contentDescription = "Только доступные в шрифте Android" },filter,click = toggle)
}

@Composable
private fun ToneChoices(tone: Int,choose: (Int) -> Unit) {
    val labels = listOf("Без оттенка","Светлый","Умеренно светлый","Средний","Умеренно тёмный","Тёмный")
    tones.forEachIndexed { i,skin ->
        PanelChip("👍$skin",Modifier.size(36.dp),tone == i,description = labels[i]) { choose(i) }
    }
    PanelChip("Все тона",active = tone == tones.size) { choose(tones.size) }
}

@Composable
private fun FilterStrip(filter: Boolean,toggle: () -> Unit,tone: Int? = null,setTone: (Int) -> Unit = {},
                        shortOnly: Boolean? = null,short: (Boolean) -> Unit = {},done: () -> Unit) {
    val c = LocalKeyColors.current
    Surface(Modifier.fillMaxWidth().height(40.dp),shape = MaterialTheme.shapes.medium,color = lerp(c.board,c.key,.65f)) {
        Row(Modifier.padding(horizontal = 3.dp,vertical = 2.dp),verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (tone != null) ToneChoices(tone,setTone)
                else {
                    FontFilter(filter,toggle)
                    if (shortOnly != null) PanelChip("До 8 знаков",active = shortOnly) { short(!shortOnly) }
                }
            }
            if (tone != null) {
                PanelChip(if (filter) "✓" else "Aa",Modifier.width(36.dp),filter,
                    description = "Только доступные в шрифте Android",click = toggle)
            }
            PanelIcon(R.drawable.ic_done,"Готово",true,done)
        }
    }
}

@Composable
private fun Personal(emoji: Boolean,switch: (Boolean) -> Unit,index: EmojiIndex,sets: JSONObject,tone: Int,filter: Boolean,setTone: (Int) -> Unit,
    settings: Boolean,showSettings: () -> Unit,toggle: () -> Unit,choose: (String) -> Unit,create: () -> Unit) {
    Column(Modifier.fillMaxSize().arrive(settings,8.dp,initial = false),verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            PanelChip("Эмодзи",Modifier.weight(1f),emoji) { switch(true) }
            PanelChip("Символы",Modifier.weight(1f),!emoji) { switch(false) }
            PanelIcon(R.drawable.ic_settings,"Отображение",settings,showSettings)
        }
        if (settings) {
            if (emoji) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(3.dp,Alignment.CenterHorizontally)) {
                    ToneChoices(tone,setTone)
                }
            } else FilterStrip(filter,toggle,done = showSettings)
        }
        LazyVerticalGrid(GridCells.Adaptive(158.dp),horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),modifier = Modifier.weight(1f)) {
          item(span = { GridItemSpan(maxLineSpan) }) {
              Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                  Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                      if (settings && emoji) FontFilter(filter,toggle)
                      listOfNotNull(HISTORY,STARS,KAOMOJI.takeIf { emoji }).forEach { label -> PanelChip(label) { choose(label) } }
                  }
                  PanelIcon(R.drawable.ic_plus,"Создать коллекцию",true,create)
              }
          }
          if (sets.length() == 0) item(span = { GridItemSpan(maxLineSpan) }) {
              PanelChip("Добавить коллекцию",Modifier.fillMaxWidth(),click = create)
          }
          items(sets.keys().asSequence().toList()) { name ->
            val values = sets.getJSONArray(name)
            PanelTile(Modifier.fillMaxWidth().heightIn(min = 58.dp),click = { choose("◆ $name") }) {
                Column {
                    Text("$name · ${values.length()}",style = MaterialTheme.typography.titleSmall,maxLines = 1,overflow = TextOverflow.Ellipsis)
                    val preview = remember(values,filter,emoji,index) {
                        (0 until values.length()).asSequence().map { values.getString(it) }
                            .filter { matchesPersonal(it,emoji,index) && (!filter || checker.supports(it)) }.take(5).joinToString(" ",transform = ::displaySymbol)
                    }
                    if (preview.isNotEmpty()) Text(preview,maxLines = 1,overflow = TextOverflow.Ellipsis)
                    else Text(if (values.length() == 0) "Пока пусто" else "Нет подходящих знаков",
                        style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        }
    }
}

@Composable
private fun Blocks(blocks: BlockIndex,query: String,live: Boolean,extra: List<String>,
                   group: String,change: (String) -> Unit,choose: (String) -> Unit) {
    val groups = remember(blocks) { listOf(ALL_EMOJI)+blocks.info.map { it.category }.distinct() }
    val visible = remember(blocks,group,query) {
        blocks.info.filter { it.matches(query,group) }
    }
    Column {
        if (!live) Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            groups.forEach { category -> PanelChip(category,active = category == group) { change(category) } }
        }
        key(group) {
            val state = androidx.compose.foundation.lazy.rememberLazyListState()
            LaunchedEffect(query) { if (state.canScrollBackward) state.scrollToItem(0) }
            LazyColumn(state = state,modifier = Modifier.arrive(group),verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (visible.isEmpty()) item { Text("Нет подходящих блоков") }
                items(visible,key = { it.name }) { info ->
                    val c = LocalKeyColors.current
                    val touch = remember { MutableInteractionSource() }
                    Surface(onClick = { choose(info.name) },modifier = Modifier.respond(touch),interactionSource = touch,color = c.key,contentColor = c.ink,
                        shape = RoundedCornerShape(14.dp)) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp,vertical = 6.dp)) {
                            Text(info.title,style = MaterialTheme.typography.labelLarge)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(info.name,Modifier.weight(1f).padding(end = 4.dp),style = MaterialTheme.typography.labelSmall)
                                Text(info.label,style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                if (query.isEmpty() && group == ALL_EMOJI) items(extra) { title ->
                    PanelChip(title,Modifier.fillMaxWidth()) { choose(title) }
                }
            }
        }
    }
}

internal fun MutablePreferences.createCollection(title: String,value: String? = null) {
    val name = title.trim()
    val db = JSONObject(this[collections] ?: "{}")
    if (name.length !in 1..36 || db.has(name)) return
    val items = JSONArray()
    if (value != null) items.put(value)
    this[collections] = db.put(name,items).toString()
}

@Composable
internal fun Characters(ime: Keyboard,p: Preferences,bar: Dp,area: Dp,entryEmoji: Boolean,live: Boolean,
                        query: String,group: String,choose: (String) -> Unit,search: () -> Unit,
                        clear: () -> Unit,rootBack: () -> Unit,fromTools: Boolean) {
    var personalEmoji by remember { mutableStateOf(entryEmoji) }
    val backStack = remember { mutableStateListOf<String>() }
    val personal = group == MINE || MINE in backStack
    val emoji = if (personal) personalEmoji else entryEmoji
    val catalogs = remember { mutableMapOf<Boolean,Catalog>() }
    val catalog by rememberLoaded<Result<Catalog>?>(null,emoji) {
        withContext(Dispatchers.IO) {
            try { Result.success(synchronized(catalogs) { catalogs.getOrPut(emoji) { Catalog(ime,emoji) } }) }
            catch (cancel: CancellationException) { throw cancel }
            catch (e: Exception) { Result.failure(e) }
        }
    }
    val source = catalog?.getOrNull()
    val sets = remember(p[collections]) { JSONObject(p[collections] ?: "{}") }
    val home = if (entryEmoji) ALL_EMOJI else UNICODE_HOME
    var detail by remember(group,live,query) { mutableStateOf<Held?>(null) }
    var creating by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<String?>(null) }
    val favorite = p[favorites].orEmpty()
    var shortOnly by remember { mutableStateOf(false) }
    val tone = p[toneKey] ?: 0
    val filter = p[supportedOnly] == true
    var settings by remember(group,live) { mutableStateOf(false) }
    val historyKey = if (emoji) emojiHistory else unicodeHistory
    val index = source?.index
    val blocks = source?.blocks
    fun names() = ime.assets.open("catalog/unicode.tsv").bufferedReader()
    LaunchedEffect(blocks,live) {
        if (live && group != BLOCKS && !creating) withContext(Dispatchers.IO) {
            // Preloading is optional. A failed read is retried by the actual query.
            try { blocks?.prepare(::names) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { }
        }
    }
    // The store is updated after each successful commit. Freeze the order
    // for this visit, including when the user taps the same coordinate twice.
    val history = remember(ime.session,index,historyKey,group == HISTORY,ime.allowHistory) {
        if (index == null || !ime.allowHistory) emptyList() else personalHistory(strings(p[historyKey]),
            strings(p[symbolHistory])+p[recent].orEmpty().split(" "),emoji,index)
    }
    fun edit(block: MutablePreferences.() -> Unit) {
        ime.lifecycleScope.launch { ime.store.edit { it.block() } }
    }
    fun insert(value: String) {
        if (ime.send(value) && ime.allowHistory && index != null && value !in faces) {
            // A favorite or collection may contain items from either panel.
            val key = if (index.contains(value)) emojiHistory else unicodeHistory
            edit { this[key] = JSONArray((listOf(value)+strings(this[key])).distinct().take(60)).toString() }
        }
        detail = null
    }
    fun open(next: String) {
        if (next == MINE && !personal) personalEmoji = entryEmoji
        if (next != group) backStack.add(group)
        choose(next)
    }
    fun newCollection() {
        pending = detail?.symbol?.value
        detail = null
        creating = true
        clear()
        if (!live) search()
    }
    fun finishCreation(save: Boolean) {
        val title = query.trim()
        val value = pending
        if (save) edit { createCollection(title,value) }
        pending = null
        creating = false
        if (save && group != MINE) open(MINE) else choose(group)
    }
    val searching = live || query.isNotBlank()
    val grid = rememberLazyGridState()
    val savedGrids = remember { mutableMapOf<Pair<String,String>,LazyGridState>() }
    var feedGroup by remember { mutableStateOf<String?>(null) }
    var blockGroup by remember { mutableStateOf(ALL_EMOJI) }
    val tabs = if (group == KAOMOJI) moods.keys else symbolFilters[group].orEmpty().keys
    val filters = remember { mutableStateMapOf<String,String>() }
    val subcategory = filters[group] ?: ALL_EMOJI
    val feed by rememberLoaded<List<Section>?>(null,index,tone,filter) {
        withContext(Dispatchers.Default) {
            if (!emoji) null else index?.sections(tone)?.map { Section(it.title,it.cells.available(filter)) }
                ?.filter { it.cells.isNotEmpty() }
        }
    }
    // A lazy grid keeps its first visible key when rows are prepended. Resolve
    // recents before its first layout so it cannot anchor below the history row.
    val recentItems = if (!filter) history else {
        val filtered = remember(index,history,ime.allowHistory) { mutableStateOf<List<Symbol>?>(null) }
        LaunchedEffect(filtered,history) {
            filtered.value = withContext(Dispatchers.Default) { history.available(true) }
        }
        filtered.value
    }
    val browse = group == home && !searching && !creating
    val showResults = !creating && !browse && group != BLOCKS && (searching || group != MINE)
    val scope = if (emoji && group == home) feedGroup ?: home else group
    // An empty result is a committed page, not a new load. Tokens also
    // distinguish A → B → A, including partial Unicode results.
    val data = remember(source,scope,live,tone,filter,subcategory,shortOnly,history,
        if (scope == STARS) favorite else null,if (scope.startsWith("◆ ")) sets else null,showResults) {
        mutableStateOf<SymbolPage?>(null)
    }
    val request = remember(data,query) { Any() }
    val latest by rememberUpdatedState(request)
    val page = data.value
    val failed = page?.failed == true
    LaunchedEffect(request) {
        fun publish(items: List<Symbol>,failed: Boolean = false) {
            if (latest === request) data.value = SymbolPage(request,items,failed)
        }
        if (source == null || !showResults) return@LaunchedEffect
        if (query.isNotBlank()) delay(65)
        try {
            val matches = withContext(Dispatchers.Default) {
                val block = blocks != null && scope in blocks.titles
                val subset = when {
                    scope == HISTORY -> history
                    scope == STARS -> favorite.filter { !personal || matchesPersonal(it,emoji,source.index) }.map { Symbol(it) }
                    scope == KAOMOJI -> kaomojiResults(subcategory,query).filter { !shortOnly || it.value.codePointCount(0,it.value.length) <= 8 }
                    scope.startsWith("◆ ") -> strings(sets.optJSONArray(scope.drop(2))?.toString()).filter { matchesPersonal(it,emoji,source.index) }.map { Symbol(it) }
                    subcategory in tabs -> symbolsOf(symbolFilters.getValue(scope).getValue(subcategory))
                    else -> source.local[scope]
                }
                val list = when {
                    query.isBlank() -> subset ?: when {
                        block -> requireNotNull(blocks).symbols(scope)
                        emoji && scope != home -> source.index.sections(tone).find { it.title == scope }?.cells.orEmpty()
                        else -> history.ifEmpty {
                            if (emoji) source.index.sections(tone).firstOrNull()?.cells.orEmpty() else source.local["Декор"].orEmpty()
                        }
                    }
                    scope == KAOMOJI -> subset.orEmpty()
                    emoji -> source.index.search(query,tone,scope.takeIf { it != home && subset == null },
                        subset?.mapTo(hashSetOf()) { it.value })
                    else -> {
                        val db = requireNotNull(blocks)
                        val allowed = subset?.mapTo(hashSetOf()) { it.value }
                        db.search(query,partial = {
                            val early = it.available(filter)
                            if (early.isNotEmpty()) withContext(Dispatchers.Main) { publish(early) }
                        },emoji = source.index,accept = { value ->
                            when {
                                block -> db.inBlock(scope,value)
                                allowed != null -> value in allowed
                                else -> scope == home
                            }
                        },open = ::names)
                    }
                }
                list.available(filter)
            }
            publish(matches)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            publish(emptyList(),true)
        }
    }
    val hint = when {
        creating -> "Название коллекции"
        group == KAOMOJI -> "Поиск каомодзи"
        group == BLOCKS -> "Блок или U+код"
        emoji -> "Поиск эмодзи"
        else -> "Название, символ или U+код"
    }
    val title = when {
        creating -> "Новая коллекция"
        searching -> query.takeLast(28).ifEmpty { hint }
        browse -> hint
        else -> blocks?.info?.find { it.name == group }?.title ?: group.removePrefix("◆ ")
    }
    val backLabel = when {
        creating -> "Отменить создание"
        searching -> "Закрыть поиск"
        browse || group == STARS && backStack.isEmpty() -> if (fromTools) "К инструментам" else "Назад к вводу"
        group in blocks?.titles.orEmpty() -> "К списку блоков"
        else -> "К категориям"
    }
    fun back() {
        when {
            detail != null -> detail = null
            settings -> settings = false
            creating -> finishCreation(false)
            searching -> choose(group)
            browse || group == STARS && backStack.isEmpty() -> rootBack()
            else -> choose(backStack.removeLastOrNull() ?: home)
        }
    }
    val searchLabel = if (group == KAOMOJI) "Поиск каомодзи" else if (group == BLOCKS) "Поиск блоков" else if (emoji) "Поиск эмодзи" else "Поиск Unicode"
    CompositionLocalProvider(LocalUnicode provides !emoji) {
    PanelSurface(bar+area) {
        var origin by remember { mutableStateOf(Offset.Zero) }
        Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
            Column {
                val input = browse || searching || creating
                PanelBar(bar,title,::back,backLabel,openSearch = if (input && !creating) ({ if (!live) search() }) else null,
                    searchLabel = searchLabel,clear = if (query.isNotEmpty()) clear else null) {
                    if (!input && group == KAOMOJI) {
                        PanelIcon(R.drawable.ic_settings,"Фильтры каомодзи",settings) { settings = !settings }
                    } else if (!searching && !creating && group != MINE && group != BLOCKS) {
                        PanelIcon(R.drawable.ic_settings,"Только доступные в шрифте",settings || filter) {
                            settings = !settings
                        }
                    }
                    if (!live && !creating && (!emoji || !browse))
                        PanelIcon(R.drawable.ic_delete,"Удалить символ",click = ime::backspace)
                    if (creating) {
                        Text(query.takeLast(14).ifEmpty { "Название" } + "│",Modifier.widthIn(max = 145.dp),maxLines = 1)
                    } else if (browse && emoji) {
                        PanelChip("☆",Modifier.size(36.dp),description = STARS) { open(STARS) }
                        PanelChip(MINE,Modifier.widthIn(min = 52.dp)) { open(MINE) }
                    } else if (searching && !creating && emoji && group == home && feedGroup != null) {
                        PanelChip(ALL_EMOJI) { feedGroup = null }
                    } else if (!input && group != MINE) {
                        PanelIcon(R.drawable.ic_search,searchLabel) { settings = false; search() }
                    }
                }
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 5.dp).arrive(Triple(group,subcategory,emoji),horizontal = true,initial = false)) {
                    val columns = ((maxWidth.value+4)/47).toInt().coerceAtLeast(1)
                    val current = feed
                    val filtered = settings && !searching && !creating && group != MINE
                    val viewport = if (filtered) (maxHeight-43.dp).coerceAtLeast(1.dp) else maxHeight
                    Column(Modifier.fillMaxSize().arrive(filtered,7.dp,initial = false),verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        if (filtered) FilterStrip(filter,{ edit { this[supportedOnly] = !filter } },
                            tone.takeIf { emoji && group != KAOMOJI },{ edit { this[toneKey] = it } },
                            shortOnly.takeIf { group == KAOMOJI },{ shortOnly = it },{ settings = false })
                        when {
                            creating -> {
                                val name = query.trim()
                                val valid = name.length in 1..36 && !sets.has(name)
                                val error = when {
                                    name.length > 36 -> "До 36 символов"
                                    sets.has(name) -> "Имя уже занято"
                                    else -> "Введите название"
                                }
                                PanelChip(if (valid) "Создать «$name»" else error,Modifier.fillMaxWidth(),valid) {
                                    if (valid) finishCreation(true) else if (!live) search()
                                }
                            }
                            catalog?.isFailure == true || failed -> Text("Не удалось загрузить символы")
                            source == null -> InitialLoad()
                            browse && !emoji -> UnicodeHome(viewport,::open)
                            browse && current != null && recentItems != null -> {
                                val sections = remember(current,recentItems,columns) {
                                    val row = recentItems.take(columns)
                                    if (row.isEmpty()) current else listOf(Section(HISTORY,row)) + current
                                }
                                EmojiFeed(sections,grid,columns,viewport,::insert,{ detail = it },::open,{ feedGroup = it },ime::backspace)
                            }
                            browse -> InitialLoad()
                            !searching && group == MINE -> Personal(emoji,{ personalEmoji = it; settings = false },source.index,sets,tone,filter,
                                { edit { this[toneKey] = it } },settings,{ settings = !settings },{ edit { this[supportedOnly] = !filter } },::open,::newCollection)
                            group == BLOCKS -> if (blocks != null) {
                                Blocks(blocks,query,live,source.local.keys.filterNot { it in quickGroups },
                                    blockGroup,{ blockGroup = it },::open)
                            }
                            else -> {
                                if (!searching && !filtered && group == "Типографика") {
                                    PanelChip("Невидимые знаки",Modifier.fillMaxWidth()) { open("Невидимые знаки") }
                                }
                                if (!searching && tabs.isNotEmpty() && (!filtered || viewport >= 88.dp)) {
                                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        (listOf(ALL_EMOJI)+tabs).forEach { PanelChip(it,active = it == subcategory) { filters[group] = it } }
                                    }
                                }
                                Column(Modifier.weight(1f).fillMaxWidth().padding(vertical = if (live) 0.dp else 3.dp)) {
                                    key(group,subcategory,filter) {
                                        val position = if (searching) rememberLazyGridState()
                                            else remember(group,subcategory) { savedGrids.getOrPut(group to subcategory) { LazyGridState() } }
                                        LaunchedEffect(page?.request,position) {
                                            if (searching && page != null && position.canScrollBackward) position.scrollToItem(0)
                                        }
                                        Results(page?.items,page?.request === request,area,columns,live,position,
                                            { if (page?.request === latest) insert(it) },
                                            { if (page?.request === latest) detail = it })
                                    }
                                }

                            }
                        }
                    }
                }
            }
            val overlay = this
            val ms = LocalUiMotion.current
            var last by remember(group,source) { mutableStateOf<Held?>(null) }
            val held = detail ?: last
            SideEffect { if (detail != null) last = detail }
            AnimatedVisibility(detail != null,Modifier.matchParentSize(),
                enter = scaleIn(spatial(ms,true),initialScale = .9f) + fadeIn(tween(ms/2)),
                exit = scaleOut(tween(ms/2),targetScale = .94f) + fadeOut(tween(ms/2))) {
              if (held != null && source != null) {
                val value = held.symbol.value
                overlay.ContextCard(held,origin,source,sets,value in favorite,filter,{ if (detail == held) insert(it) },{ detail = null },star = {
                    edit {
                        val old = this[favorites].orEmpty()
                        this[favorites] = if (value in old) old-value else old+value
                    }
                },toggle = { name ->
                    edit {
                        val db = JSONObject(this[collections] ?: "{}")
                        if (db.has(name)) {
                            val old = strings(db.getJSONArray(name).toString())
                            db.put(name,JSONArray(if (value in old) old-value else old+value))
                            this[collections] = db.toString()
                        }
                    }
                },create = ::newCollection)
              }
            }
        }
    }
}
}
