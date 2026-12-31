package dev.neki

import android.os.Build
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import kotlin.math.roundToInt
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
fun Editor.DesignRow() {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(designs,key = { it.name }) { design ->
            val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            val bg = Color(design.board)
            Surface(onClick = { applyTheme { applyDesign(design) } },modifier = Modifier.respond(touch),interactionSource = touch,color = bg,contentColor = bg.ink(),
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
fun ColorDialog(title: String, initial: Color, cancel: () -> Unit,
                preview: (@Composable (Int,Dp) -> Unit)? = null, apply: (Int?) -> Unit) {
    fun hex(code: Int) = "%06X".format(code and 0xffffff)
    fun components(code: Int) = FloatArray(3).also { android.graphics.Color.colorToHSV(code,it) }
    var hsv by rememberSaveable { mutableStateOf(components(initial.toArgb())) }
    var input by rememberSaveable { mutableStateOf(hex(initial.toArgb())) }
    var rgb by rememberSaveable { mutableStateOf(false) }
    val code = if (input.length == 6) input.toInt(16) or 0xff000000.toInt() else android.graphics.Color.HSVToColor(hsv)
    val selected = Color(code)
    Dialog(cancel,properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(),color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.safeDrawingPadding().padding(horizontal = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(cancel) { Text("Отмена") }
                    Text(title,Modifier.weight(1f),maxLines = 1,style = MaterialTheme.typography.titleMedium)
                    Button({ apply(code) },enabled = input.length == 6) { Text("Применить") }
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val available = maxHeight
                    val limit = available * .46f
                    Column {
                        if (preview != null && available > 140.dp) {
                            preview(code,limit)
                        }
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Box(Modifier.size(46.dp).background(selected,CircleShape)
                                    .border(1.dp,MaterialTheme.colorScheme.outline,CircleShape))
                                OutlinedTextField(input,{
                                    input = it.removePrefix("#").filter { ch -> ch.digitToIntOrNull(16) != null }.take(6).uppercase()
                                    if (input.length == 6) hsv = components(input.toInt(16) or 0xff000000.toInt())
                                },singleLine = true, label = { Text("HEX") },prefix = { Text("#") },
                                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters))
                            }
                            Options(listOf("HSV","RGB"),if (rgb) 1 else 0) { rgb = it == 1 }
                            val labels = if (rgb) listOf("Красный","Зелёный","Синий") else listOf("Тон","Насыщенность","Яркость")
                            labels.forEachIndexed { index, label ->
                                val max = if (rgb) 255f else if (index == 0) 360f else 100f
                                val factor = if (index == 0) 1f else 100f
                                val current = if (rgb) rgbChannel(code,index).toFloat() else hsv[index] * factor
                                val suffix = if (rgb) "" else if (index == 0) "°" else "%"
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(label,Modifier.weight(1f),style = MaterialTheme.typography.labelLarge)
                                    Text("${current.roundToInt()}$suffix",style = MaterialTheme.typography.labelLarge)
                                }
                                Slider(current.coerceIn(0f,max),{ value ->
                                    if (rgb) {
                                        val next = withChannel(code,index,value.roundToInt())
                                        hsv = components(next)
                                        input = hex(next)
                                    } else {
                                        hsv = hsv.copyOf().apply { this[index] = value / factor }
                                        input = hex(android.graphics.Color.HSVToColor(hsv))
                                    }
                                },valueRange = 0f..max)
                            }
                            TextButton({ apply(null) }) { Text("Вернуть автоматический цвет") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Editor.PickColor(title: String, initial: Color, close: () -> Unit,
                             update: MutablePreferences.(Int?) -> Unit) {
    ColorDialog(title,initial,close,preview = { color,limit ->
        val look = remember(p,color) {
            p.toMutablePreferences().apply { update(color) }.toPreferences()
        }
        NekiTheme(look) { LivePreview(look,limit) }
    }) { color ->
        close()
        applyTheme { update(color) }
    }
}

@Composable
fun Editor.ColorEditor(backgroundOnly: Boolean = false) {
    var editing by rememberSaveable { mutableStateOf<PaintPart?>(null) }
    var seedDialog by rememberSaveable { mutableStateOf(false) }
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
    val searchTab = LocalSearch.current?.hit?.tab
    var group by rememberSaveable { mutableIntStateOf(if (backgroundOnly) 2 else searchTab ?: 0) }
    if (!backgroundOnly) Options(listOf("Палитра","Элементы","Фон"),group) { group = it }
    if (group == 0) {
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
                    Text(flags[0],Modifier.weight(1f).searchAnchor(flags[0]))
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
                TextButton({ seedDialog = true }) { Text("Свой базовый цвет",Modifier.searchAnchor("Свой базовый цвет")) }
            }
        }
        Note("Смена основной палитры заменит индивидуальные цвета.")
        Gallery()
    } else if (group == 1) {
        SectionTitle("Цвета элементов")
        for (pair in PaintPart.entries.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { part ->
                    val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                    Surface(interactionSource = touch,onClick = { editing = part },modifier = Modifier.weight(1f).respond(touch),
                        shape = MaterialTheme.shapes.medium,color = MaterialTheme.colorScheme.surfaceContainer) {
                        Row(Modifier.padding(10.dp),verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(26.dp).background(scheme.part(part),CircleShape)
                                .border(1.dp,MaterialTheme.colorScheme.outline.copy(alpha=.42f),CircleShape))
                            Text(part.title,Modifier.padding(start = 8.dp),style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    } else {
        SectionTitle("Живой фон")
        Group {
            val effect = p[backgroundMotion] ?: 0
            Options(listOf("Выкл.","Сияние","Волны","Звёзды"),effect) { save(backgroundMotion,it) }
            if (effect != 0) {
                if (p[animations] == false) Note("Включите анимации в разделе «Нажатия».")
                Slide("Скорость фона",backgroundSpeed,100,25..250,"%")
                Slide("Интенсивность",backgroundStrength,35,0..100,"%")
            }
        }
        SectionTitle("Градиент фона")
        Group {
            Slide("Интенсивность",gradientMix,0,0..100,"%")
            val angle = draft[gradientAngle]
            val end = p[gradientEnd]?.let { Color(it) } ?: scheme.action
            val mixed = lerp(scheme.board,end,(draft[gradientMix] ?: 0) / 100f)
            Box(Modifier.fillMaxWidth().height(48.dp).background(
                gradientBrush(scheme.board,mixed,angle),RoundedCornerShape(16.dp)))
            Slide("Угол",gradientAngle,45,0..360,"°") {
                if ((this[gradientMix] ?: 0) == 0) this[gradientMix] = 60
            }
            Options(listOf("Авто","→","↘","↓","↙","←","↖","↑","↗"),
                if (angle == null) 0 else if (angle % 45 == 0) 1 + angle % 360 / 45 else -1) { i ->
                change {
                    if (i == 0) remove(gradientAngle) else this[gradientAngle] = (i - 1) * 45
                    if ((this[gradientMix] ?: 0) == 0) this[gradientMix] = 60
                }
            }
            var choosing by rememberSaveable { mutableStateOf(false) }
            TextButton({ choosing = true }) {
                Box(Modifier.size(28.dp).background(gradientBrush(scheme.board,end,angle),CircleShape))
                Text("  Второй цвет")
            }
            if (choosing) PickColor("Второй цвет",end,{ choosing = false }) { value ->
                if (value == null) remove(gradientEnd) else this[gradientEnd] = value
                if ((this[gradientMix] ?: 0) == 0) this[gradientMix] = 60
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
    }
    if (seedDialog) PickColor("Базовый цвет", Color(p[seed] ?: 0xff6556ba.toInt()), { seedDialog = false }) { rgb ->
        if (rgb == null) remove(seed) else this[seed] = rgb
        this[booleanPreferencesKey(flags[0])] = false
        PaintPart.entries.forEach { remove(it.key) }
    }
    editing?.let { part ->
        PickColor(part.title,scheme.part(part),{ editing = null }) { rgb ->
            if (rgb == null) remove(part.key) else this[part.key] = rgb
        }
    }
}

@Composable
fun SaveThemeButton(editor: Editor) {
    var visible by rememberSaveable { mutableStateOf(false) }
    TextButton({ visible = true }) { Text("Сохранить",maxLines = 1) }
    if (!visible) return
    var name by rememberSaveable { mutableStateOf("") }
    var replace by rememberSaveable { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val title = name.trim()
    val close = { if (!saving) visible = false }
    NekiDialog(onDismissRequest = close,title = {
        Text(replace?.let { "Заменить «$it»?" } ?: "Новая тема")
    },text = {
        if (replace != null) Text("Прежнее оформление будет заменено текущим.")
        else OutlinedTextField(name,{ name = it.take(42) },Modifier.fillMaxWidth(),
            label = { Text("Название темы") },singleLine = true,enabled = !saving)
    },dismissButton = {
        TextButton({ if (replace != null) replace = null else close() },enabled = !saving) { Text("Отмена") }
    },confirmButton = {
        Button({
            saving = true
            editor.scope.launch {
                try {
                    val encoded = ThemeFiles.encode(editor.draft).toString()
                    var conflict: String? = null
                    editor.ctx.savedThemes.edit { shelf ->
                        conflict = storeTheme(shelf,title,encoded,replace)
                    }
                    replace = conflict
                    if (conflict == null) {
                        visible = false
                        editor.message("Тема сохранена")
                    }
                } catch (e: java.io.IOException) {
                    editor.message("Не удалось сохранить тему")
                } finally { saving = false }
            }
        },enabled = title.isNotEmpty() && !saving) {
            Text(if (replace == null) "Сохранить тему" else "Заменить")
        }
    })
}

@Composable
fun Editor.ThemeShelf() {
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
    SavedCards(manage = true)
    SectionTitle("Перенос темы")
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
}

@Composable
fun Editor.SavedCards(manage: Boolean) {
    val collection by ctx.savedThemes.data.collectAsState(initial = emptyPreferences())
    val items = remember(collection) {
        collection.asMap().map { it.key.name to it.value.toString() }.sortedBy { it.first }
    }
    if (items.isEmpty()) {
        if (manage) SectionTitle("Сохранённые темы")
        if (manage) Group { Note("Нажмите «Сохранить», чтобы добавить текущую тему.") }
        return
    }
    val current = remember(p) { ThemeFiles.snapshot(p) }
    var removeName by remember { mutableStateOf<String?>(null) }
    SectionTitle(if (manage) "Сохранённые темы" else "Мои темы")
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(items,key = { it.first }) { (label,raw) ->
            val look = remember(raw) { ThemeFiles.decode(JSONObject(raw)) }
            val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            val active = look == current
            Surface(onClick = { applyTheme { ThemeFiles.apply(this,look) } },
                modifier = Modifier.width(196.dp).respond(touch),interactionSource = touch,
                border = if (active) BorderStroke(2.dp,MaterialTheme.colorScheme.primary) else null,
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(Modifier.padding(10.dp)) {
                    NekiTheme(look) { ThemeMiniature(look) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label,Modifier.weight(1f).padding(start = 8.dp),maxLines = 2,
                            style = MaterialTheme.typography.titleMedium)
                        if (active) Glyph(R.drawable.ic_done,"Текущая тема")
                        if (manage) IconButton({ removeName = label }) { Glyph(R.drawable.ic_close,"Удалить тему $label") }
                    }
                }
            }
        }
    }
    if (manage) Note("Коснитесь карточки, чтобы применить тему.")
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
    val palette by rememberLoaded<List<Int>>(emptyList(),id) {
        withContext(Dispatchers.IO) {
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

@Composable
internal fun ThemeMiniature(look: Preferences) {
    val c = keyboardColors(look,MaterialTheme.colorScheme)
    val keyRadius = when (look[shapeKey]) {
        1 -> 0
        2 -> 50
        else -> look[radius] ?: 34
    }
    val keyShape = keyOutline(look[shapeKey] ?: 0,keyRadius,look)
    val round = RoundedCornerShape(look[actionRadius] ?: (keyRadius * 1.65f).roundToInt().coerceAtMost(50))
    val opacity = if (look[shapeKey] == 3) 0f else (look[keyOpacity] ?: 100) / 100f
    val specialOpacity = if (look[shapeKey] == 3) 0f else look[actionOpacity]?.div(100f) ?: opacity
    val finish = look[finishKey] ?: 0
    val strength = (look[finishOpacity] ?: 100) / 100f
    fun Modifier.previewFace(fill: Color, shape: Shape): Modifier {
        val base = background(fill,shape)
        if (finish == 0 || strength * fill.alpha == 0f) return base
        return base.drawWithCache {
            val brush = finishBrush(finish,c.enter,this.size)
            val outline = shape.createOutline(this.size,layoutDirection,this)
            onDrawBehind { if (brush != null) drawOutline(outline,brush,alpha = strength * fill.alpha) }
        }
    }
    CompositionLocalProvider(LocalKeyColors provides c) {
        BoardBackground(look,Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)),animate = false) {
            Column(Modifier.padding(8.dp),verticalArrangement = Arrangement.spacedBy(3.dp)) {
                val rows = if (look.enabled(2)) listOf("1234567890") + russian else russian
                rows.forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        row.forEach { letter ->
                            val fill = c.key.copy(alpha = opacity)
                            Box(Modifier.weight(1f).height(21.dp).previewFace(fill,keyShape),
                                contentAlignment = Alignment.Center) {
                                Text(letter.toString(),fontSize = 9.sp,lineHeight = 11.sp,color = c.ink,maxLines = 1)
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    listOf(c.action,c.space,c.enter).forEachIndexed { i,color ->
                        val k = overrides[if (i == 0) 2 else i-1]
                        val actionShape = actionKeyOutline(look[k] ?: look[actionShapeKey] ?: 0) ?: round
                        Box(Modifier.weight(if (i == 1) 3f else 1f).height(20.dp)
                            .previewFace(color.copy(alpha = specialOpacity),actionShape))
                    }
                }
            }
        }
    }
}
