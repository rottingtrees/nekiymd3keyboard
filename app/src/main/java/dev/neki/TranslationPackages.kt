package dev.neki

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import android.app.DownloadManager
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal const val modelFailure = "ML Kit недоступен. Проверьте сеть, свободное место и службы Google. На китайской прошивке Realme загрузка может быть недоступна."

internal data class PackageState(
    val installed: Set<String> = emptySet(), val busy: String? = null,
    val loading: Boolean = false, val cancelling: Boolean = false, val message: String = ""
)

// Model operations belong to the application, not a composition or an editor.
// This controller never sees text or an InputConnection.
internal class TranslationPackages(private val provider: ModelProvider,private val scope: CoroutineScope) {
    private val updates = MutableStateFlow(PackageState())
    val state = updates.asStateFlow()

    private var transfer: Job? = null
    fun refresh() = start(null,false,true)
    fun download(code: String,wifi: Boolean) = start(code,true,wifi)
    fun remove(code: String) = start(code,false,true)
    fun cancel() {
        val current = updates.value
        if (current.loading && current.busy != null && !current.cancelling) {
            updates.value = current.copy(cancelling = true,message = "Отмена загрузки…")
            transfer?.cancel()
        }
    }

    private fun start(code: String?,loading: Boolean,wifi: Boolean) {
        val old = updates.value
        if (old.busy != null) return
        updates.value = old.copy(busy = code ?: "",loading = loading,message = when {
            code == null -> "Проверяем пакеты…"
            !loading -> "Удаление…"
            wifi -> "Ожидание Wi-Fi или загрузка…"
            else -> "Загрузка…"
        })
        scope.launch {
            try {
                var installed = withContext(Dispatchers.IO) { provider.installed() }
                if (code != null) {
                    if (loading && code !in installed && !updates.value.cancelling) {
                        // Only remove a transfer we started for an absent model. ML Kit 17.0.3
                        // cancels a pending download when that remote model is deleted.
                        try {
                            supervisorScope {
                                val task = async(Dispatchers.IO) { provider.download(code,wifi) }
                                transfer = task
                                try { task.await() } catch (e: CancellationException) {
                                    if (!updates.value.cancelling) throw e
                                } finally { transfer = null }
                            }
                        } finally {
                            if (updates.value.cancelling) withContext(Dispatchers.IO) { provider.delete(code) }
                        }
                    } else if (!loading && code in installed) {
                        withContext(Dispatchers.IO) { provider.delete(code) }
                    }
                    updates.value = updates.value.copy(loading = false,message = "Проверяем пакеты…")
                    installed = withContext(Dispatchers.IO) { provider.installed() }
                }
                updates.value = PackageState(installed,message = when {
                    code == null -> ""
                    updates.value.cancelling -> "Загрузка отменена"
                    loading && code in installed -> "Пакет готов"
                    !loading && code !in installed -> "Пакет удалён"
                    else -> modelFailure
                })
            } catch (e: CancellationException) {
                updates.value = old
                throw e
            } catch (_: Exception) { updates.value = old.copy(message = modelFailure) }
            catch (_: LinkageError) { updates.value = old.copy(message = modelFailure) }
        }
    }
}

internal val packages by lazy {
    modelProvider?.let { TranslationPackages(it,CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)) }
}

// Neki runs one language download at a time. Android scopes this query to
// the calling app. Only read byte counters, never file names or URLs.
private fun DownloadManager.fraction(): Float? {
    val query = DownloadManager.Query().setFilterByStatus(DownloadManager.STATUS_RUNNING)
    return this.query(query)?.use { cursor ->
        if (cursor.count != 1 || !cursor.moveToFirst()) return@use null
        val total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
        val bytes = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
        if (total > 0 && bytes >= 0) (bytes.toFloat()/total).coerceIn(0f,1f) else null
    }
}

@Composable
internal fun PackageManagerPanel(manager: TranslationPackages,available: Set<String>,pair: Direction) {
    val status by manager.state.collectAsState()
    var wifi by remember { mutableStateOf(true) }
    var confirm by remember { mutableStateOf<String?>(null) }
    val required = pair.required()
    val choices = remember(available,required,status.installed) {
        (available - "en").sortedWith(compareBy<String> { it !in required }.thenBy { it !in status.installed }
            .thenBy { languageTitle(it) })
    }
    val ctx = LocalContext.current
    var progress by remember(status.busy) { mutableStateOf<Float?>(null) }
    LaunchedEffect(status.loading,status.cancelling,status.busy) {
        if (status.loading && !status.cancelling) {
            val downloads = ctx.getSystemService(DownloadManager::class.java)
            while (isActive) {
                progress = withContext(Dispatchers.IO) {
                    try { downloads?.fraction() } catch (_: RuntimeException) { null }
                }
                delay(500)
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        if (status.busy != null) {
            val part = progress
            if (part == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else LinearProgressIndicator(progress = { part },modifier = Modifier.fillMaxWidth())
        }
        if (status.message.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(progress?.takeIf { status.loading && !status.cancelling }?.let { "Загрузка · ${(it*100).toInt()}%" } ?: status.message,Modifier.weight(1f),style = MaterialTheme.typography.labelSmall)
            if (status.loading && !status.cancelling) PanelChip("Отмена",click = manager::cancel)
        }
        LazyColumn(Modifier.weight(1f)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("≈30 МБ за язык · Wi-Fi",Modifier.weight(1f),style = MaterialTheme.typography.labelMedium)
                    Switch(wifi,{ wifi = it },enabled = status.busy == null)
                }
                Text("Английский встроен. Скачано: ${status.installed.size}",style = MaterialTheme.typography.bodySmall)
                if (status.installed.isNotEmpty()) Text(status.installed.sorted().joinToString(transform = ::languageTitle),
                    style = MaterialTheme.typography.labelMedium)
                if (!wifi) Text("Разрешена мобильная сеть",style = MaterialTheme.typography.labelMedium)
            }
            items(choices,key = { it }) { code ->
                val ready = code in status.installed
                Row(Modifier.fillMaxWidth().heightIn(min = 39.dp),verticalAlignment = Alignment.CenterVertically) {
                    Text(languageTitle(code),Modifier.weight(1f),style = MaterialTheme.typography.bodyMedium)
                    when {
                        status.busy == code -> Text("…")
                        status.busy != null -> if (ready) Text("✓")
                        confirm == code -> {
                            PanelChip("Удалить пакет") { confirm = null; manager.remove(code) }
                            PanelChip("Нет") { confirm = null }
                        }
                        ready -> PanelChip("✓ Удалить",description = "Удалить $code") { confirm = code }
                        else -> PanelChip("Скачать",description = "Скачать $code",active = code in required) {
                            confirm = null
                            manager.download(code,wifi)
                        }
                    }
                }
            }
        }
    }
}
