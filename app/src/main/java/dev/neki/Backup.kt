package dev.neki

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.security.MessageDigest
import java.util.zip.*

internal object Backup {
    private const val MB = 1024 * 1024
    private val integers = mapOf(
        holdTime to 200..800, deleteSpeed to 50..175, strength to 1..100, touchOffset to -2..2,
        powerMode to 0..2, cursorStep to 7..28, glideThreshold to 50..110, traceWidth to 2..12,
        traceColor to Int.MIN_VALUE..Int.MAX_VALUE
    )
    private val switches = flags.map { booleanPreferencesKey(it) } +
        listOf(glideEnabled,traceVisible,spaceSwitch,spaceCursor,wordErase)

    fun encode(p: Preferences): JSONObject {
        val config = JSONObject()
        integers.keys.forEach { k -> p[k]?.let { config.put(k.name,it) } }
        switches.forEach { k -> p[k]?.let { config.put(k.name,it) } }
        p[toolbarOrder]?.let { config.put(toolbarOrder.name,it) }
        return JSONObject().put("format","neki-backup-1").put("theme",ThemeFiles.encode(p))
            .put("settings",config).put("dictionary",JSONArray(p[personalWords].orEmpty().sorted()))
    }

    fun decode(root: JSONObject): MutablePreferences {
        require(root.getString("format") == "neki-backup-1")
        val result = ThemeFiles.decode(root.getJSONObject("theme")).toMutablePreferences()
        val config = root.getJSONObject("settings")
        integers.forEach { (key,range) ->
            if (config.has(key.name)) {
                val value = config.get(key.name)
                require(value is Int && value in range)
                result[key] = value
            }
        }
        switches.forEach { key ->
            if (config.has(key.name)) result[key] = config.get(key.name) as Boolean
        }
        if (config.has(toolbarOrder.name)) {
            val order = config.getString(toolbarOrder.name)
            require(order == toolSequence(order).joinToString(",") { it.name })
            result[toolbarOrder] = order
        }
        val words = root.getJSONArray("dictionary")
        result[personalWords] = buildSet {
            for (i in 0 until words.length()) {
                val word = words.get(i) as String
                require(word.length in 1..64 && word.all(Char::isLetter))
                add(word)
            }
        }
        return result
    }

    private fun assets(root: JSONObject): Set<String> = buildSet {
        fun collect(p: Preferences) {
            p[picture]?.let { add("$it.jpg") }
            for (key in listOf(mainFace,smallFace)) p[key]?.let {
                if (it !in builtInFonts) add("$it.font")
            }
        }
        collect(decode(root))
        val themes = root.getJSONObject("themes")
        for (name in themes.keys()) {
            require(name.isNotBlank() && name.length <= 42)
            collect(ThemeFiles.decode(themes.getJSONObject(name)))
        }
        val fonts = root.getJSONObject("fonts")
        for (id in fonts.keys()) {
            require(id.matches(Regex("[a-f0-9]{64}")) && fonts.getString(id).length <= 50)
            add("$id.font")
        }
    }

    suspend fun export(ctx: Context, uri: Uri) {
        val root = encode(ctx.store.data.first())
        val themes = JSONObject()
        ctx.savedThemes.data.first().asMap().forEach { (k,v) -> themes.put(k.name,JSONObject(v.toString())) }
        val fonts = JSONObject()
        ctx.installedFonts.data.first().asMap().forEach { (k,v) -> fonts.put(k.name,v.toString()) }
        root.put("themes",themes).put("fonts",fonts)
        requireNotNull(ctx.contentResolver.openOutputStream(uri,"wt")).use { pack(it,root,ctx.filesDir) }
    }

    internal fun pack(output: OutputStream, root: JSONObject, dir: File) {
        val files = assets(root).map { File(dir,it) }
        val manifest = root.toString().toByteArray()
        require(manifest.size <= 8*MB && files.all { it.isFile } && files.sumOf { it.length() } <= 256L*MB)
        ZipOutputStream(output.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("neki.json"))
            zip.write(manifest)
            zip.closeEntry()
            for (file in files) {
                zip.putNextEntry(ZipEntry(file.name))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    // Only filenames derived from validated settings are admitted. Stage the
    // entire archive before touching the current configuration.
    internal fun unpack(stream: InputStream, dir: File): JSONObject {
        ZipInputStream(stream.buffered()).use { zip ->
            require(zip.nextEntry?.name == "neki.json")
            val bytes = zip.readBlock(8*MB)
            val root = JSONObject(bytes.toString(Charsets.UTF_8))
            val expected = assets(root).toMutableSet()
            var total = 0L
            val block = ByteArray(16384)
            while (true) {
                val name = zip.nextEntry?.name ?: break
                require(expected.remove(name))
                val target = File(dir,name)
                val digest = MessageDigest.getInstance("SHA-256")
                var size = 0
                target.outputStream().use { sink ->
                    while (true) {
                        val n = zip.read(block)
                        if (n < 0) break
                        total += n
                        size += n
                        require(total <= 256L*MB && size <= 20*MB)
                        digest.update(block,0,n)
                        sink.write(block,0,n)
                    }
                }
                require(name.substringBefore('.') == digest.digest().joinToString("") { "%02x".format(it) })
                if (name.endsWith(".font")) requireNotNull(Typeface.Builder(target).build())
                else {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(target.path,bounds)
                    require(bounds.outMimeType == "image/jpeg" && bounds.outWidth in 1..2048 && bounds.outHeight in 1..2048)
                }
            }
            require(expected.isEmpty())
            return root
        }
    }

    suspend fun restore(ctx: Context,uri: Uri) {
        val dir = java.nio.file.Files.createTempDirectory(ctx.cacheDir.toPath(),"restore").toFile()
        try {
            val root = unpack(requireNotNull(ctx.contentResolver.openInputStream(uri)),dir)
            val prefs = decode(root)
            val fonts = root.getJSONObject("fonts")
            val themes = root.getJSONObject("themes")
            for (file in requireNotNull(dir.listFiles())) {
                val target = File(ctx.filesDir,file.name)
                if (!target.exists()) check(file.renameTo(target))
            }
            ctx.installedFonts.edit { store ->
                for (id in fonts.keys()) store[stringPreferencesKey(id)] = fonts.getString(id)
            }
            ctx.savedThemes.edit { store ->
                for (name in themes.keys()) {
                    val theme = ThemeFiles.decode(themes.getJSONObject(name))
                    store[stringPreferencesKey(name)] = ThemeFiles.encode(theme).toString()
                }
            }
            ctx.store.updateData { old ->
                old[recent]?.let { prefs[recent] = it }
                prefs
            }
        } finally { dir.deleteRecursively() }
    }
}

@Composable
fun Editor.BackupPage() {
    var busy by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Uri?>(null) }
    fun process(uri: Uri, restore: Boolean) {
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (restore) Backup.restore(ctx,uri) else Backup.export(ctx,uri)
                }
                message(if (restore) "Настройки и словарь восстановлены" else "Резервная копия создана")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message(if (restore) "Не удалось восстановить копию. Проверьте архив Neki." else "Не удалось сохранить архив. Проверьте размер и свободное место.")
            } finally { busy = false }
        }
    }
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        if (it != null) process(it,false)
    }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { pending = it }
    SectionTitle("Резервная копия")
    Group {
        Text("Личных слов · ${p[personalWords].orEmpty().size}",style = MaterialTheme.typography.titleLarge)
        Note("В архив войдут настройки, словарь, темы, фоновые фото и добавленные шрифты. Буфер обмена и недавние символы останутся на устройстве.")
        Button({ saveFile.launch("neki-backup.zip") },Modifier.fillMaxWidth(),enabled = !busy) {
            Text("Сохранить ZIP")
        }
        OutlinedButton({ openFile.launch(arrayOf("application/zip","application/octet-stream","application/x-zip-compressed")) },
            Modifier.fillMaxWidth(),enabled = !busy) { Text("Восстановить из ZIP") }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    Note("Архив не зашифрован. Храните его в безопасном месте вне папки приложения. Общий размер фото и шрифтов до 256 МБ.")
    pending?.let { uri ->
        AlertDialog(onDismissRequest = { pending = null },title = { Text("Применить копию?") },
            text = { Text("Текущие настройки и личные слова заменятся. Темы с совпадающими именами обновятся. Остальные темы и шрифты сохранятся.") },
            dismissButton = { TextButton({ pending = null }) { Text("Отмена") } },
            confirmButton = { Button({ pending = null; process(uri,true) }) { Text("Восстановить") } })
    }
}
