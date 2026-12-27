package dev.neki

import android.app.Application
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.DateFormat
import java.util.Date

class NekiApp : Application() {
    internal val journal by lazy { CrashJournal(File(noBackupFilesDir, "diagnostics")) }

    override fun onCreate() {
        super.onCreate()
        CoroutineScope(Dispatchers.IO).launch {
            releaseLegacyFolder()
            store.data.map { (it[clipExpiry] ?: 0) > 0 }
                .distinctUntilChanged().collect { scheduleClips(it) }
        }
        val previous = Thread.getDefaultUncaughtExceptionHandler() ?: return
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                journal.record(error, BuildConfig.VERSION_NAME, Build.VERSION.SDK_INT, BuildConfig.DEBUG)
            } catch (_: Throwable) {
                // A logging failure must never prevent Android's crash handling.
            } finally {
                previous.uncaughtException(thread, error)
            }
        }
        CoroutineScope(Dispatchers.IO).launch { runCatching { journal.prune() } }
    }
}

@Composable
fun Editor.DiagnosticsPage() {
    val journal = (ctx.applicationContext as NekiApp).journal
    var reports by remember { mutableStateOf(listOf<JSONObject>()) }
    var active by remember { mutableStateOf<Boolean?>(null) }
    var preview by remember { mutableStateOf<JSONObject?>(null) }
    var clearing by remember { mutableStateOf(false) }
    // Save only IDs across rotation, never put the full report into the activity state.
    var pending by rememberSaveable { mutableStateOf(listOf<String>()) }
    suspend fun refresh() {
        reports = withContext(Dispatchers.IO) { journal.read() }
        active = journal.enabled
    }
    LaunchedEffect(journal) { refresh() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val ids = pending
        pending = emptyList()
        if (uri != null) scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val selected = journal.read().filter { it.getString("id") in ids }
                    check(selected.isNotEmpty() && selected.size == ids.size)
                    val json = JSONObject().put("format", "neki-1").put("reports", JSONArray(selected))
                    checkNotNull(ctx.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use {
                        it.write(json.toString(2))
                    }
                }
            }
            message(if (result.isSuccess) "Отчёт сохранён" else "Не удалось сохранить. Обновите список и повторите.")
        }
    }
    fun export(items: List<JSONObject>) {
        pending = items.map { it.getString("id") }
        picker.launch("neki-${System.currentTimeMillis()}.json")
    }
    Group {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Записывать сбои", Modifier.weight(1f).searchAnchor("Записывать сбои"))
            Switch(checked = active == true, enabled = active != null, onCheckedChange = { value ->
                scope.launch {
                    if (withContext(Dispatchers.IO) { runCatching { journal.enable(value) }.isSuccess }) {
                        active = value
                    } else message("Не удалось изменить настройку")
                }
            })
        }
        Note("До 50 последних сбоев за 30 дней. Отключение останавливает запись и сохраняет старые отчёты.")
        Note("Только тип ошибки, стек вызовов, время, версии Neki и Android и технический ID. Ввод и буфер обмена не записываются.")
    }
    SectionTitle("Журнал · ${reports.size}")
    if (reports.isEmpty()) Note("Сбоев пока нет.") else {
        Note("Откройте запись для просмотра. Для переноса на компьютер сохраните JSON в локальную папку. Облачный диск может синхронизировать файл.")
        Button({ export(reports) }, Modifier.fillMaxWidth()) { Text("Экспортировать всё") }
        OutlinedButton({ clearing = true }, Modifier.fillMaxWidth()) { Text("Очистить журнал") }
        reports.forEach { report ->
            OutlinedCard(onClick = { preview = report }, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(report.getString("type").substringAfterLast('.'))
                    Note(DateFormat.getDateTimeInstance().format(Date(report.getLong("time"))))
                }
            }
        }
    }
    preview?.let { report ->
        AlertDialog(onDismissRequest = { preview = null }, title = { Text("Отчёт о сбое") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                SelectionContainer { Text(report.toString(2), style = MaterialTheme.typography.bodySmall) }
            } },
            confirmButton = { TextButton({ preview = null; export(listOf(report)) }) { Text("Экспортировать") } },
            dismissButton = { TextButton({ preview = null }) { Text("Закрыть") } })
    }
    if (clearing) AlertDialog(onDismissRequest = { clearing = false },
        title = { Text("Очистить журнал?") },
        text = { Text("Все локальные записи будут удалены. Экспортированные файлы сохранятся.") },
        confirmButton = { TextButton({
            clearing = false
            scope.launch {
                if (withContext(Dispatchers.IO) { runCatching { journal.clear() }.isFailure })
                    message("Не все записи удалось удалить")
                refresh()
            }
        }) { Text("Удалить") } },
        dismissButton = { TextButton({ clearing = false }) { Text("Отмена") } })
}
