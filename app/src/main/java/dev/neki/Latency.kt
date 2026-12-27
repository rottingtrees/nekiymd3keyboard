package dev.neki

import android.os.SystemClock
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged

// IME and settings run on the same main thread. Only timestamps cross the boundary.
internal class LatencyProbe {
    companion object {
        var active: LatencyProbe? = null
    }
    private data class Timing(val down: Long, val received: Long, val sent: Long)
    private val pending = ArrayDeque<Timing>()
    private val total = LongArray(100)
    private val dispatch = LongArray(100)
    private val queue = LongArray(total.size)
    private val key = LongArray(total.size)
    private val editor = LongArray(total.size)
    private var count = 0

    fun sent(down: Long, now: Long, received: Long = down) {
        if (pending.size == 32) pending.removeFirst()
        pending.addLast(Timing(down,received,now))
    }

    fun changed(letters: Int, now: Long): String? {
        if (letters < 1 || letters > pending.size) {
            pending.clear()
            return null
        }
        repeat(letters) {
            val timing = pending.removeFirst()
            if (timing.received in timing.down..timing.sent && timing.sent <= now && now-timing.down < 2000) {
                val slot = count % total.size
                total[slot] = now-timing.down
                dispatch[slot] = timing.sent-timing.down
                queue[slot] = timing.received-timing.down
                key[slot] = timing.sent-timing.received
                editor[slot] = now-timing.sent
                count++
            }
        }
        val n = minOf(count,total.size)
        if (n == 0) return null
        val times = total.copyOf(n).apply { sort() }
        fun LongArray.median() = copyOf(n).apply { sort() }[(n-1)/2]
        return "Букв $n · медиана ${times[(n-1)/2]} мс · P95 ${times[(n-1)*95/100]} мс\n" +
            "До отправки буквы · медиана ${dispatch.median()} мс\n" +
            "Медианы по этапам · очередь ${queue.median()} мс · клавиша ${key.median()} мс · редактор ${editor.median()} мс"
    }

    fun detach() {
        if (active === this) active = null
        pending.clear()
    }
}

@Composable
internal fun LatencyPanel() {
    var running by remember { mutableStateOf(false) }
    if (!running) {
        OutlinedButton({ running = true }) { Text("Измерить задержку",Modifier.searchAnchor("Измерить задержку")) }
        return
    }
    val probe = remember { LatencyProbe() }
    DisposableEffect(probe) { onDispose { probe.detach() } }
    var sample by remember { mutableStateOf("") }
    var summary by remember { mutableStateOf("Ожидание ввода") }
    Text(summary,style = MaterialTheme.typography.titleSmall)
    OutlinedTextField(sample,{ next ->
        val now = SystemClock.uptimeMillis()
        val added = next.length-sample.length
        val letters = added > 0 && next.startsWith(sample) && (sample.length until next.length).all { next[it].isLetter() }
        probe.changed(if (letters) added else 0,now)?.let { summary = it }
        sample = next
    },Modifier.fillMaxWidth().onFocusChanged {
        if (it.isFocused) LatencyProbe.active = probe else probe.detach()
    },label = { Text("Тест ввода Neki") },maxLines = 2)
    TextButton({ running = false }) { Text("Завершить и очистить") }
    Note("Печатайте буквами в конце строки без свайпов. Для сравнения наберите 80 букв. Измеряется время от касания до изменения текста, включая ожидание отпускания. «Очередь» измеряет время до получения касания, «клавиша» включает ожидание отпускания и распознавание жеста, «редактор» — время от отправки до изменения текста. Медианы считаются отдельно. P95 показывает задержку, в которую укладывается около 95% нажатий.")
}
