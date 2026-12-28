package app.nutrichad

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class DiarySyncToolbarTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()

    @Test fun historicalTapKeepsItsDateAndCheckmarkTracksCommittedEntries() {
        val ctx=rule.activity
        val room=Room.inMemoryDatabaseBuilder(ctx,Local::class.java).build()
        val store=Store(room,ctx.cacheDir)
        val today=store.diary.today()
        val yesterday=today.minusDays(1)
        val future=today.plusDays(1)
        val remote=mutableMapOf<String,JsonObject>()
        val writes=java.util.concurrent.CopyOnWriteArrayList<String>()
        val started=CountDownLatch(1)
        val release=CountDownLatch(1)
        val namespace="diary-toolbar-test-${UUID.randomUUID()}"
        val providers=Providers(ctx,namespace) { url,_,body,method ->
            if(!url.contains("/wellness/")) {
                check(method=="GET" && url.endsWith("/athlete/0"))
                """{"id":"fixture"}"""
            } else {
                val date=url.substringAfterLast('/')
                if(date==yesterday.toString() && method=="GET" && started.count>0L) {
                    started.countDown()
                    check(release.await(10,TimeUnit.SECONDS))
                }
                check(method=="GET" || method=="PUT")
                val fields=remote[date] ?: JsonObject(mapOf("id" to JsonPrimitive(date)))
                if(method=="PUT") {
                    writes.add(date)
                    JsonObject(fields+checkNotNull(body)).also { remote[date]=it }.toString()
                } else fields.toString()
            }
        }
        fun fixture(id:String,energy:String)=Product(id,id,Portion(100*SCALE,"g"),
            Nutrients(number(energy),null,null,null))
        fun draft(day:LocalDate,p:Product)=store.diary.open(day).copy(changes=listOf(p),items=listOf(Item(p)))
        val palette=Themes(ctx.assets.open("AMOLED.json").bufferedReader().use { it.readText() },
            ctx.assets.open("Gruvbox.json").bufferedReader().use { it.readText() }).let { it.resolve(it.gruvbox) }
        try {
            providers.connect("fake-toolbar-key")
            store.confirm(draft(today,fixture("Today food","50")))
            store.confirm(draft(yesterday,fixture("Historical food","120")))
            providers.sync(store)
            assertEquals(listOf(today.toString()),writes.toList())
            writes.clear()

            val visible=mutableStateOf(yesterday to store.revision(yesterday.toString()))
            fun show(day:LocalDate) {
                val next=day to store.revision(day.toString())
                rule.runOnIdle { visible.value=next }
                rule.waitForIdle()
            }
            fun status(res:Int,day:LocalDate)=rule.onNodeWithContentDescription(ctx.getString(res,day.toString()))
            val host=rule.runOnIdle { ComposeView(ctx).also { ctx.setContentView(it) } }
            rule.waitForIdle()
            rule.runOnIdle {
                host.setContent {
                    CompositionLocalProvider(LocalPalette provides palette) {
                        MaterialTheme {
                            val (day,revision)=visible.value
                            DiarySyncToolbar(day,revision,store,providers)
                        }
                    }
                }
            }

            status(R.string.sync_idle_day,yesterday).assertHasClickAction().performClick()
            rule.waitUntil(5_000) { started.count==0L }
            status(R.string.sync_pending_day,yesterday).assertIsDisplayed()

            show(today)
            status(R.string.synced_day,today).assertIsDisplayed()
            status(R.string.sync_pending_day,yesterday).assertDoesNotExist()
            release.countDown()
            rule.waitUntil(5_000) { writes.size==1 }
            assertEquals(listOf(yesterday.toString()),writes.toList())
            rule.waitUntil(5_000) { providers.synced(yesterday.toString(),store.revision(yesterday.toString())) }
            status(R.string.synced_day,today).assertIsDisplayed()

            show(future)
            status(R.string.sync_idle_day,future).assertIsDisplayed().assertHasNoClickAction()
            show(yesterday)
            status(R.string.synced_day,yesterday).assertIsDisplayed()

            val original=store.totals(yesterday).values
            val zeroDraft=draft(yesterday,fixture("Zero historical item","0"))
            show(yesterday)
            status(R.string.synced_day,yesterday).assertIsDisplayed()

            store.confirm(draft(today,fixture("Other day addition","30")))
            show(yesterday)
            status(R.string.synced_day,yesterday).assertIsDisplayed()

            store.confirm(zeroDraft)
            assertEquals(original,store.totals(yesterday).values)
            show(yesterday)
            status(R.string.sync_idle_day,yesterday).assertIsDisplayed().assertHasClickAction()
            status(R.string.synced_day,yesterday).assertDoesNotExist()
            assertEquals(listOf(yesterday.toString()),writes.toList())
        } finally {
            release.countDown()
            room.close()
            ctx.getSharedPreferences(namespace,Context.MODE_PRIVATE).edit().clear().commit()
            ctx.getSharedPreferences("$namespace.status",Context.MODE_PRIVATE).edit().clear().commit()
        }
    }
}
