package dev.neki

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class LexiconTest {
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
