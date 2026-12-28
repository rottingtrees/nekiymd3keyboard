package dev.neki

import org.junit.Assert.*
import org.junit.Test

class SmartInputTest {
    @Test fun fourWordPredictionsRequireRepetitionAndRespectBoundaries() {
        val ru = Language.RU
        val context = LearningContext("сегодня").advance("я").advance("иду").advance("на")
        val first = learnLongPhrase(emptySet(),ru,context,"Танцы")
        assertTrue(nextWords(first,ru).isEmpty())
        val twice = learnLongPhrase(first,ru,context,"танцы")
        assertEquals(mapOf("я иду на" to listOf("танцы")),nextWords(twice,ru))
        assertTrue(nextWords(twice,Language.EN).isEmpty())
        assertSame(twice,learnLongPhrase(twice,ru,context,"secret"))
        assertSame(twice,learnLongPhrase(twice,ru,LearningContext("на","иду"),"танцы"))
        val d = LocalDictionary(WordIndex(listOf("танк","точка"),LetterLayout(ru)))
        d.learnedNext = nextWords(twice,ru) + mapOf("иду на" to listOf("тренировку"))
        assertEquals(listOf("танцы","тренировку"),d.suggest("Я иду на ").words.take(2))
        assertEquals("танцы",d.suggest("я иду на та").words.first())
        assertEquals("тренировку",d.suggest("Я, иду на ").words.first())
        assertFalse("танцы" in d.suggest("Я. Иду на ").words)
        assertFalse("танцы" in d.builtIn.suggest("Я иду на ").words)
        assertTrue(d.suggest("Я иду на ",predict = false).words.isEmpty())
        assertNull(d.automaticCorrection("танц",1,"Я иду на танц"))
    }

    @Test fun conversationalContextOnlyChangesPredictions() {
        val d = LocalDictionary(WordIndex(listOf("пожалуйста","спасибо","сейчас"),LetterLayout(Language.RU)))
        for ((key,expected) in mapOf("пжлст" to "пожалуйста","Пасиб" to "Спасибо","крч" to "короче",
                "кста" to "кстати","мб" to "может быть","ждууу" to "жду","хочууу" to "хочу","крааасиво" to "красиво","красивоо" to "красиво")) {
            assertEquals(key,expected,d.suggest(key,autoCorrect = true).words.first())
            for (level in 0..2) assertNull(key,d.automaticCorrection(key,level))
        }
        assertEquals("помощь",d.suggest("Спс за ").words.first())
        assertEquals("работе",d.suggest("Я щас на ").words.first())
        assertEquals("встретимся",d.suggest("Давааай завтра ").words.first())
        assertEquals("дома",d.suggest("Я уже почти ").words.first())
        assertEquals("morning",LocalDictionary(WordIndex(listOf("night"),LetterLayout(Language.EN)))
            .suggest("see you tomorrow ").words.first())
    }

    @Test fun renamePersonalWordPreservesOrderAndRejectsStaleEdits() {
        val words = linkedSetOf("неки","Тест")
        assertEquals(listOf("НеКи","Тест"),words.storePersonalWord("неки","НеКи").toList())
        assertSame(words,words.storePersonalWord("неки","тест"))
        assertSame(words,words.storePersonalWord("другое","Новое"))
        assertSame(words,words.storePersonalWord(null,"НЕки"))
        assertSame(words,words.storePersonalWord(null,"а б"))
        assertEquals(words + "Пример",words.storePersonalWord(null,"Пример"))
    }

    @Test fun nearbyPersonalNamesCompeteWithAutomaticFixesOnlyAsSuggestions() {
        val d = LocalDictionary(WordIndex(listOf("привет","приватный"),LetterLayout(Language.RU)))
        assertEquals("привет",d.automaticCorrection("привт"))
        d.personal = setOf("Приват","НеКи")
        for (level in 0..2) {
            assertNull(d.automaticCorrection("привт",level))
            val hints = d.suggest("привт",autoCorrect = true,level = level)
            assertNull(hints.correction)
            assertEquals("Приват",hints.words.first())
            assertTrue("привет" in hints.words)
        }
        assertEquals("НеКи",d.suggest("неки").words.first())
        assertFalse("НеКи" in d.suggest("НеКи").words)
        assertEquals("НеКи",d.suggest("неик").words.first())
        assertNull(d.automaticCorrection("неки"))
        assertEquals("привет",d.builtIn.automaticCorrection("привт"))
        assertFalse("Приват" in d.builtIn.suggest("привт").words)
        d.personal = emptySet()
        assertEquals("привет",d.suggest("привт",autoCorrect = true).correction)
    }

    @Test fun learnOnlyRecognizedHyphenCorrections() {
        for ((raw,joined) in listOf("Кто то" to "Кто-то","Чтото" to "Что-то","всетаки" to "всё-таки")) {
            val first = learnRejection(emptySet(),Language.RU,raw,joined)
            assertFalse(rejectedTwice(first,Language.RU,raw,joined))
            val twice = learnRejection(first,Language.RU,raw.lowercase(),joined.lowercase())
            assertTrue(rejectedTwice(twice,Language.RU,raw,joined))
            assertFalse(rejectedTwice(twice,Language.EN,raw,joined))
        }
        for (bad in listOf("мой код" to "мой-код","кто то" to "что-то","код" to "-код",
                "пример" to "при--мер","имя" to "имя-123")) {
            assertTrue(learnRejection(emptySet(),Language.RU,bad.first,bad.second).isEmpty())
        }
    }

    @Test fun personalSpellingSurvivesSwipeAndContextRanking() {
        val layout = LetterLayout(Language.EN)
        val d = LocalDictionary(WordIndex(listOf("home","house"),layout))
        d.personal = linkedSetOf("Neo","Nexus","Neki")
        d.learnedNext = mapOf("using" to listOf("neki"))
        assertEquals("Neki",d.suggest("using ").words.first())
        assertEquals("Neki",d.suggest("using ne").words.first())
        assertEquals("NEKI",d.suggest("using NE").words.first())
        val trace = "neki".map { layout.center(it)!! }
        assertEquals("Neki",d.glide(trace,false,"using ").first())
        assertFalse("Neki" in d.builtIn.glide(trace,false,"using "))
        assertFalse("Neki" in d.builtIn.suggest("using ").words)
        assertNull(d.automaticCorrection("neki"))
    }

    @Test fun swipeResolvesIdenticalPathsWithRankedContext() {
        val layout = LetterLayout(Language.EN)
        val d = LocalDictionary(WordIndex(listOf("to","too"),layout,mapOf("me" to listOf("too"))))
        val trace = "to".map { layout.center(it)!! }
        assertEquals("to",d.glide(trace,false,"").first())
        assertEquals("too",d.glide(trace,false,"me ").first())
        d.learnedNext = mapOf("me" to listOf("to","too"),"also" to listOf("too","to"))
        assertEquals("to",d.glide(trace,false,"me ").first())
        assertEquals("too",d.glide(trace,false,"also ").first())
        assertEquals("to",d.glide(trace,false,"also. ").first())
        assertEquals("to",d.publicGlide(trace,false))
    }

    @Test fun chatEmphasisIsOptionalAndKeepsNextWordSuggestions() {
        val d = LocalDictionary(WordIndex(listOf("да","ну","привет","спасибо","программа","работа"),
            LetterLayout(Language.RU)))
        for ((input,normal) in mapOf("Нууу" to "Ну","дааа" to "да","привеет" to "привет",
                "Приветтт" to "Привет","спасииибо" to "спасибо","классс" to "класс",
                "щас" to "сейчас","спс" to "спасибо","Пж" to "Пожалуйста","спаасибо" to "спасибо")) {
            for (level in 0..2) {
                val hints = d.suggest(input,autoCorrect = true,level = level)
                assertNull(input,hints.correction)
                assertNull(input,d.automaticCorrection(input,level))
                assertEquals(input,normal,hints.words.first())
            }
        }
        assertEquals("как",d.suggest("Привееет ").words.first())
        assertEquals("как",d.suggest("Прив ").words.first())
        assertEquals("большое",d.suggest("спс ").words.first())
        d.personal = setOf("Прив")
        assertNull(d.suggest("Прив",autoCorrect = true).correction)
        assertEquals("большое",d.suggest("спасииибо бо").words.first())
        assertTrue(d.suggest("привеет ",predict = false).words.isEmpty())
        assertEquals("работа",d.automaticCorrection("раббота"))
        assertEquals("программа",d.automaticCorrection("программма"))
    }


    @Test fun personalThreeWordPatternsOverrideDefaultsOnlyForTheirExactContext() {
        val context = LearningContext("Я").advance("на")
        var entries = learnPhrase(emptySet(),Language.RU,context,"тренировке")
        assertTrue(nextWords(entries,Language.RU).isEmpty())
        entries = learnPhrase(entries,Language.RU,context,"тренировке")
        assertTrue(nextWords(entries,Language.EN).isEmpty())
        val d = LocalDictionary(WordIndex(listOf("тебя","тебе","там"),LetterLayout(Language.RU)))
        d.learnedNext = nextWords(entries,Language.RU) + mapOf("на" to listOf("телефоне"))
        assertEquals("тренировке",d.suggest("я на ").words.first())
        assertEquals("тренировке",d.suggest("Я на тр").words.first())
        assertEquals("телефоне",d.suggest("мы на ").words.first())
        assertFalse("тренировке" in d.suggest("Я, на ").words)
        assertFalse("тренировке" in d.suggest("Я\nна ").words)
        assertFalse("тренировке" in d.builtIn.suggest("я на ").words)
        assertTrue(d.suggest("я на ",predict = false).words.isEmpty())
        assertEquals(3,d.suggest("я на ").words.size)
    }

    @Test fun personalPredictionsDoNotChangeSpellingCorrections() {
        val d = LocalDictionary(WordIndex(listOf("week","weak"),LetterLayout(Language.EN)))
        d.learnedNext = mapOf("you next" to listOf("weak"))
        assertEquals("weak",d.suggest("see you next ").words.first())
        assertEquals("week",d.suggest("see you next wek",autoCorrect = true).correction)
        assertEquals("week",d.automaticCorrection("wek",1,"see you next wek"))
    }

    @Test fun repeatedUndoProtectsOnlyOneLanguageAndReplacement() {
        val ru = Language.RU
        val first = learnRejection(emptySet(),ru,"Нк","Ну")
        assertFalse(rejectedTwice(first,ru,"нк","ну"))
        val twice = learnRejection(first,ru,"нк","ну")
        assertTrue(rejectedTwice(twice,ru,"Нк","Ну"))
        assertFalse(rejectedTwice(twice,ru,"нк","не"))
        assertFalse(rejectedTwice(twice,Language.UK,"нк","ну"))
        assertEquals(twice,learnRejection(twice,ru,"Нк","Ну"))
        assertEquals(twice,learnRejection(twice,ru,"1+2","3"))
        assertEquals(twice,learnRejection(twice,ru,"имя@домен","имя"))
    }

    @Test fun threeWordPatternsKeepTheirExistingFormat() {
        val context = LearningContext("we").advance("are").advance("going")
        val entries = learnPhrase(emptySet(),Language.EN,context,"home")
        assertEquals(setOf("1:en:are going:home"),entries)
        assertEquals(entries,learnPhrase(entries,Language.EN,context,"домой"))
        assertEquals(entries,learnPhrase(entries,Language.EN,LearningContext("going"),"home"))
    }

    @Test fun learningRanksRepeatedWordsAndPairsWithoutLeakingIntoPrivateMode() {
        var words = setOf("2:море","2:мост")
        var pairs = setOf("2:ru:вижу:море","2:ru:вижу:мост")
        words = learnWord(words,"Мост")
        pairs = learnPair(pairs,Language.RU,"вижу","мост")
        val d = LocalDictionary(WordIndex(listOf("молоко","мороженое"),LetterLayout(Language.RU)))
        d.learned = learnedEntries(words)
        d.learnedNext = nextWords(pairs,Language.RU)
        assertEquals("мост",d.suggest("вижу ").words.first())
        assertEquals("мост",d.suggest("мо").words.first())
        assertEquals("мост",d.suggest("некинеки ").words.first())
        assertFalse("мост" in d.builtIn.suggest("вижу ").words)
    }

    @Test fun usesContextForSimilarSwipePaths() {
        val words = WordIndex(listOf("to","too","two","про","просто"))
        val path = "to".map { requireNotNull(Glide.center(it)) }
        assertEquals("to",Glide.decode(path,false,words,emptySet()).first())
        assertEquals("too",Glide.decode(path,false,words,emptySet(),context = listOf("too")).first())
        assertEquals(Glide.pitch('е'),Glide.pitch('ё'),.001f)
        assertEquals(Glide.pitch('ь'),Glide.pitch('ъ'),.001f)
    }

    @Test fun autoCorrectSeparatesGuessesFromEdits() {
        val d = LocalDictionary(listOf("friend","привет","tomorrow","щас","teh","the"))
        assertEquals("friend",d.suggest("fruend",autoCorrect = true).words.first())
        assertNull(d.suggest("fruend",autoCorrect = true).correction)
        assertEquals("the",d.automaticCorrection("teh"))
        assertEquals("tomorrow",d.automaticCorrection("tomorrrow"))
        assertNull(d.automaticCorrection("TEH"))
        assertNull(d.automaticCorrection("щас"))
        d.learned = setOf("tomorrrow","некита")
        assertNull(d.automaticCorrection("tomorrrow"))
        assertEquals("Некита",d.complete("Неки").first())
        val swipe = "некита".map { requireNotNull(Glide.center(it)) }
        assertEquals("некита",d.glide(swipe,true,"").first())
    }

    @Test fun missingLettersRequireASingleCommonMatch() {
        val d = LocalDictionary(listOf("keyboard","клавиатура","painting","planting"))
        assertEquals("Keyboard",d.automaticCorrection("Keyboad"))
        assertEquals("клавиатура",d.automaticCorrection("клавиатра"))
        assertNull(d.automaticCorrection("panting"))
        assertNull(d.automaticCorrection("клавиАтра"))
        d.personal = setOf("клавиатра")
        assertNull(d.automaticCorrection("клавиатра"))
        assertEquals("day",d.suggest("Have a great ").words.first())
        assertEquals("встречи",d.suggest("До скорой ").words.first())
    }

    @Test fun manualHintsReuseEditsWithoutChangingTheirOrder() {
        val d = LocalDictionary(WordIndex(listOf("friend","keyboard","message","tomorrow","model","modal"),
            LetterLayout(Language.EN)))
        for ((token, expected) in mapOf("Freind" to "Friend","keyboad" to "keyboard",
            "messsage" to "message","tomorroe" to "tomorrow")) {
            assertEquals(token,expected,d.correct(token))
            assertEquals(token,expected,d.suggest(token,autoCorrect = false).words.first())
            assertEquals(token,d.automaticCorrection(token),d.suggest(token,autoCorrect = true).correction)
        }
        d.personal = setOf("freind")
        assertNull(d.suggest("freind",autoCorrect = true).correction)
        assertNull(d.correct("freeindd"))
    }

    @Test fun cachedCorrectionsAgreeWithBoundaryChecks() {
        val d = LocalDictionary(listOf("friend","привет","пока","tomorrow","the","day","встречи"))
        d.learnedNext = mapOf("my" to listOf("friend"))
        d.personal = setOf("temorrrow")
        for (before in listOf("teh","До скорой встреци","до скорой   встреци","my Fruend",
            "my\nfruend","my, fruend","my! fruend","Have a great dat","test temorrrow","Завтра Првиет")) {
            val word = before.takeLastWhile(Char::isLetter)
            for (level in 0..2) for (predict in listOf(false,true)) {
                assertEquals(before,d.automaticCorrection(word,level,before),
                    d.suggest(before,predict,true,level).correction)
            }
        }
    }

    @Test fun repeatThresholdAndBoundedLearning() {
        var entries = learnWord(emptySet(),"Неки")
        assertTrue(learnedEntries(entries).isEmpty())
        entries = learnWord(entries,"неки")
        assertEquals(setOf("неки"),learnedEntries(entries))
        assertEquals(entries,learnWord(entries,"неки123"))
        repeat(600) {
            val word = "слово" + ('а' + it / 30) + ('а' + it % 30)
            entries = learnWord(entries,word)
        }
        assertEquals(LEARNED_WORD_LIMIT,entries.size)
        assertTrue("неки" in learnedEntries(entries))
        assertTrue(learnedEntries(emptySet()).isEmpty())
    }

    @Test fun suggestionsUseSentenceContext() {
        val d = LocalDictionary(emptyList())
        assertEquals("дела",d.suggest("Привет, как ").words.first())
        assertEquals("что",d.suggest("Мне кажется ").words.first())
        assertEquals("if",d.suggest("Let me know ").words.first())
        assertEquals("you",d.suggest("How are. How are ").words.first())
    }
}
