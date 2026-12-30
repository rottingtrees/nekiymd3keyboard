package dev.neki

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.MotionEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.rememberTextMeasurer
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
    val ms = LocalUiMotion.current
    val arrival = remember(section,ms) { Animatable(if (navigated && ms > 0) 0f else 1f) }
    LaunchedEffect(arrival) {
        navigated = true
        if (arrival.value < 1f) arrival.animateTo(1f,spatial(ms))
    }
    val entrance = if (ms == 0) Modifier else Modifier.graphicsLayer {
        val remaining = 1f - arrival.value
        alpha = 1f - .35f * remaining
        translationX = (if (section == null) -14 else 18).dp.toPx() * remaining
    }
    var building by rememberSaveable { mutableStateOf(false) }
    val pages = rememberSaveableStateHolder()
    var preview by rememberSaveable { mutableStateOf(true) }
    val homeScroll = rememberScrollState()
    if (building) {
        ThemeBuilder(editor,reveal) { building = false }
        return
    }
    BackHandler(section != null) { page = null }
    Surface(Modifier.fillMaxSize(),color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding()) {
            if (section == null) {
                Home(editor,selected,enabled,entrance,homeScroll,{ hit ->
                    // A direct search target overrides a previously restored sub-tab.
                    pages.removeState(hit.page.name)
                    search = hit.takeIf { it.anchor.isNotEmpty() }
                    page = hit.page
                }) { search = null; page = it }
                return@Column
            }
            var tabWidth by remember { mutableIntStateOf(0) }
            val tabs = remember { Page.entries.filter { it.preview } }
            val compactTabs = if (section.preview) {
                val measure = rememberTextMeasurer()
                val label = MaterialTheme.typography.labelLarge
                val density = LocalDensity.current
                val needed = with(density) {
                    // Include every icon, inset and gap. Budget the longest label so
                    // switching tabs never moves the title between the two rows.
                    tabs.size * (23.dp.roundToPx() + 2 * 9.dp.roundToPx()) +
                        (tabs.size - 1) * 3.dp.roundToPx() + 6.dp.roundToPx() +
                        tabs.maxOf { measure.measure(it.title,label,softWrap = false).size.width }
                }
                tabWidth < needed
            } else false
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp,vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton({ page = null }) { Glyph(R.drawable.ic_back,"Назад") }
                val title = if (section.preview && !compactTabs) "Студия тем" else section.title
                val heading = Modifier.weight(1f).padding(start = 10.dp)
                if (compactTabs && ms > 0) {
                    AnimatedContent(title,heading,transitionSpec = {
                        (slideInVertically(spatial(ms,true)) { it / 3 } + fadeIn(tween(ms))) togetherWith
                            (slideOutVertically(tween(ms/2)) { -it / 3 } + fadeOut(tween(ms/2)))
                    },label = "studio title") { Text(it,style = MaterialTheme.typography.titleLarge) }
                } else Text(title,heading,style = MaterialTheme.typography.titleLarge)
                if (section.preview) {
                    PreviewToggle(preview) { preview = !preview }
                    SaveThemeButton(editor)
                }
            }
            if (section.preview) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp),verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).onSizeChanged { tabWidth = it.width }) {
                        Choices(tabs.map { it.title },tabs.indexOf(section),tabs.map { it.icon },compactTabs) {
                            search = null
                            page = tabs[it]
                        }
                    }
                    for (forward in listOf(false,true)) {
                        val enabledStep = if (forward) history.next != null else history.previous != null
                        IconButton({
                            val target = history.step(forward)
                            editor.applyTheme { ThemeFiles.apply(this,target) }
                        },enabled = enabledStep) {
                            Glyph(if (forward) R.drawable.ic_redo else R.drawable.ic_undo,
                                if (forward) "Повторить изменение" else "Отменить изменение")
                        }
                    }
                }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val limit = (maxHeight*.42f).coerceAtMost(320.dp)
                    if (limit >= 68.dp) PreviewSpace(preview) { LivePreview(editor.draft,limit) }
                }
            }
            pages.SaveableStateProvider(section.name) {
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
private fun Home(editor: Editor, selected: Boolean, enabled: Boolean, modifier: Modifier, scroll: ScrollState, found: (SettingHit) -> Unit, open: (Page) -> Unit) {
    val c = MaterialTheme.colorScheme
    val ctx = editor.ctx
    Column(modifier.fillMaxWidth().verticalScroll(scroll).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.neki),null,Modifier.size(46.dp))
            Text("Neki", Modifier.weight(1f).padding(start = 10.dp).horizontalScroll(rememberScrollState()),maxLines = 1,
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
        SectionTitle("Моя клавиатура")
        StudioEntry(open)
        Column(Modifier.clip(MaterialTheme.shapes.extraLarge),verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SettingRow(Page.SPEED.title,Page.SPEED.icon,editor.p.profile().title) { open(Page.SPEED) }
        }
        val groups = listOf(
            "Набор текста" to listOf(Page.INPUT,Page.WORDS,Page.LANGUAGES,Page.TOOLS),
            "Данные и поддержка" to listOf(Page.BACKUP,Page.DIAGNOSTICS)
        )
        for ((title,sections) in groups) {
            SectionTitle(title)
            Column(Modifier.clip(MaterialTheme.shapes.extraLarge),verticalArrangement = Arrangement.spacedBy(3.dp)) {
                sections.forEach { section ->
                    SettingRow(section.title,section.icon,section.subtitle) { open(section) }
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
internal fun PreviewToggle(shown: Boolean,click: () -> Unit) {
    FilledTonalIconToggleButton(checked = shown,onCheckedChange = { click() }) {
        Glyph(R.drawable.ic_keyboard,if (shown) "Свернуть предпросмотр" else "Показать предпросмотр")
    }
}

@Composable
private fun StudioEntry(open: (Page) -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.clip(MaterialTheme.shapes.extraLarge),verticalArrangement = Arrangement.spacedBy(3.dp)) {
        val entryTouch = remember { MutableInteractionSource() }
        Surface(onClick = { open(Page.COLORS) },modifier = Modifier.respond(entryTouch),interactionSource = entryTouch,color = c.primaryContainer,shape = MaterialTheme.shapes.extraSmall) {
            Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(44.dp).background(c.primary,RoundedCornerShape(18.dp,8.dp,18.dp,8.dp)),
                    contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_palette,color = c.onPrimary) }
                Column(Modifier.weight(1f)) {
                    Text("Студия тем",style = MaterialTheme.typography.titleLarge)
                    Text("Оформление",style = MaterialTheme.typography.bodyMedium)
                }
                Glyph(R.drawable.ic_chevron)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = if (maxWidth < lineSpace(MaterialTheme.typography.labelLarge)*12) 1 else 2
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                for (pair in Page.entries.filter { it.preview && it != Page.COLORS }.chunked(columns)) {
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        pair.forEach { tab ->
                            val source = remember { MutableInteractionSource() }
                            Surface(onClick = { open(tab) },modifier = Modifier.weight(1f).fillMaxHeight().respond(source),
                                shape = MaterialTheme.shapes.extraSmall,color = c.secondaryContainer,interactionSource = source) {
                                Row(Modifier.padding(horizontal = 12.dp,vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Glyph(tab.icon)
                                    Text(tab.title,style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TestEditor() {
    var test by remember { mutableStateOf("") }
    NekiField(test,{ test = it },"Попробуйте ввод",3) { Glyph(R.drawable.ic_keyboard) }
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
    Surface(Modifier.fillMaxWidth(),shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),content = content)
    }
}

@Composable
fun Editor.Toggle(index: Int) = Toggle(flags[index],booleanPreferencesKey(flags[index]),p.enabled(index))

@Composable
fun Editor.Toggle(label: String,k: Preferences.Key<Boolean>,default: Boolean) {
    val value = p[k] ?: default
    val touch = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().searchAnchor(label).heightIn(min = 48.dp).respond(touch)
        .toggleable(value,interactionSource = touch,indication = LocalIndication.current,role = Role.Switch, onValueChange = { save(k,it) }),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f).padding(end = 10.dp),style = MaterialTheme.typography.bodyMedium)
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
        Text(title,Modifier.weight(1f),style = MaterialTheme.typography.bodyMedium)
        Surface(shape = MaterialTheme.shapes.small,color = MaterialTheme.colorScheme.secondaryContainer) {
            Text("$current $unit",Modifier.padding(horizontal = 9.dp,vertical = 3.dp),style = MaterialTheme.typography.labelLarge)
        }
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
    Choices(labels,selected,choose = choose)
}
