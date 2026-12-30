package dev.neki

import androidx.compose.ui.draw.clip

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.*

internal val rememberLanguage = booleanPreferencesKey("rememberLanguage")
internal val lastLanguage = stringPreferencesKey("lastLanguage")
internal val languageOrder = stringPreferencesKey("languageOrder")
internal val correctionLevel = intPreferencesKey("correctionLevel")
internal val dualHints = booleanPreferencesKey("dualHints")
internal val fixLayout = booleanPreferencesKey("fixLayout")
internal val learnedTypedChoices = stringSetPreferencesKey("typedChoices")
internal val learnedSwipeChoices = stringSetPreferencesKey("swipeChoices")
internal val learnedFiveWords = stringSetPreferencesKey("fiveWordPhrases")
internal val learnedLongPhrases = stringSetPreferencesKey("fourWordPhrases")
internal val learnedPhrases = stringSetPreferencesKey("phrases")
internal val learnedRejections = stringSetPreferencesKey("rejections")
internal val learnedPairs = stringSetPreferencesKey("pairs")
internal val rowKeys = Language.entries.associateWith { stringPreferencesKey("rows.${it.code}") }
internal fun Language.countsKey() = when (this) {
    Language.EN,Language.RU -> learnedCounts
    else -> stringSetPreferencesKey("counts.$code")
}
internal val wordKeys = Language.entries.map { it.countsKey() }.distinct()
internal fun Preferences.layoutFor(lang: Language): LetterLayout {
    val rows = this[rowKeys.getValue(lang)]?.split('/')?.takeIf(lang::valid) ?: lang.rows
    return LetterLayout(lang,rows)
}

@Composable
internal fun Editor.LanguagePage() {
    val order = Language.enabled(p[languageOrder])
    var editing by remember { mutableStateOf<Language?>(null) }
    fun storeOrder(items: List<Language>) = change {
        this[languageOrder] = items.joinToString(",") { it.code }
        remove(lastLanguage)
    }
    SectionTitle("Порядок переключения")
    Note("Глобус и свайп по пробелу перебирают включённые языки. При смене порядка клавиатура начинает с первого.")
    Column(Modifier.clip(MaterialTheme.shapes.extraLarge),verticalArrangement = Arrangement.spacedBy(3.dp)) {
      (order + Language.entries.filterNot { it in order }).forEach { lang ->
        val i = order.indexOf(lang)
        Surface(shape = MaterialTheme.shapes.extraSmall,color = uiColor(if (i >= 0)
            MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer)) {
            Row(Modifier.fillMaxWidth().searchAnchor(lang.title).padding(horizontal = 8.dp),verticalAlignment = Alignment.CenterVertically) {
                Checkbox(i >= 0,{ on -> storeOrder(if (on) order + lang else order - lang) },
                    modifier = Modifier.semantics { contentDescription = "Язык ${lang.title}" },enabled = i < 0 || order.size > 1)
                TextButton({ editing = lang },Modifier.weight(1f)) { Text(lang.title) }
                if (i >= 0) for (delta in listOf(-1,1)) {
                    val j = i+delta
                    IconButton({ storeOrder(order.toMutableList().apply { add(j,removeAt(i)) }) },
                        enabled = j in order.indices) { Text(if (delta < 0) "↑" else "↓",style = MaterialTheme.typography.titleLarge) }
                }
            }
        }
    }
    }
    Note("Нажмите название языка, чтобы изменить ряды букв. Удержание открывает дополнительные буквы, например ґ, ү, ß и é.")
    if (order.size > 1) {
        SectionTitle("При запуске")
        Group { Toggle("Запоминать последнюю раскладку",rememberLanguage,true) }
        Note("При отключении Neki начинает с первого языка в списке.")
        SectionTitle("Два языка")
        Group {
            Toggle("Подсказки на двух языках",dualHints,false)
            if (p[dualHints] == true) {
                Note("Второй словарь выбирается по порядку языков. Слова из него защищены от автозамены. Для свайпа остаётся активная раскладка.")
                order.forEach { lang -> Text(lang.title + " + " + pairedLanguage(lang,order)?.title) }
            }
        }
    }
    editing?.let { lang ->
        val key = rowKeys.getValue(lang)
        var rows by remember(lang) { mutableStateOf(p.layoutFor(lang).rows) }
        NekiDialog(onDismissRequest = { editing = null },title = { Text(lang.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Переставьте буквы между рядами. Каждая буква должна встречаться один раз.")
                    rows.forEachIndexed { i,row ->
                        OutlinedTextField(row,{ value ->
                            rows = rows.toMutableList().apply { set(i,value.lowercase().filter { it in lang.rows.joinToString("") }.take(12)) }
                        },singleLine = true,label = { Text("Ряд ${i+1}") })
                    }
                    if (!lang.valid(rows)) Text("Проверьте набор букв и длину рядов (5–12).",color = MaterialTheme.colorScheme.error)
                    TextButton({ rows = lang.rows }) { Text("Вернуть стандартную") }
                }
            },confirmButton = {
                TextButton({
                    if (rows == lang.rows) change { remove(key) } else save(key,rows.joinToString("/"))
                    editing = null
                },enabled = lang.valid(rows)) { Text("Сохранить") }
            },dismissButton = { TextButton({ editing = null }) { Text("Отмена") } })
    }
}
