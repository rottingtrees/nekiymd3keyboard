package dev.neki

import org.junit.Assert.*
import org.junit.Test

class TypingTest {
    @Test fun lineSelectionUsesEditorOffsetsAndExcludesLineBreaks() {
        val left = "старое\r\nЯ 😺"
        val right = " здесь\nи дальше"
        val range = requireNotNull(lineAtCursor(left,right,100))
        assertEquals(96,range.start)
        assertEquals(106,range.end)
        assertEquals(0,lineAtCursor("","начало",0)?.start)
        assertEquals(5,lineAtCursor("конец","",5)?.end)
        assertNull(lineAtCursor("х\r","\nу",2))
        assertNull(lineAtCursor("х\n","\nу",2))
        assertNull(lineAtCursor("х","у",-1))
        assertNull(lineAtCursor("х","у",20))
        assertNull(lineAtCursor("х","у".repeat(LINE_WINDOW),1))
    }

    @Test fun manualCorrectionUsesBothHalvesOfTheSameWord() {
        val buffer = EditorBuffer()
        val typo = "Превет"
        for (i in 0 until typo.length) {
            val left = "Он сказал «" + typo.take(i)
            buffer.reset(left.length,left,typo.drop(i)+"», мир!")
            assertEquals(typo.drop(i),buffer.tail)
            val version = buffer.version
            assertEquals(typo.take(i),buffer.prefixForHint("Привет",version,false))
            buffer.edit(i,"Привет")
            assertEquals("Он сказал «Привет",buffer.before)
            assertEquals("",buffer.tail)
            assertNull(buffer.prefixForHint("Привет",version,false))
        }
        for (right in listOf("вет2","вет-то","вет’а","вет_","а".repeat(65)," вет",""))
            assertEquals(right,"",wordTail("Пре",right))
        for (left in listOf("@Пре","x-Пре","5Пре","a.Пре","/Пре"))
            assertEquals(left,"",wordTail(left,"вет"))
        buffer.reset(-1,"Пре","вет")
        assertEquals("",buffer.tail)
    }

    @Test fun editorWordUsesUtf16OffsetsAndKeepsInternalJoiners() {
        for (word in listOf("кто-нибудь","из-за","по‑русски","don't","l’été","е\u0301лка","𐐀test","тест42")) {
            val before = "🙂 «"
            for (i in 0..word.length) {
                val result = requireNotNull(wordAtCursor(before+word.take(i),word.drop(i)+"», ещё",300+before.length+i))
                assertEquals(300+before.length,result.start)
                assertEquals(300+before.length+word.length,result.end)
            }
        }
        assertNull(wordAtCursor("текст "," 🙂",6))
        assertNull(wordAtCursor("а".repeat(160),"",170))
        assertNull(wordAtCursor("","б".repeat(160),0))
        assertNull(wordAtCursor("слово","",-1))
        assertEquals(0,wordAtCursor("","Тест!",0)?.start)
    }

    @Test fun undoWordDeletionRequiresBothSidesAndOriginalCaret() {
        val text = "До  🙂 кто-нибудь  "
        val edit = WordDeletion(text,"после",text.length,wordEraseLength(text,2))
        assertEquals("🙂 кто-нибудь  ",edit.removed)
        assertTrue(edit.matches("До  ","после",4))
        assertFalse(edit.matches("До  ","после",3))
        assertFalse(edit.matches("До  ","другое",4))
        assertFalse(edit.matches("От  ","после",4))
        assertTrue(WordDeletion("Всё","",3,3).matches("","",0))
    }

    @Test fun truncatedDeletionNeverLeavesHalfOfALongWordOrEmoji() {
        val long = "а".repeat(4096)
        assertTrue(incompleteErase(long,5000,4096,4096))
        assertTrue(incompleteErase(long,-1,4096,4096))
        assertFalse(incompleteErase(long,4096,4096,4096))
        assertFalse(incompleteErase("два слова",200,5,160))
        assertTrue(incompleteErase("🙂".takeLast(1),1,1,160))
    }

    @Test fun coalescedAcknowledgementsWrapAndResetWithoutStaleOffsets() {
        val buffer = EditorBuffer()
        buffer.reset(500,"текст")
        repeat(180) { buffer.edit(0,"а") }
        assertFalse(buffer.acknowledge(616,616))
        assertTrue(buffer.acknowledge(617,617))
        assertTrue(buffer.acknowledge(650,650))
        assertFalse(buffer.acknowledge(649,649))
        buffer.reset(20,"новое")
        assertFalse(buffer.acknowledge(679,679))
        buffer.edit(0,"я")
        buffer.edit(1,"")
        buffer.edit(0,"ю")
        assertTrue(buffer.acknowledge(21,21))
        assertTrue(buffer.acknowledge(20,20))
        assertEquals("новоею",buffer.before)
    }

    @Test fun boundedContextMatchesStringEditsAcrossDifferentAlphabets() {
        val buffer = EditorBuffer()
        var text = "ж".repeat(159)
        buffer.reset(text.length,text)
        val random = kotlin.random.Random(226)
        repeat(500) {
            val removed = random.nextInt(0,minOf(10,text.length)+1)
            val insert = listOf("a","б","😀","word ","","ёжик","ı".repeat(180)).random(random)
            text = (text.dropLast(removed)+insert).takeLast(EditorBuffer.LIMIT)
            buffer.edit(removed,insert)
            assertEquals(text,buffer.before)
        }
    }

    @Test fun sparseReturnEventsMatchFineGrainedCursorMovement() {
        for (sign in listOf(-1,1)) {
            for (end in 0..39) {
                var fine = 4*sign
                for (x in 39 downTo end) fine = cursorSteps(x.toFloat()*sign,10f,fine)
                assertEquals("end=$end",fine,cursorSteps(end.toFloat()*sign,10f,4*sign))
            }
            assertEquals(-sign,cursorSteps(-19f*sign,10f,4*sign))
        }
        assertEquals(2,eraseSteps(69f,36f,4))
    }

    @Test fun punctuationUnderstandsBracketsAroundAbbreviationsAndLinks() {
        for (text in listOf("Сумма (руб.) ","См. (напр.) ","В книге (стр.) ","Цена 15 коп. ","(т. е.) "))
            assertFalse(text,sentenceStart(text))
        for (text in listOf("Сруб. ","Сумма (руб.)\n","Она сказала «Да!» ","(Готово.) "))
            assertTrue(text,sentenceStart(text))
        assertEquals(":",punctuationText("Ссылка (https",':',true))
        assertEquals(".",punctuationText("«WWW",'.',true))
        assertEquals(".",punctuationText("[www.example",'.',true))
        assertEquals(". ",punctuationText("(готово)",'.',true))
    }

    @Test fun russianPhraseOffersRequireMatchingContextAndKeepUndo() {
        for ((text,expected) in mapOf("Нужно учится" to "Нужно учиться","Она учиться " to "Она учится",
            "Он вернуться" to "Он вернётся","Я хочу вернется" to "Я хочу вернуться",
            "Он должен останется" to "Он должен остаться",
            "Из за " to "Из-за","Кое кто" to "Кое-кто","Я из под" to "Я из-под",
            "Я хочу чтобы" to "Я хочу, чтобы","Объясни как" to "Объясни, как")) {
            val offer = requireNotNull(phraseSuggestion(text)) { text }
            assertEquals(text,offer.before + offer.original)
            assertEquals(expected + " ",offer.before + offer.committed)
        }
        for (text in listOf("Они вернутся","Мне нравится","Она учится","надо учиться","Он будет учиться",
            "что бы","так же","за то","из  за","@из за","из\nза","из За","по русскому","дом.он учиться")) {
            assertNull(text,phraseSuggestion(text))
        }
    }

    @Test fun punctuationOffersPreserveCapitalizationAndTheExactUndoText() {
        for (text in listOf("Я думаю что","Спасибо что ","Пожалуйста, напиши когда","Подскажи как")) {
            val result = requireNotNull(phraseSuggestion(text))
            assertEquals(text,result.before + result.original)
            assertEquals(text.trimEnd()
                .let { it.substringBeforeLast(" ") + ", " + it.substringAfterLast(" ") } + " ",
                result.before + result.committed)
            assertTrue(result.matches(result.before + result.committed))
        }
        for (text in listOf(""," ","Что","я думаю, что","я думаю  что","незнаю что",
                "я думаю что  ","@думаю что","считаю что-то","ты знаешь что","я думаю\nчто")) {
            assertNull(text,phraseSuggestion(text))
        }
    }

    @Test fun abbreviationsAndWebPrefixesDoNotBreakTyping() {
        for (text in listOf("То есть т. е. ","т.к. ","См. рис. ","e.g. ","На стр. "))
            assertFalse(text,sentenceStart(text))
        for (text in listOf("Сюрприз. ","Я купил рис. ","Финал. ","Подходит. ","Встреча в ТЦ. ","рис.\n"))
            assertTrue(text,sentenceStart(text))
        assertEquals(":",punctuationText("Открой https",':',true))
        assertEquals(":",punctuationText("HTTP",':',true))
        assertEquals(".",punctuationText("WWW",'.',true))
        assertEquals(": ",punctuationText("неhttps",':',true))
    }

    @Test fun displayedCompletionFollowsTheLettersAppendedDuringLookup() {
        val b = EditorBuffer()
        b.reset(1,"H")
        val shown = b.version
        b.edit(0,"e")
        b.edit(0,"l")
        assertEquals("Hel",b.prefixForHint("Hello",shown,false))
        assertNull(b.prefixForHint("Hey",shown,false))
        assertNull(b.prefixForHint("hello",shown,false))
        assertNull(b.prefixForHint("Hello",shown,true))
        assertNull(b.prefixForHint("Hel",shown,false))
        // A current correction can intentionally differ from the input.
        assertEquals("Hel",b.prefixForHint("Hey",b.version,false))
        b.reset(3,"Я п")
        val russian = b.version
        b.edit(0,"р")
        assertEquals("пр",b.prefixForHint("привет",russian,false))
    }

    @Test fun aSelectionChangeOrAnEditInvalidatesOlderCompletions() {
        val b = EditorBuffer()
        b.reset(2,"He")
        val shown = b.version
        b.edit(1,"")
        b.edit(0,"e")
        assertNull(b.prefixForHint("Hello",shown,false))
        val beforeJump = b.version
        b.reset(2,"He")
        assertNull(b.prefixForHint("Hello",beforeJump,false))
        val beforeSpace = b.version
        b.edit(0," ")
        assertEquals("",b.prefixForHint("Hello",b.version,true))
        b.edit(0,"H")
        assertNull(b.prefixForHint("Hello",beforeSpace,false))
        val beforePaste = b.version
        b.edit(0,"el")
        assertNull(b.prefixForHint("Hello",beforePaste,false))
        b.reset(-1,"He")
        val unknown = b.version
        b.edit(0,"l")
        assertNull(b.prefixForHint("Hello",unknown,false))
    }

    @Test fun onlyFinalSelectionOfAnEditBatchIsDelivered() {
        val seen = mutableListOf<Pair<Int,Int>>()
        val updates = SelectionUpdates { start,end -> seen += start to end }
        updates.writing {
            updates.report(0,0)
            updates.writing { updates.report(9,9) }
            assertTrue(seen.isEmpty())
            updates.report(3,5)
        }
        assertEquals(listOf(3 to 5),seen)
        updates.writing {
            updates.report(2,2)
            updates.discardPending()
        }
        assertThrows(IllegalArgumentException::class.java) {
            updates.writing<Unit> { throw IllegalArgumentException("editor closed") }
        }
        updates.report(4,4)
        assertEquals(listOf(3 to 5,4 to 4),seen)
    }

    @Test fun orderedBackspaceRequiresKnownSimpleText() {
        val b = EditorBuffer()
        for (word in listOf("дж","a","É","і","қ","4"," ")) {
            b.reset(word.length,word)
            assertTrue(b.simpleBackspace())
        }
        for (word in listOf("","🦊","e\u0301","❤️","한")) {
            b.reset(word.length,word)
            assertFalse(b.simpleBackspace())
        }
        b.reset(-1,"selection")
        assertFalse(b.simpleBackspace())
        b.reset(2,"дж")
        b.edit(1,"")
        b.edit(0,"ф")
        assertEquals("дф",b.before)
    }

    @Test fun driftInsideKeyIsNotASwipe() {
        assertFalse(crossesGlideThreshold(1f,1f,27f,55f,28f,56f,.5f))
        assertFalse(crossesGlideThreshold(14f,28f,14f,58f,28f,56f,.7f))
        assertFalse(crossesGlideThreshold(36f,16f,76f,16f,72f,32f,.7f))
        assertFalse(crossesGlideThreshold(27f,27f,29f,27f,28f,56f,.5f))
    }

    @Test fun swipeAcrossRowsAndColumnsRespectsSensitivity() {
        assertTrue(crossesGlideThreshold(14f,28f,42f,28f,28f,56f,.7f))
        assertTrue(crossesGlideThreshold(14f,28f,14f,-28f,28f,56f,.7f))
        assertFalse(crossesGlideThreshold(14f,28f,42f,28f,28f,56f,1.1f))
        assertTrue(crossesGlideThreshold(14f,28f,40f,63f,28f,56f,1.1f))
    }

    @Test fun smallReversalsDoNotShakeCursorOrSelection() {
        for (direction in listOf(1,-1)) {
            var previous = 0
            val steps = listOf(9,10,9,10,19,20,19,17,7,0,-10).map { distance ->
                previous = cursorSteps(distance.toFloat()*direction,10f,previous)
                previous*direction
            }
            assertEquals(listOf(0,1,1,1,1,2,2,1,0,0,-1),steps)
            assertEquals(direction,spaceTarget(9f*direction,400,true,true,true,true,38f,10f,direction))
        }
    }

    @Test fun spaceGesturesRespectTogglesAndCursorLock() {
        fun target(dx: Int,ms: Long = 70,up: Boolean = false,tracking: Boolean = false,
                   language: Boolean = true,cursor: Boolean = true) =
            spaceTarget(dx.toFloat(),ms,up,tracking,language,cursor,38f,13f)
        assertEquals(0,target(9,up = true))
        assertEquals(0,target(20))
        assertEquals(-1,target(-20,up = true))
        assertEquals(1,target(20,language = false))
        assertEquals(SWITCH_LANGUAGE,target(-48))
        assertEquals(SWITCH_LANGUAGE,target(48,500,cursor = false))
        assertEquals(3,target(48,300))
        assertEquals(-3,target(-48,tracking = true))
        assertEquals(0,target(48,language = false,cursor = false))
    }

    @Test fun deleteGestureCanRetreatAndCancelWithoutBoundaryJitter() {
        var count = 0
        val positions = listOf(0,35,36,34,80,114,85,48,20,-50,45)
        assertEquals(listOf(0,0,1,1,2,3,2,1,0,0,1),positions.map {
            count = eraseSteps(it.toFloat(),36f,count)
            count
        })
    }

    @Test fun deleteDragBatchesOnlyCrossedWords() {
        val input = "один  два three   "
        assertEquals("один  ",input.dropLast(wordEraseLength(input,2)))
        assertEquals(input.length,wordEraseLength(input,4))
        assertEquals(0,wordEraseLength("",2))
    }

    private val dictionary = LocalDictionary(listOf("привет", "приветствую", "приз", "пригласить", "hello"))

    @Test fun disabledCapitalizationRespectsManualShift() {
        for (before in listOf("", "текст. ", "how? ", "abc\n")) {
            assertFalse(autoCapital(before,false))
            assertTrue(autoCapital(before,true))
        }
        assertFalse(autoCapital(null,true))
        assertEquals("i",glideCase("i",false,false,false))
        assertEquals("I",glideCase("i",false,false,true))
        assertEquals("Hello",glideCase("hello",true,false,false))
        assertEquals("ПРИВЕТ",glideCase("привет",true,true,false))
    }

    @Test fun automaticCommaDoesNotSplitDecimalNumbers() {
        for (before in listOf("да","yes","«слово»","(test)")) {
            assertEquals(", ",punctuationText(before,',',true))
            assertEquals(",",punctuationText(before,',',false))
        }
        for (before in listOf(null,""," ",",","3","цена 123")) assertEquals(",",punctuationText(before,',',true))
    }

    @Test fun punctuationRespectsEachSwitchAndStructuredText() {
        for (mark in punctuationMarks) {
            assertEquals("$mark ",punctuationText("слово",mark,true))
            assertEquals("$mark",punctuationText("word",mark,false))
            assertEquals("$mark",punctuationText("name@example.org",mark,true))
            assertEquals("$mark",punctuationText("https://example.org",mark,true))
        }
        assertEquals(":",punctuationText("12",':',true))
        assertEquals(".",punctuationText("3",'.',true))
        assertEquals("! ",punctuationText("серьёзно?",'!',true))
        assertTrue(sentenceStart("Готово! "))
        assertFalse(sentenceStart("План: "))
    }

    @Test fun undoRequiresTheSamePunctuationAndContext() {
        val correction = Correction("превет","привет","всем ",", ")
        assertTrue(correction.matches("всем привет, "))
        assertFalse(correction.matches("всем привет! "))
        assertFalse(correction.matches("всем привет, я"))
        assertFalse(correction.matches("мой привет, "))
    }

    @Test fun sentenceBoundaries() {
        listOf("", "Текст. ", "How? ", "Да!  ", "abc\n").forEach { assertTrue(sentenceStart(it)) }
        listOf("Слово ", "hi", "123.", "текст, ").forEach { assertFalse(sentenceStart(it)) }
    }

    @Test fun quotesBracketsAndIndentedLinesRespectAutoCaps() {
        for (text in listOf("«Привет!» ","(Done.) ","Она сказала «Да…») ","слово\n   ")) {
            assertTrue(text,autoCapital(text,true))
            assertFalse(text,autoCapital(text,false))
        }
        for (text in listOf("«Привет» ","(test) ","«Привет!»","слово, ")) assertFalse(text,autoCapital(text,true))
        assertEquals(".",punctuationText("адрес WWW.example",'.',true))
        assertEquals(", ",punctuationText("https://example.org готово",',',true))
    }

    @Test fun periodOnlyOnQuickSecondSpace() {
        assertTrue(doubleSpace("да ", 400))
        assertTrue(doubleSpace("one ", 50))
        assertFalse(doubleSpace("one ", 401))
        assertFalse(doubleSpace("Что? ", 80))
        assertFalse(doubleSpace(" ", 100))
    }

    @Test fun undoOnlyAtTheCorrection() {
        val edit = Correction("превет", "привет", "Это ")
        assertTrue(edit.matches("Текст. Это привет "))
        assertFalse(edit.matches("Это привет я"))
        assertFalse(edit.matches("То привет "))
    }

    @Test fun delayedTapRevalidatesTyposOnlyWithinTheSameWord() {
        val b = EditorBuffer()
        b.reset(5,"Преве")
        val shown = b.version
        b.edit(0,"т")
        fun tap(word: String) = b.prefixForHint(word,shown,false) {
            word in dictionary.suggest(it,autoCorrect = true).words
        }
        assertEquals("Превет",tap("Привет"))
        assertNull(tap("Приз"))
        b.reset(6,"Превет")
        assertNull(tap("Привет"))
    }

    @Test fun personalPriorityAndCase() {
        dictionary.personal = setOf("Призма", "helo")
        assertEquals(listOf("Призма","Привет","Приветствую"), dictionary.complete("При"))
        assertEquals("HELLO", dictionary.complete("HE").last())
        assertNull(dictionary.correct("Helo"))
        assertEquals("Привет", dictionary.correct("Превет"))
        assertEquals("THE", dictionary.correct("TEH"))
        assertTrue(dictionary.complete("").isEmpty())
    }

    @Test fun overlappingTapsSettleWithoutWaitingForRelease() {
        val order = PressOrder()
        var text = ""
        val first = order.begin { text += "а" }
        val second = order.begin { text += "б" }
        assertEquals("а",text)
        second.finish { text += "б" }
        first.finish { text += "а" }
        assertEquals("аб",text)
    }

    @Test fun cancellationAndGesturesDoNotBlockLetters() {
        val order = PressOrder()
        val press = order.begin { fail("unexpected commit") }
        press.detach()
        order.begin { fail("cancelled") }.finish()
        var fired = false
        order.begin { fired = true }
        order.settle()
        assertTrue(fired)
    }

    @Test fun queuedSecondThumbWinsOverPrematurePopup() {
        val order = PressOrder()
        var text = ""
        val first = order.begin { text += "д" }
        first.popupAt = 1370
        order.settle(1040)
        text += "ж"
        first.finish { text += ";" }
        assertEquals("дж",text)
    }

    @Test fun actualLongPressKeepsItsAlternativeWhenAnotherKeyIsPressed() {
        val order = PressOrder()
        var text = ""
        val first = order.begin { fail("held key settled as a short tap") }
        first.popupAt = 1370
        order.settle(1370)
        order.begin { text += "ж" }.settle(1410)
        first.finish { text += ";" }
        assertEquals("ж;",text)
    }

    @Test fun repeatAcceleratesWithFloor() {
        assertTrue(repeatDelay(0) > repeatDelay(10))
        assertEquals(32L,repeatDelay(1000))
        assertTrue(repeatDelay(10,175) < repeatDelay(10,50))
        assertEquals(20L,repeatDelay(1000,175))
    }

    @Test fun contextContinuations() {
        assertEquals("дела",dictionary.suggest("Привет, как ").words.first())
        assertEquals("дела",dictionary.suggest("Как д").words.first())
        assertEquals("you",dictionary.suggest("How are ").words.first())
        assertTrue(dictionary.suggest("thank you ").nextWord)
        assertEquals("точка",dictionary.suggest("моя точка моя ").words.first())
        assertTrue(dictionary.suggest("как ",false).words.isEmpty())
        assertTrue(dictionary.suggest("Как. ").words.isEmpty())
    }

    @Test fun conservativeCorrectionsAndFuzzyAlternatives() {
        val d = LocalDictionary(listOf("здравствуйте","tomorrow","клавиатура","friend","word","world"))
        assertEquals("Здравствуйте",d.correct("Здравствуйет"))
        assertEquals("tomorrow",d.correct("tomorrrow"))
        assertEquals("клавиатура",d.suggest("клавитура").words.first())
        assertEquals("friend",d.suggest("fruend").words.first())
        assertNull(d.correct("word"))
        assertNull(d.correct("unknown"))
        assertNull(d.correct("TomOrrow"))
        assertFalse(canCorrect("mail@helo", "helo"))
        assertFalse(canCorrect("https://teh", "teh"))
        assertTrue(canCorrect("type teh","teh"))
        d.personal = setOf("tomorrrow")
        assertNull(d.correct("tomorrrow"))
    }

    @Test fun coalescedAndExternalSelections() {
        val b = EditorBuffer()
        b.reset(0,"")
        b.edit(0,"а")
        b.edit(0,"б")
        val generation = b.version
        b.edit(0,"🙂")
        assertTrue(b.acknowledge(2,2))
        assertTrue(b.acknowledge(4,4))
        assertEquals("аб🙂",b.before)
        assertNotEquals(generation,b.version)
        assertFalse(b.acknowledge(1,2))
        assertFalse(b.acknowledge(2,2))
        b.edit(2,"в")
        assertEquals("абв",b.before)
        b.reset(-1,null)
        assertNull(b.before)
    }

    @Test fun sustainedOverlappingInputIsBoundedAndOrdered() {
        val order = PressOrder()
        val b = EditorBuffer()
        b.reset(0,"")
        val expected = "быстро test ".repeat(1000)
        var previous: PressOrder.Press? = null
        val actual = StringBuilder()
        expected.forEachIndexed { index, ch ->
            val pressed = order.begin {
                actual.append(ch)
                b.edit(0,ch.toString())
            }
            previous?.finish { fail("duplicate") }
            previous = pressed
            if (index % 5 == 0) order.settle()
        }
        order.settle()
        assertEquals(expected,actual.toString())
        assertEquals(expected.takeLast(EditorBuffer.LIMIT),b.before)
        assertEquals(expected.length,b.cursor)
    }

    @Test fun editsNearEitherEndOfAWord() {
        val d = LocalDictionary(listOf("plane","буква","friend"))
        // The word can only be found in the ending bucket after a leading edit.
        for (word in listOf("lane","xplane","olane","plae","planex","planr")) {
            assertTrue(word,"plane" in d.complete(word))
            assertNull(word,d.correct(word))
        }
        assertEquals(listOf("Буква"), d.complete("Юуква"))
        assertEquals(listOf("FRIEND"), d.complete("FRIEN"))
        assertTrue(d.complete("xlanx").isEmpty())
    }

    @Test fun sharedWordIndexKeepsPersonalWordsSeparate() {
        val index = WordIndex(listOf("привет","приз","природа","прибытие","мир"))
        val first = LocalDictionary(index)
        val second = LocalDictionary(index)
        first.personal = setOf("Прибой","ПРЕВЕТ")
        assertEquals(listOf("Прибой","привет","приз"),first.complete("при"))
        assertEquals(listOf("привет","приз","природа"),second.complete("при"))
        assertNull(first.correct("превет"))
        assertEquals("привет",second.correct("превет"))
    }

    @Test fun fastPressOnlyAppliesToUnambiguousLetters() {
        val order = PressOrder()
        assertTrue(order.immediate(true,"Ф","",false))
        assertTrue(order.immediate(true,"b","",false))
        assertFalse(order.immediate(false,"ф","",false))
        assertFalse(order.immediate(true,"е","6ё",false))
        assertFalse(order.immediate(true,"ь","ъ",false))
        assertFalse(order.immediate(true,"A","",true))
        assertFalse(order.immediate(true," ","",false))
    }

    @Test fun rapidEditsCoalesceHintsAndResetAtPauses() {
        val cadence = TypingCadence()
        cadence.record(0)
        cadence.record(75)
        assertEquals(42L,cadence.hintDelay(42))
        cadence.record(155)
        assertEquals(120L,cadence.hintDelay(42))
        assertEquals(160L,cadence.hintDelay(160))
        cadence.record(400)
        assertEquals(42L,cadence.hintDelay(42))
        cadence.record(450)
        cadence.record(500)
        cadence.reset()
        assertEquals(70L,cadence.hintDelay(70))
    }

    @Test fun uninterruptedTypingCannotKeepPostponingCompletions() {
        val cadence = TypingCadence()
        for (time in listOf(0L,60L,120L,180L)) cadence.record(time)
        assertEquals(60L,cadence.hintDelay(42))
        assertEquals(30L,cadence.hintDelay(28,90))
        assertEquals(120L,cadence.hintDelay(115,null))
        cadence.record(241)
        assertEquals(0L,cadence.hintDelay(42))
        cadence.lookupStarted(242)
        cadence.record(300)
        assertEquals(62L,cadence.hintDelay(42))
        cadence.record(550)
        assertEquals(28L,cadence.hintDelay(28,90))
        cadence.reset()
        assertFalse(cadence.rapid)
    }

    @Test fun burstAnimationRecoversAfterPause() {
        val rhythm = TypingCadence()
        listOf(1L,80L,185L).forEach(rhythm::record)
        assertTrue(rhythm.rapid)
        rhythm.record(291)
        assertFalse(rhythm.rapid)
    }

    @Test fun hintThresholdOnlyAppliesToCurrentWord() {
        assertFalse(tooLongForHints("предыдущее " + "я".repeat(64)))
        assertTrue(tooLongForHints("я".repeat(65)))
        assertFalse(tooLongForHints("a".repeat(100) + " "))
    }

    @Test fun boundedEditorSuffixMatchesSelectionReplacements() {
        val buffer = EditorBuffer()
        buffer.reset(0,"")
        var text = ""
        for (chunk in listOf("я".repeat(159), "abcdef", "", "😀", "w".repeat(32000), "е")) {
            val remove = minOf(2,text.length)
            text = text.dropLast(remove) + chunk
            buffer.edit(remove,chunk)
            val retained = requireNotNull(buffer.before)
            assertTrue(text.endsWith(retained))
            assertTrue(retained.length in minOf(text.length,EditorBuffer.LIMIT - 2)..EditorBuffer.LIMIT)
            assertEquals(text.length,buffer.cursor)
        }
    }

    @Test fun dialogueAndQuotedSentences() {
        for (text in listOf("«","— ","Вопрос? — ","Готово. (","Ответ: «","Hi! \"","\"Yes!\" ","строка\n  — «"))
            assertTrue(text,sentenceStart(text))
        for (text in listOf("В слове «","поезд — ","слово (","стр. «","План: ","\"слово\" ","почта@example.com"))
            assertFalse(text,sentenceStart(text))
    }

    @Test fun uriColonDoesNotAddSpace() {
        for (text in listOf("(FTP","Ссылка tg","mailto","tel","SMS"))
            assertEquals(":",punctuationText(text,':',true))
        assertEquals(": ",punctuationText("hotel",':',true))
    }

    @Test fun thumbRollAtFarEdge() {
        assertFalse(crossesGlideThreshold(2f,20f,31f,20f,30f,48f,.7f))
        assertFalse(crossesGlideThreshold(29f,20f,-1f,20f,30f,48f,.7f))
        assertTrue(crossesGlideThreshold(2f,20f,35f,20f,30f,48f,.7f))
    }
}
