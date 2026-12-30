package dev.neki

import android.text.InputType
import android.view.KeyEvent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import java.text.DecimalFormatSymbols

internal enum class Pad {
    PHONE, PIN, INTEGER, SIGNED, DECIMAL, SIGNED_DECIMAL, MANUAL;

    companion object {
        fun forInput(type: Int): Pad? = when (type and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_PHONE -> PHONE
            InputType.TYPE_CLASS_NUMBER -> {
                val signed = type and InputType.TYPE_NUMBER_FLAG_SIGNED != 0
                val decimal = type and InputType.TYPE_NUMBER_FLAG_DECIMAL != 0
                when {
                    type and InputType.TYPE_MASK_VARIATION == InputType.TYPE_NUMBER_VARIATION_PASSWORD -> PIN
                    signed && decimal -> SIGNED_DECIMAL
                    signed -> SIGNED
                    decimal -> DECIMAL
                    else -> INTEGER
                }
            }
            else -> null
        }
    }

    fun rows(extra: Boolean,separator: String): List<List<String>> {
        val labels = when {
            this == MANUAL && !extra -> listOf("1 2 3 + -","4 5 6 * /","7 8 9 ( )","*# 0 $separator ⌫ Ввод")
            this == MANUAL -> listOf("( / ) -","% Пауза , ␣","* Ждать = ⌫","123 + . Ввод")
            this == PHONE -> if (extra) listOf(
                "( / ) -","N Пауза , ␣","* Ждать # ⌫","123 + . Ввод"
            ) else listOf("1 2 3 -","4 5 6 ␣","7 8 9 ⌫","*# 0 + Ввод")
            this == INTEGER || this == PIN -> listOf("1 2 3","4 5 6","7 8 9","⌫ 0 Ввод")
            else -> {
                val left = if (this == DECIMAL) "" else "-"
                val right = if (this == SIGNED) "" else separator
                listOf("1 2 3 ←","4 5 6 →","7 8 9 ⌫","$left 0 $right Ввод")
            }
        }
        return labels.map { row -> row.split(" ").filter(String::isNotEmpty) }
    }
}

internal fun padValue(label: String) = when (label) {
    "Пауза" -> ","
    "Ждать" -> ";"
    "␣" -> " "
    else -> label
}

@Composable
internal fun NumberPad(ime: Keyboard,pad: Pad,extra: Boolean,size: Dp,switch: () -> Unit,enter: () -> Unit) {
    val separator = remember(ime.session) { DecimalFormatSymbols.getInstance().decimalSeparator.toString() }
    val rows = remember(pad,extra,separator) { pad.rows(extra,separator) }
    rows.forEach { row ->
        Row(Modifier.fillMaxWidth()) {
            row.forEach { label ->
                when (label) {
                    "⌫" -> Key(label,size,special = true,gesture = "delete",
                        move = { ime.eraseWord(-it) }) { ime.backspace() }
                    "Ввод" -> Key(ime.actionLabel,size,special = true,gesture = "enter") { enter() }
                    "*#","123" -> Key(label,size,special = true) { switch() }
                    "←","→" -> Key(label,size,special = true) {
                        ime.navigate(if (label == "←") KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT,false)
                    }
                    else -> {
                        val wide = label == "0" && (pad == Pad.DECIMAL || pad == Pad.SIGNED)
                        val alternate = if (pad == Pad.MANUAL || pad == Pad.DECIMAL || pad == Pad.SIGNED_DECIMAL) {
                            if (label == separator) (if (separator == ",") "." else ",") else ""
                        } else ""
                        Key(label,size,gesture = if (pad == Pad.PIN) "pin" else "",width = if (wide) 2f else 1f,alternatives = alternate,
                            special = label.length > 1 || label == "␣") { ime.send(padValue(it)) }
                    }
                }
            }
        }
    }
}
