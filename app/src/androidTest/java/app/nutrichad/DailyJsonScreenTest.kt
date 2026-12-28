package app.nutrichad

import android.app.Instrumentation
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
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
                sent.set(Intent(intent))
                return Instrumentation.ActivityResult(0,null)
            }
        }
        instrumentation.addMonitor(monitor)
        fun waitText(value:String)=rule.waitUntil(10_000) {
            // The system clipboard overlay can briefly obscure the app window.
            runCatching { rule.onAllNodesWithText(value).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
        }
        fun activate(value:String) {
            waitText(value)
            rule.onNodeWithText(value).assertIsEnabled()
                .performSemanticsAction(SemanticsActions.OnClick) { click -> check(click()) }
        }
        try {
            rule.runOnIdle { ctx.setContent {
                App(store,Files(ctx.contentResolver,store),themes,SystemThemePreference(ctx),0)
            } }
            waitText(food.name)
            val share=ctx.getString(R.string.share_action)
            val clipboard=ctx.getSystemService(ClipboardManager::class.java)
            for(report in listOf(false,true)) {
                activate("⋯")
                if(report) {
                    val stats=ctx.getString(R.string.stats_title)
                    activate(stats)
                    // The fixture has one report day. Its keyed item is followed by
                    // the daily totals, share label, image action, and TXT/JSON footer.
                    waitText("‹  "+stats)
                    val reportList=rule.onNode(hasScrollToIndexAction())
                    var loggedDayIndex=-1
                    rule.waitUntil(10_000) {
                        val node=reportList.fetchSemanticsNode()
                        loggedDayIndex=rule.runOnIdle {
                            node.config[SemanticsProperties.IndexForKey](day.toString())
                        }
                        loggedDayIndex>=0
                    }
                    reportList.performScrollToIndex(loggedDayIndex+4)
                    activate("JSON")
                } else {
                    activate(share)
                    activate("JSON · $day")
                }
                waitText(expected)
                // Check the Android Sharesheet before Copy can put an OS overlay over the app.
                activate(share)
                rule.waitUntil(10_000) { sent.get()!=null }
                val chooser=requireNotNull(sent.getAndSet(null))
                val intent=requireNotNull(IntentCompat.getParcelableExtra(chooser,Intent.EXTRA_INTENT,Intent::class.java))
                assertEquals("application/json",intent.type)
                val uri=requireNotNull(IntentCompat.getParcelableExtra(intent,Intent.EXTRA_STREAM,Uri::class.java))
                assertTrue(uri.toString().endsWith(".json"))
                assertArrayEquals(expected.toByteArray(),requireNotNull(ctx.contentResolver.openInputStream(uri)).use { it.readBytes() })

                activate(ctx.getString(R.string.copy_day))
                waitText(ctx.getString(R.string.day_copied))
                var copiedText:String?=null
                rule.waitUntil(10_000) {
                    // Android only exposes the real clipboard to a focused app. Read on
                    // the UI thread and wait for access to return, not a guessed delay.
                    instrumentation.runOnMainSync {
                        copiedText=clipboard.primaryClip?.getItemAt(0)?.text?.toString()
                    }
                    copiedText!=null
                }
                assertEquals(expected,copiedText)
                activate("‹  $day  ·  JSON")
            }
        } finally {
            instrumentation.removeMonitor(monitor)
            rule.runOnIdle { ctx.setContent {} }
            db.close()
        }
    }
}
