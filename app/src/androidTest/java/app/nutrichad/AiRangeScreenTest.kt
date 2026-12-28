package app.nutrichad

import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import androidx.room.Room
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.serialization.json.*
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTestApi::class)
class AiRangeScreenTest {
    // Queue frame continuations for the UI-thread idler instead of resuming on the export worker.
    @get:Rule val rule=createAndroidComposeRule<MainActivity>(effectContext=StandardTestDispatcher())

    @Test fun shareMenuAnchorsRangeToChosenDayAndFilePickerCancelKeepsIt() {
        val ctx=rule.activity
        val day=(ctx.application as NutriApp).store.diary.today().minusDays(1)
        fun tr(id:Int)=ctx.getString(id)
        rule.onNodeWithContentDescription(tr(R.string.prev_day)).performClick()
        rule.onNodeWithContentDescription(tr(R.string.day_menu)).performClick()
        rule.onNodeWithText(tr(R.string.share_action)).performClick()
        for (f in listOf("JSON","TXT","IMG")) rule.onNodeWithText("$f · $day").assertIsDisplayed()
        rule.onNodeWithText("AI").performClick()
        rule.onNodeWithText(tr(R.string.ai_date_range)).assertIsDisplayed()
        assertEquals(2,rule.onAllNodesWithText(day.toString(),useUnmergedTree=true).fetchSemanticsNodes().size)
        rule.onNodeWithText(tr(R.string.ai_continue)).performClick()
        val range=ctx.getString(R.string.ai_range_display,day.toString(),day.toString())
        rule.onNodeWithText(range).assertIsDisplayed()
        rule.onAllNodes(hasAnyAncestor(hasTestTag("ai-range-body")) and hasText("\"basis\":\"consumed\"",substring=true))
            .assertCountEquals(0)
        rule.onNodeWithTag("ai-action-copy").performClick()
        rule.waitUntil(10000) { rule.onAllNodesWithText(tr(R.string.day_copied)).fetchSemanticsNodes().isNotEmpty() }
        val clipboard=requireNotNull(ctx.getSystemService(ClipboardManager::class.java))
        val copied=rule.runOnIdle {
            Json.parseToJsonElement(requireNotNull(clipboard.primaryClip).getItemAt(0).text.toString()).jsonObject
        }
        assertTrue(copied.getValue("days").jsonObject.isEmpty())
        assertEquals(1,copied.getValue("v").jsonPrimitive.int)
        assertEquals("consumed",copied.getValue("basis").jsonPrimitive.content)
        assertFalse("part" in copied)
        assertFalse("id" in copied)

        // Enter the real OS document picker, then back out without modifying the diary/range.
        rule.onNodeWithTag("ai-action-save").performClick()
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        rule.waitUntil(12000) {
            instrumentation.uiAutomation.rootInActiveWindow?.packageName?.toString()?.contains("documentsui")==true
        }
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        rule.waitUntil(10000) { rule.onAllNodesWithText(range).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(range).assertIsDisplayed()
        rule.onNodeWithTag("ai-action-save").assertIsEnabled()
        rule.onNodeWithTag("ai-action-copy").assertIsEnabled()
    }

    @Test fun oversizedCompactCopyKeepsPreviousClipboardAndFileActions() {
        val ctx=rule.activity
        val db=Room.inMemoryDatabaseBuilder(ctx,Local::class.java).build()
        val store=Store(db,ctx.cacheDir)
        try {
            val day=store.diary.today()
            val foods=List(56) { i ->
                Product("synthetic-$i","Synthetic " + "文字".repeat(49) + i,Portion(SCALE,"г"),Nutrients(SCALE,0,0,0))
            }
            store.confirm(store.diary.open(day).copy(changes=foods,items=foods.map { Item(it) }))
            fun asset(name:String)=ctx.assets.open("$name.json").bufferedReader().use { it.readText() }
            val themes=Themes(asset("AMOLED"),asset("Gruvbox"))
            val palette=themes.resolve(themes.gruvbox)
            rule.runOnIdle {
                ctx.setContent {
                    CompositionLocalProvider(LocalPalette provides palette) {
                        MaterialTheme(colorScheme=palette.asMaterialScheme()) {
                            Box(Modifier.fillMaxSize().testTag("fixture-host")) { AiRangeShare(day,store) {} }
                        }
                    }
                }
            }
            rule.onNodeWithText(ctx.getString(R.string.ai_continue)).performClick()
            rule.onNodeWithTag("ai-action-copy").assertIsDisplayed()
            val clip=requireNotNull(ctx.getSystemService(ClipboardManager::class.java))
            val sentinel="test clipboard before oversized Copy"
            rule.runOnIdle {
                val data=ClipData.newPlainText("fixture",sentinel)
                data.description.extras=PersistableBundle().apply {
                    putBoolean("android.content.extra.IS_SENSITIVE",true)
                }
                clip.setPrimaryClip(data)
            }
            rule.onNodeWithTag("ai-action-copy").performClick()
            val warning=ctx.getString(R.string.ai_copy_limit)
            rule.waitUntil(10000) {
                // Android's clipboard overlay may briefly refresh the accessible windows.
                runCatching { rule.onAllNodesWithText(warning).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
            }
            rule.onNodeWithTag("ai-action-copy").assertIsNotEnabled()
            rule.onNodeWithTag("ai-action-share").assertIsEnabled()
            rule.onNodeWithTag("ai-action-save").assertIsEnabled()
            rule.onNodeWithText(warning).assertIsDisplayed()
            fun currentClipboard()=rule.runOnIdle { clip.primaryClip?.getItemAt(0)?.text?.toString() }
            rule.waitUntil(5000) { currentClipboard()!=null }
            assertEquals(sentinel,currentClipboard())
            val snapshot=store.load(day.toString())
            val full=dailyJson(day,snapshot,false)
            assertTrue(full.length>AI_COPY_TARGET_CHARS)
            assertTrue(full.contains(foods.last().name))
            rule.runOnIdle { ctx.setContent { CompositionLocalProvider(LocalPalette provides palette) {
                DayShare(day,snapshot,"json") {}
            } } }
            val copy=ctx.getString(R.string.copy_day)
            rule.waitUntil(10000) { rule.onAllNodesWithText(copy).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText(copy).performClick()
            rule.waitUntil(10000) { rule.onAllNodesWithText(ctx.getString(R.string.failed)).fetchSemanticsNodes().isNotEmpty() }
            assertEquals(sentinel,currentClipboard())
        } finally {
            rule.runOnIdle { ctx.setContent {} }
            db.close()
        }
    }

    @Test fun actionGroupsStayCenteredAndReadableAtNarrowWidthAndLargeText() {
        val ctx=rule.activity
        fun file(s:String)=ctx.assets.open("$s.json").bufferedReader().use { it.readText() }
        val themes=Themes(file("AMOLED"),file("Gruvbox"))
        val palette=themes.resolve(themes.gruvbox)
        val fontScale=mutableFloatStateOf(1f)
        // 320 dp device minus the screen's 12 dp margin on each side.
        // Detach the activity's diary composition before mounting the isolated layout fixture.
        val host=rule.runOnIdle {
            ComposeView(ctx).also { ctx.setContentView(it) }
        }
        rule.waitForIdle()
        rule.runOnIdle {
            host.setContent {
                val native=LocalDensity.current
                CompositionLocalProvider(LocalPalette provides palette,
                    LocalDensity provides Density(native.density,fontScale.floatValue)) {
                    MaterialTheme(colorScheme=palette.asMaterialScheme()) {
                        Box(Modifier.width(296.dp)) { AiRangeButtons(true,true,{},{},{}) }
                    }
                }
            }
        }
        fun checkAligned(inRow:Boolean) {
            val names=listOf("copy","share","save")
            val bounds=names.map { rule.onNodeWithTag("ai-action-$it").fetchSemanticsNode().boundsInRoot }
            val baselines=mutableListOf<Float>()
            val gaps=mutableListOf<Float>()
            names.forEachIndexed { index,name ->
                val label=rule.onNodeWithTag("ai-label-$name",useUnmergedTree=true)
                val labelBounds=label.fetchSemanticsNode().boundsInRoot
                val iconBounds=rule.onNodeWithTag("ai-icon-$name",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
                val results=mutableListOf<TextLayoutResult>()
                label.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
                val layout=results.single()
                assertFalse("$name text overflows: row=$inRow width=${layout.didOverflowWidth} height=${layout.didOverflowHeight} " +
                    "size=${layout.size} paragraph=${layout.multiParagraph.width}×${layout.multiParagraph.height}",layout.hasVisualOverflow)
                assertEquals(1,layout.lineCount)
                val button=bounds[index]
                assertTrue("$name icon/label center",abs((iconBounds.left+labelBounds.right)/2-button.center.x)<=2f)
                assertTrue("$name label fits",labelBounds.right<=button.right)
                assertTrue("$name height",abs(button.height-bounds.first().height)<=1f)
                gaps+=labelBounds.left-iconBounds.right
                baselines+=labelBounds.top+layout.firstBaseline-button.top
            }
            assertTrue(baselines.all { abs(it-baselines.first())<=1f })
            assertTrue(gaps.all { abs(it-gaps.first())<=1f })
            if(inRow) {
                assertTrue(bounds.all { abs(it.top-bounds.first().top)<=1f })
                assertTrue(bounds.zipWithNext().all { (a,b) -> a.right < b.left })
            } else {
                assertTrue(bounds.all { abs(it.left-bounds.first().left)<=1f })
                assertTrue(bounds.zipWithNext().all { (a,b) -> a.bottom < b.top })
            }
        }
        rule.waitForIdle()
        checkAligned(inRow=true)
        rule.runOnIdle { fontScale.floatValue=1.6f }
        rule.waitForIdle()
        checkAligned(inRow=false)
    }
}
