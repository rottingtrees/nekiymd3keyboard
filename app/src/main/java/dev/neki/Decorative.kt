package dev.neki

// Stable order for the four original styles. Combining marks work with
// Cyrillic too, unlike the mathematical Unicode alphabets.
internal val writingStyles = listOf("Жирный","Рукописный","Готика","Моно",
    "Без засечек","Жирный гротеск","Наклонный","Жирный курсив","В кружках","Широкий",
    "Подчёркнутый","Двойная линия","Зачёркнутый","Верхняя линия","Точки снизу")
private const val MARK_START = 10
private const val MARKS = "\u0332\u0333\u0336\u0305\u0323"
internal fun usesCurrentLayout(style: Int) = style in MARK_START until writingStyles.size
internal fun writingSample(style: Int) = if (usesCurrentLayout(style)) "Яя Ab 123" else "Abc 123"

private val alphabets = arrayOf(
    intArrayOf(0x1d400,0x1d41a,0x1d7ce), intArrayOf(0x1d4d0,0x1d4ea,0x1d7ce),
    intArrayOf(0x1d56c,0x1d586,0x1d7d8), intArrayOf(0x1d670,0x1d68a,0x1d7f6),
    intArrayOf(0x1d5a0,0x1d5ba,0x1d7e2), intArrayOf(0x1d5d4,0x1d5ee,0x1d7ec),
    intArrayOf(0x1d608,0x1d622,0x1d7e2), intArrayOf(0x1d63c,0x1d656,0x1d7ec),
    intArrayOf(0x24b6,0x24d0,0x245f), intArrayOf(0xff21,0xff41,0xff10)
)

fun decorate(text: String, style: Int) = buildString {
    if (usesCurrentLayout(style)) {
        val mark = MARKS[style-MARK_START]
        text.forEachIndexed { i,c ->
            append(c)
            val next = text.getOrNull(i+1)
            if (c.isLetterOrDigit() && next != mark && next != '\ufe0f' && next != '\u20e3') append(mark)
        }
    } else {
        val offsets = alphabets.getOrNull(style) ?: alphabets[3]
        for (c in text) when (c) {
            in 'A'..'Z' -> appendCodePoint(offsets[0]+(c-'A'))
            in 'a'..'z' -> appendCodePoint(offsets[1]+(c-'a'))
            in '0'..'9' -> appendCodePoint(if (style == 8 && c == '0') 0x24ea else offsets[2]+(c-'0'))
            else -> append(c)
        }
    }
}

// Keep a gesture local to the search buffer. Never append half of a word.
internal fun String.withSearchWord(word: String,limit: Int = 256): String {
    if (word.isBlank()) return this
    val separator = if (lastOrNull()?.isLetterOrDigit() == true) " " else ""
    return if (length + separator.length + word.length > limit) this else this + separator + word
}
