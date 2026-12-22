package dev.neki

import android.content.*
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import androidx.compose.foundation.Image
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.datastore.preferences.core.*
import androidx.work.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

internal val clipImages = booleanPreferencesKey("clipImages")
internal val clipPreviewSeconds = intPreferencesKey("clipPreviewSeconds")
internal val clipExpiry = intPreferencesKey("clipExpiry")
internal val shotFolder = stringPreferencesKey("shotFolder")
internal val shotSince = longPreferencesKey("shotSince")
internal val expiryHours = listOf(0,1,24,168,720)

internal fun Context.clipFile(name: String) = File(filesDir,"clipboard/$name")

internal suspend fun Context.removeClips(id: Long = 0,before: Long = Long.MAX_VALUE) =
    withContext(Dispatchers.IO + NonCancellable) {
        ClipStore.history(this@removeClips).removeEntries(id,before).forEach { clipFile(it).delete() }
    }

private val formats = mapOf("image/jpeg" to "jpg","image/png" to "png","image/webp" to "webp",
    "image/gif" to "gif","image/heif" to "heif","image/heic" to "heic","image/avif" to "avif")

internal suspend fun Context.keepImage(uri: Uri,shot: Boolean): Clip? = withContext(Dispatchers.IO) {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority == "$packageName.clips") return@withContext null
    val temp = clipFile(UUID.randomUUID().toString())
    var output = temp
    var saved = false
    try {
        temp.parentFile?.mkdirs()
        contentResolver.openInputStream(uri)?.use { input ->
            temp.outputStream().use { stream ->
                val bytes = ByteArray(32768)
                var total = 0L
                while (true) {
                    ensureActive()
                    val count = input.read(bytes)
                    if (count < 0) break
                    total += count
                    if (total > 48L*1024*1024) return@withContext null
                    stream.write(bytes,0,count)
                }
            }
        } ?: return@withContext null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(temp.path,bounds)
        val extension = formats[bounds.outMimeType] ?: return@withContext null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
        val config = store.data.first()
        if (!config.enabled(7) || (!shot && config[clipImages] != true) ||
            (shot && config[shotFolder] == null)) return@withContext null
        val file = clipFile("${temp.name}.$extension")
        if (!temp.renameTo(file)) return@withContext null
        output = file
        val clip = Clip(image = file.name,screenshot = shot)
        withContext(NonCancellable) {
            val id = ClipStore.history(this@keepImage).insert(clip)
            saved = true
            clip.copy(id = id)
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        null
    } finally {
        if (!saved) output.delete()
    }
}

internal fun Keyboard.insertImage(name: String) {
    val mime = formats.entries.find { it.value == name.substringAfterLast('.') }?.key
    val accepts = currentInputEditorInfo?.contentMimeTypes.orEmpty()
    val ok = mime != null && accepts.any { ClipDescription.compareMimeTypes(mime,it) } && runCatching {
        val file = clipFile(name)
        require(file.isFile)
        val uri = FileProvider.getUriForFile(this,"$packageName.clips",file)
        val info = InputContentInfo(uri,ClipDescription("Neki",arrayOf(mime)),null)
        currentInputConnection?.commitContent(info,InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION,null) == true
    }.getOrDefault(false)
    if (!ok) android.widget.Toast.makeText(this,"Поле не принимает это изображение",android.widget.Toast.LENGTH_SHORT).show()
}

@Composable
internal fun ClipPhoto(name: String,modifier: Modifier,large: Boolean = false) {
    val ctx = LocalContext.current
    key(name,large) {
        val image by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null) {
            value = withContext(Dispatchers.IO) {
                val path = ctx.clipFile(name).path
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path,options)
                val limit = if (large) 1024 else 240
                while (maxOf(options.outWidth,options.outHeight)/options.inSampleSize.coerceAtLeast(1) > limit)
                    options.inSampleSize = options.inSampleSize.coerceAtLeast(1)*2
                options.inJustDecodeBounds = false
                BitmapFactory.decodeFile(path,options)?.asImageBitmap()
            }
        }
        image?.let { Image(it,"Изображение",modifier,contentScale = if (large) ContentScale.Fit else ContentScale.Crop) }
            ?: Text("▧",modifier)
    }
}

private val scanLock = Mutex()
internal suspend fun Context.refreshClips(): Clip? = withContext(Dispatchers.IO) {
    scanLock.withLock {
        val config = store.data.first()
        val hours = expiryHours[config[clipExpiry] ?: 0]
        if (hours > 0) removeClips(before = System.currentTimeMillis()-hours*3600000L)
        if (!config.enabled(7)) return@withLock null
        val folder = config[shotFolder] ?: return@withLock null
        val since = config[shotSince] ?: return@withLock null
        val tree = Uri.parse(folder)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf("document_id","last_modified","mime_type")
        val now = System.currentTimeMillis()
        val pending = mutableListOf<Pair<Long,String>>()
        contentResolver.query(children,columns,null,null,null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val time = cursor.getLong(1)
                if (time > since && time <= now-1200 && cursor.getString(2) in formats)
                    pending.add(time to cursor.getString(0))
            }
        }
        var latest: Clip? = null
        for ((time,items) in pending.groupBy { it.first }.toSortedMap()) {
            ensureActive()
            if (store.data.first()[shotFolder] != folder) break
            for ((_,id) in items) {
                val uri = DocumentsContract.buildDocumentUriUsingTree(tree,id)
                keepImage(uri,true)?.let { latest = it }
            }
            store.edit { if (it[shotFolder] == folder) it[shotSince] = time }
        }
        latest
    }
}

class ClipWorker(ctx: Context,params: WorkerParameters): CoroutineWorker(ctx,params) {
    override suspend fun doWork(): Result = try {
        applicationContext.refreshClips()
        Result.success()
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Result.retry()
    }
}

internal fun Context.scheduleClips(enabled: Boolean) {
    val manager = WorkManager.getInstance(applicationContext)
    if (enabled) manager.enqueueUniquePeriodicWork("clip-maintenance",ExistingPeriodicWorkPolicy.KEEP,
        PeriodicWorkRequestBuilder<ClipWorker>(15,TimeUnit.MINUTES).build())
    else manager.cancelUniqueWork("clip-maintenance")
}
