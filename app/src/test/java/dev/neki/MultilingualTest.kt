package dev.neki

import org.junit.Assert.*
import org.junit.Test

class MultilingualTest {
    private fun index(language: Language, vararg words: String) = WordIndex(words.toList(),LetterLayout(language))
    private val english = index(Language.EN,"good","morning","more","motor","moment","commodity","coming","hello","friend")
    private val german = index(Language.DE,"guten","morgen","montag","motor","fruend")
    private val paired = LocalDictionary(english,german)

    @Test fun secondLanguageFollowsUserOrderAndScript() {
        val order = listOf(Language.RU,Language.EN,Language.FR,Language.UK)
        assertEquals(Language.UK,pairedLanguage(Language.RU,order))
        assertEquals(Language.FR,pairedLanguage(Language.EN,order))
        assertEquals(Language.RU,pairedLanguage(Language.EN,order.take(2)))
        assertNull(pairedLanguage(Language.EN,listOf(Language.EN)))
    }

    @Test fun mixCompletionsPreferContextAndPreserveCase() {
        assertEquals(listOf("morning","more","morgen"),paired.suggest("mo").words)
        assertEquals("Morgen",paired.suggest("Guten Mo").words.first())
        assertEquals("morgen",paired.suggest("Guten ").words.first())
        assertEquals("morning",paired.suggest("Good mo").words.first())
        assertTrue(paired.suggest("Guten ",predict = false).words.isEmpty())
        assertEquals(1,paired.suggest("mot").words.count { it == "motor" })
        assertEquals("привет",LocalDictionary(english,index(Language.RU,"привет")).suggest("при").words.first())
    }

    @Test fun knownForeignWordsCannotBeAutoReplaced() {
        assertEquals("friend",LocalDictionary(english).automaticCorrection("fruend",2))
        assertNull(paired.automaticCorrection("fruend",2))
        assertNull(paired.suggest("fruend",autoCorrect = true,level = 2).correction)
        assertNull(paired.builtIn.automaticCorrection("fruend",2))
        paired.personal = setOf("mosaic")
        assertEquals("mosaic",paired.suggest("mo").words.first())
        assertFalse("mosaic" in paired.builtIn.suggest("mo").words)
    }

    @Test fun contextualCorrectionsAreConservative() {
        val dictionary = LocalDictionary(english)
        assertEquals("morning",dictionary.automaticCorrection("moring",1,"good moring"))
        assertEquals("Morning",dictionary.automaticCorrection("Morhing",1,"good Morhing"))
        assertNull(dictionary.automaticCorrection("moring",1,"good. moring"))
        assertNull(dictionary.automaticCorrection("moring",0,"good moring"))
        assertNull(dictionary.automaticCorrection("more",1,"good more"))
        assertNull(dictionary.automaticCorrection("morn",1,"good morn"))
        dictionary.learnedNext = mapOf("our" to listOf("house","horse"))
        assertNull(dictionary.automaticCorrection("hose",1,"our hose"))
        assertEquals("much",dictionary.suggest("Thank you so ").words.first())
        assertEquals("порядке",dictionary.suggest("Всё в ").words.first())
    }

    @Test fun noisyDenselySampledGesturesAndZeroSegments() {
        val layout = requireNotNull(english.layout)
        val path = "hello".map { layout.center(it)!! }
        val samples = buildList {
            for ((a,b) in path.zipWithNext()) for (i in 0..20) {
                val offset = if (i % 2 == 0) .09f else -.09f
                add(Knot(a.x+(b.x-a.x)*i/20+offset,a.y+(b.y-a.y)*i/20-offset))
            }
        }
        assertEquals("hello",paired.glide(samples,false,"").first())
        assertTrue(paired.glide(listOf(path[0],Knot(Float.NaN,0f)),false,"").isEmpty())
        assertNull(layout.center('猫'))
    }
}
