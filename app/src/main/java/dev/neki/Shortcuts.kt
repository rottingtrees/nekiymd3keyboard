package dev.neki

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.intPreferencesKey

internal enum class UpAction(val title: String) {
    NONE("Нет"), SELECT("Выделять движением вбок"), EDIT("Правка текста"),
    CLIPS("Буфер обмена"), EMOJI("Эмодзи"), SYMBOLS("Символы"), MACROS("Шаблоны"),
    LANGUAGE("Сменить язык"), UNDO("Отменить"), REDO("Повторить"),
    HOME("Начало строки"), END("Конец строки"), HIDE("Скрыть клавиатуру")
}

internal enum class Shortcut(val title: String) {
    SHIFT("Shift"), GLOBE("Глобус"), SPACE("Пробел"), DELETE("Удаление"), ENTER("Ввод");
    val key = intPreferencesKey("up.$name")
    fun action(p: Preferences) = UpAction.entries.getOrNull(p[key] ?: 0) ?: UpAction.NONE
}

@Composable
internal fun Editor.ShortcutSettings() {
    SectionTitle("Свайп вверх")
    var editing by remember { mutableStateOf<Shortcut?>(null) }
    Group {
        Shortcut.entries.forEach { key ->
            TextButton({ editing = key },Modifier.fillMaxWidth().searchAnchor("Свайп вверх · "+key.title)) {
                Text(key.title,Modifier.weight(1f))
                Text(key.action(p).title)
            }
        }
        TextButton({ change { Shortcut.entries.forEach { remove(it.key) } } }) { Text("Отключить все") }
    }
    Note("Проведите от клавиши вверх. Для выделения затем ведите влево или вправо, не отрывая палец. Отмена и повтор зависят от приложения.")
    editing?.let { key ->
        AlertDialog(onDismissRequest = { editing = null },title = { Text("Вверх · " + key.title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (action in UpAction.entries) {
                        TextButton({ save(key.key,action.ordinal); editing = null },Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(key.action(p) == action,null)
                                Text(action.title,Modifier.padding(start = 10.dp))
                            }
                        }
                    }
                }
            },confirmButton = { TextButton({ editing = null }) { Text("Закрыть") } })
    }
}
