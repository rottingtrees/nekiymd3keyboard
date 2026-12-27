package dev.neki

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.MotionEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.core.view.WindowCompat
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.*
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    var revealOrigin: Pair<Float,Float>? = null
        private set

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP) revealOrigin = event.rawX to event.rawY
        return super.dispatchTouchEvent(event)
    }

    private var selected by mutableStateOf(false)
    private var enabled by mutableStateOf(false)

    override fun onResume() {
        super.onResume()
        val manager = getSystemService(InputMethodManager::class.java)!!
        enabled = manager.enabledInputMethodList.any { it.packageName == packageName }
        val name = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        selected = name?.let { ComponentName.unflattenFromString(it)?.packageName == packageName } == true
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge()
        setContent {
            val saved by store.data.collectAsState(initial = null)
            saved?.let { p ->
                NekiTheme(p) {
                    val light = MaterialTheme.colorScheme.background.luminance() > .5f
                    SideEffect {
                        WindowCompat.getInsetsController(window,window.decorView).apply {
                            isAppearanceLightStatusBars = light
                            isAppearanceLightNavigationBars = light
                        }
                    }
                    Studio(p,selected,enabled)
                }
            }
        }
    }
}

enum class Page(val title: String, val icon: Int, val subtitle: String, val preview: Boolean = false) {
    COLORS("Оформление", R.drawable.ic_palette, "Цвета и фон", true),
    KEYS("Клавиши", R.drawable.ic_keyboard, "Форма и размер", true),
    FONTS("Шрифты", R.drawable.ic_text, "Буквы и символы", true),
    PRESS("Нажатия", R.drawable.ic_press, "Свет и движение", true),
    THEMES("Мои темы", R.drawable.ic_folder, "Сохранить и открыть", true),
    SPEED("Скорость", R.drawable.ic_speed, "Режим работы"),
    INPUT("Ввод", R.drawable.ic_settings, "Жесты и подсказки"),
    LANGUAGES("Языки", R.drawable.ic_globe, "Порядок и раскладки"),
    WORDS("Словарь", R.drawable.ic_words, "Слова и коллекции"),
    TOOLS("Панель", R.drawable.ic_panel, "Инструменты и режимы"),
    BACKUP("Перенос", R.drawable.ic_backup, "Резервная копия"),
    DIAGNOSTICS("Диагностика", R.drawable.ic_diagnostics, "Журнал сбоев")
}

class Editor(val ctx: Context, val p: Preferences, val scope: CoroutineScope,
             private val reveal: ThemeReveal,
             private val editDraft: ((MutablePreferences.() -> Unit) -> Unit)? = null) {
    fun applyTheme(block: MutablePreferences.() -> Unit) {
        val result = p.toMutablePreferences().apply(block)
        if (result == p) return
        if (editDraft == null && p.animateTheme) reveal.capture((ctx as? MainActivity)?.revealOrigin)
        change(block)
    }
    var draft by mutableStateOf(p)
    fun change(block: MutablePreferences.() -> Unit) {
        if (editDraft != null) editDraft.invoke(block)
        else scope.launch { ctx.store.edit { it.block() } }
    }
    fun <T> save(k: Preferences.Key<T>, value: T) = change { this[k] = value }
    fun message(value: String) = Toast.makeText(ctx,value,Toast.LENGTH_LONG).show()
}

@Composable
private fun Studio(p: Preferences, selected: Boolean, enabled: Boolean) {
    var page by rememberSaveable { mutableStateOf<Page?>(null) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val reveal = remember(view) { ThemeReveal(view) }
    val history = remember { ThemeHistory(p) }
    DisposableEffect(reveal) { onDispose { reveal.clear() } }
    LaunchedEffect(p) {
        history.record(p)
        reveal.play()
    }
    val editor = remember(p,ctx,reveal) { Editor(ctx,p,scope,reveal) }
    var search by remember { mutableStateOf<SettingHit?>(null) }
    val section = page
    var navigated by remember { mutableStateOf(false) }
    val arrival = remember(section) { Animatable(if (navigated && p[animations] != false) 0f else 1f) }
    LaunchedEffect(arrival) {
        navigated = true
        if (arrival.value < 1f) arrival.animateTo(1f,tween(210))
    }
    val entrance = if (p[animations] == false || section == null) Modifier else Modifier.graphicsLayer {
        val remaining = 1f - arrival.value
        alpha = 1f - .35f * remaining
        translationX = (if (section == null) -14 else 18).dp.toPx() * remaining
    }
    var building by rememberSaveable { mutableStateOf(false) }
    if (building) {
        ThemeBuilder(editor,reveal) { building = false }
        return
    }
    BackHandler(section != null) { page = null }
    Surface(Modifier.fillMaxSize(),color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding()) {
            if (section == null) {
                Home(editor,selected,enabled,entrance,{ hit ->
                    search = hit.takeIf { it.anchor.isNotEmpty() }
                    page = hit.page
                }) { search = null; page = it }
                return@Column
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp,vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton({ page = null }) { Glyph(R.drawable.ic_back,"Назад") }
                Text(if (section.preview) "Студия тем" else section.title,
                    Modifier.weight(1f).padding(start = 12.dp),maxLines = 1,
                    style = MaterialTheme.typography.titleLarge,fontWeight = FontWeight.SemiBold)
                if (section.preview) {
                    SaveThemeButton(editor)
                    for (forward in listOf(false,true)) {
                        val enabledStep = if (forward) history.next != null else history.previous != null
                        IconButton({
                            val target = history.step(forward)
                            editor.applyTheme { ThemeFiles.apply(this,target) }
                        },enabled = enabledStep) {
                            Icon(painterResource(if (forward) R.drawable.ic_redo else R.drawable.ic_undo),
                                if (forward) "Повторить изменение" else "Отменить изменение")
                        }
                    }
                }
            }
            if (section.preview) {
                val tabs = Page.entries.filter { it.preview }
                val active = tabs.indexOf(section)
                ScrollableTabRow(selectedTabIndex = active,edgePadding = 4.dp) {
                    tabs.forEach { tab ->
                        Tab(section == tab,{ search = null; page = tab },text = { Text(tab.title,maxLines = 1) })
                    }
                }
            }
            if (section.preview) {
                val available = LocalConfiguration.current.screenHeightDp.dp - 110.dp -
                    with(LocalDensity.current) { WindowInsets.ime.getBottom(this).toDp() }
                if (available > 120.dp) LivePreview(editor.draft,available * .46f)
            }
            key(section) {
                Column(Modifier.fillMaxWidth().weight(1f).then(entrance).verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp,vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val target = remember(search) { search?.let(::SearchDestination) }
                    CompositionLocalProvider(LocalSearch provides target) {
                        SearchArrival()
                        with(editor) {
                            if (section == Page.COLORS || section == Page.THEMES) {
                                FilledTonalButton({ building = true },Modifier.fillMaxWidth()) {
                                    Glyph(R.drawable.ic_palette)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Конструктор тем",Modifier.searchAnchor("Конструктор тем"))
                                }
                            }
                            when (section) {
                                Page.COLORS -> ColorEditor()
                                Page.KEYS -> KeyEditor()
                                Page.PRESS -> MotionEditor()
                                Page.THEMES -> ThemeShelf()
                                Page.FONTS -> FontsPage()
                                Page.SPEED -> PerformancePage()
                                Page.INPUT -> InputPage()
                                Page.LANGUAGES -> LanguagePage()
                                Page.WORDS -> WordPage()
                                Page.TOOLS -> ToolbarEditor()
                                Page.BACKUP -> BackupPage()
                                Page.DIAGNOSTICS -> DiagnosticsPage()
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
    }
}

@Composable
fun Glyph(id: Int, label: String? = null, color: Color = LocalContentColor.current) {
    Icon(painterResource(id),label,Modifier.size(23.dp),tint = color)
}

@Composable
private fun Home(editor: Editor, selected: Boolean, enabled: Boolean, modifier: Modifier, found: (SettingHit) -> Unit, open: (Page) -> Unit) {
    val c = MaterialTheme.colorScheme
    val ctx = editor.ctx
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.neki),null,Modifier.size(46.dp))
            Text("Neki", Modifier.weight(1f).padding(start = 10.dp),
                style = MaterialTheme.typography.headlineLarge,fontWeight = FontWeight.Bold)
            SearchSettings(found)
            VersionBadge()
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp))
            .background(Brush.linearGradient(listOf(c.primaryContainer,c.tertiaryContainer)))
            .padding(18.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(38.dp).background(c.primary,RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center) {
                    Glyph(if (selected) R.drawable.ic_done else R.drawable.ic_keyboard,color = c.onPrimary)
                }
                Text(if (selected) "Neki активна" else if (enabled) "Выберите Neki" else "Подключите Neki",
                    Modifier.weight(1f).padding(start = 12.dp),color = c.onPrimaryContainer,
                    style = MaterialTheme.typography.titleLarge,fontWeight = FontWeight.SemiBold)
            }
            if (!enabled) {
                Text("История буфера хранится на устройстве. Её можно отключить в разделе «Ввод».",
                    color = c.onPrimaryContainer, style = MaterialTheme.typography.bodyMedium)
                Button({ ctx.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) },
                    Modifier.fillMaxWidth()) { Text("Включить клавиатуру в настройках") }
            }
            if (!selected) {
                FilledTonalButton({ ctx.getSystemService(InputMethodManager::class.java)!!.showInputMethodPicker() },
                    Modifier.fillMaxWidth()) { Text("Выбрать способ ввода") }
            }
            TestEditor()
        }
        Text("Моя клавиатура",style = MaterialTheme.typography.titleLarge,fontWeight = FontWeight.SemiBold)
        val groups = listOf(
            listOf(Page.COLORS,Page.KEYS,Page.FONTS,Page.PRESS,Page.THEMES,Page.SPEED),
            listOf(Page.INPUT,Page.WORDS,Page.TOOLS,Page.LANGUAGES),
            listOf(Page.BACKUP,Page.DIAGNOSTICS)
        )
        groups.forEachIndexed { group, pages ->
            if (group > 0) SectionTitle(if (group == 1) "Набор текста" else "Данные и поддержка")
            Column(Modifier.clip(RoundedCornerShape(28.dp)),verticalArrangement = Arrangement.spacedBy(3.dp)) {
                for (pair in pages.chunked(2)) {
                    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        pair.forEach { section ->
                            val featured = section == Page.COLORS || section == Page.THEMES
                            Surface(onClick = { open(section) },modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp),
                                color = if (featured) c.secondaryContainer else c.surfaceContainerHigh) {
                                Column(Modifier.padding(12.dp),verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.size(38.dp).background(
                                            if (featured) c.secondary else c.primaryContainer,
                                            RoundedCornerShape(if (featured) 50 else 14)),
                                            contentAlignment = Alignment.Center) {
                                            Glyph(section.icon,color = if (featured) c.onSecondary else c.onPrimaryContainer)
                                        }
                                        Spacer(Modifier.weight(1f))
                                        Glyph(R.drawable.ic_chevron,color = c.onSurfaceVariant)
                                    }
                                    Text(section.title,style = MaterialTheme.typography.titleMedium,fontWeight = FontWeight.Bold)
                                    Text(if (section == Page.SPEED) editor.p.profile().title else section.subtitle,
                                        color = c.onSurfaceVariant,style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (selected) {
            OutlinedButton({ ctx.getSystemService(InputMethodManager::class.java)!!.showInputMethodPicker() },
                Modifier.fillMaxWidth()) { Text("Выбрать способ ввода") }
        }
        editor.SavedCards(manage = false)
        editor.Gallery()
        SectionTitle("Быстрая смена темы")
        editor.DesignRow()
        OutlinedButton({ ctx.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) },
            Modifier.fillMaxWidth()) { Text("Системные настройки клавиатур") }
    }
}

@Composable
private fun TestEditor() {
    val c = MaterialTheme.colorScheme
    var test by remember { mutableStateOf("") }
    OutlinedTextField(test,{ test = it }, Modifier.fillMaxWidth(),maxLines = 3,
        shape = RoundedCornerShape(18.dp), placeholder = { Text("Попробуйте ввод") },
        leadingIcon = { Glyph(R.drawable.ic_keyboard) },
        trailingIcon = if (test.isEmpty()) null else ({
            IconButton({ test = "" }) { Glyph(R.drawable.ic_close,"Очистить") }
        }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = c.surface,unfocusedContainerColor = c.surface,
            unfocusedBorderColor = Color.Transparent))
}

@Composable
fun SectionTitle(title: String) {
    Text(title,Modifier.searchAnchor(title).padding(top = 6.dp,start = 2.dp),color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.titleMedium,fontWeight = FontWeight.Bold)
}

@Composable
fun Note(text: String) {
    Text(text,Modifier.padding(horizontal = 4.dp),color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium)
}

@Composable
fun Group(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(),shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .46f)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),content = content)
    }
}

@Composable
fun Editor.Toggle(index: Int) = Toggle(flags[index],booleanPreferencesKey(flags[index]),p.enabled(index))

@Composable
fun Editor.Toggle(label: String,k: Preferences.Key<Boolean>,default: Boolean) {
    val value = p[k] ?: default
    Row(Modifier.fillMaxWidth().searchAnchor(label).heightIn(min = 48.dp)
        .toggleable(value, role = Role.Switch, onValueChange = { save(k,it) }),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f).padding(end = 10.dp))
        Switch(value,onCheckedChange = null,thumbContent = if (value) ({
            Icon(painterResource(R.drawable.ic_done),null,Modifier.size(16.dp))
        }) else null)
    }
}

@Composable
fun Editor.Slide(title: String,k: Preferences.Key<Int>,default: Int,range: IntRange,unit: String = "dp",
                 step: Int = 1, after: (MutablePreferences.() -> Unit)? = null) {
    val value = p[k] ?: default
    var current by remember(k,value) { mutableIntStateOf(value) }
    val anchor = when (k) {
        actionRadius -> "Скругление служебных клавиш"
        backgroundStrength -> "Интенсивность живого фона"
        else -> title
    }
    Row(Modifier.searchAnchor(anchor),verticalAlignment = Alignment.CenterVertically) {
        Text(title,Modifier.weight(1f))
        Text("$current $unit",color = MaterialTheme.colorScheme.primary,style = MaterialTheme.typography.labelLarge)
    }
    Slider(current.toFloat(), {
        val next = ((it / step).roundToInt() * step).coerceIn(range)
        if (current != next) {
            current = next
            draft = p.toMutablePreferences().apply { this[k] = next; after?.invoke(this) }
        }
    },valueRange = range.first.toFloat()..range.last.toFloat(),
        onValueChangeFinished = { change { this[k] = current; after?.invoke(this) } })
}

@Composable
fun Options(labels: List<String>, selected: Int,choose: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed { i, label ->
            FilterChip(selected == i, { choose(i) }, { Text(label) }, shape = RoundedCornerShape(50))
        }
    }
}
