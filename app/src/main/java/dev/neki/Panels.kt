package dev.neki

import android.content.*
import android.view.inputmethod.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import org.json.JSONObject

@Composable
fun Clips(ime: Keyboard, area: Dp, query: String, search: () -> Unit, reset: () -> Unit) {
    val dao = ime.history
    val entries by remember(dao,query) {
        dao.observe().map { list ->
            if (query.isBlank()) list else list.filter {
                it.preview.contains(query,true) || dao.read(it.clip.id)?.content()?.contains(query,true) == true
            }
        }.flowOn(Dispatchers.Default)
    }.collectAsState(initial = emptyList())
    var filter by remember { mutableIntStateOf(0) }
    var folder by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    val folders = remember(entries) { entries.map { it.clip.folder }.filter(String::isNotEmpty).distinct() }
    val visible = remember(entries,filter,folder) {
        entries.filter { (c,_) ->
            (folder !in folders || c.folder == folder) && when (filter) {
                1 -> c.image.isEmpty()
                2 -> c.image.isNotEmpty() && !c.screenshot
                3 -> c.screenshot
                4 -> c.favorite
                5 -> c.pinned
                else -> true
            }
        }
    }
    var expanded by remember { mutableLongStateOf(-1L) }
    val scope = rememberCoroutineScope()
    fun insert(id: Long) {
        val session = ime.session
        scope.launch {
            val text = withContext(Dispatchers.Default) { dao.read(id)?.content() }
            if (session == ime.session && ime.isInputViewShown && text != null) ime.send(text)
        }
    }
    val blocks by produceState(emptyList<String>(), expanded) {
        value = emptyList()
        if (expanded >= 0) value = withContext(Dispatchers.Default) {
            val text = dao.read(expanded)?.content().orEmpty()
            buildList {
                var start = 0
                while (start < text.length) {
                    var end = minOf(start + 2000, text.length)
                    if (end < text.length && text[end - 1].isHighSurrogate()) end--
                    add(text.substring(start, end))
                    start = end
                }
            }
        }
    }
    Column(Modifier.fillMaxWidth().height(area)) {
        if (confirm) {
            Column(Modifier.padding(12.dp)) {
                Text("Удалить из всех папок всё, кроме избранного и закреплённого?")
                Row {
                    TextButton({ confirm = false }) { Text("Отмена") }
                    TextButton({
                        confirm = false
                        ime.lifecycleScope.launch { ime.removeClips() }
                    }) { Text("Удалить") }
                }
            }
            return@Column
        }
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(search) { Text("Поиск " + query.take(12)) }
            if (query.isNotEmpty()) TextButton(reset) { Text("Сброс") }
            listOf("Все","Текст","Фото","Снимки","Избранное","Закреплено").forEachIndexed { i,label ->
                FilterChip(filter == i && folder !in folders,{
                    filter = i
                    folder = ""
                },{ Text(label) })
            }
            folders.forEach { name ->
                FilterChip(folder == name,{ folder = name; filter = 0 },{ Text("▸ $name") })
            }
            TextButton({ confirm = true }) { Text("Очистить") }
        }
        if (visible.isEmpty()) Text(if (query.isEmpty() && entries.isEmpty()) "Буфер пуст" else "Совпадений нет",
            Modifier.padding(16.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            visible.forEach { (clip,preview) ->
                val open = expanded == clip.id
                val photo = clip.image.isNotEmpty()
                val paste = { if (photo) ime.insertImage(clip.image) else insert(clip.id) }
                item(key = clip.id) {
                    Card(shape = RoundedCornerShape(20.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f).clickable(onClick = paste).padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                if (photo) ClipPhoto(clip.image,Modifier.size(48.dp))
                                Column(Modifier.padding(start = 4.dp)) {
                                    if (clip.folder.isNotEmpty() || clip.pinned)
                                        Text(listOf(if (clip.pinned) "Закреплено" else "",clip.folder)
                                            .filter(String::isNotEmpty).joinToString(" · "),
                                            style = MaterialTheme.typography.labelSmall,maxLines = 1)
                                    Text(when {
                                        clip.screenshot -> "Снимок экрана"
                                        photo -> "Фото"
                                        else -> preview
                                    },maxLines = 2,overflow = TextOverflow.Ellipsis)
                                }
                            }
                            IconButton({ ime.lifecycleScope.launch { dao.favorite(clip.id) } },
                                Modifier.semantics { contentDescription = if (clip.favorite) "Из избранного" else "В избранное" }) {
                                Text(if (clip.favorite) "★" else "☆",fontSize = 22.sp)
                            }
                            IconButton({ expanded = if (open) -1 else clip.id },
                                Modifier.semantics { contentDescription = if (open) "Свернуть" else "Действия" }) {
                                Text(if (open) "▲" else "▼")
                            }
                        }
                        if (open) Row(Modifier.horizontalScroll(rememberScrollState())) {
                            TextButton({
                                ime.startActivity(Intent(ime,ClipEditor::class.java).putExtra("id",clip.id)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }) { Text(if (photo) "Папка" else "Изменить") }
                            TextButton({ ime.lifecycleScope.launch { dao.pin(clip.id) } }) {
                                Text(if (clip.pinned) "Открепить" else "Закрепить")
                            }
                            TextButton({ ime.lifecycleScope.launch { ime.removeClips(clip.id) } }) { Text("Удалить") }
                        }
                    }
                }
                if (open && photo) item {
                    ClipPhoto(clip.image,Modifier.fillMaxWidth().height(area*.75f).clickable(onClick = paste),true)
                } else if (open) items(blocks) { block ->
                    Text(block,Modifier.fillMaxWidth().clickable(onClick = paste).padding(horizontal = 12.dp))
                }
            }
        }
    }
}
