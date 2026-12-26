package dev.neki

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable
internal fun QuickMacros(ime: Keyboard,area: Dp,close: () -> Unit) {
    val items = ime.availableMacros
    val categories = remember(items) { items.map { it.category }.filter { it.isNotBlank() }.distinct() }
    var filter by remember(categories) { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().height(area).padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Шаблоны",Modifier.weight(1f),style = MaterialTheme.typography.titleMedium)
            TextButton(close) { Text("К буквам") }
        }
        if (items.isEmpty()) {
            Note(if (!ime.supportsMacros) "В этом поле шаблоны недоступны."
                else "Создайте первый шаблон в настройках → Ввод → Шаблоны и макросы.")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (categories.isNotEmpty()) item(key = "categories",contentType = "filter") {
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (category in listOf("") + categories)
                            FilterChip(filter == category,{ filter = category },{ Text(category.ifEmpty { "Все" }) })
                    }
                }
                items(items.filter { filter.isEmpty() || it.category == filter },
                    key = { it.command },contentType = { "template" }) { macro ->
                    Surface(onClick = { if (ime.insertMacro(macro)) close() },shape = RoundedCornerShape(16.dp),
                        color = if (macro.pinned) MaterialTheme.colorScheme.secondaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text((if (macro.pinned) "★ " else "") + macro.name,Modifier.weight(1f),
                                maxLines = 1,overflow = TextOverflow.Ellipsis)
                            Text(macro.command,Modifier.widthIn(max = 124.dp),maxLines = 1,
                                overflow = TextOverflow.Ellipsis,style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun QuickThemes(ime: Keyboard,p: Preferences,area: Dp,close: () -> Unit) {
    val shelf by ime.savedThemes.data.collectAsState(initial = emptyPreferences())
    val saved by produceState<List<Pair<String,Preferences>>>(emptyList(),shelf) {
        value = withContext(Dispatchers.Default) {
            shelf.asMap().entries.sortedBy { it.key.name }.mapNotNull { entry ->
                runCatching { entry.key.name to ThemeFiles.decode(JSONObject(entry.value.toString())) }.getOrNull()
            }
        }
    }
    val current = remember(p) { ThemeFiles.snapshot(p) }
    Column(Modifier.fillMaxWidth().height(area).padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Темы",Modifier.weight(1f),style = MaterialTheme.typography.titleMedium)
            TextButton(close) { Text("К буквам") }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(saved,key = { "saved:" + it.first },contentType = { "theme" }) { (name,theme) ->
                QuickLook("★ $name",theme,current == theme) {
                    ime.applyKeyboardTheme(theme)
                    close()
                }
            }
            items(Look.entries.reversed(),key = { it.name },contentType = { "theme" }) { look ->
                val theme = remember(current,look) { current.toMutablePreferences().apply { applyLook(look) }.toPreferences() }
                QuickLook(look.title,theme,current == theme) {
                    ime.applyKeyboardTheme(theme)
                    close()
                }
            }
        }
    }
}

@Composable
private fun QuickLook(label: String,theme: Preferences,current: Boolean,onClick: () -> Unit) {
    val c = keyboardColors(theme,MaterialTheme.colorScheme)
    Surface(onClick = onClick,shape = RoundedCornerShape(16.dp),color = c.board,contentColor = c.board.ink()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label,Modifier.weight(1f),maxLines = 1,overflow = TextOverflow.Ellipsis)
            if (current) Glyph(R.drawable.ic_done,"Текущая тема")
            val shape = keyOutline(theme[shapeKey] ?: 0,theme[radius] ?: 34,theme)
            Box(Modifier.size(30.dp,34.dp).background(c.key,shape),contentAlignment = Alignment.Center) {
                Text("А",color = c.ink)
            }
            Box(Modifier.size(40.dp,34.dp).background(c.space,RoundedCornerShape(50)))
            Box(Modifier.size(34.dp).background(c.enter,RoundedCornerShape(50)),contentAlignment = Alignment.Center) {
                KeyLabel("↵",c.enter.ink())
            }
        }
    }
}
