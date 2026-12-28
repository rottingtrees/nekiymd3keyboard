package dev.neki

// Room, the preview and InputConnection must all split at the same UTF-16 boundary.
internal fun String.chunkEnd(start: Int, limit: Int = 32000): Int {
    require(start in indices && limit >= 2)
    val end = start + minOf(length - start,limit)
    return if (end < length && this[end-1].isHighSurrogate() && this[end].isLowSurrogate()) end-1 else end
}

internal inline fun String.commitParts(commit: (String) -> Boolean): Int {
    if (length <= 32000) return if (commit(this)) length else -1
    var start = 0
    while (start < length) {
        val end = chunkEnd(start)
        if (!commit(substring(start,end))) break
        start = end
    }
    return start
}

// Only the insertion button needs the digits. Never put them in a preview,
// a preference or a Room row. Ambiguous messages get no quick action.
private val codeHint = Regex("""(?<![\p{L}])(?:код(?:а|ом)?|пароль|otp|pin|code|passcode|verification|2fa)(?![\p{L}])""",RegexOption.IGNORE_CASE)
private val digits = Regex("""(?<![\p{L}\p{N}])(?:[0-9]{2,4}[ \u00a0-][0-9]{2,4}|[0-9]{4,8})(?![\p{L}\p{N}])""")

// null means ordinary text, "" means protected text without a unique code.
internal fun clipboardCode(text: String): String? {
    if (text.length < 4 || text.none { it in '0'..'9' }) return null
    val value = text.trim()
    if (value.length <= 9 && digits.matches(value)) return value.filter(Char::isDigit)
    if (!codeHint.containsMatchIn(value)) return null
    var found: String? = null
    for (match in digits.findAll(value)) {
        val code = match.value.filter(Char::isDigit)
        if (found != null && found != code) return ""
        found = code
    }
    return found
}

internal enum class ClipKind(val title: String) {
    ALL("Все"), PINNED("Закреплено"), LINKS("Ссылки"), PHONE("Телефоны"), EMAIL("Почта"),
    PHOTO("Фото"), SHOT("Снимки"), FAVORITE("Избранное"), TEXT("Текст")
}

private val linkPattern = Regex("""(?i)(?<![\p{L}\p{N}@])(?:https?://|www\.)[\p{L}\p{N}][^\s<>"«»]*""")
private val emailPattern = Regex("""(?<![\p{L}\p{N}._%+-])[\p{L}\p{N}._%+-]{1,64}@(?:[\p{L}\p{N}-]{1,63}\.){1,10}[\p{L}]{2,63}(?![\p{L}\p{N}-])""")
private val phonePattern = Regex("""(?<![\p{L}\p{N}+])\+?\(?[0-9](?:[ ()\u00a0-]{0,3}[0-9]){8,14}(?![0-9])""")

internal fun ClipKind.recognizes(text: String) = when (this) {
    ClipKind.LINKS -> linkPattern.containsMatchIn(text)
    ClipKind.EMAIL -> '@' in text && emailPattern.containsMatchIn(text)
    ClipKind.PHONE -> phonePattern.containsMatchIn(text)
    else -> false
}

internal fun matchesClipQuery(text: String,query: String): Boolean {
    if (query.isBlank() || text.contains(query,true)) return true
    if (query.any { !it.isDigit() && it !in "+() -\u00a0" }) return false
    val number = query.filter(Char::isDigit)
    return number.length >= 3 && phonePattern.findAll(text).any { number in it.value.filter(Char::isDigit) }
}
