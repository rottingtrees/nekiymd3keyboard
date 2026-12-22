package dev.neki

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
fun Editor.DesignRow() {
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        designs.forEach { design ->
            val bg = Color(design.board)
            Surface(onClick = { applyTheme { applyDesign(design) } },color = bg,contentColor = bg.ink(),
                shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(11.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        listOf(design.key,design.action,design.enter).forEachIndexed { i, tone ->
                            Box(Modifier.size(26.dp,32.dp).background(Color(tone),RoundedCornerShape(design.rounding)),
                                contentAlignment = Alignment.Center) {
                                if (i == 0) Text("А",color = Color(tone).ink())
                                if (i == 2) Glyph(R.drawable.ic_done,color = Color(tone).ink())
                            }
                        }
                    }
                    Text(design.name,style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
fun ColorDialog(title: String, initial: Color, cancel: () -> Unit, apply: (Int?) -> Unit) {
    fun hex(code: Int) = "%06X".format(code and 0xffffff)
    fun components(code: Int) = FloatArray(3).also { android.graphics.Color.colorToHSV(code,it) }
    var hsv by remember { mutableStateOf(components(initial.toArgb())) }
    var input by remember { mutableStateOf(hex(initial.toArgb())) }
    val selected = Color(android.graphics.Color.HSVToColor(hsv))
    AlertDialog(onDismissRequest = cancel,title = { Text(title) },text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth().height(62.dp).background(selected,RoundedCornerShape(18.dp)),
                contentAlignment = Alignment.Center) {
                Text("Аа   Бб   123",fontSize = 24.sp,color = selected.ink())
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(input,{
                input = it.removePrefix("#").filter { ch -> ch.digitToIntOrNull(16) != null }.take(6).uppercase()
                if (input.length == 6) hsv = components(input.toInt(16) or 0xff000000.toInt())
            },singleLine = true, label = { Text("HEX") },prefix = { Text("#") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters))
            listOf("Тон","Насыщенность","Яркость").forEachIndexed { index, label ->
                val max = if (index == 0) 360f else 1f
                Text(label,style = MaterialTheme.typography.labelMedium,modifier = Modifier.padding(top = 8.dp))
                Slider(hsv[index],{ value ->
                    hsv = hsv.copyOf().apply { this[index] = value }
                    input = hex(android.graphics.Color.HSVToColor(hsv))
                },valueRange = 0f..max)
            }
            TextButton({ apply(null) }) { Text("Вернуть автоматический цвет") }
        }
    },dismissButton = { TextButton(cancel) { Text("Отмена") } },
        confirmButton = { Button({ apply(input.toInt(16) or 0xff000000.toInt()) },enabled = input.length == 6) {
            Text("Применить")
        } })
}

@Composable
fun Editor.ColorEditor() {
    var editing by remember { mutableStateOf<PaintPart?>(null) }
    var seedDialog by remember { mutableStateOf(false) }
    val scheme = keyboardColors(p,MaterialTheme.colorScheme)
    var busy by remember { mutableStateOf(false) }
    val image = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try {
                val id = withContext(Dispatchers.IO) {
                    val bytes = requireNotNull(ctx.contentResolver.openInputStream(uri)).readBounded(32*1024*1024)
                    Pictures.save(ctx,bytes)
                }
                save(picture,id)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                message("Не удалось открыть изображение. Выберите фото до 32 МБ.")
            } finally { busy = false }
        }
    }
    Gallery()
    SectionTitle("Готовые сочетания")
    DesignRow()
    OutlinedButton({ applyTheme { applyDesign(null) } }) { Text("Сбросить палитру и фон") }
    SectionTitle("Основная палитра")
    Options(listOf("Система","Светлая","Тёмная","AMOLED"),p[mode] ?: 0) { selected ->
        applyTheme {
            this[mode] = selected
            PaintPart.entries.forEach { remove(it.key) }
        }
    }
    Group {
        if (Build.VERSION.SDK_INT >= 31) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(flags[0],Modifier.weight(1f))
                Switch(p.enabled(0),{ value ->
                    change {
                        this[booleanPreferencesKey(flags[0])] = value
                        if (value) PaintPart.entries.forEach { remove(it.key) }
                    }
                })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(30.dp).background(Color(p[seed] ?: 0xff6556ba.toInt()),CircleShape))
            TextButton({ seedDialog = true }) { Text("Свой базовый цвет") }
        }
    }
    Note("Смена основной палитры заменит индивидуальные цвета.")
    SectionTitle("Цвета элементов")
    for (pair in PaintPart.entries.chunked(2)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pair.forEach { part ->
                Surface(onClick = { editing = part },modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(18.dp),color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha=.56f)) {
                    Row(Modifier.padding(10.dp),verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(26.dp).background(scheme.part(part),CircleShape)
                            .border(1.dp,MaterialTheme.colorScheme.outline.copy(alpha=.42f),CircleShape))
                        Text(part.title,Modifier.padding(start = 8.dp),style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
    SectionTitle("Градиент фона")
    Group {
        Slide("Интенсивность",gradientMix,0,0..100,"%")
        val end = p[gradientEnd]?.let { Color(it) } ?: scheme.action
        var choosing by remember { mutableStateOf(false) }
        TextButton({ choosing = true }) {
            Box(Modifier.size(28.dp).background(Brush.linearGradient(listOf(scheme.board,end)),CircleShape))
            Text("  Второй цвет")
        }
        if (choosing) ColorDialog("Второй цвет",end,{ choosing = false }) { value ->
            change {
                if (value == null) remove(gradientEnd) else this[gradientEnd] = value
                if ((this[gradientMix] ?: 0) == 0) this[gradientMix] = 60
            }
            choosing = false
        }
    }
    SectionTitle("Изображение и прозрачность")
    Group {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({ image.launch(arrayOf("image/*")) },enabled = !busy) {
                Glyph(R.drawable.ic_picture)
                Text(if (p[picture] == null) " Выбрать фото" else " Сменить фото")
            }
            if (p[picture] != null) TextButton({ change { remove(picture) } }) { Text("Убрать") }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        p[picture]?.let { id -> PhotoPalette(id) }
        if (p[picture] != null) Slide("Размытие",photoBlur,0,0..24)
        if (p[picture] != null) Slide("Тонирование фото",pictureShade,42,0..100,"%")
        Slide("Непрозрачность фона",boardOpacity,100,0..100,"%")
        if (p[shapeKey] != 3) Slide("Непрозрачность клавиш",keyOpacity,100,0..100,"%")
    }
    Note("За прозрачным фоном может быть виден цвет системного окна Android.")
    if (seedDialog) ColorDialog("Базовый цвет", Color(p[seed] ?: 0xff6556ba.toInt()), { seedDialog = false }) { rgb ->
        applyTheme {
            if (rgb == null) remove(seed) else this[seed] = rgb
            this[booleanPreferencesKey(flags[0])] = false
            PaintPart.entries.forEach { remove(it.key) }
        }
        seedDialog = false
    }
    editing?.let { part ->
        ColorDialog(part.title,scheme.part(part),{ editing = null }) { rgb ->
            change { if (rgb == null) remove(part.key) else this[part.key] = rgb }
            editing = null
        }
    }
}

@Composable
fun Editor.ThemeShelf() {
    val collection by ctx.savedThemes.data.collectAsState(initial = emptyPreferences())
    val items = remember(collection) {
        collection.asMap().map { it.key.name to it.value.toString() }.sortedBy { it.first }
    }
    var name by remember { mutableStateOf("") }
    var removeName by remember { mutableStateOf<String?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            try {
                withContext(Dispatchers.IO) { ThemeFiles.export(ctx,uri,p) }
                message("Тема экспортирована")
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                message("Не удалось записать тему")
            }
        }
    }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                val look = withContext(Dispatchers.IO) { ThemeFiles.import(ctx,uri) }
                applyTheme { ThemeFiles.apply(this,look) }
                message("Тема применена. Её можно сохранить под своим именем.")
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                message("Не удалось открыть тему Neki")
            }
        }
    }
    Gallery()
    SectionTitle("Сохранить текущее оформление")
    OutlinedTextField(name,{ name = it.take(42) },Modifier.fillMaxWidth(),
        label = { Text("Название темы") },singleLine = true)
    val title = name.trim()
    val exists = items.any { it.first.equals(title,true) }
    Button({
        scope.launch {
            ctx.savedThemes.edit { it[stringPreferencesKey(title)] = ThemeFiles.encode(p).toString() }
            name = ""
        }
    },enabled = title.isNotEmpty() && !exists) {
        Text(if (exists) "Это имя уже занято" else "Сохранить тему")
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ load.launch(arrayOf("application/json","text/*","application/octet-stream")) }) {
            Glyph(R.drawable.ic_download)
            Text(" Импорт")
        }
        OutlinedButton({ export.launch("neki-theme.json") }) {
            Glyph(R.drawable.ic_upload)
            Text(" Экспорт")
        }
    }
    Note("Экспорт включает фоновое фото. Собственные шрифты устанавливаются отдельно. Слова и буфер в файл не попадают.")
    if (items.isNotEmpty()) SectionTitle("Сохранённые")
    items.forEach { (label,raw) ->
        val look = remember(raw) { ThemeFiles.decode(JSONObject(raw)) }
        Group {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label,Modifier.weight(1f))
                TextButton({ applyTheme { ThemeFiles.apply(this,look) } }) { Text("Применить") }
                IconButton({ removeName = label }) { Glyph(R.drawable.ic_close,"Удалить тему") }
            }
        }
    }
    removeName?.let { item ->
        AlertDialog(onDismissRequest = { removeName = null },title = { Text("Удалить «$item»?") },
            confirmButton = { TextButton({
                scope.launch { ctx.savedThemes.edit { it.remove(stringPreferencesKey(item)) } }
                removeName = null
            }) { Text("Удалить") } },
            dismissButton = { TextButton({ removeName = null }) { Text("Отмена") } })
    }
}

@Composable
private fun Editor.PhotoPalette(id: String) {
    val palette by produceState<List<Int>>(emptyList(),id) {
        value = emptyList()
        value = withContext(Dispatchers.IO) {
            val source = Pictures.load(ctx,id) ?: return@withContext emptyList<Int>()
            val sample = android.graphics.Bitmap.createScaledBitmap(source,64,64,true)
            val pixels = IntArray(4096)
            sample.getPixels(pixels,0,64,0,0,64,64)
            photoSeeds(pixels)
        }
    }
    if (palette.isEmpty()) return
    Text("Палитра из фото",style = MaterialTheme.typography.titleSmall)
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        palette.forEach { rgb ->
            val color = Color(rgb)
            IconButton({
                applyTheme {
                    this[seed] = rgb
                    this[booleanPreferencesKey(flags[0])] = false
                    PaintPart.entries.forEach { remove(it.key) }
                }
            }) {
                Box(Modifier.size(36.dp).background(color,CircleShape)
                    .border(1.dp,MaterialTheme.colorScheme.outline,CircleShape),
                    contentAlignment = Alignment.Center) {
                    val selected = p[seed] == rgb && !p.enabled(0)
                    Glyph(if (selected) R.drawable.ic_done else R.drawable.ic_palette,
                        "Цвет #%06X".format(rgb and 0xffffff),color.ink())
                }
            }
        }
    }
}
