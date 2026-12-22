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
    private data class Timing(val down: Long, val sent: Long)
    private val pending = ArrayDeque<Timing>()
    private val total = LongArray(100)
    private val dispatch = LongArray(100)
    private var count = 0

    fun sent(down: Long, now: Long) {
        if (pending.size == 32) pending.removeFirst()
        pending.addLast(Timing(down,now))
    }

    fun changed(letters: Int, now: Long): String? {
        if (letters < 1 || letters > pending.size) {
            pending.clear()
            return null
        }
        repeat(letters) {
            val timing = pending.removeFirst()
            if (timing.down <= timing.sent && timing.sent <= now && now-timing.down < 2000) {
                total[count % total.size] = now-timing.down
                dispatch[count % total.size] = timing.sent-timing.down
                count++
            }
        }
        val n = minOf(count,total.size)
        if (n == 0) return null
        val times = total.copyOf(n).apply { sort() }
        val sends = dispatch.copyOf(n).apply { sort() }
        return "Букв $n · медиана ${times[(n-1)/2]} мс · P95 ${times[(n-1)*95/100]} мс\n" +
            "До отправки буквы · медиана ${sends[(n-1)/2]} мс"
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
        OutlinedButton({ running = true }) { Text("Измерить задержку") }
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
    Note("Печатайте буквами в конце строки без свайпов. Для сравнения наберите 80 букв. Измеряется время от касания до изменения текста, включая ожидание отпускания. P95 показывает задержку, в которую укладывается около 95% нажатий.")
}
