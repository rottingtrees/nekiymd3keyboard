package dev.neki

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.documentfile.provider.DocumentFile
import androidx.work.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit
import java.util.Date

private const val JOB = "neki-daily"
private const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

class BackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx,params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        val config = ctx.getSharedPreferences(JOB,Context.MODE_PRIVATE)
        val uri = config.getString("folder",null) ?: return@withContext Result.success()
        try {
            val dir = requireNotNull(DocumentFile.fromTreeUri(ctx,Uri.parse(uri)))
            val parts = requireNotNull(config.getStringSet("parts",Backup.parts))
            val root = Backup.manifest(ctx,parts)
            val digest = java.security.MessageDigest.getInstance("SHA-256")
                .digest(root.toString().toByteArray()).joinToString("") { "%02x".format(it) }
            val previous = config.getString("last",null)
            if (digest != config.getString("digest",null) || previous == null ||
                DocumentFile.fromSingleUri(ctx,Uri.parse(previous))?.exists() != true) {
                val name = "Neki-${System.currentTimeMillis()}.neki"
                val file = requireNotNull(dir.createFile("application/octet-stream",name))
                Backup.write(ctx,file.uri,root)
                config.edit().putString("last",file.uri.toString()).putString("digest",digest)
                    .putString("status","Сохранено · "+Date().toLocaleString()).apply()
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            config.edit().putString("status","Не удалось создать копию. Проверьте доступ к папке.").apply()
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }
}

@Composable
fun Editor.AutoBackup(parts: Set<String>) {
    val config = remember { ctx.getSharedPreferences(JOB,Context.MODE_PRIVATE) }
    var folder by remember { mutableStateOf(config.getString("folder",null)) }
    var status by remember { mutableStateOf(config.getString("status","")) }
    DisposableEffect(config) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { pref,_ ->
            status = pref.getString("status","")
        }
        config.registerOnSharedPreferenceChangeListener(listener)
        onDispose { config.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    fun revoke(old: String?) {
        if (old != null) runCatching { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(old),ACCESS) }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) try {
            ctx.contentResolver.takePersistableUriPermission(uri,ACCESS)
            val old = folder
            folder = uri.toString()
            config.edit().clear().putString("folder",folder).putStringSet("parts",parts)
                .putString("status","Ожидает первого запуска").apply()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(JOB,ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE,
                PeriodicWorkRequestBuilder<BackupWorker>(1,TimeUnit.DAYS).build())
            if (old != folder) revoke(old)
        } catch (_: SecurityException) { message("Для этой папки недоступна запись") }
    }
    SectionTitle("Автокопия")
    Group {
        Note("Android проверит изменения примерно раз в сутки. Новые файлы создаются при изменениях. Старые остаются в папке.")
        if (folder != null) {
            Text(Uri.decode(Uri.parse(folder).lastPathSegment.orEmpty()))
            Text(config.getStringSet("parts",emptySet()).orEmpty().joinToString { Backup.labels.getValue(it) })
            Text(status.orEmpty())
            TextButton({
                WorkManager.getInstance(ctx).cancelUniqueWork(JOB)
                config.edit().clear().apply()
                revoke(folder)
                folder = null
            }) { Text("Отключить автокопию") }
        }
        OutlinedButton({ picker.launch(null) },enabled = parts.isNotEmpty()) {
            Text(if (folder == null) "Выбрать папку и включить" else "Выбрать папку и обновить состав")
        }
    }
}
