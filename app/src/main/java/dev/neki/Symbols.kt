package dev.neki

import android.content.Context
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
val toneKey = intPreferencesKey("emojiTone")
val supportedOnly = booleanPreferencesKey("supportedOnly")

fun decorate(text: String, style: Int) = buildString {
    val offsets = when (style) {
        0 -> intArrayOf(0x1d400,0x1d41a,0x1d7ce)
        1 -> intArrayOf(0x1d4d0,0x1d4ea,0x1d7ce)
        2 -> intArrayOf(0x1d56c,0x1d586,0x1d7d8)
        else -> intArrayOf(0x1d670,0x1d68a,0x1d7f6)
    }
    for (c in text) when (c) {
        in 'A'..'Z' -> appendCodePoint(offsets[0]+(c-'A'))
        in 'a'..'z' -> appendCodePoint(offsets[1]+(c-'a'))
        in '0'..'9' -> appendCodePoint(offsets[2]+(c-'0'))
        else -> append(c)
    }
}
fun codeLabel(value: String) = value.codePoints().toArray().joinToString(" ") { "U+%04X".format(it) }

private val faces = listOf("(づ｡◕‿‿◕｡)づ","(◕‿◕)","¯\\_(ツ)_/¯","(╯°□°）╯︵ ┻━┻","(ಥ﹏ಥ)","(≧▽≦)","(¬‿¬)","ʕ•ᴥ•ʔ","(•̀ᴗ•́)و","(｡♥‿♥｡)","(づ￣ ³￣)づ","(ᵔᴥᵔ)","(ง'̀-'́)ง","(✿◠‿◠)","(・_・;)","(⌐■_■)","♪(๑ᴖ◡ᴖ๑)♪","(￣▽￣)ノ")
private val tones = listOf("","🏻","🏼","🏽","🏾","🏿")
private val modifiers = Regex("[🏻-🏿]")
private data class Symbol(val value: String,val name: String = "", val previewStyle: Int? = null)

private object Catalog {
    private val blocks = linkedMapOf<String,List<IntRange>>()
    @Synchronized private fun spans(ctx: Context): Map<String,List<IntRange>> {
        if (blocks.isEmpty()) ctx.assets.open("catalog/blocks.tsv").bufferedReader().useLines { lines ->
            lines.forEach { row ->
                blocks[row.substringBefore('\t')] = row.substringAfter('\t').split(',').map {
                    it.substringBefore('-').toInt()..it.substringAfter('-').toInt()
                }
            }
        }
        return blocks
    }
    private val indexes = mutableMapOf<Boolean,List<String>>()
    private fun file(emoji: Boolean) = if (emoji) "catalog/emoji.tsv" else "catalog/unicode.tsv"
    @Synchronized fun groups(ctx: Context,emoji: Boolean): List<String> = indexes.getOrPut(emoji) {
        if (!emoji) spans(ctx).keys.toList() else ctx.assets.open(file(emoji)).bufferedReader().useLines { lines ->
            lines.map { it.substringBefore('\t') }.distinct().toList()
        }
    }

    suspend fun read(ctx: Context,emoji: Boolean,group: String,query: String,tone: Int): List<Symbol> {
        val output = ArrayList<Symbol>()
        val q = query.trim().lowercase()
        if (!emoji && q.isEmpty()) {
            return spans(ctx)[group].orEmpty().flatMap { range -> range.map { cp ->
                Symbol(String(Character.toChars(cp)),group)
            } }
        }
        val number = q.removePrefix("u+").removePrefix("0x").takeIf { it.length in 2..6 }?.toIntOrNull(16)
        val term = q.split(' ').filter { it.isNotBlank() }
        val skin = tones.getOrNull(tone)
        val base = HashSet<String>()
        val exact = ArrayList<Symbol>()
        val context = currentCoroutineContext()
        ctx.assets.open(file(emoji)).bufferedReader().useLines { lines ->
            for ((i,line) in lines.withIndex()) {
                if (i % 256 == 0) context.ensureActive()
                if (q.isEmpty() && !line.startsWith("$group\t")) continue
                val start = line.indexOf('\t')+1
                val end = line.indexOf('\t',start)
                val token = line.substring(start,end)
                val cp = if (emoji) token.codePointAt(0) else token.toInt(16)
                val precise = q.isNotEmpty() && (number == cp || (if (emoji) token == query else query.codePointAt(0) == cp))
                if (!precise && term.any { !line.contains(it,true) }) continue
                val value = if (emoji) token else String(Character.toChars(cp))
                val item = Symbol(value,line.substring(end+1))
                if (emoji && skin != null && !precise) {
                    val plain = value.replace(modifiers,"").replace("\uFE0F","")
                    if (modifiers.containsMatchIn(value)) {
                        if (skin.isEmpty() || !value.contains(skin)) continue
                        if (modifiers.findAll(value).any { it.value != skin }) continue
                        base.add(plain)
                    }
                }
                if (precise) exact.add(item) else if (q.isEmpty() || output.size < 500) output.add(item)
            }
        }
        if (base.isNotEmpty()) output.removeAll { it.value.replace("\uFE0F","") in base }
        return exact + output
    }
}

private fun strings(raw: String?) = JSONArray(raw ?: "[]").let { a -> List(a.length()) { a.getString(it) } }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Characters(ime: Keyboard,p: Preferences,area: Dp,emoji: Boolean,query: String,group: String,choose: (String) -> Unit,search: () -> Unit,clear: () -> Unit,selectStyle: (Int) -> Unit) {
    val local = remember(emoji) {
        if (emoji) emptyMap() else {
            val json = JSONObject(ime.assets.open("unicode_symbols.json").bufferedReader().use { it.readText() })
            json.keys().asSequence().associateWith { name -> json.getString(name).codePoints().toArray().map { Symbol(String(Character.toChars(it))) } }
        }
    }
    val groups by produceState(emptyList<String>(),emoji) {
        value = withContext(Dispatchers.IO) { Catalog.groups(ime,emoji) }
    }
    val sets = remember(p[collections]) { JSONObject(p[collections] ?: "{}") }
    val custom = sets.keys().asSequence().map { "◆ $it" }.toList()

    var picker by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<Symbol?>(null) }
    val favorite = p[favorites].orEmpty()
    val tone = p[toneKey] ?: 0
    val filter = p[supportedOnly] == true
    val paint = remember { Paint().apply { textSize = 48f } }
    val scope = ime.lifecycleScope
    fun edit(block: MutablePreferences.() -> Unit) {
        scope.launch { ime.store.edit { it.block() } }
    }
    fun insert(value: String) {
        ime.send(value)
        if (ime.allowHistory) edit {
            this[symbolHistory] = JSONArray((listOf(value)+strings(this[symbolHistory])).distinct().take(60)).toString()
        }
        detail = null
    }
    val decorative = group == "Шрифты"
    val results by produceState<List<Symbol>?>(null,group,query,tone,filter,p[collections],favorite,if (group == "Недавние") p[symbolHistory] else null) {
        value = null
        value = withContext(Dispatchers.IO) {
            val list = when {
                decorative && query.isBlank() -> (0..3).map { Symbol(decorate("Abc 123",it),previewStyle = it) }
                decorative -> (0..3).map { Symbol(decorate(query,it)) }
                query.isNotBlank() -> Catalog.read(ime,emoji,group,query,tone)
                group == "Недавние" -> (strings(p[symbolHistory])+p[recent].orEmpty().split(" ")).filter { it.isNotEmpty() }.distinct().map { Symbol(it) }
                group == "Избранное" -> favorite.map { Symbol(it) }
                group == "Каомодзи" -> faces.map { Symbol(it) }
                group.startsWith("◆ ") -> strings(sets.optJSONArray(group.drop(2))?.toString()).map { Symbol(it) }
                else -> local[group] ?: Catalog.read(ime,emoji,group,"",tone)
            }
            if (!filter) list else {
                val checker = Paint().apply { textSize = 48f }
                list.filterIndexed { i,item ->
                    if (i % 128 == 0) ensureActive()
                    if (item.value in faces || decorative) item.value.codePoints().toArray().all {
                        checker.hasGlyph(String(Character.toChars(it)))
                    } else checker.hasGlyph(item.value)
                }
            }
        }
    }
    Column(Modifier.height(area)) {
        val item = detail
        if (item != null) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal=12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ detail = null }) { Text("Назад") }
                    Text(item.value,Modifier.weight(1f),fontSize=25.sp,maxLines=1)
                    Button({ insert(item.value) }) { Text("Вставить") }
                }
                Text(codeLabel(item.value),style = MaterialTheme.typography.labelMedium)
                val title = remember(item) {
                    if (item.value.codePointCount(0,item.value.length) == 1)
                        Character.getName(item.value.codePointAt(0)) ?: item.name
                    else item.name
                }
                Text(title,maxLines=2)
                Text(if (paint.hasGlyph(item.value)) "Есть в системном шрифте" else "Отображение целиком не гарантировано")
                TextButton({ edit {
                    val old = this[favorites].orEmpty()
                    this[favorites] = if (item.value in old) old-item.value else old+item.value
                } }) { Text(if (item.value in favorite) "Убрать из избранного" else "В избранное") }
                custom.forEach { label ->
                    val name = label.drop(2)
                    val present = item.value in strings(sets.getJSONArray(name).toString())
                    TextButton({ edit {
                        val db = JSONObject(this[collections] ?: "{}")
                        if (db.has(name)) {
                            val old = strings(db.getJSONArray(name).toString())
                            db.put(name,JSONArray(if (item.value in old) old-item.value else old+item.value))
                            this[collections] = db.toString()
                        }
                    } }) { Text((if (present) "− " else "+ ")+name) }
                }
                if (custom.isEmpty()) Text("Создайте коллекцию в Neki → Словарь")
            }
            return@Column
        }
        val labels = listOf("Недавние","Избранное","Каомодзи","Шрифты") + custom + local.keys + groups
        if (picker) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ picker = false }) { Text("Назад") }
                Text(if (emoji) "Категории" else "Блоки Unicode",style = MaterialTheme.typography.titleMedium)
            }
            LazyVerticalGrid(GridCells.Adaptive(150.dp)) {
                items(labels) { title ->
                    TextButton({ clear(); choose(title); picker = false }) { Text(title,maxLines = 2) }
                }
            }
            return@Column
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            item { IconButton({ picker = true }) { KeyLabel("⋯",MaterialTheme.colorScheme.primary) } }
            item { FilledTonalButton(search) { Text(if (decorative) "Ввести текст" else "Поиск") } }
            if (query.isNotBlank()) item { TextButton(clear) { Text("× "+query.take(16)) } }
            if (emoji) item { TextButton({ edit { this[toneKey] = (tone+1)%7 } }) {
                Text(if (tone == 6) "Все тона" else "👍"+tones[tone])
            } }
            item { FilterChip(filter,{ edit { this[supportedOnly] = !filter } },{ Text("Есть в шрифте") }) }
            items(labels) { label ->
                FilterChip(group == label && (query.isBlank() || decorative),{ clear(); choose(label) },{ Text(label) })
            }
        }
        if (decorative && query.isBlank()) {
            Text("Выберите стиль для набора латиницы и цифр",style = MaterialTheme.typography.labelMedium)
        }
        val current = results
        when {
            current == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            current.isEmpty() -> Text("Пусто. Удерживайте символ для добавления в коллекцию или измените фильтр.")
            else -> key(group,query,filter,tone) {
                LazyVerticalGrid(GridCells.Adaptive(if (decorative) 260.dp else if (group == "Каомодзи" || group in custom ||
                    group == "Недавние" || group == "Избранное") 88.dp else 44.dp)) {
                    items(current) { entry ->
                        val preview = entry.previewStyle
                        val action = if (preview != null) Modifier.clickable { selectStyle(preview) }
                        else Modifier.combinedClickable(onClick = { insert(entry.value) },onLongClick = { detail = entry })
                        Box(Modifier.height(46.dp).then(action),
                            contentAlignment = Alignment.Center) {
                            Text(entry.value,fontSize = if (entry.value.length > 5 && !entry.value.contains('‍')) 16.sp else 23.sp,maxLines=1)
                        }
                    }
                }
            }
        }
    }
}
