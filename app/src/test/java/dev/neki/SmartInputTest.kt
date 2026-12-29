package dev.neki

import org.junit.Assert.*
import org.junit.Test

class SmartInputTest {
    @Test fun combinedLearningIndexPreservesLanguageThresholdFrequencyAndTies() {
        val pairs = linkedSetOf("2:en:good:morning","2:en:good:evening","4:en:good:night",
            "1:en:good:luck","8:ru:ночь:темна","broken","2:en:incomplete")
        val longer = setOf("3:en:have a:good","2:en:have a:nice")
        val result = continuationIndex(Language.EN,pairs,longer,emptySet(),setOf("9:en:have a good old:time"))
        assertEquals(listOf("night","morning","evening"),result["good"])
        assertEquals(listOf("good","nice"),result["have a"])
        assertEquals(listOf("time"),result["have a good old"])
        assertEquals(3,result.size)
        assertEquals(mapOf("ночь" to listOf("темна")),continuationIndex(Language.RU,pairs,longer))
        assertTrue(continuationIndex(Language.EN,emptySet()).isEmpty())
    }

    @Test fun compactContextHandlesDenseWordsAndSupplementaryCharacters() {
        val d = LocalDictionary(WordIndex(listOf("hello","there"),LetterLayout(Language.EN)))
        assertEquals("echo",d.suggest("a ".repeat(65) + "z echo 🙂 z ").words.first())
        assertEquals("again",d.suggest("😀 we try again they try later we try ").words.first())
        assertFalse("again" in d.suggest("we try again. they try ").words)
        assertEquals("again",d.suggest("go again go ").words.first())
    }

    @Test fun durationFormsRespectTeensCaseAndBoundaries() {
        val d = LocalDictionary(WordIndex(listOf("день","час","минуты"),LetterLayout(Language.RU)))
        for ((number,forms) in mapOf(1 to "минуту час день",2 to "минуты часа дня",
            0 to "минут часов дней",5 to "минут часов дней",11 to "минут часов дней",
            14 to "минут часов дней",21 to "минуту час день",104 to "минуты часа дня",
            112 to "минут часов дней",121 to "минуту час день")) {
            val text = "Буду через $number "
            val hints = d.suggest(text)
            assertTrue(text,hints.nextWord)
            assertEquals(text,forms.split(' '),hints.words)
            assertEquals(forms.substringBefore(' '),d.suggest(text + "ми").words.first())
            assertTrue(d.suggest(text,predict = false).words.isEmpty())
            assertNull(phraseSuggestion(text + forms.substringBefore(' ')))
        }
        for ((text,expected) in mapOf("Через 21 минут" to "Через 21 минуту",
            "Уехал на 3 день " to "Уехал на 3 дня","Через 11 месяца" to "Через 11 месяцев",
            "На 2 год" to "На 2 года","Через 22 секунду" to "Через 22 секунды",
            "На 5 недели" to "На 5 недель","Через 111 год" to "Через 111 лет")) {
            val offer = requireNotNull(phraseSuggestion(text)) { text }
            assertEquals(text,offer.before + offer.original)
            assertEquals(expected + " ",offer.before + offer.committed)
        }
        for (text in listOf("около 1 минут","цена 5 час","через 1.5 минут","через 05 час",
                "на 3-5 час","через 3  день","на 2 Месяц","@на 5 год","на\n2 час","1 минут"))
            assertNull(text,phraseSuggestion(text))
    }

    @Test fun reflexiveFormsRequireAChoiceEvenWhenOnlyOneIsIndexed() {
        for ((source,result) in mapOf("Он подключиться" to "Он подключится",
            "Они не освободиться" to "Они не освободятся","Нужно разберется" to "Нужно разобраться",
            "Можно увидится" to "Можно увидеться","Позвони если" to "Позвони, если")) {
            val offer = requireNotNull(phraseSuggestion(source)) { source }
            assertEquals(result + " ",offer.before + offer.committed)
        }
        for ((word,other) in listOf("подключиться" to "подключится","появится" to "появиться")) {
            val d = LocalDictionary(WordIndex(listOf(other),LetterLayout(Language.RU)))
            for (level in 0..2) {
                assertNull(d.automaticCorrection(word,level))
                assertNull(d.suggest("Завтра $word",autoCorrect = true,level = level).correction)
            }
        }
    }

    @Test fun informalPredictionsBorrowOnlyConfirmedHabits() {
        val ru = Language.RU
        val d = LocalDictionary(WordIndex(listOf("сейчас","спасибо","привет"),LetterLayout(ru)))
        val first = learnPhrase(emptySet(),ru,LearningContext("за","спасибо"),"поддержку")
        d.learnedNext = nextWords(first,ru)
        assertFalse("поддержку" in d.suggest("Спс за ").words)
        val twice = learnPhrase(first,ru,LearningContext("за","спасибо"),"поддержку")
        d.learnedNext = nextWords(twice,ru) + mapOf("сейчас" to listOf("перезвоню"),
            "я сейчас на" to listOf("репетиции"),"на" to listOf("даче"))
        assertEquals("поддержку",d.suggest("Спс за ").words.first())
        assertEquals("перезвоню",d.suggest("Щааас ").words.first())
        assertEquals("репетиции",d.suggest("Я щас на ре").words.first())
        for (text in listOf("Спс, за ","Спс\nза ","@спс за ","Спс  за "))
            assertFalse(text,"поддержку" in d.suggest(text).words)
        assertFalse("поддержку" in d.builtIn.suggest("Спс за ").words)
        d.learnedNext = d.learnedNext + ("спс за" to listOf("игру"))
        assertEquals("игру",d.suggest("Спс за ").words.first())
        for ((word,expanded) in mapOf("Канеш" to "Конечно","всм" to "в смысле","чёта" to "что-то",
                "пжлста" to "пожалуйста","чутка" to "немного","ИМХО" to "ПО МОЕМУ МНЕНИЮ")) {
            assertNull(d.automaticCorrection(word,2))
            assertEquals(expanded,d.suggest(word,autoCorrect = true).words.first())
        }
    }

    @Test fun chatShortcutsAndEmphasisAreManualEvenWithTheBundledDictionary() {
        val assets = listOf(java.io.File("src/main/assets"),java.io.File("app/src/main/assets")).first { it.isDirectory }
        val raw = org.json.JSONObject(assets.resolve("words.json").readText()).getString("ru")
        val d = LocalDictionary(WordIndex(commonWords(Language.RU,raw),LetterLayout(Language.RU)))
        for ((word,expected) in mapOf("Сенкс" to "Спасибо","норммм" to "нормально","огоньь" to "огонь",
            "спссс" to "спасибо","пасиииб" to "спасибо","щааас" to "сейчас","пжжж" to "пожалуйста",
            "согласнааа" to "согласна","блииин" to "блин","океййй" to "окей","Плиз" to "Пожалуйста",
            "Нзч" to "Не за что","сёдня" to "сегодня","Сорян" to "Извини")) {
            for (level in 0..2) {
                val hints = d.suggest(word,autoCorrect = true,level = level)
                assertNull(word,hints.correction)
                assertNull(word,d.automaticCorrection(word,level))
                assertEquals(word,expected,hints.words.first())
            }
        }
        assertEquals("помощь",d.suggest("Сенкс за ").words.first())
        assertEquals("работе",d.suggest("Я щааас на ").words.first())
        assertEquals("завтра",d.automaticCorrection("завтро"))
        assertEquals("работа",d.automaticCorrection("раббота"))
        // The bundled dictionary also contains «программам», so keep both candidates manual.
        val ambiguous = d.suggest("программма",autoCorrect = true)
        assertNull(ambiguous.correction)
        assertEquals(listOf("программа","программам"),ambiguous.words.take(2))
        d.personal = setOf("Сенкс")
        assertFalse("спасибо" in d.suggest("сенкс").words)
    }

    @Test fun directionAndLocationChangeOnlyPredictions() {
        val d = LocalDictionary(WordIndex(listOf("работа","работу","работе"),LetterLayout(Language.RU)))
        for ((stem,word) in mapOf("Я иду на " to "работу","Она была на " to "работе",
            "Мы едем в " to "школу","Я сижу в " to "школе","Идём на вс" to "встречу",
            "Были на вс" to "встрече","Поеду в ма" to "магазин","Был в ма" to "магазине")) {
            assertEquals(stem,word,d.suggest(stem).words.first())
        }
        for (stem in listOf("иду, на ","иду. на ","иду\nна ","Да.иду на ","иду\n   на ","@иду на ","иду  на ")) {
            assertFalse(stem,"работу" in d.suggest(stem).words)
        }
        assertTrue(d.suggest("Иду на ",predict = false).words.isEmpty())
        assertNull(d.suggest("Иду на работе",autoCorrect = true).correction)
        d.learnedNext = mapOf("иду на" to listOf("танцы"))
        assertEquals("танцы",d.suggest("Иду на ").words.first())
    }

    @Test fun pluralAndNegatedVerbsAreOptionalAndUndoable() {
        for ((source,result) in mapOf("Они учиться" to "Они учатся","Они вернуться " to "Они вернутся",
            "Они не бояться" to "Они не боятся","Он не стараться" to "Он не старается",
            "Можно не торопится" to "Можно не торопиться","Хотят встретятся" to "Хотят встретиться")) {
            val offer = requireNotNull(phraseSuggestion(source)) { source }
            assertEquals(source,offer.before + offer.original)
            assertEquals(result + " ",offer.before + offer.committed)
        }
        for (text in listOf("Они учатся","Они не вернутся","Они будут учиться","@они не учиться",
            "Они, не учиться","Не торопиться","Он\nне учиться","Могу не торопиться")) {
            assertNull(text,phraseSuggestion(text))
        }
    }

    @Test fun typedCorrectionsNeedTwoExplicitChoicesAndStayOutOfPrivateFields() {
        val en = Language.EN
        val d = LocalDictionary(WordIndex(listOf("painting","planting","thank","tank"),LetterLayout(en)))
        assertTrue(d.typedEdit("Panting","Planting"))
        for (prefix in listOf("plan","planti","planting","PLantng","текст","")) {
            assertFalse(prefix,d.typedEdit(prefix,"planting"))
        }
        val first = learnChoice(emptySet(),en,"Panting","Planting")
        assertTrue(nextWords(first,en).isEmpty())
        val twice = learnChoice(first,en,"panting","planting")
        assertTrue(nextWords(twice,Language.RU).isEmpty())
        d.typedChoices = nextWords(twice,en)
        assertEquals("Planting",d.suggest("Panting").words.first())
        assertNull(d.automaticCorrection("panting"))
        assertTrue(d.builtIn.typedChoices.isEmpty())
        assertFalse("panting" in nextWords(learnChoice(twice,en,"planting","panting"),en))
        assertTrue(d.typedEdit("tahnk","tank"))
        assertEquals("thank",d.automaticCorrection("tahnk"))
        d.typedChoices = mapOf("tahnk" to listOf("tank"))
        val hints = d.suggest("Tahnk",autoCorrect = true)
        assertEquals("Tank",hints.words.first())
        assertNull(hints.correction)
        assertNull(d.automaticCorrection("Tahnk"))
        assertEquals("thank",d.builtIn.automaticCorrection("tahnk"))
        d.typedChoices = emptyMap()
        assertEquals("thank",d.automaticCorrection("tahnk"))
    }

    @Test fun fiveWordHabitsRespectSentenceAndPrivacyBoundaries() {
        val ru = Language.RU
        val context = LearningContext("Сегодня").advance("я").advance("иду").advance("на")
        val first = learnFiveWords(emptySet(),ru,context,"Танцы")
        assertTrue(nextWords(first,ru).isEmpty())
        assertSame(first,learnFiveWords(first,ru,context,"dance"))
        val twice = learnFiveWords(first,ru,context,"танцы")
        assertTrue(nextWords(twice,Language.EN).isEmpty())
        val d = LocalDictionary(WordIndex(listOf("танк","танец"),LetterLayout(ru)))
        d.learnedNext = nextWords(twice,ru) + mapOf("я иду на" to listOf("работу"),"иду на" to listOf("встречу"))
        assertEquals(listOf("танцы","работу","встречу"),d.suggest("Сегодня я иду на ").words)
        assertEquals("танцы",d.suggest("Сегодня я иду на та").words.first())
        for (prefix in listOf("Завтра","Сегодня,","@сегодня","Сегодня.","Сегодня\n")) {
            assertFalse(prefix,"танцы" in d.suggest("$prefix я иду на ").words)
        }
        assertFalse("танцы" in d.builtIn.suggest("сегодня я иду на ").words)
        assertNull(d.automaticCorrection("танц",1,"сегодня я иду на танц"))
        assertTrue(d.suggest("сегодня я иду на ",predict = false).words.isEmpty())
    }

    @Test fun phraseCorrectionsCannotCrossPunctuation() {
        val d = LocalDictionary(WordIndex(listOf("week","weak"),LetterLayout(Language.EN)))
        assertEquals("week",d.automaticCorrection("wek",1,"see you next wek"))
        for (prefix in listOf("see you, next ","see you / next ","@see you next ")) {
            assertNull(prefix,d.automaticCorrection("wek",1,prefix + "wek"))
        }
    }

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
