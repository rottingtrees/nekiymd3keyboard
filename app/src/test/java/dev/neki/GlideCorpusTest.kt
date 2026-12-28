package dev.neki

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

/** A deterministic regression sample of the shipped lexicons. No device timings or user data. */
class GlideCorpusTest {
    @Test fun exactAndNoisyTracesAcrossBundledLayouts() {
        val assets = listOf(File("src/main/assets"),File("app/src/main/assets")).first { it.isDirectory }
        val common = JSONObject(assets.resolve("words.json").readText())
        for (lang in Language.entries) {
            val layout = LetterLayout(lang)
            val source = if (lang == Language.RU || lang == Language.EN) common.getString(lang.code).split(' ')
                else assets.resolve("lexicons/${lang.code}.txt").readLines()
            val dictionary = LocalDictionary(WordIndex(source,layout))
            val sample = source.take(4000).filter { it.length in 4..12 && lang.accepts(it) }
                .shuffled(Random(1234)).take(400)
            assertEquals(lang.code,400,sample.size)
            val random = Random(572)
            var exact = 0
            var first = 0
            var three = 0
            for (word in sample) {
                val trace = word.map { requireNotNull(layout.center(it)) }
                if (word in dictionary.glide(trace,!lang.latin,"")) exact++
                val guesses = dictionary.glide(jitter(trace,random),!lang.latin,"").take(3)
                if (guesses.firstOrNull() == word) first++
                if (word in guesses) three++
            }
            val result = "$lang / 400 words: exact top 3 = $exact, noisy first = $first, noisy top 3 = $three"
            println(result)
            assertTrue(result,exact >= 395 && first >= 340 && three >= 380)
        }
    }

    @Test fun roundedTurnsAndImpreciseRelease() = rounded(10000,4..12,812,327,1020,1140)

    @Test fun roundedLongWords() = rounded(50000,10..18,8571,355,1145,1182)

    @Test fun sparseRoundedTurns() = rounded(10000,4..12,5678,5543,1060,1140,4)

    @Test fun sparseLongWords() = rounded(50000,10..18,6127,6145,1120,1170,4)

    private fun rounded(limit: Int,lengths: IntRange,seed: Int,noise: Int,
                        minimumFirst: Int,minimumThree: Int,stride: Int = 1) {
        val assets = listOf(File("src/main/assets"),File("app/src/main/assets")).first { it.isDirectory }
        val common = JSONObject(assets.resolve("words.json").readText())
        for (lang in listOf(Language.RU,Language.EN)) {
            val layout = LetterLayout(lang)
            val source = commonWords(lang,common.getString(lang.code))
            val dictionary = LocalDictionary(WordIndex(source,layout))
            val sample = source.take(limit).filter { it.length in lengths && lang.accepts(it) }
                .shuffled(Random(seed)).take(1200)
            val random = Random(noise)
            var first = 0
            var three = 0
            for (word in sample) {
                val keys = word.map { requireNotNull(layout.center(it)) }
                val path = jitter(keys,random).toMutableList()
                path[0] = keys.first()
                val last = path.last()
                path.add(Knot(last.x+random.nextFloat()*1.4f-.7f,last.y+random.nextFloat()-.5f))
                val rounded = path.mapIndexed { i,k ->
                    if (i == 0 || i == path.lastIndex) k else {
                        val range = maxOf(0,i-3)..minOf(path.lastIndex,i+3)
                        Knot(range.sumOf { path[it].x.toDouble() }.toFloat()/range.count(),
                            range.sumOf { path[it].y.toDouble() }.toFloat()/range.count())
                    }
                }
                val trace = if (stride == 1) rounded else rounded.filterIndexed { i,_ ->
                    i % stride == 0 || i == rounded.lastIndex
                }
                val result = dictionary.glide(trace,!lang.latin,"")
                assertTrue(result.size <= 3)
                if (word == result.firstOrNull()) first++
                if (word in result) three++
            }
            val score = "$lang rounded $lengths stride=$stride: $first first, $three in top three of ${sample.size}"
            println(score)
            assertTrue(score,first >= minimumFirst && three >= minimumThree)
        }
    }

    @Test fun distinguishRussianReflexiveEndings() {
        val assets = listOf(File("src/main/assets"),File("app/src/main/assets")).first { it.isDirectory }
        val lang = Language.RU
        val layout = LetterLayout(lang)
        val words = commonWords(lang,JSONObject(assets.resolve("words.json").readText()).getString("ru"))
        val dictionary = LocalDictionary(WordIndex(words,layout))
        val random = Random(9)
        for (word in listOf("появилось","появились")) {
            val keys = word.map { layout.center(it)!! }
            assertEquals(word,dictionary.glide(keys,true,"").first())
            var correct = 0
            repeat(500) {
                val trace = keys.mapIndexed { i,k ->
                    if (i == 0) k else Knot(k.x+random.nextFloat()-.5f,k.y+random.nextFloat()*.8f-.4f)
                }
                val dense = buildList {
                    add(trace.first())
                    for ((a,b) in trace.zipWithNext()) {
                        val steps = 1+(a.distance(b)*5).toInt()
                        for (i in 1..steps) add(Knot(a.x+(b.x-a.x)*i/steps,a.y+(b.y-a.y)*i/steps))
                    }
                }
                if (dictionary.glide(dense,true,"").firstOrNull() == word) correct++
            }
            println("$word: $correct / 500")
            assertTrue(word,correct >= 450)
        }
    }

    private fun jitter(keys: List<Knot>,random: Random): List<Knot> = buildList {
        fun noise() = random.nextFloat() - .5f
        val offset = keys.mapIndexed { i,p ->
            val spread = if (i == 0 || i == keys.lastIndex) 1.1f else .85f
            Knot(p.x + noise()*spread,p.y + noise()*spread*.7f)
        }
        add(offset.first())
        for (i in 1..offset.lastIndex) {
            val a = offset[i-1]
            val b = offset[i]
            val count = 1 + (a.distance(b)*5).toInt()
            for (step in 1..count) {
                add(Knot(a.x + (b.x-a.x)*step/count + noise()*.28f,
                    a.y + (b.y-a.y)*step/count + noise()*.24f))
            }
        }
    }
}
