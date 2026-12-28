package app.nutrichad

import android.app.Instrumentation
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.content.IntentCompat
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.atomic.AtomicReference
import org.junit.*
import org.junit.Assert.*

class DailyJsonScreenTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()

    @Test fun diaryAndReportDeliverThePreviewAsJson() {
        val ctx=rule.activity
        val db=Room.inMemoryDatabaseBuilder(ctx,Local::class.java).build()
        val store=Store(db,ctx.cacheDir)
        val day=store.diary.today()
        val food=Product("rice","Test rice",Portion(SCALE,"г"),Nutrients(number("1.49"),0,null,null))
        store.confirm(store.diary.open(day).copy(changes=listOf(food),items=listOf(Item(food),Item(food))))
        val expected=dailyJson(day,store.load(day.toString()),false)
        fun asset(s:String)=ctx.assets.open("$s.json").bufferedReader().use { it.readText() }
        val themes=Themes(asset("AMOLED"),asset("Gruvbox"))
        val sent=AtomicReference<Intent>()
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val monitor=object:Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent:Intent):Instrumentation.ActivityResult? {
                if(intent.action!=Intent.ACTION_CHOOSER) return null
                sent.set(IntentCompat.getParcelableExtra(intent,Intent.EXTRA_INTENT,Intent::class.java))
                return Instrumentation.ActivityResult(0,null)
            }
        }
        instrumentation.addMonitor(monitor)
        fun waitText(value:String)=rule.waitUntil(10000) {
            // Android clipboard overlay briefly hides the Compose window.
            runCatching { rule.onAllNodesWithText(value).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
        }
        try {
            rule.runOnIdle { ctx.setContent {
                App(store,Files(ctx.contentResolver,store),themes,SystemThemePreference(ctx),0)
            } }
            waitText(food.name)
            val share=ctx.getString(R.string.share_action)
            for(report in listOf(false,true)) {
                rule.onNodeWithText("⋯").performClick()
                if(report) {
                    rule.onNodeWithText(ctx.getString(R.string.stats_title)).performClick()
                    rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("JSON"))
                    rule.onNodeWithText("JSON").performClick()
                } else {
                    rule.onNodeWithText(share).performClick()
                    rule.onNodeWithText("JSON · $day").performClick()
                }
                waitText(expected)
                rule.onNodeWithText(ctx.getString(R.string.copy_day)).performClick()
                waitText(ctx.getString(R.string.day_copied))
                val clip=ctx.getSystemService(ClipboardManager::class.java).primaryClip
                assertEquals(expected,requireNotNull(clip).getItemAt(0).text.toString())
                Thread.sleep(3500) // Allow the system clipboard preview to dismiss before the next action.
                waitText(share)
                rule.onNodeWithText(share).performClick()
                rule.waitUntil(10000) { sent.get()!=null }
                val intent=sent.getAndSet(null)
                assertEquals("application/json",intent.type)
                val uri=requireNotNull(IntentCompat.getParcelableExtra(intent,Intent.EXTRA_STREAM,Uri::class.java))
                assertTrue(uri.toString().endsWith(".json"))
                assertArrayEquals(expected.toByteArray(),requireNotNull(ctx.contentResolver.openInputStream(uri)).use { it.readBytes() })
                rule.onNodeWithText("‹  $day  ·  JSON").performClick()
            }
        } finally {
            instrumentation.removeMonitor(monitor)
            rule.runOnIdle { ctx.setContent {} }
            db.close()
        }
    }
}
