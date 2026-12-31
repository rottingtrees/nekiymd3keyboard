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
    var discard by mutableStateOf(false)
    fun cancel(text: String,done: () -> Unit) {
        select(field,text)
        if (discard) { discard = false; return }
        if (value == (original ?: Macro("","","",value.category))) done() else discard = true
    }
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
internal fun TemplateFields(draft: TemplateDraft,text: String,cancel: () -> Unit,change: (String) -> Unit) {
    if (draft.discard) {
        Row(Modifier.horizontalScroll(rememberScrollState()).arrive(Unit),verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Не сохранено")
            PanelChip("Продолжить") { draft.discard = false }
            PanelChip("Выйти") { cancel() }
        }
        return
    }
    val scroll = rememberScrollState()
    LaunchedEffect(text,draft.field,scroll.maxValue) {
        scroll.scrollTo(if (draft.field == 2) scroll.maxValue else 0)
    }
    Column(Modifier.fillMaxSize().arrive(draft,8.dp).verticalScroll(scroll).padding(horizontal = 5.dp)) {
        listOf("Название","Сокращение","Текст").forEachIndexed { i,title ->
            val active = draft.field == i
            val current = if (active) text + "│" else with(draft.value) { listOf(name,command,body)[i] }
            val colors = LocalKeyColors.current
            val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            Row(Modifier.fillMaxWidth().respond(touch).background(uiColor(if (active) colors.action else colors.key))
                .clickable(touch,LocalIndication.current) { change(draft.select(i,text)) }.heightIn(min = 30.dp).padding(horizontal = 6.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                val ink = if (active) colors.symbol else colors.ink
                Text(title,Modifier.width(96.dp),color = ink,style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
                Text(current,Modifier.weight(1f),color = ink,style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    maxLines = if (active && i == 2) Int.MAX_VALUE else 1,overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (active && text.isNotEmpty()) Text("✕",Modifier.clickable { change("") }.padding(6.dp),color = ink)
            }
        }
    }
}
