package dev.neki

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DeepLTest {
    @Test fun freeAndProAreSeparate() {
        assertEquals("https://api-free.deepl.com/v2/translate",DeepL.endpoint("example:fx"))
        assertEquals("https://api.deepl.com/v2/translate",DeepL.endpoint("example"))
    }

    @Test fun sendsOnlyDraftAndLanguagePair() {
        val text = "Привет, 🌍!\n\"Test\""
        val body = JSONObject(DeepL.payload(Direction(Language.RU,Language.EN),text).decodeToString())
        assertEquals(3,body.length())
        assertEquals("RU",body.getString("source_lang"))
        assertEquals("EN-US",body.getString("target_lang"))
        assertEquals(text,body.getJSONArray("text").getString(0))
    }

    @Test fun rejectsOversizeAndUnsupportedPairsBeforeNetwork() {
        assertThrows(TranslationError::class.java) { DeepL.payload(Direction(Language.KK,Language.EN),"тест") }
        assertThrows(TranslationError::class.java) { DeepL.payload(Direction(Language.RU,Language.EN),"я".repeat(70000)) }
    }

    @Test fun serviceResponsesDoNotExposeRawErrors() {
        assertEquals("Hi",DeepL.parse(200,"""{"translations":[{"text":"Hi"}]}"""))
        for (status in listOf(403,429,456,500)) {
            val failure = assertThrows(TranslationError::class.java) { DeepL.parse(status,"private") }
            assertFalse(failure.message!!.contains("private"))
        }
    }
}
