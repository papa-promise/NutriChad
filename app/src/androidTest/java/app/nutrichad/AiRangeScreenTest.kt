package app.nutrichad

import android.content.ClipboardManager
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.serialization.json.*
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class AiRangeScreenTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()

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
        rule.onAllNodes(hasAnyAncestor(hasTestTag("ai-range-body")) and hasText("nutrichad.ai-range",substring=true))
            .assertCountEquals(0)
        rule.onNodeWithTag("ai-action-copy").performClick()
        rule.waitUntil(10000) { rule.onAllNodesWithText(tr(R.string.day_copied)).fetchSemanticsNodes().isNotEmpty() }
        val clipboard=requireNotNull(ctx.getSystemService(ClipboardManager::class.java))
        val copied=rule.runOnIdle {
            Json.parseToJsonElement(requireNotNull(clipboard.primaryClip).getItemAt(0).text.toString()).jsonObject
        }
        assertEquals(day.toString(),copied.getValue("start_date").jsonPrimitive.content)
        assertEquals(day.toString(),copied.getValue("end_date").jsonPrimitive.content)
        assertEquals("nutrichad.ai-range",copied.getValue("format").jsonPrimitive.content)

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

    @Test fun actionGroupsStayCenteredAndReadableAtNarrowWidthAndLargeText() {
        val ctx=rule.activity
        fun file(s:String)=ctx.assets.open("$s.json").bufferedReader().use { it.readText() }
        val themes=Themes(file("AMOLED"),file("Gruvbox"))
        val palette=themes.resolve(themes.gruvbox)
        val fontScale=mutableFloatStateOf(1f)
        // 320 dp device minus the screen's 12 dp margin on each side.
        rule.runOnIdle {
            ctx.setContent {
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
        checkAligned(inRow=true)
        rule.runOnIdle { fontScale.floatValue=1.6f }
        checkAligned(inRow=false)
    }
}
