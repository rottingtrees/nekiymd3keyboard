package dev.neki

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.random.Random

internal data class InlineOffer(val suffix: String, val label: String, val macro: Macro? = null, val tail: String = "",
                                val punctuation: Correction? = null)
internal data class Expansion(val text: String, val cursor: Int?)

internal data class Macro(
    val command: String, val name: String, val body: String, val category: String = "",
    val pinned: Boolean = false, val auto: Boolean = false
) {
    fun matchesQuery(raw: String,filter: String = ""): Boolean = (filter.isEmpty() || category == filter) && raw.trim().split(' ').all { term ->
        command.contains(term,true) || name.contains(term,true) || body.contains(term,true) || category.contains(term,true)
    }

    fun error(): String? = when {
        !commandPattern.matches(command) -> "Допустимы буквы, цифры и _. Длина команды от 1 до 32 символов без учёта / в начале"
        name.isBlank() || name.length > 48 -> "Введите название до 48 символов"
        category.length > 32 -> "Категория до 32 символов"
        body.isEmpty() || body.length > 4096 -> "Введите шаблон до 4096 символов"
        body.indexOf("{cursor}") != body.lastIndexOf("{cursor}") -> "Оставьте один {cursor}"
        token.findAll(body).any { it.value.startsWith("{random:") &&
            it.groupValues[1].toLong() > it.groupValues[2].toLong() } -> "Начало диапазона больше конца"
        auto && "{clipboard}" in body -> "Для буфера доступна только вставка по нажатию"
        else -> null
    }

    fun expand(now: LocalDateTime = LocalDateTime.now(), clipboard: () -> String?): Expansion? {
        val out = StringBuilder()
        var cursor: Int? = null
        var start = 0
        val clip by lazy(clipboard)
        for (match in token.findAll(body)) {
            out.append(body,start,match.range.first)
            when (match.value) {
                "{date}" -> out.append(now.format(date))
                "{time}" -> out.append(now.format(time))
                "{cursor}" -> cursor = out.length
                "{clipboard}" -> out.append(clip?.takeIf { it.isNotEmpty() } ?: return null)
                else -> {
                    val low = match.groupValues[1].toLong()
                    val high = match.groupValues[2].toLong()
                    if (high < low) return null
                    out.append(Random.nextLong(low,high+1))
                }
            }
            start = match.range.last + 1
        }
        out.append(body,start,body.length)
        return Expansion(out.toString(),cursor)
    }

    companion object {
        private val commandPattern = Regex("/?[\\p{L}0-9_]{1,32}")
        private val token = Regex("""\{(?:date|time|cursor|clipboard|random:(-?\d{1,9})-(-?\d{1,9}))\}""")
        private val date = DateTimeFormatter.ofPattern("dd.MM.yyyy")
        private val time = DateTimeFormatter.ofPattern("HH:mm")

        fun encode(items: List<Macro>) = JSONArray().apply {
            for (m in items) put(JSONObject().put("command",m.command).put("name",m.name)
                .put("body",m.body).put("category",m.category).put("pinned",m.pinned).put("auto",m.auto))
        }.toString()

        fun decode(raw: String?): List<Macro> {
            if (raw == null) return emptyList()
            val array = JSONArray(raw)
            require(array.length() <= 100)
            val seen = mutableSetOf<String>()
            return List(array.length()) { i ->
                val obj = array.getJSONObject(i)
                Macro(obj.getString("command"),obj.getString("name"),obj.getString("body"),
                    obj.getString("category"),obj.get("pinned") as Boolean,obj.get("auto") as Boolean)
                    .also { require(it.error() == null && seen.add(it.command.lowercase())) }
            }
        }
    }
}

// Index once when settings change. Ordinary words never lose suggestions
// to prefixes of a bare abbreviation. Slash commands retain prefix search.
internal class MacroCatalog(macros: List<Macro>) {
    val items = macros.sortedByDescending { it.pinned }
    private val slash = items.filter { it.command.startsWith('/') }
    private val bare = items.filterNot { it.command.startsWith('/') }.associateBy { it.command.lowercase() }

    fun offers(text: String): List<InlineOffer> {
        if (items.isEmpty() || text.isEmpty() || text.last().isWhitespace()) return emptyList()
        var start = text.length
        while (start > 0 && !text[start-1].isWhitespace()) {
            if (text.length-start == 33) return emptyList()
            start--
        }
        if (text[start] != '/') {
            if (bare.isEmpty()) return emptyList()
            val word = text.substring(start)
            val exact = bare[word.lowercase()] ?: return emptyList()
            return listOf(InlineOffer(word,exact.name,exact))
        }
        val prefix = text.substring(start)
        return slash.asSequence().filter { it.command.startsWith(prefix,true) }
            .sortedByDescending { it.command.equals(prefix,true) }.take(3)
            .map { InlineOffer(prefix,it.name,it) }.toList()
    }
}

// The input field can change after a suggestion was displayed. Check both
// boundaries again against the editor immediately before replacing anything.
internal fun matchesCommand(before: String, after: Char?, cursor: Int, suffix: String): Boolean {
    if (suffix.isEmpty() || !before.endsWith(suffix) || after?.isWhitespace() == false) return false
    val start = before.length - suffix.length
    return if (start == 0) cursor < 0 || cursor == suffix.length else before[start-1].isWhitespace()
}

// This record lives for one edit, in the current field only. Clipboard
// expansions never create one. Lengths are UTF-16 units as in InputConnection.
internal data class MacroUndo(
    val command: String, val anchor: String, val replacement: String, val caret: Int, val position: Int
) {
    val beforeLength get() = anchor.length + caret
    val afterLength get() = replacement.length - caret

    fun matches(before: String, after: String, cursor: Int): Boolean =
        (position < 0 || cursor < 0 || cursor == position) &&
        before == anchor + replacement.take(caret) && after == replacement.drop(caret)
}
