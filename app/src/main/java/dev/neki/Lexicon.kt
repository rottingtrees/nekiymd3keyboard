package dev.neki

// All bundled word lists are unique and ordered by frequency. Only the few
// preferred completions can overlap the source. Keep their leading position.
internal fun commonWords(language: Language, source: String): List<String> {
    val preferred = when (language) {
        Language.RU -> linkedSetOf("привет","приветствую","спасибо","пожалуйста",
            "хорошо","клавиатура","сегодня","завтра")
        Language.EN -> linkedSetOf("hello","thanks","please","keyboard")
        else -> error("No common lexicon for ${language.code}")
    }
    val result = ArrayList<String>(60_000 + preferred.size)
    result.addAll(preferred)
    var start = 0
    while (start < source.length) {
        val separator = source.indexOf(' ',start)
        val end = if (separator < 0) source.length else separator
        if (end > start) {
            val word = source.substring(start,end)
            if (word !in preferred) result.add(word)
        }
        start = end + 1
    }
    return result
}

internal fun readPredictions(lines: Sequence<String>): Map<String,List<String>> =
    lines.filter { it.isNotBlank() }.associate { line ->
        line.substringBefore(' ') to line.substringAfter(' ').split(' ')
    }
