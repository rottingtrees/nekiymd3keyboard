package dev.neki

// A rule must match its complete suffix, including spaces and any punctuation.
// No inferred rewrite is committed on a word boundary.
internal object RussianContext {
    private data class Rule(val source: String,val result: String,val initial: Boolean)

    private val endings = buildList<Rule> {
        fun rule(from: String,to: String,initial: Boolean = false) {
            add(Rule(from,to,initial))
        }
        for (verb in listOf("хочу","хотим","хочется","нужно","важно","прошу","хотел","хотела"))
            rule("$verb что бы","$verb, чтобы")
        for (verb in listOf("помочь","успеть","узнать","спросить","проверить","увидеть","услышать"))
            rule("что бы $verb","чтобы $verb",initial = true)
        for (verb in listOf("съесть","почитать","посмотреть","выбрать","приготовить","подарить"))
            rule("чтобы мне $verb","что бы мне $verb",initial = true)
        for (pronoun in listOf("я","ты","он","она","мы","вы","они"))
            rule("чтобы $pronoun ни","что бы $pronoun ни",initial = true)
        rule("также как","так же, как")
        for (word in listOf("быстро","хорошо","легко","сложно","часто","много"))
            rule("также $word как","так же $word, как")
        rule("точно также","точно так же")
        rule("точно так же как","точно так же, как")
        for (word in listOf("нужно","можно","хочу","хотим","есть","доступно","понадобится","будет"))
            rule("а так же $word","а также $word")
        for (word in listOf("спасибо","благодарю","извини","простите"))
            rule("$word зато что","$word за то, что")
        rule("голосую зато","голосую за то")
        for (word in listOf("красиво","удобно","надёжно","надежно","быстро","вкусно","дешевле"))
            rule("но за то $word","но зато $word")
        for (word in listOf("тут","здесь")) {
            rule("причем $word","при чём $word")
            rule("причём $word","при чём $word")
            rule("при чем $word","при чём $word")
        }
        for (word in listOf("сразу","бесплатно","дважды","очень"))
            rule("при чём $word","причём $word")
        for (verb in listOf("иметь","имей","имейте","имею","имеешь","имеет","имеем","имеете","имел","имела","имели"))
            rule("$verb ввиду","$verb в виду")
        for (noun in listOf("дождь","снег","погоду","трудности","усталость","запрет"))
            rule("не смотря на $noun","несмотря на $noun")
        for (verb in listOf("поговорить","поговорим","спросить","спрошу","узнать","уточнить"))
            for (topic in listOf("встречи","поездки","работы","заказа"))
                for (form in listOf("счет","счёт"))
                    rule("$verb на $form $topic","$verb насчёт $topic")
        rule("в течении дня","в течение дня")
        rule("в течении недели","в течение недели")
        rule("в течении месяца","в течение месяца")
        rule("в течении часа","в течение часа")

        // Only supply ё in a known reading. «Все пришли» and «все дети» stay intact.
        for (word in listOf("равно","получилось","закончилось","началось","готово","решено"))
            rule("все $word","всё $word")
        rule("у меня все хорошо","у меня всё хорошо")
        rule("все будет хорошо","всё будет хорошо")
        rule("все в порядке","всё в порядке")
        for (word in listOf("раз","немного","один","одна","одно","есть","не","позже"))
            rule("еще $word","ещё $word")
        for (word in listOf("дорогу","улицу","реку")) rule("перешел $word","перешёл $word")
        for (word in listOf("дома","домой","вчера","сегодня")) rule("пришел $word","пришёл $word")
        rule("пьем чай","пьём чай")
        rule("идем домой","идём домой")
        rule("днем рождения","днём рождения")
        rule("черный кофе","чёрный кофе")
        rule("зеленый чай","зелёный чай")
        rule("сладкий мед","сладкий мёд")
        rule("тяжелый день","тяжёлый день")
        rule("ее зовут","её зовут")

        for ((dress,wear) in listOf("одеть" to "надеть","одел" to "надел","одела" to "надела",
            "одень" to "надень","одену" to "надену","одели" to "надели")) {
            for (item in listOf("пальто","шапку","куртку","платье","очки","ботинки","перчатки","рубашку"))
                rule("$dress $item","$wear $item")
            for (person in listOf("ребёнка","ребенка","малыша","дочку","сына","куклу"))
                rule("$wear $person","$dress $person")
        }
        rule("представить возможность","предоставить возможность")
        rule("представить доступ","предоставить доступ")
        rule("гарантийный успех","гарантированный успех")
        rule("оплатить за проезд","оплатить проезд")

        for (verb in listOf("знаю","помню","понимаю","вижу","заметил","заметила","скажи","расскажи","объясни"))
            for (join in listOf("почему","зачем","когда","куда","откуда"))
                rule("$verb $join","$verb, $join")
        for (person in listOf("я","ты","он","она","мы","вы","они")) {
            for (intro in listOf("конечно","кажется","наверное","возможно","к счастью","к сожалению","по-моему","во-первых"))
                rule("$intro $person","$intro, $person",initial = true)
            for (clause in listOf("когда я пришёл","когда я пришел","когда я пришла","если хочешь",
                "если получится","если будет время","когда вернёшься","когда вернешься",
                "если честно","как только смогу","закончив работу","выйдя из дома","прочитав письмо",
                "вернувшись домой","не дожидаясь ответа"))
                rule("$clause $person","$clause, $person",initial = true)
        }
        for (word in listOf("привет","здравствуй","здравствуйте","спасибо","доброе утро","добрый день"))
            for (who in listOf("мама","папа","друзья","ребята","коллеги","друг","Андрей","Саша","Анна","Маша","Миша","Иван"))
                rule("$word $who","$word, $who",initial = true)
        for ((noun,relative) in listOf("книга" to "которую","человек" to "который",
            "место" to "где","день" to "когда","люди" to "которые")) {
            rule("$noun $relative","$noun, $relative")
        }
        for ((noun,description) in listOf("книга" to "прочитанная мной","письмо" to "отправленное вчера",
            "дом" to "построенный отцом","человек" to "стоящий рядом")) {
            rule("$noun $description","$noun, $description")
            val predicates = when (noun) {
                "книга" -> listOf("была","мне","оказалась")
                "письмо" -> listOf("было","мне","оказалось")
                else -> listOf("был","мне","оказался")
            }
            for (verb in predicates) {
                rule("$noun $description $verb","$noun, $description, $verb")
                rule("$noun, $description $verb","$noun, $description, $verb")
            }
        }
        for (word in listOf("жизнь","время","дружба","счастье","любовь","работа","семья","главное","задача"))
            rule("$word это","$word — это",initial = true)
        for (word in listOf("одно","следующее","главное"))
            rule("скажу $word я","скажу $word: я")
        for (verb in listOf("сказал","сказала","ответил","ответила","спросил","спросила","написал","написала"))
            rule("$verb «","$verb: «")
    }.groupBy { suffixHash(it.source,it.source.length) }
        .mapValues { (_,rules) -> rules.sortedByDescending { it.source.length } }

    // Index by the last two tokens, so a frequent pronoun like «я» does
    // not trigger a scan of every possible introductory clause.
    private fun suffixHash(text: String,end: Int): Int {
        var hash = 0
        var spaces = 0
        for (i in end-1 downTo maxOf(0,end-48)) {
            val c = text[i]
            if (c == ' ' && ++spaces == 2) break
            if (c == '\n' || c == '\t' || (c in "«“(\"" && i != end-1)) break
            hash = hash*31 + c.lowercaseChar().code
        }
        return hash
    }

    private val triggerHashes = endings.values.flatMap { group ->
        group.map { it.source.substringAfterLast(' ').lowercase().hashCode() }
    }.distinct().toIntArray().apply { sort() }

    fun suggest(text: String,end: Int,last: Int): Correction? {
        if (triggerHashes.binarySearch(last) < 0) return null
        val candidates = endings[suffixHash(text,end)] ?: return null
        for (rule in candidates) {
            val start = end-rule.source.length
            if (start < 0 || start > 0 && !text[start-1].isWhitespace() && text[start-1] !in "«“(\"") continue
            if (!text[start].equals(rule.source.first(),ignoreCase = true) ||
                !text.regionMatches(start+1,rule.source,1,rule.source.length-1)) continue
            if (rule.initial && start > 0) {
                var i = start-1
                while (i >= 0 && text[i] == ' ') i--
                if (i >= 0 && text[i] !in ".!?…\n«“") continue
            }
            val value = if (text[start].isUpperCase()) rule.result.replaceFirstChar { it.uppercase() } else rule.result
            val separator = if (value.endsWith('«')) "" else " "
            return Correction(text.substring(start),value,text.substring(maxOf(0,start-32),start),separator)
        }
        return null
    }
}
