package dev.neki

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.launch
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp

@Composable
internal fun Editor.MacroSettings() {
    SectionTitle("Шаблоны и макросы")
    val items = remember(p[macroData]) { Macro.decode(p[macroData]) }
    var edit by remember { mutableStateOf<Macro?>(null) }
    var remove by remember { mutableStateOf<Macro?>(null) }
    var expanded by remember { mutableStateOf(false) }
    Group {
        Toggle("Вычисления в подсказках",calculate,true)
        if (p[calculate] != false) {
            Toggle("Вычислять по пробелу",calculateOnSpace,true)
            Note("После примера нажмите пробел для вставки ответа. Удаление сразу после замены возвращает пример. Повторный пробел оставит его как есть.")
        }
        if (p[calculate] != false) Note("√144, ∛27, 2^10, 5!, ln(e), log(100), log(2;8), root(3;27), sin(30°). Без ° углы в радианах. Удерживайте цифры для математических знаков.")
        Note("Наберите 4500−15% и нажмите на результат. Команда может быть обычным словом, например «спс», или начинаться с /. Слово нужно набрать целиком. Для списка команд со знаком / введите этот знак.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton({ edit = Macro("","","") },enabled = items.size < 100) {
                Glyph(R.drawable.ic_plus)
                Spacer(Modifier.width(6.dp))
                Text("Создать макрос",Modifier.searchAnchor("Создать макрос"))
            }
            if (items.isNotEmpty()) TextButton({ expanded = !expanded }) {
                Text(if (expanded) "Скрыть" else "Все · ${items.size}")
            }
        }
        if (expanded) {
            for ((category,list) in items.groupBy { it.category }.toSortedMap()) {
                SectionTitle(category.ifBlank { "Без категории" })
                for (item in list.sortedByDescending { it.pinned }) {
                    Text((if (item.pinned) "★ " else "") + item.command + " · " + item.name)
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton({ edit = item }) { Text("Изменить") }
                        TextButton({ edit = item.copy(command = "",pinned = false) },enabled = items.size < 100) { Text("Дублировать") }
                        TextButton({ remove = item }) { Text("Удалить") }
                    }
                }
            }
        }
    }
    remove?.let { item ->
        AlertDialog(onDismissRequest = { remove = null },title = { Text("Удалить ${item.command}?") },
            confirmButton = { TextButton({ save(macroData,Macro.encode(items-item)); remove = null }) { Text("Удалить") } },
            dismissButton = { TextButton({ remove = null }) { Text("Отмена") } })
    }
    edit?.let { original ->
        MacroDialog(original,items,{ edit = null }) { next ->
            save(macroData,Macro.encode(next))
            expanded = true
            edit = null
        }
    }
}

@Composable
private fun MacroDialog(original: Macro,items: List<Macro>,dismiss: () -> Unit,save: (List<Macro>) -> Unit) {
        var draft by remember(original) { mutableStateOf(original) }
        var value by remember(original) { mutableStateOf(TextFieldValue(original.body,TextRange(original.body.length))) }
        val candidate = draft.copy(command = draft.command.trim(),name = draft.name.trim(),category = draft.category.trim(),body = value.text)
        val error = if (items.any { it != original && it.command.equals(candidate.command,true) })
            "Команда уже используется" else candidate.error()
        AlertDialog(onDismissRequest = dismiss,title = { Text("Макрос") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(draft.name,{ draft = draft.copy(name = it) },singleLine = true,label = { Text("Название") })
                    OutlinedTextField(draft.command,{ draft = draft.copy(command = it) },
                        singleLine = true,label = { Text("Команда") },placeholder = { Text("спс или /спс") })
                    OutlinedTextField(value,{ value = it },minLines = 2,maxLines = 5,label = { Text("Текст шаблона") })
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        for (tag in listOf("{date}","{time}","{cursor}","{clipboard}","{random:1-100}")) {
                            TextButton({
                                val start = value.selection.min
                                value = TextFieldValue(value.text.replaceRange(start,value.selection.max,tag),TextRange(start+tag.length))
                            }) { Text(tag) }
                        }
                    }
                    Note("Дата, время, позиция курсора, текст буфера и случайное число. Буфер читается при нажатии на подсказку.")
                    OutlinedTextField(draft.category,{ draft = draft.copy(category = it) },singleLine = true,label = { Text("Категория") })
                    MacroOption("Закрепить",draft.pinned) { draft = draft.copy(pinned = it) }
                    MacroOption("Раскрывать по пробелу",draft.auto) { draft = draft.copy(auto = it) }
                    if (draft.auto) Note("После раскрытия нажмите удаление, чтобы вернуть команду.")
                    if (error != null) Text(error,color = MaterialTheme.colorScheme.error)
                }
            },confirmButton = {
                TextButton({
                    val next = if (original in items) items.map { if (it == original) candidate else it } else items + candidate
                    save(next)
                },enabled = error == null && (original in items || items.size < 100)) { Text("Сохранить") }
            },dismissButton = { TextButton(dismiss) { Text("Отмена") } })
}

// IME windows cannot host a focused text editor. Reuse the same dialog
// as the settings screen in a private activity, like ClipEditor.
internal fun Keyboard.editTemplate(command: String? = null) {
    if (!supportsMacros) return
    startActivity(Intent(this,TemplateEditor::class.java).putExtra("command",command)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

class TemplateEditor : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val command = intent.getStringExtra("command")
        setContent {
            val config by store.data.collectAsState(initial = null)
            val current = config ?: return@setContent
            val raw = current[macroData]
            val items = remember(raw) { Macro.decode(raw) }
            val original = if (command == null) Macro("","","") else items.find { it.command == command }
            val scope = rememberCoroutineScope()
            var saving by remember { mutableStateOf(false) }
            NekiTheme(current) {
                if (original == null) {
                    LaunchedEffect(Unit) { finish() }
                } else MacroDialog(original,items,{ if (!saving) finish() }) { next ->
                    if (!saving) {
                        saving = true
                        scope.launch {
                            val encoded = Macro.encode(next)
                            val result = store.edit { if (it[macroData] == raw) it[macroData] = encoded }
                            if (result[macroData] != encoded) android.widget.Toast.makeText(this@TemplateEditor,
                                "Список изменился. Откройте шаблон заново.",android.widget.Toast.LENGTH_SHORT).show()
                            finish()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MacroOption(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked,role = Role.Checkbox,onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked,null)
        Spacer(Modifier.width(10.dp))
        Text(label)
    }
}
