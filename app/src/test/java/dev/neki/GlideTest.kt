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
}
