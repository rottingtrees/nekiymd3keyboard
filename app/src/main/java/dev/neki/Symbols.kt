package dev.neki

import android.content.Context
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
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

internal const val ALL_EMOJI = "Все"
val favorites = stringSetPreferencesKey("favorites")
val collections = stringPreferencesKey("collections")
val symbolHistory = stringPreferencesKey("symbolHistory")
val toneKey = intPreferencesKey("emojiTone")
val supportedOnly = booleanPreferencesKey("supportedOnly")

fun codeLabel(value: String) = value.codePoints().toArray().joinToString(" ") { "U+%04X".format(it) }

private val faces = listOf("(づ｡◕‿‿◕｡)づ","(◕‿◕)","¯\\_(ツ)_/¯","(╯°□°）╯︵ ┻━┻","(ಥ﹏ಥ)","(≧▽≦)","(¬‿¬)","ʕ•ᴥ•ʔ","(•̀ᴗ•́)و","(｡♥‿♥｡)","(づ￣ ³￣)づ","(ᵔᴥᵔ)","(ง'̀-'́)ง","(✿◠‿◠)","(・_・;)","(⌐■_■)","♪(๑ᴖ◡ᴖ๑)♪","(￣▽￣)ノ")
private fun strings(raw: String?) = JSONArray(raw ?: "[]").let { a -> List(a.length()) { a.getString(it) } }

private class Catalog(ctx: Context,emoji: Boolean) {
    val index = if (emoji) ctx.assets.open("catalog/emoji.tsv").bufferedReader().useLines { EmojiIndex(it) } else null
    val blocks = if (emoji) null else ctx.assets.open("catalog/blocks.tsv").bufferedReader().useLines { BlockIndex(it) }
    val local = if (emoji) emptyMap() else {
        val json = JSONObject(ctx.assets.open("unicode_symbols.json").bufferedReader().use { it.readText() })
        val original = json.keys().asSequence().associateWith { json.getString(it) }
        (original + quickGroups.mapValues { (name,chars) ->
            chars + original[if (name == "Линии и рамки") "Линии" else name].orEmpty()
        }).mapValues { symbolsOf(it.value) }
    }
}

private suspend fun List<Symbol>.available(filter: Boolean): List<Symbol> {
    if (!filter) return this
    val checker = Paint().apply { textSize = 48f }
    val context = currentCoroutineContext()
    return filterIndexed { i,item ->
        if (i % 128 == 0) context.ensureActive()
        if (item.value in faces) item.value.codePoints().toArray().all {
            checker.hasGlyph(String(Character.toChars(it)))
        } else checker.hasGlyph(item.value)
    }
}

private val categories = mapOf(HISTORY to "🕘","Лица" to "😊","Люди" to "👍","Природа" to "🌿",
    "Еда" to "🍔","Места" to "🚗","Занятия" to "⚽","Предметы" to "💡","Знаки" to "🔣","Флаги" to "🏁")
private val headings = mapOf("Лица" to "Лица и эмоции","Люди" to "Люди и жесты","Места" to "Путешествия и места")

@Composable
private fun Chip(label: String,modifier: Modifier = Modifier,active: Boolean = false,
                 description: String? = null,click: () -> Unit) {
    val c = LocalKeyColors.current
    Surface(onClick = click,modifier = modifier.heightIn(min = 34.dp).semantics {
        if (description != null) contentDescription = description
        selected = active
    },color = if (active) c.action else c.key,contentColor = if (active) c.symbol else c.ink,
        shape = RoundedCornerShape(50)) {
        Box(Modifier.padding(horizontal = if (description == null) 7.dp else 1.dp),contentAlignment = Alignment.Center) {
            Text(label,maxLines = 1,overflow = TextOverflow.Ellipsis,style = MaterialTheme.typography.labelMedium,
                fontSize = if (label.length <= 10 && description != null) 17.sp else 12.sp)
        }
    }
}

@Composable
private fun SearchHeader(height: Dp,title: String,emoji: Boolean,typing: Boolean,personal: Boolean,
                         backLabel: String,back: () -> Unit,search: () -> Unit,clear: (() -> Unit)?,choose: (String) -> Unit) {
    val c = LocalKeyColors.current
    Row(Modifier.fillMaxWidth().height(height).padding(horizontal = 4.dp,vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton(back,Modifier.size(height-4.dp),
            colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = c.key,contentColor = c.ink)) {
            Glyph(R.drawable.ic_back,backLabel)
        }
        Surface(onClick = search,modifier = Modifier.weight(1f).fillMaxHeight(),
            shape = RoundedCornerShape(50),color = c.key,contentColor = c.ink) {
            Row(Modifier.padding(horizontal = 8.dp),verticalAlignment = Alignment.CenterVertically) {
                Glyph(R.drawable.ic_search,if (emoji) "Поиск эмодзи" else "Поиск Unicode")
                Text(title,Modifier.weight(1f).padding(start = 5.dp),maxLines = 1,
                    style = MaterialTheme.typography.bodyMedium,overflow = TextOverflow.Ellipsis)
                if (clear != null) IconButton(clear,Modifier.size(32.dp)) { Glyph(R.drawable.ic_close,"Очистить поиск") }
            }
        }
        if (emoji && !typing) {
            Chip("☆",description = STARS) { choose(STARS) }
            Chip(MINE,active = personal) { choose(MINE) }
        }
    }
}

@Composable
private fun UnicodeHome(area: Dp,choose: (String) -> Unit) {
    val c = LocalKeyColors.current
    Column(Modifier.fillMaxWidth().height(area).padding(horizontal = 5.dp),verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(HISTORY,STARS,"Коллекции").forEach { name ->
                Chip(name,Modifier.weight(1f)) { choose(if (name == "Коллекции") MINE else name) }
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val columns = if (maxWidth < 268.dp) 1 else if (maxWidth >= 580.dp) 4 else 2
            val rowHeight = ((maxHeight - 4.dp*(8/columns-1))/(8/columns)).coerceIn(40.dp,64.dp)
            LazyVerticalGrid(GridCells.Fixed(columns),horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(quickGroups.keys.toList()) { title ->
                    val sample = quickGroups.getValue(title)
                    Surface(onClick = { choose(title) },modifier = Modifier.height(rowHeight).semantics { contentDescription = title },
                        color = c.key,contentColor = c.ink,shape = RoundedCornerShape(16.dp)) {
                        Row(Modifier.padding(horizontal = 5.dp),verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(32.dp).background(c.action,RoundedCornerShape(12.dp)),contentAlignment = Alignment.Center) {
                                Text(sample.first().toString(),color = c.symbol,fontSize = 21.sp)
                            }
                            Column(Modifier.padding(start = 6.dp)) {
                                Text(title,maxLines = 1,style = MaterialTheme.typography.labelMedium,overflow = TextOverflow.Ellipsis)
                                Text(sample.take(4).toList().joinToString("  "),maxLines = 1,color = c.ink.copy(alpha=.74f),
                                    style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
        Chip(BLOCKS,Modifier.fillMaxWidth(),active = true) { choose(BLOCKS) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Cell(item: Symbol,height: Dp,insert: (String) -> Unit,hold: (Symbol) -> Unit) {
    val c = LocalKeyColors.current
    val face = item.value in faces
    Box(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(12.dp)).background(c.key)
        .combinedClickable(onClick = { insert(item.value) },onLongClick = { hold(item) }),
        contentAlignment = Alignment.Center) {
        Text(item.value,fontSize = if (face) 15.sp else minOf(26f,height.value*.65f).sp,
            color = c.ink,maxLines = 1)
    }
}

@Composable
private fun EmojiFeed(sections: List<Section>,grid: LazyGridState,columns: Int,height: Dp,
                      insert: (String) -> Unit,hold: (Symbol) -> Unit,choose: (String) -> Unit,
                      close: () -> Unit,erase: () -> Unit) {
    val starts = remember(sections) { sectionStarts(sections) }
    val selected by remember(starts,grid) { derivedStateOf { starts.sectionAt(grid.firstVisibleItemIndex) } }
    val strip = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(selected,starts) {
        val info = strip.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == selected }
        if (item == null || item.offset < 0 || item.offset+item.size > info.viewportEndOffset)
            strip.scrollToItem((selected-1).coerceAtLeast(0))
    }
    val c = LocalKeyColors.current
    LazyVerticalGrid(GridCells.Fixed(columns),state = grid,modifier = Modifier.fillMaxWidth()
        .height(height-40.dp).semantics { contentDescription = "Сетка эмодзи" },
        horizontalArrangement = Arrangement.spacedBy(4.dp),verticalArrangement = Arrangement.spacedBy(4.dp)) {
        sections.forEach { section ->
            val title = section.title
            item(key = "header:$title",span = { GridItemSpan(maxLineSpan) },contentType = "header") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 5.dp),verticalAlignment = Alignment.CenterVertically) {
                    Text(headings[title] ?: title,Modifier.weight(1f),style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold)
                    if (title == HISTORY) Text("Все ›",Modifier.clickable { choose(HISTORY) }.padding(horizontal = 6.dp),
                        style = MaterialTheme.typography.labelMedium)
                }
            }
            items(section.cells,key = { "$title:${it.value}" },
                span = { GridItemSpan(if (title == HISTORY && it.value in faces) maxLineSpan else 1) },
                contentType = { "symbol" }) { Cell(it,42.dp,insert,hold) }
        }
    }
    Row(Modifier.fillMaxWidth().height(40.dp).background(lerp(c.board,c.board.ink(),.05f),RoundedCornerShape(50)),
        verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Chip("АБВ",click = close)
        LazyRow(Modifier.weight(1f).semantics {
            contentDescription = "Категории эмодзи · " + sections.getOrNull(selected)?.title.orEmpty()
        },state = strip,horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            items(sections.size) { i ->
                val title = sections[i].title
                Chip(categories[title] ?: title,Modifier.width(38.dp).semantics { role = Role.Tab },active = i == selected,description = title) {
                    scope.launch { grid.scrollToItem(starts[i]) }
                }
            }
        }
        Chip("⌫",description = "Удалить символ",click = erase)
    }
}

@Composable
private fun Details(item: Symbol,variants: List<Symbol>,favorite: Boolean,sets: JSONObject,
                    close: () -> Unit,insert: (String) -> Unit,star: () -> Unit,change: (String) -> Unit) {
    var expanded by remember(item) { mutableStateOf(false) }
    val c = LocalKeyColors.current
    val code = remember(item) { codeLabel(item.value) }
    val name = remember(item) {
        val raw = if (item.value.codePointCount(0,item.value.length) == 1)
            Character.getName(item.value.codePointAt(0)) ?: item.name else item.name
        if (item.value.startsWith("👍")) "Большой палец вверх" else raw
    }
    Surface(color = lerp(c.board,c.board.ink(),.13f),contentColor = c.board.ink(),
        shape = RoundedCornerShape(22.dp),modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(7.dp),verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name.ifBlank { item.value },Modifier.weight(1f),maxLines = 1,overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelLarge)
                Text(code,Modifier.weight(1f,fill = false).horizontalScroll(rememberScrollState()),
                    maxLines = 1,style = MaterialTheme.typography.labelSmall)
                IconButton(close,Modifier.size(32.dp)) { Glyph(R.drawable.ic_close,"Закрыть сведения") }
            }
            if (variants.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                variants.forEach { tone ->
                    Chip(tone.value,Modifier.weight(1f).height(42.dp),tone.value == item.value,
                        description = "Вставить ${tone.value}") { insert(tone.value) }
                }
            } else Chip("Вставить  ${item.value}",Modifier.fillMaxWidth()) { insert(item.value) }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Chip(if (favorite) "Убрать из избранного" else "☆ В избранное",Modifier.weight(1f),favorite,click = star)
                Chip("+ В коллекцию",Modifier.weight(1f),expanded) { expanded = !expanded }
            }
            if (expanded) {
                if (sets.length() == 0) Text("Создайте коллекцию в Neki → Словарь")
                sets.keys().forEach { name ->
                    val present = item.value in strings(sets.getJSONArray(name).toString())
                    Chip((if (present) "− " else "+ ")+name,Modifier.fillMaxWidth(),present) { change(name) }
                }
            }
            val supported = remember(item) { Paint().apply { textSize = 48f }.hasGlyph(item.value) }
            Text(if (supported) "Есть в системном шрифте" else "Отображение целиком не гарантировано",
                style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun Personal(emoji: Boolean,collections: List<String>,tone: Int,filter: Boolean,
                     setTone: (Int) -> Unit,toggle: () -> Unit,choose: (String) -> Unit) {
    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(HISTORY,STARS,KAOMOJI).forEach { Chip(it) { choose(it) } }
        }
        Text("Коллекции",style = MaterialTheme.typography.titleSmall)
        if (collections.isEmpty()) Text("Создайте коллекцию в Neki → Словарь",style = MaterialTheme.typography.bodySmall)
        collections.forEach { Chip(it) { choose(it) } }
        if (emoji) {
            Text("Оттенок кожи",style = MaterialTheme.typography.titleSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                tones.forEachIndexed { i,skin -> Chip("👍$skin",active = tone == i) { setTone(i) } }
                Chip("Все тона",active = tone == 6) { setTone(6) }
            }
        }
        Chip("Только доступные в шрифте",active = filter,click = toggle)
    }
}

@Composable
private fun Results(data: List<Symbol>?,height: Dp,columns: Int,live: Boolean,
                    insert: (String) -> Unit,hold: (Symbol) -> Unit) {
    if (data == null) LinearProgressIndicator(Modifier.fillMaxWidth())
    else if (data.isEmpty()) Text("Нет совпадений. Измените запрос или фильтр.",style = MaterialTheme.typography.bodySmall)
    else {
        val label = live && height >= 90.dp
        if (label) Text("Результаты · нажми для вставки",style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.height(18.dp).padding(start = 5.dp))
        val cellHeight = if (!live) 44.dp else if (label) (height-22.dp)/2 else minOf(46.dp,height)
        LazyVerticalGrid(GridCells.Fixed(columns),horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(data.size,span = { GridItemSpan(if (data[it].value in faces) maxLineSpan else 1) }) {
                Cell(data[it],cellHeight,insert,hold)
            }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun Characters(ime: Keyboard,p: Preferences,bar: Dp,area: Dp,emoji: Boolean,live: Boolean,
                        query: String,group: String,choose: (String) -> Unit,search: () -> Unit,
                        clear: () -> Unit,close: () -> Unit) {
    val catalog by rememberLoaded<Catalog?>(null,emoji) { withContext(Dispatchers.IO) { Catalog(ime,emoji) } }
    val sets = remember(p[collections]) { JSONObject(p[collections] ?: "{}") }
    val custom = remember(sets) { sets.keys().asSequence().map { "◆ $it" }.toList() }
    var detail by remember(group,live,query) { mutableStateOf<Symbol?>(null) }
    val favorite = p[favorites].orEmpty()
    val tone = p[toneKey] ?: 0
    val filter = p[supportedOnly] == true
    val history = remember(p[symbolHistory],p[recent]) {
        (strings(p[symbolHistory])+p[recent].orEmpty().split(" ")).filter { it.isNotEmpty() }.distinct().map { Symbol(it) }
    }
    fun edit(block: MutablePreferences.() -> Unit) {
        ime.lifecycleScope.launch { ime.store.edit { it.block() } }
    }
    fun insert(value: String) {
        if (ime.send(value) && ime.allowHistory) edit {
            this[symbolHistory] = JSONArray((listOf(value)+strings(this[symbolHistory])).distinct().take(60)).toString()
        }
        detail = null
    }
    val home = if (emoji) ALL_EMOJI else UNICODE_HOME
    val searching = live || query.isNotBlank()
    val blocks = catalog?.blocks
    val index = catalog?.index
    val grid = rememberLazyGridState()
    var arrow by remember(group) { mutableStateOf(ALL_EMOJI) }
    val feed by rememberLoaded<List<Section>?>(null,index,tone,filter) {
        withContext(Dispatchers.Default) {
            index?.sections(tone)?.map { Section(it.title,it.cells.available(filter)) }?.filter { it.cells.isNotEmpty() }
        }
    }
    val recentItems by rememberLoaded(emptyList<Symbol>(),history,filter) {
        withContext(Dispatchers.Default) { history.available(filter) }
    }
    val browse = group == home && !searching
    val showResults = !browse && (searching || group != MINE && group != BLOCKS)
    val data = remember(catalog,group,query,tone,filter,arrow,if (group == HISTORY) history else null,
        if (group == STARS) favorite else null,if (group in custom) sets else null,showResults) {
        mutableStateOf<List<Symbol>?>(null)
    }
    LaunchedEffect(data) {
        val source = catalog ?: return@LaunchedEffect
        if (!showResults) return@LaunchedEffect
        if (query.isNotBlank()) delay(85)
        data.value = withContext(Dispatchers.Default) {
            val list = when {
                query.isNotBlank() && index != null -> index.search(query,tone)
                query.isNotBlank() -> requireNotNull(blocks).search(query,partial = {
                    val early = it.available(filter)
                    if (early.isNotEmpty()) withContext(Dispatchers.Main) { data.value = early }
                }) { ime.assets.open("catalog/unicode.tsv").bufferedReader() }
                searching -> history.ifEmpty { index?.sections(tone)?.firstOrNull()?.cells ?: source.local["Декор"].orEmpty() }
                group == HISTORY -> history
                group == STARS -> favorite.map { Symbol(it) }
                group == KAOMOJI -> faces.map { Symbol(it) }
                group.startsWith("◆ ") -> strings(sets.optJSONArray(group.drop(2))?.toString()).map { Symbol(it) }
                group == "Стрелки" && arrow in arrows -> symbolsOf(arrows.getValue(arrow))
                else -> source.local[group] ?: blocks?.symbols(group).orEmpty()
            }
            list.available(filter)
        }
    }
    val c = LocalKeyColors.current
    val hint = if (emoji) "Поиск эмодзи" else "Название, символ или U+код"
    val title = when {
        searching -> query.takeLast(28).ifEmpty { hint }
        browse -> hint
        else -> group
    }
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        Surface(shape = RoundedCornerShape(20.dp),color = c.board,contentColor = c.board.ink(),
            modifier = Modifier.fillMaxWidth().height(bar+area)) {
            Column {
                val backLabel = when {
                    searching -> "Закрыть поиск"
                    browse -> "Назад к вводу"
                    group in blocks?.titles.orEmpty() -> "К списку блоков"
                    else -> "К категориям"
                }
                SearchHeader(bar,title,emoji,live,group == MINE,backLabel,back = {
                    when {
                        searching -> choose(group)
                        browse -> close()
                        group in blocks?.titles.orEmpty() -> choose(BLOCKS)
                        else -> choose(home)
                    }
                },search = { if (!live) search() },clear = if (query.isNotEmpty()) clear else null,choose = choose)
                BoxWithConstraints(Modifier.fillMaxWidth().height(area).padding(horizontal = 5.dp)) {
                    val columns = ((maxWidth.value+4)/47).toInt().coerceAtLeast(1)
                    val current = feed
                    val held = detail
                    Column(Modifier.fillMaxSize()) {
                        when {
                            browse && !emoji -> UnicodeHome(area,choose)
                            browse && current != null -> {
                                val sections = remember(current,recentItems,columns) {
                                    val row = recentItems.filter { it.value !in faces }.take(columns)
                                    if (row.isEmpty()) current else listOf(Section(HISTORY,row)) + current
                                }
                                EmojiFeed(sections,grid,columns,area,::insert,{ detail = it },choose,close,ime::backspace)
                            }
                            browse -> LinearProgressIndicator()
                            !searching && group == MINE -> Personal(emoji,custom,tone,filter,
                                { edit { this[toneKey] = it } },{ edit { this[supportedOnly] = !filter } },choose)
                            !searching && group == BLOCKS -> {
                                LazyVerticalGrid(GridCells.Adaptive(145.dp),horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    items(blocks?.titles.orEmpty()+catalog?.local?.keys.orEmpty().toList()) { name ->
                                        Chip(name,Modifier.fillMaxWidth()) { choose(name) }
                                    }
                                }
                            }
                            else -> {
                                if (!live && !searching && group == "Стрелки") {
                                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        (listOf(ALL_EMOJI)+arrows.keys).forEach { Chip(it,active = it == arrow) { arrow = it } }
                                    }
                                }
                                val footer = !live && !emoji
                                Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = if (live) 0.dp else 3.dp)) {
                                    key(group,query,arrow,filter) { Results(data.value,area,columns,live,::insert) { detail = it } }
                                }
                                if (footer) Chip("Только доступные в шрифте",Modifier.fillMaxWidth(),filter) {
                                    edit { this[supportedOnly] = !filter }
                                }
                            }
                        }
                    }
                    if (held != null) {
                        Box(Modifier.fillMaxSize().background(c.board.copy(alpha=.45f)).clickable { detail = null })
                        Box(Modifier.align(Alignment.BottomCenter)) {
                            Details(held,remember(held,index) { index?.variants(held.value).orEmpty() },
                                held.value in favorite,sets,{ detail = null },::insert,star = {
                                    edit {
                                        val old = this[favorites].orEmpty()
                                        this[favorites] = if (held.value in old) old-held.value else old+held.value
                                    }
                                }) { name ->
                                    edit {
                                        val db = JSONObject(this[collections] ?: "{}")
                                        if (db.has(name)) {
                                            val old = strings(db.getJSONArray(name).toString())
                                            db.put(name,JSONArray(if (held.value in old) old-held.value else old+held.value))
                                            this[collections] = db.toString()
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
