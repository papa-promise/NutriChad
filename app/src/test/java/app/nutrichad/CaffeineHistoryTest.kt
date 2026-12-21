package app.nutrichad

import org.junit.Assert.*
import org.junit.Test

class CaffeineHistoryTest {
    private val h=3600000L

    @Test fun unknownIsNotExplicitZeroAndFutureUnknownDoesNotCountYet() {
        val history=CaffeineHistory(listOf(Dose(0,0.0)),h)
        assertEquals(CaffeineReading(0.0,0,false),history.at(0,5.0,30.0))
        val incomplete=history.at(h,5.0,30.0)
        assertNull(incomplete.mg)
        assertEquals("—:—",incomplete.countdown)
    }

    @Test fun lowerBoundDoesNotClaimThresholdReached() {
        val history=CaffeineHistory(listOf(Dose(0,60.0)),0)
        assertEquals("≥05:00",history.at(0,5.0,30.0).countdown)
        assertEquals("—:—",history.at(5*h,5.0,30.0).countdown)
        assertEquals("00:00",history.copy(firstMissingMs=null).at(5*h,5.0,30.0).countdown)
    }

    @Test fun cumulativeDecayWithNewSettingsAndAcrossMidnight() {
        val history=CaffeineHistory(listOf(Dose(9*h,100.0),Dose(14*h,80.0)),null)
        assertEquals(CaffeineReading(130.0,300,false),history.at(14*h,5.0,65.0))
        assertEquals(50.0,CaffeineHistory(listOf(Dose(23*h,100.0)),null).at(28*h,5.0,30.0).mg!!,1e-8)
        assertEquals("02:00",history.at(9*h,2.0,50.0).countdown)
        assertEquals("00:55",CaffeineHistory(listOf(Dose(0,34.0)),null).at(0,5.0,30.0).countdown)
        assertThrows(IllegalArgumentException::class.java) { history.at(0,0.0,30.0) }
        assertThrows(IllegalArgumentException::class.java) { history.at(0,5.0,0.0) }
    }
}
