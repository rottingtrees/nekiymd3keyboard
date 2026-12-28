package dev.neki

import org.junit.Assert.*
import org.junit.Test

class RussianGrammarTest {
    @Test fun phraseEditsRecheckTheAnchorAndNeverDuplicateASeparator() {
        val change = requireNotNull(phraseSuggestion("Вот новый книга"))
        val left = "Вот новый кни"
        val right = "га,"
        val actual = requireNotNull(change.atCaret(left,right,"га"))
        assertEquals("новая книга",actual.committed)
        assertEquals("новый книга",actual.original)
        assertNull(change.atCaret("Там новый кни",right,"га"))
        assertNull(change.atCaret(left,"ги,","га"))
        assertNull(change.atCaret(left,"гами","га"))
        assertNull(change.atCaret("Вот новый книга","ми",""))
        assertEquals("новая книга",change.atCaret("Вот новый книга"," ","")?.committed)
        assertEquals("новая книга ",change.atCaret("Вот новый книга","","")?.committed)
    }

    private fun checkOffer(input: String,expected: String) {
        for (source in listOf(input,"Пример «$input","$input ")) {
            val edit = requireNotNull(phraseSuggestion(source)) { source }
            assertEquals(source,edit.before + edit.original)
            assertEquals(source,source.trimEnd().dropLast(input.length) + expected + " ",edit.before + edit.committed)
            assertTrue(edit.matches(edit.before + edit.committed))
            assertNull(expected,phraseSuggestion(expected))
        }
    }

    @Test fun spellingNeedsATapEvenOnStrongCorrection() {
        val cases = mapOf("Стекляный" to "Стеклянный","Деревяная" to "Деревянная","Оловяное" to "Оловянное",
            "Ветренный" to "Ветреный","временого" to "временного","Серебрянные" to "Серебряные","Кожанный" to "Кожаный",
            "Преехать" to "Приехать","Преклеить" to "Приклеить","Зделать" to "Сделать",
            "Безплатно" to "Бесплатно","Расказать" to "Рассказать","Хочеш" to "Хочешь",
            "Видешь" to "Видишь","Неразу" to "Ни разу","Непонимаю" to "Не понимаю")
        val d = LocalDictionary(WordIndex(cases.values.map { it.lowercase() },LetterLayout(Language.RU)))
        for ((input,expected) in cases) {
            checkOffer(input,expected)
            for (level in 0..2) {
                assertNull(input,d.automaticCorrection(input,level))
                assertNull(input,d.suggest(input,autoCorrect = true,level = level).correction)
            }
        }
    }

    @Test fun negationAndAgreement() {
        for ((input,expected) in mapOf("Ни могу" to "Не могу","Не разу" to "Ни разу",
                "Ни кто не" to "Никто не","Ни чего не" to "Ничего не",
                "Она пришёл" to "Она пришла","Они не был" to "Они не были","Мы работал" to "Мы работали",
                "Оно была" to "Оно было","Новый книга" to "Новая книга","Красивый девушка" to "Красивая девушка",
                "Важная сообщение" to "Важное сообщение","Новая телефон" to "Новый телефон",
                "Умный дети" to "Умные дети","К школа" to "К школе","Для новый проект" to "Для нового проекта",
                "Перед новая школа" to "Перед новой школой",
                "К новый дом" to "К новому дому","О важный вопрос" to "О важном вопросе",
                "Без деньги" to "Без денег","К старые друзья" to "К старым друзьям",
                "Для хороший друг" to "Для хорошего друга","Большой окно" to "Большое окно",
                "Иду в школе" to "Иду в школу","Была на работу" to "Была на работе",
                "Поеду в офисе" to "Поеду в офис","Сидим в офис" to "Сидим в офисе")) checkOffer(input,expected)
    }

    @Test fun guardAmbiguousAndStructuredText() {
        for (s in listOf("не раз","ни разу","не один","не кто иной","ни рыба ни мясо",
            "жареная","жаренная","пребывать","прибывать","она пришла","он пришел","я пришла",
            "она не знала","мы были","Вы пришли","новая школа","старые книги","для новой школы",
            "о новости","в школу","две книги","по дом","@ни могу","она, был","она  был",
            "мы\nпришёл","ПЕРЕД ДОМ","до ДОМ","преЕхать","/зделал","mail.зделать","#хочеш"))
            assertNull(s,phraseSuggestion(s))
    }
}
