package dev.neki

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.BufferedReader

internal val tones = listOf("","🏻","🏼","🏽","🏾","🏿")
internal val modifiers = Regex("[🏻-🏿]")
internal data class Symbol(val value: String,val name: String = "")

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

internal class EmojiIndex(lines: Sequence<String>) {
    private class Entry(val group: String,val symbol: Symbol,val text: String) {
        val tone = symbol.value.toneIndex()
        val family = symbol.value.family()
    }
    private val rows = lines.map { line ->
        val (group,value,name) = line.split('\t',limit = 3)
        Entry(group,Symbol(value,name),line.lowercase())
    }.toList()
    private val families = rows.groupBy { it.family }
    private val byValue = rows.associateBy { it.symbol.value }
    private fun Entry.matches(tone: Int) = tone == 6 || this.tone == tone ||
        (this.tone == 0 && families[family]?.none { it.tone == tone } == true)

    fun variants(value: String): List<Symbol> {
        val entry = byValue[value] ?: return emptyList()
        val options = families[entry.family].orEmpty().filter { it.tone >= 0 }
            .distinctBy { it.tone }.sortedBy { it.tone }
        return if (entry.tone < 0 || options.size < 2) emptyList() else options.map { it.symbol }
    }
    fun sections(tone: Int) = rows.asSequence().filter { it.matches(tone) }
        .groupBy({ it.group },{ it.symbol }).map { Section(it.key,it.value) }

    fun search(raw: String,tone: Int): List<Symbol> {
        val q = raw.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val cp = code(q)
        val terms = q.split(' ').filter { it.isNotBlank() }
        val exact = byValue[q]?.symbol
        val hits = ArrayList<Symbol>()
        if (exact != null) hits.add(exact)
        for (row in rows) {
            if (row.symbol == exact) continue
            if (cp == row.symbol.value.codePointAt(0) ||
                row.matches(tone) && terms.all { it in row.text }) hits.add(row.symbol)
            if (hits.size == 500) break
        }
        return hits
    }
}

internal fun symbolAt(cp: Int) = Symbol(String(Character.toChars(cp)))

internal class BlockIndex(lines: Sequence<String>) {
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
    fun contains(cp: Int) = blocks.values.any { ranges -> ranges.any { cp in it } }
}

internal val arrows = linkedMapOf("Обычные" to "←↑→↓↔↕↖↗↘↙⇄➔➜➤",
    "Двойные" to "⇐⇑⇒⇓⇔⇕⇖⇗⇘⇙⇇⇈⇉⇊","Изогнутые" to "↩↪↶↷↺↻⤴⤵↰↱↲↳")
internal val quickGroups = linkedMapOf("Декор" to "✧✿♡♪✦❀♥♫☀☾❦✩✪☯⚑✓✗",
    "Стрелки" to arrows.values.joinToString(""),"Математика" to "±∞√≠","Фигуры" to "★●◇☆♠♣♥♦",
    "Типографика" to "«»—…","Линии и рамки" to "┼┌─║","Валюты" to "₽€¥£",
    "Алфавиты" to "ΩαΒΔΓΘΛΞΠΣΦΨβγδεζηθικλμνξοπρςστυφχψωABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyzАБВГДЕЁЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯ")
internal fun symbolsOf(text: String) = text.codePoints().toArray().distinct().map(::symbolAt)

internal suspend fun BlockIndex.search(raw: String, partial: suspend (List<Symbol>) -> Unit = {}, open: () -> BufferedReader): List<Symbol> {
    val q = raw.trim().lowercase()
    if (q.isEmpty()) return emptyList()
    val number = code(q)
    val hits = linkedMapOf<Int,Symbol>()
    if (number != null && contains(number)) hits[number] = symbolAt(number)
    if (q.startsWith("u+") || q.startsWith("0x")) return hits.values.toList()
    if (raw.trim().codePointCount(0,raw.trim().length) == 1) {
        val cp = raw.trim().codePointAt(0)
        if (contains(cp)) hits[cp] = symbolAt(cp)
        if (cp > 0xffff || !Character.isLetterOrDigit(cp)) return hits.values.toList()
    }
    val presets = when (q) {
        "звезда","звезды","звёзды","star" -> "★☆✦✧✩✪✫✬✭✮✯✰✴✵✶✷✸✹"
        "сердце","heart" -> "♥♡❤❥"
        "стрелка","стрелки","arrow" -> quickGroups.getValue("Стрелки")
        else -> quickGroups[q.replaceFirstChar { it.uppercase() }].orEmpty()
    }
    for (ch in presets) hits[ch.code] = Symbol(ch.toString())
    if (hits.isNotEmpty()) partial(hits.values.toList())
    val terms = q.split(' ').filter { it.isNotBlank() }
    val context = currentCoroutineContext()
    open().useLines { lines ->
        for ((i,line) in lines.withIndex()) {
            if (i % 256 == 0) context.ensureActive()
            if (!terms.all { line.contains(it,true) }) continue
            val first = line.indexOf('\t')+1
            val end = line.indexOf('\t',first)
            val cp = line.substring(first,end).toInt(16)
            hits[cp] = Symbol(String(Character.toChars(cp)),line.substring(end+1))
            if (hits.size == 8 || hits.size == 24) partial(hits.values.toList())
            if (hits.size >= 500) break
        }
    }
    return hits.values.toList()
}
