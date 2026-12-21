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
        val yogurt=Product("a","Yogurt",base,Nutrients(70*SCALE,null,null,null))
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
                store.apply(Settings(grouping=2))
                store.confirm(store.diary.open(day).copy(changes=cards,
                    items=listOf(Item(yogurt,base.copy(amount=180*SCALE),0),Item(remote,meal=1))))
                assertNotNull(store.caffeineHistory().firstMissingMs)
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
                val entry=store.load(to).rows.single().second
                val history=store.caffeineHistory()
                assertEquals(50.0,history.doses.single().mg,0.0)
                assertNotNull(history.firstMissingMs)
                assertEquals(150*SCALE,store.latest("a")!!.amount)
                assertEquals(base,Item(store.load(to).products.single { it.id=="a" }).portion)
                store.edit(entry,entry.item.portion,545,0,from)
                assertTrue(store.load(to).rows.isEmpty())
                assertEquals(listOf("a","b"),store.load(from).rows.map { it.second.item.snapshot.id })
                store.update("delete") { it.discard("entry",setOf(entry.id)) }
                assertTrue(store.doses().isEmpty())
                val tea=store.load(from).rows.single().second
                store.edit(tea,tea.item.portion,545,1,from,0L)
                val explicitZero=store.caffeineHistory()
                assertNull(explicitZero.firstMissingMs)
                assertEquals(0.0,explicitZero.doses.single().mg,0.0)
                assertNull(store.latest("a"))
                store.snapshot().checkData()
            }
        } finally { ctx.deleteDatabase(name) }
    }
}
