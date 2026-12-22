package dev.neki

internal const val LEARNED_WORD_LIMIT = 512

internal fun learnableWord(word: String): Boolean =
    word.length in 3..32 && (word.all { it in 'a'..'z' } || word.all { it in 'а'..'я' || it == 'ё' })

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
