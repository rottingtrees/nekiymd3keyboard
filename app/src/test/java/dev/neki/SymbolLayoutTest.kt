package dev.neki

import org.junit.Assert.*
import org.junit.Test

class SymbolLayoutTest {
    @Test fun bothLanguagesHaveTheSameGeometryAndPunctuation() {
        for (ru in listOf(true,false)) {
            val first = symbolRows(1,ru)
            val second = symbolRows(2,ru)
            for (page in listOf(first,second)) assertEquals(listOf(10,10,7),page.map { it.length })
            assertEquals(if (ru) '₽' else '$',first[1][2])
            assertEquals("*\"':;!?",first.last())
            val all = (first+second).joinToString("")
            assertEquals(all.length,all.toSet().size)
            for (c in "\\/%<>[]{}₽$") assertTrue(c in all)
            assertEquals("©®™",keyVariants(2,'✓'))
        }
    }
}
