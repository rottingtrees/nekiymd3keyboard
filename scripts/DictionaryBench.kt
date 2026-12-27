package dev.neki

import java.lang.management.ManagementFactory
import kotlin.random.Random
import kotlin.system.measureNanoTime

// Run this outside the Android app with scripts/bench-dictionary.sh.
// Report allocation and time separately. Elapsed times on a shared host vary.
private val bean = (ManagementFactory.getThreadMXBean() as? com.sun.management.ThreadMXBean)
    ?.takeIf { it.isThreadAllocatedMemorySupported }
    ?.apply { if (!isThreadAllocatedMemoryEnabled) isThreadAllocatedMemoryEnabled = true }

@Suppress("DEPRECATION")
private inline fun measure(label: String, count: Int, block: (Int) -> Int) {
    val id = Thread.currentThread().id
    val times = LongArray(5)
    var bytes = 0L
    var hash: Int? = null
    repeat(times.size + 2) { run ->
        var checksum = 0
        val initial = bean?.getThreadAllocatedBytes(id)
        val elapsed = measureNanoTime {
            repeat(count) { checksum = 31 * checksum + block(it) }
        }
        val allocated = if (initial == null) 0 else requireNotNull(bean).getThreadAllocatedBytes(id) - initial
        check(hash == null || hash == checksum) { "Unstable results for $label" }
        hash = checksum
        if (run >= 2) {
            times[run-2] = elapsed/count
            bytes += allocated
        }
    }
    val average = if (bean == null) "n/a" else (bytes/times.size/count).toString()
    println("$label  bytes/op=$average  ns/op=${times.sorted()[2]}  checksum=$hash")
}

fun main() {
    for (lang in listOf(Language.RU,Language.EN)) {
        val source = readln().split(' ')
        val layout = LetterLayout(lang)
        val dictionary = LocalDictionary(WordIndex(source,layout))
        val words = source.take(18_000).filter { it.length in 4..12 && lang.accepts(it) }
            .shuffled(Random(1234)).take(600)
        check(words.size == 600)
        val paths = words.map { word -> word.map { requireNotNull(layout.center(it)) } }
        val stem = if (lang == Language.RU) "я думаю что это правильно. мы можем сейчас "
            else "hello how are you today. i am very "
        val phrases = words.mapIndexed { i, word -> stem + if (i % 2 == 0) word.dropLast(1) else word.removeRange(2,3) }
        measure("$lang index",1) { WordIndex(source,layout).rank.size }
        measure("$lang hints",3000) { dictionary.suggest(phrases[it % phrases.size],true,true,1).hashCode() }
        measure("$lang glide",paths.size) { dictionary.glide(paths[it],!lang.latin,"").hashCode() }
    }
}
