package app.nutrichad

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.*
import java.util.zip.*

class DiaryTest {
    private val base = Portion(number("100"),"г")
    private val p = Product("p","Орех",base,Nutrients(number("500"),null,null,null))
    private val diary = Diary(Clock.fixed(Instant.parse("2026-12-19T21:05:00Z"),ZoneOffset.UTC),
        { ZoneId.of("Europe/Moscow") })
    private val draft = diary.open(LocalDate.parse("2026-12-19")).copy(items = List(12) { Item(p) })

    @Test fun midnightAndCopies() {
        val (batch,lines) = diary.confirm(draft)
        assertEquals(12,lines.distinctBy { it.id }.size)
        assertEquals(setOf(batch.id),lines.map { it.batchId }.toSet())
        assertEquals("2026-12-19",batch.diaryDay)
        assertEquals("2026-12-20T00:05+03:00",batch.iso)
        val changed = p.copy(nutrients = Nutrients(null,number("10"),null,null))
        val both = listOf(lines.first().item,Item(changed))
        assertEquals("500,0*",both.total(0))
        assertEquals("10,0*",both.total(1))
        assertEquals("—",both.total(2))
    }
    @Test fun mealDoesNotMoveLateEntriesOrChangeTheSchedule() {
        val (batch,lines)=diary.confirm(draft.copy(items=listOf(Item(p,meal=1),Item(p))))
        val rows=lines.map { batch to it }
        assertEquals("2026-12-19",batch.diaryDay)
        assertEquals("2026-12-20T00:05+03:00",batch.iso)
        assertEquals(listOf(0,0),rows.map { it.group(Settings(grouping=0)) })
        assertEquals(listOf(3,3),rows.map { it.group(Settings(grouping=1)) })
        assertEquals(listOf(1,4),rows.map { it.group(Settings(grouping=2)) })
        assertEquals(rows,rows.inDiaryOrder(Settings(grouping=1)))
    }

    @Test fun arithmetic() {
        val item = Item(p,Portion(number("0,098"),"г"))
        assertEquals("1,0",listOf(item,item).total(0))
        val n = Nutrients(number("130"),number("17"),number("5"),number("2"))
        assertEquals("9",n.warning())
        assertNull(n.copy(kcal = number("121.99")).warning())
        assertEquals("1",n.copy(kcal = number("122")).warning())
        assertEquals(number("121"),n.copy(kcal = null).calculate()?.kcal)
        assertNull(p.nutrients.calculate())
        assertThrows(IllegalArgumentException::class.java) { number("999999999999999") }
        assertThrows(IllegalArgumentException::class.java) { number("-1") }
    }
    @Test fun backup() {
        val bytes = byteArrayOf(1,2,3)
        val id = bytes.digest()
        val (batch,lines) = diary.confirm(draft)
        val a = Archive(1,SCALE,listOf(p.copy(photoId = id)),listOf(batch),lines,listOf(Photo(id,3)),Settings())
        val file = File.createTempFile("test",".zip")
        try {
            Transfer.write(file,a) { bytes }
            assertEquals(a,Transfer.read(file).data)
            assertThrows(IllegalArgumentException::class.java) { Transfer.write(file,a) { byteArrayOf(0) } }
            val r = Transfer.read(file)
            assertEquals(1,r.missing)
            assertNull(r.data.products.single().photoId)
            assertThrows(IllegalArgumentException::class.java) { a.copy(version = 3).checkData() }
            assertThrows(IllegalArgumentException::class.java) { a.copy(entries = lines+lines).checkData() }
            assertThrows(IllegalArgumentException::class.java) { a.copy(products = emptyList()).checkData() }
            ZipOutputStream(file.outputStream()).use { it.putNextEntry(ZipEntry("../bad")) }
            assertThrows(IllegalArgumentException::class.java) { Transfer.read(file) }
        } finally { file.delete() }
    }
}
