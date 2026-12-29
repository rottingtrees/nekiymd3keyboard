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
    val cpu = LongArray(5)
    var bytes = 0L
    var hash: Int? = null
    repeat(times.size + 2) { run ->
        var checksum = 0
        val startCpu = bean?.currentThreadCpuTime ?: -1L
        val initial = bean?.getThreadAllocatedBytes(id)
        val elapsed = measureNanoTime {
            repeat(count) { checksum = 31 * checksum + block(it) }
        }
        val allocated = if (initial == null) 0 else requireNotNull(bean).getThreadAllocatedBytes(id) - initial
        check(hash == null || hash == checksum) { "Unstable results for $label" }
        hash = checksum
        if (run >= 2) {
            if (startCpu >= 0L) cpu[run-2] = (requireNotNull(bean).currentThreadCpuTime - startCpu)/count
            times[run-2] = elapsed/count
            bytes += allocated
        }
    }
    val average = if (bean == null) "n/a" else (bytes/times.size/count).toString()
    println("$label  bytes/op=$average  ns/op=${times.sorted()[2]}  cpu-ns/op=${cpu.sorted()[2]}  checksum=$hash")
}

fun main() {
    // Include incomplete prefixes, optional spaces, Cyrillic and existing rules.
    val messages = listOf(
        "Я думаю что это хорошая идея, поговорим вечером",
        "Напиши когда сможешь, нам нужно встретиться",
        "Сегодня мы идём на встречу через 21 минуту",
        "Они не был дома, а мне осталось закончить проект",
        "Спасибо за помощь, всё получилось с первого раза",
        "Встретимся у метро и вместе пойдём в магазин",
        "Проверяю обновление клавиатуры в мессенджере"
    ).flatMap { line -> (1..line.length).map { line.take(it) } }
    measure("RU grammar",100_000) { i ->
        phraseSuggestion(messages[i % messages.size])?.replacement?.hashCode() ?: 0
    }
    val patterns = List(4) { depth ->
        (0 until 256).mapTo(linkedSetOf()) { i ->
            val key = "word" + ('a'+i/26) + ('a'+i%26) + " next".repeat(depth)
            "${2+i%7}:en:$key:reply"
        }
    }
    measure("learned phrases",200) {
        val result = continuationIndex(Language.EN,patterns[0],patterns[1],patterns[2],patterns[3])
        result.hashCode()
    }
    val editor = EditorBuffer()
    val full = "а".repeat(EditorBuffer.LIMIT)
    measure("typing",50_000) { i ->
        if (i % 1000 == 0) editor.reset(full.length,full)
        editor.edit(0,"б")
        check(editor.acknowledge(editor.cursor,editor.cursor))
        editor.cursor
    }
    var created = 0
    val particles = ParticlePool(620,800) { created++; FloatArray(10) }
    measure("burst",10_000) { i ->
        repeat(6) { particles.acquire(100L*i)!![0] = i.toFloat() }
        val active = particles.count
        if (i == 9999) particles.expire(1_001_000L)
        active
    }
    println("Particle objects for six per tap at 10 taps/s: $created")
    for (lang in listOf(Language.RU,Language.EN)) {
        val source = readln().split(' ')
        val layout = LetterLayout(lang)
        val dictionary = LocalDictionary(WordIndex(source,layout))
        val words = source.take(18_000).filter { it.length in 4..12 && lang.accepts(it) }
            .shuffled(Random(1234)).take(600)
        check(words.size == 600)
        val paths = words.map { word -> word.map { requireNotNull(layout.center(it)) } }
        val dense = paths.map { path ->
            buildList {
                add(path.first())
                for (i in 1 until path.size) {
                    val a = path[i-1]
                    val b = path[i]
                    for (step in 1..12) add(Knot(a.x+(b.x-a.x)*step/12f,a.y+(b.y-a.y)*step/12f))
                }
            }
        }
        val stem = if (lang == Language.RU) "я думаю что это правильно. мы можем сейчас "
            else "hello how are you today. i am very "
        val phrases = words.mapIndexed { i, word -> stem + if (i % 2 == 0) word.dropLast(1) else word.removeRange(2,3) }
        measure("$lang index",1) { WordIndex(source,layout).rank.size }
        measure("$lang hints",3000) { dictionary.suggest(phrases[it % phrases.size],true,true,1).hashCode() }
        val fullContext = phrases.map { (stem.repeat(6) + it).takeLast(EditorBuffer.LIMIT) }
        measure("$lang full context",3000) { dictionary.suggest(fullContext[it % fullContext.size],true,true,1).hashCode() }
        val continuous = phrases.map { (stem.replace(".","").repeat(6) + it.substringAfterLast('.')).takeLast(EditorBuffer.LIMIT) }
        measure("$lang continuous",3000) { dictionary.suggest(continuous[it % continuous.size],true,true,1).hashCode() }
        measure("$lang dense",dense.size) { dictionary.glide(dense[it],!lang.latin,"").hashCode() }
        measure("$lang glide",paths.size) { dictionary.glide(paths[it],!lang.latin,"").hashCode() }
    }
}
