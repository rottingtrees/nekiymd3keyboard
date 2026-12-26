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
