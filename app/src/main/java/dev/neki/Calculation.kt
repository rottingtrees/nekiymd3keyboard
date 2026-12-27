package dev.neki

import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.*

private val functions = setOf("sqrt","cbrt","root","log","lg","ln","log2","log10","exp",
    "sin","cos","tan","tg","cot","ctg","asin","acos","atan","abs","pi","e")
private const val symbols = "0123456789., +-−*/×÷()%!^²³√∛π°;"
private val approximate = MathContext(14)

private const val endings = "0123456789)%!²³π°"
private const val separators = ".,;:!?…«»"

internal fun mathEnding(text: String): Boolean =
    text.any { it in endings || it in "+-−*/×÷^√∛" }

// Keep the prose after a completed expression as part of the verified edit.
// Never split a number, identifier or unfinished expression at an operator.
private fun expressionEnd(text: String): Int {
    var end = text.length
    while (end > 0) {
        val c = text[end-1]
        if (c in endings && (c != '!' || text.getOrNull(end-2)?.let { it in endings } == true)) return end
        if (c in "eE" && end > 1 && text[end-2] in "+-−*/×÷^(") return end
        if (text.regionMatches(end-2,"pi",0,2,true)) return end
        if (c.isLetter()) {
            while (end > 0 && text[end-1].isLetter()) end--
            if (end > 0 && !text[end-1].isWhitespace() && text[end-1] !in separators) return 0
        } else if (c.isWhitespace() || c in separators) end--
        else return 0
    }
    return 0
}

internal fun calculation(text: String): InlineOffer? {
    val end = expressionEnd(text)
    var depth = 0
    var start = end
    while (start > 0) {
        val ch = text[start-1]
        if (ch == ')') depth++
        if (ch == '(') depth--
        if (start < end && depth == 0 && ch in ".,;!" && text.getOrNull(start)?.isWhitespace() == true) break
        if (ch in symbols) start--
        else if (ch in 'a'..'z' || ch in 'A'..'Z') {
            var pos = start - 1
            while (pos > 0 && text[pos-1].isLetter() && text[pos-1] != 'π') pos--
            val name = text.substring(pos,start).lowercase()
            if (name !in functions || (name !in setOf("pi","e") && text.getOrNull(start) != '(' &&
                !(name == "log" && text.getOrNull(start)?.isDigit() == true))) break
            start = pos
        } else break
        if (end - start > 96) return null
    }
    while (start < end && text[start] == ' ') start++
    if (start == end || start > 0 && !text[start-1].isWhitespace() && text[start-1] !in separators) return null
    val suffix = text.substring(start,end)
    if (suffix.all { it.isDigit() || it in "., " }) return null
    return try {
        val input = suffix.lowercase().replace('−','-').replace('×','*').replace('÷','/').replace(',','.')
        val value = Arithmetic(input).result().stripTrailingZeros()
        val label = value.toPlainString().replace('.',',')
        val tail = text.substring(end)
        if (label.length > 48) null
        else InlineOffer(text.substring(start),label,tail = tail)
    } catch (_: IllegalArgumentException) { null }
      catch (_: ArithmeticException) { null }
}

// Bare quantities, dates and phone numbers may have a mathematical reading.
// Keep the explicit result button for them without rewriting ordinary prose.
private val quantity = Regex("""[+−-]?\d+(?:[.,]\d+)?[%°!]""")
private val dateOrPhone = Regex("""(?:\d{1,4}[-/]\d{1,2}[-/]\d{2,4}|\+?\d[\d ()-]*-\d{2,4}-\d{2,4}|\+?\d[\d ()-]*\(\d{2,4}\)[\d ()-]+)""")

internal fun calculationOnSpace(text: String, shown: InlineOffer? = null): Correction? {
    val last = text.lastOrNull() ?: return null
    if (last !in endings && last !in "eEiI") return null
    if (last.isLetter() && last != 'π' && !text.endsWith("pi",true) &&
        !(last in "eE" && text.length > 1 && text[text.lastIndex-1] in "+-−*/×÷^(")) return null
    val offer = shown ?: calculation(text) ?: return null
    val source = offer.suffix
    if (offer.macro != null || offer.tail.isNotEmpty() || !text.endsWith(source) ||
        quantity.matches(source) || dateOrPhone.matches(source) || source == "π" || source.equals("pi",true)) return null
    return Correction(source,offer.label,text.dropLast(source.length).takeLast(32))
}

private class Arithmetic(private val input: String) {
    private var i = 0
    private var operations = 0
    private val precision = MathContext.DECIMAL64

    fun result(): BigDecimal {
        val answer = expression()
        require(i == input.length && operations > 0)
        return answer
    }

    private fun peek(): Char {
        while (input.getOrNull(i) == ' ') i++
        return input.getOrNull(i) ?: '\u0000'
    }

    private fun take(c: Char): Boolean {
        if (peek() != c) return false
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
        var value = power(base)
        while (true) {
            val divide = take('/')
            if (!divide && !take('*') && peek() !in "(π√∛" && peek() !in 'a'..'z') return value
            val right = power(null)
            value = if (divide) value.divide(right,precision) else value * right
            operations++
        }
    }

    // Powers associate to the right and bind more tightly than unary minus.
    private fun power(base: BigDecimal?): BigDecimal {
        if (take('-')) return -power(base)
        if (take('+')) return power(base)
        var value = atom()
        while (true) {
            value = when {
                take('²') -> raised(value,BigDecimal(2))
                take('³') -> raised(value,BigDecimal(3))
                take('!') -> {
                    val n = value.intValueExact()
                    require(n in 0..40)
                    (2..n).fold(BigDecimal.ONE) { acc,k -> acc * BigDecimal(k) }
                }
                take('°') -> decimal(Math.toRadians(real(value)))
                else -> break
            }
            operations++
        }
        if (take('^')) {
            value = raised(value,power(null))
            operations++
        }
        if (take('%')) {
            value = value.movePointLeft(2) * (base ?: BigDecimal.ONE)
            operations++
        }
        return value
    }

    private fun raised(value: BigDecimal, exponent: BigDecimal): BigDecimal {
        require(exponent.abs() <= BigDecimal(1000))
        if (exponent.stripTrailingZeros().scale() > 0) return decimal(real(value).pow(real(exponent)))
        val n = exponent.intValueExact()
        require(n != 0 || value.signum() != 0)
        // Bound both magnitude and scale before allocating a power.
        require((value.precision().toLong() + abs(value.scale().toLong())) * abs(n) <= 4096)
        val positive = value.pow(abs(n))
        return if (n < 0) BigDecimal.ONE.divide(positive,precision) else positive
    }

    private fun atom(): BigDecimal {
        if (take('(')) return expression().also { require(take(')')) }
        if (take('√')) return function("sqrt",atom(),null)
        if (take('∛')) return function("cbrt",if (take('-')) -atom() else atom(),null)
        if (take('π')) {
            operations++
            return BigDecimal.valueOf(PI)
        }
        val start = i
        if (peek() in 'a'..'z') {
            while (i < input.length && input[i] in 'a'..'z') i++
            if (input.substring(start,i) == "log") while (i < input.length && input[i].isDigit()) i++
            val name = input.substring(start,i)
            require(name in functions)
            if (name == "pi" || name == "e") {
                operations++
                return BigDecimal.valueOf(if (name == "pi") PI else E)
            }
            require(take('('))
            val x = expression()
            val y = if (take(';')) expression() else null
            require(take(')'))
            return function(name,x,y)
        }
        while (i < input.length && input[i] in "0123456789.") i++
        return input.substring(start,i).toBigDecimal()
    }

    private fun real(value: BigDecimal): Double = value.toDouble().also {
        require(it.isFinite() && (it != 0.0 || value.signum() == 0))
    }

    private fun decimal(value: Double): BigDecimal {
        require(value.isFinite())
        return BigDecimal.valueOf(value).round(approximate)
    }

    private fun function(name: String,first: BigDecimal,second: BigDecimal?): BigDecimal {
        operations++
        if (second != null) require(name == "log" || name == "root")
        if (name == "abs") return first.abs()
        val x = real(first)
        val y = second?.let(::real)
        return decimal(when (name) {
            "sqrt" -> sqrt(x)
            "cbrt" -> Math.cbrt(x)
            "root" -> {
                require(y != null && x in 1.0..1000.0 && x == floor(x))
                require(y >= 0 || x % 2 == 1.0)
                sign(y) * abs(y).pow(1.0/x)
            }
            "ln" -> ln(x)
            "lg","log10" -> log10(x)
            "log2" -> log2(x)
            "log" -> if (y == null) log10(x) else {
                require(x > 0 && x != 1.0)
                log(y,x)
            }
            "exp" -> exp(x).also { require(it != 0.0) }
            "asin" -> asin(x)
            "acos" -> acos(x)
            "atan" -> atan(x)
            "sin","cos","tan","tg","cot","ctg" -> {
                val s = sin(x).let { if (abs(it) < 1e-13 && abs(x) > 1) 0.0 else it }
                val c = cos(x).let { if (abs(it) < 1e-13) 0.0 else it }
                when (name) {
                    "sin" -> s
                    "cos" -> c
                    "tan","tg" -> s/c
                    else -> c/s
                }
            }
            else -> throw IllegalArgumentException()
        })
    }
}
