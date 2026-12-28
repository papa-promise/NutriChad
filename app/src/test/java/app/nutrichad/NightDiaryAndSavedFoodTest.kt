package app.nutrichad

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class NightDiaryAndSavedFoodTest {
    private val date=LocalDate.of(2026,12,27)
    private val natural=Settings(grouping=1)
    private val base=Portion(SCALE,"г")
    private val p=Product("a","A",base,Nutrients(number("1.49"),null,0,number("1.50")))
    private fun row(name:String,whenEaten:String,assigned:LocalDate=date):DiaryRow {
        val diary=Diary(Clock.fixed(Instant.parse(whenEaten),ZoneOffset.UTC),{ ZoneOffset.UTC },{ name })
        val (b,es)=diary.confirm(diary.open(assigned).copy(items=listOf(Item(p))))
        return b to es.single()
    }
    @Test fun yesterdayAndTodayAtSameClockTime() {
        val night=row("late","2026-12-28T02:28:00Z")
        val early=row("breakfast","2026-12-28T02:28:00Z",date.plusDays(1))
        val dinner=row("dinner","2026-12-27T23:34:00Z")
        val laterSave=(night.first.copy(createdAtMs=night.first.createdAtMs+1000) to
            night.second.copy(id="other",editedIso="2026-12-28T01:23:00Z"))
        assertEquals(3,night.group(natural))
        assertEquals(0,early.group(natural))
        assertEquals(1,(night.first to night.second.copy(item=Item(p,meal=1))).group(Settings(grouping=2)))
        assertEquals(0,row("older","2026-12-29T02:28:00Z").group(natural))
        for(mode in 0..1) assertEquals(listOf(dinner,laterSave,night),
            listOf(night,laterSave,dinner).inDiaryOrder(natural.copy(grouping=mode)))
        assertEquals("02:28",listOf(dinner,night,row("otherDay","2026-12-28T18:00:00Z",date.plusDays(1))).lastMealClock(date.toString()))
        assertEquals("23:34",listOf(early,dinner).lastMealClock(date.toString()))
    }
    @Test fun plusBeforeMidnightSaveAfter() {
        val morning=Diary(Clock.fixed(Instant.parse("2026-12-28T00:01:00Z"),ZoneOffset.UTC),{ ZoneOffset.UTC })
        val draft=Diary(Clock.fixed(Instant.parse("2026-12-27T23:59:00Z"),ZoneOffset.UTC),{ ZoneOffset.UTC }).open(date)
        val (b,es)=morning.confirm(draft.copy(items=listOf(Item(p))))
        assertEquals(date.toString(),b.diaryDay)
        assertEquals("00:01",listOf(b to es.single()).lastMealClock(b.diaryDay))
    }
    @Test fun wholeValuesAreRoundedOnce() {
        val a=Item(p)
        assertEquals("1",listOf(a).visibleWhole(0))
        assertEquals("3",listOf(a,a).visibleWhole(0))
        assertEquals("—",listOf(a).visibleWhole(1))
        assertEquals("0",listOf(a).visibleWhole(2))
        assertEquals("2",listOf(a).visibleWhole(3))
        assertEquals("706",diaryWhole("705.6".toBigDecimal()))
    }
    @Test fun libraryDeleteKeepsHistoryAndSharedMedia() {
        val hash="d".repeat(64)
        val a=p.copy(photoId=hash)
        val b=p.copy(id="b",name="B",photoId=hash)
        val c=b.copy(id="c",name="C")
        val unlogged=Archive(1,SCALE,listOf(a,b,c),emptyList(),emptyList(),listOf(Photo(hash,3)),Settings())
        val plan=unlogged.savedFoodDeletion("a")
        assertEquals(listOf("B","C"),plan.otherNames)
        assertTrue(plan.keepPhoto)
        val shared=unlogged.withoutSavedFood(plan)
        assertEquals(listOf(b,c),shared.products)
        assertEquals(unlogged.photos,shared.photos)
        val unique=unlogged.copy(products=listOf(a))
        assertTrue(unique.withoutSavedFood(unique.savedFoodDeletion("a")).photos.isEmpty())
        val noPhoto=unique.copy(products=listOf(p),photos=emptyList())
        assertTrue(noPhoto.withoutSavedFood(noPhoto.savedFoodDeletion("a")).products.isEmpty())
        val (batch,e)=row("row","2026-12-27T23:34:00Z")
        val logged=unique.copy(batches=listOf(batch),entries=listOf(e.copy(item=Item(a))))
        val deleted=logged.withoutSavedFood(logged.savedFoodDeletion("a"))
        for(v in listOf(deleted,deleted.combine(logged),logged.combine(deleted))) {
            v.checkData()
            assertFalse(v.products.single().saved)
            assertNull(v.products.single().photoId)
            assertEquals(logged.entries,v.entries)
            assertEquals(logged.photos,v.photos)
        }
    }
}
