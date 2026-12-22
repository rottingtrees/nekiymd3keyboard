package dev.neki

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.provider.MediaStore.Images.Media
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first

internal val photoPermissions = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

internal fun Context.canReadScreenshots() =
    checkSelfPermission(photoPermissions.first()) == PackageManager.PERMISSION_GRANTED

// 1.18 used a persisted directory grant. Never convert it into consent to read the gallery.
internal suspend fun Context.releaseLegacyFolder() {
    val key = stringPreferencesKey("shotFolder")
    val uri = store.data.first()[key] ?: return
    runCatching { contentResolver.releasePersistableUriPermission(Uri.parse(uri),Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    store.edit { it.remove(key); it.remove(longPreferencesKey("shotSince")) }
}

internal fun isScreenshot(name: String,album: String): Boolean {
    fun normalized(value: String) = value.lowercase().filter(Char::isLetter)
    val prefix = normalized(name)
    val bucket = normalized(album)
    return listOf("screenshot","скриншот","снимокэкрана","снимкиэкрана","截屏","截图").any {
        prefix.startsWith(it) || bucket == it || bucket == it+"s"
    }
}

internal class ScreenshotWatcher(private val ctx: Context,private val scope: CoroutineScope,
                                 private val received: (Clip,Long) -> Unit) {
    private val media = Media.EXTERNAL_CONTENT_URI
    private var job: Job? = null
    private var since = 0L
    @Volatile private var changes: Channel<Unit>? = null
    private val observer = object : ContentObserver(null) {
        override fun onChange(selfChange: Boolean) { changes?.trySend(Unit) }
    }

    fun update(start: Long?) {
        if (start == null || !ctx.canReadScreenshots()) {
            stop()
            return
        }
        if (start != since || job?.isActive != true) {
            stop()
            since = start
            val events = Channel<Unit>(Channel.CONFLATED)
            changes = events
            try {
                ctx.contentResolver.registerContentObserver(media,true,observer)
            } catch (_: SecurityException) {
                changes = null
                return
            }
            job = scope.launch {
                for (event in events) {
                    // MediaStore can notify once on creation and again after publication.
                    for (wait in listOf(80L,450L,1200L)) {
                        if (wait == 80L) delay(wait)
                        else if (withTimeoutOrNull(wait) { events.receive() } != null) delay(60)
                        try {
                            val result = withContext(Dispatchers.IO) { scan(start) }
                            if (result != null) {
                                received(result.first,result.second)
                                break
                            }
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            if (e is SecurityException) return@launch
                        }
                    }
                }
            }
        }
        changes?.trySend(Unit)
    }

    fun stop() {
        if (changes != null) ctx.contentResolver.unregisterContentObserver(observer)
        job?.cancel()
        changes = null
        job = null
    }

    private suspend fun scan(start: Long): Pair<Clip,Long>? {
        if (!ctx.canReadScreenshots()) return null
        val now = System.currentTimeMillis()
        val after = maxOf(start,now-120000)
        val columns = arrayOf(Media._ID,Media.DATE_ADDED,Media.DISPLAY_NAME,Media.BUCKET_DISPLAY_NAME,
            Media.DATE_TAKEN,Media.SIZE)
        val where = "${Media.DATE_ADDED} >= ?" +
            if (Build.VERSION.SDK_INT >= 29) " AND ${Media.IS_PENDING}=0" else ""
        val state = ctx.getSharedPreferences("shot-events",Context.MODE_PRIVATE)
        val seen = state.getStringSet("seen",emptySet()).orEmpty()
            .filterTo(mutableSetOf()) { (it.substringBefore(':').toLongOrNull() ?: 0) >= after/1000 }
        var last: Pair<Clip,Long>? = null
        ctx.contentResolver.query(media,columns,where,arrayOf((after/1000).toString()),
            "${Media.DATE_ADDED} ASC, ${Media._ID} ASC")?.use { cursor ->
            while (cursor.moveToNext()) {
                currentCoroutineContext().ensureActive()
                val id = cursor.getLong(0)
                val added = cursor.getLong(1)
                val key = "$added:$id"
                if (key in seen || cursor.getLong(5) <= 0 || added > now/1000) continue
                if (!isScreenshot(cursor.getString(2).orEmpty(),cursor.getString(3).orEmpty())) continue
                val taken = cursor.getLong(4)
                if (taken > 0 && taken < after) continue
                val time = if (taken in after..now) taken else added*1000
                if (time < start || ctx.store.data.first()[screenshotsSince] != start) continue
                val clip = ctx.keepImage(ContentUris.withAppendedId(media,id),true) ?: continue
                seen.add(key)
                state.edit().putStringSet("seen",seen.toSet()).apply()
                last = clip to time
            }
        }
        return last
    }
}
