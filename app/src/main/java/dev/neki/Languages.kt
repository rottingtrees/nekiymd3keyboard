package dev.neki

enum class Language(val code: String, val title: String, val rows: List<String>,
                    val extras: Map<Char,String>, val currency: Char) {
    RU("ru","Русский",russian,mapOf('е' to "ё",'ь' to "ъ",'х' to "ъ"),'₽'),
    EN("en","English",english,mapOf('a' to "äáà",'s' to "ß",'e' to "éèë",'o' to "öó",'u' to "üú",'n' to "ñ"),'$'),
    UK("uk","Українська",listOf("йцукенгшщзхї","фівапролджє","ячсмитьбю"),mapOf('г' to "ґ",'ь' to "’'"),'₴'),
    BE("be","Беларуская",listOf("йцукенгшўзх","фывапролджэ","ячсмітьбю"),mapOf('е' to "ё",'ь' to "’'"),'₽'),
    KK("kk","Қазақша",russian,mapOf('а' to "ә",'г' to "ғ",'к' to "қ",'н' to "ң",'о' to "ө",'у' to "ұү",'х' to "һ",'и' to "і",'е' to "ё",'ь' to "ъ"),'₸'),
    DE("de","Deutsch",listOf("qwertzuiop","asdfghjkl","yxcvbnm"),mapOf('a' to "ä",'o' to "ö",'u' to "ü",'s' to "ß"),'€'),
    FR("fr","Français",listOf("azertyuiop","qsdfghjklm","wxcvbn"),mapOf('a' to "àâæ",'c' to "ç",'e' to "éèêë",'i' to "îï",'o' to "ôœ",'u' to "ùûü",'y' to "ÿ"),'€'),
    ES("es","Español",listOf("qwertyuiop","asdfghjklñ","zxcvbnm"),mapOf('a' to "á",'e' to "é",'i' to "í",'o' to "ó",'u' to "úü",'n' to "ñ"),'€');

    val latin = rows.first().first() in 'a'..'z'
    val alphabet = rows.joinToString("") + extras.values.joinToString("").filter(Char::isLetter)
    fun accepts(word: String) = word.isNotEmpty() && word.all { it.lowercaseChar() in alphabet }
    fun valid(rows: List<String>) = rows.size == 3 && rows.all { it.length in 5..12 } &&
        rows.joinToString("").toList().sorted() == this.rows.joinToString("").toList().sorted()

    companion object {
        fun enabled(raw: String?): List<Language> = raw.orEmpty().split(',').mapNotNull { id ->
            entries.find { it.code == id }
        }.distinct().ifEmpty { listOf(RU,EN) }
    }
}

internal fun initialLanguage(order: List<Language>, last: String?, remember: Boolean) =
    if (remember) order.firstOrNull { it.code == last } ?: order.first() else order.first()

// Prefer a language the current keys can actually spell. With disjoint scripts
// the second dictionary can still complete pasted text or a changed layout.
internal fun pairedLanguage(active: Language, order: List<Language>): Language? =
    order.firstOrNull { it != active && it.latin == active.latin }
        ?: order.firstOrNull { it != active }

data class LetterLayout(val language: Language,val rows: List<String> = language.rows) {
    val side = if (language.latin) 1.45f else 1.18f
    // Indexed once per layout. Avoid boxing Cyrillic characters for every swipe candidate.
    private val points = arrayOfNulls<Knot>(language.alphabet.maxOf { it.code } + 1)
    private val widths = FloatArray(3)
    init {
        rows.forEachIndexed { y,row ->
            val inset = if (y == 2) side else 0f
            val pitch = 11f/(row.length + 2*inset)
            widths[y] = pitch
            row.forEachIndexed { x,c -> points[c.code] = Knot((x+inset+.5f)*pitch,y.toFloat()) }
        }
        language.extras.forEach { (base,chars) ->
            for (ch in chars) if (ch.isLetter() && points[ch.code] == null) points[ch.code] = points[base.code]
        }
    }
    fun center(c: Char) = points.getOrNull(c.code) ?: points.getOrNull(c.lowercaseChar().code)
    fun pitch(c: Char) = widths[requireNotNull(center(c)).y.toInt()]
    fun near(a: Char,b: Char): Boolean {
        val left = center(a) ?: return false
        val right = center(b) ?: return false
        return kotlin.math.abs(left.y-right.y) <= 1f &&
            kotlin.math.abs(left.x-right.x) <= maxOf(pitch(a),pitch(b))*1.05f
    }
    fun options(row: Int,column: Int,ch: Char): String {
        val digits = if (row == 0) "1234567890-+"[column].toString() else ""
        val extra = language.extras[ch] ?: variants[ch]?.filterNot(Char::isLetter).orEmpty()
        return digits+extra
    }
}

fun String.keyUpper() = replace('ß','ẞ').uppercase()

// A wrong-layout correction is only possible for keys present on both keyboards.
class LayoutConversion(source: LetterLayout,target: LetterLayout,private val known: Set<String>) {
    private val keys = source.rows.zip(target.rows).flatMap { (a,b) -> a.zip(b) }.toMap()
    fun convert(word: String): String? {
        if (word.length !in 4..24 || word.drop(1).any(Char::isUpperCase)) return null
        val out = buildString { for (ch in word) append(keys[ch.lowercaseChar()] ?: return null) }
        if (out !in known) return null
        return if (word.first().isUpperCase()) out.replaceFirstChar { it.uppercase() } else out
    }
}
