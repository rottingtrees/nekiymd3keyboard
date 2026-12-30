package dev.neki

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.BufferedReader

internal val tones = listOf("","🏻","🏼","🏽","🏾","🏿")
internal val modifiers = Regex("[🏻-🏿]")
internal data class Symbol(val value: String,val name: String = "")

internal const val ALL_EMOJI = "Все"
internal const val UNICODE_HOME = "Символы"
internal const val BLOCKS = "Все блоки Unicode"
internal const val MINE = "Мои"
internal const val HISTORY = "Недавние"
internal const val STARS = "Избранное"
internal const val KAOMOJI = "Каомодзи"

internal data class Section(val title: String, val cells: List<Symbol>)
internal fun sectionStarts(sections: List<Section>): List<Int> {
    var offset = 0
    return sections.map { section -> offset.also { offset += 1 + section.cells.size } }
}

internal fun List<Int>.sectionAt(first: Int) = indexOfLast { it <= first }.coerceAtLeast(0)

private fun String.family() = replace(modifiers,"").replace("\uFE0F","")
private fun String.toneIndex(): Int {
    val first = modifiers.find(this) ?: return 0
    return if (modifiers.findAll(this).all { it.value == first.value }) tones.indexOf(first.value) else -1
}

private fun code(query: String) = query.removePrefix("u+").removePrefix("0x")
    .takeIf { it.length in 2..6 && it.all { ch -> ch.digitToIntOrNull(16) != null } }?.toIntOrNull(16)

internal class EmojiIndex(lines: Sequence<String>,private val labels: Map<String,String> = emptyMap()) {
    private class Entry(val group: String,val symbol: Symbol,val text: String,val label: String) {
        val tone = symbol.value.toneIndex()
        val family = symbol.value.family()
    }
    private val rows = lines.map { line ->
        val (group,value,name) = line.split('\t',limit = 3)
        Entry(group,Symbol(value,name),line.lowercase(),labels[value.replace("\uFE0F","").replace("\uFE0E","")].orEmpty().lowercase())
    }.toList()
    private val families = rows.groupBy { it.family }
    private val byValue = rows.associateBy { it.symbol.value }
    private fun Entry.matches(tone: Int) = tone == 6 || this.tone == tone ||
        (this.tone == 0 && families[family]?.none { it.tone == tone } == true)

    fun contains(value: String) = byValue.containsKey(value) ||
        (value.contains('\uFE0F') && byValue.containsKey(value.replace("\uFE0F","")))

    // In the Unicode tab a single code point must stay exactly as requested,
    // even if the emoji catalog also has a presentation-selector variant.
    fun sequence(raw: String): Symbol? {
        val q = raw.trim().lowercase()
        val value = codeSequence(q) ?: q
        if (value.codePointCount(0,value.length) < 2) return null
        return byValue[value]?.symbol
    }

    fun variants(value: String): List<Symbol> {
        val entry = byValue[value] ?: return emptyList()
        val options = families[entry.family].orEmpty().filter { it.tone >= 0 }
            .distinctBy { it.tone }.sortedBy { it.tone }
        return if (entry.tone < 0 || options.size < 2) emptyList() else options.map { it.symbol }
    }
    fun sections(tone: Int) = rows.asSequence().filter { it.matches(tone) }
        .groupBy({ it.group },{ it.symbol }).map { Section(it.key,it.value) }

    fun search(raw: String,tone: Int,category: String? = null,allowed: Set<String>? = null): List<Symbol> {
        fun Entry.inScope() = (category == null || group == category) && (allowed == null || symbol.value in allowed)
        val q = raw.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val literal = codeSequence(q) ?: q
        val exact = byValue[literal] ?: byValue["$literal\uFE0F"]
        if (exact != null) return if (exact.inScope()) listOf(exact.symbol) else emptyList()
        if (q.startsWith("u+") || q.startsWith("0x")) return emptyList()
        val query = Query(q)
        val hits = RankedSymbols()
        for (row in rows) {
            if (!row.inScope() || (allowed == null && !row.matches(tone))) continue
            val rank = query.rank(row.text,row.label)
            if (rank >= 0) hits.add(rank,row.symbol)
        }
        return hits.list()
    }
}

private fun codeSequence(q: String): String? {
    if (!(q.startsWith("u+") || q.startsWith("0x") || q.length in 4..6)) return null
    val out = StringBuilder()
    for (part in q.split(' ')) {
        val cp = code(part) ?: return null
        if (cp > 0x10ffff || cp in 0xd800..0xdfff) return null
        out.appendCodePoint(cp)
    }
    return out.toString()
}

private class RankedSymbols {
    private val buckets = Array(4) { LinkedHashMap<String,Symbol>() }
    fun add(rank: Int,item: Symbol) {
        if (buckets[rank].size < 500) buckets[rank][item.value] = item
    }
    fun list() = buckets.asSequence().flatMap { it.values.asSequence() }.distinctBy { it.value }.take(500).toList()
}

private class Query(val q: String) {
    val terms = q.split(' ').filter { it.isNotBlank() }
    val anchor = terms.maxBy { it.length }
    // Only full values and complete names are exact. Separate the CLDR
    // keyword tail from the English name for prefix ranking.
    fun rank(text: String,localized: String): Int {
        if (q == localized) return 0
        if (terms.any { it !in text && it !in localized }) return -1
        val raw = text.substringAfterLast('\t')
        val end = raw.indexOfFirst { it in 'а'..'я' || it == 'ё' }
        val name = if (end < 0) raw else raw.substring(0,end).trimEnd()
        if (q == name) return 0
        if (terms.all { name.startsWith(it) || " $it" in name || localized.startsWith(it) || " $it" in localized }) return 1
        return if (terms.all { text.startsWith(it) || " $it" in text || "\t$it" in text }) 2 else 3
    }
}

internal fun personalHistory(saved: List<String>,legacy: List<String>,emoji: Boolean,index: EmojiIndex) =
    (saved.asSequence() + legacy.asSequence())
        .filter { it.isNotEmpty() && index.contains(it) == emoji }.distinct().take(60).map { Symbol(it) }.toList()

internal data class BlockInfo(val name: String,val title: String,val category: String,val range: IntRange) {
    val label = "U+%04X–U+%04X".format(range.first,range.last)
    fun matches(raw: String,group: String = ALL_EMOJI): Boolean {
        if (group != ALL_EMOJI && group != category) return false
        val q = raw.lowercase().trim()
        if (q.isEmpty() || name.contains(q,true) || title.contains(q,true) || category.contains(q,true)) return true
        val span = q.split(separator)
        if (span.size !in 1..2) return false
        val start = code(span.first()) ?: return false
        val end = code(span.last()) ?: return false
        return start <= range.last && end >= range.first && start <= end
    }
    companion object {
        private val separator = Regex("""\s*(?:\.\.|[-–—])\s*""")
        fun parse(row: String): BlockInfo {
            val (name,title,category,span) = row.split('\t')
            return BlockInfo(name,title,category,span.substringBefore("..").toInt(16)..span.substringAfter("..").toInt(16))
        }
    }
}

internal val invisibleSigns = mapOf(0x200B to "ZWSP",0x200C to "ZWNJ",0x200D to "ZWJ",0x2060 to "WJ",
    0xFEFF to "BOM",0x00AD to "SHY",0x200E to "LRM",0x200F to "RLM",0x00A0 to "NBSP",
    0x2800 to "BRL",0x3164 to "HC",0x115F to "HF",0x1160 to "JF",0x034F to "CGJ")
internal fun displaySymbol(value: String): String {
    if (value.codePointCount(0,value.length) != 1) return value
    val cp = value.codePointAt(0)
    invisibleSigns[cp]?.let { return it }
    return when {
        cp in 0xfe00..0xfe0f -> "VS${cp-0xfe00+1}"
        cp in 0xe0100..0xe01ef -> "VS${cp-0xe0100+17}"
        Character.isSpaceChar(cp) -> if (cp == 32) "␣" else "SP"
        Character.getType(cp) == Character.FORMAT.toInt() -> "FMT"
        Character.getType(cp) in 6..8 -> "◌$value"
        else -> value
    }
}

internal fun symbolAt(cp: Int) = Symbol(String(Character.toChars(cp)))

internal class BlockIndex(lines: Sequence<String>,val info: List<BlockInfo> = emptyList(),
                          val labels: Map<String,String> = emptyMap()) {
    // One compact string per run of consecutive codes. No per-character
    // Symbol objects and no repeated block names retained by the index.
    private data class Page(val start: Int,val block: String,val text: String)
    private var pages: List<Page>? = null
    private val lock = Mutex()
    // Warm once per open panel. Cancelling a query waiting on the index never
    // interrupts the prefetch or blocks a dispatcher thread.
    suspend fun prepare(open: () -> BufferedReader) { index(open) }
    private suspend fun index(open: () -> BufferedReader): List<Page> = lock.withLock {
        pages?.let { return@withLock it }
        val context = currentCoroutineContext()
        val output = ArrayList<Page>()
        var start = 0
        var size = 0
        var block = ""
        val text = StringBuilder()
        fun flush() {
            if (size > 0) output.add(Page(start,block.lowercase(),text.toString()))
            text.setLength(0)
            size = 0
        }
        open().useLines { rows ->
            for (line in rows) {
                if (size % 128 == 0) context.ensureActive()
                val first = line.indexOf('\t')
                val last = line.indexOf('\t',first+1)
                val cp = line.substring(first+1,last).toInt(16)
                if (cp != start+size || size >= 256 || first != block.length || !line.startsWith(block)) {
                    flush()
                    start = cp
                    block = line.substring(0,first)
                }
                text.append(line.substring(last+1).lowercase()).append('\n')
                size++
            }
        }
        flush()
        pages = output
        output
    }

    suspend fun findNames(q: String,accept: (String) -> Boolean,open: () -> BufferedReader): List<Symbol> {
        val context = currentCoroutineContext()
        val query = Query(q)
        val hits = RankedSymbols()
        for (page in index(open)) {
            context.ensureActive()
            val byBlock = query.anchor in page.block
            var match = if (byBlock) 0 else page.text.indexOf(query.anchor)
            var pos = 0
            var cp = page.start
            while (match >= 0 && pos < page.text.length) {
                val end = page.text.indexOf('\n',pos)
                if (match < end) {
                    if (!byBlock) match = page.text.indexOf(query.anchor,end+1)
                    val name = page.text.substring(pos,end)
                    val value = String(Character.toChars(cp))
                    val rank = query.rank(page.block+"\t"+name,labels[value].orEmpty())
                    if (rank >= 0 && accept(value)) hits.add(rank,Symbol(value,name))
                }
                pos = end+1
                cp++
            }
        }
        return hits.list()
    }

    private val blocks = lines.associate { row ->
        row.substringBefore('\t') to row.substringAfter('\t').split(',').map {
            it.substringBefore('-').toInt()..it.substringAfter('-').toInt()
        }
    }
    val titles = blocks.keys.toList()
    fun symbols(name: String): List<Symbol> {
        val ranges = blocks[name].orEmpty()
        // Including large CJK blocks, only construct strings for requested cells.
        return object : AbstractList<Symbol>() {
            override val size = ranges.sumOf { it.last-it.first+1 }
            override fun get(index: Int): Symbol {
                require(index in indices)
                var i = index
                for (range in ranges) {
                    val n = range.last-range.first+1
                    if (i < n) return symbolAt(range.first+i)
                    i -= n
                }
                throw IndexOutOfBoundsException()
            }
        }
    }
    fun inBlock(name: String,value: String) = value.codePointCount(0,value.length) == 1 &&
        blocks[name].orEmpty().any { value.codePointAt(0) in it }
    fun contains(cp: Int) = blocks.values.any { ranges -> ranges.any { cp in it } }
}

internal val arrows = linkedMapOf("Обычные" to "←↑→↓↔↕↖↗↘↙⇄➔➜➤",
    "Двойные" to "⇐⇑⇒⇓⇔⇕⇖⇗⇘⇙⇇⇈⇉⇊","Изогнутые" to "↩↪↶↷↺↻⤴⤵↰↱↲↳","Дополнительные" to "←↑→↓↔↕↖↗↘↙↚↛↜↝↞↟↠↡↢↣↤↥↦↧↨↩↪↫↬↭↮↯↰↱↲↳↴↵↶↷↸↹↺↻↼↽↾↿⇀⇁⇂⇃⇄⇅⇆⇇⇈⇉⇊⇋⇌⇍⇎⇏⇐⇑⇒⇓⇔⇕⇖⇗⇘⇙⇚⇛⇜⇝⇞⇟⇠⇡⇢⇣⇤⇥⇦⇧⇨⇩⇪⇫⇬⇭⇮⇯⇰⇱⇲⇳⇴⇵⇶⇷⇸⇹⇺⇻⇼⇽⇾⇿⟰⟱⟲⟳⟴⟵⟶⟷⟸⟹⟺⟻⟼⟽⟾⟿")
internal val quickGroups = linkedMapOf("Декор" to "✧✿♡♪✦❀♥♫☀☾❦✩✪☯⚑✓✗",
    "Стрелки" to arrows.values.joinToString(""),"Математика" to "±∞√≠","Фигуры" to "★●◇☆♠♣♥♦",
    "Типографика" to "«»—…","Линии и рамки" to "┼┌─║","Валюты" to "₽€¥£",
    "Алфавиты" to "ΩҒӒÉ")
internal fun symbolsOf(text: String) = text.codePoints().toArray().distinct().map(::symbolAt)

internal suspend fun BlockIndex.search(raw: String, partial: suspend (List<Symbol>) -> Unit = {},
                                       emoji: EmojiIndex? = null,accept: (String) -> Boolean = { true },
                                       open: () -> BufferedReader): List<Symbol> {
    emoji?.sequence(raw)?.let { return if (accept(it.value)) listOf(it) else emptyList() }
    val q = raw.trim().lowercase()
    if (q.isEmpty()) return emptyList()
    val number = code(q.takeIf { it.startsWith("u+") || it.startsWith("0x") || it.length >= 4 }.orEmpty())
    val hits = linkedMapOf<Int,Symbol>()
    fun add(cp: Int) {
        val item = symbolAt(cp)
        if (accept(item.value)) hits[cp] = item
    }
    if (number != null && (contains(number) || number in invisibleSigns)) add(number)
    if (q.startsWith("u+") || q.startsWith("0x")) return hits.values.toList()
    if (raw.trim().codePointCount(0,raw.trim().length) == 1) {
        val cp = raw.trim().codePointAt(0)
        if (contains(cp) || cp in invisibleSigns) add(cp)
        if (cp > 0xffff || !Character.isLetterOrDigit(cp)) return hits.values.toList()
    }
    for ((cp,abbr) in invisibleSigns) if (q.equals(abbr,true)) add(cp)
    val presets = when (q) {
        "звезда","звезды","звёзды","star" -> "★☆✦✧✩✪✫✬✭✮✯✰✴✵✶✷✸✹"
        "цветок","flower" -> "✿❀❁❃⚘"
        "сердце","heart" -> "♥♡❤❥"
        "стрелка","стрелки","arrow" -> quickGroups.getValue("Стрелки")
        else -> quickGroups[q.replaceFirstChar { it.uppercase() }].orEmpty()
    }
    for (ch in presets) add(ch.code)
    if (hits.isNotEmpty()) partial(hits.values.toList())
    val names = findNames(q,accept,open)
    return (hits.values + names).distinctBy { it.value }.take(500)
}

// Assigned characters from catalog/unicode.tsv, grouped for quick access.
internal val symbolFilters = mapOf(
    "Декор" to mapOf(
        "Цветы" to "✿❀❁✾✽✼❃❋⚘❊❉❈❇✻✺✹✵✤✥⁕ꕤꕥ",
        "Сердца" to "♥♡❤❥❦❧❣☙",
        "Музыка" to "♪♫♬♩♭♮♯𝄀𝄁𝄂𝄃𝄄𝄅𝄆𝄇𝄈𝄉𝄊𝄋𝄌𝄍𝄎𝄏𝄐𝄑𝄒𝄓𝄔𝄕𝄖𝄗𝄘𝄙𝄚𝄛𝄜𝄝𝄞𝄟𝄠𝄡𝄢𝄣𝄤𝄥𝄦𝄩𝄪𝄫𝄬𝄭𝄮𝄯𝄰𝄱𝄲𝄳𝄴𝄵𝄶𝄷𝄸𝄹𝄺𝄻𝄼𝄽𝄾𝄿𝅀𝅁𝅂𝅃𝅄𝅅𝅆𝅇𝅈𝅉𝅊𝅋𝅌𝅍𝅎𝅏𝅐𝅑𝅒𝅓𝅔𝅕𝅖𝅗𝅘𝅙𝅚𝅛𝅜𝅝𝅗𝅥𝅘𝅥𝅘𝅥𝅮𝅘𝅥𝅯𝅘𝅥𝅰𝅘𝅥𝅱𝅘𝅥𝅲𝆃𝆄𝆌𝆍𝆎𝆏𝆐𝆑𝆒𝆓𝆔𝆕𝆖𝆗𝆘𝆙𝆚𝆛𝆜𝆝𝆞𝆟𝆠𝆡𝆢𝆣𝆤𝆥𝆦𝆧𝆨𝆩",
        "Звёзды" to "★☆☀☾✡✢✣✤✥✦✧✨✩✪✫✬✭✮✯✰✱✲✳✴✵✶✷✸✹✺✻✼✽✾✿❀❁❂❃❄❅❆❇❈❉❊❋",
        "Орнаменты" to "❖❗❘❙❚❛❜❝❞❟❠❡❢❣❤❥❦❧🙐🙑🙒🙓🙔🙕🙖🙗🙘🙙🙚🙛🙜🙝🙞🙟🙠🙡🙢🙣🙤🙥🙦🙧🙨🙩🙪🙫🙬🙭🙮🙯🙰🙱🙲🙳🙴🙵🙶🙷🙸🙹🙺🙻🙼🙽🙾🙿",
        "Метки" to "☯⚑✓✗✔✘☐☑☒☛☞☜☚☝☟",
    ),
    "Стрелки" to arrows,
    "Математика" to mapOf(
        "Операции" to "±×÷√∑∫∂∆∏−∓∛∐∔∕∖∗∘∙∜∝∞∟∠∡∢∣∤∥∦∧∨∩∪∬∭∮∯∰∱∲∳⨀⨁⨂⨃⨄⨅⨆⨇⨈⨉⨊⨋⨌⨍⨎⨏⨐⨑⨒⨓⨔⨕⨖⨗⨘⨙⨚⨛⨜⨝⨞⨟⨠⨡⨢⨣⨤⨥⨦⨧⨨⨩⨪⨫⨬⨭⨮⨯⨰⨱⨲⨳⨴⨵⨶⨷⨸⨹⨺⨻⨼⨽⨾",
        "Сравнение" to "∴∵∶∷∸∹∺∻∼∽∾∿≀≁≂≃≄≅≆≇≈≉≊≋≌≍≎≏≐≑≒≓≔≕≖≗≘≙≚≛≜≝≞≟≠≡≢≣≤≥≦≧≨≩≪≫≬≭≮≯≰≱≲≳≴≵≶≷≸≹≺≻≼≽≾≿⊀⊁",
        "Логика" to "∧∨¬∀∁∂∃∄∅∆∇∈∉∊∋∌∍∎⊂⊃⊄⊅⊆⊇⊈⊉⊊⊋⊌⊍⊎⊏⊐⊑⊒⊓⊔⊕⊖⊗⊘⊙⊚⊛⊜⊝⊞⊟⊠⊡⊢⊣⊤⊥⊦⊧⊨⊩⊪⊫⊬⊭⊮⊯",
        "Индексы" to "¹²³⁰ⁱ⁴⁵⁶⁷⁸⁹⁺⁻⁼⁽⁾ⁿ₀₁₂₃₄₅₆₇₈₉₊₋₌₍₎ₐₑₒₓₔₕₖₗₘₙₚₛₜ",
        "Геометрия" to "∞π∠⊥∥∡∢∟∝∣∤∦∴∵∼∽⊿△∇",
    ),
    "Фигуры" to mapOf(
        "Круги" to "○◌◍◎●◐◑◒◓◔◕◖◗◘◙◚◛◜◝◞◟◠◡",
        "Углы" to "■□▢▣▤▥▦▧▨▩▪▫▬▭▮▯▰▱▲△▴▵▶▷▸▹►▻▼▽▾▿◀◁◂◃◄◅◆◇◈◉◊◢◣◤◥◦◧◨◩◪◫◬◭◮◯◰◱◲◳◴◵◶◷◸◹◺◻◼◽◾◿",
        "Масти" to "♠♣♥♦♤♧♡♢♔♕♖♗♘♙♚♛♜♝♞♟",
        "Звёзды" to "★☆✡✪✰✢✣✤✥✦✧✨✩✫✬✭✮✯✱✲✳✴",
    ),
    "Типографика" to mapOf(
        "Кавычки" to "«»„“”‘’‹›‚‛‟❛❜❝❞❮❯「」『』《》",
        "Пунктуация" to "—–…•†‡¡¿‽‐‑‒―‖‗‘’‚‛“”„‟‣․‥‧‰‱′″‴‵‶‷‸‹›※‼‾‿⁀⁁⁂⁃⁄⁅⁆⁇⁈⁉⁊⁋⁌⁍⁎⁏⁐⁑⁒⁓⁔⁕⁖⁗⁘⁙⁚⁛⁜⁝⁞",
        "Обозначения" to "§©®™№‰¶°℀℁ℂ℃℄℅℆ℇ℈℉ℊℋℌℍℎℏℐℑℒℓ℔ℕ℗℘ℙℚℛℜℝ℞℟℠℡℣ℤ℥Ω℧ℨ℩KÅℬℭ℮ℯℰℱℲℳℴℵℶℷℸℹ℺℻ℼℽℾℿ⅀⅁⅂⅃⅄ⅅⅆⅇⅈⅉ⅊⅋⅌⅍ⅎ⅏",
        "Скобки" to "❨❩❪❫❬❭❮❯❰❱❲❳❴❵⟦⟧⟨⟩⟪⟫⟬⟭⟮⟯",
    ),
    "Линии и рамки" to mapOf(
        "Одинарные" to "─━│┃┄┅┆┇┈┉┊┋┌┍┎┏┐┑┒┓└┕┖┗┘┙┚┛├┝┞┟┠┡┢┣┤┥┦┧┨┩┪┫┬┭┮┯┰┱┲┳┴┵┶┷┸┹┺┻┼┽┾┿╀╁╂╃╄╅╆╇╈╉╊╋╌╍╎╏",
        "Двойные" to "═║╒╓╔╕╖╗╘╙╚╛╜╝╞╟╠╡╢╣╤╥╦╧╨╩╪╫╬",
        "Углы" to "╭╮╯╰╱╲╳╴╵╶╷╸╹╺╻╼╽╾╿",
        "Заливка" to "▀▁▂▃▄▅▆▇█▉▊▋▌▍▎▏▐░▒▓▔▕▖▗▘▙▚▛▜▝▞▟",
    ),
    "Валюты" to mapOf(
        "Европа" to "₽€£₴₺₾₼₣₤₧₶₠₯₰",
        "Азия" to "¥₸₹₩฿₫₮₪₨₱৳៛₭₼₺؋﷼⃁",
        "Америка" to "\$¢₡₲₢₳₱",
        "Африка" to "₦₵£",
        "Океания" to "\$¢£",
        "Биткоин" to "₿",
        "Знаки валют" to "₠₡₢₣₤₥₦₧₨₩₪₫€₭₮₯₰₱₲₳₴₵₶₷₸₹₺₻₼₽₾₿⃀⃁",
    ),
    "Алфавиты" to mapOf(
        "Кириллица" to "ҐґЄєІіЇїЎўЂЃЅЈЉЊЋЌЍЏѐёђѓѕјљњћќѝџѠѡѢѣѤѥѦѧѨѩѪѫѬѭѮѯѰѱѲѳѴѵѶѷѸѹѺѻѼѽѾѿҀҁҊҋҌҍҎҏҒғҔҕҖҗҘҙҚқҜҝҞҟҠҡҢңҤҥҦҧҨҩҪҫҬҭҮүҰұҲҳҴҵҶҷҸҹҺһҼҽҾҿӀӁӂӃӄӅӆӇӈӉӊӋӌӍӎӏӐӑӒӓӔӕӖӗӘәӚӛӜӝӞӟӠӡӢӣӤӥӦӧӨөӪӫӬӭӮӯӰӱӲӳӴӵӶӷӸӹӺӻӼӽӾӿԀԁԂԃԄԅԆԇԈԉԊԋԌԍԎԏԐԑԒԓԔԕԖԗԘԙԚԛԜԝԞԟԠԡԢԣԤԥԦԧԨԩԪԫԬԭԮԯ",
        "Латиница" to "ÀÁÂÃÄÅÆÇÈÉÊËÌÍÎÏÐÑÒÓÔÕÖØÙÚÛÜÝÞßàáâãäåæçèéêëìíîïðñòóôõöøùúûüýþÿĀāĂăĄąĆćĈĉĊċČčĎďĐđĒēĔĕĖėĘęĚěĜĝĞğĠġĢģĤĥĦħĨĩĪīĬĭĮįİıĲĳĴĵĶķĸĹĺĻļĽľĿŀŁłŃńŅņŇňŉŊŋŌōŎŏŐőŒœŔŕŖŗŘřŚśŜŝŞşŠšŢţŤťŦŧŨũŪūŬŭŮůŰűŲųŴŵŶŷŸŹźŻżŽžſ",
        "Греческий" to "ΑΒΓΔΕΖΗΘΙΚΛΜΝΞΟΠΡΣΤΥΦΧΨΩΪΫάέήίΰαβγδεζηθικλμνξοπρςστυφχψωϊϋόύώ",
        "Армянский" to "ԱԲԳԴԵԶԷԸԹԺԻԼԽԾԿՀՁՂՃՄՅՆՇՈՉՊՋՌՍՎՏՐՑՒՓՔՕՖաբգդեզէըթժիլխծկհձղճմյնշոչպջռսվտրցւփքօֆև",
        "Грузинский" to "აბგდევზთიკლმნოპჟრსტუფქღყშჩცძწჭხჯჰჱჲჳჴჵჶჷჸჹჺ",
        "Иврит" to "אבגדהוזחטיךכלםמןנסעףפץצקרשת",
        "Арабский" to "ءآأؤإئابةتثجحخدذرزسشصضطظعغفقكلمنهوىي",
        "Хирагана" to "ぁあぃいぅうぇえぉおかがきぎくぐけげこごさざしじすずせぜそぞただちぢっつづてでとどなにぬねのはばぱひびぴふぶぷへべぺほぼぽまみむめもゃやゅゆょよらりるれろゎわゐゑをんゔゕゖ",
    ),
)

internal val moods = buildMap<String,List<String>> {
    fun mood(title: String,eyes: String,mouths: String,vararg originals: String) {
        put(title,originals.toList() + eyes.flatMap { eye -> mouths.map { "($eye$it$eye)" } })
    }
    mood("Радость","＾^≧◕ᵔ⌒✧","▽∀ᴗω‿","(◕‿◕)","(≧▽≦)","(✿◠‿◠)","♪(๑ᴖ◡ᴖ๑)♪","(￣▽￣)ノ")
    mood("Любовь","♥♡❤ღ❥ෆ","▽ω‿ᴗз³","(｡♥‿♥｡)","(づ￣ ³￣)づ","(づ｡◕‿‿◕｡)づ")
    mood("Грусть","ಥ╥T；இㅠó","﹏_︵дヘ","(ಥ﹏ಥ)","｡ﾟ(ﾟ´Д｀ﾟ)ﾟ｡")
    mood("Злость","ಠ눈ò╬≖｀益","益皿Дへд","(ง'̀-'́)ง","(╯°□°）╯︵ ┻━┻")
    mood("Удивление","°⊙◎〇O☉ʘ","口Ддo□","(・_・;)","Σ(°ロ°)")
    mood("Ирония","¬￢￣≖˘•눈","‿ᴗωз▽","(¬‿¬)","¯\\_(ツ)_/¯","(⌐■_■)","(•̀ᴗ•́)و")
    mood("Сон","－ー˘ᵕ∪-￣","﹏_o。︿","(－ω－) zzZ")
    mood("Умиление","◕•ᵔ^✧=●","ᴥﻌㅅꈊェ","ʕ•ᴥ•ʔ","(ᵔᴥᵔ)")
}.mapValues { it.value.distinct() }

private val moodTags = mapOf(
    "Радость" to "улыбка веселье смех happy joy smile laugh",
    "Любовь" to "сердце поцелуй обнимашки love heart kiss hug",
    "Грусть" to "слезы печаль плач грустный sad cry tears",
    "Злость" to "гнев ярость злой angry rage mad",
    "Удивление" to "шок испуг удивлён surprise shock wow",
    "Ирония" to "сарказм хм ухмылка irony sarcasm shrug smirk",
    "Сон" to "спать усталость sleep sleepy tired",
    "Умиление" to "кот котик милый мишка cute cat bear"
)
internal fun kaomojiResults(group: String,raw: String): List<Symbol> {
    val q = raw.trim().lowercase().replace('ё','е')
    return moods.entries.filter { group == ALL_EMOJI || it.key == group }.flatMap { (title,items) ->
        val words = (title+" "+moodTags.getValue(title)).lowercase().replace('ё','е').split(' ')
        items.mapNotNull { value ->
            val rank = when {
                q.isEmpty() || raw.trim() == value -> 0
                q in words -> 1
                words.any { it.startsWith(q) } || value.startsWith(q,true) -> 2
                value.contains(q,true) || words.any { q in it } -> 3
                else -> return@mapNotNull null
            }
            rank to Symbol(value,title)
        }
    }.sortedBy { it.first }.map { it.second }.distinctBy { it.value }
}

// CLDR covers emoji and a subset of the Unicode catalog. Keep a separate
// Russian description for frequent text symbols that lack CLDR annotations.
internal fun symbolDescription(value: String,labels: Map<String,String>,block: String?): String? {
    labels[value.replace("\uFE0F","").replace("\uFE0E","")]?.let { return it.replaceFirstChar { c -> c.uppercase() } }
    if (value.codePointCount(0,value.length) != 1) return null
    return when (value) {
        "✩" -> "Белая звезда с утолщённым контуром"
        "✦" -> "Чёрная четырёхконечная звезда"
        "✧" -> "Белая четырёхконечная звезда"
        "✿" -> "Чёрный цветок"
        "❀" -> "Белый цветок"
        "★" -> "Чёрная звезда"
        "☆" -> "Контурная звезда"
        "♥" -> "Чёрное сердце"
        "♡" -> "Контурное сердце"
        "✓" -> "Галочка"
        "✗" -> "Крестик"
        "♫" -> "Две соединённые восьмые ноты"
        "♪" -> "Восьмая нота"
        "⇐" -> "Двойная стрелка влево"
        "⇒" -> "Двойная стрелка вправо"
        "⇔" -> "Двойная двусторонняя стрелка"
        " " -> "Пробел"
        "\u200B" -> "Пробел нулевой ширины"
        "\u200D" -> "Соединитель нулевой ширины"
        "\u200C" -> "Разделитель нулевой ширины"
        else -> {
            val kind = when (Character.getType(value.codePointAt(0))) {
                1 -> "Заглавная буква"
                2 -> "Строчная буква"
                in 3..5 -> "Буква"
                in 6..8 -> "Комбинируемый знак"
                9 -> "Цифра"
                12 -> "Пробельный знак"
                16 -> "Управляющий знак"
                in 20..24 -> "Знак пунктуации"
                25 -> "Математический знак"
                26 -> "Знак валюты"
                else -> "Символ"
            }
            block?.let { "$kind · $it" }
        }
    }
}

internal val kaomojiValues = moods.values.flatten().toSet()

internal fun matchesPersonal(value: String,emoji: Boolean,index: EmojiIndex) =
    value.isNotEmpty() && (index.contains(value) || value in kaomojiValues) == emoji
