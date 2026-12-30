package dev.neki

import android.content.*
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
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
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

internal val clipImages = booleanPreferencesKey("clipImages")
internal val clipPreviewSeconds = intPreferencesKey("clipPreviewSeconds")
internal val clipExpiry = intPreferencesKey("clipExpiry")
internal val screenshotsSince = longPreferencesKey("screenshotsSince")
internal val expiryHours = listOf(0,1,24,168,720)

internal fun Context.clipFile(name: String) = File(filesDir,"clipboard/$name")

internal suspend fun Context.removeClips(id: Long = 0,before: Long = Long.MAX_VALUE) =
    withContext(Dispatchers.IO + NonCancellable) {
        ClipStore.history(this@removeClips).removeEntries(id,before).forEach { clipFile(it).delete() }
    }

private val formats = mapOf("image/jpeg" to "jpg","image/png" to "png","image/webp" to "webp",
    "image/gif" to "gif","image/heif" to "heif","image/heic" to "heic","image/avif" to "avif")

internal suspend fun Context.keepImage(uri: Uri,shot: Boolean,advertised: Boolean = true,allowed: () -> Boolean = { true }): Clip? = withContext(Dispatchers.IO) {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority == "$packageName.clips") return@withContext null
    val temp = clipFile(UUID.randomUUID().toString())
    var output = temp
    var saved = false
    try {
        if (!advertised && contentResolver.getType(uri)?.startsWith("image/",true) != true &&
            contentResolver.getStreamTypes(uri,"image/*").isNullOrEmpty()) return@withContext null
        temp.parentFile?.mkdirs()
        (try { contentResolver.openInputStream(uri) } catch (_: java.io.FileNotFoundException) {
            contentResolver.openTypedAssetFileDescriptor(uri,"image/*",null)?.createInputStream()
        })?.use { input ->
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
        if (!withContext(Dispatchers.Main.immediate) { allowed() } || !config.enabled(7) || (!shot && config[clipImages] != true) ||
            (shot && (config[screenshotsSince] == null || !canReadScreenshots()))) return@withContext null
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
internal fun ClipPhoto(name: String,modifier: Modifier,large: Boolean = false,fit: Boolean = large,natural: Boolean = false) {
    val ctx = LocalContext.current
    key(name,large) {
        val image by rememberLoaded<androidx.compose.ui.graphics.ImageBitmap?>(null) {
            withContext(Dispatchers.IO) {
                val path = ctx.clipFile(name).path
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path,options)
                val limit = if (large) 2048 else 860
                while (maxOf(options.outWidth,options.outHeight)/options.inSampleSize.coerceAtLeast(1) > limit*3/2)
                    options.inSampleSize = options.inSampleSize.coerceAtLeast(1)*2
                options.inJustDecodeBounds = false
                BitmapFactory.decodeFile(path,options)?.asImageBitmap()
            }
        }
        image?.let {
            val size = if (natural) modifier.layout { child,limits ->
                val h = (limits.maxWidth.toFloat()*it.height/it.width).toInt().coerceIn(limits.minHeight,limits.maxHeight)
                val photo = child.measure(Constraints.fixed(limits.maxWidth,h))
                layout(photo.width,photo.height) { photo.place(0,0) }
            } else modifier
            Image(it,"Изображение",size,alignment = androidx.compose.ui.Alignment.TopCenter,contentScale = if (fit) ContentScale.Fit else ContentScale.Crop) }
            ?: Text("▧",modifier)
    }
}

internal suspend fun Context.expireClips() {
    val hours = expiryHours[store.data.first()[clipExpiry] ?: 0]
    if (hours > 0) removeClips(before = System.currentTimeMillis()-hours*3600000L)
}

class ClipWorker(ctx: Context,params: WorkerParameters): CoroutineWorker(ctx,params) {
    override suspend fun doWork(): Result = try {
        applicationContext.expireClips()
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
