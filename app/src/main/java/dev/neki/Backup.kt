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
    val labels = linkedMapOf("macros" to "Шаблоны и макросы","settings" to "Настройки и текущее оформление","words" to "Личный словарь",
        "themes" to "Сохранённые темы","fonts" to "Все добавленные шрифты","symbols" to "Избранное и коллекции")
    val parts = labels.keys.toSet()
    private val magic = "NEKI-1\n".toByteArray()
    private const val MB = 1024 * 1024
    private val integers = mapOf(
        interfaceSize to 14..24, pageTime to 80..320, clipPreviewSeconds to 1..15, clipExpiry to expiryHours.indices, correctionLevel to 0..2,
        holdTime to 200..800, deleteSpeed to 50..175, strength to 1..100, touchOffset to -2..2,
        languageDistance to 28..80, eraseStep to 24..72, upwardDistance to 18..52,
        powerMode to 0..2, cursorStep to 7..28, glideThreshold to 50..110, traceWidth to 2..12,
        traceStyle to 0..2, traceOpacity to 5..100, transitionKey to 0..2,
        toneKey to 0..6, traceColor to Int.MIN_VALUE..Int.MAX_VALUE
    ) + modeRanges + Shortcut.entries.associate { it.key to UpAction.entries.indices }
    private val switches = listOf(rememberLanguage,dualHints,calculate,calculateOnSpace,wideCustom,wideDigits,fixLayout,supportedOnly,animations,panelMotion,pageMotion,liveGlide,glideSpace,eraseGlide,themeMotion) + flags.map { booleanPreferencesKey(it) } +
        listOf(glideEnabled,traceVisible,smartEdges,spaceSwitch,spaceCursor,wordErase)

    fun encode(p: Preferences): JSONObject {
        val config = JSONObject()
        integers.keys.forEach { k -> p[k]?.let { config.put(k.name,it) } }
        switches.forEach { k -> p[k]?.let { config.put(k.name,it) } }
        (rowKeys.values + languageOrder).forEach { k -> p[k]?.let { config.put(k.name,it) } }
        p[interfaceFace]?.let { config.put(interfaceFace.name,it) }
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
        if (config.has(interfaceFace.name)) {
            val id = config.getString(interfaceFace.name)
            require(id == FOLLOW_KEYS || id in builtInFonts || Regex("[a-f0-9]{64}").matches(id))
            result[interfaceFace] = id
        }
        switches.forEach { key ->
            if (config.has(key.name)) result[key] = config.get(key.name) as Boolean
        }
        if (config.has(languageOrder.name)) {
            val raw = config.getString(languageOrder.name)
            require(Language.enabled(raw).joinToString(",") { it.code } == raw)
            result[languageOrder] = raw
        }
        rowKeys.forEach { (lang,k) ->
            if (config.has(k.name)) {
                val raw = config.getString(k.name)
                require(raw.length <= 38 && lang.valid(raw.split("/")))
                result[k] = raw
            }
        }
        if (config.has(toolbarOrder.name)) {
            val order = config.getString(toolbarOrder.name)
            val names = order.split(',')
            val known = Tool.entries.map { it.name }.toSet()
            val previous = known - setOf("MACROS","THEMES")
            val translation = previous - "NUMPAD"
            val clipboard = translation - "TRANSLATE"
            val prior = clipboard - setOf("EDIT","FLOAT")
            val legacy = prior - setOf("FONTS","FAVORITES")
            require(names.distinct().size == names.size && (names.toSet() in listOf(known,previous,translation,clipboard,prior,legacy)))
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
            p[particleImage]?.let { add("$it.png") }
            p[picture]?.let { add("$it.jpg") }
            for (key in listOf(mainFace,smallFace,interfaceFace)) p[key]?.let {
                if (it != FOLLOW_KEYS && it !in builtInFonts) add("$it.font")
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

    fun selected(root: JSONObject): Set<String> {
        if (!root.has("parts")) return parts - "symbols" - "macros"
        val array = root.getJSONArray("parts")
        return List(array.length()) { array.getString(it) }.toSet().also { require(it.isNotEmpty() && parts.containsAll(it)) }
    }

    fun snapshot(p: Preferences, selection: Set<String>): JSONObject {
        require(selection.isNotEmpty() && parts.containsAll(selection))
        val current = if ("settings" in selection) p.toMutablePreferences() else mutablePreferencesOf()
        if ("words" in selection) current[personalWords] = p[personalWords].orEmpty() else current.remove(personalWords)
        val root = encode(current).put("parts",JSONArray(selection.sorted()))
        if ("macros" in selection) root.put("macros",JSONArray(p[macroData] ?: "[]"))
        if ("symbols" in selection) {
            root.put("favorites",JSONArray(p[favorites].orEmpty().sorted()))
            root.put("collections",JSONObject(p[collections] ?: "{}"))
        }
        return root
    }

    fun merged(root: JSONObject,old: Preferences): Preferences {
        val selection = selected(root)
        val data = decode(root)
        val result = if ("settings" in selection) data.toMutablePreferences() else old.toMutablePreferences()
        if ("macros" in selection) {
            val items = Macro.decode(root.getJSONArray("macros").toString())
            result[macroData] = Macro.encode(items)
        } else old[macroData]?.let { result[macroData] = it }
        for (key in listOf(recent,symbolHistory,emojiHistory,unicodeHistory)) old[key]?.let { result[key] = it }
        result[personalWords] = (if ("words" in selection) data else old)[personalWords].orEmpty()
        if ("symbols" in selection) {
            fun checked(array: JSONArray) = List(array.length()) { i ->
                (array.get(i) as String).also { require(it.length in 1..1024) }
            }
            result[favorites] = checked(root.getJSONArray("favorites")).toSet()
            val sets = root.getJSONObject("collections")
            for (name in sets.keys()) {
                require(name.isNotBlank() && name.length <= 36)
                checked(sets.getJSONArray(name))
            }
            result[collections] = sets.toString()
        } else {
            old[favorites]?.let { result[favorites] = it }
            old[collections]?.let { result[collections] = it }
        }
        return result
    }

    suspend fun manifest(ctx: Context,selection: Set<String>): JSONObject {
        val root = snapshot(ctx.store.data.first(),selection)
        val themes = JSONObject()
        if ("themes" in selection) ctx.savedThemes.data.first().asMap().forEach { (k,v) -> themes.put(k.name,JSONObject(v.toString())) }
        val fonts = JSONObject()
        root.put("themes",themes).put("fonts",fonts)
        val needed = assets(root)
        ctx.installedFonts.data.first().asMap().forEach { (k,v) ->
            if ("fonts" in selection || k.name+".font" in needed) fonts.put(k.name,v.toString())
        }
        return root
    }

    fun write(ctx: Context,uri: Uri,root: JSONObject) {
        requireNotNull(ctx.contentResolver.openOutputStream(uri,"wt")).use { output ->
            writeFile(output,root,ctx.filesDir)
        }
    }

    internal fun writeFile(output: OutputStream,root: JSONObject,dir: File) {
        output.write(magic)
        pack(output,root,dir)
    }

    internal fun readFile(input: InputStream,dir: File): JSONObject = input.buffered().use { stream ->
        stream.mark(magic.size + 1)
        val legacy = stream.read() == 80
        stream.reset()
        if (!legacy) for (b in magic) require(stream.read() == b.toInt())
        unpack(stream,dir)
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
                    if (name.endsWith(".png")) {
                        require(bounds.outMimeType == "image/png" && bounds.outWidth in 1..256 && bounds.outHeight in 1..256)
                        requireNotNull(BitmapFactory.decodeFile(target.path))
                    } else require(bounds.outMimeType == "image/jpeg" && bounds.outWidth in 1..2048 && bounds.outHeight in 1..2048)
                }
            }
            require(expected.isEmpty())
            return root
        }
    }

    suspend fun restore(ctx: Context,uri: Uri) {
        val dir = java.nio.file.Files.createTempDirectory(ctx.cacheDir.toPath(),"restore").toFile()
        try {
            val root = readFile(requireNotNull(ctx.contentResolver.openInputStream(uri)),dir)
            merged(root,emptyPreferences())
            val selection = selected(root)
            val fonts = root.getJSONObject("fonts")
            val themes = root.getJSONObject("themes")
            for (file in requireNotNull(dir.listFiles())) {
                val target = File(ctx.filesDir,file.name)
                if (!target.exists()) check(file.renameTo(target))
            }
            ctx.installedFonts.edit { store ->
                for (id in fonts.keys()) store[stringPreferencesKey(id)] = fonts.getString(id)
            }
            if ("themes" in selection) ctx.savedThemes.edit { store ->
                for (name in themes.keys()) {
                    val theme = ThemeFiles.decode(themes.getJSONObject(name))
                    store[stringPreferencesKey(name)] = ThemeFiles.encode(theme).toString()
                }
            }
            ctx.store.updateData { old -> merged(root,old) }
        } finally { dir.deleteRecursively() }
    }
}

@Composable
fun Editor.BackupPage() {
    var parts by remember { mutableStateOf(Backup.parts) }
    var busy by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Uri?>(null) }
    fun process(uri: Uri, restore: Boolean) {
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (restore) Backup.restore(ctx,uri) else Backup.write(ctx,uri,Backup.manifest(ctx,parts))
                }
                message(if (restore) "Копия восстановлена" else "Резервная копия создана")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message(if (restore) "Не удалось восстановить копию. Проверьте архив Neki." else "Не удалось сохранить архив. Проверьте размер и свободное место.")
            } finally { busy = false }
        }
    }
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        if (it != null) process(it,false)
    }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { pending = it }
    SectionTitle("Резервная копия")
    Group {
        Text("Личных слов · ${p[personalWords].orEmpty().size}",style = MaterialTheme.typography.titleLarge)
        Backup.labels.forEach { (id,label) ->
            FilterChip(id in parts,{ parts = if (id in parts) parts-id else parts+id },{ Text(label) })
        }
        Note("Фоны и шрифты выбранных тем добавляются автоматически. История буфера и недавние символы не копируются.")
        Button({ saveFile.launch("Neki.neki") },Modifier.fillMaxWidth(),enabled = !busy && parts.isNotEmpty()) {
            Text("Сохранить .neki",Modifier.searchAnchor("Сохранить .neki"))
        }
        OutlinedButton({ openFile.launch(arrayOf("*/*")) },
            Modifier.fillMaxWidth(),enabled = !busy) { Text("Открыть .neki или ZIP 1.7",Modifier.searchAnchor("Открыть .neki или ZIP 1.7")) }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    Note("Архив не зашифрован. Храните его в безопасном месте вне папки приложения. Общий размер фото и шрифтов до 256 МБ.")
    Note("Для ручного переноса выберите Google Диск в системном окне, если он доступен.")
    AutoBackup(parts)
    pending?.let { uri ->
        AlertDialog(onDismissRequest = { pending = null },title = { Text("Применить копию?") },
            text = { Text("Настройки, слова и коллекции заменятся только для разделов, входящих в копию. Темы с совпадающими именами обновятся. Остальные темы и шрифты сохранятся.") },
            dismissButton = { TextButton({ pending = null }) { Text("Отмена") } },
            confirmButton = { Button({ pending = null; process(uri,true) }) { Text("Восстановить") } })
    }
}
