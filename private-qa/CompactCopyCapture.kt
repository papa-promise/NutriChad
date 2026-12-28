package app.nutrichad
import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
class CompactCopyCapture {
 @get:Rule val rule=createAndroidComposeRule<MainActivity>()
 @Test fun actions() {
    val app=rule.activity.application as NutriApp
    val store=app.store
    val theme=app.assets.open("Gruvbox.json").bufferedReader().use { it.readText() }
    val s=InstrumentationRegistry.getInstrumentation().uiAutomation
    val day=store.diary.today()
    val p=Product("synthetic-demo","Greek yogurt",Portion(100*SCALE,"г"),Nutrients(133*SCALE,13*SCALE,0,9*SCALE))
    SystemThemePreference(app).enabled=false
    store.apply(Settings(themes=listOf(theme),active=theme,hideChad=true))
    store.confirm(store.diary.open(day).copy(changes=listOf(p),items=listOf(Item(p))))
    rule.activityRule.scenario.recreate()
    fun t(id:Int)=app.getString(id)
    rule.waitUntil(10000) { rule.onAllNodesWithText("Greek yogurt").fetchSemanticsNodes().isNotEmpty() }
    rule.onNodeWithContentDescription(t(R.string.day_menu)).performClick()
    rule.onNodeWithText(t(R.string.share_action)).performClick()
    rule.onNodeWithText("AI").performClick()
    rule.onNodeWithText(t(R.string.ai_continue)).performClick()
    rule.onNodeWithTag("ai-action-copy").assertIsDisplayed()
    rule.waitForIdle()
    app.openFileOutput("qa-ai-actions.png",0).use { s.takeScreenshot().compress(Bitmap.CompressFormat.PNG,100,it) }
 }
}
