package dev.neki

import org.junit.Assert.*
import org.junit.Test

class DecorativeTest {
    @Test fun alphabetsAndDigitsKeepTheirBoundaries() {
        assertEquals("Ⓐⓩ ⓪①⑨!",decorate("Az 019!",8))
        assertEquals("Ａｚ０９",decorate("Az09",9))
        for (i in writingStyles.indices.filterNot(::usesCurrentLayout)) {
            val text = decorate("Az09",i)
            assertEquals(4,text.codePointCount(0,text.length))
            assertEquals("Я 🐈",decorate("Я 🐈",i))
        }
        assertEquals(writingStyles.size,writingStyles.indices.map { decorate("Ab9",it) }.distinct().size)
    }

    @Test fun marksKeepRussianTextAndEmojiIntact() {
        assertEquals("Ё\u0332ж\u0332!",decorate("Ёж!",10))
        for (i in writingStyles.indices.filter(::usesCurrentLayout)) {
            val sample = "Яa7, 👩‍💻 1️⃣"
            val decorated = decorate(sample,i)
            assertEquals(sample.length+3,decorated.length)
            assertTrue(decorated.endsWith(", 👩‍💻 1️⃣"))
            assertEquals(decorated,decorate(decorated,i))
        }
    }

    @Test fun searchGesturesUseTheLocalQueryOnly() {
        assertEquals("привет","".withSearchWord("привет"))
        assertEquals("привет мир","привет".withSearchWord("мир"))
        assertEquals("hello world","hello ".withSearchWord("world"))
        assertEquals("hello","hello".withSearchWord("world",10))
        assertEquals("hello","hello ".withoutLastCodePoint())
        assertEquals("hello","hello👋".withoutLastCodePoint())
        assertEquals("цвето","цветок".withoutLastCodePoint())
    }
}
