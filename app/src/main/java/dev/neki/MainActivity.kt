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
        Column(Modifier.fillMaxSize().background(c.background).safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Neki", color = c.primary, style = MaterialTheme.typography.displayLarge)
            Surface(shape = RoundedCornerShape(32.dp), color = c.primaryContainer) {
                Column(Modifier.padding(18.dp)) {
                    Text("Начало работы", style = MaterialTheme.typography.headlineSmall)
                    Text("История хранит скопированный текст локально до удаления. Её можно отключить ниже.")
                    Button({ startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) },
                        Modifier.fillMaxWidth()) { Text("Включить клавиатуру в настройках") }
                    FilledTonalButton({ getSystemService(InputMethodManager::class.java)!!.showInputMethodPicker() },
                        Modifier.fillMaxWidth()) { Text("Выбрать способ ввода") }
                }
            }
            var test by remember { mutableStateOf("") }
            OutlinedTextField(test, { test = it }, Modifier.fillMaxWidth(),
                label = { Text("Попробуйте ввод") })
            Text("Оформление", style = MaterialTheme.typography.headlineMedium, color = c.onBackground)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Система","Светлая","Тёмная","AMOLED").forEachIndexed { i, title ->
                    FilterChip((p[mode] ?: 0) == i, { save(mode,i) }, { Text(title) })
                }
            }
            flags.forEachIndexed { i, title ->
                if (i != 0 || Build.VERSION.SDK_INT >= 31) {
                    Surface(shape = RoundedCornerShape(22.dp), color = c.surfaceVariant) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(title, Modifier.weight(1f))
                            Switch(p.enabled(i), { save(booleanPreferencesKey(title), it) })
                        }
                    }
                }
                if (i == 0 && (!p.enabled(0) || Build.VERSION.SDK_INT < 31)) {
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
            var size by remember { mutableFloatStateOf((p[height] ?: DEFAULT_ROW_HEIGHT).toFloat()) }
            Text("Высота ряда · ${size.toInt()} dp", color = c.onBackground)
            Slider(size, { size = it }, valueRange = 40f..68f,
                onValueChangeFinished = { save(height,size.toInt()) })
            var offset by remember { mutableIntStateOf(p[touchOffset] ?: 1) }
            val direction = when {
                offset < 0 -> "выше на ${-offset} dp"
                offset > 0 -> "ниже на $offset dp"
                else -> "по центру"
            }
            Text("Центр касания · $direction", color = c.onBackground)
            Text("Если палец ложится ниже буквы, сдвиньте ползунок вправо. Если выше — влево.",
                style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            Slider(offset.toFloat(), { offset = kotlin.math.round(it).toInt() },
                valueRange = -2f..2f, steps = 3,
                onValueChangeFinished = { save(touchOffset, offset) })
            Text("Смахните по пробелу для смены языка. Удерживайте и ведите для перемещения курсора. Смахните от ⌫ влево для удаления слов.", color = c.onBackground)
        }
    }
}
