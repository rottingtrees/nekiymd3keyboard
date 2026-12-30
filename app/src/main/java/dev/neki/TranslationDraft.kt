package dev.neki

// Session-only editor. Never uses InputConnection, learning, macros or calculator.
internal class TranslationDraft(
    val text: String = "",
    val cursor: Int = text.length,
    private val autoSpace: Boolean = false,
    private val swipeStart: Int? = null,
    private val lastSpace: Long? = null,
    private val undo: TranslationDraft? = null,
    private val correctedBack: Boolean = false
) {
    val before get() = text.substring(0,cursor)
    private val after get() = text.substring(cursor)

    fun at(offset: Int): TranslationDraft {
        val index = offset.coerceIn(0,text.length)
        val safe = if (index in 1 until text.length && text[index].isLowSurrogate() &&
            text[index-1].isHighSurrogate()) index-1 else index
        return if (cursor == safe) this else TranslationDraft(text,safe)
    }

    fun move(steps: Int): TranslationDraft {
        var pos = cursor
        repeat(kotlin.math.abs(steps)) {
            if ((steps < 0 && pos == 0) || (steps > 0 && pos == text.length)) return at(pos)
            pos = text.offsetByCodePoints(pos,if (steps < 0) -1 else 1)
        }
        return at(pos)
    }

    fun erase(wholeSwipe: Boolean,word: Boolean = false): TranslationDraft {
        if (cursor == 0) return this
        if (!word && undo != null) return undo
        val from = when {
            word -> before.trimEnd().dropLastWhile { !it.isWhitespace() }.length
            wholeSwipe && swipeStart != null -> swipeStart
            else -> text.offsetByCodePoints(cursor,-1)
        }
        return TranslationDraft(text.removeRange(from,cursor),from)
    }

    fun swipe(word: String,trailing: Boolean,spacing: (Char) -> Boolean,
              join: (String,String) -> Boolean): TranslationDraft {
        val prefix = before
        val last = prefix.lastOrNull()
        val lead = last != null && (last.isLetterOrDigit() || last in "»)" || spacing(last))
        val joined = join(prefix,word)
        val stem = if (joined) prefix.dropLast(1)+"-" else if (lead) "$prefix " else prefix
        val left = stem+word+if (trailing) " " else ""
        return TranslationDraft(left+after,left.length,trailing,cursor,
            undo = if (joined) TranslationDraft(prefix+word+after,cursor+word.length,correctedBack = true) else null)
    }

    fun type(value: String,now: Long,period: Boolean,spacing: (Char) -> Boolean,
             correct: (String) -> String?): TranslationDraft {
        val mark = value.singleOrNull()
        val left = before
        val space = value == " "
        val punct = mark != null && (mark in punctuationMarks || mark in closingMarks)
        if (space && autoSpace) return TranslationDraft(text,cursor)
        if (space && period && lastSpace != null && doubleSpace(left,now-lastSpace))
            return TranslationDraft(left.dropLast(1)+". "+after,cursor+1)
        val join = autoSpace && punct && left.endsWith(' ')
        val stem = if (join) left.dropLast(1) else left
        val separator = when {
            mark == null || !punct -> value
            mark in closingMarks -> if (join) "$mark " else value
            else -> punctuationText(stem,mark,spacing(mark))
        }
        val fixed = if ((space || mark != null && mark in punctuationMarks) && !join &&
            !correctedBack && swipeStart == null && after.firstOrNull()?.isLetter() != true)
            correct(stem) else null
        val next = (fixed ?: stem)+separator
        return TranslationDraft(next+after,next.length,autoSpace = punct && separator.endsWith(' '),
            lastSpace = now.takeIf { space },
            undo = if (fixed != null) TranslationDraft(text,cursor,correctedBack = true) else null)
    }
}
