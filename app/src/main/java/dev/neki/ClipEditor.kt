package dev.neki

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.*

class ClipEditor : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val id = intent.getLongExtra("id",-1)
        val dao = ClipStore.history(this)
        setContent {
            val config by store.data.collectAsState(emptyPreferences())
            NekiTheme(config) {
                var entry by remember { mutableStateOf<Clip?>(null) }
                var text by remember { mutableStateOf("") }
                var folder by remember { mutableStateOf("") }
                var busy by remember { mutableStateOf(false) }
                val all by remember { dao.observe() }.collectAsState(emptyList())
                val scope = rememberCoroutineScope()
                LaunchedEffect(id) {
                    val item = dao.read(id)
                    if (item == null) { finish(); return@LaunchedEffect }
                    text = withContext(Dispatchers.Default) { item.content() }
                    folder = item.clip.folder
                    entry = item.clip
                }
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().imePadding().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val clip = entry
                        if (clip == null) { LinearProgressIndicator(); return@Column }
                        val writing = clip.image.isEmpty()
                        Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
                            TextButton({ finish() },enabled = !busy) { Text("Отмена") }
                            Button({
                                busy = true
                                val value = if (writing) text else null
                                val name = folder.trim()
                                scope.launch {
                                    if (!dao.replace(id,value,name)) {
                                        android.widget.Toast.makeText(this@ClipEditor,"Запись удалена",0).show()
                                    }
                                    finish()
                                }
                            },enabled = !busy && (!writing || text.isNotEmpty())) { Text("Сохранить") }
                        }
                        OutlinedTextField(folder,{ folder = it.take(32) },Modifier.fillMaxWidth(),
                            singleLine = true,label = { Text("Папка · пусто для удаления из папки") })
                        val names = all.map { it.clip.folder }.filter { it.isNotBlank() }.distinct()
                        if (names.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(names) { name -> FilterChip(folder == name,{ folder = if (folder == name) "" else name },{ Text(name) }) }
                        }
                        if (writing) OutlinedTextField(text,{ text = it },Modifier.fillMaxWidth().weight(1f),
                            label = { Text("Текст записи") })
                        else ClipPhoto(clip.image,Modifier.fillMaxWidth().weight(1f),true)
                    }
                }
            }
        }
    }
}

@Composable
internal fun Editor.ClipboardSettings() {
    val tree = p[shotFolder]
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                ctx.contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)
                change {
                    this[shotFolder] = uri.toString()
                    this[shotSince] = System.currentTimeMillis()
                }
                if (tree != null && tree != uri.toString()) runCatching {
                    ctx.contentResolver.releasePersistableUriPermission(Uri.parse(tree),Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            } catch (_: SecurityException) { message("Не удалось получить доступ к папке") }
        }
    }
    Group {
        Row(Modifier.fillMaxWidth(),verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(flags[7],Modifier.weight(1f))
            Switch(p.enabled(7),{ enabled ->
                change {
                    this[booleanPreferencesKey(flags[7])] = enabled
                    if (tree != null) this[shotSince] = System.currentTimeMillis()
                }
            })
        }
        if (p.enabled(7)) {
            Toggle(10)
            if (p.enabled(10)) Slide("Мини-превью",clipPreviewSeconds,1,1..15,"с")
            Toggle("Сохранять скопированные фото",clipImages,false)
            Note("Снимки экрана · выберите только папку Screenshots. Все новые изображения в ней будут скопированы в историю, включая личные.")
            TextButton({ picker.launch(null) }) { Text(if (tree == null) "Выбрать папку скриншотов" else "Сменить папку") }
            if (tree != null) {
                Text(Uri.parse(tree).lastPathSegment.orEmpty())
                TextButton({
                    change { remove(shotFolder); remove(shotSince) }
                    runCatching { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(tree),Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                }) { Text("Отключить импорт") }
            }
        }
        Text("Автоочистка истории")
        Options(listOf("Выкл.","Час","День","Неделя","30 дней"),p[clipExpiry] ?: 0) { save(clipExpiry,it) }
        Note("Избранное и закреплённое остаются. Системная метка конфиденциальности запрещает сохранение копии.")
    }
}
