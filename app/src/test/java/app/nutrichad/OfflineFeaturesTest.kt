package app.nutrichad

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class OfflineFeaturesTest {
    private val date=LocalDate.parse("2026-12-19")
    private val diary=Diary()
    private val food=Product("test","Йогурт греческий",Portion(number("100"),"г"),
        Nutrients(number("49"),null,number("2"),number("4"),mapOf(4 to SCALE)),codes=listOf("0123","3200"))
    private fun archive(): Archive {
        val first=Item(food,Portion(SCALE,"г"),2)
        val second=Item(food.copy(nutrients=food.nutrients.copy(protein=number("10"))),Portion(SCALE,"г"))
        val (batch,lines)=diary.confirm(diary.open(date).copy(items=listOf(first,second)))
        return Archive(1,SCALE,listOf(food),listOf(batch),lines,emptyList(),Settings())
    }

    @Test fun lookup() {
        assertTrue(food.matches("0123"))
        assertTrue(food.matches("3200"))
        assertFalse(food.matches("123"))
        assertTrue(food.matches("греч йог"))
        assertTrue(food.matches("qjuehn"))
        assertTrue(food.matches("yogurt grech"))
    }
    @Test fun measurements() {
        assertEquals(number("1000"),factor("kg","г"))
        assertEquals(number("15"),factor(units[5],"мл"))
        assertEquals(number("0.8"),factor("мл","г","0.8"))
        assertEquals(number("1.25"),factor("г","мл","0.8"))
        assertNull(factor("мл","г"))
        assertNull(factor("шт","г"))
        assertEquals(number("98"),food.nutrients.scaled(SCALE,2*SCALE).kcal)
    }
    @Test fun compactThenRestoreDetails() {
        val original=archive()
        val compact=original.compact(setOf(date.toString()),diary,"Total")
        compact.checkData()
        val items=compact.entries.map { it.item }
        assertEquals(1,items.size)
        assertEquals("1,0",items.total(0))
        assertEquals("0,1*",items.total(1))
        assertEquals(0,items.single().value(4)!!.compareTo("0.02".toBigDecimal()))
        assertTrue("protein" in dailyNutrition(items).partial)
        assertEquals(nutrition(original.entries.map { it.item }),nutrition(items))
        val merged=compact.combine(original)
        merged.checkData()
        assertEquals(3,merged.entries.size)
        assertEquals("2,0",merged.entries.map { it.item }.total(0))
        assertEquals(merged,merged.combine(original))
    }
    @Test fun deletionAndSchedule() {
        val original=archive()
        val first=original.entries.first()
        val changed=original.discard("entry",setOf(first.id)).combine(original)
        changed.checkData()
        assertEquals(original.entries.last().id,changed.entries.single().id)
        val row=original.batches.single() to first.copy(editedIso="2026-12-19T02:05:00+03:00")
        val s=Settings(grouping=1,starts=listOf(480,720,1080,1320))
        assertEquals(0,row.group(s))
        assertEquals(2,row.group(s.copy(grouping=2)))
        assertEquals(1,(row.first to first.copy(editedIso="2026-12-19T12:00:00+03:00")).group(s))
    }
    @Test fun workoutsByLocalDay() {
        val rows=activities("""[{"id":"a","start_date_local":"2026-12-18T21:00:00","moving_time":123},
            {"id":"b","start_date_local":"2026-12-20T01:00:00","moving_time":10}]""",date,date.minusDays(6))
        assertEquals("a",rows.single().id)
        assertEquals("2026-12-18",rows.single().date)
    }
}
