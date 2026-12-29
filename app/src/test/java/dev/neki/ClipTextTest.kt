package dev.neki

import org.junit.Assert.*
import org.junit.Test

class ClipTextTest {
    @Test fun extractClipboardPartsWithoutChangingOriginalOrRepeatingEntries() {
        val value = "Почта a@example.org, a@example.org\r\n  Тел. +7 (999) 123-45-67\n\n(https://example.org/a_(b)). "
        val parts = clipFragments(value)
        assertEquals("Почта a@example.org, a@example.org Тел. +7 (999) 123-45-67 (https://example.org/a_(b)).",parts.first().value)
        assertEquals(listOf("https://example.org/a_(b)","a@example.org","+79991234567"),parts.drop(1).map { it.value })
        assertTrue(clipFragments("https://example.org").isEmpty())
        assertTrue(clipFragments("Код 031-829 для a@example.org").isEmpty())
        assertTrue(clipFragments("Код 12345 или 56789 для www.example.org").isEmpty())
        assertTrue(clipFragments("x".repeat(32000)+" a@example.org").isEmpty())
        assertEquals(4,clipFragments((1..100).joinToString(" ") { "https://example.org/$it" }).size)
    }

    @Test fun catCopiesKeepTheirPlacesUntilFound() {
        var game = CatRound()
        for (count in 3..5) {
            assertEquals(count,game.count)
            assertFalse(game.won)
            val target = game.original
            assertTrue(target in 0 until count)
            val copy = (target+1)%count
            game = game.tap(copy)
            assertEquals(copy,game.last)
            assertEquals(target,game.original)
            game = game.tap(target)
            assertEquals(-1,game.last)
        }
        assertTrue(game.won)
        assertEquals(3,game.misses)
        assertSame(game,game.tap(0))
    }

    @Test fun codesAreNotHistoryAndOnlyUniqueDigitsCanBeOffered() {
        for ((text,code) in mapOf(" 0123 " to "0123","123 456" to "123456","Код подтверждения: 031-829" to "031829",
            "Ваш код для входа — 123456. Никому его не сообщайте." to "123456",
            "Your verification code is 009821" to "009821","7290 is your OTP" to "7290",
            "PIN: 5894" to "5894","Код 1234 или 5678" to "","00000000" to "00000000")) {
            assertEquals(text,code,clipboardCode(text))
        }
        for (text in listOf("заказ 123456", "В 2025 году", "123","123456789",
            "+7 (999) 123-45-67","https://example.org/123456","кодировка 1234","Код не пришёл"))
            assertNull(text,clipboardCode(text))
    }

    @Test fun clipboardKindsRecognizeMixedTextAndFormattedPhoneNumbers() {
        val value = "Почта User+test@example.org, сайт https://пример.рф/a?q=1, тел. +7 (912) 345-67-89"
        for (kind in listOf(ClipKind.EMAIL,ClipKind.PHONE,ClipKind.LINKS)) assertTrue(kind.recognizes(value))
        assertTrue(ClipKind.LINKS.recognizes("WWW.example.org"))
        assertFalse(ClipKind.LINKS.recognizes("a@www.example.org"))
        assertFalse(ClipKind.EMAIL.recognizes("a@b"))
        assertFalse(ClipKind.PHONE.recognizes("2026-05-13"))
        assertFalse(ClipKind.PHONE.recognizes("1234567890123456"))
        assertTrue(matchesClipQuery(value,"79123456789"))
        assertTrue(matchesClipQuery(value,"345678"))
        assertTrue(matchesClipQuery(value,"ПРИМЕР"))
        assertFalse(matchesClipQuery(value,"111333"))
        assertTrue(matchesClipQuery("я".repeat(32000)+"🦊 Найди меня","найди МЕНЯ"))
    }

    @Test fun everyLayerPreservesSupplementaryCharacters() {
        val input = "а".repeat(31999) + "🦊" + "x".repeat(31997) + "🌱" + "е́\n".repeat(40000)
        for (limit in listOf(2,2000,32000,Int.MAX_VALUE)) {
            var start = 0
            val output = StringBuilder()
            while (start < input.length) {
                val end = input.chunkEnd(start,limit)
                assertTrue(end in start+1..minOf(input.length.toLong(),start.toLong()+limit).toInt())
                val part = input.substring(start,end)
                output.append(String(part.toByteArray(),Charsets.UTF_8))
                start = end
            }
            assertEquals(input,output.toString())
        }
    }

    @Test fun commitStopsAtFirstRejectionAndReportsOnlyAcceptedText() {
        val input = "a".repeat(31999) + "🚀".repeat(50000)
        var sent = 0
        assertEquals(31999,input.commitParts { ++sent == 1 })
        assertEquals(2,sent)
        assertEquals(-1,"a".commitParts { false })
        val output = StringBuilder()
        assertEquals(input.length,input.commitParts { output.append(it); true })
        assertEquals(input,output.toString())
    }

    @Test fun shortInputUsesOneCommit() {
        val input = "и".repeat(32000)
        assertEquals(input.length,input.commitParts { assertSame(input,it); true })
        assertEquals(0,"".commitParts { true })
    }
}
