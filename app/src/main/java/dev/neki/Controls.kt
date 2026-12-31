package dev.neki

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

@Composable
fun LivePreview(p: androidx.datastore.preferences.core.Preferences, limit: Dp, pick: ((PaintPart) -> Unit)? = null) {
    // Scale the whole board, keeping key geometry and the number row intact.
    val density = androidx.compose.ui.platform.LocalDensity.current
    val rows = if (p.enabled(2)) 5 else 4
    val natural = (50 + (p[bottomSpace] ?: 6) + rows * (p[height] ?: DEFAULT_ROW_HEIGHT)).dp
    val scale = (limit / natural).coerceIn(.1f,1f)
    Box(Modifier.fillMaxWidth(),contentAlignment = Alignment.TopCenter) {
        Box(Modifier.fillMaxWidth(scale)) {
            CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides
                Density(density.density * scale,density.fontScale)) {
                PreviewBoard(p,pick)
            }
        }
    }
}

@Composable
private fun PreviewBoard(p: androidx.datastore.preferences.core.Preferences,pick: ((PaintPart) -> Unit)?) {
    var sample by remember { mutableStateOf("") }
    var upper by remember { mutableStateOf(false) }
    val langs = remember(p[languageOrder]) { Language.enabled(p[languageOrder]) }
    var index by remember(langs) { mutableIntStateOf(0) }
    val lang = langs[index]
    val layout = remember(lang,p[rowKeys.getValue(lang)]) { p.layoutFor(lang) }
    val latin = layout.language.latin
    var layer by remember { mutableIntStateOf(0) }
    val numbers = layer != 0
    val rows = remember(layer,layout) { if (numbers) symbolRows(layer,lang) else layout.rows }
    val size = (p[height] ?: DEFAULT_ROW_HEIGHT).dp
    fun type(value: String) {
        if (pick != null) { pick(PaintPart.KEY); return }
        sample = (sample + value).takeLast(30)
        upper = false
    }
    Box(Modifier.fillMaxWidth().padding(horizontal = 5.dp).clip(RoundedCornerShape(23.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant)) {
        KeyHost(p) {
            BoardBackground(p) {
                Column(Modifier.fillMaxWidth().padding(horizontal = (p[sideInset] ?: 2).dp)
                    .padding(bottom = 4.dp + (p[bottomSpace] ?: 6).dp)) {
                    val c = LocalKeyColors.current
                    Row(Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Glyph(R.drawable.ic_keyboard,color = c.board.ink())
                        Text(if (pick != null) "Выберите клавишу или фон" else sample.ifEmpty { "Нажмите любую букву" },
                            Modifier.weight(1f).then(if (pick == null) Modifier else Modifier.clickable { pick(PaintPart.BOARD) }).padding(start = 8.dp),
                            maxLines = 1, color = c.board.ink(), style = MaterialTheme.typography.bodyMedium)
                        if (sample.isNotEmpty()) IconButton({ sample = "" }) {
                            Glyph(R.drawable.ic_close,"Очистить пример",c.board.ink())
                        }
                    }
                    if (p.enabled(2) && !numbers) Row {
                        "1234567890".forEach { Key(it.toString(),size,tap = ::type) }
                    }
                    rows.forEachIndexed { i,row ->
                        val side = if (latin || numbers) 1.45f else 1.18f
                        Row {
                            if (i == 2) Key(when (layer) {
                                1 -> "=\\<"
                                2 -> "?123"
                                else -> if (upper) "⬆" else "⇧"
                            },size,side,true) {
                                if (pick != null) pick(PaintPart.ACTION) else if (numbers) layer = 3-layer else upper = !upper
                            }
                            row.forEachIndexed { j,ch ->
                                val options = if (numbers) keyVariants(layer,ch) else layout.options(i,j,ch)
                                Key(if (upper) ch.toString().keyUpper() else ch.toString(),size,
                                    alternatives = if (upper) options.keyUpper() else options,tap = ::type)
                            }
                            if (i == 2) Key("⌫",size,side,true,gesture = "delete",move = { delta ->
                                repeat(-delta) { sample = sample.trimEnd().dropLastWhile { !it.isWhitespace() } }
                            }) { if (pick != null) pick(PaintPart.ACTION) else sample = sample.dropLast(1) }
                        }
                    }
                    Row {
                        Key(if (numbers) "ABC" else "?123",size,1.5f,true) { if (pick != null) pick(PaintPart.ACTION) else layer = if (numbers) 0 else 1; upper = false }
                        Key("🌐",size,1.1f,true) { if (pick != null) pick(PaintPart.ACTION) else index = (index+1)%langs.size; layer = 0; upper = false }
                        Key(",",size,alternatives = ";:«»",tap = ::type)
                        Key(layout.language.title,size,4.5f,true,
                            gesture = "space",move = { if (it == 0) index = (index+1)%langs.size }) { if (pick != null) pick(PaintPart.SPACE) else type(" ") }
                        Key(".",size,alternatives = "!?…–",tap = ::type)
                        Key("↵",size,1.6f,true,gesture = "enter") { if (pick != null) pick(PaintPart.ENTER) else sample = "" }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShapeGrid(ids: List<Int>,selected: Int?,symbol: String,action: Boolean,
    outline: (Int) -> Shape,choose: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    val reveal = LocalSearch.current?.hit?.revealShape?.takeIf { !action && it in ids }
    var expanded by rememberSaveable { mutableStateOf(reveal != null) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val unit = lineSpace(MaterialTheme.typography.labelSmall)
        val columns = (maxWidth / maxOf(if (action) 82.dp else 72.dp,unit*4.4f)).toInt().coerceIn(2,8)
        val capacity = columns*2
        val visible = if (expanded) ids else ids.take(capacity).let { first ->
            if (selected in ids && selected !in first) first.dropLast(1) + requireNotNull(selected) else first
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(Modifier.clip(MaterialTheme.shapes.extraLarge),verticalArrangement = Arrangement.spacedBy(3.dp)) {
                visible.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        row.forEach { id ->
                            val picked = id == selected
                            val interaction = remember(id) { MutableInteractionSource() }
                            Surface(selected = picked,onClick = { choose(id) },
                                modifier = Modifier.weight(1f).fillMaxHeight().respond(interaction)
                                    .then(if (reveal == id) Modifier.searchAnchor(shapeNames[id]) else Modifier),
                                shape = MaterialTheme.shapes.extraSmall,interactionSource = interaction,
                                color = uiColor(if (picked) c.primaryContainer else c.surfaceContainerHigh),
                                border = if (picked) BorderStroke(2.dp,c.primary) else null) {
                                Column(Modifier.padding(horizontal = 2.dp,vertical = 7.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    val clear = !action && id == 3
                                    val face = outline(id)
                                    Box(Modifier.size(if (action) 56.dp else 34.dp,34.dp)
                                        .background(if (clear) Color.Transparent else c.primary,face),
                                        contentAlignment = Alignment.Center) {
                                        Text(symbol,style = MaterialTheme.typography.labelLarge,color = if (clear) c.onSurface else c.onPrimary)
                                    }
                                    Text(when {
                                        !action -> shapeNames[id]
                                        id < 0 -> "Общая"
                                        else -> actionShapeNames[id]
                                    },style = MaterialTheme.typography.labelSmall,textAlign = TextAlign.Center)
                                }
                            }
                        }
                        repeat(columns-row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            if (ids.size > capacity) TextButton({ expanded = !expanded },Modifier.fillMaxWidth()) {
                Text(if (expanded) "Свернуть сетку" else "Все формы · ${ids.size}")
            }
        }
    }
}

@Composable
fun Editor.KeyEditor() {
    SectionTitle("Форма")
    val chosen = p[shapeKey] ?: 0
    val c = MaterialTheme.colorScheme
    val regular = remember { shapeNames.indices.filterNot { it == CUSTOM_SHAPE || it == POINT_SHAPE } }
    val editor = when (chosen) { CUSTOM_SHAPE -> 1; POINT_SHAPE -> 2; else -> 0 }
    val search = LocalSearch.current
    val searchShape = remember(search) { search?.hit?.revealShape }
    var openedFromSearch by rememberSaveable { mutableStateOf(searchShape in regular) }
    var presets by rememberSaveable(chosen) { mutableStateOf(editor == 0 || openedFromSearch) }
    Options(listOf("Готовые","Своя форма","По точкам"),if (presets) 0 else editor) { tab ->
        openedFromSearch = false
        presets = tab == 0
        if (tab != 0) save(shapeKey,if (tab == 1) CUSTOM_SHAPE else POINT_SHAPE)
    }
    if (presets) ShapeGrid(regular,chosen,"А",false,{ keyOutline(it,p[radius] ?: 34) }) { save(shapeKey,it) }
    Group {
        if (!presets && chosen == CUSTOM_SHAPE) {
            Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment = Alignment.CenterVertically) {
                TextButton({ change { transformCorners(CornerTransform.CLOCKWISE) } }) { Text("Повернуть на 90°") }
                TextButton({ change { transformCorners(CornerTransform.MIRROR) } }) { Text("Отразить по горизонтали") }
                TextButton({ change { transformCorners(CornerTransform.FLIP_VERTICAL) } }) { Text("Отразить по вертикали") }
            }
            var group by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(CornerGroup.SINGLE) }
            SectionTitle("Связать углы")
            Options(CornerGroup.entries.map { it.title },group.ordinal) { group = CornerGroup.entries[it] }
            Options(listOf("Скругление","Срез","Смешать"),p[cornerType] ?: 0) { save(cornerType,it) }
            listOf("Сверху слева","Сверху справа","Снизу справа","Снизу слева").forEachIndexed { i,title ->
                Slide(title,corners[i],cornerDefaults[i],0..50,"%") { linkSize(i,group) }
                if (p[cornerType] == 2) {
                    val mask = p[cutCorners] ?: 5
                    val bit = 1 shl i
                    Options(listOf("Дуга","Срез"),if (mask and bit == 0) 0 else 1) { choice ->
                        change { setCornerCut(i,group,choice == 1) }
                    }
                }
            }
            Text("Шаблоны углов",style = MaterialTheme.typography.titleSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CornerTemplate.entries.forEach { template ->
                    val outline = remember(template) {
                        val values = androidx.datastore.preferences.core.mutablePreferencesOf().apply { applyCorners(template) }
                        keyOutline(CUSTOM_SHAPE,0,values)
                    }
                    AssistChip(onClick = { change { applyCorners(template) } },label = { Text(template.title) },
                        leadingIcon = { Box(Modifier.size(18.dp).background(c.primary,outline)) })
                }
            }
            TextButton({ change { corners.forEach { remove(it) }; remove(cornerType); remove(cutCorners) } }) { Text("Сбросить углы") }
        }
        if (!presets && chosen == POINT_SHAPE) PointEditor()
        if (chosen == 0) Slide("Скругление",radius,34,0..50,"%")
        if (chosen != 3) {
            Toggle(1)
            if (p.enabled(1)) Slide("Толщина границы",edgeWidth,1,1..4)
            Slide("Тень",keyShadow,0,0..4)
            SectionTitle("Поверхность клавиш")
            Options(finishNames,p[finishKey] ?: 0) { save(finishKey,it) }
            if ((p[finishKey] ?: 0) != 0) Slide("Видимость поверхности",finishOpacity,100,0..100,"%")
        }
        Toggle(2)
    }
    if (chosen != 3) {
        SectionTitle("Служебные клавиши")
        Group {
            val common = p[actionShapeKey] ?: 0
            val defaultRadius = when (chosen) {
                1 -> 0
                2 -> 50
                else -> (((p[radius] ?: 34) * 1.65f) + .5f).toInt().coerceAtMost(50)
            }
            val rounding = p[actionRadius] ?: defaultRadius
            val hit = LocalSearch.current?.hit
            var target by rememberSaveable { mutableIntStateOf(hit?.tab?.coerceIn(0,3) ?: 0) }
            Options(listOf("Все","Пробел","Enter","Удаление"),target) { target = it }
            val special = overrides.getOrNull(target-1)
            val ids = remember(special) { (if (special == null) emptyList() else listOf(-1)) + actionShapeNames.indices }
            val selected = if (special == null) common else p[special] ?: -1
            key(target) {
                ShapeGrid(ids,selected,listOf("↑","␣","↵","⌫")[target],true,{ id ->
                    actionKeyOutline(if (id < 0) common else id) ?: RoundedCornerShape(rounding)
                }) { choice ->
                    change {
                        if (special == null) this[actionShapeKey] = choice
                        else if (choice < 0) remove(special) else this[special] = choice
                    }
                }
            }
            if (common == 0 || overrides.any { p[it] == 0 }) Slide("Скругление",actionRadius,defaultRadius,0..50,"%")
            Slide("Непрозрачность",actionOpacity,p[keyOpacity] ?: 100,0..100,"%")
            TextButton({ change { overrides.forEach { remove(it) }; remove(actionShapeKey); remove(actionRadius); remove(actionOpacity) } }) { Text("Автоматически") }
        }
    }
    SectionTitle("Положение надписей")
    Group {
        Slide("Буквы по горизонтали",labelX,0,-4..4)
        Slide("Буквы по вертикали",labelY,0,-6..6)
        Slide("Подсказки по горизонтали",hintX,0,-8..8)
        Slide("Подсказки по вертикали",hintY,0,-3..5)
        TextButton({ change { remove(labelX); remove(labelY); remove(hintX); remove(hintY) } }) {
            Text("Вернуть в центр")
        }
    }
    SectionTitle("Размеры")
    Group {
        Slide("Высота ряда",height,DEFAULT_ROW_HEIGHT,40..68)
        Slide("Между клавишами",spacing,3,0..8)
        Slide("Отступ по краям",sideInset,2,0..18)
        Slide("Над навигацией",bottomSpace,6,0..48)
    }
    Note("Промежутки между клавишами тоже реагируют на касания.")
}

@Composable
fun Editor.MotionEditor() {
    SectionTitle("Частицы")
    ParticleEditor()
    PressEditor()
    SectionTitle("Переходы")
    Group {
        Toggle("Переходы между панелями",panelMotion,true)
        Toggle("Перелистывание раскладок",pageMotion,true)
        if (p[pageMotion] != false) {
            SectionTitle("Переход раскладки")
            Options(listOf("Вбок","По вертикали","Масштаб"),p[transitionKey] ?: 0) { save(transitionKey,it) }
        }
        if (p[animations] != false && p[panelMotion] != false)
            Slide("Длительность перехода",pageTime,160,80..320,"мс",10)
        Toggle("Раскрытие темы",themeMotion,true)
    }
    Note("Общий переключатель приостанавливает движение клавиш, панелей и тем. Выбранные эффекты сохраняются.")
    SectionTitle("Свет, звук и вибрация")
    Group {
        Toggle("Подсветка нажатия",pressLight,true)
        Toggle(11)
        Toggle(3)
        if (p.enabled(3)) Slide("Сила вибрации",strength,35,1..100,"%")
        Toggle(4)
    }
}

@Composable
internal fun Editor.PressEditor(inTheme: Boolean = false) {
    SectionTitle("Характер нажатия")
    val current = pressPresets.indexOfFirst {
        if (it.depth == 0) p[motion] == false
        else p[motion] != false && (p[pressDepth] ?: 5) == it.depth &&
            (p[pressSpeed] ?: 55) == it.speed && (p[bounce] ?: 45) == it.spring
    }
    Options(pressPresets.map { it.name },current) {
        val preset = pressPresets[it]
        change {
            this[motion] = preset.depth > 0
            if (preset.depth > 0) {
                this[pressDepth] = preset.depth
                this[pressSpeed] = preset.speed
                this[bounce] = preset.spring
            }
        }
    }
    Group {
        if (!inTheme) Toggle("Анимации",animations,true)
        Toggle("Проваливание клавиш",motion,true)
        if (p[motion] != false) {
            Slide("Глубина",pressDepth,5,0..18,"%")
            if ((p[pressSpeed] ?: 55) != 100) Slide("Время нажатия",pressTime,48,16..160,"мс",4)
            Slide("Скорость возврата",pressSpeed,55,0..100,"%")
            if ((p[pressSpeed] ?: 55) != 100) Slide("Упругость",bounce,45,0..100,"%")
        }
    }
    Toggle("Волна соседних клавиш",waveKey,false)
    SectionTitle("Отклик на касание")
    Options(touchNames,p[touchEffect] ?: 0) { save(touchEffect,it) }
    if ((p[touchEffect] ?: 0) != 0) Group {
        Slide("Радиус",touchRadius,76,40..180)
        Slide("Длительность",touchTime,420,180..900,"мс",20)
        Slide("Яркость",touchIntensity,65,0..100,"%")
    }
    if (inTheme) {
        Toggle("Подсветка нажатия",pressLight,true)
        if (p[animations] == false) Note("Включите анимации в разделе «Нажатия», чтобы увидеть движение.")
    }
}

@Composable
fun Editor.PerformancePage() {
    LatencyPanel()
    val c = MaterialTheme.colorScheme
    SectionTitle("Режим работы")
    Profile.entries.forEach { option ->
        val active = option == p.profile()
        val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        Surface(interactionSource = touch,modifier = Modifier.respond(touch),onClick = { save(powerMode,option.ordinal) },shape = RoundedCornerShape(24.dp),
            color = uiColor(if (active) c.primaryContainer else c.surfaceVariant.copy(alpha = .55f))) {
            Row(Modifier.searchAnchor(option.title).padding(16.dp),verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(option.title,style = MaterialTheme.typography.titleMedium,fontWeight = FontWeight.Bold)
                    Text(when (option) {
                        Profile.SAVER -> "Реже обновляет подсказки, сверяет текст с редактором и перерисовывает эффекты. До четырёх частиц за нажатие. Живой фон замирает через три секунды без касаний и продолжает движение при касании."
                        Profile.NORMAL -> "Без свайп-ввода касание центра буквы без альтернатив сразу вводит её. Быстрые подсказки. Частоту экрана выбирает система."
                        Profile.FAST -> "Без свайп-ввода касание центра буквы без альтернатив сразу вводит её. Чаще обновляет подсказки при быстром наборе и запрашивает максимальную частоту экрана на время ввода. Через 3 секунды без касаний частоту снова выбирает система."
                    },style = MaterialTheme.typography.bodyMedium)
                }
                RadioButton(active,null,Modifier.padding(start = 12.dp))
            }
        }
    }
    Note("Система может ограничить частоту обновления для экономии заряда. Анимации настраиваются отдельно в разделе «Нажатия».")
}

@Composable
fun Editor.InputPage() {
    SectionTitle("Свайп-ввод")
    Group {
        Toggle("Вводить слова свайпом",glideEnabled,false)
        if (p[glideEnabled] == true) {
            Slide("Порог движения",glideThreshold,70,50..110,"% клавиши",5)
            Toggle("Показывать слово во время свайпа",liveGlide,true)
            Toggle("Пробел после свайп-ввода",glideSpace,true)
            Toggle("Удалять свайп-слово одним нажатием",eraseGlide,true)
            Toggle("Показывать след",traceVisible,true)
            if (p[traceVisible] != false) {
                SectionTitle("Стиль следа")
                Options(listOf("Линия","Точки","Ореол"),p[traceStyle] ?: 0) { save(traceStyle,it) }
                Slide("Толщина следа",traceWidth,5,2..12)
                Slide("Яркость следа",traceOpacity,82,5..100,"%")
                var editing by remember { mutableStateOf(false) }
                val tint = p[traceColor]?.let { Color(it) } ?: MaterialTheme.colorScheme.primary
                TextButton({ editing = true }) {
                    Box(Modifier.size(22.dp).background(tint,RoundedCornerShape(50)))
                    Text("  Цвет следа",Modifier.searchAnchor("Цвет следа"))
                }
                if (editing) ColorDialog("Цвет следа",tint,{ editing = false }) { color ->
                    change { if (color == null) remove(traceColor) else this[traceColor] = color }
                    editing = false
                }
            }
        }
    }
    Note("Ведите по буквам и отпустите палец. Для двойной буквы сделайте небольшой замкнутый круг на клавише. Можно обвести несколько букв за одно движение. Например, в bookkeeper обведите o, k и e. Автопробел перед запятой или точкой убирается сам. Чтобы кнопка удаления стирала только пробел, отключите удаление свайп-слова одним нажатием. Если точного совпадения нет, Neki подберёт похожее слово или введёт буквы по траектории. Для выбора другого варианта включите подсказки. При свайп-вводе обычная буква подтверждается при отпускании или следующем касании.")
    SectionTitle("Печать")
    Group {
        Toggle(8)
        Toggle(9)
        Toggle(5)
        Toggle(12)
        if (p.enabled(12)) Toggle(13)
        Toggle(6)
        if (p.enabled(6)) {
            Options(listOf("Бережно","Обычно","Активно"),p[correctionLevel] ?: 1) { save(correctionLevel,it) }
            Note(when (p[correctionLevel] ?: 1) {
                0 -> "Только известные опечатки."
                2 -> "Также исправлять однозначное попадание на соседнюю клавишу в частых словах."
                else -> "Учитывать пропуски, лишние буквы, перестановки и контекст. Проверять начало и конец слова. В длинных словах учитывать две опечатки, в частых русских и английских фразах восстанавливать пропущенные пробелы."
            })
            Toggle("Исправлять раскладку RU ↔ EN",fixLayout,false)
            if (p[fixLayout] == true) Note("Если включены оба языка, ghbdtn → привет. Раскладка остаётся прежней.")
        }
    }
    Note("Для отмены автоисправления или выбранной правки сразу нажмите удаление. До закрытия клавиатуры в этом поле та же замена останется только подсказкой. Подсказки учитывают текст в этом поле, обучение включается отдельно в разделе «Словарь».")
    SectionTitle("Пробелы после знаков")
    Group {
        for (i in punctuationMarks.indices) Toggle(14 + i)
    }
    Note("В числах и времени пробелы не добавляются. Знаки подряд, например ?!, остаются вместе.")
    SectionTitle("Касания")
    Group {
        Slide("Удержание",holdTime,370,200..800,"мс",10)
        Slide("Скорость удаления",deleteSpeed,100,50..175,"%")
        Toggle("Уточнять нажатия у края",smartEdges,true)
        Slide("Центр касания",touchOffset,1,-2..2)
    }
    if (p[smartEdges] != false) Note("При коротком касании края клавиши можно сдвинуть палец на соседнюю букву в том же ряду или в ряду выше или ниже. Работает также с краями Shift, удаления и пробела.")
    Note("Палец ложится ниже буквы — сдвиньте вправо. Если выше — влево.")
    MacroSettings()
    SectionTitle("Буфер обмена")
    ClipboardSettings()
    if (onlineBuild) ModelSettings()
    if (onlineBuild) DeepLSettings()
    SectionTitle("Жесты")
    Group {
        Toggle("Смена языка по пробелу",spaceSwitch,true)
        if (p[spaceSwitch] != false) Slide("Порог смены языка",languageDistance,38,28..80)
        Toggle("Курсор по пробелу",spaceCursor,true)
        if (p[spaceCursor] != false) Slide("Шаг курсора",cursorStep,13,7..28)
        Toggle("Удалять слова свайпом",wordErase,true)
        if (p[wordErase] != false) Slide("Шаг удаления",eraseStep,36,24..72)
        Slide("Порог свайпа вверх",upwardDistance,26,18..52)
    }
    ShortcutSettings()
    Note("Чем меньше расстояние, тем чувствительнее жест. Быстрый длинный свайп по пробелу меняет язык. Для движения курсора проведите коротко или удерживайте пробел и ведите в сторону. Смахните влево от удаления, чтобы стереть несколько слов.")
}

@Composable
fun Editor.WordPage() {
    LearningSettings()
    SectionTitle("Коллекции символов")
    var name by remember { mutableStateOf("") }
    val groups = org.json.JSONObject(p[collections] ?: "{}")
    Group {
        OutlinedTextField(name,{ name = it.take(36) },label = { Text("Название коллекции") },singleLine = true)
        val title = name.trim()
        TextButton({
            change {
                val db = org.json.JSONObject(this[collections] ?: "{}")
                if (!db.has(title)) this[collections] = db.put(title,org.json.JSONArray()).toString()
            }
            name = ""
        },enabled = title.isNotBlank() && !groups.has(title)) { Text("Создать коллекцию") }
        for (key in groups.keys()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(key + " · " + groups.getJSONArray(key).length(),Modifier.weight(1f))
                if (groups.getJSONArray(key).length() == 0) TextButton({ change {
                    val db = org.json.JSONObject(this[collections] ?: "{}")
                    if (db.optJSONArray(key)?.length() == 0) {
                        db.remove(key)
                        this[collections] = db.toString()
                    }
                } }) { Text("Удалить") }
            }
        }
    }
    Note("Удерживайте знак или эмодзи на клавиатуре, чтобы добавить его в коллекцию. В «Шрифтах» вводите латиницу и цифры. Поиск понимает английские названия Unicode и коды U+2192.")
    SectionTitle("Личный словарь")
    Note("Личные слова предлагаются первыми и защищены от автоисправления. Они остаются на устройстве.")
    PersonalDictionary()
    HorizontalDivider()
    Note("Словари · wordfreq, FrequencyWords и Universal Dependencies · CC BY-SA 4.0. Источники в assets/words.json и lexicons/SOURCES.md.")
}

@Composable
private fun Editor.PersonalDictionary() {
    val words = p[personalWords].orEmpty()
    val sorted = remember(words) { words.sortedWith(String.CASE_INSENSITIVE_ORDER) }
    var word by remember { mutableStateOf("") }
    val matches = remember(sorted,word) {
        if (word.isEmpty()) sorted else sorted.filter { it.contains(word,ignoreCase = true) }
    }
    OutlinedTextField(word,{ word = it.filter(Char::isLetter).take(64) },
        Modifier.fillMaxWidth(),singleLine = true,label = { Text("Поиск или новое слово") })
    Button({
        val value = word
        change { this[personalWords] = this[personalWords].orEmpty().storePersonalWord(null,value) }
        word = ""
    }, enabled = word.isNotBlank() && matches.none { it.equals(word,true) }) { Text("Добавить") }
    if (word.isNotEmpty() && matches.isEmpty()) Text("Совпадений нет")
    var editing by remember { mutableStateOf<String?>(null) }
    var limit by remember(word) { mutableIntStateOf(30) }
    for (item in matches.take(limit)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(item,Modifier.weight(1f))
            TextButton({ editing = item }) { Text("Изменить") }
            TextButton({ change { this[personalWords] = this[personalWords].orEmpty() - item } }) {
                Text("Удалить")
            }
        }
    }
    if (matches.size > limit) TextButton({ limit += 30 }) { Text("Показать ещё") }
    editing?.let { old ->
        var draft by remember(old) { mutableStateOf(old) }
        val duplicate = words.any { it != old && it.equals(draft,true) }
        NekiDialog(onDismissRequest = { editing = null },title = { Text("Изменить слово") },
            text = {
                OutlinedTextField(draft,{ draft = it.filter(Char::isLetter).take(64) },
                    singleLine = true,isError = duplicate,
                    label = { Text(if (duplicate) "Уже есть в словаре" else "Написание") })
            },
            confirmButton = {
                TextButton({
                    val value = draft
                    change { this[personalWords] = this[personalWords].orEmpty().storePersonalWord(old,value) }
                    editing = null
                    word = ""
                },enabled = old in words && draft.isNotEmpty() && draft != old && !duplicate) { Text("Сохранить") }
            },
            dismissButton = { TextButton({ editing = null }) { Text("Отмена") } })
    }
}

@Composable
private fun Editor.LearningSettings() {
    val stored by ctx.learningStore.data.collectAsState(initial = emptyPreferences())
    val enabled = stored[learningEnabled] == true
    val storedWords = remember(stored) { wordKeys.flatMap { stored[it].orEmpty() }.toSet() }
    val count = remember(storedWords) { learnedEntries(storedWords).size }
    val patterns = listOf(learnedPairs,learnedPhrases,learnedRejections,learnedLongPhrases,learnedSwipeChoices,learnedTypedChoices,learnedFiveWords)
    val learnedPatterns = remember(stored) {
        patterns.map { key -> learnedPatternCount(stored[key].orEmpty()) }
    }
    var confirm by remember { mutableStateOf(false) }
    SectionTitle("Локальное обучение")
    Group {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(enabled,role = Role.Switch) { value ->
            scope.launch { ctx.learningStore.edit { it[learningEnabled] = value } }
        },verticalAlignment = Alignment.CenterVertically) {
            Text("Запоминать набранные слова",Modifier.weight(1f).searchAnchor("Запоминать набранные слова"))
            Switch(enabled,onCheckedChange = null)
        }
        Text("Выучено слов: $count",style = MaterialTheme.typography.labelLarge)
        Text("Пар слов: ${learnedPatterns[0]} · Фраз: ${learnedPatterns[1]+learnedPatterns[3]+learnedPatterns[6]} · Исключений: ${learnedPatterns[2]}",
            style = MaterialTheme.typography.bodyMedium)
        Text("Предпочтений свайпа: ${learnedPatterns[4]} · При наборе: ${learnedPatterns[5]}",style = MaterialTheme.typography.bodyMedium)
        TextButton({ confirm = true },enabled = storedWords.isNotEmpty() || patterns.any { !stored[it].isNullOrEmpty() }) { Text("Очистить выученное",Modifier.searchAnchor("Очистить выученное")) }
    }
    Note("Завершайте слова пробелом или выбирайте подсказки. После двух повторов Neki запомнит слово или сочетание из двух–пяти слов. Дважды отмените одну замену в разных сеансах ввода, чтобы она больше не применялась автоматически. Если дважды выбрать одно и то же исправление свайпа, оно получит приоритет при близких вариантах. При обычном наборе дважды выберите одно исправление опечатки, чтобы видеть его первым в подсказках. Траектории не сохраняются. Обучение хранится только на устройстве и не входит в резервную копию.")
    if (confirm) {
        NekiDialog(onDismissRequest = { confirm = false },title = { Text("Очистить выученное?") },
            text = { Text("Выученные слова, фразы и исключения автозамены будут удалены. Слова, добавленные вручную, сохранятся.") },
            confirmButton = { TextButton({
                scope.launch { ctx.learningStore.edit { state -> (wordKeys + patterns).forEach { state.remove(it) } } }
                confirm = false
            }) { Text("Очистить") } },
            dismissButton = { TextButton({ confirm = false }) { Text("Отмена") } })
    }
}
