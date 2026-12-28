package app.nutrichad

import java.io.StringWriter
import java.time.LocalDate
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class AiRangeTest {
    private val first=LocalDate.parse("2026-12-25")
    private val last=first.plusDays(3)
    private val range=AiDateRange(first,last)

    @Test fun includesDiaryDaysNotTimestampDatesAndDistinguishesCompactedMissingAndZero() {
        val zero=food("Known zero",0L,0L)
        val late=food("Late",1234567L,null,17*SCALE)
        val summary=food("Forged summary label",null,null).copy(compressed=true,
            exact=mapOf(0 to "99.000001",1 to "8.123456789"),partial=setOf(1))
        val real=food("New",1*SCALE,0L)
        val rows=listOf(
            row(first,"2026-12-26T00:19:00+03:00",late,3),
            row(first,"2026-12-25T18:00:00+03:00",zero,2),
            row(first.plusDays(2),"2026-12-27T18:00:00+03:00",summary,0),
            row(last,"2026-12-28T15:00:00+03:00",summary,0),
            row(last,"2026-12-28T22:00:00+03:00",real,3)
        )
        val output=StringWriter()
        writeAiRangeReport(output,range,rows.iterator(),Settings(mealNames=listOf("","", "", "Late"),grouping=2))
        val serialized=output.toString()
        assertFalse(serialized.contains("Forged summary label"))
        assertFalse(serialized.contains("providerKey"))
        assertFalse(serialized.contains("photoId"))
        val doc=Json.parseToJsonElement(serialized).jsonObject
        assertEquals(1,doc.getValue("version").jsonPrimitive.int)
        assertEquals(first.toString(),doc.getValue("start_date").jsonPrimitive.content)
        assertEquals(last.toString(),doc.getValue("end_date").jsonPrimitive.content)
        val days=doc.getValue("days").jsonArray.map { it.jsonObject }
        assertEquals(listOf("logged","compacted","mixed"),days.map { it.getValue("status").jsonPrimitive.content })
        assertEquals(listOf(first,first.plusDays(2),last).map { it.toString() },days.map { it.getValue("date").jsonPrimitive.content })
        val meal=days[0].getValue("entries").jsonArray[0].jsonObject
        assertEquals("2026-12-26T00:19+03:00",meal.getValue("timestamp").jsonPrimitive.content)
        assertEquals("snack",meal.getValue("meal_group").jsonPrimitive.content)
        assertEquals("Late",meal.getValue("meal_label").jsonPrimitive.content)
        val nutrition=meal.getValue("nutrition").jsonObject
        assertEquals("1.234567",nutrition.getValue("kcal").jsonPrimitive.content)
        assertEquals(JsonNull,nutrition.getValue("protein_g"))
        assertEquals("17",nutrition.getValue("caffeine_mg").jsonPrimitive.content)
        assertTrue(nutrition.keys.containsAll(listOf("fiber_g","sodium_mg","vitamin_d_ug","vitamin_b12_ug")))
        val knownZero=days[0].getValue("totals").jsonObject.getValue("protein_g")
        assertEquals("0",knownZero.jsonPrimitive.content)
        assertTrue(JsonPrimitive("protein_g") in days[0].getValue("partial_nutrients").jsonArray)
        assertEquals(0,days[1].getValue("entries").jsonArray.size)
        assertEquals("8.123456789",days[1].getValue("totals").jsonObject.getValue("protein_g").jsonPrimitive.content)
        assertTrue(JsonPrimitive("protein_g") in days[1].getValue("partial_nutrients").jsonArray)
        assertEquals(1,days[2].getValue("entries").jsonArray.size)
        assertEquals("100.000001",days[2].getValue("totals").jsonObject.getValue("kcal").jsonPrimitive.content)
        assertEquals("99.000001",days[2].getValue("compacted_totals").jsonObject.getValue("kcal").jsonPrimitive.content)
    }

    @Test fun sparseFileKeepsSelectedRangeButWritesOnlyLoggedDates() {
        val wide=AiDateRange(first.minusYears(3),last.plusYears(3))
        val row=row(first,"${first}T10:00:00+03:00",food("Logged zero",0L,null),0)
        fun report(vararg records:DiaryRow):JsonObject {
            val writer=StringWriter()
            writeAiRangeReport(writer,wide,records.iterator(),Settings())
            return Json.parseToJsonElement(writer.toString()).jsonObject
        }
        val sparse=report(row)
        assertEquals(wide.start.toString(),sparse.getValue("start_date").jsonPrimitive.content)
        assertEquals(wide.end.toString(),sparse.getValue("end_date").jsonPrimitive.content)
        val day=sparse.getValue("days").jsonArray.single().jsonObject
        assertEquals(first.toString(),day.getValue("date").jsonPrimitive.content)
        assertEquals("0",day.getValue("totals").jsonObject.getValue("kcal").jsonPrimitive.content)
        assertEquals(JsonNull,day.getValue("totals").jsonObject.getValue("protein_g"))
        assertTrue(report().getValue("days").jsonArray.isEmpty())
    }

    @Test fun copyHonorsUtf8LimitAndCancellationStopsSerialization() {
        val valid="Я".repeat(AI_COPY_MAX_BYTES/2)
        assertEquals(valid,aiClipboardText { it.write(valid.encodeToByteArray()) })
        assertThrows(AiCopyLimit::class.java) { aiClipboardText { it.write((valid+"Я").encodeToByteArray()) } }
        var steps=0
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            val sample=food("Cancellation probe",0L,0L)
            val rows=sequenceOf(first,last).map { row(it,"${it}T10:00:00+03:00",sample,0) }
            writeAiRangeReport(StringWriter(),range,rows.iterator(),Settings()) {
                if (++steps>2) throw java.util.concurrent.CancellationException()
            }
        }
        assertEquals(3,steps)
    }

    private fun food(name:String,kcal:Long?,protein:Long?,caffeine:Long?=null) =
        Product(name,name,Portion(100*SCALE,"г"),Nutrients(kcal,protein,0L,null,caffeine?.let { mapOf(18 to it) }.orEmpty()),
            photoId="not-for-export",providerKey="never-export")
    private fun row(day:LocalDate,at:String,p:Product,group:Int):DiaryRow =
        Batch(p.id,day.toString(),0,"Europe/Moscow",10800,at) to Entry(p.id,p.id,0,Item(p,meal=group))
}
