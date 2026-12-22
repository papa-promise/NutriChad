package app.nutrichad

import java.time.*
import org.junit.Test
import org.junit.Assert.*

class ThresholdTest {
    @Test fun visibilityCarryoverAndLocalClock() {
        val monday = "2026-01-05"
        val tuesday = "2026-01-06"
        val at = Instant.parse("2026-01-05T23:00:00Z").toEpochMilli()
        val hour = 3600000L
        val history = listOf(DiaryDose(monday, Dose(at, 60.0)))
        val later = history + DiaryDose(tuesday, Dose(at + hour, 100.0))
        fun List<DiaryDose>.read(day: String, now: Long = at + hour, target: Double = 30.0) =
            thresholdOn(day, now, 2.0, target)
        assertNull(history.read(tuesday))
        assertNull((history + DiaryDose(tuesday, Dose(at + hour, 0.0))).read(tuesday))
        assertNull(history.read(monday, at - 1))
        val result = requireNotNull(later.read(monday))
        assertEquals(history.read(monday), result)
        assertEquals(history.read(monday, at)?.crossing, result.crossing)
        assertEquals(Instant.parse("2026-01-06T01:00:00Z"), result.crossing)
        assertEquals(1, result.localTime(ZoneOffset.UTC)?.hour)
        assertEquals(4, result.localTime(ZoneOffset.ofHours(3))?.hour)
        assertEquals(100 + result.remainingMg, later.read(tuesday)!!.remainingMg, 1e-8)
        assertNull(history.read(monday, target = 50.0)!!.crossing)
        assertNull(history.read(monday, at + 2 * hour)!!.crossing)
    }
}
