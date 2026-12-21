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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import org.json.JSONObject

@Composable
fun Clips(ime: Keyboard, area: Dp, query: String, search: () -> Unit, reset: () -> Unit) {
    val dao = ime.history
    val entries by remember(dao,query) {
        dao.observe().map { list ->
            list.map { it.clip to it.content() }.filter { it.second.contains(query,true) }
        }.flowOn(Dispatchers.Default)
    }.collectAsState(initial = emptyList())
    var expanded by remember { mutableLongStateOf(-1L) }
    Column(Modifier.fillMaxWidth().height(area)) {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton(search) { Text("Поиск  " + query.take(12)) }
            if (query.isNotEmpty()) TextButton(reset) { Text("Сброс") }
            TextButton({ ime.lifecycleScope.launch { dao.clear() } }) { Text("Очистить незакреплённые") }
        }
        if (entries.isEmpty()) Text(if (query.isEmpty()) "Буфер пуст" else "Совпадений нет",
            Modifier.padding(16.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            entries.forEach { (clip,text) ->
                val open = expanded == clip.id
                item(key = clip.id) {
                    Card(shape = RoundedCornerShape(20.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(text.take(180),Modifier.weight(1f).clickable { ime.send(text) }.padding(12.dp),
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            TextButton({ expanded = if (open) -1 else clip.id }) { Text(if (open) "▲" else "▼") }
                            TextButton({ ime.lifecycleScope.launch { dao.update(clip.copy(pinned = !clip.pinned)) } }) {
                                Text(if (clip.pinned) "★" else "☆")
                            }
                            TextButton({ ime.lifecycleScope.launch { dao.delete(clip) } }) { Text("✕") }
                        }
                    }
                }
                if (open) {
                    val blocks = buildList {
                        var start = 0
                        while (start < text.length) {
                            var end = minOf(start + 2000, text.length)
                            if (end < text.length && text[end - 1].isHighSurrogate()) end--
                            add(text.substring(start, end))
                            start = end
                        }
                    }
                    items(blocks) { block ->
                        Text(block, Modifier.fillMaxWidth().clickable { ime.send(text) }.padding(horizontal = 12.dp))
                    }
                }
            }
        }
    }
}

private val emojiGroups = linkedMapOf(
    "Лица" to "😀 😃 😄 😁 😆 😅 😂 🤣 😊 😇 🙂 🙃 😉 😌 😍 🥰 😘 😋 😜 🤔 🤩 😎 😢 😭 😡 😱 😴 🥳 🤯 🥺 🫠",
    "Жесты" to "👋 🤚 ✋ 🖖 👌 ✌️ 🤞 🤟 🤘 🤙 👈 👉 👆 👇 👍 👎 ✊ 👏 🙌 🙏 🤝 💪 🫶",
    "Природа" to "🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🦁 🐯 🐸 🐵 🐦 🦋 🐝 🐬 🌵 🌲 🌸 🌺 🌻 🍀 🌙 ☀️ 🌧️",
    "Еда" to "🍏 🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🍒 🥝 🥑 🍞 🍕 🍔 🍟 🍣 🍰 🎂 ☕ 🍵 🍺",
    "Спорт" to "⚽ 🏀 🏈 ⚾ 🎾 🏐 🎱 🏓 🏒 🥊 🏆 🎯 🎮 🎲",
    "Места" to "🚗 🚕 🚌 🚲 🚂 ✈️ 🚀 🚁 ⛵ 🏠 🏢 🗽 🗼 🏝️ 🌍 🌃",
    "Предметы" to "⌚ 📱 💻 ⌨️ 📷 📞 💡 📚 🎁 🎉 🎵 🎧 🔔 🔑 💎 💰",
    "Знаки" to "❤️ 🧡 💛 💚 💙 💜 🖤 🤍 💔 💕 💯 🔥 ⭐ ✨ ✅ ❌ ❓ ❗ ⚠️ ♻️"
)

@Composable
fun Characters(ime: Keyboard, p: Preferences, area: Dp, emoji: Boolean) {
    val groups = remember(emoji) {
        if (emoji) emojiGroups.mapValues { it.value.split(" ") }
        else {
            val json = JSONObject(ime.assets.open("unicode_symbols.json").bufferedReader().use { it.readText() })
            json.keys().asSequence().associateWith { name ->
                json.getString(name).codePoints().toArray().map { String(Character.toChars(it)) }
            }
        }
    }
    val history = p[recent].orEmpty().split(" ").filter { it.isNotEmpty() }
    val names = (if (emoji) listOf("Недавние") else emptyList()) + groups.keys
    var selected by remember { mutableStateOf(groups.keys.first()) }
    val values = groups[selected] ?: history
    Column(Modifier.height(area)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            names.forEach { name ->
                FilterChip(selected == name,{ selected = name },{ Text(name) })
            }
        }
        if (values.isEmpty()) Text("Здесь появятся использованные эмодзи")
        LazyVerticalGrid(GridCells.Adaptive(44.dp)) {
            items(values) { value ->
                Box(Modifier.height(46.dp).clickable {
                    ime.send(value)
                    if (emoji) ime.lifecycleScope.launch {
                        ime.store.edit {
                            it[recent] = (listOf(value) + it[recent].orEmpty().split(" "))
                                .distinct().take(40).joinToString(" ").trim()
                        }
                    }
                },contentAlignment = Alignment.Center) { Text(value,fontSize = 24.sp) }
            }
        }
    }
}
