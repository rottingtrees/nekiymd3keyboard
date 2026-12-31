package dev.neki

import android.content.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.flowOn

internal class ClipFilters {
    var expanded by mutableLongStateOf(-1L)
    var confirm by mutableStateOf(false)
    var more by mutableStateOf(false)
    // null closes the picker. The empty string is a valid destination (no folder).
    var destination by mutableStateOf<String?>(null)
    val nested get() = expanded >= 0 || confirm || more
    fun back() {
        when {
            destination != null -> destination = null
            confirm -> confirm = false
            more -> more = false
            else -> expanded = -1L
        }
    }
    var kind by mutableStateOf(ClipKind.ALL)
    var folder by mutableStateOf("")
}

private data class ExpandedClip(val blocks: List<String> = emptyList(),val fragments: List<ClipFragment> = emptyList())

internal data class ClipSearch(val kind: ClipKind,val folder: String,val query: String)
internal data class ClipResults(val request: ClipSearch?,val folders: List<String> = emptyList(),
                                val visible: List<ClipPreview> = emptyList(),val failed: Boolean = false)

// Keep a single Room observation for this panel session. A change to the
// query, filters or history cancels any pending full-text reads.
@OptIn(ExperimentalCoroutinesApi::class)
internal fun Flow<List<ClipPreview>>.searchClips(requests: Flow<ClipSearch>,readText: suspend (Long) -> String?) =
    combine(requests) { rows, request -> rows to request }
        .mapLatest { (rows,request) ->
            try {
                filterClips(rows,request,readText)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                ClipResults(request,failed = true)
            }
        }
        .catch { emit(ClipResults(null,failed = true)) }

private suspend fun filterClips(rows: List<ClipPreview>,request: ClipSearch,readText: suspend (Long) -> String?): ClipResults {
    val (kind,folder,query) = request
    val folders = rows.map { it.clip.folder }.filter(String::isNotEmpty).distinct()
    val inFolder = folder.isNotEmpty()
    val recognize = kind == ClipKind.LINKS || kind == ClipKind.EMAIL || kind == ClipKind.PHONE
    val job = currentCoroutineContext()
    val visible = rows.filter { (clip,preview) ->
        job.ensureActive()
        if (inFolder && folder != clip.folder) return@filter false
        val photo = clip.image.isNotEmpty()
        val include = when (kind) {
            ClipKind.ALL -> true
            ClipKind.PINNED -> clip.pinned
            ClipKind.FAVORITE -> clip.favorite
            ClipKind.IMAGES -> photo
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
        val content = if (preview.length < 180) preview else readText(clip.id) ?: return@filter false
        (metadata || matchesClipQuery(content,query)) && (!recognize || kind.recognizes(content))
    }
    return ClipResults(request,folders,visible)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderPicker(folders: List<String>,current: String,chosen: String,select: (String) -> Unit,
    create: () -> Unit,cancel: () -> Unit,apply: () -> Unit) {
    val pending = chosen.takeIf { it.isNotEmpty() && it !in folders }
    Column(Modifier.fillMaxSize().padding(horizontal = 6.dp),verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Сейчас · "+current.ifEmpty { "Без папки" },Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                style = MaterialTheme.typography.labelMedium,maxLines = 1)
            PanelIcon(R.drawable.ic_plus,"Новая папка",true,create)
        }
        val choices = remember(folders,pending) { listOfNotNull(pending,"") + folders }
        LazyColumn(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(3.dp)) {
            items(choices,key = { it }) { name ->
                PanelChip(name.ifEmpty { "Без папки" },Modifier.fillMaxWidth(),chosen == name) { select(name) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            PanelChip("Отмена",Modifier.weight(1f),click = cancel)
            PanelChip("Переместить",Modifier.weight(1.4f),true,click = apply)
        }
    }
}

@Composable
internal fun Clips(ime: Keyboard, area: Dp, query: String, filters: ClipFilters,live: Boolean,
    create: () -> Unit,acceptName: () -> Unit) {
    if (live && filters.destination != null) {
        val valid = validFolderName(query)
        PanelChip(if (valid) "Выбрать папку" else "Введите название",Modifier.fillMaxWidth(),valid) {
            if (valid) acceptName()
        }
        return
    }
    val dao = ime.history
    val kind = filters.kind
    val folder = filters.folder
    val request = rememberUpdatedState(ClipSearch(kind,folder,query.trim()))
    val loaded by key(dao,ime.session) {
        remember {
            dao.observe().searchClips(snapshotFlow { request.value }) { dao.read(it)?.content() }
                .flowOn(Dispatchers.IO)
        }.collectAsState(initial = null)
    }
    // Only the first Room observation can be a loading screen. Keep the
    // mounted grid (including an empty result) until mapLatest publishes.
    val result = loaded
    if (result == null) {
        InitialLoad()
        return
    }
    val current = result.request == request.value
    if (result.failed) { EmptyState("Не удалось загрузить буфер"); return }
    val folders = result.folders
    LaunchedEffect(filters.expanded,result) {
        if (current && filters.expanded >= 0 && result.visible.none { it.clip.id == filters.expanded }) {
            filters.destination = null
            filters.expanded = -1
        }
    }
    val visible = result.visible
    var confirm by filters::confirm
    var duplicates by remember { mutableStateOf(false) }
    var expanded by filters::expanded
    val scope = rememberCoroutineScope()
    fun insert(id: Long) {
        val session = ime.session
        scope.launch {
            val text = withContext(Dispatchers.Default) { dao.read(id)?.content() }
            if (session == ime.session && ime.isInputViewShown && text != null && result.request == request.value) ime.send(text)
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
    val layer = when {
        confirm -> 3
        filters.destination != null -> 2
        expanded >= 0 -> 1
        else -> 0
    }
    Column(Modifier.fillMaxWidth().height(area).arrive(layer to filters.more,if (layer == 1) (-8).dp else 10.dp,layer > 1,initial = false)) {
        if (confirm && !live) {
            Box(Modifier.fillMaxSize(),contentAlignment = Alignment.Center) {
              ElevatedCard(Modifier.widthIn(max = 330.dp).padding(5.dp)) {
               Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp,vertical = 6.dp)) {
                Text(if (duplicates) "Оставить только свежие копии одинаковых текстов? Папки, фото, избранное и закреплённое сохранятся."
                    else "Удалить из всех папок всё, кроме избранного и закреплённого?",style = MaterialTheme.typography.bodyMedium)
                Row {
                    TextButton({ confirm = false }) { Text("Отмена") }
                    TextButton({
                        confirm = false
                        filters.more = false
                        if (duplicates) ime.lifecycleScope.launch {
                            val count = dao.removeDuplicates()
                            android.widget.Toast.makeText(ime,"Удалено повторов: $count",android.widget.Toast.LENGTH_SHORT).show()
                        } else ime.lifecycleScope.launch { ime.removeClips() }
                    }) { Text("Удалить") }
                }
               }
              }
            }
            return@Column
        }
        val selected = visible.firstOrNull { it.clip.id == expanded }?.clip
        if (selected != null) {
            val clip = selected
            val photo = clip.image.isNotEmpty()
            val paste = { if (result.request == request.value) { if (photo) ime.insertImage(clip.image) else insert(clip.id) } }
            val destination = filters.destination
            if (destination != null) {
                FolderPicker(folders,clip.folder,destination,{ filters.destination = it },create,filters::back) {
                    if (ime.session == sessionId && ime.allowHistory && ime.isInputViewShown) {
                        ime.lifecycleScope.launch { dao.move(clip.id,destination) }
                        filters.destination = null
                        expanded = -1
                    }
                }
                return@Column
            }
            Row(Modifier.padding(horizontal = 5.dp),verticalAlignment = Alignment.CenterVertically) {

                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(start = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    PanelChip(if (clip.pinned) "Открепить" else "Закрепить",active = clip.pinned) {
                        ime.lifecycleScope.launch { dao.pin(clip.id) }
                    }
                    if (ime.allowHistory) PanelChip("Папка") { filters.destination = clip.folder }
                    if (!photo) PanelChip("Изменить") {
                        ime.startActivity(Intent(ime,ClipEditor::class.java).putExtra("id",clip.id)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                    PanelChip("Удалить") { expanded = -1; ime.lifecycleScope.launch { ime.removeClips(clip.id) } }
                    PanelChip(if (clip.favorite) "Из избранного" else "В избранное",active = clip.favorite) {
                        ime.lifecycleScope.launch { dao.favorite(clip.id) }
                    }
                }
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                if (photo) item {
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
                    Text(info,Modifier.padding(horizontal = 10.dp),style = MaterialTheme.typography.labelMedium)
                    ClipPhoto(clip.image,Modifier.fillMaxWidth().height(area*.65f).clickable(onClick = paste),true)
                } else items(blocks) { block ->
                    Text(block,Modifier.fillMaxWidth().clickable(onClick = paste).padding(10.dp))
                }
            }
            if (!photo && fragments.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    fragments.forEach { part ->
                        PanelChip(if (part.title == "В одну строку") part.title else part.title + " · " + part.value,
                            Modifier.widthIn(max = 220.dp)) {
                            if (sessionId == ime.session && ime.isInputViewShown) ime.send(part.value)
                        }
                    }
                }
            }
            return@Column
        }
        if (!live) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (filters.more) {
                PanelChip("Убрать повторы") { duplicates = true; confirm = true }
                PanelChip("Очистить") { duplicates = false; confirm = true }
                return@Row
            }
            ClipKind.entries.forEach { option ->
                PanelChip(option.title,active = kind == option && (option != ClipKind.ALL || folder !in folders)) {
                    expanded = -1
                    filters.kind = option
                    if (option == ClipKind.ALL) filters.folder = ""
                }
            }
            folders.forEach { name ->
                PanelChip("▸ $name",active = folder == name) { filters.folder = if (folder == name) "" else name }
            }

        }
        val tile = (area-4.dp).coerceAtLeast(1.dp)
        val grid = rememberLazyStaggeredGridState()
        LaunchedEffect(result.request) {
            if (grid.firstVisibleItemIndex != 0 || grid.firstVisibleItemScrollOffset != 0) grid.scrollToItem(0)
        }
        LazyVerticalStaggeredGrid(StaggeredGridCells.Fixed(2),state = grid,modifier = Modifier.weight(1f).arrive(kind to folder,horizontal = true,initial = false).padding(horizontal = 5.dp,vertical = if (live) 2.dp else 5.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),verticalItemSpacing = 5.dp) {
            if (!live && query.trim().lowercase() in listOf("мяу","meow")) item(span = StaggeredGridItemSpan.FullLine) { ClipboardCat() }
            else if (visible.isEmpty()) item(span = StaggeredGridItemSpan.FullLine) {
                Text(if (query.isBlank() && kind == ClipKind.ALL && folder !in folders) "Буфер пуст" else "Совпадений нет",
                    Modifier.padding(12.dp))
            }
            items(visible,key = { it.clip.id },contentType = { it.clip.image.isNotEmpty() }) { (clip,preview) ->
                val photo = clip.image.isNotEmpty()
                val paste = { if (result.request == request.value) { if (photo) ime.insertImage(clip.image) else insert(clip.id) } }
                val label = if (clip.screenshot) "Снимок экрана" else "Фото"
                val bounds = if (live) Modifier.height(tile) else Modifier.fillMaxWidth().heightIn(min = 52.dp)
                PanelTile(bounds.currentResults(current).semantics { if (photo) contentDescription = label },
                    paste,if (live) null else ({ filters.more = false; expanded = clip.id }),active = clip.pinned,enabled = current) {
                    if ((!live || area >= 64.dp) && (clip.favorite || clip.pinned || clip.folder.isNotEmpty())) {
                        Text(listOfNotNull(if (clip.pinned) "Закреплено" else null,if (clip.favorite) "★" else null,
                            clip.folder.takeIf { it.isNotEmpty() }).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,maxLines = 1,overflow = TextOverflow.Ellipsis)
                    }
                    if (photo) {
                        val imageBounds = if (live) Modifier.fillMaxWidth().weight(1f)
                            else Modifier.fillMaxWidth().heightIn(min = 68.dp,max = maxOf(92.dp,area*.78f))
                        ClipPhoto(clip.image,imageBounds,fit = false,natural = !live)
                    }
                    else Text(preview,style = MaterialTheme.typography.bodySmall,maxLines = 5,overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
