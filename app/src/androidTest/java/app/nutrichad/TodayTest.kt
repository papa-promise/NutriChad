package app.nutrichad

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import java.time.*
import kotlinx.serialization.json.*
import org.junit.*
import org.junit.Assert.*

class TodayTest {
    @Test fun queuedFoodEditsSendOnlyChangedHistoricalTotalsAndSkipAReturnToBaseline() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val diary=Diary(Clock.fixed(Instant.parse("2026-03-02T10:00:00Z"),ZoneOffset.UTC),{ZoneOffset.UTC})
        val db=Room.inMemoryDatabaseBuilder(ctx,Local::class.java).build()
        val date=diary.today().minusDays(1)
        val day=date.toString()
        var remote=buildJsonObject { put("id",day) }
        var requests=0
        var writes=0
        var offline=false
        val api=Providers(ctx,"test.queued-food-edits") { url,_,patch,method ->
            if(url.endsWith("/athlete/0")) """{"id":"test"}"""
            else {
                assertTrue(url.endsWith("/wellness/$day"))
                requests++
                if(offline) throw java.io.IOException("fixture offline")
                if(method=="PUT") {
                    writes++
                    remote=JsonObject(remote+requireNotNull(patch))
                }
                remote.toString()
            }
        }
        var scheduled=0
        var track=false
        val store=Store(db,ctx.cacheDir,diary,autoNutritionAccount={ if(track) api.nutritionAccount() else null },
            nutritionEdited={ scheduled++ })
        try {
            api.disconnect("icu")
            api.connect("fixture")
            val food=Product("food","Example",Portion(100*SCALE,"г"),Nutrients(0,20*SCALE,0,0))
            store.confirm(diary.open(date).copy(items=listOf(Item(food)),changes=listOf(food)))
            api.syncDate(store,date,store.revision(day))
            val initialRequests=requests
            track=true
            fun edit(grams:Long,time:Int=540) {
                val row=store.load(day).rows.single().second
                store.edit(row,Portion(grams*SCALE,"г"),time,null)
            }
            edit(100,545)
            assertFalse(api.synced(day,store.revision(day)))
            assertTrue(store.pendingNutritionEdits().isEmpty())
            assertEquals(0,scheduled)
            edit(50)
            edit(100)
            assertEquals(2,scheduled)
            assertEquals(setOf(day),store.pendingNutritionEdits().keys)
            assertFalse(api.syncPendingNutrition(store))
            assertEquals(initialRequests,requests)
            assertTrue(store.pendingNutritionEdits().isEmpty())
            assertFalse(api.synced(day,store.revision(day)))
            edit(50)
            offline=true
            assertTrue(api.syncPendingNutrition(store))
            assertEquals(setOf(day),store.pendingNutritionEdits().keys)
            offline=false
            val reopened=Store(db,ctx.cacheDir,diary)
            assertFalse(api.syncPendingNutrition(reopened))
            assertEquals(2,writes)
            assertTrue(sameNumber(JsonPrimitive(10),remote.getValue("protein")))
            assertTrue(reopened.pendingNutritionEdits().isEmpty())
            assertTrue(api.synced(day,reopened.revision(day)))
            // Deleting the last owned value sends explicit clears for this same date.
            store.deleteEntry(store.load(day).rows.single().second.id)
            assertEquals(setOf(day),store.pendingNutritionEdits().keys)
            assertFalse(api.syncPendingNutrition(store))
            assertEquals(3,writes)
            assertEquals(JsonNull,remote.getValue("protein"))
            assertTrue(store.pendingNutritionEdits().isEmpty())
        } finally {
            api.disconnect("icu")
            ctx.deleteSharedPreferences("test.queued-food-edits")
            db.close()
        }
    }

    @Test fun selectedDateKeepsHistoricalOwnershipAndRevisionSeparate() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val diary=Diary(Clock.fixed(Instant.parse("2026-03-01T22:30:00Z"),ZoneOffset.UTC),{ZoneId.of("Europe/Moscow")})
        val db=Room.inMemoryDatabaseBuilder(ctx,Local::class.java).build()
        val store=Store(db,ctx.cacheDir,diary)
        val today=diary.today()
        val yesterday=today.minusDays(1)
        val date=yesterday.toString()
        val requests=mutableListOf<Pair<String,LocalDate>>()
        val remote=mutableMapOf<LocalDate,JsonObject>()
        var updateDuringRead:(()->Unit)?=null
        val api=Providers(ctx,"test.selected-date") { url,_,patch,method ->
            if(url.endsWith("/athlete/0")) """{"id":"test"}"""
            else {
                val requested=LocalDate.parse(url.substringAfterLast("/"))
                requests+=method to requested
                val current=remote[requested] ?: buildJsonObject { put("id",requested.toString()) }
                if(method=="PUT") remote[requested]=JsonObject(current+requireNotNull(patch))
                else updateDuringRead?.also { updateDuringRead=null }?.invoke()
                (remote[requested] ?: current).toString()
            }
        }
        try {
            api.disconnect("icu")
            api.connect("test")
            val food=Product("test","Example",Portion(100*SCALE,"г"),Nutrients(150*SCALE,0,0,0))
            val zero=food.copy(id="zero",nutrients=Nutrients(0,0,0,0))
            fun add(day:LocalDate,p:Product) = store.confirm(diary.open(day).copy(items=listOf(Item(p)),changes=listOf(p)))
            add(yesterday,food)
            fun selected(revision:String=store.revision(date))=api.syncDate(store,yesterday,revision)
            fun green()=api.synced(date,store.revision(date))
            selected()
            assertEquals(listOf(yesterday),requests.filter { it.first=="PUT" }.map { it.second })
            assertTrue(requests.all { it.second==yesterday })
            assertTrue(green())
            assertTrue(Providers(ctx,"test.selected-date").synced(date,store.revision(date)))
            assertFalse(api.synced(today.toString(),store.revision(today.toString())))
            val draft=diary.open(yesterday).copy(items=listOf(Item(zero)),changes=listOf(zero))
            assertTrue(green())
            add(today,food)
            assertTrue(green())
            store.confirm(draft)
            assertFalse(green())
            assertTrue(selected().patch.isEmpty())
            assertTrue(green())
            assertEquals(1,requests.count { it.first=="PUT" })
            val old=store.revision(date)
            add(yesterday,food)
            val before=requests.size
            assertTrue(runCatching { selected(old) }.isFailure)
            assertTrue(runCatching { api.syncDate(store,today.plusDays(1),"initial") }.isFailure)
            assertEquals(before,requests.size)
            updateDuringRead={ add(yesterday,zero) }
            assertTrue(runCatching { selected() }.isFailure)
            assertFalse(green())
            assertEquals(1,requests.count { it.first=="PUT" })
            remote[yesterday]=JsonObject(remote.getValue(yesterday)+("kcalConsumed" to JsonPrimitive(777)))
            assertEquals(setOf("kcalConsumed"),selected().conflicts)
            assertFalse(green())
            assertEquals(777,remote.getValue(yesterday).getValue("kcalConsumed").jsonPrimitive.int)
            api.sync(store)
            assertEquals(today,requests.last { it.first=="PUT" }.second)
            assertFalse(green())
        } finally {
            api.disconnect("icu")
            ctx.deleteSharedPreferences("test.selected-date")
            db.close()
        }
    }

    @Test fun localTodayWithRealRoomAndEncryptedReceipts() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val diary=Diary(Clock.fixed(Instant.parse("2026-03-01T22:30:00Z"),ZoneOffset.UTC),{ZoneId.of("Europe/Moscow")})
        val db=Room.inMemoryDatabaseBuilder(ctx,Local::class.java).build()
        var queued=0
        val store=Store(db,ctx.cacheDir,diary) { queued++ }
        val today=LocalDate.parse("2026-03-02")
        var remote=buildJsonObject { put("id",today.toString());put("weight",74) }
        val writes=mutableListOf<JsonObject>()
        var duringRead:(()->Unit)?=null
        val api=Providers(ctx,"test.today") { url,_,patch,method ->
            if(url.endsWith("/athlete/0")) """{"id":"test"}"""
            else {
                duringRead?.invoke()
                assertTrue(url.endsWith("/wellness/2026-03-02"))
                if(method=="PUT") {
                    writes+=requireNotNull(patch)
                    remote=JsonObject(remote+patch)
                }
                remote.toString()
            }
        }
        try {
            api.disconnect("icu")
            api.connect("test")
            val food=Product("p","Example",Portion(100*SCALE,"г"),Nutrients(150*SCALE,10*SCALE,6*SCALE,14*SCALE))
            store.confirm(diary.open(today.minusDays(1)).copy(items=listOf(Item(food)),changes=listOf(food)))
            assertTrue(api.sync(store).patch.isEmpty())
            val draft=diary.open(today).copy(items=listOf(Item(food,Portion(50*SCALE,"г"))))
            store.confirm(draft)
            assertEquals(2,queued)
            api.sync(store)
            assertEquals(nutritionFields.toSet(),writes.single().keys)
            assertEquals(75,remote.getValue("kcalConsumed").jsonPrimitive.int)
            api.sync(store)
            assertEquals(1,writes.size)
            val date=today.toString()
            val rev=store.revision(date)
            assertTrue(Providers(ctx,"test.today").synced(date,rev))
            duringRead={ error("offline") }
            assertTrue(runCatching { api.sync(store) }.isFailure)
            assertFalse(api.synced(date,rev))
            duringRead={
                val row=store.load(date).rows.single().second
                store.edit(row,row.item.portion,601,null)
            }
            assertTrue(runCatching { api.sync(store) }.isFailure)
            assertNotEquals(rev,store.revision(date))
            assertFalse(api.synced(date,store.revision(date)))
            duringRead=null
            val snack=food.copy(id="snack",nutrients=Nutrients(45*SCALE,null,null,11*SCALE))
            val mixed=diary.open(today).copy(items=listOf(Item(snack)),changes=listOf(snack))
            store.confirm(mixed)
            assertFalse(api.synced(date,store.revision(date)))
            remote=JsonObject(remote- "protein"- "fatTotal")
            val result=api.sync(store)
            assertEquals(setOf("protein","fatTotal"),result.totals!!.partial)
            assertEquals(nutritionFields.toSet(),writes.last().keys)
            assertEquals(5.0,remote.getValue("protein").jsonPrimitive.double,0.0)
            assertEquals(3.0,remote.getValue("fatTotal").jsonPrimitive.double,0.0)
            assertEquals(18.0,remote.getValue("carbohydrates").jsonPrimitive.double,0.0)
            assertTrue(api.synced(date,store.revision(date)))
            store.undo(mixed.id)
            assertFalse(api.synced(date,store.revision(date)))
            api.sync(store)
            val line=store.load(today.toString()).rows.single().second
            store.edit(line,food.base,600,null)
            remote=JsonObject(remote+("protein" to JsonPrimitive(33)))
            assertEquals(setOf("protein"),api.sync(store).conflicts)
            assertFalse(api.synced(date,store.revision(date)))
            assertEquals(150,remote.getValue("kcalConsumed").jsonPrimitive.int)
            store.undo(draft.id)
            api.sync(store)
            assertEquals(JsonNull,remote["kcalConsumed"])
            assertEquals(JsonPrimitive(33),remote["protein"])
            assertEquals(JsonPrimitive(74),remote["weight"])
            assertEquals(7,queued)
        } finally {
            api.disconnect("icu")
            ctx.deleteSharedPreferences("test.today")
            db.close()
        }
    }
}
