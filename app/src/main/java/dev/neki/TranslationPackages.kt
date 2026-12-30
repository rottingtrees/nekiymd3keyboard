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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal const val modelFailure = "ML Kit недоступен. Проверьте сеть, свободное место и службы Google. На китайской прошивке Realme загрузка может быть недоступна."

internal data class PackageState(
    val installed: Set<String> = emptySet(), val busy: String? = null,
    val loading: Boolean = false, val cancelling: Boolean = false, val message: String = "",
    val progress: ModelProgress? = null, val retry: String? = null, val wifiOnly: Boolean? = null
)

private class ModelTimeout : Exception()

// No editor, activity, API key or source text is retained by the controller.
internal class TranslationPackages(private val provider: ModelProvider,private val scope: CoroutineScope,
                                   private val stallMs: Long = 120_000L) {
    private val updates = MutableStateFlow(PackageState())
    val state = updates.asStateFlow()
    private var transfer: Job? = null
    fun refresh() = start(null,false,true)
    fun download(code: String,wifi: Boolean,probe: (() -> ModelProgress)? = null) = start(code,true,wifi,probe)
    fun remove(code: String) = start(code,false,true)
    fun cancel() {
        val current = updates.value
        if (current.loading && current.busy != null && !current.cancelling) {
            updates.value = current.copy(cancelling = true,message = "Отмена загрузки…")
            transfer?.cancel()
        }
    }

    private suspend fun <T> bounded(block: suspend () -> T): T =
        withTimeoutOrNull(20_000L) { withContext(Dispatchers.IO) { block() } } ?: throw ModelTimeout()

    private suspend fun fetch(code: String,wifi: Boolean,probe: (() -> ModelProgress)?) = supervisorScope {
        val task = async(Dispatchers.IO) { provider.download(code,wifi) }
        transfer = task
        try {
            var last = 0L
            while (true) {
                // Reset the watchdog only on new bytes, not on a repeated status.
                val advanced = withTimeoutOrNull(stallMs) {
                    while (true) {
                        if (withTimeoutOrNull(1000L) { task.await(); true } == true) break
                        val current = withContext(Dispatchers.IO) { probe?.invoke() }
                        updates.value = updates.value.copy(progress = current)
                        if (current != null && current.bytes > last) {
                            last = current.bytes
                            break
                        }
                    }
                    true
                }
                if (advanced == null) throw ModelTimeout()
                if (task.isCompleted) {
                    task.await()
                    break
                }
            }
        } catch (e: CancellationException) {
            if (!updates.value.cancelling) throw e
        } finally {
            transfer = null
            // ML Kit reuses pending DownloadManager requests, including their
            // original Wi-Fi restriction. Remove only our unfinished transfer.
            if (!task.isCompleted || updates.value.cancelling) {
                task.cancelAndJoin()
                updates.value = updates.value.copy(loading = false,message = "Остановка загрузки…")
                if (code !in bounded { provider.installed() }) bounded { provider.delete(code) }
            }
        }
    }

    private fun start(code: String?,loading: Boolean,wifi: Boolean,probe: (() -> ModelProgress)? = null) {
        val old = updates.value
        if (old.busy != null) return
        updates.value = PackageState(old.installed,code ?: "",loading,wifiOnly = wifi.takeIf { loading },message = when {
            code == null -> "Проверяем пакеты…"
            !loading -> "Удаление…"
            else -> "Запрос в ML Kit…"
        })
        scope.launch {
            fun failed(error: Throwable) {
                val number = provider.errorCode(error)
                val detail = when {
                    error is ModelTimeout && loading -> "Нет прогресса. Проверьте сеть и лимит размера файлов в «Загрузках» Android."
                    error is ModelTimeout -> "ML Kit не ответил вовремя. Повторите попытку."
                    else -> modelFailure
                }
                updates.value = PackageState(old.installed,message = detail +
                    (number?.let { " MlKitException.errorCode=$it" } ?: ""),
                    progress = updates.value.progress,retry = code.takeIf { loading },wifiOnly = wifi.takeIf { loading })
            }
            try {
                var installed = bounded { provider.installed() }
                if (code != null) {
                    if (loading && code !in installed && !updates.value.cancelling) {
                        fetch(code,wifi,probe)
                    } else if (!loading && code in installed) {
                        bounded { provider.delete(code) }
                    }
                    updates.value = updates.value.copy(loading = false,message = "Проверяем пакеты…")
                    installed = bounded { provider.installed() }
                }
                if (code == null && old.retry != null && old.retry !in installed) {
                    updates.value = old.copy(installed = installed)
                } else updates.value = PackageState(installed,message = when {
                    code == null -> ""
                    updates.value.cancelling -> "Загрузка отменена"
                    loading && code in installed -> "Пакет готов"
                    !loading && code !in installed -> "Пакет удалён"
                    else -> modelFailure
                },retry = code?.takeIf { loading && it !in installed && !updates.value.cancelling })
            } catch (e: CancellationException) {
                updates.value = old
                throw e
            } catch (e: Exception) { failed(e) }
            catch (e: LinkageError) { failed(e) }
        }
    }
}

internal val packages by lazy {
    modelProvider?.let { TranslationPackages(it,CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)) }
}

@Composable
internal fun Editor.ModelSettings() {
    val manager = packages ?: return
    var open by remember { mutableStateOf(false) }
    SectionTitle("Google ML Kit")
    TextButton({ open = true }) { Text("Языковые пакеты") }
    if (open) {
        LaunchedEffect(manager) { manager.refresh() }
        AlertDialog(onDismissRequest = { open = false },
            title = { Text("Пакеты ML Kit") },
            text = {
                CompositionLocalProvider(LocalKeyColors provides keyboardColors(p,MaterialTheme.colorScheme)) {
                    PackageManagerPanel(manager,modelProvider?.languages.orEmpty(),Direction("ru","en"))
                }
            },
            confirmButton = { TextButton({ open = false }) { Text("Закрыть") } })
    }
}

@Composable
internal fun PackageManagerPanel(manager: TranslationPackages,available: Set<String>,pair: Direction) {
    val status by manager.state.collectAsState()
    var wifi by remember { mutableStateOf(status.wifiOnly ?: true) }
    var confirm by remember { mutableStateOf<String?>(null) }
    val required = pair.required()
    val choices = remember(available,required,status.installed) {
        (available - "en").sortedWith(compareBy<String> { it !in required }.thenBy { it !in status.installed }
            .thenBy { languageTitle(it) })
    }
    val app = LocalContext.current.applicationContext
    var network by remember { mutableStateOf("") }
    LaunchedEffect(app) {
        while (isActive) {
            network = withContext(Dispatchers.IO) { app.modelNetwork() }
            delay(2500)
        }
    }
    fun download(code: String) {
        confirm = null
        manager.download(code,wifi) { app.modelProgress() }
    }
    val progress = status.progress?.fraction
    Column(Modifier.fillMaxSize()) {
        if (status.busy != null) {
            val part = progress
            if (part == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else LinearProgressIndicator(progress = { part },modifier = Modifier.fillMaxWidth())
        }
        if (status.loading || status.retry != null) Row(verticalAlignment = Alignment.CenterVertically) {
            val stage = if (status.loading && !status.cancelling) status.progress?.stage else null
            Text((stage ?: status.message) + (progress?.takeIf { stage != null }?.let { " · ${(it*100).toInt()}%" } ?: ""),
                Modifier.weight(1f).heightIn(max = 58.dp).verticalScroll(rememberScrollState()),style = MaterialTheme.typography.labelSmall)
            if (status.loading && !status.cancelling) PanelChip("Отмена",click = manager::cancel)
            status.retry?.let { code -> PanelChip("Повторить · $code") { download(code) } }
        }
        LazyColumn(Modifier.weight(1f)) {
            item {
                if (!status.loading && status.retry == null && status.message.isNotEmpty())
                    Text(status.message,style = MaterialTheme.typography.labelSmall)
                if (status.retry != null) status.progress?.let {
                    Text("Последний этап: ${it.stage}",style = MaterialTheme.typography.labelSmall)
                }
                Text(network,style = MaterialTheme.typography.labelSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("≈30 МБ · Только Wi-Fi",Modifier.weight(1f),style = MaterialTheme.typography.labelMedium)
                    Switch(if (status.loading) status.wifiOnly ?: wifi else wifi,{ wifi = it },
                        Modifier.semantics { contentDescription = "Только Wi-Fi" },enabled = status.busy == null)
                }
                if ((if (status.loading) status.wifiOnly else wifi) == false)
                    Text("Neki разрешает мобильную сеть. Ограничения Android сохраняются.",style = MaterialTheme.typography.labelSmall)
                Text("Английский встроен. Скачано: ${status.installed.size}",style = MaterialTheme.typography.bodySmall)
                if (status.installed.isNotEmpty()) Text(status.installed.sorted().joinToString(transform = ::languageTitle),
                    style = MaterialTheme.typography.labelMedium)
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
                            download(code)
                        }
                    }
                }
            }
        }
    }
}
