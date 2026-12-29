package dev.neki

// Check the current DataStore snapshot, even if the dialog was opened earlier.
internal fun Set<String>.storePersonalWord(old: String?, value: String): Set<String> {
    if (value.length !in 1..64 || !value.all(Char::isLetter) || old != null && old !in this ||
        any { it != old && it.equals(value,true) }) return this
    return if (old == null) this + value else mapTo(linkedSetOf()) { if (it == old) value else it }
}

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

internal fun learnedPatternCount(entries: Set<String>) =
    entries.count { (it.substringBefore(':').toIntOrNull() ?: 0) >= 2 }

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

// Learn only a pair of competing spellings after a successful manual
// replacement. Reversing the choice removes the old preference immediately.
internal fun learnChoice(entries: Set<String>,language: Language,from: String,to: String): Set<String> {
    if (from.length !in 2..24 || to.length !in 2..24 || from.equals(to,true) ||
        !language.accepts(from) || !language.accepts(to)) return entries
    val reverse = ":${language.code}:${to.lowercase()}:${from.lowercase()}"
    val old = entries.firstOrNull { it.endsWith(reverse) }
    return learnPair(if (old == null) entries else entries-old,language,from,to)
}

internal fun nextWords(entries: Set<String>, language: Language): Map<String,List<String>> =
    continuationIndex(language,entries)

// Each store has a distinct key length (one to four words). Build one
// lookup table without copying the preceding maps for each extra word.
internal fun continuationIndex(language: Language,vararg stores: Set<String>): Map<String,List<String>> {
    if (stores.all { it.isEmpty() }) return emptyMap()
    val prefix = "${language.code}:"
    val result = LinkedHashMap<String,MutableList<String>>()
    for (entries in stores) {
        if (entries.isEmpty()) continue
        for (record in ranked(entries)) {
            if (!record.startsWith(prefix)) continue
            val split = record.indexOf(':',prefix.length)
            if (split <= prefix.length || split == record.lastIndex) continue
            val key = record.substring(prefix.length,split)
            result.getOrPut(key) { ArrayList(1) }.add(record.substring(split+1))
        }
    }
    return result
}

// Context is constructed only from words completed by the user in this session.
// Never reconstruct it from pasted text or the editor's surrounding text.
internal data class LearningContext(val last: String, val previous: String? = null, val third: String? = null,
                                    val fourth: String? = null) {
    fun advance(word: String) = LearningContext(word,last,previous,third)
}

internal fun learnFiveWords(entries: Set<String>,language: Language,context: LearningContext,
                            word: String): Set<String> {
    val first = context.fourth ?: return entries
    val second = context.third ?: return entries
    val third = context.previous ?: return entries
    val parts = listOf(first,second,third,context.last,word)
    if (parts.any { it.length !in 1..32 || !language.accepts(it) }) return entries
    val prefix = "$first $second $third ${context.last}".lowercase()
    return increment(entries,"${language.code}:$prefix:${word.lowercase()}")
}

internal fun learnLongPhrase(entries: Set<String>,language: Language,context: LearningContext,
                             word: String): Set<String> {
    val first = context.third ?: return entries
    val second = context.previous ?: return entries
    val parts = listOf(first,second,context.last,word)
    if (parts.any { it.length !in 1..32 || !language.accepts(it) }) return entries
    return increment(entries,"${language.code}:${first.lowercase()} ${second.lowercase()} ${context.last.lowercase()}:${word.lowercase()}")
}

internal fun learnPhrase(entries: Set<String>, language: Language, context: LearningContext,
                         word: String): Set<String> {
    val first = context.previous ?: return entries
    val second = context.last
    if (listOf(first,second,word).any { it.length !in 1..32 || !language.accepts(it) }) return entries
    return increment(entries,"${language.code}:${first.lowercase()} ${second.lowercase()}:${word.lowercase()}")
}

private fun rejectionKey(language: Language, original: String, replacement: String) =
    "${language.code}:${original.lowercase()}:${replacement.lowercase()}"

internal fun learnRejection(entries: Set<String>, language: Language, original: String,
                            replacement: String): Set<String> {
    if (original.length !in 2..32 || replacement.length !in 2..64) return entries
    if ('-' in replacement) {
        // Only remember joins the keyboard can produce. Never store arbitrary phrases.
        if (language != Language.RU) return entries
        val raw = original.lowercase()
        val joined = replacement.lowercase()
        val recognized = RussianParticles.spellings[raw.replace(" ","")] == joined &&
            (raw == joined.replace("-","") || raw == joined.replace('-', ' '))
        if (!recognized && !(raw == "всетаки" && joined == "всё-таки")) return entries
    } else if (!language.accepts(original) || !replacement.all { it.isLetter() || it == ' ' }) return entries
    val key = rejectionKey(language,original,replacement)
    return if ("2:$key" in entries) entries else increment(entries,key)
}

internal fun rejectedTwice(entries: Set<String>, language: Language, original: String,
                           replacement: String) =
    entries.isNotEmpty() && "2:${rejectionKey(language,original,replacement)}" in entries
