package dev.neki

import org.junit.Assert.*
import org.junit.Test

class ClipTextTest {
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
