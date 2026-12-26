package dev.neki

private val firstRu = listOf("1234567890","@#₽_&-+()/","*\"':;!?")
private val firstEn = listOf("1234567890","@#\$_&-+()/","*\"':;!?")
private val secondRu = listOf("~`|•√π÷×¶∆","£¢€¥^°={}\$","\\%<>✓[]")
private val secondEn = listOf("~`|•√π÷×¶∆","£¢€¥^°={}₽","\\%<>✓[]")

internal fun symbolRows(page: Int, russian: Boolean) = when (page) {
    1 -> if (russian) firstRu else firstEn
    2 -> if (russian) secondRu else secondEn
    else -> error("Unknown symbol page")
}

internal val variants = mapOf('е' to "ё", 'ь' to "ъ", 'х' to "ъ", 'а' to "á", 'и' to "й",
    'a' to "äáà", 's' to "ß", 'e' to "éèë", 'o' to "öó", 'u' to "üú",
    'n' to "ñ", '-' to "–—", '?' to "¿", '"' to "«»", 'л' to ":", 'д' to ";",
    'м' to "!", 'б' to "?", 'm' to "?", 'v' to "!")

private val symbolVariants = mapOf(
    '0' to "°", '1' to "!", '2' to "²√", '3' to "³∛", '4' to "^", '5' to "%", '6' to "π", '√' to "∛",
    '₴' to "₽€\$£", '₸' to "₽€\$£", '€' to "\$₽£¥",
    '₽' to "\$€£¥", '\$' to "₽€£¥", '#' to "№", '&' to "§", '*' to "×★",
    '/' to "\\÷", '\'' to "’‘`", '"' to "«»“”", '!' to "¡", '?' to "¿",
    '-' to "–—−", '+' to "±", '=' to "≠≈", '<' to "≤«", '>' to "≥»",
    '✓' to "©®™", '%' to "‰", '¶' to "§©", '•' to "·…"
)

internal fun keyVariants(page: Int, ch: Char) =
    (if (page == 0) variants else symbolVariants)[ch].orEmpty()

internal fun symbolRows(page: Int, language: Language): List<String> {
    if (language == Language.RU || language == Language.EN) return symbolRows(page,language == Language.RU)
    val currency = language.currency
    return if (page == 1) firstEn.map { it.replace('$',currency) }
    else secondEn.map { it.replace(if (currency == '€') '€' else '₽','$') }
}
