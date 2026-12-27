package dev.neki

import androidx.compose.foundation.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.*

@Composable
fun Editor.Gallery(choose: ((Look) -> Unit)? = null) {
    if (choose == null) SectionTitle("Стиль клавиатуры")
    LazyRow(Modifier.semantics { contentDescription = "Готовые стили" },
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(if (choose == null) Look.entries else Look.entries.reversed(),key = { it.name },contentType = { "look" }) { look ->
            val scheme = designs[look.palette]
            val bg = Color(scheme.board)
            val action = Color(scheme.action)
            Surface(onClick = { if (choose != null) choose(look) else applyTheme { applyLook(look) } },shape = RoundedCornerShape(22.dp),
                color = bg,contentColor = bg.ink(),modifier = Modifier.width(156.dp)) {
                Column(Modifier.background(Brush.linearGradient(listOf(bg,lerp(bg,action,look.gradient/100f))))
                    .padding(11.dp),verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(look.title,style = MaterialTheme.typography.titleMedium)
                    listOf("ЙЦУКЕ","ФЫВАП","↑ЯЧС↵").forEachIndexed { n,row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            row.forEachIndexed { i,ch ->
                                val special = n == 2 && (i == 0 || i == 4)
                                val face = if (special) Color(scheme.enter) else Color(scheme.key)
                                val shape = if (special) RoundedCornerShape(look.special) else keyOutline(look.form,look.round)
                                Box(Modifier.weight(1f).height(24.dp).background(
                                    face.copy(alpha = if (special) 1f else look.fill/100f),shape)
                                    .then(if (look == Look.CLASSIC || look == Look.GLASS)
                                        Modifier.border(1.dp,bg.ink().copy(alpha=.24f),shape) else Modifier),
                                    contentAlignment = Alignment.Center) {
                                    Text(ch.toString(),fontSize = 10.sp,color = face.ink())
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (choose == null) Note("Выбор стиля меняет палитру, форму и фон. Glass сохраняет выбранное фото.")
}

@Composable
fun Editor.ToolbarEditor() {
    val sequence = toolSequence(p[toolbarOrder])
    val count = p[quickCount] ?: 5
    val c = keyboardColors(p,MaterialTheme.colorScheme)
    Row(Modifier.fillMaxWidth().background(c.board,RoundedCornerShape(22.dp)).padding(6.dp)) {
        sequence.take(count).forEach { tool ->
            Box(Modifier.weight(1f).height(40.dp).background(
                if (tool == Tool.BOARD) c.action else Color.Transparent,RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center) {
                KeyLabel(tool.glyph,if (tool == Tool.BOARD) c.symbol else c.board.ink())
            }
        }
    }
    Note("Перетащите карточку в меню ⋯ на клавиатуре или измените порядок стрелками здесь. Первые $count инструментов видны сразу.")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Кнопок",Modifier.weight(1f))
        Options(listOf("3","4","5","6"),count-3) { save(quickCount,it+3) }
    }
    TextButton({ change { remove(toolbarOrder); remove(quickCount) } }) { Text("Исходный порядок") }
    Group {
        sequence.forEachIndexed { i,tool ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                KeyLabel(tool.glyph,MaterialTheme.colorScheme.primary)
                Text(tool.title,Modifier.weight(1f).padding(start = 10.dp))
                IconButton({
                    val dest = if (i < count) count else count-1
                    save(toolbarOrder,sequence.moving(i,dest).encoded())
                }) {
                    Glyph(if (i < count) R.drawable.ic_close else R.drawable.ic_pin,
                        if (i < count) "Убрать с панели · "+tool.title else "Закрепить · "+tool.title)
                }
                for (step in listOf(-1,1)) {
                    IconButton({
                        save(toolbarOrder,sequence.moving(i,i+step).encoded())
                    },enabled = i+step in sequence.indices) {
                        Glyph(if (step < 0) R.drawable.ic_left else R.drawable.ic_right,
                            tool.title + if (step < 0) " влево" else " вправо")
                    }
                }
            }
        }
    }
    ModeSettings()
}

private val searchIndex = mapOf(
    Page.KEYS to "скругление границы ширина тень ряд цифр высота отступ пробел буквы смещение размер положение подсказок",
    Page.COLORS to "конструктор тем микс контраст цвет обои прозрачность размытие фото градиент стиль AMOLED Glass Minimal Classic Expressive палитра",
    Page.PRESS to "перелистывание переходы скорость частицы конфетти звёзды звук вибрация отклик проваливание глубина пружина упругость анимация подсветка превью",
    Page.FONTS to "курсив Google Fonts TTF OTF размер насыщенность кириллица",
    Page.SPEED to "производительность экономичный максимальный сбалансированный частота экрана",
    Page.LANGUAGES to "запоминать последняя раскладка два двуязычные подсказки язык порядок раскладка русский английский украинский белорусский казахский немецкий французский испанский qwerty azerty qwertz",
    Page.INPUT to "касания чувствительность порог края точность нажатия shift свайп вверх выделение отменить повторить корни логарифмы математика макросы макрос без слеша сокращения команды шаблоны калькулятор вычисления заглавные регистр запятая запятой автопробел точка точки двоеточие многоточие пунктуация знаки свайп след буфер обмена deepl перевод API скриншоты снимки экрана подсказки жесты язык удаление пробел курсор удержание автоисправление caps lock",
    Page.THEMES to "сохранить импорт экспорт JSON",
    Page.WORDS to "личные слова добавить обучение выученное",
    Page.TOOLS to "раздельная планшет половины шаблоны темы закрепить инструменты цифровая цифры телефон перевод переводчик порядок кнопок эмодзи символы плавающая размер одна рука правка текста горизонтально альбомная ориентация",
    Page.DIAGNOSTICS to "ошибки сбои журнал отчёты экспорт sentry",
    Page.BACKUP to "экспорт импорт резервная копия восстановление перенос архив"
)

@Composable
fun SearchSettings(open: (Page) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    IconButton({ visible = true }) { Glyph(R.drawable.ic_search,"Поиск настроек") }
    if (!visible) return
    var query by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = { visible = false },title = { Text("Поиск настроек") },text = {
        Column {
            OutlinedTextField(query,{ query = it },Modifier.fillMaxWidth(),singleLine = true,
                placeholder = { Text("Например, вибрация") },shape = RoundedCornerShape(18.dp))
            val results = Page.entries.filter { page ->
                val words = listOf(page.title,page.subtitle,searchIndex[page]).joinToString(" ")
                query.trim().split(' ').all { words.contains(it,true) }
            }
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (results.isEmpty()) Text("Нет такого раздела",Modifier.padding(12.dp))
                results.forEach { page ->
                    Row(Modifier.fillMaxWidth().clickable { visible = false; open(page) }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Glyph(page.icon,color = MaterialTheme.colorScheme.primary)
                        Text(page.title,Modifier.padding(start = 12.dp))
                    }
                }
            }
        }
    },confirmButton = { TextButton({ visible = false }) { Text("Закрыть") } })
}
