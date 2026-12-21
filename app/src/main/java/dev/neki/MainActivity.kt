package dev.neki

import android.content.*
import android.view.inputmethod.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.launch
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.platform.LocalContext
import com.google.android.material.color.utilities.Scheme

@Composable
fun Neki(content: @Composable (Preferences) -> Unit) {
    val ctx = LocalContext.current
    val prefs by ctx.store.data.collectAsState(initial = null)
    val p = prefs ?: return
    val dark = when (p[mode]) {
        1 -> false
        2, 3 -> true
        else -> isSystemInDarkTheme()
    }
    val base = p[seed] ?: 0xff6556ba.toInt()
    val colors = if (Build.VERSION.SDK_INT >= 31 && p.enabled(0)) {
        if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
    } else remember(base, dark) {
        val s = if (dark) Scheme.dark(base) else Scheme.light(base)
        val defaults = if (dark) darkColorScheme() else lightColorScheme()
        defaults.copy(
            primary = Color(s.primary),
            onPrimary = Color(s.onPrimary),
            primaryContainer = Color(s.primaryContainer),
            onPrimaryContainer = Color(s.onPrimaryContainer),
            secondary = Color(s.secondary),
            onSecondary = Color(s.onSecondary),
            secondaryContainer = Color(s.secondaryContainer),
            onSecondaryContainer = Color(s.onSecondaryContainer),
            tertiary = Color(s.tertiary),
            onTertiary = Color(s.onTertiary),
            tertiaryContainer = Color(s.tertiaryContainer),
            onTertiaryContainer = Color(s.onTertiaryContainer),
            error = Color(s.error),
            onError = Color(s.onError),
            errorContainer = Color(s.errorContainer),
            onErrorContainer = Color(s.onErrorContainer),
            background = Color(s.background),
            onBackground = Color(s.onBackground),
            surface = Color(s.surface),
            onSurface = Color(s.onSurface),
            surfaceVariant = Color(s.surfaceVariant),
            onSurfaceVariant = Color(s.onSurfaceVariant),
            outline = Color(s.outline),
            outlineVariant = Color(s.outlineVariant),
            inversePrimary = Color(s.inversePrimary),
            inverseSurface = Color(s.inverseSurface),
            inverseOnSurface = Color(s.inverseOnSurface),
            scrim = Color(s.scrim),
            surfaceTint = Color(s.primary),
            surfaceContainer = Color(s.surfaceVariant),
            surfaceContainerHigh = Color(s.secondaryContainer),
            surfaceContainerHighest = Color(s.surfaceVariant)
        )
    }
    MaterialTheme(colorScheme = if (p[mode] == 3) colors.copy(
        background = Color.Black, surface = Color.Black) else colors) { content(p) }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContent { Neki { SettingsScreen(it) } }
    }

    @Composable
    private fun SettingsScreen(p: Preferences) {
        val scope = rememberCoroutineScope()
        fun <T> save(k: Preferences.Key<T>, value: T) {
            scope.launch { store.edit { it[k] = value } }
        }
        val c = MaterialTheme.colorScheme
        var page by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
        Surface(Modifier.fillMaxSize(), color = c.background) {
            Column(Modifier.safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Neki", Modifier.weight(1f), color = c.primary, style = MaterialTheme.typography.displaySmall)
                    Text("1.4", color = c.onSurfaceVariant, style = MaterialTheme.typography.titleMedium)
                }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Начало","Вид","Ввод","Словарь").forEachIndexed { index, name ->
                        Surface(onClick = { page = index }, shape = RoundedCornerShape(50),
                            color = if (page == index) c.primary else c.surfaceVariant) {
                            Text(name, Modifier.padding(horizontal = 14.dp, vertical = 11.dp))
                        }
                    }
                }
                key(page) {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        @Composable
                        fun toggle(index: Int) {
                            val title = flags[index]
                            Surface(shape = RoundedCornerShape(20.dp), color = c.surfaceVariant) {
                                Row(Modifier.padding(horizontal = 16.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(title, Modifier.weight(1f))
                                    Switch(p.enabled(index), { save(booleanPreferencesKey(title), it) })
                                }
                            }
                        }
                        when (page) {
                            0 -> {
                                Surface(shape = RoundedCornerShape(30.dp), color = c.primaryContainer) {
                                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("Начало работы", style = MaterialTheme.typography.headlineSmall)
                                        Text("Скопированный текст хранится на устройстве до удаления. Историю можно отключить в разделе «Ввод».")
                                        Button({ startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) },
                                            Modifier.fillMaxWidth()) { Text("Включить клавиатуру в настройках") }
                                        FilledTonalButton({ getSystemService(InputMethodManager::class.java)!!.showInputMethodPicker() },
                                            Modifier.fillMaxWidth()) { Text("Выбрать способ ввода") }
                                    }
                                }
                                var test by remember { mutableStateOf("") }
                                OutlinedTextField(test, { test = it }, Modifier.fillMaxWidth(),
                                    label = { Text("Попробуйте ввод") })
                                Heading("Жесты")
                                Text("Смахните по пробелу для смены языка. Удерживайте и ведите для перемещения курсора.")
                                Text("Удерживайте удаление для повтора или ведите влево, чтобы удалить несколько слов.")
                                Text("Чтобы вернуть слово после автоисправления, сразу нажмите удаление.")
                            }
                            1 -> {
                                var live by remember(p) { mutableStateOf(p) }
                                KeyHost(live) { Preview(live) }
                                @Composable
                                fun adjust(title: String, k: Preferences.Key<Int>, default: Int, range: IntRange, unit: String) {
                                    SettingSlider(title, p[k] ?: default, range, unit, {
                                        live = live.toMutablePreferences().apply { this[k] = it }
                                    }) { save(k,it) }
                                }
                                adjust("Высота ряда",height,DEFAULT_ROW_HEIGHT,40..68,"dp")
                                adjust("Скругление",radius,32,0..50,"%")
                                adjust("Расстояние",spacing,3,0..8,"dp")
                                adjust("Размер букв",keyFont,21,16..26,"sp")
                                adjust("Отступ над навигацией",bottomSpace,6,0..48,"dp")
                                toggle(11)
                                toggle(1)
                                toggle(2)
                                Heading("Палитра")
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("Система","Светлая","Тёмная","AMOLED").forEachIndexed { i, title ->
                                        FilterChip((p[mode] ?: 0) == i, { save(mode,i) }, { Text(title) })
                                    }
                                }
                                if (Build.VERSION.SDK_INT >= 31) toggle(0)
                                if (!p.enabled(0) || Build.VERSION.SDK_INT < 31) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        listOf("6556BA","00796B","BE355F","A45214","1266BC").forEach {
                                            val argb = android.graphics.Color.parseColor("#" + it)
                                            Box(Modifier.size(42.dp).background(Color(argb), RoundedCornerShape(50))
                                                .clickable { save(seed,argb) })
                                        }
                                    }
                                    var hex by remember(p[seed]) { mutableStateOf("%06X".format((p[seed] ?: 0x6556BA) and 0xffffff)) }
                                    OutlinedTextField(hex, {
                                        hex = it.removePrefix("#").filter { ch -> ch.digitToIntOrNull(16) != null }.take(6)
                                        if (hex.length == 6) save(seed, hex.toInt(16) or 0xff000000.toInt())
                                    }, label = { Text("Цвет · RRGGBB") })
                                }
                            }
                            2 -> {
                                Heading("Печать")
                                toggle(8)
                                toggle(9)
                                toggle(5)
                                toggle(12)
                                if (p.enabled(12)) {
                                    toggle(13)
                                    Text("Варианты продолжения зависят от предыдущих слов в этом поле. Введённые фразы не сохраняются.")
                                }
                                toggle(6)
                                Text("Явные опечатки исправляются по пробелу. Другие варианты можно выбрать на панели.")
                                Heading("Касания")
                                SettingSlider("Удержание", p[holdTime] ?: 370, 200..800, "мс") { save(holdTime,it) }
                                SettingSlider("Скорость удаления", p[deleteSpeed] ?: 100, 50..175, "%") { save(deleteSpeed,it) }
                                SettingSlider("Центр касания", p[touchOffset] ?: 1, -2..2, "dp") { save(touchOffset,it) }
                                Text("Палец ложится ниже буквы — сдвиньте вправо. Если выше — влево.")
                                toggle(3)
                                if (p.enabled(3)) SettingSlider("Сила вибрации",p[strength] ?: 35,1..100,"%") { save(strength,it) }
                                toggle(4)
                                Heading("Буфер обмена")
                                toggle(7)
                                if (p.enabled(7)) {
                                    toggle(10)
                                    Text("Подсказка доступна две минуты. Конфиденциальные копии с системной меткой пропускаются.")
                                }
                            }
                            3 -> {
                                Heading("Мои слова")
                                Text("Личные слова предлагаются первыми и защищены от автоисправления. Они остаются на устройстве.")
                                val words = p[personalWords].orEmpty()
                                var word by remember { mutableStateOf("") }
                                OutlinedTextField(word, { word = it.filter(Char::isLetter).take(64) },
                                    Modifier.fillMaxWidth(), singleLine = true, label = { Text("Новое слово") })
                                Button({
                                    val value = word
                                    scope.launch { store.edit { it[personalWords] = it[personalWords].orEmpty() + value } }
                                    word = ""
                                }, enabled = word.isNotBlank() && words.none { it.equals(word,true) }) {
                                    Text("Добавить")
                                }
                                words.sorted().forEach { item ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(item, Modifier.weight(1f))
                                        TextButton({ scope.launch {
                                            store.edit { it[personalWords] = it[personalWords].orEmpty() - item }
                                        } }) { Text("Удалить") }
                                    }
                                }
                                HorizontalDivider()
                                Text("Частотные словари · Robyn Speer, wordfreq 3.1.1 · CC BY-SA 4.0. По 10 000 слов на язык. Источники и лицензия в assets/words.json.",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Heading(name: String) {
    Text(name, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.headlineSmall)
}

@Composable
private fun SettingSlider(title: String, value: Int, range: IntRange, unit: String,
    preview: ((Int) -> Unit)? = null, save: (Int) -> Unit) {
    var current by remember(value) { mutableIntStateOf(value) }
    Column {
        Text("$title · $current $unit")
        Slider(current.toFloat(), {
            current = kotlin.math.round(it).toInt()
            preview?.invoke(current)
        }, valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = if (range.last - range.first <= 10) range.last - range.first - 1 else 0,
            onValueChangeFinished = { save(current) })
    }
}

@Composable
private fun Preview(p: Preferences) {
    var sample by remember { mutableStateOf("") }
    val size = (p[height] ?: DEFAULT_ROW_HEIGHT).dp
    fun type(value: String) { sample = (sample + value).takeLast(32) }
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.height(46.dp),contentAlignment = Alignment.CenterStart) {
            Text(sample.ifEmpty { "Предпросмотр · нажмите клавишу" }, maxLines = 1, color = MaterialTheme.colorScheme.primary)
        }
        if (p.enabled(2)) Row { "1234567890".forEach { Key(it.toString(),p,size,tap = ::type) } }
        var upper by remember { mutableStateOf(false) }
        russian.forEachIndexed { i, letters ->
            Row {
                if (i == 2) Key(if (upper) "⬆" else "⇧",p,size,1.18f,true) { upper = !upper }
                letters.forEachIndexed { j, ch ->
                    Key(if (upper) ch.uppercase() else ch.toString(),p,size,
                        alternatives = if (i == 0) "1234567890-"[j].toString() else "",tap = ::type)
                }
                if (i == 2) Key("⌫",p,size,1.18f,true) { sample = sample.dropLast(1) }
            }
        }
    }
}
