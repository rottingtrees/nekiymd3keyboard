package dev.neki

interface Dictionary {
    fun complete(prefix: String): List<String>
    fun correct(word: String): String?
}

// Swipe paths contain letters only. Keep punctuation out of the geometry
// and restore it after ranking, using the same spellings as typed input.
internal object RussianParticles {
    private val bases = ("кто кого кому кем что чего чему чем чём где куда откуда когда " +
        "как почему зачем отчего сколько скольких скольким сколькими " +
        "какой какая какое какие какого какому каким каком какую каких какими " +
        "чей чья чьё чье чьи чьего чьей чьему чьим чьём чьем чью чьих чьими").split(' ')
    private val particles = listOf("то","либо","нибудь")
    val compounds = listOf("из-за","из-под","кое-кто","кое-что","кое-где","кое-как",
        "кое-кого","кое-кому","кое-чем","по-русски","по-английски","всё-таки","все-таки")
    val spellings = buildMap {
        for (word in compounds) put(word.replace("-",""),if (word == "все-таки") "всё-таки" else word)
        for (base in bases) for (part in particles) put(base + part,"$base-$part")
    }

    // A swipe on е cannot distinguish е and ё. Prefer чьё and чьём,
    // but keep the instrumental чем as the default without a preposition.
    val swipe = buildMap {
        for ((path,word) in spellings) if ('ё' !in path) put(path,word)
        for (base in listOf("чьё","чьём")) for (part in particles) {
            put(base.replace('ё','е') + part,"$base-$part")
        }
    }

    fun separated(before: String, part: String): String? {
        if (part !in particles || !before.endsWith(' ')) return null
        val stem = before.dropLast(1)
        val base = stem.takeLastWhile(Char::isLetter)
        if (base.isEmpty() || !canCorrect(stem,base) || base.drop(1).any(Char::isUpperCase)) return null
        if (base.lowercase() !in bases) return null
        return base
    }
}

// Only the public word list is shared. Personal entries belong to the IME instance.
class WordIndex(words: List<String>,val layout: LetterLayout? = null,
                val predictions: Map<String,List<String>> = emptyMap()) {
    val rank: Map<String,Int> = HashMap<String,Int>(words.size*4/3+1).apply {
        words.forEachIndexed { i, word -> put(word,i) }
    }
    private val alphabet = layout?.language?.alphabet.orEmpty()
    private val codes = IntArray((alphabet.maxOfOrNull { it.code } ?: -1) + 1) { -1 }.also { table ->
        alphabet.forEachIndexed { i,c -> table[c.code] = i }
    }

    // Reuse a slot for each letter, keeping the original iteration order
    // for swipe tie-breaking. Mixed dictionaries use the general path.
    private inline fun groupLetters(words: List<String>,letter: (String) -> Char): Map<Char,List<String>> {
        if (alphabet.isEmpty()) return words.groupBy(letter)
        val slots = arrayOfNulls<ArrayList<String>>(alphabet.length)
        val result = LinkedHashMap<Char,List<String>>()
        for (word in words) {
            val c = letter(word)
            val index = codes.getOrNull(c.code) ?: -1
            if (index < 0) return words.groupBy(letter)
            val group = slots[index] ?: ArrayList<String>().also {
                slots[index] = it
                result[c] = it
            }
            group.add(word)
        }
        return result
    }
    val byInitial = groupLetters(words) { it.first() }
    // Compute geometry on the dictionary loader thread. Store primitive
    // arrays per endpoint pair instead of a separate template for every word.
    internal class Bucket(val words: List<String>, ranks: Map<String,Int>,layout: LetterLayout?) {
        val length = FloatArray(words.size) { Glide.pathLength(words[it],layout) }
        val priority = FloatArray(words.size) {
            val rank = ranks[words[it]] ?: 30000
            0.20f * rank / (rank + 6000f)
        }
    }
    internal val byEndpoints = run {
        var latin = 0
        var russian = 0
        // Production indexes are per language. Only mixed indexes need separate ranks.
        val ranks = if (layout != null) rank else words.associateWith { if (it.first() in 'a'..'z') latin++ else russian++ }
        // Only enrich swipe buckets. Synthetic forms must not compete with
        // real words in the spelling or completion indexes.
        val extra = if (layout?.language == Language.RU) buildList {
            for (word in words) {
                if (word.length < 5 || !word.endsWith("ть") || word[word.length-3] !in "аяе") continue
                // Only selected -овать families have a predictable -уй.
                val stem = when {
                    word.endsWith("рисовать") || word.endsWith("пробовать") ||
                        word.endsWith("использовать") -> word.dropLast(5) + "у"
                    word.endsWith("ывать") || word.endsWith("ивать") ||
                        word.endsWith("минать") -> word.dropLast(2)
                    else -> word.dropLast(2).takeIf { it + "ет" in rank } ?: continue
                }
                for (ending in listOf("й","йте")) {
                    val form = stem + ending
                    if (form !in rank) add(form)
                }
            }
            for (path in RussianParticles.swipe.keys) {
                // The curated stem list includes rare cases missing from the
                // frequency list. Keep one swipe candidate per е/ё path.
                if (path !in rank) add(path)
            }
        }.groupBy { it.first() } else emptyMap()
        byInitial.mapValues { (initial,original) ->
            val group = extra[initial]?.let { original + it } ?: original
            groupLetters(group) { it.last() }.mapValues { (_,bucket) -> Bucket(bucket,ranks,layout) }
        }
    }
    // Dense slots avoid boxing two integer keys per word. Keep exact keys
    // for mixed dictionaries and characters outside the active alphabet.
    private fun slot(word: String, i: Int): Int {
        if (word.length < 2) return 0
        val first = codes.getOrNull(word[i].code) ?: -1
        val last = codes.getOrNull(word[i+1].code) ?: -1
        return if (first < 0 || last < 0) -1 else 1 + first * alphabet.length + last
    }

    // Most candidates in a common suffix bucket have the wrong length.
    // Only large buckets get a byte per word to skip those string reads.
    private class Candidates(capacity: Int) : ArrayList<String>(capacity) {
        val lengths = if (capacity >= 128) ByteArray(capacity) else null
        fun append(word: String) {
            lengths?.set(size,word.length.coerceAtMost(127).toByte())
            add(word)
        }
    }

    private inner class Pairs(words: List<String>,val suffix: Boolean) {
        private val groups = arrayOfNulls<Candidates>(1 + alphabet.length * alphabet.length)
        private val other = HashMap<Int,MutableList<String>>()
        private fun offset(word: String) = if (suffix) word.length-2 else 0
        private fun pair(word: String,i: Int) = (word[i].code shl 16) or word[i+1].code

        init {
            val counts = IntArray(groups.size)
            for (word in words) {
                val k = slot(word,offset(word))
                if (k >= 0) counts[k]++
            }
            for (i in counts.indices) if (counts[i] > 0) groups[i] = Candidates(counts[i])
            for (word in words) {
                val i = offset(word)
                val k = slot(word,i)
                if (k >= 0) groups[k]!!.append(word)
                else other.getOrPut(pair(word,i)) { ArrayList() }.add(word)
            }
        }

        operator fun get(word: String): List<String> {
            val i = offset(word)
            val k = slot(word,i)
            return if (k >= 0) groups[k].orEmpty() else other[pair(word,i)].orEmpty()
        }
    }

    private val byPair = Pairs(words,false)
    private val byEnding = Pairs(words,true)
    internal fun visitEdits(key: String,visit: (String,Boolean) -> Boolean) {
        fun scan(list: List<String>,prefix: Boolean): Boolean {
            val lengths = (list as? Candidates)?.lengths
            if (lengths == null || key.length >= 126) {
                for (word in list) if (!visit(word,prefix)) return false
            } else {
                for (i in lengths.indices) {
                    if (lengths[i] - key.length in -1..1 && !visit(list[i],prefix)) return false
                }
            }
            return true
        }
        if (scan(starting(key),true)) scan(ending(key),false)
    }
    // A normal pair bucket already guarantees the first two lowercase
    // letters. Compare only the remaining prefix, preserving rank order.
    internal inline fun completions(group: List<String>,key: String,prefix: String,add: (String) -> Boolean) {
        val skip = if (key.length >= 2 && prefix.length == key.length) 2 else 0
        for (word in group) {
            if (word.length < prefix.length) continue
            if (word.regionMatches(skip,prefix,skip,prefix.length-skip,true) && !add(word)) break
        }
    }
    internal fun starting(key: String) = byPair[key]
    internal fun ending(key: String) = byEnding[key]
    val frequent = buildSet {
        var latin = 0
        var cyrillic = 0
        for (word in words) {
            if (layout != null && latin == 1500) break
            val order = if (layout != null || word.first() in 'a'..'z') latin++ else cyrillic++
            if (order < 1500) add(word)
        }
    }
}

class LocalDictionary(private val index: WordIndex, private val pairedIndex: WordIndex? = null) : Dictionary {
    private val paired = pairedIndex?.let { LocalDictionary(it) }
    constructor(words: List<String>): this(WordIndex(words))
    private val language = index.layout?.language
    @Volatile var conversion: LayoutConversion? = null
    @Volatile var swipeChoices: Map<String,List<String>> = emptyMap()
    @Volatile var typedChoices: Map<String,List<String>> = emptyMap()
    @Volatile var learnedNext: Map<String,List<String>> = emptyMap()
    private fun neighbour(a: Char,b: Char) = index.layout?.near(a,b) ?: (b in adjacent[a].orEmpty())
    private val rank get() = index.rank
    private class PersonalWords(words: Set<String>) {
        val spelling = words.associateBy { it.lowercase() }
        val byInitial = spelling.keys.filter { it.isNotEmpty() }.groupBy { it.first() }
    }
    @Volatile private var saved = PersonalWords(emptySet())
    private val personalIndex get() = saved.spelling
    var personal: Set<String>
        get() = personalIndex.values.toSet()
        set(value) { saved = PersonalWords(value) }
    @Volatile var learned: Set<String> = emptySet()
    // Share immutable word indexes, never personal entries or learned pairs.
    internal val builtIn by lazy { LocalDictionary(index,pairedIndex).also { it.conversion = conversion } }

    fun publicGlide(trace: List<Knot>, ru: Boolean) =
        Glide.decode(trace,ru,index,emptySet()).firstOrNull()?.let { swipeSpelling(it) }

    private fun swipeSpelling(word: String) = if (language == Language.RU)
        RussianParticles.swipe[word] ?: word else word

    fun glide(trace: List<Knot>, ru: Boolean, before: String): List<String> {
        val context = before.substringAfterLast('\n').trimEnd()
        val previous = context.takeLastWhile(Char::isLetter).lowercase()
        val next = if (previous.isEmpty()) emptyList() else continuations(previous,context).predictions
        val local = personalIndex
        val known = learned
        val result = Glide.decode(trace,ru,index,local.keys,known,next,index.predictions[previous].orEmpty(),swipeChoices)
        if (local.isEmpty() && (language != Language.RU || result.none { it in RussianParticles.spellings })) return result
        return result.map { local[it] ?: if (it in known) it else swipeSpelling(it) }
    }
    val ready get() = index.rank.isNotEmpty()
    private fun matchCase(word: String, prefix: String) = when {
        prefix.length > 1 && prefix.all { it.isUpperCase() } -> word.uppercase()
        prefix.first().isUpperCase() -> word.replaceFirstChar { it.uppercase() }
        else -> word
    }

    // Only protect expressive spellings of familiar chat words. An extra
    // consonant inside an ordinary word should still go through spellcheck.
    private fun chatBase(key: String): String? {
        if (language != Language.RU || key.length !in 2..24) return null
        chatExpansions[key]?.let { return it }
        var i = 1
        while (i < key.length && key[i] != key[i-1]) i++
        if (i == key.length) return null
        val base = buildString(key.length) {
            append(key,0,i)
            while (i < key.length) {
                if (key[i] != key[i-1]) append(key[i])
                else if (key[i] !in "аеёиоуыэюя") {
                    // Repeated consonants are expressive only at the end.
                    while (i < key.length && key[i] == key[i-1]) i++
                    if (i < key.length) return null
                    break
                }
                i++
            }
        }
        // A stretched abbreviation still has its usual expansion. Keep it
        // advisory even if the dictionary finds a close, unrelated word.
        chatExpansions[base]?.let { return it }
        // Preserve the usual typo repair for a single doubled vowel in
        // the middle of a longer word, e.g. краасиво. A longer run or
        // emphasis on the final letter remains a deliberate spelling.
        if (base in longerChatWords) {
            return base.takeIf { key.last() == key[key.lastIndex-1] ||
                (2 until key.length).any { i -> key[i] == key[i-1] && key[i] == key[i-2] } }
        }
        if (base == "клас") return "класс".takeUnless { key == it }
        return base.takeIf { it in chatWords }
    }

    // Regular -ать/-ять/-еть verbs can have many forms absent from the
    // frequency list. Require a matching infinitive before vetoing a fix.
    private fun regularVerbForm(key: String): Boolean {
        if (key.length < 5) return false
        // A reflexive infinitive and a finite form can differ by just ь.
        // A dictionary neighbour alone cannot determine the grammatical role.
        if (key.endsWith("ться") && key.dropLast(3) + "ся" in rank) return true
        if (key.endsWith("тся") && key.dropLast(2) + "ься" in rank) return true
        val ending = when (key.last()) {
            'й','ю','л' -> 1
            'ь' -> if (key.endsWith("ешь")) 3 else return false
            'е' -> if (key.endsWith("йте") || key.endsWith("ете")) 3 else return false
            'т' -> if (key.endsWith("ют") || key.endsWith("ет")) 2 else return false
            'м' -> if (key.endsWith("ем")) 2 else return false
            'а','и','о' -> if (key[key.lastIndex-1] == 'л') 2 else return false
            else -> return false
        }
        val stem = key.length - ending
        return stem >= 3 && key[stem-1] in "аяе" && key.substring(0,stem) + "ть" in rank
    }

    // A close personal match is a choice, never an automatic replacement.
    private fun personalAlternative(key: String,entries: PersonalWords = saved): String? {
        if (entries.spelling.isEmpty() || key.length !in 4..18 || key in rank ||
            key in entries.spelling || key in learned) return null
        val group = entries.byInitial[key.first()] ?: return null
        val candidate = group.firstOrNull { it.length >= 4 && contextMatch(key,it) } ?: return null
        return entries.spelling[candidate]
    }

    fun automaticCorrection(word: String, level: Int = 1, before: String = word): String? =
        if (personalIndex.isNotEmpty() && word.length in 4..18 && personalAlternative(word.lowercase()) != null) null
        else automaticCorrection(word,level,before,null)

    private fun automaticCorrection(word: String, level: Int, before: String, next: Continuations?,
                                    edits: List<Pair<String,Edit>>? = null): String? {
        val fix = automaticCandidate(word,level,before,next,edits) ?: return null
        if (typedChoices.isEmpty()) return fix
        val preferred = preferredEdit(word.lowercase(),word,before)
        return fix.takeIf { preferred == null || preferred.equals(it,true) }
    }

    private fun automaticCandidate(word: String, level: Int, before: String, next: Continuations?,
                                    edits: List<Pair<String,Edit>>? = null): String? {
        if (word.length !in 2..24 || word.drop(1).any(Char::isUpperCase)) return null
        val key = word.lowercase()
        if (key in personalIndex || key in learned || pairedIndex?.rank?.containsKey(key) == true) return null
        if (language == Language.RU && level > 0) {
            RussianParticles.spellings[key]?.let { return if (canCorrect(before,word)) matchCase(it,word) else null }
        }
        if (language == Language.RU && (key in chatExpansions || RussianGrammar.advisorySpelling(key))) return null
        if (key.length == 2) return shortCorrection(key,word,level,before,next)
        if (key in rank && key !in safeTypos) return null
        if (language == Language.RU && key !in rank && (regularVerbForm(key) || chatBase(key) != null)) return null
        // A missing inflected form in the frequency list is not evidence
        // for changing a reflexive verb's gender or number.
        if ((language == Language.RU || language == null) && key.length >= 5 &&
            (key.endsWith("лось") || key.endsWith("лись") || key.endsWith("лась") || key.endsWith("лся"))) {
            val stem = key.dropLast(if (key.endsWith("лся")) 2 else 3)
            if (listOf("ось","ись","ась","ся").any { stem + it in rank }) return null
        }
        if (key !in rank) conversion?.convert(word)?.let { return it }
        if (level == 0) return if (key in fixes) correction(word,false) else null
        if ((language == Language.RU || language == Language.EN) && language.accepts(key)) {
            joinedPhrases[key]?.let { return matchCase(it,word) }
        }
        if (key !in rank && key.length in 3..18 && word.all(Char::isLetter) && before.length > word.length) {
            val options = next ?: run {
                val stem = before.dropLast(word.length).substringAfterLast('\n').trimEnd()
                val previous = stem.takeLastWhile(Char::isLetter).lowercase()
                if (previous.isEmpty()) noContext else continuations(previous,stem)
            }
            var match: String? = null
            for ((i,candidate) in options.words.withIndex()) {
                // A unique match in a longer phrase outranks generic word pairs.
                if (i == options.preferred && match != null) break
                // With three letters only recover an internal omission in a familiar phrase.
                if (key.length == 3 && (candidate.length != 4 || key.first() != candidate.first() ||
                    key.last() != candidate.last())) continue
                if (!contextMatch(key,candidate.lowercase())) continue
                if (match != null) {
                    match = null
                    break
                }
                match = candidate
            }
            if (match != null) return matchCase(match,word)
        }
        if (key !in rank && key.length in 4..20 && language != null &&
            (language == Language.EN || !language.latin) && language.accepts(key)) {
            if (language == Language.RU || language == Language.EN) {
                fixes[key]?.let { return matchCase(it,word) }
            }
            return singleEdit(key,level,edits)?.let { matchCase(it,word) }
        }
        if (key.length == 3 && key !in fixes) return shortCorrection(key,word,level,before,next)
        return correction(word,level == 2)
    }

    // No deletion/insertion guesses for tiny tokens. Even one missing letter
    // can turn an ordinary particle into a different, equally frequent word.
    private fun shortMatches(key: String): List<String> {
        val layout = index.layout ?: return emptyList()
        val candidates = shortWords[layout.language]?.get(key.length) ?: return emptyList()
        if (!layout.language.accepts(key) || key.all { it == key.first() }) return emptyList()
        return candidates.filter { it in rank && it != key && contextMatch(key,it) }
    }

    private fun shortCorrection(key: String, word: String, level: Int, before: String,
                                next: Continuations?): String? {
        if (level == 0 || !before.endsWith(word) || !canCorrect(before,word)) return null
        // The frequency list also contains lowercase forms of acronyms.
        val conversational = language == Language.RU && key == "нк"
        if ((key in rank && !conversational) || key in chatTokens) return null
        val matches = shortMatches(key)
        if (matches.isEmpty()) return null
        val previous = before.dropLast(word.length).trimEnd(' ').takeLastWhile(Char::isLetter).lowercase()
        val options = next?.words ?: if (previous.isEmpty()) emptyList()
            else continuations(previous,before.dropLast(word.length)).words
        val contextual = matches.singleOrNull { it in options }
        val choice = contextual ?: when {
            conversational && "ну" in matches -> "ну"
            // A clipped four-letter word can look like a mistyped particle.
            key.length == 3 && (index.starting(key).any { it.length == 4 && it.startsWith(key) } ||
                index.ending(key).any { it.length == 4 && it.endsWith(key) }) -> null
            matches.size == 1 -> matches.first()
            else -> null
        }
        return choice?.let { matchCase(it,word) }
    }

    // One edit preserves either the first or the last pair (except a
    // transposition in the middle of four letters, handled separately).
    private enum class Edit { EXTRA, MISSING, SWAP, NEAR }

    private fun scanEdits(key: String, cached: List<Pair<String,Edit>>? = null,
                          visit: (String,Edit) -> Boolean) {
        if (cached != null) {
            for ((candidate,edit) in cached) if (!visit(candidate,edit)) break
            return
        }
        fun consider(candidate: String, fromPrefix: Boolean): Boolean {
            val delta = candidate.length - key.length
            if (delta !in -1..1) return true
            // The prefix bucket already guarantees the first two letters.
            // Skip its duplicates in the suffix bucket only after the length check.
            if (!fromPrefix) {
                if (candidate[0] == key[0]) {
                    if (candidate[1] == key[1]) return true
                } else {
                    // A first-letter edit must realign immediately. Reject
                    // impossible suffix matches before comparing the tail.
                    when (delta) {
                        1 -> if (candidate[1] != key[0]) return true
                        -1 -> if (candidate[0] != key[1]) return true
                        else -> if (candidate[1] != key[1] && candidate[1] != key[0]) return true
                    }
                }
            }
            val end = minOf(key.length,candidate.length)
            var i = if (fromPrefix) 2 else 0
            while (i < end && candidate[i] == key[i]) i++
            val swapped = delta == 0 && i+1 < end && candidate[i] == key[i+1] &&
                candidate[i+1] == key[i] && key.regionMatches(i+2,candidate,i+2,end-i-2)
            val edit = when {
                swapped -> Edit.SWAP
                delta == 1 && candidate.regionMatches(i+1,key,i,end-i) -> Edit.MISSING
                delta == -1 && key.regionMatches(i+1,candidate,i,end-i) -> Edit.EXTRA
                delta == 0 && i < end && key.regionMatches(i+1,candidate,i+1,end-i-1) &&
                    neighbour(key[i],candidate[i]) -> Edit.NEAR
                else -> return true
            }
            return visit(candidate,edit)
        }
        if (key.length == 4 && key[1] != key[2]) {
            val swap = "" + key[0] + key[2] + key[1] + key[3]
            if (swap in rank && !visit(swap,Edit.SWAP)) return
        }
        index.visitEdits(key,::consider)
    }

    private fun singleEdit(key: String, level: Int, edits: List<Pair<String,Edit>>?): String? {
        var answer: String? = null
        var strongEdit = false
        var ambiguous = false
        scanEdits(key,edits) { candidate, edit ->
            // A second match makes the first one unsafe, even if it is rare.
            val unique = answer == null
            ambiguous = !unique
            answer = candidate
            strongEdit = edit == Edit.SWAP || edit == Edit.EXTRA
            unique
        }
        if (ambiguous) return null
        val match = answer ?: return doubleEdit(key,level)
        val order = rank.getValue(match)
        if (order >= (if (level == 2) 30000 else 12000)) return null
        if (match.length < 4 || key.length == 4 && order >= 1500) return null
        // Short substitutions and missing letters can be names or fragments.
        if (level == 1 && key.length < 7 && !strongEdit && match !in shortTargets) return null
        return match
    }

    // Only after ruling out every single edit. Reuse the swipe index to keep
    // the search local to words with the same first and last letters.
    private fun doubleEdit(key: String, level: Int): String? {
        if (key.length < 8) return null
        val bucket = index.byEndpoints[key.first()]?.get(key.last()) ?: return null
        var answer: String? = null
        for (word in bucket.words) {
            if (word.length !in key.length-1..key.length+1 || word.length < 8) continue
            if (!twoSlips(key,word,1,1,2) || word !in rank) continue
            if (answer != null) return null
            answer = word
        }
        return answer?.takeIf { rank.getValue(it) < (if (level == 2) 12000 else 5000) }
    }

    // Match two separated mistakes. Allow at most one missing or extra key.
    // Every other change must be an adjacent-key hit or swapped pair.
    private fun twoSlips(key: String, word: String, from: Int, start: Int, left: Int): Boolean {
        var i = from
        var j = start
        while (i < key.length && j < word.length && key[i] == word[j]) { i++; j++ }
        if (left == 0) return i == key.length && j == word.length
        if (i >= key.lastIndex || j >= word.lastIndex || left == 1 && i == from) return false
        val delta = (key.length-i) - (word.length-j)
        if (delta == 1 && twoSlips(key,word,i+1,j,left-1)) return true
        if (delta == -1 && twoSlips(key,word,i,j+1,left-1)) return true
        if (left == 1 && delta != 0) return false
        if (i+1 < key.lastIndex && j+1 < word.lastIndex &&
            key[i] == word[j+1] && key[i+1] == word[j] &&
            twoSlips(key,word,i+2,j+2,left-1)) return true
        return neighbour(key[i],word[j]) && twoSlips(key,word,i+1,j+1,left-1)
    }

    // A specific phrase or learned pair can disambiguate one nearby key,
    // transposition or internal omission. Never change a valid dictionary word.
    private fun contextMatch(key: String,candidate: String): Boolean {
        val delta = candidate.length - key.length
        if (delta !in -1..1) return false
        val end = minOf(key.length,candidate.length)
        var i = 0
        while (i < end && key[i] == candidate[i]) i++
        if (i == end) return false
        return when (delta) {
            1 -> i > 0 && key.regionMatches(i,candidate,i+1,end-i)
            -1 -> i > 0 && key.regionMatches(i+1,candidate,i,end-i)
            else -> (neighbour(key[i],candidate[i]) && key.regionMatches(i+1,candidate,i+1,end-i-1)) ||
                (i+1 < end && key[i] == candidate[i+1] && key[i+1] == candidate[i] &&
                    key.regionMatches(i+2,candidate,i+2,end-i-2))
        }
    }

    // A completion of a prefix is not an edit. Only learn close alternatives
    // explicitly picked for a word typed in full in this editor.
    internal fun typedEdit(from: String,to: String): Boolean =
        from.length in 4..18 && to.length in 4..18 && from.drop(1).none(Char::isUpperCase) &&
            language?.accepts(from) == true && language.accepts(to) &&
            contextMatch(from.lowercase(),to.lowercase())

    private fun preferredEdit(key: String,prefix: String,before: String): String? {
        val choice = typedChoices[key]?.firstOrNull() ?: return null
        if (key in personalIndex || key in learned || !canCorrect(before,prefix) ||
            prefix.drop(1).any(Char::isUpperCase)) return null
        return choice
    }

    override fun correct(word: String) = correction(word,allowNeighbour = true)

    private fun correction(word: String, allowNeighbour: Boolean): String? {
        if (word.length !in 3..20) return null
        val key = word.lowercase()
        if (key in personalIndex || key in learned || pairedIndex?.rank?.containsKey(key) == true) return null
        if (language == null || language == Language.RU || language == Language.EN) fixes[key]?.let {
            if (allowNeighbour || key !in rank || key in safeTypos) return matchCase(it,word)
        }
        if (key in rank || key.length < 5 || !word.all(Char::isLetter) ||
            word.drop(1).any(Char::isUpperCase)) return null
        return manualHint(word,key,collectEdits(key),allowNeighbour)
    }

    private fun collectEdits(key: String) = buildList<Pair<String,Edit>> {
        scanEdits(key) { candidate, edit -> add(candidate to edit) }
    }

    override fun complete(prefix: String) = suggest(prefix, predict = false).words

    fun suggest(before: String, predict: Boolean = true, autoCorrect: Boolean = false, level: Int = 1): Hints {
        val prefix = before.takeLastWhile(Char::isLetter)
        if (prefix.length > 64) return Hints()
        val end = before.length - prefix.length
        val predictHere = predict && end > 0 && before[end-1] == ' '
        // Both dictionaries use the same boundaries. Only language selection
        // may look across a newline, never next-word prediction.
        var stop = end
        var sameLine = true
        if (predictHere || paired != null) {
            while (stop > 0 && before[stop-1].isWhitespace()) {
                if (before[--stop] == '\n') sameLine = false
            }
        }
        var start = stop
        if (stop < end) while (start > 0 && before[start-1].isLetter()) start--
        val previous = if (start == stop) "" else before.substring(start,stop).lowercase()
        val contextWord = if (predictHere && sameLine) previous else ""
        val main = singleLanguage(before,prefix,contextWord,stop,predict,autoCorrect,level)
        val alternative = paired ?: return main
        if (prefix.length == 1 && language?.accepts(prefix) == true) return main
        if (prefix.isNotEmpty() && alternative.language?.accepts(prefix) != true) return main
        val foreign = previous.isNotEmpty() && previous !in rank && previous in alternative.rank
        if (prefix.isEmpty() && (!predict || previous.isEmpty())) return main
        val second = alternative.singleLanguage(before,prefix,contextWord,stop,predict,false,0)
        val completions = second.words.filter { it.startsWith(prefix,true) }
        if (completions.isEmpty()) return main
        val lead = foreign || (prefix.isNotEmpty() && language?.accepts(prefix) == false)
        val primary = if (lead) completions else main.words
        val secondary = if (lead) main.words else completions
        val result = (listOfNotNull(main.correction) + primary.take(2) + secondary + primary.drop(2))
            .distinctBy { it.lowercase() }.take(3)
        return Hints(result,prefix.isEmpty(),main.correction)
    }

    private fun singleLanguage(before: String,prefix: String,previous: String,end: Int,
                               predict: Boolean,autoCorrect: Boolean,level: Int): Hints {
        val key = prefix.lowercase()
        val context = when {
            previous.isNotEmpty() -> continuations(previous,before,end)
            predict && language == Language.RU && end > 0 && before[end-1] in '0'..'9' -> {
                val units = durationWords(before,before.length-prefix.length)
                if (units.isEmpty()) noContext else Continuations(emptyList(),personal = units)
            }
            else -> noContext
        }
        val next = context.predictions
        // Statistical and generic fallbacks only affect suggestions, never correction.
        val related = index.predictions[previous].orEmpty()
        val entries = saved
        val local = entries.spelling
        fun display(word: String) = if (local.isEmpty()) word else local[word.lowercase()] ?: word
        if (key.isEmpty()) {
            if (previous.isEmpty()) return Hints(next,nextWord = next.isNotEmpty())
            val options = linkedSetOf<String>()
            fun include(words: Iterable<String>) {
                for (word in words) {
                    if (options.size == 3) break
                    if (!word.equals(previous,true) && options.none { it.equals(word,true) }) options.add(display(word))
                }
            }
            include(next)
            include(related)
            if (language?.accepts(previous) == true) {
                include(learned)
                include(fallback[language].orEmpty())
            }
            return Hints(options.toList(), nextWord = options.isNotEmpty())
        }
        val common = if (key.length == 1) index.byInitial[key.first()] else index.starting(key)
        val result = mutableListOf<String>()
        fun add(word: String) {
            if (result.size < 3 && !word.equals(prefix,true) && result.none { it.equals(word,true) }) {
                result.add(matchCase(display(word),prefix))
            }
        }
        fun fill(words: Collection<String>) {
            for (word in words) {
                if (result.size >= 3) break
                if (word.startsWith(prefix,true)) add(word)
            }
        }
        // Only a suggestion lookup needs the complete list. A space pressed before
        // lookup finishes still takes the early-exit path on the input thread.
        val fuzzy = key.length in 4..18 && key !in rank && key !in local && key !in learned
        val edits = if (fuzzy && key !in fixes) collectEdits(key) else null
        val alternative = if (fuzzy) personalAlternative(key,entries) else null
        val automatic = if (autoCorrect && alternative == null) automaticCorrection(prefix,level,before,
            context.takeIf { predict && before.getOrNull(before.length-prefix.length-1) == ' ' },edits) else null
        val correction = automatic ?: if (edits == null) correct(prefix) else manualHint(prefix,key,edits)
        local[key]?.takeIf { it != prefix && it.any(Char::isUpperCase) }?.let { result.add(it) }
        preferredEdit(key,prefix,before)?.let { add(it) }
        alternative?.let { add(it) }
        automatic?.let { add(it) }
        if (key !in local && key !in learned) chatBase(key)?.let { add(it) }
        fill(context.personal)
        // A confirmed continuation also wins ties between personal entries.
        if (local.size > 1) for (candidate in next) {
            if (result.size == 3) break
            if (candidate in local && candidate.startsWith(key)) add(candidate)
        }
        fill(entries.byInitial[key.first()].orEmpty())
        fill(context.words)
        fill(related)
        fill(learned)
        correction?.let { add(it) }
        // For unknown words consider one insertion, deletion or keyboard
        // neighbour. Ambiguous matches are suggestions only.
        if (result.size < 3 && key.length in 2..3 && key !in local && key !in learned &&
            (key !in rank || key == "нк" || key.length == 2 && key !in index.frequent) &&
            prefix.drop(1).none(Char::isUpperCase)) {
            shortMatches(key).forEach(::add)
        }
        if (result.size < 3) index.completions(common.orEmpty(),key,prefix) {
            add(it)
            result.size < 3
        }
        if (fuzzy && automatic == null && result.size < 3) neighbours(key,next,edits).forEach(::add)
        // Include inflections with the same stem when full-prefix matches run out.
        if (predict && result.size < 3 && key.length in 4..24 && key in rank) {
            val stemLength = maxOf(3,key.length-2)
            for (candidate in common.orEmpty()) {
                if (result.size == 3) break
                if (candidate.regionMatches(0,key,0,stemLength)) add(candidate)
            }
        }
        return Hints(result, correction = automatic)
    }

    // Prefer transpositions and doubled keys, then
    // missing internal letters, then a frequent neighbour. Reuse the matches
    // already found instead of allocating every possible swapped string.
    private fun manualHint(prefix: String, key: String, edits: List<Pair<String,Edit>>,
                           allowNeighbour: Boolean = true): String? {
        if (edits.isEmpty() || key.length < 5 || pairedIndex?.rank?.containsKey(key) == true ||
            !prefix.all(Char::isLetter) || prefix.drop(1).any(Char::isUpperCase)) return null
        var best = 3
        var answer: String? = null
        for ((candidate,edit) in edits) {
            val priority = when (edit) {
                Edit.SWAP -> 0
                Edit.EXTRA -> {
                    var i = 0
                    while (i < candidate.length && candidate[i] == key[i]) i++
                    if (i == 0 || key[i] != key[i-1]) continue
                    0
                }
                Edit.MISSING -> {
                    if (key.length < 7 || key.first() != candidate.first() || key.last() != candidate.last()) continue
                    1
                }
                Edit.NEAR -> if (allowNeighbour && key.length >= 6) 2 else continue
            }
            if (priority < best) {
                best = priority
                answer = candidate
            } else if (priority == best && answer != candidate) answer = null
        }
        val match = answer ?: return null
        if ((best == 2 || !allowNeighbour) && match !in index.frequent) return null
        return matchCase(match,prefix)
    }

    private fun neighbours(key: String, next: List<String>, edits: List<Pair<String,Edit>>?): List<String> {
        if (edits?.isEmpty() == true) return emptyList()
        if (edits?.size == 1) return listOf(edits[0].first)
        val matches = mutableMapOf<String,Int>()
        scanEdits(key,edits) { candidate, edit ->
            val editCost = if (edit == Edit.SWAP || edit == Edit.NEAR) 0 else 500
            val boost = if (candidate in next) rank.size else 0
            matches[candidate] = rank.getValue(candidate) + editCost - boost
            true
        }
        return matches.keys.sortedBy { matches[it] }
    }

    private class Continuations(val words: List<String>, val preferred: Int = 0,
                                val personal: List<String> = emptyList()) {
        val predictions = when {
            personal.isEmpty() -> words
            words.isEmpty() -> personal
            else -> (personal + words).distinct()
        }
    }
    private val noContext = Continuations(emptyList())

    private fun continuations(previous: String, stem: String, limit: Int = stem.length): Continuations {
        var end = limit
        while (end > 0 && stem[end-1].isWhitespace()) end--
        var startOfSentence = end
        while (startOfSentence > 0 && stem[startOfSentence-1] !in ".!?…\n") startOfSentence--
        // Preserve the delimiter for canCorrect when a word immediately follows punctuation.
        val offset = (startOfSentence-1).coerceAtLeast(0)
        val context = stem.substring(offset,end).lowercase()
        // A word needs at least one code unit plus a separator between
        // neighbours. Keep offsets only, never cache the editor's text.
        val spans = IntArray(context.length + 1)
        var count = 0
        var pos = startOfSentence-offset
        while (pos < context.length) {
            val code = context.codePointAt(pos)
            val start = pos
            pos += Character.charCount(code)
            if (!Character.isLetter(code)) continue
            while (pos < context.length) {
                val letter = context.codePointAt(pos)
                if (!Character.isLetter(letter)) break
                pos += Character.charCount(letter)
            }
            spans[count++] = start
            spans[count++] = pos
        }
        val last = count / 2 - 1
        fun word(i: Int) = context.substring(spans[2*i],spans[2*i+1])
        fun matches(i: Int, value: String): Boolean {
            val start = spans[2*i]
            return spans[2*i+1]-start == value.length && context.regionMatches(start,value,0,value.length)
        }
        val predictions = localized[language] ?: phrases
        val history = learnedNext
        val learned = history[previous].orEmpty()
        val single = predictions[previous].orEmpty()
        // Normalizing expressive spelling helps prediction only. Keep it
        // out of the list used by automaticCorrection.
        val right = if (single.isEmpty() || last >= 1 || history.isNotEmpty()) chatBase(previous) else null
        val chat = if (single.isEmpty()) right?.let { predictions[it] } else null
        val familiar = if (right != null && history.isNotEmpty() && learned.isEmpty() && canCorrect(context,previous))
            history[right] else null
        if (last < 1 && learned.isEmpty()) return Continuations(single,personal = familiar ?: chat.orEmpty())
        val penultimate = if (last >= 1) word(last-1) else ""
        val pair = if (last >= 1) "${penultimate} $previous" else ""
        val triple = if (last >= 2) "${word(last-2)} ${penultimate} $previous" else ""
        // Expand chat spellings only for predictions, never for automatic edits.
        val normalized = if (language == Language.RU && last >= 1 && context.endsWith(pair) &&
            (history.isNotEmpty() || triple !in predictions && pair !in predictions)) {
            val left = chatBase(penultimate)
            if (left == null && right == null) null else "${left ?: penultimate} ${right ?: previous}"
        } else null
        val expanded = if (normalized != null && last >= 2 && context.endsWith(triple))
            "${word(last-2)} $normalized" else null
        val conversational = if (normalized != null && triple !in predictions && pair !in predictions)
            expanded?.let { predictions[it] } ?: predictions[normalized] else null
        val result = LinkedHashSet<String>()
        fun repeated(pairMatch: Boolean) {
            for (i in last-1 downTo 0) {
                if (!matches(i,previous) || (i > 0 && matches(i-1,penultimate)) != pairMatch) continue
                val candidate = word(i+1)
                if (candidate.length in 2..32 && sameAlphabet(previous,candidate)) result.add(candidate)
            }
        }
        // Punctuation can separate two clauses even on one line. A phrase
        // must be contiguous before it can influence spelling or swiping.
        val pairWords = if (last >= 1 && context.endsWith(pair) && canCorrect(context,pair)) predictions[pair] else null
        val specific = if (last >= 2 && context.endsWith(triple) && canCorrect(context,triple))
            predictions[triple] ?: pairWords else pairWords
        if (specific != null) result.addAll(specific)
        repeated(true)
        pairWords?.let { result.addAll(it) }
        result.addAll(learned)
        repeated(false)
        result.addAll(single)
        val options = result.toList()
        // A habitual completion may outrank a stock phrase in the strip, but
        // it must not introduce another automatic spelling correction.
        fun exactHabit(key: String) = if (context.endsWith(key) && canCorrect(context,key)) history[key] else null
        val longest = if (last >= 3 && history.isNotEmpty()) exactHabit("${word(last-3)} $triple") else null
        val longer = if (last >= 2) exactHabit(triple) else null
        val shorter = if (last >= 1) exactHabit(pair) else null
        // Case after в/на depends on movement versus location. Only rank
        // suggestions, and never bridge punctuation or an address boundary.
        val places = if (language == Language.RU && last >= 1 && previous in placeForms &&
            context.endsWith(pair) && canCorrect(context,pair)) {
            val verb = penultimate
            when (verb) {
                in motion -> placeForms.getValue(previous).first
                in location -> placeForms.getValue(previous).second
                else -> emptyList()
            }
        } else emptyList()
        // An exact habit wins. A familiar abbreviation may borrow a learned
        // continuation, but only for the strip, never to correct a spelling.
        val informal = if (normalized != null && history.isNotEmpty() && longer == null &&
            shorter == null && canCorrect(context,pair)) {
            val full = if (expanded != null && canCorrect(context,triple)) history[expanded] else null
            full ?: history[normalized]
        } else null
        val priority = when {
            longest != null -> (longest + longer.orEmpty() + shorter.orEmpty()).distinct()
            longer != null && shorter != null -> (longer + shorter).distinct()
            longer != null -> longer
            shorter != null -> shorter
            informal != null -> informal
            familiar != null -> familiar
            else -> conversational ?: if (options.isEmpty()) chat.orEmpty() else emptyList()
        }
        return Continuations(options,specific?.size ?: 0,
            if (places.isEmpty()) priority else (priority + places).distinct())
    }

    private fun sameAlphabet(first: String, second: String): Boolean =
        if (language != null) language.accepts(first) && language.accepts(second)
        else if (first.all { it in 'a'..'z' }) second.all { it in 'a'..'z' }
        else second.all { it in 'а'..'я' || it == 'ё' }

    private companion object {
        val chatExpansions = mapOf("прив" to "привет","щас" to "сейчас","спс" to "спасибо",
            "пж" to "пожалуйста","пжл" to "пожалуйста","норм" to "нормально",
            "пжлст" to "пожалуйста","крч" to "короче",
            "кст" to "кстати","кста" to "кстати","мб" to "может быть","сори" to "извини",
            "пасиб" to "спасибо","спасиб" to "спасибо","сенкс" to "спасибо",
            "спасибки" to "спасибо","пасибки" to "спасибо","сяп" to "спасибо",
            "плиз" to "пожалуйста","сорян" to "извини","здрасьте" to "здравствуйте",
            "дарова" to "привет","здарова" to "привет","лан" to "ладно",
            "ща" to "сейчас","щя" to "сейчас","седня" to "сегодня","сёдня" to "сегодня",
            "скока" to "сколько","нзч" to "не за что",
            "дратути" to "здравствуйте","покеда" to "пока","чутка" to "немного",
            "канеш" to "конечно","канешн" to "конечно","оч" to "очень",
            "пжста" to "пожалуйста","пжлста" to "пожалуйста","спсиб" to "спасибо",
            "всм" to "в смысле","имхо" to "по моему мнению","хз" to "не знаю",
            "чот" to "что-то","чота" to "что-то","чёта" to "что-то")
        val chatWords = setOf("ну","да","нет","ага","угу","ой","ах","ох","эх","ура","вау","ау",
            "привет","пока","спасибо","давай","круто","супер","точно","ладно","хорошо","люблю",
            "жду","хочу","как","дела","срочно","мда","окей","кайф","жесть","огонь","блин","ору")
        val longerChatWords = setOf("извини","отлично","реально","конечно","красиво","здорово",
            "пожалуйста","скучаю","домой","завтра","сейчас","обожаю","понимаю","согласна",
            "согласен","очень","капец","круть")
        val shortTargets = ("привет спасибо сегодня завтра сейчас хорошо пожалуйста почему когда " +
            "работа работает нормально просто правильно сделать можно нужно будет время всегда " +
            "потом потому вообще очень давай ничего конечно дякую привіт " +
            "добрий добре калі ласка дзякуй сәлем рақмет hello thanks please today " +
            "really right there would could should people about think great sorry always " +
            "before after because where going world").split(' ').toSet()
        val fixes = mapOf(
            "спсибо" to "спасибо", "спаибо" to "спасибо", "пажалуйста" to "пожалуйста",
            "сичас" to "сейчас", "вобще" to "вообще", "почиму" to "почему",
            "врятли" to "вряд ли", "врядли" to "вряд ли", "всетаки" to "всё-таки",
            "definatly" to "definitely", "thansk" to "thanks", "becasue" to "because",
            "probaly" to "probably", "diffrent" to "different", "occured" to "occurred",
            "привт" to "привет", "привкт" to "привет", "привеь" to "привет",
            "здраствуйте" to "здравствуйте", "канешно" to "конечно",
            "почемуто" to "почему-то", "потомучто" to "потому что", "незнаю" to "не знаю",
            "попробывать" to "попробовать", "будующий" to "будущий",
            "wierdly" to "weirdly", "becouse" to "because", "freind" to "friend",
            "realy" to "really", "wich" to "which",
            "пожайлуста" to "пожалуйста", "извеняюсь" to "извиняюсь", "вобщем" to "в общем",
            "помошь" to "помощь", "счасстье" to "счастье", "позжее" to "позже",
            "definitly" to "definitely", "tommorrow" to "tomorrow", "alot" to "a lot",
            "adress" to "address", "succesful" to "successful", "langauge" to "language",
            "здрвствуйте" to "здравствуйте", "здравствуте" to "здравствуйте",
            "пожалуйтса" to "пожалуйста", "превед" to "привет",
            "клавитура" to "клавиатура",
            "извените" to "извините", "сдесь" to "здесь", "вообщем" to "в общем",
            "definately" to "definitely", "seperate" to "separate", "wierd" to "weird",
            "mesage" to "message", "keybord" to "keyboard", "tahnk" to "thank",
            "превет" to "привет", "привте" to "привет", "првиет" to "привет",
            "спасбо" to "спасибо", "спосибо" to "спасибо", "спасибл" to "спасибо",
            "севодня" to "сегодня", "сегодян" to "сегодня", "завтро" to "завтра",
            "пожалуста" to "пожалуйста", "пожалуйсто" to "пожалуйста", "хоршо" to "хорошо",
            "сейчса" to "сейчас", "потмоу" to "потому",
            "teh" to "the", "helo" to "hello", "thnaks" to "thanks", "helllo" to "hello",
            "recieve" to "receive", "adn" to "and", "woudl" to "would", "tommorow" to "tomorrow",
            "becuase" to "because", "pleasr" to "please", "wiht" to "with", "wrold" to "world"
        )

        // Only explicit word boundaries. Splitting arbitrary dictionary pairs
        // would break names and compounds. Known and personal words win above.
        val joinedPhrases = listOf(
            "то есть", "как будто", "не смогу", "не хватает", "ты же", "я же",
            "как дела", "как ты", "как у тебя", "как у вас", "привет всем", "всем привет",
            "доброе утро", "добрый день", "добрый вечер", "спокойной ночи", "хорошего дня",
            "спасибо большое", "большое спасибо", "спасибо за", "до завтра", "до встречи",
            "до свидания", "не могу", "не хочу", "не буду", "не надо", "не знаю", "не работает",
            "я думаю", "я хочу", "я уже", "я сейчас", "я не знаю", "у меня", "у тебя", "у нас",
            "что делать", "что такое", "что ты", "во сколько", "мне кажется", "мне нужно",
            "с днем рождения", "с днём рождения", "с новым годом", "все хорошо", "всё хорошо",
            "good morning", "good evening", "good afternoon", "how are you", "how do you",
            "see you", "see you soon", "see you tomorrow", "on my way", "let me know",
            "thank you", "thank you for", "thanks for", "can you", "could you", "please send",
            "hello world", "hello there", "happy birthday", "happy new year", "have a good day",
            "I think", "I will", "I need", "I love you", "I am", "I have", "I want", "you are"
        ).associateBy { it.replace(" ","").lowercase() }

        val chatTokens = setOf("кек","лол","ага","угу","пж","пжл","спс","хз","мб","ок","чел","чё","щас",
            "lol","omg","idk","brb","thx","pls","ok","btw")
        val shortWords = mapOf(
            Language.RU to ("ну не ни да же ли бы уж то вот ещё еще аж как что где чем так нет тут там " +
                "на по из за от до во со об ко для без при под над про или но иль раз " +
                "он мы ты вы их её ее им ей те та ту это она оно они его ему мне нас вас кто все всё уже " +
                "вон ка де мол чай ан ой ах ох эх эй ого увы ибо " +
                "эту эти тот тем том той тех чья чей сам вам нам них ею был"),
            Language.EN to ("to of in on at by or as if so no up is it he we me my be do am us an go " +
                "the and but for not you she his her was are did has had can out how why who now too yes all our its any nor off may yet per via ago one two try get let")
        ).mapValues { (_,words) -> words.split(' ').distinct().groupBy { it.length } }

        val fallback = mapOf(
            Language.RU to "и в на не что", Language.EN to "the and to is for",
            Language.UK to "і в на не що", Language.BE to "і ў на не што",
            Language.KK to "және да мен үшін бұл", Language.DE to "und die der ist das",
            Language.FR to "et de la le pour", Language.ES to "y de la el que"
        ).mapValues { it.value.split(' ') }

        val localized = mapOf(
            Language.UK to "добрий:день ранок вечір|як:справи ти|будь:ласка|дуже:дякую добре|до:зустрічі завтра|гарного:дня вечора|я:хочу буду тебе",
            Language.BE to "добры:дзень вечар|як:справы ты|калі:ласка|вялікі:дзякуй|да:сустрэчы заўтра|я:хачу буду",
            Language.KK to "қайырлы:таң күн кеш|қалың:қалай|сәлеметсіз:бе|көп:рақмет|туған:күніңмен|мен:сені бүгін|жақсы:күн болсын",
            Language.DE to "guten:morgen tag abend|wie geht:es|wie:geht ist|ich:bin habe möchte|vielen:dank|bis:bald morgen|das:ist",
            Language.FR to "comment:ça allez|comment ça:va|ça:va marche|merci:beaucoup pour|je:suis vais veux|bonne:journée nuit|à:demain bientôt",
            Language.ES to "buenos:días|buenas:tardes noches|cómo:estás está|muchas:gracias|hasta:mañana luego|yo:soy quiero tengo|que:tal es"
        ).mapValues { (_,line) -> line.split('|').associate { it.substringBefore(':') to it.substringAfter(':').split(' ') } }
        val safeTypos = setOf("вобще","recieve","definately","seperate","occured",
            "helo","teh","adn","tahnk","thnaks","helllo","woudl","becuase",
            "превет","привте","првиет","спасбо","сегодян","сейчса","потмоу")
        val adjacent = buildMap<Char,String> {
            for (layout in listOf(listOf("йцукенгшщзх","фывапролджэ","ячсмитьбю"),
                listOf("qwertyuiop","asdfghjkl","zxcvbnm"))) {
                layout.forEachIndexed { y, row ->
                    row.forEachIndexed { x, ch ->
                        val center = x - row.length / 2.0
                        put(ch, buildString {
                            layout.forEachIndexed { yy, other ->
                                if (kotlin.math.abs(yy-y) <= 1) other.forEachIndexed { xx, c ->
                                    if (c != ch && kotlin.math.abs(xx - other.length / 2.0 - center) <= 1.0) append(c)
                                }
                            }
                        })
                    }
                }
            }
        }

        private val motion = setOf("иду","идёшь","идешь","идёт","идет","идём","идем","идут",
            "еду","едешь","едет","едем","едут","поеду","поедем","пойду","пойдём","пойдем")
        private val location = setOf("был","была","были","нахожусь","находится","находимся","сижу","сидим")
        private val placeForms = mapOf(
            "на" to (listOf("работу","встречу","учёбу") to listOf("работе","встрече","учёбе")),
            "в" to (listOf("школу","магазин","офис") to listOf("школе","магазине","офисе")))

        val phrases = """
            я уже почти:дома приехал закончила
            я буду дома:через вечером скоро
            я скоро буду:дома там готов
            я сейчас буду:дома там рядом
            давай завтра:встретимся созвонимся утром
            давай сегодня:вечером встретимся созвонимся
            когда будешь:дома свободен свободна
            напиши мне когда:приедешь сможешь освободишься
            у меня сегодня:выходной встреча много
            что у тебя:нового случилось сегодня
            как прошёл:день вечер экзамен
            как прошел:день вечер экзамен
            я думаю что:это можно нам
            пожалуйста:напиши пришли скажи
            кстати:ты я как
            see you tomorrow:morning afternoon evening
            спасибо за быстрый:ответ отклик
            спасибо за помощь:мне вам тебе
            до конца:недели дня месяца
            я буду на:связи работе месте
            я сейчас на:работе встрече улице
            я уже в:пути дороге офисе
            я буду через:минуту час полчаса
            во сколько будет:встреча начало
            у меня всё:хорошо отлично получилось
            у меня все:хорошо отлично получилось
            когда ты будешь:дома свободен свободна
            давай созвонимся:завтра вечером позже
            не забудь:пожалуйста позвонить написать
            на следующей:неделе остановке странице
            в ближайшее:время воскресенье
            в любом:случае месте
            see you next:week time month
            see you in:the a an
            thank you very:much
            have a nice:day weekend evening
            have a lovely:day weekend evening
            let me know:when if what
            as soon as:possible you i
            at the end:of
            i am looking:forward for
            looking forward to:seeing hearing meeting
            would you like:to some a
            can you please:send check help
            i will call:you back
            on the way:home to back
            by the end:of
            in the next:few couple week
            доброго времени:суток
            с днём:рождения
            с днем:рождения
            с новым:годом
            спасибо за вашу:помощь поддержку работу
            я сегодня:буду работаю дома
            хороших:выходных снов новостей
            во сколько ты:будешь придёшь сможешь
            всё в:порядке силе норме
            все в:порядке силе норме
            напиши мне:когда пожалуйста завтра
            подскажи пожалуйста:как где когда
            давай я:тебе помогу напишу
            добрый день:можно подскажите всем
            сейчас я:не буду могу
            happy new:year
            have a good:day night time
            thank you so:much
            i am going:to home
            i would like:to a some
            please let me:know
            i need:to help a
            what time:are is do
            how do you:do feel know
            good to:know see hear
            get back:to home
            i will get:back it
            как у тебя:дела настроение прошёл
            увидимся:завтра вечером позже
            до скорой:встречи
            не могу:сейчас говорить найти
            я на:работе месте связи
            я в:пути дороге магазине
            буду через:минуту час пять
            хорошего:дня вечера настроения
            добрый вечер:как всем
            thank you for:your the helping
            have a great:day time weekend
            on my way:home to back
            how are you:doing today feeling
            i will be:there back home
            i am on:my the
            привет:как всем тебе
            привет как:дела ты настроение
            давай встретимся:завтра сегодня вечером
            напомни:мне пожалуйста завтра
            как:дела ты это
            как у:тебя вас него
            у тебя:дела есть всё
            у меня:есть всё нет
            у:меня тебя нас
            что:ты это случилось
            что ты:делаешь думаешь хочешь
            где:ты вы можно
            когда:ты будет мы
            почему:ты бы не
            во:сколько время дворе
            во сколько:будет встречаемся завтра
            я:не уже буду
            я не:знаю могу хочу
            я тебя:люблю жду понял
            я уже:дома здесь еду
            я буду:дома ждать через
            мы:можем уже будем
            мне:нужно нравится кажется
            тебе:тоже нужно удобно
            ты:можешь уже где
            можете:пожалуйста прислать сказать
            можно:ли будет мне
            давай:завтра сегодня встретимся
            давайте:обсудим завтра попробуем
            сегодня:вечером утром будет
            завтра:утром вечером будет
            доброе:утро время дело
            добрый:день вечер человек
            спокойной:ночи смены работы
            спасибо:большое за тебе
            большое:спасибо значение дело
            спасибо за:помощь ответ информацию
            с:тобой вами ним
            по:поводу дороге работе
            в:этом Москве городе
            на:работе связи месте
            до:встречи завтра свидания
            через:минуту час пять
            всё:хорошо нормально понятно
            очень:хорошо приятно нравится
            не:знаю могу будет
            потому:что как
            если:что ты будет
            хорошо:спасибо давай тогда
            сейчас:буду отправлю посмотрю
            буду:ждать дома рад
            позвони:мне пожалуйста когда
            напиши:мне пожалуйста когда
            hello:world there everyone
            i would:like love prefer
            would you:like please mind
            let us:know go see
            on my:way phone own
            i need:to help a
            nice to:meet see hear
            hi:there how everyone
            how:are do much
            how are:you things we
            how do:you we they
            what:is are do
            what are:you we they
            what do:you we they
            where:are is do
            when:will are you
            who:is are will
            why:do are not
            can:you we I
            can you:please help send
            could:you we have
            please:send let check
            send:me it the
            let:me us it
            let me:know see check
            i:am will have
            i am:going not here
            i will:be send call
            i have:a to been
            i love:you it this
            we:can will are
            we can:do meet go
            you:are can have
            are you:going ready sure
            going:to home back
            good:morning night evening
            have:a to been
            have a:great good nice
            see:you the me
            see you:tomorrow soon later
            thanks:for again so
            thank:you goodness everyone
            thank you:for so very
            thanks for:the your helping
            for:the you your
            to:the be you
            in:the a my
            on:the my your
            the:best first last
            this:is will morning
            it:is was will
            is:the a not
            will:be do have
            looking:forward for at
            looking forward:to
            talk:to soon later
            happy:birthday new holidays
            tomorrow:morning evening at
            sounds:good great like
            как дела:сегодня вообще сейчас
            я хочу:узнать сказать попробовать
            спасибо большое:за тебе ещё
            буду ждать:ответ завтра вечером
            давай попробуем:снова сейчас завтра
            мне кажется:что это так
            можешь прислать:фото ссылку файл
            у нас:есть будет всё
            на следующей:неделе встрече странице
            до завтра:утра тогда пока
            how can:you we i
            can we:meet talk start
            please let:me us them
            i think:that it we
            let me know:if when how
            on the way:home there back
            would like:to a some
            see you soon:then again tomorrow
            can you please:send check help
            looking at:the this it
        """.trimIndent().lines().associate { it.substringBefore(':') to it.substringAfter(':').split(' ') }
    }
}

data class Hints(val words: List<String> = emptyList(), val nextWord: Boolean = false,
    val correction: String? = null)
