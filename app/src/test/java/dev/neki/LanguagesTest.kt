package dev.neki

import org.junit.Assert.*
import org.junit.Test

class LanguagesTest {
    @Test fun everyAlphabetHandlesLongPressAndGlide() {
        val examples = listOf("привет","hello","привіт","прывітанне","сәлем","grüße","français","mañana")
        Language.entries.zip(examples).forEach { (lang,word) ->
            val layout = LetterLayout(lang)
            assertTrue(lang.valid(lang.rows))
            assertTrue(lang.accepts(word))
            val dict = LocalDictionary(WordIndex(listOf(word),layout))
            val trace = word.map { requireNotNull(layout.center(it)) }
            assertEquals(word,dict.glide(trace,!lang.latin,"").first())
            assertEquals(word,dict.complete(word.take(2)).first())
            assertTrue(learnableWord(word))
            val available = lang.rows.flatMapIndexed { i,row -> row.mapIndexed { j,c -> c+layout.options(i,j,c) } }.joinToString("")
            for (ch in lang.alphabet) assertTrue("$lang / $ch",ch in available)
        }
    }

    @Test fun everyBundledLanguageHasFullAlphabetCoverage() {
        val assets = listOf("src/main/assets","app/src/main/assets").map { java.io.File(it) }.first { it.isDirectory }
        for (lang in Language.entries.drop(2)) {
            val layout = LetterLayout(lang)
            val words = assets.resolve("lexicons/${lang.code}.txt").readLines()
            assertTrue(words.size >= 4000)
            val missing = words.flatMap { it.toList() }.toSet().filter { layout.center(it) == null }
            assertTrue("$lang missing $missing",missing.isEmpty())
        }
    }

    @Test fun restoreOnlyEnabledLanguagesWhenRequested() {
        val order = Language.enabled("uk,ru,en")
        assertEquals(Language.EN,initialLanguage(order,"en",true))
        assertEquals(Language.UK,initialLanguage(order,"de",true))
        assertEquals(Language.UK,initialLanguage(order,"ru",false))
        assertEquals(Language.UK,initialLanguage(order,null,true))
    }

    @Test fun customGeometryAndLanguageOrder() {
        assertEquals(listOf(Language.FR,Language.UK),Language.enabled("fr,uk,fr"))
        val rows = listOf("qwertzuiop","asdfghjkl","yxcvbnm")
        assertTrue(Language.EN.valid(rows))
        assertFalse(Language.EN.valid(rows+listOf("x")))
        val layout = LetterLayout(Language.EN,rows)
        assertEquals(0f,layout.center('z')!!.y,0f)
        val index = WordIndex(listOf("zoo","you"),layout)
        val trace = "zoo".map { layout.center(it)!! }
        assertEquals("zoo",Glide.decode(trace,false,index,emptySet()).first())
    }

    @Test fun layoutCorrectionRespectsCaseAndUserWords() {
        val en = LetterLayout(Language.EN)
        val ru = LetterLayout(Language.RU)
        val d = LocalDictionary(WordIndex(listOf("hello"),en))
        d.conversion = LayoutConversion(en,ru,setOf("привет"))
        assertEquals("Привет",d.automaticCorrection("Ghbdtn"))
        assertEquals("hello",LayoutConversion(ru,en,setOf("hello")).convert("руддщ"))
        assertNull(d.automaticCorrection("GhBDtn"))
        d.personal = setOf("ghbdtn")
        assertNull(d.automaticCorrection("ghbdtn"))
    }

    @Test fun levelsContextAndLearning() {
        val d = LocalDictionary(WordIndex(listOf("friend","friends","morning","thanks"),LetterLayout(Language.EN)))
        assertNull(d.automaticCorrection("fruend",1))
        assertEquals("friend",d.automaticCorrection("fruend",2))
        assertEquals("thanks",d.automaticCorrection("thnaks",0))
        assertNull(d.automaticCorrection("mornign",0))
        assertEquals("morning",d.automaticCorrection("mornign",1))
        val first = learnPair(emptySet(),Language.EN,"my","friend")
        assertTrue(nextWords(first,Language.EN).isEmpty())
        val twice = learnPair(first,Language.EN,"my","friend")
        assertTrue(nextWords(twice,Language.DE).isEmpty())
        d.learnedNext = nextWords(twice,Language.EN)
        assertEquals("friend",d.suggest("my ").words.first())
        assertEquals("friend",d.automaticCorrection("fruend",1,"my fruend"))
    }
}
