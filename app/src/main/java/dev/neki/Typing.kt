package dev.neki

internal const val closingMarks = "»”’›)]}"

private val uriSchemes = listOf("https","http","ftp","ftps","mailto","tel","sms","tg")

private val abbreviations = listOf("т. е.","т.е.","т. к.","т.к.","т. н.","т.н.","напр.","см. рис.","на рис.","стр.","руб.","коп.","табл.","гл.","e.g.","i.e.")

private fun continuesAfterPeriod(text: String,end: Int): Boolean {
    for (suffix in abbreviations) {
        val start = end + 1 - suffix.length
        if (start >= 0 && (start == 0 || !text[start-1].isLetterOrDigit()) &&
            text.regionMatches(start,suffix,0,suffix.length,true)) return true
    }
    return false
}

fun sentenceStart(before: String): Boolean {
    if (before.isEmpty()) return true
    var end = before.lastIndex
    var opening = false
    while (end >= 0) {
        val c = before[end]
        when {
            c == '\n' -> return true
            c in "«“„‘‹([{\"" -> opening = true
            c == '—' && (end == 0 || before[end-1].isWhitespace()) -> Unit
            !c.isWhitespace() -> break
        }
        end--
    }
    if (end == before.lastIndex) return false
    if (opening && end >= 0 && before[end] == ':') return true
    if (end < 0) return true
    while (end >= 0 && (before[end] in closingMarks || before[end] == '"')) end--
    if (end >= 0 && before[end] == '.' && continuesAfterPeriod(before,end)) return false
    return end >= 0 && before[end] in ".!?…"
}

fun autoCapital(before: String?, enabled: Boolean) =
    enabled && before != null && sentenceStart(before)

fun glideCase(word: String, capital: Boolean, caps: Boolean, automatic: Boolean) = when {
    caps -> word.uppercase()
    capital || (automatic && word == "i") -> word.replaceFirstChar { it.uppercase() }
    else -> word
}

// Order matches the existing comma preference and the six following switches.
const val punctuationMarks = ",.!?:;…"

fun punctuationText(before: String?, mark: Char, enabled: Boolean): String {
    val last = before?.lastOrNull() ?: return mark.toString()
    if (!enabled || last.isWhitespace() || (last.isDigit() && mark in ",.:") ||
        (last == ',' && mark == ',')) return mark.toString()
    var start = before.length
    while (start > 0 && !before[start-1].isWhitespace()) {
        start--
        if (before[start] == '@' || before[start] == ':' && before.startsWith("://",start)) return mark.toString()
    }
    while (start < before.length && before[start] in "([{«“\"") start++
    if (before.startsWith("www.",start,true) ||
        mark == '.' && before.length-start == 3 && before.startsWith("www",start,true) ||
        mark == ':' && uriSchemes.any { it.length == before.length-start && before.startsWith(it,start,true) }) return mark.toString()
    return "$mark "
}

fun doubleSpace(before: String, elapsed: Long) =
    elapsed in 0..400 && before.endsWith(' ') && before.getOrNull(before.lastIndex - 1)?.isLetterOrDigit() == true

fun repeatDelay(count: Int, speed: Int = 100): Long {
    val base = (115L - count * 6L).coerceAtLeast(32L)
    return (base * 100 / speed.coerceIn(50, 175)).coerceAtLeast(20L)
}

fun tooLongForHints(text: String): Boolean {
    if (text.length <= 64) return false
    for (i in text.lastIndex downTo text.length - 65) if (!text[i].isLetter()) return false
    return true
}

class TypingCadence {
    private var previous = -1L
    private var consecutive = 0
    private var windowStart = -1L

    fun reset() {
        windowStart = -1L
        previous = -1L
        consecutive = 0
    }

    fun record(now: Long) {
        consecutive = if (previous >= 0 && now - previous in 0L..105L) consecutive + 1 else 1
        previous = now
        if (!rapid) windowStart = -1L
        else if (windowStart < 0) windowStart = now
    }

    val rapid get() = consecutive >= 3

    fun lookupStarted(now: Long) {
        if (rapid) windowStart = now
    }

    // Keep the deadline fixed during a burst. Restarting a 120 ms timer on
    // every letter used to hide all completions until the user paused.
    fun hintDelay(normal: Long, burstInterval: Long? = 120L): Long {
        if (!rapid) return normal
        if (burstInterval == null) return maxOf(120L,normal)
        val interval = maxOf(normal,burstInterval)
        return (interval - (previous-windowStart).coerceAtLeast(0L)).coerceAtLeast(0L)
    }
}

// Store only the last swipe and a short anchor. Never infer how much text
// belongs to a gesture by scanning arbitrary words in the receiving editor.
internal data class GlideEdit(val inserted: String, val anchor: String, val end: Int,
                              val priorAutoSpace: Boolean = false) {
    val replacementSuffix get() = inserted.removePrefix(" ")
    val suffix get() = anchor + inserted
    fun matches(before: String,position: Int) = inserted.isNotEmpty() &&
        (end < 0 || position < 0 || position == end) && before.endsWith(suffix)

    fun alternative(prefix: String,replacement: String): GlideEdit? {
        if (prefix.isEmpty() || !inserted.endsWith(prefix)) return null
        val text = inserted.dropLast(prefix.length) + replacement
        return copy(inserted = text,end = if (end < 0) -1 else end + replacement.length - prefix.length)
    }
}

data class Correction(val original: String, val replacement: String, val before: String,
                      val separator: String = " ", val manuallyTyped: Boolean = false) {
    val committed get() = replacement + separator
    fun matches(context: String) = context.endsWith(before + committed)
}

// A phrase offer is applied only by a tap on the suggestion strip.
private val commaPairs = setOf("думаю что","считаю что","знаю что","кажется что","надеюсь что",
    "понял что","поняла что","уверен что","уверена что","жаль что","рад что","рада что",
    "вижу что","помню что","слышал что","слышала что","понимаю что","хочу чтобы",
    "нужно чтобы","важно чтобы","скажи где","покажи как","объясни как","спасибо что","скажи когда","напиши когда","позвони когда","подскажи как","расскажи как",
    "проверь что","проверь чтобы","напомни когда","сообщи когда","напиши если","позвони если",
    "предупреди если","извини что","простите что","спроси когда","интересно почему","интересно как")

private val spacedCompounds = RussianParticles.compounds.associateBy { it.replace('-',' ') }

// Keep the two forms explicit. Removing ь alone would turn «вернуться» into «вернутся».
private val finiteForms = mapOf(
    "учиться" to "учится","нравиться" to "нравится","получиться" to "получится",
    "заниматься" to "занимается","стараться" to "старается","смеяться" to "смеётся",
    "вернуться" to "вернётся","встретиться" to "встретится","остаться" to "останется",
    "готовиться" to "готовится","торопиться" to "торопится","бояться" to "боится",
    "надеяться" to "надеется","начаться" to "начнётся","закончиться" to "закончится",
    "подключиться" to "подключится","освободиться" to "освободится","появиться" to "появится",
    "открыться" to "откроется","закрыться" to "закроется","собраться" to "соберётся",
    "разобраться" to "разберётся","отправиться" to "отправится","увидеться" to "увидится")
private val pluralForms = mapOf(
    "учиться" to "учатся","нравиться" to "нравятся","получиться" to "получатся",
    "заниматься" to "занимаются","стараться" to "стараются","смеяться" to "смеются",
    "вернуться" to "вернутся","встретиться" to "встретятся","остаться" to "останутся",
    "готовиться" to "готовятся","торопиться" to "торопятся","бояться" to "боятся",
    "надеяться" to "надеются","начаться" to "начнутся","закончиться" to "закончатся",
    "подключиться" to "подключатся","освободиться" to "освободятся","появиться" to "появятся",
    "открыться" to "откроются","закрыться" to "закроются","собраться" to "соберутся",
    "разобраться" to "разберутся","отправиться" to "отправятся","увидеться" to "увидятся")
private val infinitives = buildMap {
    for ((infinitive,plural) in pluralForms) put(plural,infinitive)
    for ((infinitive,finite) in finiteForms) {
        put(finite,infinitive)
        put(finite.replace('ё','е'),infinitive)
    }
}
private val modalWords = setOf("нужно","надо","можно","нельзя","пора","хочу","хочет","хотим","хотят","хочешь","хотите","будешь","будете","можешь","можем","можете",
    "должен","должна","должны","буду","будет","будем","будут","может","могу","могут")

// Accusative durations only. Other prepositions can require a different case.
private val durations = listOf(
    listOf("минуту","минуты","минут"), listOf("час","часа","часов"),
    listOf("день","дня","дней"), listOf("секунду","секунды","секунд"),
    listOf("неделю","недели","недель"), listOf("месяц","месяца","месяцев"),
    listOf("год","года","лет")
)
private val durationSuggestions = List(3) { form -> durations.take(3).map { it[form] } }

private fun durationForm(text: String, space: Int): Int? {
    if (space < 4 || text[space] != ' ' || text[space-1] !in '0'..'9') return null
    var start = space
    while (start > 0 && text[start-1] in '0'..'9') start--
    if (start < 3 || space-start > 6 || text[start-1] != ' ' ||
        space-start > 1 && text[start] == '0') return null
    val prep = when {
        text.regionMatches(start-3,"на",0,2,true) -> start-3
        start >= 6 && text.regionMatches(start-6,"через",0,5,true) -> start-6
        else -> return null
    }
    if (prep > 0 && !text[prep-1].isWhitespace() && text[prep-1] !in "«“(") return null
    if (space-start >= 2 && text[space-2] == '1') return 2
    return when (text[space-1]) {
        '1' -> 0
        in '2'..'4' -> 1
        else -> 2
    }
}

internal fun durationWords(text: String,end: Int): List<String> =
    durationForm(text,end-1)?.let { durationSuggestions[it] }.orEmpty()

private fun durationOffer(text: String, space: Int, end: Int): Correction? {
    val form = durationForm(text,space) ?: return null
    val word = text.substring(space+1,end)
    val unit = durations.firstOrNull { word in it } ?: return null
    if (unit[form] == word) return null
    var start = space
    while (text[start-1] in '0'..'9') start--
    return Correction(text.substring(start), text.substring(start,space+1) + unit[form],
        text.substring(maxOf(0,start-32),start))
}

// Reject incomplete words without creating substrings. A hash hit only
// enables a full check, never an edit. Keep the index off the input thread.
private val phraseTriggers by lazy {
    val hashes = HashSet<Int>()
    RussianGrammar.addTriggers(hashes)
    for (word in commaPairs + spacedCompounds.keys) hashes.add(word.substringAfterLast(' ').hashCode())
    for (word in finiteForms.keys + pluralForms.keys + infinitives.keys) hashes.add(word.hashCode())
    for (unit in durations) for (form in unit) hashes.add(form.hashCode())
    hashes.toIntArray().apply { sort() }
}

internal fun phraseSuggestion(text: String): Correction? {
    val end = if (text.endsWith(' ')) text.length-1 else text.length
    if (end < 3) return null
    var token = end
    if (text[end-1] == '«') token--
    else while (token > 0 && text[token-1].isLetter() && end-token < 24) token--
    if (token == end || token > 0 && !text[token-1].isWhitespace() && text[token-1] !in "«“(\"\n\t") return null
    var hash = 0
    for (i in token until end) hash = hash*31 + text[i].lowercaseChar().code
    RussianContext.suggest(text,end,hash)?.let { return it }
    if (phraseTriggers.binarySearch(hash) < 0) return null
    RussianGrammar.suggest(text,end)?.let { return it }
    if (end < 5 || !text[end-1].isLetter()) return null
    var space = end-1
    while (space > 0 && end-space <= 13 && text[space] != ' ') space--
    if (space <= 0 || end-space !in 3..13 || text[space] != ' ') return null
    if (text[space-1] in '0'..'9') return durationOffer(text,space,end)
    var start = space
    while (start > 0 && space-start <= 10 && text[start-1].isLetter()) start--
    if (space-start !in 2..10 || start > 0 && !text[start-1].isWhitespace() && text[start-1] !in "«“(") return null
    val pair = text.substring(start,end)
    val key = pair.lowercase()
    val corrected = when {
        key in commaPairs -> text.substring(start,space) + "," + text.substring(space,end)
        pair.drop(1).any(Char::isUpperCase) -> return null
        key in spacedCompounds -> pair.first() + spacedCompounds.getValue(key).drop(1)
        else -> {
            var subject = key.substringBefore(' ')
            if (subject == "не" && start >= 2 && text[start-1] == ' ') {
                val stem = text.substring(maxOf(0,start-12),start-1)
                subject = stem.takeLastWhile(Char::isLetter)
                if (!canCorrect(stem,subject)) return null
                subject = subject.lowercase()
            }
            val forms = when (subject) {
                "они" -> pluralForms
                "он","она","оно" -> finiteForms
                in modalWords -> infinitives
                else -> return null
            }
            val form = forms[key.substringAfter(' ')] ?: return null
            text.substring(start,space+1) + form
        }
    }
    return Correction(text.substring(start),corrected,text.substring(maxOf(0,start-32),start))
}

// No unbounded wait for a previous finger. A second press settles the earlier
// ordinary tap. The original release is then ignored, even after cancellation.
class PressOrder {
    // Commit on down only when no long-press choice or drag can take over.
    fun immediate(directEnabled: Boolean, label: String, alternatives: String, special: Boolean) =
        directEnabled && !special && alternatives.isEmpty() && label.singleOrNull()?.isLetter() == true

    private var pending: Press? = null

    inner class Press(private val onOverlap: () -> Unit) {
        var open = true
            private set

        fun finish(commit: (() -> Unit)? = null) {
            if (!open) return
            open = false
            if (pending === this) pending = null
            commit?.invoke()
        }

        fun detach() {
            if (pending === this) pending = null
        }

        // A delayed UI thread may show a popup before a queued second DOWN is delivered.
        // Keep the original tap ordered until event time confirms it was held.
        var popupAt = 0L

        fun settle(at: Long) {
            if (popupAt > 0L && at >= popupAt) detach() else finish(onOverlap)
        }
    }

    fun settle(at: Long = Long.MAX_VALUE) = pending?.settle(at)

    fun begin(onOverlap: () -> Unit): Press {
        settle()
        return Press(onOverlap).also { pending = it }
    }
}

// A local editor can call onUpdateSelection inside commitText or deleteSurroundingText.
// Wait until the edit is recorded before matching that callback against the cursor.
// A remote editor's later callback still passes through immediately.
internal class SelectionUpdates(private val listener: Listener) {
    fun interface Listener {
        fun changed(start: Int, end: Int)
    }

    private var depth = 0
    private var pending = false
    private var start = 0
    private var end = 0

    fun report(start: Int, end: Int) {
        if (depth == 0) return listener.changed(start,end)
        this.start = start
        this.end = end
        pending = true
    }

    fun discardPending() {
        pending = false
    }

    inline fun <T> writing(block: () -> T): T {
        depth++
        try {
            return block()
        } finally {
            depth--
            if (depth == 0 && pending) {
                pending = false
                listener.changed(start,end)
            }
        }
    }
}

// Only a manual suggestion can replace text to the right of the caret.
// Keep the same letter-only token boundary the dictionary uses for prefixes.
internal fun wordTail(left: String,right: String): String {
    if (right.firstOrNull()?.isLetter() != true) return ""
    val tail = right.takeWhile(Char::isLetter)
    val prefix = left.takeLastWhile(Char::isLetter)
    val start = left.length-prefix.length
    if (prefix.length + tail.length > 64 ||
        start > 0 && !left[start-1].isWhitespace() && left[start-1] !in "«“(\"" ||
        right.getOrNull(tail.length)?.let { !it.isWhitespace() && it !in ".,!?;:…»”)]}\"" } == true) return ""
    return tail
}

// A short suffix is enough for casing, suggestions and word boundaries.
// Some editors coalesce several selections into a single acknowledgement.
class EditorBuffer {
    var before: String? = null
        private set
    var tail = ""
        private set
    var cursor = -1
        private set
    var version = 0L
        private set
    private var wordSince = 0L
    // Android can acknowledge several edits at once. Keep the last 64
    // positions without boxing offsets on every key press and callback.
    private val expected = IntArray(64)
    private val scratch = CharArray(LIMIT)
    private var head = 0
    private var pending = 0

    fun reset(position: Int, text: String?, after: String = "") {
        tail = if (text != null && position >= 0) wordTail(text,after) else ""
        cursor = position
        before = text?.takeLast(LIMIT)
        pending = 0
        version++
        wordSince = version
    }

    fun edit(removed: Int, inserted: String) {
        tail = ""
        val old = before.orEmpty()
        val end = (old.length - removed).coerceAtLeast(0)
        before = when {
            inserted.length >= LIMIT -> inserted.takeLast(LIMIT)
            inserted.isEmpty() -> old.substring(0,end)
            end == 0 -> inserted
            else -> {
                // Build only the final context string. Never retain a second
                // copy of editor text between input events.
                val keep = minOf(end,LIMIT - inserted.length)
                val size = keep + inserted.length
                try {
                    old.toCharArray(scratch,0,end-keep,end)
                    inserted.toCharArray(scratch,keep)
                    scratch.concatToString(0,size)
                } finally {
                    scratch.fill('\u0000',0,size)
                }
            }
        }
        if (cursor >= 0) {
            cursor = (cursor - removed).coerceAtLeast(0) + inserted.length
            expected[(head + pending) % expected.size] = cursor
            if (pending == expected.size) head = (head + 1) % expected.size else pending++
        }
        version++
        if (removed != 0 || inserted.length != 1 || !inserted[0].isLetter() ||
            old.isEmpty() || !old.last().isLetter()) wordSince = version
    }

    // A visible completion can outlive its lookup while the next letter is
    // being processed. Reuse it only for a continuous, matching word prefix.
    internal fun prefixForHint(word: String, fromVersion: Long, nextWord: Boolean,
                               stillSuggested: (String) -> Boolean = { false }): String? {
        val text = before ?: return null
        val prefix = text.takeLastWhile(Char::isLetter)
        if (fromVersion == version) return prefix.takeIf { it.isNotEmpty() || nextWord || tail.isNotEmpty() }
        if (fromVersion < wordSince || fromVersion > version || cursor < 0 || nextWord) return null
        return prefix.takeIf { it.isNotEmpty() &&
            ((word.length > it.length && word.startsWith(it)) || stillSuggested(text)) }
    }

    // Only collapsed, known text. Leave grapheme clusters and selections to the editor.
    fun simpleBackspace(): Boolean {
        if (cursor <= 0) return false
        val last = before?.lastOrNull() ?: return false
        return last in ' '..'~' || last in 'А'..'я' || last == 'ё' || last == 'Ё' ||
            (last in '\u00c0'..'\u024f' || last in '\u0400'..'\u04ff') && last.isLetter()
    }

    fun acknowledge(start: Int, end: Int): Boolean {
        if (start < 0 || start != end) return false
        for (i in 0 until pending) {
            val slot = (head + i) % expected.size
            if (expected[slot] == start) {
                head = (slot + 1) % expected.size
                pending -= i + 1
                return true
            }
        }
        return start == cursor
    }

    companion object { const val LIMIT = 160 }
}

fun canCorrect(before: String, word: String): Boolean {
    if (word.isEmpty()) return false
    val start = before.length - word.length
    if (start == 0) return true
    val delimiter = before[start - 1]
    return delimiter.isWhitespace() || delimiter in "«“(\""
}

// Zero means no action. Once cursor tracking begins, never reinterpret it as a language switch.
internal const val SWITCH_LANGUAGE = Int.MAX_VALUE
// Hold the last cursor position through small reversals at a step boundary.
// Crossing a new boundary still takes exactly one configured step.
internal fun cursorSteps(dx: Float, step: Float, previous: Int): Int {
    val position = dx / step
    val whole = position.toInt()
    // Apply the same margin at every crossed boundary, even if MotionEvent
    // skipped several steps. Crossing the origin starts a fresh direction.
    if (previous > whole && position >= whole + .8f && whole >= 0) return whole + 1
    if (previous < whole && position <= whole - .8f && whole <= 0) return whole - 1
    return whole
}

internal fun spaceTarget(dx: Float, elapsed: Long, released: Boolean, tracking: Boolean,
                         language: Boolean, cursor: Boolean, switchDistance: Float, step: Float, previous: Int = 0): Int {
    if (!tracking && language && (elapsed < 250 || !cursor)) {
        if (kotlin.math.abs(dx) >= switchDistance) return SWITCH_LANGUAGE
        if (!released) return 0
    }
    return if (cursor) cursorSteps(dx,step,previous) else 0
}

// A negative distance means the finger crossed back past the Delete key.
internal fun eraseSteps(distance: Float, step: Float, previous: Int) =
    cursorSteps(distance,step,previous).coerceAtLeast(0)

internal fun wordEraseLength(before: String, words: Int): Int {
    var end = before.length
    repeat(words) {
        while (end > 0 && before[end-1].isWhitespace()) end--
        while (end > 0 && !before[end-1].isWhitespace()) end--
    }
    return before.length-end
}

// Use UTF-16 offsets throughout, just like InputConnection. Keep internal
// hyphens and apostrophes, but leave quotes, punctuation and emoji outside.
private val editorWord = Regex("""[\p{L}\p{N}][\p{L}\p{M}\p{N}]*+(?:[-‐‑'’][\p{L}\p{N}][\p{L}\p{M}\p{N}]*+)*+""")

internal class WordRange(val start: Int,val end: Int)

internal fun wordAtCursor(left: String,right: String,position: Int): WordRange? {
    if (position < left.length) return null
    val text = left + right
    val caret = left.length
    for (match in editorWord.findAll(text)) {
        val start = match.range.first
        val end = match.range.last + 1
        if (start > caret) break
        if (end < caret) continue
        // An editor may return only part of a long token.
        if (start == 0 && position > caret || end == text.length && right.length >= EditorBuffer.LIMIT) return null
        val offset = position - caret
        return WordRange(offset + start,offset + end)
    }
    return null
}

internal const val ERASE_ANCHOR = 24

// One short-lived edit tied to the current field, never written to history.
internal class WordDeletion(left: String,private val right: String,position: Int,count: Int) {
    private val anchor = left.dropLast(count).takeLast(ERASE_ANCHOR)
    private val cursor = position - count
    val removed = left.takeLast(count)

    fun matches(before: String,after: String,at: Int) =
        at == cursor && before.endsWith(anchor) && after == right
}

internal fun incompleteErase(left: String,position: Int,count: Int,limit: Int) =
    count == left.length && (position > count || position < 0 && count >= limit ||
        left.firstOrNull()?.isLowSurrogate() == true)

// Split rows keep a common central gap, even when one side has an extra letter.
// Scale both halves back to their original layout before matching swipe paths.
internal class SplitRow(count: Int,side: Float = 0f) {
    val left = (count + 1) / 2
    val boundary = 11f * (left + side) / (count + 2f * side)
    val leftScale = 5.5f / boundary
    val rightScale = 5.5f / (11f - boundary)
    fun scale(index: Int) = if (index < left) leftScale else rightScale

    fun fromLayout(x: Float,gap: Float) =
        if (x < boundary) x * leftScale else 5.5f + gap + (x-boundary)*rightScale

    fun toLayout(x: Float,gap: Float) = when {
        x < 5.5f -> x/leftScale
        x > 5.5f + gap -> boundary + (x-5.5f-gap)/rightScale
        else -> boundary
    }
}

internal class SplitTrace(layout: LetterLayout,origin: Knot,pitch: Float,width: Float,gapPx: Float) {
    private val rows = layout.rows.mapIndexed { i,row -> SplitRow(row.length,if (i == 2) layout.side else 0f) }
    private val row = rows[origin.y.toInt()]
    private val unit = pitch * (if (origin.x < row.boundary) row.leftScale else row.rightScale) / width
    private val gap = unit*gapPx
    private val start = row.fromLayout(origin.x,gap) - unit*width*.5f

    fun x(local: Float,y: Float): Float {
        val target = (y+.5f).toInt().coerceIn(rows.indices)
        return rows[target].toLayout(start + local*unit,gap)
    }
}

internal fun isUpGesture(dx: Float,dy: Float,threshold: Float) =
    dy <= -threshold && -dy > kotlin.math.abs(dx)*1.35f

// Measure drift in key widths and heights so narrow and landscape keys behave alike.
internal fun crossesGlideThreshold(x0: Float,y0: Float,x: Float,y: Float,
                                   width: Float,height: Float,threshold: Float): Boolean {
    if (width <= 0f || height <= 0f) return false
    // A thumb rolling off the far edge can cross the distance threshold within one key.
    val margin = minOf(width,height) * .08f
    if (x >= -margin && x < width+margin && y >= -margin && y < height+margin) return false
    val dx = (x-x0)/width
    val dy = (y-y0)/height
    return dx*dx + dy*dy >= threshold*threshold
}

// Logical lines, independent of soft wrapping. Offsets are UTF-16 editor indices.
internal const val LINE_WINDOW = 4096
internal fun lineAtCursor(left: String, right: String, position: Int): WordRange? {
    if (position < left.length || left.endsWith('\r') && right.startsWith('\n')) return null
    fun separator(c: Char) = c == '\n' || c == '\r' || c == '\u2028' || c == '\u2029'
    val previous = left.indexOfLast(::separator)
    val next = right.indexOfFirst(::separator)
    if (previous < 0 && position > left.length || next < 0 && right.length >= LINE_WINDOW) return null
    val start = position - left.length + previous + 1
    val end = position + if (next < 0) right.length else next
    return if (start < end) WordRange(start,end) else null
}
