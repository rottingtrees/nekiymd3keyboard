package dev.neki

internal const val LEARNED_WORD_LIMIT = 512

internal fun learnableWord(word: String): Boolean =
    word.length in 3..32 && Language.entries.any { it.accepts(word) }

// Keep the existing count:key format. A tie retains the stored order.
private fun increment(entries: Set<String>, key: String): Set<String> {
    val suffix = ":$key"
    val old = entries.firstOrNull { it.endsWith(suffix) }
    val count = old?.substringBefore(':')?.toIntOrNull() ?: 0
    if (count >= 999) return entries
    val remove = old ?: if (entries.size >= LEARNED_WORD_LIMIT) {
        entries.firstOrNull { it.startsWith("1:") } ?: return entries
    } else null
    val retained = if (remove == null) entries else entries - remove
    return retained + "${count+1}:$key"
}

private fun ranked(entries: Set<String>) = entries.asSequence()
    .mapNotNull { entry ->
        val count = entry.substringBefore(':').toIntOrNull() ?: return@mapNotNull null
        if (count < 2) null else count to entry.substringAfter(':')
    }
    .sortedByDescending { it.first }
    .map { it.second }

internal fun learnWord(entries: Set<String>, raw: String): Set<String> {
    val word = raw.lowercase()
    return if (learnableWord(word)) increment(entries,word) else entries
}

internal fun learnedEntries(entries: Set<String>): Set<String> =
    ranked(entries).filter(::learnableWord).toSet()

internal fun learnPair(entries: Set<String>, language: Language, left: String, right: String): Set<String> {
    if (left.length !in 1..32 || right.length !in 2..32 ||
        !language.accepts(left) || !language.accepts(right)) return entries
    return increment(entries,"${language.code}:${left.lowercase()}:${right.lowercase()}")
}

internal fun nextWords(entries: Set<String>, language: Language): Map<String,List<String>> {
    val prefix = "${language.code}:"
    return ranked(entries).filter { it.startsWith(prefix) }
        .map { it.substring(prefix.length) }
        .groupBy({ it.substringBefore(':') },{ it.substringAfter(':') })
}
