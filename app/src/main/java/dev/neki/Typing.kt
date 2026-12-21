package dev.neki

interface Dictionary {
    fun complete(prefix: String): List<String>
    fun correct(word: String): String?
}

class LocalDictionary(words: List<String>) : Dictionary {
    private val byInitial = words.groupBy { it.first() }
    private val byPair = words.groupBy { it.take(2) }
    var personal = emptySet<String>()
    private val fixes = mapOf(
        "превет" to "привет", "привте" to "привет", "првиет" to "привет",
        "спасбо" to "спасибо", "спосибо" to "спасибо", "спасибл" to "спасибо",
        "севодня" to "сегодня", "сегодян" to "сегодня", "завтро" to "завтра",
        "пожалуста" to "пожалуйста", "пожалуйсто" to "пожалуйста", "хоршо" to "хорошо",
        "щас" to "сейчас", "сейчса" to "сейчас", "потмоу" to "потому",
        "teh" to "the", "helo" to "hello", "thnaks" to "thanks", "helllo" to "hello",
        "recieve" to "receive", "adn" to "and", "woudl" to "would", "tommorow" to "tomorrow",
        "becuase" to "because", "pleasr" to "please", "wiht" to "with", "wrold" to "world"
    )

    private fun matchCase(word: String, prefix: String) = when {
        prefix.length > 1 && prefix.all { it.isUpperCase() } -> word.uppercase()
        prefix.first().isUpperCase() -> word.replaceFirstChar { it.uppercase() }
        else -> word
    }

    override fun correct(word: String): String? {
        val fix = fixes[word.lowercase()] ?: return null
        if (personal.any { it.equals(word,true) }) return null
        return matchCase(fix,word)
    }

    override fun complete(prefix: String): List<String> {
        if (prefix.isEmpty()) return emptyList()
        val key = prefix.lowercase()
        val common = if (key.length == 1) byInitial[key.first()] else byPair[key.take(2)]
        val result = mutableListOf<String>()
        correct(prefix)?.let { result.add(it) }
        for (source in listOf(personal, common.orEmpty())) {
            for (word in source) {
                if (word.length <= prefix.length || !word.startsWith(prefix,true)) continue
                if (result.none { it.equals(word,true) }) result.add(matchCase(word,prefix))
                if (result.size == 3) return result
            }
        }
        return result
    }
}

fun sentenceStart(before: String): Boolean {
    if (before.isEmpty() || before.endsWith('\n')) return true
    if (!before.last().isWhitespace()) return false
    return before.trimEnd().lastOrNull() in listOf(null, '.', '!', '?', '…')
}

fun doubleSpace(before: String, elapsed: Long) =
    elapsed in 0..400 && before.endsWith(' ') && before.dropLast(1).lastOrNull()?.isLetterOrDigit() == true

fun repeatDelay(count: Int) = (115L - count * 6L).coerceAtLeast(32L)

data class Correction(val original: String, val replacement: String, val before: String) {
    fun matches(context: String) = context.endsWith(before + replacement + " ")
}

// Preserve touch-down order even when the second thumb lifts first.
class PressQueue {
    private class Pending(var ready: Boolean = false, var action: (() -> Unit)? = null)
    private val pending = ArrayDeque<Pending>()

    fun reserve(): ((() -> Unit)?) -> Unit {
        val item = Pending()
        pending.addLast(item)
        return { action ->
            if (!item.ready) {
                item.action = action
                item.ready = true
                while (pending.firstOrNull()?.ready == true) pending.removeFirst().action?.invoke()
            }
        }
    }
}
