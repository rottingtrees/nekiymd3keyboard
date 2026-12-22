package dev.neki

import org.junit.Assert.*
import org.junit.Test

class GlideTest {
    private val index = WordIndex(listOf("привет","пример","привезти","пока","hello","help","held","world","word"))
    private fun path(word: String) = word.map { requireNotNull(Glide.center(it)) }

    @Test fun bothLanguagesAndNoisyCurves() {
        for (word in listOf("привет","пример","hello","world","пока")) {
            val noisy = path(word).map { Knot(it.x+.13f,it.y-.1f) }
            assertEquals(word,Glide.decode(noisy,word.first() !in 'a'..'z',index,emptySet()).first())
        }
        assertTrue(Glide.decode(path("hello"),true,index,emptySet()).isEmpty())
    }

    @Test fun repeatedLettersPersonalWordsAndTaps() {
        assertTrue(Glide.decode(path("фф"),true,index,emptySet()).isEmpty())
        assertEquals("hello",Glide.decode(path("helo"),false,index,emptySet()).first())
        assertEquals("неки",Glide.decode(path("неки"),true,index,setOf("неки")).first())
    }

    @Test fun adjacentTyposMustBeUnambiguous() {
        val dictionary = LocalDictionary(listOf("friend","привет","almost","posted","pasted"))
        assertEquals("friend",dictionary.correct("fruend"))
        assertEquals("Привет",dictionary.correct("Привкт"))
        assertNull(dictionary.correct("almost"))
        assertNull(dictionary.correct("FrUend"))
        assertNull(LocalDictionary(listOf("friend","fryend")).correct("fruend"))
        dictionary.personal = setOf("fruend")
        assertNull(dictionary.correct("fruend"))
    }

    @Test fun actualRowPitchMatchesKeyCenters() {
        for (layout in listOf(english,russian)) {
            for (row in layout) {
                val first = requireNotNull(Glide.center(row.first()))
                val last = requireNotNull(Glide.center(row.last()))
                assertEquals(last.x,first.x + (row.length-1)*Glide.pitch(row.first()),.001f)
            }
        }
        assertNull(Glide.center('猫'))
    }
}
