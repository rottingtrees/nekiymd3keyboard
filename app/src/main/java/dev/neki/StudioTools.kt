package dev.neki

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.*

@Composable
fun Editor.Gallery() {
    SectionTitle("Стиль клавиатуры")
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Look.entries.forEach { look ->
            val scheme = designs[look.palette]
            val bg = Color(scheme.board)
            val action = Color(scheme.action)
            Surface(onClick = { applyTheme { applyLook(look) } },shape = RoundedCornerShape(22.dp),
                color = bg,contentColor = bg.ink(),modifier = Modifier.width(156.dp)) {
                Column(Modifier.background(Brush.linearGradient(listOf(bg,lerp(bg,action,look.gradient/100f))))
                    .padding(11.dp),verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(look.title,style = MaterialTheme.typography.titleMedium)
                    listOf("ЙЦУКЕ","ФЫВАП","↑ЯЧС↵").forEachIndexed { n,row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            row.forEachIndexed { i,ch ->
                                val special = n == 2 && (i == 0 || i == 4)
                                val face = if (special) Color(scheme.enter) else Color(scheme.key)
                                val shape = if (special) RoundedCornerShape(look.special) else keyOutline(when (look) {
                                    Look.PETAL -> 4
                                    Look.HONEY -> 5
                                    Look.ICE -> 6
                                    else -> 0
                                },look.round)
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
    Note("Выбор стиля меняет палитру, форму и фон. Glass сохраняет выбранное фото.")
}

@Composable
fun Editor.ToolbarEditor() {
    val sequence = toolSequence(p[toolbarOrder])
    val c = keyboardColors(p,MaterialTheme.colorScheme)
    Row(Modifier.fillMaxWidth().background(c.board,RoundedCornerShape(22.dp)).padding(6.dp)) {
        sequence.take(5).forEach { tool ->
            Box(Modifier.weight(1f).height(40.dp).background(
                if (tool == Tool.BOARD) c.action else Color.Transparent,RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center) {
                KeyLabel(tool.glyph,if (tool == Tool.BOARD) c.symbol else c.board.ink())
            }
        }
    }
    Note("Первые пять кнопок видны на клавиатуре. Остальные доступны в меню ⋯. Перемещайте их стрелками.")
    Group {
        sequence.forEachIndexed { i,tool ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                KeyLabel(tool.glyph,MaterialTheme.colorScheme.primary)
                Text(tool.title,Modifier.weight(1f).padding(start = 10.dp))
                for (step in listOf(-1,1)) {
                    IconButton({
                        val next = sequence.toMutableList()
                        next.add(i+step,next.removeAt(i))
                        save(toolbarOrder,next.joinToString(",") { it.name })
                    },enabled = i+step in sequence.indices) {
                        Glyph(if (step < 0) R.drawable.ic_left else R.drawable.ic_right,
                            tool.title + if (step < 0) " влево" else " вправо")
                    }
                }
            }
        }
    }
    OutlinedButton({ change { remove(toolbarOrder) } }) { Text("Исходный порядок") }
}

private val searchIndex = mapOf(
    Page.KEYS to "скругление границы ширина тень ряд цифр высота отступ пробел буквы смещение размер положение подсказок",
    Page.COLORS to "цвет обои прозрачность размытие фото градиент стиль AMOLED Glass Minimal Classic Expressive палитра",
    Page.PRESS to "частицы конфетти звёзды звук вибрация отклик проваливание глубина пружина упругость анимация подсветка превью",
    Page.FONTS to "курсив Google Fonts TTF OTF размер насыщенность кириллица",
    Page.SPEED to "производительность экономичный максимальный сбалансированный частота экрана",
    Page.INPUT to "заглавные регистр запятая запятой автопробел точка точки двоеточие многоточие пунктуация знаки свайп след буфер обмена подсказки жесты язык удаление пробел курсор удержание автоисправление caps lock",
    Page.THEMES to "сохранить импорт экспорт JSON",
    Page.WORDS to "личные слова добавить обучение выученное",
    Page.TOOLS to "инструменты порядок кнопок эмодзи символы",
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
