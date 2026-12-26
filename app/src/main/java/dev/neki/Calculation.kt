package dev.neki

import java.math.BigDecimal
import java.math.MathContext

// Parse only a short arithmetic suffix. Never evaluate code or query the editor.
internal fun calculation(text: String): InlineOffer? {
    var start = text.length
    while (start > 0 && text[start-1] in "0123456789., +-−*/×÷()%") {
        start--
        if (text.length - start > 96) return null
    }
    while (start < text.length && text[start] == ' ') start++
    if (start > 0 && !text[start-1].isWhitespace()) return null
    val suffix = text.substring(start)
    if (suffix.none { it in "+-−*/×÷%" }) return null
    val value = try {
        Arithmetic(suffix.replace('−','-').replace('×','*').replace('÷','/').replace(',','.')).result()
    } catch (_: IllegalArgumentException) { return null }
      catch (_: ArithmeticException) { return null }
    val label = value.stripTrailingZeros().toPlainString().replace('.',',')
    return if (label.length <= 48) InlineOffer(suffix,label) else null
}

private class Arithmetic(val input: String) {
    private var i = 0
    private var operations = 0
    private val precision = MathContext.DECIMAL64

    fun result(): BigDecimal {
        val answer = expression()
        require(i == input.length && operations > 0)
        return answer
    }

    private fun take(c: Char): Boolean {
        while (input.getOrNull(i) == ' ') i++
        if (input.getOrNull(i) != c) return false
        i++
        return true
    }

    private fun expression(): BigDecimal {
        var total = term()
        while (true) {
            val add = take('+')
            if (!add && !take('-')) return total
            val right = term(total)
            total = if (add) total + right else total - right
            operations++
        }
    }

    private fun term(base: BigDecimal? = null): BigDecimal {
        var value = factor(base)
        while (true) {
            val multiply = take('*')
            if (!multiply && !take('/')) return value
            val right = factor(null)
            value = if (multiply) value * right else value.divide(right,precision)
            operations++
        }
    }

    private fun factor(base: BigDecimal?): BigDecimal {
        val negative = take('-')
        var value = if (take('(')) expression().also { require(take(')')) } else {
            val start = i
            while (i < input.length && input[i] in "0123456789.") i++
            input.substring(start,i).toBigDecimal()
        }
        if (take('%')) {
            value = value.movePointLeft(2) * (base ?: BigDecimal.ONE)
            operations++
        }
        return if (negative) -value else value
    }
}
