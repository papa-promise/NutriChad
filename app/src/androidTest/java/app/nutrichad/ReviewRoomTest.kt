package app.nutrichad

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.util.UUID

class ReviewRoomTest {
    @Test fun savedPortionAndSingleRowMoveSurviveRestart() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val name=UUID.randomUUID().toString()
        val day=LocalDate.now()
        val from=day.toString()
        val to=day.minusDays(1).toString()
        val base=Portion(100*SCALE,"г")
        val yogurt=Product("a","Yogurt",base,Nutrients(70*SCALE,null,null,null,mapOf(14 to number("2.5"),16 to 0L)))
        val remote=yogurt.copy(id="b",name="Tea",saved=false,providerKey="fs/10")
        val cards=listOf(yogurt,remote)
        fun open()=Room.databaseBuilder(ctx,Local::class.java,name).build()
        fun withDb(block:(Local)->Unit) {
            val db=open()
            try { block(db) } finally { db.close() }
        }
        try {
            withDb { db ->
                val store=Store(db,ctx.cacheDir)
                assertEquals(30.0,store.load(from).settings.caffeineTarget,0.0)
                store.apply(Settings(grouping=2,caffeineTarget=25.0))
                store.confirm(store.diary.open(day).copy(changes=cards,
                    items=listOf(Item(yogurt,base.copy(amount=180*SCALE),0),Item(remote,meal=1))))
                assertNull(store.load(from).rows.first().second.item.value(18))
                assertTrue(store.doses().isEmpty())
                fun mine()=SearchCatalog(store.load(from).products,emptyList()).rows
                assertEquals(1,mine().size)
                store.saveProduct(remote.copy(saved=true))
                store.saveProduct(remote.copy(saved=true,id="duplicate"))
                assertEquals(2,mine().size)
                val old=store.load(from).rows.first().second
                val rev=store.revision(from)
                store.edit(old,base.copy(amount=150*SCALE),545,0,to,50*SCALE)
                assertNotEquals(rev,store.revision(from))
                assertNotEquals("initial",store.revision(to))
                assertEquals("b",store.load(from).rows.single().second.item.snapshot.id)
                val moved=store.load(to).rows.single()
                assertEquals(old.id,moved.second.id)
                assertEquals("09:05",moved.time().toLocalTime().toString().take(5))
                assertEquals(0,moved.second.item.meal)
                assertEquals(50.0,store.doses().single().mg,0.0)
                val txt=dayContent(ctx,day.minusDays(1),store.load(to),false)
                assertTrue(txt.contains("09:05 Yogurt"))
                assertTrue(txt.indexOf(ctx.meals(store.load(to).settings).first()) in 1 until txt.indexOf("09:05"))
                assertFalse(txt.contains("Tea"))
                store.snapshot().checkData()
            }
            withDb { db ->
                val store=Store(db,ctx.cacheDir)
                val settings=store.load(to).settings
                assertEquals(25.0,settings.caffeineTarget,0.0)
                val reopened=store.load(from)
                val reopenedFood=reopened.products.single { it.id=="b" }
                assertEquals(number("2.5"),reopenedFood.nutrients.extras[14])
                assertEquals(0L,reopenedFood.nutrients.extras[16])
                assertNull(reopenedFood.nutrients.extras[13])
                assertEquals(2.5,reopened.rows.single().second.item.value(14)!!.toDouble(),0.0)
                val history=store.diaryDoses()
                val at=history.single().dose.ms
                fun forecast(day:String)=store.diaryDoses().thresholdOn(day,at,settings.caffeineHours,settings.caffeineTarget)
                assertEquals(at+5*3600000L,forecast(to)!!.crossing!!.toEpochMilli())
                assertNull(forecast(from))
                val entry=store.load(to).rows.single().second
                assertEquals(50.0,store.doses().single().mg,0.0)
                assertNull(store.load(from).rows.single().second.item.value(18))
                assertEquals(150*SCALE,store.latest("a")!!.amount)
                assertEquals(base,Item(store.load(to).products.single { it.id=="a" }).portion)
                store.edit(entry,entry.item.portion,545,0,from)
                assertTrue(store.load(to).rows.isEmpty())
                assertNull(forecast(to))
                assertEquals(from,store.diaryDoses().single().day)
                assertEquals(listOf("a","b"),store.load(from).rows.map { it.second.item.snapshot.id })
                store.update("delete") { it.discard("entry",setOf(entry.id)) }
                assertTrue(store.doses().isEmpty())
                val tea=store.load(from).rows.single().second
                store.edit(tea,tea.item.portion,545,1,from,0L)
                assertEquals(0.0,store.doses().single().mg,0.0)
                assertEquals(0L,store.load(from).rows.single().second.item.caffeineMg)
                assertNull(store.diaryDoses().thresholdOn(from,Long.MAX_VALUE,5.0,25.0))
                assertNull(store.latest("a"))
                store.snapshot().checkData()
            }
        } finally { ctx.deleteDatabase(name) }
    }
}
