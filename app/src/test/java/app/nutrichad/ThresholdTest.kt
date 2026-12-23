package app.nutrichad

import java.time.*
import java.util.Locale
import org.junit.Test
import org.junit.Assert.*

class ThresholdTest {
    @Test fun clockRoundsAcrossMidnightAndTracksDeviceZone() {
        val forecast = Threshold(42.0, Instant.parse("2026-01-05T23:59:00.001Z"))
        assertEquals("00:00", forecast.clockLabel(ZoneOffset.UTC, Locale.US))
        assertEquals("22:00", forecast.clockLabel(ZoneOffset.ofHours(-2), Locale.US))
        assertNull(Threshold(20.0, null).clockLabel(ZoneOffset.UTC, Locale.US))
    }

    @Test fun defaultThresholdAndEditedTarget() {
        val day = "2026-01-05"
        val at = Instant.parse("2026-01-05T19:39:00Z").toEpochMilli()
        val log = listOf(DiaryDose(day, Dose(at, 60.0)))
        fun label(target: Double) = log.thresholdOn(day, at, 5.0, target)
            ?.clockLabel(ZoneOffset.UTC, Locale.US)
        assertEquals("00:39", label(30.0))
        assertEquals("05:39", label(15.0))
        assertNull(label(60.0))
    }

    @Test fun onlyUnroundedAmountAtOrBelowTargetHasNoClock() {
        val day="2026-01-05"
        fun reading(mg:Double)=requireNotNull(listOf(DiaryDose(day,Dose(0L,mg))).thresholdOn(day,0L,5.0,30.0))
        assertNull(reading(29.99).crossing)
        assertNull(reading(30.0).crossing)
        assertNotNull(reading(30.01).crossing)
    }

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
