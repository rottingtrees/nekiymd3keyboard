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

internal class ClipFilters {
    var kind by mutableStateOf(ClipKind.ALL)
    var folder by mutableStateOf("")
}

private data class ExpandedClip(val blocks: List<String> = emptyList(),val fragments: List<ClipFragment> = emptyList())

private data class ClipResults(val folders: List<String>,val visible: List<ClipPreview>)

private suspend fun History.filterClips(rows: List<ClipPreview>,kind: ClipKind,folder: String,query: String): ClipResults {
    val folders = rows.map { it.clip.folder }.filter(String::isNotEmpty).distinct()
    val inFolder = folder.isNotEmpty() && folder in folders
    val recognize = kind == ClipKind.LINKS || kind == ClipKind.EMAIL || kind == ClipKind.PHONE
    val visible = rows.filter { (clip,preview) ->
        if (inFolder && folder != clip.folder) return@filter false
        val photo = clip.image.isNotEmpty()
        val include = when (kind) {
            ClipKind.ALL -> true
            ClipKind.PINNED -> clip.pinned
            ClipKind.FAVORITE -> clip.favorite
            ClipKind.PHOTO -> photo && !clip.screenshot
            ClipKind.SHOT -> clip.screenshot
            else -> !photo
        }
        if (!include) return@filter false
        val metadata = query.isBlank() || clip.folder.contains(query,true) ||
            photo && ((if (clip.screenshot) "Снимок экрана" else "Фото").contains(query,true) ||
                clip.image.substringAfterLast('.').contains(query,true))
        if (photo || metadata && !recognize) return@filter metadata
        // Short records are already in the Room projection. Fetch full content
        // only for a possible match past the preview, including split numbers.
        if (!recognize && matchesClipQuery(preview,query)) return@filter true
        val content = if (preview.length < 180) preview else read(clip.id)?.content() ?: return@filter false
        (metadata || matchesClipQuery(content,query)) && (!recognize || kind.recognizes(content))
    }
    return ClipResults(folders,visible)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Clips(ime: Keyboard, area: Dp, query: String, filters: ClipFilters, search: () -> Unit, reset: () -> Unit) {
    val dao = ime.history
    val kind = filters.kind
    val folder = filters.folder
    val result by key(dao,query,kind,folder) {
        remember {
            dao.observe().map { dao.filterClips(it,kind,folder,query.trim()) }.flowOn(Dispatchers.Default)
        }.collectAsState(initial = ClipResults(emptyList(),emptyList()))
    }
    val folders = result.folders
    val visible = result.visible
    var confirm by remember { mutableStateOf(false) }
    var duplicates by remember { mutableStateOf(false) }
    var expanded by remember { mutableLongStateOf(-1L) }
    val scope = rememberCoroutineScope()
    fun insert(id: Long) {
        val session = ime.session
        scope.launch {
            val text = withContext(Dispatchers.Default) { dao.read(id)?.content() }
            if (session == ime.session && ime.isInputViewShown && text != null) ime.send(text)
        }
    }
    val sessionId = ime.session
    val details by rememberLoaded(ExpandedClip(),expanded,sessionId) {
        if (expanded < 0) ExpandedClip() else withContext(Dispatchers.Default) {
            val text = dao.read(expanded)?.content().orEmpty()
            val blocks = buildList {
                var start = 0
                while (start < text.length) {
                    val end = text.chunkEnd(start,2000)
                    add(text.substring(start,end))
                    start = end
                }
            }
            ExpandedClip(blocks,clipFragments(text))
        }
    }
    val blocks = details.blocks
    val fragments = details.fragments
    Column(Modifier.fillMaxWidth().height(area)) {
        if (confirm) {
            Column(Modifier.padding(12.dp)) {
                Text(if (duplicates) "Оставить только свежие копии одинаковых текстов? Папки, фото, избранное и закреплённое сохранятся."
                    else "Удалить из всех папок всё, кроме избранного и закреплённого?")
                Row {
                    TextButton({ confirm = false }) { Text("Отмена") }
                    TextButton({
                        confirm = false
                        if (duplicates) ime.lifecycleScope.launch {
                            val count = dao.removeDuplicates()
                            android.widget.Toast.makeText(ime,"Удалено повторов: $count",android.widget.Toast.LENGTH_SHORT).show()
                        } else ime.lifecycleScope.launch { ime.removeClips() }
                    }) { Text("Удалить") }
                }
            }
            return@Column
        }
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(search) { Text("Поиск " + query.take(12)) }
            if (query.isNotEmpty()) TextButton(reset) { Text("Сброс") }
            ClipKind.entries.forEach { option ->
                FilterChip(kind == option && (option != ClipKind.ALL || folder !in folders),{
                    filters.kind = option
                    if (option == ClipKind.ALL) filters.folder = ""
                },{ Text(option.title) })
            }
            folders.forEach { name ->
                FilterChip(folder == name,{ filters.folder = if (folder == name) "" else name },{ Text("▸ $name") })
            }
            TextButton({ duplicates = true; confirm = true }) { Text("Убрать повторы") }
            TextButton({ duplicates = false; confirm = true }) { Text("Очистить") }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (query.trim().lowercase() in listOf("мяу","meow")) item { ClipboardCat() }
            else if (visible.isEmpty()) item {
                Text(if (query.isBlank() && kind == ClipKind.ALL && folder !in folders) "Буфер пуст" else "Совпадений нет",
                    Modifier.padding(16.dp))
            }
            visible.forEach { (clip,preview) ->
                val open = expanded == clip.id
                val photo = clip.image.isNotEmpty()
                val paste = { if (photo) ime.insertImage(clip.image) else insert(clip.id) }
                item(key = clip.id) {
                    Card(shape = RoundedCornerShape(20.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f).combinedClickable(onClick = paste,
                                onLongClickLabel = if (clip.pinned) "Открепить" else "Закрепить",
                                onLongClick = { ime.lifecycleScope.launch { dao.pin(clip.id) } }).padding(10.dp),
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
                        if (open && !photo && fragments.isNotEmpty()) {
                            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                fragments.forEach { part ->
                                    AssistChip(onClick = {
                                        if (sessionId == ime.session && ime.isInputViewShown) ime.send(part.value)
                                    },label = {
                                        Text(if (part.title == "В одну строку") part.title else part.title + " · " + part.value,
                                            Modifier.widthIn(max = 220.dp),maxLines = 1,overflow = TextOverflow.Ellipsis)
                                    })
                                }
                            }
                        }
                        if (open && photo) {
                            val info by rememberLoaded("",clip.image) {
                                withContext(Dispatchers.IO) {
                                    val file = ime.clipFile(clip.image)
                                    val size = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                    android.graphics.BitmapFactory.decodeFile(file.path,size)
                                    if (size.outWidth <= 0) "Файл недоступен" else
                                        "${file.extension.uppercase()} · ${size.outWidth} × ${size.outHeight} · " +
                                            android.text.format.Formatter.formatShortFileSize(ime,file.length())
                                }
                            }
                            Text(info,Modifier.padding(horizontal = 14.dp),style = MaterialTheme.typography.labelMedium)
                        }
                        if (open) Row(Modifier.horizontalScroll(rememberScrollState())) {
                            TextButton({
                                ime.startActivity(Intent(ime,ClipEditor::class.java).putExtra("id",clip.id)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }) { Text(if (photo) "Папка" else "Изменить") }
                            TextButton({ ime.lifecycleScope.launch { dao.pin(clip.id) } }) {
                                Text(if (clip.pinned) "Открепить" else "Закрепить")
                            }
                            folders.filter { it != clip.folder }.forEach { name ->
                                TextButton({ ime.lifecycleScope.launch { dao.move(clip.id,name) } }) { Text("В папку «$name»") }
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
