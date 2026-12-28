package dev.neki

// These forms are offered explicitly. Neither Space nor punctuation accepts them.
internal object RussianGrammar {
    private val spelling = buildMap {
        putAll(mapOf(
            "неразу" to "ни разу", "ниразу" to "ни разу",
            "невижу" to "не вижу", "неслышал" to "не слышал", "непонимаю" to "не понимаю",
            "неполучается" to "не получается", "недолжен" to "не должен", "недолжна" to "не должна",
            "зделать" to "сделать", "зделал" to "сделал", "зделала" to "сделала", "зделаю" to "сделаю",
            "расказать" to "рассказать", "безплатно" to "бесплатно",
            "безполезно" to "бесполезно", "разписать" to "расписать", "разсказать" to "рассказать",
            "преехать" to "приехать", "прешёл" to "пришёл", "прешел" to "пришел",
            "преклеить" to "приклеить", "прекрепить" to "прикрепить", "придти" to "прийти",
            "видешь" to "видишь", "слышешь" to "слышишь", "пишишь" to "пишешь",
            "знаеш" to "знаешь", "хочеш" to "хочешь", "можеш" to "можешь",
            "будеш" to "будешь", "сделаеш" to "сделаешь", "скажеш" to "скажешь"
        ))
        for ((wrong,correct) in mapOf(
            "стеклян" to "стеклянн", "деревян" to "деревянн", "оловян" to "оловянн",
            "искуственн" to "искусственн", "искусствен" to "искусственн", "времен" to "временн",
            "кожанн" to "кожан", "серебрянн" to "серебрян", "ветренн" to "ветрен",
            "интереснн" to "интересн", "вкуснн" to "вкусн"
        )) for (ending in listOf("ый","ая","ое","ые","ого","ому","ым","ых","ыми","ую","ой","ом"))
            put(wrong+ending,correct+ending)
    }

    private val phrases = mapOf(
        "не разу" to "ни разу",
        "ни могу" to "не могу", "ни знаю" to "не знаю", "ни хочу" to "не хочу",
        "ни буду" to "не буду", "ни понимаю" to "не понимаю", "ни вижу" to "не вижу",
        "ни слышу" to "не слышу", "ни работает" to "не работает",
        "ни кто не" to "никто не", "не кто не" to "никто не", "ни что не" to "ничто не",
        "ни где не" to "нигде не", "ни куда не" to "никуда не", "ни когда не" to "никогда не",
        "не когда не" to "никогда не", "ни чего не" to "ничего не"
    )
    private val subjects = mapOf("он" to 0,"она" to 1,"оно" to 2,"они" to 3,"мы" to 3,"вы" to 3)
    private val verbs = buildMap {
        for (row in listOf("был была было были","пришёл пришла пришло пришли",
            "ушёл ушла ушло ушли","сказал сказала сказало сказали","сделал сделала сделало сделали",
            "ответил ответила ответило ответили","забыл забыла забыло забыли","хотел хотела хотело хотели",
            "написал написала написало написали","понял поняла поняло поняли",
            "смог смогла смогло смогли","решил решила решило решили","знал знала знало знали",
            "работал работала работало работали","видел видела видело видели",
            "приехал приехала приехало приехали","получил получила получило получили")) {
            val forms = row.split(' ')
            for (word in forms) put(word.replace('ё','е'),forms)
        }
    }

    private enum class Case { NOM, GEN, DAT, INS, PREP }
    private val required = mapOf("без" to Case.GEN,"для" to Case.GEN,"до" to Case.GEN,
        "из" to Case.GEN,"от" to Case.GEN,"у" to Case.GEN,"около" to Case.GEN,
        "к" to Case.DAT,"ко" to Case.DAT,"благодаря" to Case.DAT,
        "перед" to Case.INS,"над" to Case.INS,"о" to Case.PREP,"об" to Case.PREP)
    // Only unambiguous head forms. Do not infer number from a genitive like «книги».
    private class Noun(val gender: Int, val forms: List<String>)
    private val nouns = buildMap {
        fun add(gender: Int, row: String) {
            val forms = row.split(' ')
            put(forms.first(),Noun(gender,forms))
        }
        add(0,"дом дома дому домом доме")
        add(0,"друг друга другу другом друге")
        add(0,"город города городу городом городе")
        add(0,"телефон телефона телефону телефоном телефоне")
        add(0,"вопрос вопроса вопросу вопросом вопросе")
        add(0,"проект проекта проекту проектом проекте")
        add(0,"фильм фильма фильму фильмом фильме")
        add(0,"день дня дню днём дне")
        add(1,"школа школы школе школой школе")
        add(1,"работа работы работе работой работе")
        add(1,"книга книги книге книгой книге")
        add(1,"встреча встречи встрече встречей встрече")
        add(1,"девушка девушки девушке девушкой девушке")
        add(1,"машина машины машине машиной машине")
        add(1,"клавиатура клавиатуры клавиатуре клавиатурой клавиатуре")
        add(1,"проблема проблемы проблеме проблемой проблеме")
        add(2,"письмо письма письму письмом письме")
        add(2,"сообщение сообщения сообщению сообщением сообщении")
        add(2,"приложение приложения приложению приложением приложении")
        add(2,"окно окна окну окном окне")
        add(2,"время времени времени временем времени")
        add(3,"люди людей людям людьми людях")
        add(3,"дети детей детям детьми детях")
        add(3,"друзья друзей друзьям друзьями друзьях")
        add(3,"деньги денег деньгам деньгами деньгах")
    }
    private val endings = listOf(
        listOf("ый","ого","ому","ым","ом"), listOf("ая","ой","ой","ой","ой"),
        listOf("ое","ого","ому","ым","ом"), listOf("ые","ых","ым","ыми","ых"))
    private val adjectives = buildMap {
        fun add(stem: String, pattern: List<List<String>>) {
            val table = pattern.map { row -> row.map { stem+it } }
            for (forms in table) put(forms.first(),table)
        }
        for (stem in listOf("нов","стар","красив","интересн","важн","нужн","перв","любим",
                "добр","умн","красн","бел","чёрн","черн","странн","удобн","полезн","сложн"))
            add(stem,endings)
        val plural = listOf("ие","их","им","ими","их")
        for (stem in listOf("маленьк","близк","русск","коротк","высок"))
            add(stem,listOf(listOf("ий","ого","ому","им","ом"),endings[1],endings[2],plural))
        add("больш",listOf(listOf("ой","ого","ому","им","ом"),endings[1],endings[2],plural))
        for (stem in listOf("хорош","лучш","следующ","настоящ"))
            add(stem,listOf(listOf("ий","его","ему","им","ем"),listOf("ая","ей","ей","ей","ей"),
                listOf("ее","его","ему","им","ем"),plural))
    }

    // Restrict location/destination contrasts to familiar destinations. Avoid
    // guessing the case of a bare «в» or «на» without a governing verb.
    private val destinations = mapOf("школа" to "школу","работа" to "работу","встреча" to "встречу",
        "магазин" to "магазин","офис" to "офис","город" to "город")
    private val locations = mapOf("школа" to "школе","работа" to "работе","встреча" to "встрече",
        "магазин" to "магазине","офис" to "офисе","город" to "городе")
    private val places = buildMap {
        for ((base,to) in destinations) {
            put(base,base)
            put(to,base)
            put(locations.getValue(base),base)
        }
    }
    private val go = setOf("еду","едем","едет","едут","иду","идём","идем","идёт","идет","идут",
        "пойду","пойдём","пойдем","поеду","поедем")
    private val stay = setOf("был","была","были","сижу","сидим","нахожусь","находится","находимся")

    fun addTriggers(keys: MutableSet<Int>) {
        for (group in listOf(spelling.keys,nouns.keys,verbs.keys,places.keys,phraseEnds))
            for (word in group) keys.add(word.hashCode())
        for (forms in verbs.values) for (form in forms) keys.add(form.hashCode())
    }

    fun advisorySpelling(key: String) = key in spelling

    fun suggest(text: String,end: Int): Correction? {
        if (end < 3 || text[end-1] !in 'а'..'я' && text[end-1] != 'ё') return null
        var start = end
        fun previous(): String? {
            val stop = if (start == end) end else start-1
            if (stop <= 0 || stop < end && text[stop] != ' ') return null
            var i = stop
            while (i > 0 && text[i-1].isLetter() && stop-i < 24) i--
            if (i == stop || i > 0 && !text[i-1].isWhitespace() && text[i-1] !in "«“(\"") return null
            if ((i+1 until stop).any { text[it].isUpperCase() }) return null
            start = i
            return text.substring(i,stop).lowercase()
        }
        fun offer(value: String): Correction? {
            val replacement = if (text[start].isUpperCase()) value.replaceFirstChar { it.uppercase() } else value
            if (replacement.length == end-start && text.regionMatches(start,replacement,0,end-start)) return null
            return Correction(text.substring(start),replacement,text.substring(maxOf(0,start-32),start))
        }
        val last = previous() ?: return null
        spelling[last]?.let { return offer(it) }
        if (text[start].isUpperCase()) return null
        val noun = nouns[last]
        val verb = verbs[last.replace('ё','е')]
        if (noun == null && verb == null && last !in phraseEnds && last !in places) return null
        val second = previous() ?: return null
        phrases["$second $last"]?.let { return offer(it) }
        if (last == "не" && !text[start].isUpperCase()) {
            val first = previous() ?: return null
            return phrases["$first $second $last"]?.let { offer(it) }
        }
        if (verb != null) {
            val negative = second == "не" && !text[start].isUpperCase()
            val subject = if (negative) previous() ?: return null else second
            val form = verb[subjects[subject] ?: return null]
            if (form.replace('ё','е') == last.replace('ё','е')) return null
            return offer(subject + (if (negative) " не " else " ") + form)
        }
        if ((second == "в" || second == "на") && !text[start].isUpperCase()) {
            val base = places[last] ?: return null
            if ((second == "на") != (base == "работа" || base == "встреча")) return null
            val governor = previous() ?: return null
            val forms = when (governor) {
                in go -> destinations
                in stay -> locations
                else -> return null
            }
            return offer("$governor $second " + forms.getValue(base))
        }
        if (noun == null) return null
        required[second]?.let { return offer("$second " + noun.forms[it.ordinal]) }
        val adjective = adjectives[second] ?: return null
        val adjectiveStart = start
        val prep = if (text[start].isUpperCase()) null else previous()
        val case = required[prep] ?: Case.NOM
        if (case == Case.NOM) start = adjectiveStart
        val prefix = if (case == Case.NOM) "" else "$prep "
        return offer(prefix + adjective[noun.gender][case.ordinal] + " " + noun.forms[case.ordinal])
    }

    private val phraseEnds = phrases.keys.map { it.substringAfterLast(' ') }.toSet()
}

// A phrase can start before the current word. Verify its context and both
// halves against the live editor before deleting any part of it.
internal fun Correction.atCaret(left: String,right: String,tail: String): Correction? {
    if (!original.endsWith(tail) || !left.endsWith(before + original.dropLast(tail.length))) return null
    if (tail.isNotEmpty() && wordTail(left,right) != tail) return null
    val next = right.getOrNull(tail.length)
    if (next != null && !next.isWhitespace() && next !in ".,!?;:…»”)]}\"") return null
    return if (next != null || tail.isNotEmpty()) copy(separator = "") else this
}
