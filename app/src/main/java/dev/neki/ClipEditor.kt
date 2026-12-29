package dev.neki

import android.content.Intent
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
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
                                    if (value != null && withContext(Dispatchers.Default) { clipboardCode(value) != null }) {
                                        busy = false
                                        android.widget.Toast.makeText(this@ClipEditor,"Похоже на код подтверждения. Запись не сохранена",android.widget.Toast.LENGTH_SHORT).show()
                                        return@launch
                                    }
                                    if (!dao.replace(id,value,name)) {
                                        android.widget.Toast.makeText(this@ClipEditor,"Запись удалена",android.widget.Toast.LENGTH_SHORT).show()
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
    var allowed by remember { mutableStateOf(ctx.canReadScreenshots()) }
    DisposableEffect(ctx) {
        val lifecycle = (ctx as ComponentActivity).lifecycle
        val observer = androidx.lifecycle.LifecycleEventObserver { _,event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) allowed = ctx.canReadScreenshots()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    fun enableShots(enabled: Boolean) = change {
        if (enabled) this[screenshotsSince] = System.currentTimeMillis() else remove(screenshotsSince)
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        allowed = ctx.canReadScreenshots()
        enableShots(allowed)
        if (!allowed) message("Для автоматического показа нужен полный доступ к фото. Его можно выдать в настройках Android.")
    }
    Group {
        Row(Modifier.fillMaxWidth(),verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(flags[7],Modifier.weight(1f).searchAnchor(flags[7]))
            Switch(p.enabled(7),{ enabled ->
                change {
                    this[booleanPreferencesKey(flags[7])] = enabled
                    if (this[screenshotsSince] != null) this[screenshotsSince] = System.currentTimeMillis()
                }
            })
        }
        if (p.enabled(7)) {
            Toggle(10)
            Note("Раскройте запись кнопкой ▼, чтобы вставить отдельно ссылку, почту или телефон без пробелов. Текст с переносами можно вставить в одну строку.")
            Note("Коды подтверждения и отдельные числа из 4–8 цифр не сохраняются в истории. Если включена подсказка вставки, нажмите «Вставить код», чтобы ввести только цифры.")
            if (p.enabled(10)) Slide("Мини-превью",clipPreviewSeconds,1,1..15,"с")
            Toggle("Сохранять скопированные фото",clipImages,false)
            val enabled = allowed && p[screenshotsSince] != null
            Row(Modifier.fillMaxWidth().searchAnchor("Снимки экрана в клавиатуре").heightIn(min = 48.dp).toggleable(enabled,role = Role.Switch) {
                if (it && !ctx.canReadScreenshots()) request.launch(photoPermissions)
                else enableShots(it)
            },verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("Снимки экрана в клавиатуре",Modifier.weight(1f))
                Switch(enabled,onCheckedChange = null)
            }
            Note("Новые скриншоты, включая личные, сохраняются в буфере. Для поиска снимков Android требует доступ ко всем фото. Чтобы видеть их над клавишами, включите «Предлагать вставку».")
            if (!allowed) TextButton({
                ctx.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:${ctx.packageName}")))
            }) { Text("Разрешения Android") }
        }
        Text("Автоочистка истории",Modifier.searchAnchor("Автоочистка истории"))
        Options(listOf("Выкл.","Час","День","Неделя","30 дней"),p[clipExpiry] ?: 0) { save(clipExpiry,it) }
        Note("Избранное и закреплённое остаются. Системная метка конфиденциальности запрещает сохранение копии.")
    }
}
