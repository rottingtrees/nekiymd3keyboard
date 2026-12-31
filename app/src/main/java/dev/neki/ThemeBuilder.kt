package dev.neki

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.*
import org.json.JSONObject
import kotlin.math.roundToInt

internal enum class ThemeSection(val title: String) {
    ALL("Всё"), PALETTE("Палитра"), SHAPE("Клавиши"), TYPE("Шрифты"), BACKDROP("Фон"), FX("Эффекты")
}

internal fun MutablePreferences.borrow(source: Preferences, section: ThemeSection) {
    fun <T> copy(key: Preferences.Key<T>) {
        val value = source[key]
        if (value == null) remove(key) else this[key] = value
    }
    val keys: List<Preferences.Key<*>> = when (section) {
        ThemeSection.ALL -> return ThemeFiles.apply(this,source)
        ThemeSection.PALETTE -> listOf(mode,seed,booleanPreferencesKey(flags[0])) +
            PaintPart.entries.filterNot { it == PaintPart.BOARD }.map { it.key }
        ThemeSection.SHAPE -> listOf(shapeKey,radius,actionRadius,actionShapeKey,cornerType,cutCorners,keyOpacity,actionOpacity,
            spacing,keyShadow,edgeWidth,booleanPreferencesKey(flags[1])) + corners + pointKeys + overrides + finishKey + finishOpacity
        ThemeSection.TYPE -> listOf(mainFace,smallFace,letterWeight,keyFont,hintSize,slanted,labelX,labelY,hintX,hintY)
        ThemeSection.BACKDROP -> listOf(PaintPart.BOARD.key,picture,pictureShade,photoBlur,boardOpacity,
            gradientEnd,gradientMix,gradientAngle,backgroundMotion,backgroundSpeed,backgroundStrength)
        ThemeSection.FX -> listOf(motion,pressLight,pressDepth,pressSpeed,bounce,particles,particleShape,particleSize,
            particleCount,particleMotion,particlePalette,particleImage,particleMix,particleSpeed,particleGravity,
            particleSpin,particleOpacity,particleSpread,particleWind,particleFade,pressTime,
            particleTint,particleAngle,waveKey,touchEffect,touchTime,touchRadius,touchIntensity)
    }
    keys.forEach { copy(it) }
}

private val draftSaver = Saver<ThemeHistory,String>(
    save = { ThemeFiles.encode(it.current).toString() },
    restore = { ThemeHistory(ThemeFiles.decode(JSONObject(it))) }
)

@Composable
internal fun ThemeBuilder(active: Editor,close: () -> Unit) {
    val history = rememberSaveable(saver = draftSaver) { ThemeHistory(active.p) }
    val scope = rememberCoroutineScope()
    val original = remember(active.p) { ThemeFiles.snapshot(active.p) }
    val current = history.current
    val editor = remember(active,current) {
        val look = active.p.toMutablePreferences().apply { ThemeFiles.apply(this,current) }.toPreferences()
        Editor(active.ctx,look,scope) { block ->
            history.record(history.current.toMutablePreferences().apply(block))
        }
    }
    val tabs = remember { listOf("Цвет","Микс","Клавиши","Фон","Шрифты","Частицы","Нажатия") }
    val positions = List(tabs.size) { rememberScrollState() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var part by rememberSaveable { mutableStateOf(PaintPart.KEY) }
    var typing by rememberSaveable { mutableStateOf(false) }
    var preview by rememberSaveable { mutableStateOf(true) }
    var before by remember { mutableStateOf(false) }
    var discard by rememberSaveable { mutableStateOf(false) }
    val dirty = original != current
    fun leave() { if (dirty) discard = true else close() }
    BackHandler { leave() }
    if (discard) NekiDialog(onDismissRequest = { discard = false },
        title = { Text("Закрыть конструктор?") },
        text = { Text("Несохранённые изменения будут потеряны. Копии в «Моих темах» останутся.") },
        confirmButton = { TextButton(close) { Text("Закрыть черновик") } },
        dismissButton = { TextButton({ discard = false }) { Text("Продолжить") } })
    Surface(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.safeDrawingPadding().imePadding()) {
            val previewHeight = ((maxHeight - 156.dp) * .48f).coerceIn(68.dp,320.dp)
            Column {
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp),verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ leave() }) { Glyph(R.drawable.ic_close,"Закрыть конструктор") }
                    IconButton({ before = false; history.step(false) },enabled = history.previous != null) {
                        Glyph(R.drawable.ic_undo,"Отменить правку")
                    }
                    IconButton({ before = false; history.step(true) },enabled = history.next != null) {
                        Glyph(R.drawable.ic_redo,"Вернуть правку")
                    }
                    Spacer(Modifier.weight(1f))
                    PreviewToggle(preview) { preview = !preview }
                    SaveThemeButton(editor)
                }
                val look = if (before) active.p else editor.draft
                if (previewHeight > 68.dp) PreviewSpace(preview) { NekiTheme(look) {
                    LivePreview(look,previewHeight,if (tab == 0 && !before && !typing) ({ selected -> part = selected }) else null)
                } }
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).horizontalScroll(rememberScrollState()),verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(before,{ before = !before },{ Text(if (before) "До · вернуть эскиз" else "Сравнить") })
                    if (preview && tab == 0 && !before) {
                        IconToggleButton(checked = typing,onCheckedChange = { typing = it }) {
                            Glyph(R.drawable.ic_keyboard,if (typing) "Выбирать цвета" else "Пробный набор")
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Button({
                        active.applyTheme { ThemeFiles.apply(this,current) }
                        close()
                    },enabled = dirty && !before) { Text("Применить") }
                }
                if (before) {
                    Note("Сейчас показана действующая тема. Черновик сохранён до выхода из конструктора.")
                } else {
                    Options(tabs,tab) { tab = it }
                    key(tab) {
                        Column(Modifier.fillMaxWidth().weight(1f).arrive(tab,horizontal = true).verticalScroll(positions[tab])
                            .padding(horizontal = 16.dp,vertical = 8.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            with(editor) {
                                when (tab) {
                                    0 -> PaintControls(part) { part = it }
                                    1 -> MixThemes(original)
                                    2 -> KeyEditor()
                                    3 -> ColorEditor(backgroundOnly = true)
                                    4 -> FontsPage()
                                    5 -> ParticleEditor()
                                    6 -> PressEditor(inTheme = true)
                                }
                            }
                            Spacer(Modifier.height(24.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Editor.PaintControls(part: PaintPart,select: (PaintPart) -> Unit) {
    val look = draft
    val colors = keyboardColors(look,nekiScheme(look))
    val color = colors.part(part)
    var exact by rememberSaveable(part) { mutableStateOf(false) }
    val scroll = rememberScrollState()
    LaunchedEffect(part) { scroll.scrollTo(0) }
    Row(Modifier.horizontalScroll(scroll),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (listOf(part) + PaintPart.entries.filterNot { it == part }).forEach { role ->
            FilterChip(role == part,{ select(role) },{ Text(role.title) },leadingIcon = {
                Box(Modifier.size(18.dp).background(colors.part(role),CircleShape)
                    .border(1.dp,MaterialTheme.colorScheme.outline,CircleShape))
            })
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment = Alignment.CenterVertically) {
        FilledTonalButton({ exact = true }) { Text("#%06X".format(color.toArgb() and 0xffffff)) }
        TextButton({ change { remove(part.key) } },enabled = p[part.key] != null) { Text("Авто") }
        TextButton({ select(if (part == PaintPart.ACTION) PaintPart.SYMBOL else PaintPart.INK) }) {
            Text(if (part == PaintPart.ACTION) "Значки" else "Буквы")
        }
    }
    if (exact) PickColor(part.title,color,{ exact = false }) { rgb ->
        if (rgb == null) remove(part.key) else this[part.key] = rgb
    }
    val committed = keyboardColors(p,nekiScheme(p)).part(part).toArgb()
    // Reuse a colour across roles without leaving the draft or copying hex codes.
    val swatches = PaintPart.entries.map { colors.part(it).toArgb() }.distinct()
    Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment = Alignment.CenterVertically) {
        Text("Из темы",style = MaterialTheme.typography.labelMedium)
        for (swatch in swatches) {
            IconButton({ save(part.key,swatch) },Modifier.semantics {
                contentDescription = "Цвет #%06X".format(swatch and 0xffffff)
            }) {
                Box(Modifier.size(28.dp).background(Color(swatch),CircleShape).border(
                    if (swatch == committed) 3.dp else 1.dp,
                    if (swatch == committed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    CircleShape))
            }
        }
    }
    key(part,committed) {
        var rgb by remember { mutableIntStateOf(committed) }
        listOf("Красный","Зелёный","Синий").forEachIndexed { i,name ->
            val value = rgbChannel(rgb,i)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name,Modifier.width(lineSpace(MaterialTheme.typography.labelMedium)*5),style = MaterialTheme.typography.labelMedium)
                Slider(value.toFloat(),{ raw ->
                    rgb = withChannel(rgb,i,raw.roundToInt()) or 0xff000000.toInt()
                    draft = p.toMutablePreferences().apply { this[part.key] = rgb }
                },Modifier.weight(1f),valueRange = 0f..255f,onValueChangeFinished = { save(part.key,rgb) })
                Text(value.toString(),Modifier.width(lineSpace(MaterialTheme.typography.labelMedium)*2),style = MaterialTheme.typography.labelMedium)
            }
        }
    }
    val keySurface = if (p[shapeKey] == 3) colors.board else
        colors.key.copy(alpha = (look[keyOpacity] ?: 100)/100f).compositeOver(colors.board)
    val ratio = contrastRatio(keySurface.luminance(),colors.ink.luminance())
    Group {
        Text("Контраст букв · %.1f к 1".format(ratio),style = MaterialTheme.typography.titleSmall)
        Note(if (ratio < 4.5f) "Буквы могут сливаться с клавишами." else "Хорошая читаемость на однотонном фоне.")
        if (look[picture] != null || (look[gradientMix] ?: 0) != 0)
            Note("Оценка по базовому фону без фотографии и градиента.")
        TextButton({ save(PaintPart.INK.key,if (keySurface.luminance() > .179f) Color.Black.toArgb() else Color.White.toArgb()) }) {
            Text("Подобрать контрастные буквы")
        }
    }
}

internal fun contrastRatio(a: Float,b: Float) = (maxOf(a,b)+.05f)/(minOf(a,b)+.05f)

@Composable
private fun Editor.MixThemes(original: Preferences) {
    var section by rememberSaveable { mutableStateOf(ThemeSection.ALL) }
    val library by ctx.savedThemes.data.collectAsState(emptyPreferences())
    val sources = remember(library,original) {
        buildList {
            add("Исходная" to original)
            library.asMap().entries.sortedBy { it.key.name }.forEach { entry ->
                add(entry.key.name to ThemeFiles.decode(JSONObject(entry.value.toString())))
            }
        }
    }
    SectionTitle("Что взять из темы")
    Options(ThemeSection.entries.map { it.title },section.ordinal) { section = ThemeSection.entries[it] }
    Gallery { look ->
        val source = mutablePreferencesOf().apply { applyLook(look) }
        change { borrow(source,section) }
    }
    SectionTitle("Мои темы")
    Note("Коснитесь карточки, чтобы перенести выбранную часть в черновик.")
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(sources) { (name,look) ->
            val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            Surface(interactionSource = touch,onClick = { change { borrow(look,section) } },shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,modifier = Modifier.width(184.dp).respond(touch)) {
                Column(Modifier.padding(8.dp)) {
                    NekiTheme(look) { ThemeMiniature(look) }
                    Text(name,Modifier.padding(6.dp),maxLines = 1)
                }
            }
        }
    }

}
