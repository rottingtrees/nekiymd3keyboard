package dev.neki

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class LexiconTest {
    @Test fun largeEditBucketsRespectLengthOrderAndEarlyExit() {
        val words = List(200) { i ->
            "ab" + ('a'+i/26) + ('a'+i%26) + "x".repeat(i%10) + "cd"
        } + listOf("ab" + "x".repeat(256) + "cd")
        val index = WordIndex(words,LetterLayout(Language.EN))
        val key = "abxxxxxxcd"
        val expected = words.filter { kotlin.math.abs(it.length-key.length) <= 1 }
        val prefix = mutableListOf<String>()
        val suffix = mutableListOf<String>()
        index.visitEdits(key) { word,first ->
            if (first) prefix.add(word) else suffix.add(word)
            true
        }
        assertEquals(expected,prefix)
        assertEquals(expected,suffix)
        var visits = 0
        index.visitEdits(key) { _,_ -> ++visits < 2 }
        assertEquals(2,visits)
        assertEquals(words,index.starting(key))
        assertEquals(words,index.ending(key))
    }

    @Test fun compactIndexesKeepMixedAndSingleLetterEntriesInOrder() {
        val words = listOf("а","a","дом","ёжик","ёж","ъезд","hello","жёлтый","ёжики","helloя","аё","ёа")
        for (layout in listOf(null,LetterLayout(Language.RU),LetterLayout(Language.EN))) {
            val index = WordIndex(words,layout)
            assertEquals(words.groupBy { it.first() },index.byInitial)
            for (word in words.filter { it.length >= 2 }) {
                assertEquals(words.filter { it.startsWith(word.take(2)) },index.starting(word))
                assertEquals(words.filter { it.endsWith(word.takeLast(2)) },index.ending(word))
            }
            assertEquals(listOf("а","a"),index.starting("а"))
            assertEquals(listOf("а","a"),index.ending("a"))
            assertTrue(index.starting("яя").isEmpty())
            assertTrue(index.ending("zz").isEmpty())
        }
    }

    @Test fun russianSwipeAndParticleSpellings() {
        val assets = listOf(File("src/main/assets"),File("app/src/main/assets")).first { it.isDirectory }
        val raw = JSONObject(assets.resolve("words.json").readText())
        val layout = LetterLayout(Language.RU)
        val dict = LocalDictionary(WordIndex(commonWords(Language.RU,raw.getString("ru")),layout))
        for (word in listOf("приступай","приступайте","запоминайте","нарисуй","нарисуйте",
            "скольким-нибудь","сколькими-то","чьими-либо","чьему-то","чем-то","запускай","выпускай","кто-то","кто-нибудь","что-либо","как-нибудь","где-то","что-то")) {
            val path = word.replace("-","")
            for (input in if (word == "приступай") listOf(path,"приступацй") else listOf(path)) {
                val points = input.map { layout.center(it)!! }
                assertEquals(input,word,dict.glide(points,true,"").first())
                assertEquals(input,word,dict.publicGlide(points,true))
            }
            if ('-' in word) {
                assertEquals(word,dict.automaticCorrection(path))
                assertEquals(word,dict.suggest(path,autoCorrect = true).correction)
                assertEquals(word.substringBefore('-'),RussianParticles.separated("Вот " + word.substringBefore('-') + " ",word.substringAfter('-')))
            }
        }
        for (word in RussianParticles.compounds) {
            val path = word.replace("-","")
            val expected = word.replace("все-таки","всё-таки")
            assertEquals(expected,dict.automaticCorrection(path))
            assertEquals(expected,dict.suggest(path,autoCorrect = true).correction)
            assertNull(dict.automaticCorrection(path,1,"@$path"))
            assertNull(dict.suggest("@$path",autoCorrect = true).correction)
            if ('ё' !in path) assertEquals(path,expected,dict.publicGlide(path.map { layout.center(it)!! },true))
        }
        for (phrase in listOf("Нужно учится","Она учиться","Он вернуться","Он должен останется","Из за","Кое кто")) {
            assertNull(phrase,dict.suggest(phrase,autoCorrect = true).correction)
            assertNull(phrase,dict.automaticCorrection(phrase.substringAfterLast(' '),1,phrase))
        }
        for (word in listOf("чьё-то","чьём-нибудь")) {
            val plain = word.replace('ё','е')
            val path = plain.replace("-","")
            assertEquals(plain,dict.automaticCorrection(path))
            assertEquals(word,dict.publicGlide(path.map { layout.center(it)!! },true))
        }
        val ambiguous = "какимито".map { layout.center(it)!! }
        assertTrue(dict.glide(ambiguous,true,"").containsAll(listOf("каким-то","какими-то")))
        dict.personal = setOf("ЧьемуТо")
        assertNull(dict.automaticCorrection("чьемуто"))
        assertEquals("ЧьемуТо",dict.glide("чьемуто".map { layout.center(it)!! },true,"").first())
        assertEquals("Кто-нибудь",dict.automaticCorrection("Ктонибудь"))
        assertNull(dict.automaticCorrection("ктото",0))
        assertNull(RussianParticles.separated("если придёт, ","то"))
        assertNull(RussianParticles.separated("чай ","либо"))
        assertNull(RussianParticles.separated("то ","есть"))
        assertNull(RussianParticles.separated("@кто ","то"))
        assertNull(RussianParticles.separated("кто  ","то"))
    }

    @Test fun preserveRussianImperativesMissingFromFrequencyList() {
        val assets = listOf(File("src/main/assets"),File("app/src/main/assets")).first { it.isDirectory }
        val raw = JSONObject(assets.resolve("words.json").readText())
        val layout = LetterLayout(Language.RU)
        val bundled = LocalDictionary(WordIndex(commonWords(Language.RU,raw.getString("ru")),layout))
        val small = LocalDictionary(WordIndex(listOf(
            "приступа","приступать","запуска","запускать","выпуска","выпускать","пиши","погода"
        ),layout))
        for (level in 0..2) {
            for (word in listOf("приступай","Приступай","запускай","выпускай")) {
                for (dict in listOf(small,bundled)) {
                    assertNull(word,dict.automaticCorrection(word,level))
                    assertNull(word,dict.suggest("теперь $word",autoCorrect = true,level = level).correction)
                }
            }
        }
        assertTrue("приступа" in small.suggest("приступай",autoCorrect = true).words)
        assertEquals("погода",small.automaticCorrection("погодай"))
        assertEquals("пиши",small.automaticCorrection("пишии"))
    }

    @Test fun regularVerbFormsSurviveContextAndMissingDictionaryEntries() {
        val layout = LetterLayout(Language.RU)
        val d = LocalDictionary(WordIndex(listOf("встреча","встречать","встречаете",
            "проверять","проверяет","приступать","приступал","успеть","успел"),layout))
        d.learnedNext = mapOf("сейчас" to listOf("встречаете"))
        for (word in listOf("Встречайте","встречаю","проверяете","проверяешь","приступала",
                "приступали","приступало","успели")) {
            for (level in 1..2) {
                val text = "сейчас $word"
                assertNull(word,d.automaticCorrection(word,level,text))
                assertNull(word,d.suggest(text,autoCorrect = true,level = level).correction)
            }
        }
        assertEquals("проверяет",d.automaticCorrection("проверяеет"))
    }

    @Test fun shortFunctionWordsRespectCasePersonalEntriesAndContext() {
        val assets = listOf(File("src/main/assets"),File("app/src/main/assets")).first { it.isDirectory }
        val raw = JSONObject(assets.resolve("words.json").readText())
        for ((lang,cases) in mapOf(
            Language.RU to mapOf("нк" to "ну","Нк" to "Ну","нц" to "ну","жн" to "же",
                "бй" to "бы","лп" to "ли","нч" to "на","чро" to "что","нкт" to "нет"),
            Language.EN to mapOf("thd" to "the","ajd" to "and","fkr" to "for")
        )) {
            val d = LocalDictionary(WordIndex(commonWords(lang,raw.getString(lang.code)),LetterLayout(lang)))
            for ((typo,fix) in cases) {
                assertEquals(typo,fix,d.automaticCorrection(typo))
                assertEquals(typo,fix,d.suggest(typo,autoCorrect = true).correction)
                assertEquals(fix,d.suggest(typo,autoCorrect = true).words.first())
                assertNull(d.automaticCorrection(typo.uppercase()))
                assertNull(d.automaticCorrection(typo,0))
                assertNull(d.automaticCorrection(typo,1,"@$typo"))
            }
            if (lang == Language.RU) {
                assertNull(d.automaticCorrection("НК"))
                assertNull(d.automaticCorrection("бы"))
                assertNull(d.automaticCorrection("кек"))
                assertNull(d.automaticCorrection("пж"))
                assertNull(d.automaticCorrection("жк"))
                assertTrue("же" in d.suggest("жк").words)
                assertNull(d.automaticCorrection("нк",1,"коднк"))
                assertEquals("не",d.automaticCorrection("нк",1,"я нк"))
                assertEquals("не",d.suggest("я нк",autoCorrect = true).correction)
                assertTrue("ну" in d.suggest("нк",autoCorrect = false).words)
            }
            d.personal = cases.keys
            for (typo in cases.keys) assertNull(d.automaticCorrection(typo))
        }
    }

    @Test fun suggestionsFillThreeSlotsWithoutChangingCorrections() {
        val assets = listOf(File("src/main/assets"),File("app/src/main/assets")).first { it.isDirectory }
        val raw = JSONObject(assets.resolve("words.json").readText())
        for ((lang,phrase,first) in listOf(Triple(Language.RU,"думаю ","что"),Triple(Language.EN,"want ","to"))) {
            val pairs = assets.resolve("predictions/${lang.code}.txt").useLines { readPredictions(it) }
            val dict = LocalDictionary(WordIndex(commonWords(lang,raw.getString(lang.code)),LetterLayout(lang),pairs))
            assertEquals(first,dict.suggest(phrase).words.first())
            for (text in listOf(phrase,phrase + first.first(),if (lang == Language.RU) "некинеки " else "nekineki ")) {
                val result = dict.suggest(text,autoCorrect = true)
                assertEquals(text,3,result.words.distinct().size)
                assertEquals(text.endsWith(' '),result.nextWord)
                assertNull(result.correction)
            }
            assertTrue(dict.suggest(phrase,predict = false).words.isEmpty())
        }
    }

    @Test fun specificPhraseOutranksAnAmbiguousLearnedPair() {
        val assets = listOf(File("src/main/assets"),File("app/src/main/assets")).first { it.isDirectory }
        val raw = JSONObject(assets.resolve("words.json").readText())
        for ((lang,phrase,expected,other) in listOf(
            listOf("en","see you next wek","week","weak"),
            listOf("ru","спасибо за быстрый отвт","ответ","отвод")
        )) {
            val language = if (lang == "en") Language.EN else Language.RU
            val words = raw.getString(lang).split(' ')
            assertEquals(60000,words.toSet().size)
            val d = LocalDictionary(WordIndex(commonWords(language,raw.getString(lang)),LetterLayout(language)))
            val typo = phrase.substringAfterLast(' ')
            val stem = phrase.dropLast(typo.length)
            d.learnedNext = mapOf(stem.trim().substringAfterLast(' ') to listOf(other))
            assertEquals(expected,d.automaticCorrection(typo,1,phrase))
            assertEquals(expected,d.suggest(phrase,autoCorrect = true).correction)
            assertEquals(expected,d.suggest(stem).words.first())
            assertNull(d.automaticCorrection(other,1,stem + other))
            if (lang == "en") {
                assertNull(d.automaticCorrection(typo,1,"see you next\nwek"))
                assertEquals("weak",d.automaticCorrection(typo,1,"see you. next wek"))
            }
        }
    }

    @Test fun normalModeHandlesInternalTyposInShippedDictionaries() {
        val assets = listOf(File("src/main/assets"),File("app/src/main/assets")).first { it.isDirectory }
        val raw = JSONObject(assets.resolve("words.json").readText())
        for ((lang,cases) in mapOf(
            Language.RU to mapOf("Привт" to "Привет","привкт" to "привет","клавиатукра" to "клавиатура",
                "сообшение" to "сообщение","сегдня" to "сегодня"),
            Language.EN to mapOf("Helo" to "Hello","keybooard" to "keyboard","tomorow" to "tomorrow",
                "messsage" to "message","plewase" to "please"))) {
            val dictionary = LocalDictionary(WordIndex(commonWords(lang,raw.getString(lang.code)),LetterLayout(lang)))
            for ((input,expected) in cases) {
                assertEquals(input,expected,dictionary.automaticCorrection(input))
                assertEquals(input,expected,dictionary.suggest(input,autoCorrect = true).correction)
                assertNull(expected,dictionary.automaticCorrection(expected))
            }
            dictionary.personal = cases.keys
            for (word in cases.keys) assertNull(word,dictionary.automaticCorrection(word))
        }
    }

    @Test fun aMissingVerbFormDoesNotAuthorizeChangingNumberOrGender() {
        val dictionary = LocalDictionary(WordIndex(listOf("появились","случилось","открылась"),LetterLayout(Language.RU)))
        for (word in listOf("появилось","Случились","открылось","открылся")) {
            for (level in 0..2) {
                assertNull(word,dictionary.automaticCorrection(word,level))
                assertNull(word,dictionary.suggest("Тут $word",autoCorrect = true,level = level).correction)
            }
        }
        assertEquals("вряд ли",dictionary.automaticCorrection("врятли"))
        assertEquals("то есть",dictionary.automaticCorrection("тоесть"))
    }

    @Test fun missedSpacesAndTwoSeparateErrors() {
        val assets = listOf(File("src/main/assets"),File("app/src/main/assets")).first { it.isDirectory }
        val raw = JSONObject(assets.resolve("words.json").readText())
        for ((lang,cases) in mapOf(
            Language.RU to mapOf("Какдела" to "Как дела","Доброеутро" to "Доброе утро",
                "клаваитруа" to "клавиатура","пожлауйтса" to "пожалуйста","клавитруа" to "клавиатура"),
            Language.EN to mapOf("Howareyou" to "How are you","goodmorning" to "good morning",
                "onmyway" to "on my way","kyeborad" to "keyboard"))) {
            val words = commonWords(lang,raw.getString(lang.code))
            val layout = LetterLayout(lang)
            val dictionary = LocalDictionary(WordIndex(words,layout))
            val zigzag = if (lang == Language.RU) "йх".repeat(6) else "qp".repeat(6)
            assertEquals(zigzag,dictionary.glide(zigzag.map { layout.center(it)!! },!lang.latin,"").first())
            for ((input,expected) in cases) {
                assertEquals(input,expected,dictionary.automaticCorrection(input))
                assertEquals(input,expected,dictionary.suggest(input,autoCorrect = true).correction)
                assertNull(input,dictionary.automaticCorrection(input,0))
                assertNull(input,dictionary.automaticCorrection(input.uppercase()))
            }
            if (lang == Language.RU) {
                assertEquals("дела",dictionary.automaticCorrection("дла",1,"Как дла"))
                assertNull(dictionary.automaticCorrection("дла"))
            }
            dictionary.personal = cases.keys
            for (input in cases.keys) assertNull(input,dictionary.automaticCorrection(input))
        }
    }

    @Test fun separatedTranspositionsInLongCommonWords() {
        val assets = listOf(File("src/main/assets"),File("app/src/main/assets")).first { it.isDirectory }
        val raw = JSONObject(assets.resolve("words.json").readText())
        for (lang in listOf(Language.RU,Language.EN)) {
            val words = commonWords(lang,raw.getString(lang.code))
            val dictionary = LocalDictionary(WordIndex(words,LetterLayout(lang)))
            var correct = 0
            var wrong = 0
            var total = 0
            for (word in words.take(5000)) {
                val n = word.length
                if (n !in 8..16 || word[1] == word[2] || word[n-3] == word[n-2]) continue
                val input = word.replaceRange(1,3,word.substring(1,3).reversed())
                    .replaceRange(n-3,n-1,word.substring(n-3,n-1).reversed())
                total++
                val fixed = dictionary.automaticCorrection(input) ?: continue
                if (fixed == word) correct++ else wrong++
            }
            val score = "$lang double swaps: $correct recovered, $wrong wrong out of $total"
            println(score)
            assertTrue(score,total > 1200 && correct >= total*.95 && wrong < total*.003)
        }
    }

    // Deterministic middle-of-word errors, independent of device timing and personal data.
    @Test fun measureRecoveryAndWrongReplacementsSeparately() {
        val assets = listOf(File("src/main/assets"),File("app/src/main/assets")).first { it.isDirectory }
        val raw = JSONObject(assets.resolve("words.json").readText())
        for (lang in listOf(Language.RU,Language.EN)) {
            val words = commonWords(lang,raw.getString(lang.code))
            val layout = LetterLayout(lang)
            val index = WordIndex(words,layout)
            val dictionary = LocalDictionary(index)
            var total = 0
            var correct = 0
            var wrong = 0
            for (word in words.take(8000).filter { it.length in 6..12 }) {
                val i = word.length/2
                val near = lang.alphabet.firstOrNull { it != word[i] && layout.near(it,word[i]) } ?: continue
                for (input in listOf(word.removeRange(i,i+1), word.take(i)+near+word.drop(i),
                    word.replaceRange(i,i+1,near.toString()),
                    word.replaceRange(i,i+2,word.substring(i,i+2).reversed()))) {
                    if (input in index.rank) continue
                    total++
                    val result = dictionary.automaticCorrection(input) ?: continue
                    if (result == word) correct++ else wrong++
                }
            }
            val score = "$lang: $correct recovered, $wrong wrong out of $total"
            println(score)
            assertTrue(score,total > 19000 && correct >= total*0.70 && wrong < total*0.003)
        }
    }

    @Test fun ambiguousEndingsStayManualAndKnownWordsAreProtected() {
        val ru = LocalDictionary(WordIndex(listOf("человек","человеку"),LetterLayout(Language.RU)))
        assertNull(ru.automaticCorrection("человеу"))
        assertEquals(setOf("человек","человеку"),ru.suggest("человеу",autoCorrect = true).words.toSet())
        val en = LocalDictionary(WordIndex(listOf("support","supporter"),LetterLayout(Language.EN)))
        assertNull(en.automaticCorrection("supportr"))
        assertEquals("Support",en.automaticCorrection("Ssupport"))
        assertEquals("Support",en.automaticCorrection("Supprot"))
        assertNull(en.automaticCorrection("Ssupport",0))
        assertNull(en.automaticCorrection("SSUPPORT"))
        en.learned = setOf("ssupport")
        assertNull(en.automaticCorrection("Ssupport"))
    }

    @Test fun errorsAtEitherEdgeOfShortAndLongWords() {
        val assets = listOf(File("src/main/assets"),File("app/src/main/assets")).first { it.isDirectory }
        val raw = JSONObject(assets.resolve("words.json").readText())
        for (lang in listOf(Language.RU,Language.EN)) {
            val words = commonWords(lang,raw.getString(lang.code))
            val layout = LetterLayout(lang)
            val index = WordIndex(words,layout)
            val dictionary = LocalDictionary(index)
            // These common typos already occur in the frequency list.
            val exceptions = mapOf("изза" to "из-за","чтото" to "что-то","нк" to "ну","teh" to "the","becuase" to "because","helo" to "hello",
                "вобще" to "вообще","recieve" to "receive","definately" to "definitely",
                "seperate" to "separate","occured" to "occurred")
            for (word in words) assertEquals(word,exceptions[word],dictionary.automaticCorrection(word))
            for (lengths in listOf(4..6,7..12)) {
                var total = 0
                var correct = 0
                var wrong = 0
                for (word in words.take(8000).filter { it.length in lengths }) {
                    for (i in listOf(0,word.lastIndex)) {
                        val near = lang.alphabet.firstOrNull { it != word[i] && layout.near(it,word[i]) } ?: continue
                        val insert = if (i == 0) near + word else word + near
                        val start = if (i == 0) 0 else i-1
                        val swap = word.replaceRange(start,start+2,word.substring(start,start+2).reversed())
                        for (input in listOf(word.removeRange(i,i+1),insert,word.replaceRange(i,i+1,near.toString()),swap)) {
                            if (input in index.rank) continue
                            total++
                            val result = dictionary.automaticCorrection(input) ?: continue
                            if (result == word) correct++ else wrong++
                        }
                    }
                }
                val score = "$lang $lengths: $correct recovered, $wrong wrong out of $total"
                println(score)
                val minimum = if (lengths.first == 4) 0.30 else 0.70
                assertTrue(score,total > 20000 && correct >= total*minimum && wrong < total*0.001)
            }
        }
    }

    @Test fun preserveOrderOfEveryBuiltInWordAndBothLetterIndexes() {
        val assets = listOf(File("src/main/assets"),File("app/src/main/assets")).first { it.isDirectory }
        val common = JSONObject(assets.resolve("words.json").readText())
        for (lang in Language.entries) {
            val words = if (lang == Language.RU || lang == Language.EN) {
                val raw = common.getString(lang.code)
                val preferred = if (lang == Language.RU) listOf("привет","приветствую","спасибо","пожалуйста",
                    "хорошо","клавиатура","сегодня","завтра") else listOf("hello","thanks","please","keyboard")
                val expected = (preferred + raw.split(' ')).distinct()
                commonWords(lang,raw).also { assertEquals(expected,it) }
            } else assets.resolve("lexicons/${lang.code}.txt").readLines()
            assertFalse(words.isEmpty())
            assertEquals(words.size,words.toSet().size)
            val index = WordIndex(words,LetterLayout(lang))
            val multi = words.filter { it.length >= 2 }
            for ((prefix,group) in multi.groupBy { it.take(2) }) assertEquals(group,index.starting(prefix))
            for ((suffix,group) in multi.groupBy { it.takeLast(2) }) assertEquals(group,index.ending(suffix))
            for ((number,word) in words.withIndex()) assertEquals(number,index.rank[word])
        }
    }
}
