package app.nutrichad

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class DiaryNutritionEditTest {
    @Test fun queuesOnlyChangedNutritionDaysAndAcknowledgesOnlyTheSentRevision() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val room=Room.inMemoryDatabaseBuilder(ctx,Local::class.java).build()
        try {
            var notifications=0
            val account="isolated-test-account"
            var track=false
            val store=Store(room,ctx.cacheDir,autoNutritionAccount={ if(track) account else null },
                nutritionEdited={ notifications++ })
            val today=store.diary.today()
            val old=today.minusDays(1)
            val other=today.minusDays(2)
            val future=today.plusDays(2)
            val base=Portion(100*SCALE,"г")
            fun food(id:String,protein:String?)=Product(id,id,base,
                Nutrients(number("0"),protein?.let { number(it) },null,null))
            fun add(day:LocalDate,p:Product) {
                val draft=store.diary.open(day).copy(changes=listOf(p),items=listOf(Item(p)))
                store.confirm(draft)
            }
            fun row(day:LocalDate,id:String)=store.load(day.toString()).rows.single { it.second.item.snapshot.id==id }
            fun minute(day:LocalDate,id:String)=row(day,id).time().toLocalTime().toSecondOfDay()/60
            fun edit(day:LocalDate,id:String,portion:Portion?=null,at:Int=minute(day,id),target:LocalDate?=null) {
                val entry=row(day,id).second
                store.edit(entry,portion?:entry.item.portion,at,entry.item.meal,target?.toString())
            }
            fun pending(vararg days:LocalDate) {
                assertEquals(days.associate { it.toString() to account },store.pendingNutritionEdits())
            }
            fun ack(day:LocalDate,revision:String=store.revision(day.toString()),owner:String=account) {
                store.finishNutritionEdit(day.toString(),owner,revision)
            }

            val known=food("known","2")
            add(old,known)
            add(old,food("old-unknown",null))
            add(other,food("other-unknown",null))
            add(today,food("zero","0"))
            track=true
            // Seed records were added before automatic sync was enabled.
            pending()
            assertEquals(0,notifications)
            val todayRevision=store.revision(today.toString())
            val before=store.totals(old).values

            store.saveProduct(known.copy(name="Changed catalog name"))
            edit(old,"known",at=(minute(old,"known")+60)%1440)
            pending()
            assertEquals(0,notifications)
            assertEquals(before,store.totals(old).values)

            edit(old,"known",portion=base.copy(amount=200*SCALE))
            pending(old)
            assertEquals(1,notifications)
            val changed=store.totals(old).values
            assertEquals(setOf("protein"),(before.keys+changed.keys).filterTo(mutableSetOf()) { before[it]!=changed[it] })
            assertEquals(todayRevision,store.revision(today.toString()))

            val attemptedRevision=store.revision(old.toString())
            edit(old,"known",portion=base.copy(amount=300*SCALE))
            assertNotEquals(attemptedRevision,store.revision(old.toString()))
            ack(old,attemptedRevision)
            pending(old)
            ack(old,owner="another-account")
            pending(old)
            ack(old)
            pending()

            edit(old,"known",target=other)
            pending(old,other)
            assertFalse("protein" in store.totals(old).values)
            assertTrue("protein" in store.totals(other).values)
            ack(old)
            ack(other)
            pending()

            edit(today,"zero",target=old)
            pending(today,old)
            assertTrue(sameNumber(store.totals(old).values["protein"],kotlinx.serialization.json.JsonPrimitive(0)))
            ack(today)
            ack(old)
            pending()

            edit(other,"known",target=future)
            pending(other)
            assertFalse("protein" in store.totals(other).values)
            assertTrue("protein" in store.totals(future).values)
            ack(other)
            pending()
            val extra=food("other-add","4")
            add(other,extra)
            pending(other)
            ack(other)
            store.deleteEntry(row(other,"other-add").second.id)
            pending(other)
            ack(other)
            add(old,extra)
            ack(old)
            store.undo(row(old,"other-add").first.id)
            pending(old)
        } finally {
            room.close()
        }
    }
}
