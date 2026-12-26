package dev.neki

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.random.Random

internal val macroData = stringPreferencesKey("macros")
internal val calculate = booleanPreferencesKey("calculator")
internal data class InlineOffer(val suffix: String, val label: String, val macro: Macro? = null)
internal data class Expansion(val text: String, val cursor: Int?)

internal data class Macro(
    val command: String, val name: String, val body: String, val category: String = "",
    val pinned: Boolean = false, val auto: Boolean = false
) {
    fun error(): String? = when {
        !commandPattern.matches(command) -> "После / введите от 1 до 32 букв, цифр или знаков _"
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
        private val commandPattern = Regex("/[\\p{L}0-9_]{1,32}")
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

internal fun macroOffers(text: String, macros: List<Macro>): List<InlineOffer> {
    if (macros.isEmpty()) return emptyList()
    val slash = text.lastIndexOf('/')
    if (slash < 0 || text.length - slash > 33 || (slash > 0 && !text[slash-1].isWhitespace())) return emptyList()
    val prefix = text.substring(slash)
    return macros.asSequence().filter { it.command.startsWith(prefix,true) }
        .sortedByDescending { it.command.equals(prefix,true) }.take(3)
        .map { InlineOffer(prefix,it.name,it) }.toList()
}
