package dev.neki

internal const val LEARNED_WORD_LIMIT = 512

internal fun learnableWord(word: String): Boolean =
    word.length in 3..32 && Language.entries.any { it.accepts(word) }

internal fun learnWord(entries: Set<String>, raw: String): Set<String> {
    val word = raw.lowercase()
    if (!learnableWord(word)) return entries
    val seen = "1:$word"
    val learned = "2:$word"
    if (learned in entries) return entries
    if (seen in entries) return entries - seen + learned
    // Keep established words when the list is full. Replace a one-off word
    // so a new repeated word can still qualify.
    val retained = if (entries.size >= LEARNED_WORD_LIMIT) {
        val oneOff = entries.firstOrNull { it.startsWith("1:") } ?: return entries
        entries - oneOff
    } else entries
    return retained + seen
}

internal fun learnedEntries(entries: Set<String>): Set<String> = entries.asSequence()
    .filter { it.startsWith("2:") }
    .map { it.substring(2) }
    .filter(::learnableWord)
    .toSet()

// Only pairs of two manually completed words are counted. Require a repeat before suggesting.
internal fun learnPair(entries: Set<String>, language: Language, left: String, right: String): Set<String> {
    if (left.length !in 1..32 || right.length !in 2..32 ||
        !language.accepts(left) || !language.accepts(right)) return entries
    val key = "${language.code}:${left.lowercase()}:${right.lowercase()}"
    if ("2:$key" in entries) return entries
    if ("1:$key" in entries) return entries - "1:$key" + "2:$key"
    if (entries.size < LEARNED_WORD_LIMIT) return entries + "1:$key"
    val replace = entries.firstOrNull { it.startsWith("1:") } ?: return entries
    return entries - replace + "1:$key"
}

internal fun nextWords(entries: Set<String>, language: Language): Map<String,List<String>> {
    val prefix = "2:${language.code}:"
    return entries.asSequence()
        .filter { it.startsWith(prefix) }
        .map { it.substring(prefix.length) }
        .groupBy({ it.substringBefore(':') },{ it.substringAfter(':') })
}
