package dev.neki

import org.junit.Assert.*
import org.junit.Test

class LatencyTest {
    @Test fun overlappingLettersKeepDownOrder() {
        val probe = LatencyProbe()
        probe.sent(10,30)
        probe.sent(20,35)
        val summary = probe.changed(2,60)!!
        assertTrue(summary.contains("Букв 2 · медиана 40 мс"))
        assertTrue(summary.contains("отправки буквы · медиана 15 мс"))
    }

    @Test fun ignoreUnmatchedEditsAndBoundHistory() {
        val probe = LatencyProbe()
        probe.sent(0,5)
        probe.detach()
        assertNull(probe.changed(1,10))
        repeat(100) { probe.sent(0,10); probe.changed(1,20) }
        probe.sent(0,25)
        assertTrue(probe.changed(1,30)!!.startsWith("Букв 100 · медиана 20 мс"))
    }
}
