package dev.neki

import org.junit.Assert.*
import org.junit.Test

class RussianContextTest {
    private fun check(input: String,expected: String) {
        for (space in listOf(""," ")) {
            val typed = input + space
            val edit = requireNotNull(phraseSuggestion(typed)) { typed }
            assertEquals(typed,edit.before + edit.original)
            assertEquals(input,expected + " ",edit.before + edit.committed)
            assertNull(expected,phraseSuggestion(expected))
        }
    }

    @Test fun similarPrepositionsNeedSpecificNeighbours() {
        check("Имей ввиду","Имей в виду")
        check("Я имела ввиду","Я имела в виду")
        check("Не смотря на дождь","Несмотря на дождь")
        check("Хочу узнать на счет поездки","Хочу узнать насчёт поездки")
        check("Спросить на счёт встречи","Спросить насчёт встречи")
        for (text in listOf("Ввиду дождя","Она шла не смотря на экран","Перевести на счёт",
            "Имей\nввиду","@имей ввиду","Спросить на счёт")) assertNull(text,phraseSuggestion(text))
    }

    @Test fun particlesDependOnTheirNeighbours() {
        check("Я хочу что бы","Я хочу, чтобы")
        check("Чтобы мне почитать","Что бы мне почитать")
        check("Что бы успеть","Чтобы успеть")
        check("Чтобы ты ни","Что бы ты ни")
        check("Точно также","Точно так же")
        check("Также быстро как","Так же быстро, как")
        check("А так же можно","А также можно")
        check("Спасибо зато что","Спасибо за то, что")
        check("Но за то удобно","Но зато удобно")
        check("Причём тут","При чём тут")
        check("При чём сразу","Причём сразу")
        check("В течении недели","В течение недели")
    }

    @Test fun contextualYoAndParonyms() {
        check("Мне все равно","Мне всё равно")
        check("Все получилось","Всё получилось")
        check("Я пришел домой","Я пришёл домой")
        check("Еще раз","Ещё раз")
        check("Ее зовут","Её зовут")
        check("Одеть пальто","Надеть пальто")
        check("Надень ребёнка","Одень ребёнка")
        check("Представить доступ","Предоставить доступ")
        check("Оплатить за проезд","Оплатить проезд")
    }

    @Test fun punctuationRequiresIntactContext() {
        check("Когда я пришёл он","Когда я пришёл, он")
        check("Я знаю почему","Я знаю, почему")
        check("К сожалению мы","К сожалению, мы")
        check("Привет Андрей","Привет, Андрей")
        check("Спасибо друзья","Спасибо, друзья")
        check("Выйдя из дома я","Выйдя из дома, я")
        check("Письмо отправленное вчера было","Письмо, отправленное вчера, было")
        check("Книга, прочитанная мной мне","Книга, прочитанная мной, мне")
        check("Жизнь это","Жизнь — это")
        check("Скажу одно я","Скажу одно: я")
        val speech = requireNotNull(phraseSuggestion("Она сказала «"))
        assertEquals("Она сказала: «",speech.before + speech.committed)
        assertEquals("Она сказала «",speech.before + speech.original)
    }

    @Test fun noRewriteWithoutEvidence() {
        for (text in listOf("что бы","так же","за то","при чём","Что бы мне","чтобы","Он также работает",
                "Также важно","Я хочу, чтобы","Спасибо за то, что","Не знаю, что бы мне почитать",
                "Я сделал это чтобы мне подарить","Все дети","Все пришли","Все хорошо знают",
                "Она одела дочку","Надел пальто","Привет от","привет андрей","Он сказал: «",
                "Передай привет Андрей","Я конечно не уверен","Да, конечно, я","Это возможно",
                "В течении реки","НАдеТЬ ребёнка","@одеть пальто","url.все равно","я\nхочу  что бы",
                "сказал\n«","Все  равно","СЕГОДНЯ ВСЕ РАВНО","привет, Андрей","День когда-то"))
            assertNull(text,phraseSuggestion(text))
    }

    @Test fun midWordPreservesPunctuationAndChecksBothSides() {
        val edit = requireNotNull(phraseSuggestion("Мне все равно"))
        assertEquals("всё равно",edit.atCaret("Мне все ра","вно,","вно")?.committed)
        assertNull(edit.atCaret("Вам все ра","вно,","вно"))
        assertNull(edit.atCaret("Мне все ра","вны","вно"))
    }
}
