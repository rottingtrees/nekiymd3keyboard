package dev.neki

import org.junit.Assert.*
import org.junit.Test

class ScientificTest {
    private fun checkAnswers(vararg examples: Pair<String,String>) {
        for ((source,label) in examples) {
            val text = "Итого $source"
            assertTrue(source,mathEnding(text))
            assertEquals(source,InlineOffer(source,label),calculation(text))
        }
    }

    @Test fun arithmeticInsideMessages() {
        for ((text,expected) in listOf(
            "Итого:2+3" to "Итого:5", "Считай, 2 + 3 рублей." to "Считай, 5 рублей.",
            "Было 10, 2+3 осталось" to "Было 10, 5 осталось",
            "Цена 3,5×2, включая доставку" to "Цена 7, включая доставку",
            "Проверим 5! " to "Проверим 120 ", "Ответ √144+log(2; 8) верный" to "Ответ 15 верный",
            "Сначала 2+3, потом 3*4" to "Сначала 2+3, потом 12")) {
            assertTrue(text,mathEnding(text))
            val offer = requireNotNull(calculation(text)) { text }
            assertEquals(text,expected,text.removeSuffix(offer.suffix) + offer.label + offer.tail)
        }
        for (text in listOf("Пиши x2+3 тут","Цена 1..2+3 руб","Итого 2+3/0 руб","1 2+3","2+".repeat(50)+"2"))
            assertNull(text,calculation(text))
    }

    @Test fun spaceCalculatesOnlyTheCurrentExpressionAndRetainsTheOriginal() {
        for ((example,result) in listOf("2+2" to "4","2+3" to "5","√144" to "12","4500−15%" to "3825",
                "2 + 3 × 4" to "14","log(2;8)" to "3","0,1+0,2" to "0,3")) {
            val text = "Итого: $example"
            val change = requireNotNull(calculationOnSpace(text))
            assertEquals(change,calculationOnSpace(text,calculation(text)))
            assertEquals(example,change.original)
            assertEquals("$result ",change.committed)
            assertTrue(change.matches("Итого: $result "))
            assertFalse(change.matches("Итого: $result x"))
        }
        for (text in listOf("Вчера 2+3 рубля","2+","1/0","2026-02-14","23/04/2026",
            "Телефон 555-12-34","Скидка 20%","Привет!","2+3 ","42","https://example.org/2+3"))
            assertNull(text,calculationOnSpace(text))
    }

    @Test fun roots() = checkAnswers(
        "√144" to "12", "∛27" to "3", "∛-8" to "-2", "√(25+11)" to "6",
        "sqrt(2,25)" to "1,5", "cbrt(-125)" to "-5", "root(4;81)" to "3",
        "root(3; -27)" to "-3", "√√16" to "2", "√144+log(2;8)" to "15"
    )

    @Test fun logarithms() = checkAnswers(
        "log(100)" to "2", "LOG10(0,01)" to "-2", "ln(e)" to "1",
        "log(2;8)" to "3", "log2(32)" to "5", "lg(1000)" to "3",
        "ln(exp(2))" to "2", "log(0,5;4)" to "-2", "log(3;√81)" to "2"
    )

    @Test fun precedence() = checkAnswers(
        "2^10" to "1024", "-2^2" to "-4", "(-2)^2" to "4", "2^-3" to "0,125",
        "2^3^2" to "512", "3²+2³" to "17", "2√9" to "6", "2(3+1)" to "8",
        "5!" to "120", "0!" to "1", "abs(-3)" to "3",
        "4^0.5" to "2", "100-15%" to "85", "2*3!+4" to "16"
    )

    @Test fun angles() = checkAnswers(
        "sin(30°)" to "0,5", "cos(π)" to "-1", "sin(2π)" to "0",
        "tan(pi/4)" to "1", "cot(π/4)" to "1", "cos(90°)" to "0",
        "asin(0)+acos(1)+atan(0)" to "0", "COS(0)" to "1"
    )

    @Test fun invalidOrUnbounded() {
        for (s in listOf("√(-1)","log(0)","ln(-1)","log(1;8)","log(-2;8)","log(2;0)",
            "tan(90°)","cot(0)","asin(2)","root(0;8)","root(2;-1)","2^1001","0^0",
            "0^-2","41!","3,5!","cos(2;4)","sqrt()","√","exp(9999)","2^3^20",
            "xlog(100)","hello2+3","https://example.com/2+3","sin(1","3+unknown(4)"))
            assertNull(s,calculation(s))
    }

    @Test fun symbolsAreReachable() {
        val choices = ('0'..'6').joinToString("") { keyVariants(1,it) }
        assertTrue("°!²√³∛^%π".all { it in choices })
    }
}
