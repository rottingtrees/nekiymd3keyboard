package dev.neki

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun Editor.FontsPage() {
    val installed by ctx.installedFonts.data.collectAsState(initial = emptyPreferences())
    val names = remember(installed) {
        builtInFonts + installed.asMap().entries.associate { it.key.name to it.value.toString() }
    }
    val searchTab = LocalSearch.current?.hit?.tab
    var tab by rememberSaveable { mutableIntStateOf(searchTab ?: 0) }
    val hints = tab == 1
    val target = when (tab) { 1 -> smallFace; 2 -> interfaceFace; else -> mainFace }
    val chosen = p[target] ?: if (hints) null else "system"
    var catalog by rememberSaveable { mutableStateOf(false) }
    var loading by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }

    fun importFont(family: CatalogFace? = null, uri: Uri? = null) {
        if (loading != null) return
        loading = family?.name ?: "Файл"
        failed = null
        scope.launch {
            try {
                val id = withContext(Dispatchers.IO) {
                    if (family == null) FontLibrary.install(ctx,requireNotNull(uri))
                    else FontLibrary.download(ctx,family)
                }
                save(target,id)
                catalog = false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (family == null) message("Не удалось открыть шрифт. Выберите файл TTF или OTF до 20 МБ.")
                else failed = family.name
            } finally {
                loading = null
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importFont(uri = uri)
    }

    Options(listOf("Буквы","Подсказки","Интерфейс"),tab) { tab = it }
    Group {
        Text(if (tab == 2 && chosen == FOLLOW_KEYS) "Как на клавишах" else names[chosen] ?: "Как у букв", style = MaterialTheme.typography.titleMedium)
        if (tab == 2) {
            Options(listOf("Системный","Как на клавишах","Свой"),
                when (chosen) { "system" -> 0; FOLLOW_KEYS -> 1; else -> 2 }) {
                save(target,when (it) {
                    0 -> "system"
                    1 -> FOLLOW_KEYS
                    else -> chosen?.takeUnless { id -> id == "system" || id == FOLLOW_KEYS }
                        ?: names.keys.first { id -> id != "system" }
                })
            }
            Slide("Размер текста интерфейса",interfaceSize,18,14..24,"sp")
            Text("Привет, мой друг!",style = MaterialTheme.typography.bodyLarge)
            Note("Для своего шрифта выберите вариант ниже или загрузите файл.")
        } else if (hints) {
            Slide("Размер подсказок",hintSize,9,7..12,"sp")
            if (chosen != null) TextButton({ change { remove(smallFace) } }) { Text("Как у букв") }
        } else {
            Slide("Размер букв",keyFont,21,16..26,"sp")
            Slide("Насыщенность",letterWeight,500,100..900,"",100)
            Toggle("Курсив",slanted,false)
        }
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton({ picker.launch(arrayOf("*/*")) },Modifier.weight(1f),enabled = loading == null) {
            Glyph(R.drawable.ic_folder)
            Spacer(Modifier.width(6.dp))
            Text("TTF / OTF",Modifier.searchAnchor("TTF / OTF"),style = MaterialTheme.typography.labelMedium)
        }
        Button({ failed = null; catalog = true },Modifier.weight(1.2f),enabled = loading == null) {
            Glyph(R.drawable.ic_download)
            Spacer(Modifier.width(6.dp))
            Text("Google Fonts",Modifier.searchAnchor("Google Fonts"),style = MaterialTheme.typography.labelMedium,fontFamily = androidx.compose.ui.text.font.FontFamily.Default)
        }
    }
    if (loading != null) LoadingState()
    SectionTitle("На устройстве")
    Group {
        names.entries.sortedBy { it.key in builtInFonts }.forEach { (id, name) ->
            key(id) {
                val sample = if (id == "googlesansflex") "Aa" else "Яя"
                val active = chosen == id
                val colors = MaterialTheme.colorScheme
                val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                Surface(interactionSource = touch,modifier = Modifier.respond(touch),onClick = { save(target,id) },shape = RoundedCornerShape(18.dp),
                    color = uiColor(if (active) colors.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp,vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(sample, Modifier.width(60.dp),fontFamily = rememberFace(id,500),
                            fontSize = 22.sp,maxLines = 1)
                        Text(name,Modifier.weight(1f),maxLines = 2,overflow = TextOverflow.Ellipsis)
                        RadioButton(active,null)
                    }
                }
            }
        }
    }
    Note("Если в шрифте нет русских букв, Android подставит системные. Насыщенность зависит от файла шрифта.")
    OutlinedButton({ change {
        if (tab == 2) { remove(interfaceFace); remove(interfaceSize) } else {
        remove(mainFace)
        remove(smallFace)
        remove(letterWeight)
        remove(keyFont)
        remove(hintSize)
        remove(slanted)
        }
    } },Modifier.fillMaxWidth()) { Text("Вернуть системный шрифт") }

    if (catalog) {
        val available by rememberLoaded<List<CatalogFace>?>(null) {
            withContext(Dispatchers.IO) { FontLibrary.families(ctx) }
        }
        FontCatalog(available,names,loading,failed,
            close = { catalog = false },
            openSite = { family ->
                val url = "https://fonts.google.com/specimen/" + Uri.encode(family).replace("%20","+")
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url))) }
                    .onFailure { message("Не найден браузер") }
            },
            select = { face ->
                val local = names.entries.firstOrNull { it.value.equals(face.name,true) }
                if (local != null) {
                    save(target,local.key)
                    catalog = false
                } else importFont(family = face)
            })
    }
}

@Composable
private fun FontCatalog(families: List<CatalogFace>?, names: Map<String,String>, loading: String?,
                        failed: String?, close: () -> Unit, openSite: (String) -> Unit,
                        select: (CatalogFace) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    var russian by rememberSaveable { mutableStateOf(true) }
    val matches = remember(search,russian,families) {
        val query = search.trim()
        families.orEmpty().filter { (!russian || it.russian) && it.name.contains(query,true) }
    }
    Dialog(onDismissRequest = close,properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(.94f).fillMaxHeight(.92f),shape = RoundedCornerShape(28.dp)) {
            Column(Modifier.padding(16.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Google Fonts",Modifier.weight(1f),style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold)
                    IconButton(close) { Glyph(R.drawable.ic_close,"Закрыть") }
                }
                OutlinedTextField(search,{ search = it },Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("Название шрифта") },shape = RoundedCornerShape(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(russian,{ russian = !russian },{ Text("Кириллица") })
                    Spacer(Modifier.weight(1f))
                    Text("${matches.size} шрифтов",style = MaterialTheme.typography.labelMedium)
                }
                if (failed != null) {
                    Note("Сервисы Google Play не загрузили $failed. Можно скачать файл в браузере и выбрать «TTF / OTF».")
                    TextButton({ openSite(failed) }) { Text("Открыть в браузере") }
                } else if (loading != null) {
                    Text("Загружаю $loading…")
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else Note("Загрузка через сервисы Google Play. Сохранённые шрифты работают без интернета.")
                if (families == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if (matches.isEmpty()) Note("Ничего не найдено. Измените запрос или фильтр.")
                LazyColumn(Modifier.weight(1f)) {
                    items(matches,key = { it.name }) { item ->
                        val id = names.entries.firstOrNull { it.value == item.name }?.key
                        Surface(onClick = { select(item) },enabled = loading == null) {
                            Row(Modifier.fillMaxWidth().padding(vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(item.name,Modifier.weight(1f),
                                    fontFamily = if (id == null) null else rememberFace(id,500))
                                if (id == null) Glyph(R.drawable.ic_download,"Скачать")
                                else Text("Выбрать",color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}
