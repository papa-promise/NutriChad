package app.nutrichad

import java.time.LocalDate
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class CompactAiCopyTest {
    private val date=LocalDate.parse("2026-12-27")
    private val dateRange=AiDateRange(date,date)
    private fun product(name:String,portion:Portion=Portion(SCALE,"г"),kcal:Long?=499999,
                        protein:Long?=null,extras:Map<Int,Long> = emptyMap()) =
        Product("never-export-id",name,portion,Nutrients(kcal,protein,0,null,extras),
            photoId="never-export-photo",providerKey="never-export-provider")
    private fun row(p:Product,day:LocalDate=date,at:String="${day}T08:03:21+03:00",
                    meal:Int?=null,caffeine:Long?=null,edit:String?=null):DiaryRow =
        Batch("never-export-batch",day.toString(),0,"Europe/Moscow",10800,at) to
            Entry("never-export-entry","never-export-batch",0,Item(p,meal=meal,caffeineMg=caffeine),editedIso=edit)
    private fun encode(rows:List<DiaryRow>,range:AiDateRange=dateRange,limits:CompactAiLimits=CompactAiLimits()) =
        encodeCompactAiCopy(range,rows.iterator(),limits,exportId="fixture-export")
    private fun CompactAiPacket.json()=Json.parseToJsonElement(text).jsonObject
    private fun JsonObject.day(key:LocalDate=date)=getValue("days").jsonObject.getValue(key.toString()).jsonObject
    private fun JsonObject.rows()=getValue("rows").jsonArray.map { it.jsonArray }
    private fun JsonArray.primitiveStrings()=map { it.jsonPrimitive.content }

    @Test fun precisionUnicodeEscapingAssignedDaysAndTimeOffsets() {
        val label=" \tCafe\u0301\u00a0عَرَبِيّ\u200f\u2003क़ 中文 👩🏽‍🚴🏻‍♀️ 100% \"A\\B\" \u2028 Ёж "
        val first=product(label,Portion(1234567,"named:cup\u2028test"),protein=500000,
            extras=mapOf(5 to 1234567,15 to 1,17 to 1000001))
        val next=product("Milk",kcal=499999)
        val rows=listOf(
            row(first,meal=3,caffeine=0L),
            row(next,at="${date.plusDays(1)}T00:02:58+03:00"),
            row(next,at="${date}T10:01:00+02:00",edit="${date}T10:04:00+02:00")
        )
        val frozen=encode(rows)
        val result=frozen.packets.single()
        assertFalse(result.text.contains('\n'))
        assertFalse(result.text.contains('\u2028'))
        assertFalse(result.text.contains("never-export-"))
        val doc=result.json()
        assertEquals(1,doc.getValue("v").jsonPrimitive.int)
        assertEquals("consumed",doc.getValue("basis").jsonPrimitive.content)
        assertEquals("-",doc.getValue("missing").jsonPrimitive.content)
        assertEquals("half-up",doc.getValue("round").jsonPrimitive.content)
        assertEquals("+03:00",doc.getValue("offset").jsonPrimitive.content)
        assertEquals(listOf("time","food","qty","unit","kcal","P_g","F_g","C_g","extra"),doc.getValue("cols").jsonArray.primitiveStrings())
        val exported=doc.day().rows()
        assertEquals("08:03",exported[0][0].jsonPrimitive.content)
        assertEquals("Café عَرَبِيّ\u200f क़ 中文 👩🏽‍🚴🏻‍♀️ 100% \"A\\B\" Ёж",exported[0][1].jsonPrimitive.content)
        assertEquals(label,rows.first().second.item.snapshot.name)
        assertEquals("1.234567",exported[0][2].jsonPrimitive.content)
        assertEquals("cup\u2028test",exported[0][3].jsonPrimitive.content)
        assertEquals(listOf("0","1","0","-"),exported[0].subList(4,8).map { it.jsonPrimitive.content })
        assertTrue(exported[0][4].jsonPrimitive.isString.not())
        val extra=exported[0].last().jsonObject
        assertEquals("1.234567",extra.getValue("fiber_g").jsonPrimitive.content)
        assertEquals("1.000001",extra.getValue("vitamin_b12_ug").jsonPrimitive.content)
        assertEquals(0,"0.000001".toBigDecimal().compareTo(extra.getValue("vitamin_d_ug").jsonPrimitive.content.toBigDecimal()))
        assertEquals("0",extra.getValue("caffeine_mg").jsonPrimitive.content)
        assertEquals("snack",extra.getValue("meal").jsonPrimitive.content)
        assertFalse("sodium_mg" in extra)
        assertEquals(8,exported[1].size)
        assertEquals("${date.plusDays(1)}T00:02:58+03:00",exported[1][0].jsonPrimitive.content)
        assertEquals("${date}T10:04+02:00",exported[2][0].jsonPrimitive.content)
        assertEquals(listOf("1","1","0","-"),doc.day().getValue("daySum").jsonArray.primitiveStrings())
        assertEquals(listOf("P_g"),doc.day().getValue("partial").jsonArray.primitiveStrings())
    }

    @Test fun emptyCompactedAndMixedAreExplicitAndNeverInventFoodOrGroup() {
        val summary=product("Do not disclose summary label",kcal=null).copy(compressed=true,
            exact=mapOf(0 to "1.5",1 to "2.5"),partial=setOf(1))
        val zero=product("actual",kcal=1_500000L)
        val docs=encode(listOf(
            row(summary,day=date.plusDays(1)),
            row(summary,day=date.plusDays(2)),
            row(zero,day=date.plusDays(2))
        ),AiDateRange(date,date.plusDays(2))).packets.single().json()
        val empty=docs.day()
        val compact=docs.day(date.plusDays(1))
        val mixed=docs.day(date.plusDays(2))
        assertEquals("empty",empty.getValue("status").jsonPrimitive.content)
        assertEquals(listOf("-","-","-","-"),empty.getValue("daySum").jsonArray.primitiveStrings())
        assertTrue(empty.rows().isEmpty())
        assertEquals("compacted",compact.getValue("status").jsonPrimitive.content)
        assertEquals(listOf("2","3","0","-"),compact.getValue("daySum").jsonArray.primitiveStrings())
        assertEquals(listOf("P_g"),compact.getValue("partial").jsonArray.primitiveStrings())
        assertTrue(compact.rows().isEmpty())
        assertEquals("mixed",mixed.getValue("status").jsonPrimitive.content)
        assertEquals("3",mixed.getValue("daySum").jsonArray[0].jsonPrimitive.content)
        assertEquals(1,mixed.rows().size)
        assertEquals(8,mixed.rows().single().size)
        assertFalse(docs.toString().contains("Do not disclose"))
    }

    @Test fun dictionaryOnlyWhenItAvoidsSplittingAndUsesZeroBasedPacketIds() {
        val name=("A brand \"with quotes\" \\ and 中文 ").repeat(4)
        val source=List(8) { row(product(name)) }
        val roomy=encode(source).packets.single()
        assertFalse("foods" in roomy.json())
        val smaller=encode(source,limits=CompactAiLimits(chars=roomy.chars-1)).packets.single()
        assertTrue(smaller.chars<roomy.chars)
        assertTrue(smaller.bytes<roomy.bytes)
        val packed=smaller.json()
        assertEquals("food_id",packed.getValue("cols").jsonArray[1].jsonPrimitive.content)
        assertEquals(listOf(compactFoodName(name)),packed.getValue("foods").jsonArray.primitiveStrings())
        assertEquals(List(8) { 0 },packed.day().rows().map { it[1].jsonPrimitive.int })
        assertTrue(packed.day().rows().all { !it[1].jsonPrimitive.isString })
        assertEquals(List(8) { compactFoodName(name) },roomy.json().day().rows().map { it[1].jsonPrimitive.content })
    }

    @Test fun wholeDaysAndMultiDigitPacketsStayWithinMeasuredBudgetAndKeepFrozenRows() {
        val standard=product("Food")
        val twoDays=listOf(row(standard),row(standard,day=date.plusDays(1)))
        val maxForOne=encode(twoDays.take(1)).packets.single().chars+8
        val separate=encode(twoDays,AiDateRange(date,date.plusDays(1)),CompactAiLimits(chars=maxForOne))
        assertEquals(2,separate.packets.size)
        assertEquals(listOf(date,date.plusDays(1)).map { it.toString() },
            separate.packets.map { it.json().getValue("days").jsonObject.keys.single() })

        val rows=MutableList(32) { i -> row(product("甲"+"cold".repeat(26)+i)) }
        val expect=rows.map { it.second.item.snapshot.name }
        val limits=CompactAiLimits(chars=607,bytes=617)
        val frozen=encode(rows,limits=limits)
        rows.clear()
        assertTrue(frozen.packets.size in 10..24)
        val all=frozen.packets.map { packet ->
            assertEquals(packet.text.length,packet.chars)
            assertEquals(packet.text.encodeToByteArray().size,packet.bytes)
            assertTrue(packet.chars<=limits.chars && packet.bytes<=limits.bytes)
            assertFalse(packet.text.contains('\n'))
            packet.json()
        }
        assertEquals(expect,all.flatMap { it.day().rows() }.map { it[1].jsonPrimitive.content })
        assertEquals(1,all.count { "daySum" in it.day() })
        assertEquals("16",all.last().day().getValue("daySum").jsonArray[0].jsonPrimitive.content)
        all.forEachIndexed { index,doc ->
            assertEquals(frozen.id,doc.getValue("id").jsonPrimitive.content)
            assertEquals(listOf(index+1,all.size),doc.getValue("part").jsonArray.map { it.jsonPrimitive.int })
            assertEquals(listOf("kcal","P_g","F_g","C_g"),doc.getValue("sumCols").jsonArray.primitiveStrings())
        }
    }

    @Test fun terminalOnlyPacketDoesNotDuplicateTheRecordOrLoseItsSum() {
        val record=row(product("One long name "+"абв♡".repeat(24)))
        val roomy=encode(listOf(record)).packets.single()
        val split=encode(listOf(record),limits=CompactAiLimits(chars=roomy.chars-1)).packets
        assertEquals(2,split.size)
        val head=split.first().json().day()
        val tail=split.last().json().day()
        assertEquals(1,head.rows().size)
        assertFalse("daySum" in head)
        assertTrue(tail.rows().isEmpty())
        assertEquals(roomy.json().day().getValue("daySum"),tail.getValue("daySum"))
    }

    @Test fun differentlyOrderedDictionariesDoNotLeakIdsAcrossParts() {
        val first="A 100% 中文 café \"x\" ".repeat(7)
        val second="B 100% 中文 café \"y\" ".repeat(7)
        val a=listOf(first,second,first,second).map { row(product(it)) }
        val b=listOf(second,first,second,first).map { row(product(it),day=date.plusDays(1)) }
        // Find the actual one-day bound. A looser limit can admit both days
        // together using one dictionary since the lists contain the same names.
        var lower=1
        var limit=encode(a).packets.single().chars
        while(lower<limit) {
            val probe=(lower+limit)/2
            val fits=runCatching { encode(a,limits=CompactAiLimits(chars=probe,parts=1)) }.isSuccess
            if(fits) limit=probe else lower=probe+1
        }
        val packed=encode(a+b,AiDateRange(date,date.plusDays(1)),CompactAiLimits(chars=limit)).packets
        assertEquals(2,packed.size)
        packed.forEachIndexed { index,part ->
            val json=part.json()
            assertEquals("food_id",json.getValue("cols").jsonArray[1].jsonPrimitive.content)
            val dictionary=json.getValue("foods").jsonArray.primitiveStrings()
            val original=if(index==0) a else b
            assertEquals(original.map { compactFoodName(it.second.item.snapshot.name) },
                json.day(date.plusDays(index.toLong())).rows().map { dictionary[it[1].jsonPrimitive.int] })
            assertEquals(compactFoodName(original.first().second.item.snapshot.name),dictionary[0])
        }
    }

    @Test fun boundedSnapshotChargesDistinctUnicodeNamesBeforePacking() {
        val oversized=assertThrows(CompactAiLimit::class.java) {
            encode(listOf(row(product("漢".repeat(AI_COPY_TARGET_CHARS+10)))))
        }
        assertEquals(CompactAiLimitReason.RECORD_TOO_LARGE,oversized.reason)
        var read=0
        val distinct=generateSequence(0) { it+1 }.take(1000)
            .map { n -> read++; row(product("漢".repeat(2000)+n)) }
        val capped=assertThrows(CompactAiLimit::class.java) { encodeCompactAiCopy(dateRange,distinct.iterator()) }
        assertEquals(CompactAiLimitReason.TOO_MANY_PARTS,capped.reason)
        assertTrue(read in 1..46)
    }

    @Test fun largeRangeEventuallyRejectsWithoutLosingRowsOrTryingClipboard() {
        val start=LocalDate.parse("2024-01-01")
        val range=AiDateRange(start,LocalDate.parse("2026-12-31"))
        var read=0
        val source=generateSequence(0) { it+1 }.take(1096*12)
            .map { i -> read++; row(product("Synthetic " + "漢字".repeat(40) + i),day=start.plusDays(i/12L)) }
        val e=assertThrows(CompactAiLimit::class.java) {
            encodeCompactAiCopy(range,source.iterator())
        }
        assertEquals(CompactAiLimitReason.TOO_MANY_PARTS,e.reason)
        assertTrue(read in 1 until 1096*12)
        val tiny=assertThrows(CompactAiLimit::class.java) {
            encode(listOf(row(product("漢字".repeat(85)))),limits=CompactAiLimits(chars=960,bytes=230))
        }
        assertEquals(CompactAiLimitReason.RECORD_TOO_LARGE,tiny.reason)
    }
}
