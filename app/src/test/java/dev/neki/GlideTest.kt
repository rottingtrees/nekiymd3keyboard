package dev.neki

import org.junit.Assert.*
import org.junit.Test

class GlideTest {
    @Test fun independentLoopsSelectTheRightDoublesEvenWithFewSamples() {
        for ((lang,words) in listOf(
            Language.EN to listOf("bokeper","bookeper","bookeeper","bokeeper","bookkeeper"),
            Language.EN to listOf("mama","mamma"),
            Language.RU to listOf("иследование","исследование"))) {
            val layout = LetterLayout(lang)
            val dictionary = LocalDictionary(WordIndex(words,layout))
            val bundled = if ("bookkeeper" in words) {
                val assets = listOf(java.io.File("src/main/assets"),java.io.File("app/src/main/assets")).first { it.isDirectory }
                val raw = org.json.JSONObject(assets.resolve("words.json").readText()).getString("en")
                LocalDictionary(WordIndex(commonWords(lang,raw),layout))
            } else null
            for (word in words) for (samples in listOf(4,5,6,12,20)) {
                val path = buildList {
                    for ((i,c) in word.withIndex()) {
                        val p = layout.center(c)!!
                        if (i > 0 && word[i-1] == c) {
                            for (step in 0..samples) {
                                val angle = step*2*Math.PI/samples * (if (i%2 == 0) 1 else -1)
                                add(Knot(p.x+.35f*kotlin.math.cos(angle).toFloat(),
                                    p.y+.24f*kotlin.math.sin(angle).toFloat()))
                            }
                        }
                        add(p)
                    }
                }
                val result = dictionary.glide(path,!lang.latin,"")
                assertTrue(result.size <= 3)
                if (word == "bookkeeper") assertEquals(word,bundled!!.publicGlide(path,false))
                assertEquals("$word samples=$samples $result",word,result.first())
            }
        }
    }

    @Test fun liftingOnTheLastSampleDoesNotAddAnExtraTurn() {
        val layout = LetterLayout(Language.RU)
        val trace = "хахахаха".map { layout.center(it)!! }.toMutableList()
        val end = trace.last()
        Glide.append(trace,Knot(end.x+.02f,end.y),release = true)
        assertEquals(8,trace.size)
        assertEquals("хахахаха",Glide.traceLetters(trace,layout,turnsOnly = true))
        Glide.append(trace,layout.center('х')!!,release = true)
        assertEquals(9,trace.size)
    }

    @Test fun smallCircleChoosesDoubleLetterAndStraightPassKeepsDefault() {
        val assets = listOf(java.io.File("src/main/assets"),java.io.File("app/src/main/assets")).first { it.isDirectory }
        val raw = org.json.JSONObject(assets.resolve("words.json").readText())
        for ((language,one,two) in listOf(Triple(Language.EN,"to","too"),Triple(Language.RU,"бал","балл"))) {
            val layout = LetterLayout(language)
            val d = LocalDictionary(WordIndex(commonWords(language,raw.getString(language.code)),layout))
            val path = one.map { layout.center(it)!! }
            assertEquals(one,d.publicGlide(path,!language.latin))
            val end = path.last()
            for (direction in listOf(1,-1)) {
                val loop = (0..16).map {
                    val angle = it * Math.PI / 8 * direction
                    Knot(end.x+.36f*kotlin.math.cos(angle).toFloat(),end.y+.25f*kotlin.math.sin(angle).toFloat())
                }
                assertEquals(two,d.publicGlide(path + loop + end,!language.latin))
            }
            // Closed backtracking across the same key is not a circular gesture.
            val side = Knot(end.x+.32f,end.y)
            val top = Knot(end.x,end.y-.24f)
            val back = Knot(end.x-.32f,end.y)
            assertEquals(one,d.publicGlide(path + listOf(side,top,back,top,side,end),!language.latin))
            for (direction in listOf(-1,1)) {
                val sparse = listOf(side,Knot(end.x,end.y-.24f*direction),back,
                    Knot(end.x,end.y+.24f*direction),Knot(side.x+.02f,side.y))
                assertEquals(two,d.publicGlide(path + sparse + end,!language.latin))
            }
            assertEquals(one,d.publicGlide(path + List(16) { end },!language.latin))
            val repeated = if (language == Language.EN) listOf("book","still","hello") else listOf("класс","ванна","группа")
            for (word in repeated) {
                val keys = word.map { layout.center(it)!! }
                val index = (1..word.lastIndex).first { word[it] == word[it-1] }
                val k = keys[index]
                val circle = (0..16).map {
                    val angle = it * Math.PI / 8
                    Knot(k.x+.36f*kotlin.math.cos(angle).toFloat(),k.y+.25f*kotlin.math.sin(angle).toFloat())
                }
                assertEquals(word,d.publicGlide(keys.take(index) + circle + keys.drop(index),!language.latin))
            }
        }
    }

    @Test fun onlyConfirmedAlternativesInfluenceAmbiguousSwipes() {
        val lang = Language.EN
        val layout = LetterLayout(lang)
        val d = LocalDictionary(WordIndex(listOf("to","too","two","today"),layout))
        val trace = "to".map { layout.center(it)!! }
        val first = learnChoice(emptySet(),lang,"To","Too")
        assertTrue(nextWords(first,lang).isEmpty())
        val repeated = learnChoice(first,lang,"to","too")
        assertTrue(nextWords(repeated,Language.RU).isEmpty())
        d.swipeChoices = nextWords(repeated,lang)
        assertEquals("too",d.glide(trace,false,"").first())
        assertEquals("to",d.builtIn.glide(trace,false,"").first())
        assertEquals("to",d.publicGlide(trace,false))
        assertEquals("today",d.glide("today".map { layout.center(it)!! },false,"").first())
        assertSame(repeated,learnChoice(repeated,lang,"a@b","abc"))
        assertSame(repeated,learnChoice(repeated,lang,"to","TO"))
        assertTrue(nextWords(learnChoice(repeated,lang,"too","to"),lang).isEmpty())
    }

    @Test fun compactingLongGesturesKeepsSparseReversals() {
        val layout = LetterLayout(Language.RU)
        val start = layout.center('х')!!
        val turn = layout.center('а')!!
        for (pivot in listOf(151,152,383)) {
            val samples = mutableListOf<Knot>()
            repeat(385) { i ->
                // A fast out-and-back between densely sampled sections.
                Glide.append(samples,if (i == pivot) turn else start)
            }
            assertEquals("хах",Glide.traceLetters(samples,layout,turnsOnly = true))
        }
    }

    @Test fun periodicSwipesKeepTheirActualLengthAcrossLanguages() {
        for (text in listOf("хахахаха","ахахах","лололол","hahaha","abcabc","hehehehe")) {
            val lang = if (text.first() in 'a'..'z') Language.EN else Language.RU
            val layout = LetterLayout(lang)
            val dict = LocalDictionary(WordIndex(listOf(text.dropLast(2),text + text.take(2)),layout))
            val points = text.map { layout.center(it)!! }
            val trace = buildList {
                add(points.first())
                for ((a,b) in points.zipWithNext()) for (i in 1..20) {
                    add(Knot(a.x+(b.x-a.x)*i/20+.06f,a.y+(b.y-a.y)*i/20-.06f))
                }
            }
            assertEquals(text,dict.glide(points,!lang.latin,"").first())
            assertEquals(text,dict.publicGlide(trace,!lang.latin))
        }
    }

    private val index = WordIndex(listOf("привет","пример","привезти","пока","hello","help","held","world","word"))
    private fun path(word: String) = word.map { requireNotNull(Glide.center(it)) }

    @Test fun unmatchedGesturesKeepTurnsAndRespectCustomRows() {
        val layout = LetterLayout(Language.EN,english.map { it.reversed() })
        fun point(c: Char) = layout.center(c)!!
        val dense = buildList {
            add(point('q'))
            for ((a,b) in "qpq".zipWithNext()) for (i in 1..50) {
                add(Knot(point(a).x + (point(b).x-point(a).x)*i/50,0f))
            }
        }
        assertEquals("qpq",Glide.traceLetters(dense,layout))
        assertEquals("qzp",Glide.traceLetters("qzp".map(::point),layout))
        assertNull(Glide.traceLetters(listOf(point('q'),point('q')),layout))
        assertNull(Glide.traceLetters(listOf(point('q'),Knot(Float.NaN,0f)),layout))
        val empty = LocalDictionary(WordIndex(emptyList(),layout))
        assertEquals(listOf("qpq"),empty.glide(dense,false,""))
    }

    @Test fun looseShapeMatchKeepsTheLiteralChoice() {
        val layout = LetterLayout(Language.EN)
        val dictionary = LocalDictionary(WordIndex(listOf("hello"),layout))
        assertEquals(listOf("hello","hxlo"),dictionary.glide(path("hxlo"),false,""))
        assertEquals(listOf("hzo"),dictionary.glide(path("hzo"),false,""))
    }

    @Test fun longTraceKeepsLateTurns() {
        val trace = mutableListOf<Knot>()
        repeat(1200) { Glide.append(trace,Knot(it.toFloat(),0f)) }
        assertTrue(trace.size <= 384)
        assertEquals(0f,trace.first().x,0f)
        assertEquals(1198f,trace[trace.lastIndex-1].x,0f)
        assertEquals(1199f,trace.last().x,0f)
    }

    @Test fun nonPersonalizedSwipeUsesOnlyPublicWords() {
        val dict = LocalDictionary(listOf("hello"))
        dict.personal = setOf("неки")
        dict.learned = setOf("пример")
        assertEquals("неки",dict.glide(path("неки"),true,"").first())
        assertNull(dict.publicGlide(path("неки"),true))
        assertNull(dict.publicGlide(path("пример"),true))
        assertEquals("hello",dict.publicGlide(path("hello"),false))
    }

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
