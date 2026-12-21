package app.nutrichad

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class CaffeineHistoryTest {
    private val h=3600000L
    private fun row(hour:Int,mg:Long?):DiaryRow {
        val ms=hour*h
        val iso=Instant.ofEpochMilli(ms).toString()
        val batch=Batch("b",iso.take(10),ms,"UTC",0,iso)
        val coffee=Product("p","Espresso",Portion(30*SCALE,"г"),Nutrients(5*SCALE,null,null,null))
        return batch to Entry("e",batch.id,0,Item(coffee,caffeineMg=mg?.times(SCALE)))
    }

    private fun reading(now:Int,vararg rows:DiaryRow)=
        rows.mapNotNull { it.caffeineDose() }.caffeineReading(now*h,5.0,30.0)

    @Test fun blankAndExplicitZeroStayDistinctButNeitherAddsCaffeine() {
        val blank=row(10,null)
        val zero=row(11,0)
        assertNull(blank.caffeineDose())
        assertEquals(Dose(11*h,0.0),zero.caffeineDose())
        for(result in listOf(reading(12),reading(12,blank),reading(12,zero),reading(12,blank,zero))) {
            assertEquals("0",result.amount)
            assertEquals("00:00",result.countdown)
        }
    }

    @Test fun currentAndOldBlankEntriesDoNotAffectEitherSideOfThreshold() {
        val dose=row(23,120)
        val old=row(-720,null)
        val blank=row(24,null)
        val above=reading(28,old,dose,blank)
        assertEquals(reading(28,dose),above)
        assertEquals("60",above.amount)
        assertEquals("05:00",above.countdown)
        assertEquals("00:00",reading(33,old,dose,blank).countdown)
        val below=reading(40,old,dose,blank)
        assertEquals(reading(40,dose),below)
        assertEquals("11",below.amount)
        assertEquals("00:00",below.countdown)
    }

    @Test fun cumulativeDecayWithNewSettingsAndAcrossMidnight() {
        val history=listOf(Dose(9*h,100.0),Dose(14*h,80.0))
        assertEquals(CaffeineReading(130.0,300),history.caffeineReading(14*h,5.0,65.0))
        assertEquals(50.0,reading(28,row(23,100)).mg,1e-8)
        assertEquals("02:00",history.caffeineReading(9*h,2.0,50.0).countdown)
        assertEquals("00:55",reading(0,row(0,34)).countdown)
        assertThrows(IllegalArgumentException::class.java) { history.caffeineReading(0,0.0,30.0) }
        assertThrows(IllegalArgumentException::class.java) { history.caffeineReading(0,5.0,0.0) }
    }
}
