package dev.neki

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

@Composable
fun LivePreview(editor: Editor) {
    val p = editor.draft
    var sample by remember { mutableStateOf("") }
    var upper by remember { mutableStateOf(false) }
    var latin by remember { mutableStateOf(false) }
    var numbers by remember { mutableStateOf(false) }
    val rows = if (numbers) symbols else if (latin) english else russian
    val size = (p[height] ?: DEFAULT_ROW_HEIGHT).dp
    fun type(value: String) {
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
                        Text(sample.ifEmpty { "Нажмите любую букву" },Modifier.weight(1f).padding(start = 8.dp),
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
                            if (i == 2) Key(if (upper) "⬆" else "⇧",size,side,true) { upper = !upper }
                            row.forEachIndexed { j,ch ->
                                val options = (if (!numbers && i == 0) "1234567890-"[j].toString() else "") +
                                    variants[ch].orEmpty()
                                Key(if (upper) ch.uppercase() else ch.toString(),size,
                                    alternatives = if (upper) options.uppercase() else options,tap = ::type)
                            }
                            if (i == 2) Key("⌫",size,side,true,gesture = "delete",move = {
                                sample = sample.trimEnd().dropLastWhile { !it.isWhitespace() }
                            }) { sample = sample.dropLast(1) }
                        }
                    }
                    Row {
                        Key(if (numbers) "ABC" else "?123",size,1.5f,true) { numbers = !numbers }
                        Key("🌐",size,1.1f,true) { latin = !latin; numbers = false }
                        Key(",",size,alternatives = ";:«»",tap = ::type)
                        Key(if (latin) "English" else "Русский",size,4.5f,true,
                            gesture = "space",move = { if (it == 0) latin = !latin }) { type(" ") }
                        Key(".",size,alternatives = "!?…–",tap = ::type)
                        Key("↵",size,1.6f,true,gesture = "enter") { sample = "" }
                    }
                }
            }
        }
    }
}

@Composable
fun Editor.KeyEditor() {
    SectionTitle("Форма")
    val chosen = p[shapeKey] ?: 0
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        listOf("Радиус","Прямые","Овал","Без фона").forEachIndexed { i,label ->
            Surface(onClick = { save(shapeKey,i) }, modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(18.dp), color = if (i == chosen) c.primaryContainer else c.surfaceVariant) {
                Column(Modifier.padding(vertical = 10.dp),horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(36.dp,42.dp).background(if (i == 3) Color.Transparent else c.primary,
                        RoundedCornerShape(listOf(26,0,50,0)[i])),contentAlignment = Alignment.Center) {
                        Text("А",color = if (i == 3) c.onSurfaceVariant else c.onPrimary)
                    }
                    Text(label,style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
    Group {
        if (chosen == 0) Slide("Скругление",radius,34,0..50,"%")
        if (chosen != 3) {
            Toggle(1)
            if (p.enabled(1)) Slide("Толщина границы",edgeWidth,1,1..4)
            Slide("Тень",keyShadow,0,0..4)
        }
        Toggle(2)
    }
    if (chosen != 3) {
        SectionTitle("Служебные клавиши")
        Group {
            Slide("Скругление",actionRadius,if (chosen == 1) 0 else if (chosen == 2) 50 else
                (((p[radius] ?: 34) * 1.65f) + .5f).toInt().coerceAtMost(50),0..50,"%")
            Slide("Непрозрачность",actionOpacity,p[keyOpacity] ?: 100,0..100,"%")
            TextButton({ change { remove(actionRadius); remove(actionOpacity) } }) { Text("Автоматически") }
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
    if (p.profile() != Profile.NORMAL) {
        Note("В этом режиме движения ограничены. Для полного эффекта выберите «Сбалансированный».")
        TextButton({ save(powerMode,Profile.NORMAL.ordinal) }) { Text("Включить все эффекты") }
    }
    Group {
        Toggle("Проваливание клавиш",motion,true)
        if (p[motion] != false) {
            Slide("Глубина",pressDepth,5,0..18,"%")
            Slide("Скорость возврата",pressSpeed,55,0..100,"%")
            if ((p[pressSpeed] ?: 55) != 100) Slide("Упругость",bounce,45,0..100,"%")
        }
    }
    Group {
        Toggle("Подсветка нажатия",pressLight,true)
        Toggle(11)
        Toggle(3)
        if (p.enabled(3)) Slide("Сила вибрации",strength,35,1..100,"%")
        Toggle(4)
    }
}

@Composable
fun Editor.PerformancePage() {
    val c = MaterialTheme.colorScheme
    SectionTitle("Режим работы")
    Profile.entries.forEach { option ->
        val active = option == p.profile()
        Surface(onClick = { save(powerMode,option.ordinal) },shape = RoundedCornerShape(24.dp),
            color = if (active) c.primaryContainer else c.surfaceVariant.copy(alpha = .55f)) {
            Row(Modifier.padding(16.dp),verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(option.title,style = MaterialTheme.typography.titleMedium,fontWeight = FontWeight.Bold)
                    Text(when (option) {
                        Profile.SAVER -> "Отключает движение клавиш и панелей, реже обновляет подсказки."
                        Profile.NORMAL -> "Все эффекты и быстрые подсказки. Частоту экрана выбирает система."
                        Profile.FAST -> "Буквы без дополнительных символов вводятся при касании. Мгновенный возврат клавиш, без переходов панелей. Запрашивает максимальную частоту экрана."
                    },style = MaterialTheme.typography.bodyMedium)
                }
                RadioButton(active,null,Modifier.padding(start = 12.dp))
            }
        }
    }
    Note("Система может ограничить частоту обновления для экономии заряда. Режим не меняет сохранённые настройки нажатий.")
}

@Composable
fun Editor.InputPage() {
    SectionTitle("Свайп-ввод")
    Group {
        Toggle("Вводить слова свайпом",glideEnabled,false)
        if (p[glideEnabled] == true) {
            Slide("Порог движения",glideThreshold,70,50..110,"% ширины",5)
            Toggle("Показывать след",traceVisible,true)
            if (p[traceVisible] != false) {
                Slide("Толщина следа",traceWidth,5,2..12)
                var editing by remember { mutableStateOf(false) }
                val tint = p[traceColor]?.let { Color(it) } ?: MaterialTheme.colorScheme.primary
                TextButton({ editing = true }) {
                    Box(Modifier.size(22.dp).background(tint,RoundedCornerShape(50)))
                    Text("  Цвет следа")
                }
                if (editing) ColorDialog("Цвет следа",tint,{ editing = false }) { color ->
                    change { if (color == null) remove(traceColor) else this[traceColor] = color }
                    editing = false
                }
            }
        }
    }
    Note("Ведите по буквам и отпустите палец. Между словами появится пробел. Для выбора другого варианта включите подсказки. При свайп-вводе обычная буква подтверждается при отпускании или следующем касании.")
    SectionTitle("Печать")
    Group {
        Toggle(8)
        Toggle(9)
        Toggle(5)
        Toggle(12)
        if (p.enabled(12)) Toggle(13)
        Toggle(6)
    }
    Note("Для отмены автоисправления сразу нажмите удаление. Подсказки учитывают текст в этом поле, история набора не сохраняется.")
    SectionTitle("Касания")
    Group {
        Slide("Удержание",holdTime,370,200..800,"мс",10)
        Slide("Скорость удаления",deleteSpeed,100,50..175,"%")
        Slide("Центр касания",touchOffset,1,-2..2)
    }
    Note("Палец ложится ниже буквы — сдвиньте вправо. Если выше — влево.")
    SectionTitle("Буфер обмена")
    Group {
        Toggle(7)
        if (p.enabled(7)) Toggle(10)
    }
    Note("История хранится на устройстве до удаления. Подсказка доступна две минуты. Копии с системной меткой конфиденциальности пропускаются.")
    SectionTitle("Жесты")
    Group {
        Toggle("Смена языка по пробелу",spaceSwitch,true)
        Toggle("Курсор по пробелу",spaceCursor,true)
        if (p[spaceCursor] != false) Slide("Шаг курсора",cursorStep,13,7..28)
        Toggle("Удалять слова свайпом",wordErase,true)
    }
    Note("Смахните по пробелу для смены языка. Удерживайте и ведите для перемещения курсора. Смахните влево от удаления, чтобы стереть несколько слов.")
}

@Composable
fun Editor.WordPage() {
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
    val words = p[personalWords].orEmpty()
    var word by remember { mutableStateOf("") }
    OutlinedTextField(word, { word = it.filter(Char::isLetter).take(64) },
        Modifier.fillMaxWidth(),singleLine = true,label = { Text("Новое слово") })
    Button({
        val value = word
        change { this[personalWords] = this[personalWords].orEmpty() + value }
        word = ""
    }, enabled = word.isNotBlank() && words.none { it.equals(word,true) }) { Text("Добавить") }
    words.sorted().forEach { item ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(item,Modifier.weight(1f))
            TextButton({ change { this[personalWords] = this[personalWords].orEmpty() - item } }) {
                Text("Удалить")
            }
        }
    }
    HorizontalDivider()
    Note("Частотные словари · Robyn Speer, wordfreq 3.1.1 · CC BY-SA 4.0. По 20 000 слов на язык. Источники и лицензия в assets/words.json.")
}
