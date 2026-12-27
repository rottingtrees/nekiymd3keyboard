package dev.neki

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class LexiconTest {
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
