package dev.neki

import androidx.compose.ui.draw.clipToBounds

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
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
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable
internal fun QuickMacros(ime: Keyboard,area: Dp,query: String,filter: String,
                         changeFilter: (String) -> Unit,live: Boolean,edit: (Macro?) -> Unit,close: () -> Unit) {
    val items = ime.availableMacros
    val categories = remember(items) { items.map { it.category }.filter { it.isNotBlank() }.distinct() }
    val visible = remember(items,filter,query) {
        items.filter { it.matchesQuery(query,filter) }
    }
    Column(Modifier.fillMaxWidth().height(area).padding(horizontal = 5.dp)) {
        if (!ime.supportsMacros) { Text("В этом поле шаблоны недоступны."); return@Column }
        if (!live && categories.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (category in listOf("") + categories)
                PanelChip(category.ifEmpty { "Все" },active = category == filter) { changeFilter(category) }
        }
        val card = if (live) area else panelRowHeight(if (categories.isEmpty()) area else area-38.dp,90.dp,84.dp,5.dp)
        if (items.isEmpty() && !live) PanelChip("+ Создать шаблон",active = true) { edit(null) }
        else if (visible.isEmpty()) EmptyState("Нет совпадений")
        else LazyVerticalGrid(GridCells.Adaptive(144.dp),modifier = Modifier.arrive(filter,horizontal = true,initial = false),verticalArrangement = Arrangement.spacedBy(5.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            items(visible,key = { it.command }) { macro ->
                PanelTile(Modifier.heightIn(min = card),click = { if (ime.insertMacro(macro) && !live) close() },
                    hold = { edit(macro) },active = macro.pinned) {
                    Text(macro.name,maxLines = 1,overflow = TextOverflow.Ellipsis,style = MaterialTheme.typography.titleSmall)
                    if (!live || area >= 68.dp) Text((if (macro.pinned) "★ " else "")+macro.command,style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,overflow = TextOverflow.Ellipsis)
                    if (!live || area >= 50.dp) Text(macro.body.take(140),maxLines = if (live && area < 84.dp) 1 else 2,overflow = TextOverflow.Ellipsis,style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
internal fun DecorativePanel(area: Dp,query: String,cyrillic: Boolean,change: (Boolean) -> Unit,live: Boolean,
                             insert: (String) -> Unit,select: (Int) -> Unit) {
    val russian = if (live && query.isNotBlank()) cyrillic || query.any { it in 'А'..'я' || it == 'ё' || it == 'Ё' } else cyrillic
    if (live && query.isEmpty()) {
        EmptyState("Введите фразу")
        return
    }
    val styles = remember(russian) { writingStyles.indices.filter { !russian || usesCurrentLayout(it) } }
    Column(Modifier.fillMaxWidth().height(area).padding(horizontal = 5.dp).arrive(cyrillic,horizontal = true,initial = false)) {
        if (!live) Row(Modifier.padding(bottom = 5.dp),horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            PanelChip("Латиница",Modifier.weight(1f),!cyrillic) { change(false) }
            PanelChip("Кириллица",Modifier.weight(1f),cyrillic) { change(true) }
        }
        val padding = if (live) 3.dp else 5.dp
        val sampleStyle = MaterialTheme.typography.titleMedium
        val captionStyle = MaterialTheme.typography.labelSmall
        val minimum = lineSpace(sampleStyle)+lineSpace(captionStyle)+padding*2+1.dp
        val card = if (live) panelRowHeight(area,46.dp,minimum,5.dp)
            else panelRowHeight(area-39.dp,65.dp,maxOf(54.dp,minimum),5.dp)
        key(russian) {
            LazyVerticalGrid(GridCells.Fixed(2),modifier = Modifier.weight(1f).clipToBounds(),horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                items(styles,key = { it }) { index ->
                    val sample = remember(index,query,russian) {
                        decorate(query.ifEmpty { if (russian) "Текст 123" else writingSample(index) },index)
                    }
                    PanelTile(Modifier.height(card),vertical = padding,
                        click = { if (query.isEmpty()) select(index) else insert(sample) }) {
                        Text(sample,maxLines = 1,style = sampleStyle,overflow = TextOverflow.Ellipsis)
                        Text(writingStyles[index],style = captionStyle,
                            maxLines = 1,overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
internal fun QuickThemes(ime: Keyboard,p: Preferences,area: Dp,close: () -> Unit) {
    val shelf by ime.savedThemes.data.collectAsState(initial = emptyPreferences())
    val saved by rememberLoaded<List<Pair<String,Preferences>>>(emptyList(),shelf) {
        withContext(Dispatchers.Default) {
            shelf.asMap().entries.sortedBy { it.key.name }.mapNotNull { entry ->
                runCatching { entry.key.name to ThemeFiles.decode(JSONObject(entry.value.toString())) }.getOrNull()
            }
        }
    }
    val current = remember(p) { ThemeFiles.snapshot(p) }
    Column(Modifier.fillMaxWidth().height(area).padding(horizontal = 8.dp)) {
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
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Surface(onClick = onClick,modifier = Modifier.respond(source),interactionSource = source,shape = RoundedCornerShape(16.dp),color = c.board,contentColor = c.board.ink()) {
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
