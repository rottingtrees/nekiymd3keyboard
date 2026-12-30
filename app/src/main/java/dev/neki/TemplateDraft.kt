package dev.neki

import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal class TemplateDraft(private val original: Macro?,category: String) {
    var value = original ?: Macro("","","",category)
        private set
    var field by mutableIntStateOf(0)
        private set
    private var saving = false
    val label get() = if (original == null) "Новый шаблон" else "Изменить шаблон"

    fun select(next: Int,text: String): String {
        value = when (field) {
            0 -> value.copy(name = text)
            1 -> value.copy(command = text)
            else -> value.copy(body = text)
        }
        field = next
        return when (next) {
            0 -> value.name
            1 -> value.command
            else -> value.body
        }
    }

    fun save(ime: Keyboard,text: String,done: () -> Unit) {
        if (saving || !ime.supportsMacros) return
        select(field,text)
        val item = value.copy(name = value.name.trim(),command = value.command.trim())
        fun message(s: String) = Toast.makeText(ime,s,Toast.LENGTH_SHORT).show()
        item.error()?.let { message(it); return }
        val session = ime.session
        saving = true
        ime.lifecycleScope.launch {
            try {
                ime.store.edit { p ->
                    val list = Macro.decode(p[macroData]).toMutableList()
                    val index = list.indexOf(original)
                    require(original == null && list.size < 100 || index >= 0)
                    require(list.none { it != original && it.command.equals(item.command,true) })
                    if (index < 0) list.add(item) else list[index] = item
                    p[macroData] = Macro.encode(list)
                }
                if (session == ime.session) done()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                message("Не удалось сохранить. Проверьте сокращение и список шаблонов.")
            } finally { saving = false }
        }
    }
}

@Composable
internal fun TemplateFields(draft: TemplateDraft,text: String,change: (String) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 5.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("Название","Сокращение","Текст").forEachIndexed { i,title ->
                PanelChip(title,active = draft.field == i) { change(draft.select(i,text)) }
            }
            if (text.isNotEmpty()) PanelChip("Очистить") { change("") }
        }
        Text(text.takeLast(100) + "│",Modifier.padding(4.dp))
    }
}
