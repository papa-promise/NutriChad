package app.nutrichad

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test

class RangeShareCaptureTest {
 @get:Rule val rule=createAndroidComposeRule<MainActivity>()
 @Test fun currentShareAndDateControls() {
    val app=rule.activity.application as NutriApp
    val store=app.store
    val gruvbox=app.assets.open("Gruvbox.json").bufferedReader().use { it.readText() }
    val screen=InstrumentationRegistry.getInstrumentation().uiAutomation
    val day=store.diary.today()
    val b=Portion(100*SCALE,"г")
    val foods=listOf("Greek yogurt","Pasta","Salmon").mapIndexed { i,name ->
       Product("preview-$i",name,b,Nutrients((80+i*60)*SCALE,10*SCALE,4*SCALE,12*SCALE))
    }
    SystemThemePreference(app).enabled=false
    store.apply(Settings(themes=listOf(gruvbox),active=gruvbox,goal=2200,proteinGoal=130*SCALE,fatGoal=65*SCALE,carbsGoal=250*SCALE,grouping=2,hideChad=true))
    store.confirm(store.diary.open(day).copy(changes=foods,items=foods.mapIndexed { i,p -> Item(p,meal=i) }))
    rule.activityRule.scenario.recreate()
    fun t(id:Int)=app.getString(id)
    fun shot(name:String) {
        rule.waitForIdle()
        Thread.sleep(250)
        app.openFileOutput("qa-$name.png",0).use { screen.takeScreenshot().compress(Bitmap.CompressFormat.PNG,100,it) }
    }
    fun back() { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
    rule.waitUntil(10000) { rule.onAllNodesWithText("Greek yogurt").fetchSemanticsNodes().isNotEmpty() }
    shot("diary")
    rule.onNodeWithContentDescription(t(R.string.day_menu)).performClick()
    rule.onNodeWithText(t(R.string.share_action)).performClick()
    rule.onNodeWithText("IMG · $day").assertExists()
    shot("share-menu")
    rule.onNodeWithText("TXT · $day").performClick()
    rule.onNodeWithText(t(R.string.copy_day)).assertExists()
    shot("txt")
    rule.onNodeWithText("‹  $day  ·  TXT").performClick()
    rule.onNodeWithText("Greek yogurt").performClick()
    rule.onNodeWithText(day.toString()).performScrollTo().performClick()
    shot("date-picker")
    back()
 }
}
