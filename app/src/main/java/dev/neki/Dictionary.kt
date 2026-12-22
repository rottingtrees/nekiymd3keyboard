package dev.neki

interface Dictionary {
    fun complete(prefix: String): List<String>
    fun correct(word: String): String?
}

// Only the public word list is shared. Personal entries belong to the IME instance.
class WordIndex(words: List<String>) {
    val byInitial = words.groupBy { it.first() }
    val byEndpoints = byInitial.mapValues { (_,group) -> group.groupBy { it.last() } }
    val byPair = words.groupBy { it.take(2) }
    val byEnding = words.groupBy { it.takeLast(2) }
    val frequent = buildSet {
        var latin = 0
        var cyrillic = 0
        for (word in words) {
            val order = if (word.first() in 'a'..'z') latin++ else cyrillic++
            if (order < 1500) add(word)
        }
    }
    val rank = words.withIndex().associate { it.value to it.index }
}

class LocalDictionary(private val index: WordIndex) : Dictionary {
    constructor(words: List<String>): this(WordIndex(words))
    private val rank get() = index.rank
    @Volatile private var personalIndex = emptyMap<String,String>()
    var personal: Set<String>
        get() = personalIndex.values.toSet()
        set(value) { personalIndex = value.associateBy { it.lowercase() } }
    fun glide(trace: List<Knot>, ru: Boolean) = Glide.decode(trace,ru,index,personalIndex.keys)
    val ready get() = index.rank.isNotEmpty()
    private val fixes = mapOf(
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
        "щас" to "сейчас", "сейчса" to "сейчас", "потмоу" to "потому",
        "teh" to "the", "helo" to "hello", "thnaks" to "thanks", "helllo" to "hello",
        "recieve" to "receive", "adn" to "and", "woudl" to "would", "tommorow" to "tomorrow",
        "becuase" to "because", "pleasr" to "please", "wiht" to "with", "wrold" to "world"
    )

    private fun matchCase(word: String, prefix: String) = when {
        prefix.length > 1 && prefix.all { it.isUpperCase() } -> word.uppercase()
        prefix.first().isUpperCase() -> word.replaceFirstChar { it.uppercase() }
        else -> word
    }

    // Keep uncertain substitutions in the suggestion strip. A single wrong
    // neighbour can be corrected only if it identifies one common long word.
    override fun correct(word: String): String? {
        if (word.length !in 3..20) return null
        val key = word.lowercase()
        if (key in personalIndex) return null
        fixes[key]?.let { return matchCase(it, word) }
        if (key in rank || key.length < 5 || !word.all(Char::isLetter) ||
            word.drop(1).any(Char::isUpperCase)) return null
        var answer: String? = null
        for (i in 1 until key.length) {
            val candidate = if (key[i] == key[i-1]) key.removeRange(i, i+1)
                else key.substring(0,i-1) + key[i] + key[i-1] + key.substring(i+1)
            if (candidate !in rank) continue
            if (answer != null && answer != candidate) return null
            answer = candidate
        }
        if (answer == null && key.length >= 6) {
            val first = key.take(2)
            fun consider(candidate: String): Boolean {
                if (candidate.length != key.length) return true
                var i = 0
                while (i < key.length && key[i] == candidate[i]) i++
                if (i == key.length || candidate[i] !in adjacent[key[i]].orEmpty() ||
                    !key.regionMatches(i+1,candidate,i+1,key.length-i-1)) return true
                if (answer != null && answer != candidate) return false
                answer = candidate
                return true
            }
            for (candidate in index.byPair[first].orEmpty()) if (!consider(candidate)) return null
            for (candidate in index.byEnding[key.takeLast(2)].orEmpty()) {
                if (!candidate.startsWith(first) && !consider(candidate)) return null
            }
            val match = answer ?: return null
            if (match !in index.frequent) return null
        }
        return answer?.let { matchCase(it,word) }
    }

    override fun complete(prefix: String) = suggest(prefix, predict = false).words

    fun suggest(before: String, predict: Boolean = true): Hints {
        val prefix = before.takeLastWhile(Char::isLetter)
        if (prefix.length > 64) return Hints()
        val key = prefix.lowercase()
        val stem = before.dropLast(prefix.length)
        val previous = if (predict && stem.endsWith(' ')) stem.trimEnd().takeLastWhile(Char::isLetter).lowercase() else ""
        val next = if (previous.isEmpty()) emptyList() else continuations(previous, stem)
        if (key.isEmpty()) return Hints(next.take(3), nextWord = next.isNotEmpty())
        val local = personalIndex
        val common = if (key.length == 1) index.byInitial[key.first()] else index.byPair[key.take(2)]
        val result = mutableListOf<String>()
        fun add(word: String) {
            if (result.size < 3 && !word.equals(prefix,true) && result.none { it.equals(word,true) }) {
                result.add(matchCase(word,prefix))
            }
        }
        fun fill(words: Collection<String>) {
            for (word in words) {
                if (result.size >= 3) break
                if (word.startsWith(prefix,true)) add(word)
            }
        }
        fill(local.values)
        val correction = correct(prefix)
        correction?.let { add(it) }
        fill(next)
        // For unknown words consider one insertion, deletion or keyboard
        // neighbour. Ambiguous matches are suggestions only.
        val fuzzy = key.length in 4..18 && key !in rank && key !in local && correction == null
        val noPrefix = fuzzy && result.size < 3 && common.orEmpty().none { it.startsWith(key) }
        if (!noPrefix) fill(common.orEmpty())
        if (fuzzy && result.size < 3) neighbours(key,next).forEach(::add)
        return Hints(result, correction = correction)
    }

    // For one edit in a word of length >= 4 either its first or last pair
    // survives. Compare those small buckets without building every spelling.
    private fun neighbours(key: String, next: List<String>): List<String> {
        val left = key.take(2)
        val right = key.takeLast(2)
        val matches = mutableMapOf<String,Int>()
        fun consider(candidate: String) {
            val delta = candidate.length - key.length
            if (delta !in -1..1) return
            var i = 0
            val end = minOf(key.length,candidate.length)
            while (i < end && key[i] == candidate[i]) i++
            val valid = when (delta) {
                -1 -> key.regionMatches(i+1,candidate,i,end-i)
                1 -> candidate.regionMatches(i+1,key,i,end-i)
                else -> i < end && candidate[i] in adjacent[key[i]].orEmpty() &&
                    key.regionMatches(i+1,candidate,i+1,end-i-1)
            }
            if (!valid) return
            val editCost = if (delta == 0) 0 else 500
            val boost = if (candidate in next) rank.size else 0
            matches[candidate] = rank.getValue(candidate) + editCost - boost
        }
        for (candidate in index.byPair[left].orEmpty()) consider(candidate)
        for (candidate in index.byEnding[right].orEmpty()) if (!candidate.startsWith(left)) consider(candidate)
        return matches.keys.sortedBy { matches[it] }
    }

    private fun continuations(previous: String, stem: String): List<String> {
        val context = stem.trimEnd().lowercase()
        val pair = context.substringBeforeLast(' ', "").substringAfterLast(' ') + " " + previous
        // Repeated phrases in the current editor can outrank the bundled ones.
        // Do not persist typed text or carry it between fields.
        val preceding = context.dropLast(previous.length).split(' ', '\n', '\t')
        val recent = preceding.zipWithNext().asReversed().mapNotNull { (a,b) ->
            if (a == previous && b.length in 2..32 && b.all(Char::isLetter)) b else null
        }
        return (recent + phrases[pair].orEmpty() + phrases[previous].orEmpty()).distinct()
    }

    private companion object {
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

        val phrases = """
            привет:как всем тебе
            привет как:дела ты настроение
            давай встретимся:завтра сегодня вечером
            большое:спасибо удовольствие значение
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
        """.trimIndent().lines().associate { it.substringBefore(':') to it.substringAfter(':').split(' ') }
    }
}

data class Hints(val words: List<String> = emptyList(), val nextWord: Boolean = false,
    val correction: String? = null)
