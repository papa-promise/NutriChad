package app.nutrichad

import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Looper
import androidx.core.content.IntentCompat
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.OutputStream
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.Locale
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class AiRangeDeliveryTest {
    @Test fun streamsThreeYearsToDocumentAndSharesWithAFileGrant() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val db=Room.inMemoryDatabaseBuilder(ctx,Local::class.java).build()
        val store=Store(db,ctx.cacheDir)
        val start=LocalDate.parse("2024-01-01")
        val end=LocalDate.parse("2026-12-31")
        val range=AiDateRange(start,end)
        val dayCount=1096
        val servings=12
        val q=db.queries()
        val product=Product("rice","Тест Rice",Portion(100*SCALE,"г"),Nutrients(137258951L,3877000L,0L,null,
            mapOf(5 to 3070000L,8 to 53000000L,18 to 19234000L)),providerKey="EXCLUDE_PROVIDER")
        val file=File.createTempFile("range-document-", ".txt",ctx.cacheDir)
        try {
            // Use one transaction: seeding should not exercise incremental write performance.
            db.runInTransaction {
                q.card(Card(product.id,product.name.key(),null,Json.encodeToString(product)))
                for (offset in -1..dayCount) {
                    val day=start.plusDays(offset.toLong())
                    val t=OffsetDateTime.parse("${if(offset==0) day.plusDays(1) else day}T00:19:00+03:00")
                    val batch=Batch("batch-$offset",day.toString(),t.toInstant().toEpochMilli(),
                        "Europe/Moscow",t.offset.totalSeconds,t.toString())
                    q.group(GroupRow(batch.id,batch.diaryDay,batch.eatenAtMs,Json.encodeToString(batch)))
                    repeat(servings) { pos ->
                        val entry=Entry("$offset-$pos",batch.id,pos,Item(
                            if (offset in 0 until dayCount) product else product.copy(name="EXCLUDE_OUTSIDE"),
                            Portion(125*SCALE,"г"),meal=2))
                        q.line(Line(entry.id,batch.id,pos,product.id,null,Json.encodeToString(entry)))
                    }
                }
            }

            var maxChunk=0
            var visits=0
            writeAiRangeDocument(ctx,Uri.fromFile(file)) { real ->
                val measured=object:OutputStream() {
                    override fun write(b:Int)=real.write(b)
                    override fun write(b:ByteArray,off:Int,len:Int) {
                        maxChunk=maxOf(maxChunk,len)
                        real.write(b,off,len)
                    }
                }
                store.writeAiRange(range,measured) {
                    assertNotEquals(Looper.getMainLooper(),Looper.myLooper())
                    visits++
                }
            }
            assertTrue(file.length()>AI_COPY_MAX_BYTES)
            assertTrue("chunk size: $maxChunk",maxChunk in 1..8192)
            assertEquals(dayCount*(servings+1),visits)
            file.inputStream().bufferedReader(Charsets.UTF_8).use { stream ->
                val header=stream.readLine()
                assertTrue(header.contains("\"start_date\":\"$start\""))
                assertTrue(header.contains("\"end_date\":\"$end\""))
                // Each line is a separate day object; verification also avoids a giant string.
                repeat(dayCount) { i ->
                    val line=stream.readLine().removeSuffix(",")
                    assertFalse(line.contains("EXCLUDE_PROVIDER"))
                    assertFalse(line.contains("EXCLUDE_OUTSIDE"))
                    assertTrue(line.contains("Тест Rice"))
                    val day=Json.parseToJsonElement(line).jsonObject
                    assertEquals(start.plusDays(i.toLong()).toString(),day.getValue("date").jsonPrimitive.content)
                    assertEquals(servings,day.getValue("entries").jsonArray.size)
                    assertEquals("2058.884265",day.getValue("totals").jsonObject.getValue("kcal").jsonPrimitive.content)
                    assertEquals(JsonNull,day.getValue("totals").jsonObject.getValue("carbs_g"))
                    if(i==0) {
                        val first=day.getValue("entries").jsonArray.first().jsonObject
                        assertEquals("2024-01-02T00:19+03:00",first.getValue("timestamp").jsonPrimitive.content)
                    }
                }
                assertEquals("]}",stream.readLine())
            }

            val tiny=AiDateRange(start,start)
            val copied=aiClipboardText { store.writeAiRange(tiny,it) }
            val send=prepareAiRangeShare(ctx,tiny) { store.writeAiRange(tiny,it) }
            assertEquals(Intent.ACTION_SEND,send.action)
            assertEquals("text/plain",send.type)
            assertNull(send.getStringExtra(Intent.EXTRA_TEXT))
            assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION!=0)
            val uri=requireNotNull(IntentCompat.getParcelableExtra(send,Intent.EXTRA_STREAM,Uri::class.java))
            assertEquals("content",uri.scheme)
            assertEquals(uri,send.clipData?.getItemAt(0)?.uri)
            assertEquals(copied,ctx.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() })
            assertThrows(AiCopyLimit::class.java) { aiClipboardText { store.writeAiRange(range,it) } }
            val compact=store.prepareCompactAiCopy(tiny)
            assertTrue(compact.chars<=AI_COPY_TARGET_CHARS)
            assertTrue(compact.bytes<=AI_COPY_MAX_BYTES)
            val compactDay=Json.parseToJsonElement(compact.text).jsonObject.getValue("days").jsonObject
                .getValue(start.toString()).jsonObject
            assertEquals(servings,compactDay.getValue("rows").jsonArray.size)
            assertEquals(2059,compactDay.getValue("daySum").jsonArray[0].jsonPrimitive.int)
            assertFalse(compact.text.contains("EXCLUDE_PROVIDER"))
            assertThrows(AiCopyLimit::class.java) { store.prepareCompactAiCopy(range) }
            val sameRangeTxt=File.createTempFile("same-range-save-", ".txt",ctx.cacheDir)
            try {
                writeAiRangeDocument(ctx,Uri.fromFile(sameRangeTxt)) { store.writeAiRange(tiny,it) }
                assertArrayEquals(copied.toByteArray(Charsets.UTF_8),sameRangeTxt.readBytes())
            } finally { sameRangeTxt.delete() }

            val sparse=AiDateRange(start.minusYears(3),start)
            val sparseCopy=store.prepareCompactAiCopy(sparse)
            val expectedDays=listOf(start.minusDays(1),start).map { it.toString() }
            assertEquals(expectedDays,Json.parseToJsonElement(sparseCopy.text).jsonObject
                .getValue("days").jsonObject.keys.toList())
            val sparseSend=prepareAiRangeShare(ctx,sparse) { store.writeAiRange(sparse,it) }
            val sparseUri=requireNotNull(IntentCompat.getParcelableExtra(sparseSend,Intent.EXTRA_STREAM,Uri::class.java))
            val sparseFile=File.createTempFile("sparse-range-save-", ".txt",ctx.cacheDir)
            try {
                writeAiRangeDocument(ctx,Uri.fromFile(sparseFile)) { store.writeAiRange(sparse,it) }
                val shared=requireNotNull(ctx.contentResolver.openInputStream(sparseUri)).use { it.readBytes() }
                assertArrayEquals(shared,sparseFile.readBytes())
                val exact=Json.parseToJsonElement(shared.decodeToString()).jsonObject
                assertEquals(sparse.start.toString(),exact.getValue("start_date").jsonPrimitive.content)
                assertEquals(sparse.end.toString(),exact.getValue("end_date").jsonPrimitive.content)
                assertEquals(expectedDays,exact.getValue("days").jsonArray.map {
                    it.jsonObject.getValue("date").jsonPrimitive.content
                })
            } finally { sparseFile.delete() }

            val legacyDay=store.load(start.toString())
            fun legacy(locale:Locale,extra:String):JsonObject {
                val config=Configuration(ctx.resources.configuration).apply { setLocale(locale) }
                val c=ctx.createConfigurationContext(config)
                val entry=Json.parseToJsonElement(dayContent(c,start,legacyDay,true)).jsonObject
                    .getValue("entries").jsonArray.first().jsonObject
                assertTrue(extra in entry.getValue("nutrition").jsonObject)
                return entry
            }
            val en=legacy(Locale.ENGLISH,"Caffeine, mg")
            val ru=legacy(Locale.forLanguageTag("ru"),"Кофеин, мг")
            val ai=Json.parseToJsonElement(copied).jsonObject.getValue("days").jsonArray.first().jsonObject
                .getValue("entries").jsonArray.first().jsonObject
            assertEquals(en.getValue("timestamp"),ai.getValue("timestamp"))
            val stable=ai.getValue("nutrition").jsonObject
            assertEquals(stable.getValue("kcal").jsonPrimitive.content.toBigDecimal(),
                en.getValue("nutrition").jsonObject.getValue("kcal").jsonPrimitive.content.toBigDecimal().stripTrailingZeros())
            assertEquals(stable.getValue("caffeine_mg").jsonPrimitive.content.toBigDecimal(),
                ru.getValue("nutrition").jsonObject.getValue("Кофеин, мг").jsonPrimitive.content.toBigDecimal().stripTrailingZeros())
        } finally {
            file.delete()
            db.close()
        }
    }
}
