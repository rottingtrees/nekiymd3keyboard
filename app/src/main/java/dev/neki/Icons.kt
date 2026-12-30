package dev.neki

import androidx.compose.ui.layout.layout

import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private val icons = mapOf(
    "◉" to (R.drawable.ic_palette to "Темы"),
    "/…" to (R.drawable.ic_words to "Шаблоны"),
    "Aa" to (R.drawable.ic_text to "Шрифты"),
    "✎" to (R.drawable.ic_edit to "Правка текста"),
    "▣" to (R.drawable.ic_picture to "Плавающая клавиатура"),
    "⋯" to (R.drawable.ic_tools to "Инструменты"),
    "⌨" to (R.drawable.ic_keyboard to "Клавиатура"),
    "▤" to (R.drawable.ic_clipboard to "Буфер обмена"),
    "☺" to (R.drawable.ic_emoji to "Эмодзи"),
    "Ω" to (R.drawable.ic_unicode to "Символы"),
    "↔" to (R.drawable.ic_split to "Соединить клавиатуру"),
    "◫" to (R.drawable.ic_hand to "Режим одной руки"),
    "→" to (R.drawable.ic_right to "Справа"),
    "←" to (R.drawable.ic_left to "Слева"),
    "⚙" to (R.drawable.ic_settings to "Настройки"),
    "⇧" to (R.drawable.ic_shift to "Заглавные"),
    "⇪" to (R.drawable.ic_caps to "Caps Lock"),
    "⌫" to (R.drawable.ic_delete to "Удалить"),
    "🌐" to (R.drawable.ic_globe to "Сменить язык"),
    "↵" to (R.drawable.ic_enter to "Ввод"),
    "➤" to (R.drawable.ic_send to "Отправить"),
    "⇥" to (R.drawable.ic_next to "Далее"),
    "✓" to (R.drawable.ic_done to "Готово"),
    "⌕" to (R.drawable.ic_search to "Поиск"),
    "✕" to (R.drawable.ic_close to "Закрыть"),
    "⬆" to (R.drawable.ic_shift to "Заглавные включены")
)

// Fractions use the padded key face, not the device screen or hit target.
internal fun labelScale(width: Int,height: Int,contentWidth: Int,contentHeight: Int,
                        mode: Boolean,digit: Boolean): Float {
    val w = when { mode -> .70f; digit -> .52f; else -> .84f }
    val h = when { mode -> .43f; digit -> .57f; else -> .69f }
    return minOf(1f,width*w/contentWidth.coerceAtLeast(1),height*h/contentHeight.coerceAtLeast(1))
}

@Composable
fun KeyLabel(label: String, tint: Color, size: androidx.compose.ui.unit.TextUnit = 21.sp,
             family: FontFamily = FontFamily.Default, transform: TextGeometricTransform? = null, modifier: Modifier = Modifier) {
    val icon = icons[label]
    if (icon == null) {
        val switchPage = label == "?123" || label == "=\\<" || label == "ABC" || label == "123" || label == "*#"
        val textSize = if (switchPage) 14.sp else if (label.length > 2) 13.sp else size
        // Fit the painted label, keeping the parent key and its hit box intact.
        val fit = modifier.layout { child, limits ->
            val text = child.measure(androidx.compose.ui.unit.Constraints())
            val scale = labelScale(limits.maxWidth,limits.maxHeight,text.width,text.height,
                switchPage,label.singleOrNull()?.isDigit() == true)
            val w = (text.width*scale).roundToInt()
            val h = (text.height*scale).roundToInt()
            layout(w,h) {
                text.placeWithLayer((w-text.width)/2,(h-text.height)/2) { scaleX = scale; scaleY = scale }
            }
        }
        Text(label, modifier = fit, color = tint, maxLines = 1, softWrap = false,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            style = TextStyle(fontFamily = if (switchPage) FontFamily.SansSerif else family,fontSize = textSize,lineHeight = textSize * 1.12f,
                textGeometricTransform = transform))
    } else {
        Icon(painterResource(icon.first),icon.second,modifier.then(Modifier.layout { measurable,limits ->
            val side = minOf(23.dp.roundToPx(),size.value.dp.roundToPx(),
                (limits.maxWidth*.56f).roundToInt(),(limits.maxHeight*.53f).roundToInt())
            val child = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(side,side))
            layout(side,side) { child.place(0,0) }
        }),tint)
    }
}
