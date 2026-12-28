package app.nutrichad

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test

class ThemeCaptureTest {
 @get:Rule val rule=createAndroidComposeRule<MainActivity>()
 @Test fun currentScreens() {
    val app=rule.activity.application as NutriApp
    val store=app.store
    val mode=InstrumentationRegistry.getArguments().getString("palette","Gruvbox")
    val json=app.assets.open("$mode.json").bufferedReader().use { it.readText() }
    val screen=InstrumentationRegistry.getInstrumentation().uiAutomation
    val day=store.diary.today()
    val b=Portion(100*SCALE,"г")
    val foods=listOf("Greek yogurt","Pasta","Salmon").mapIndexed { i,name ->
       Product("preview-$i",name,b,Nutrients((80+i*60)*SCALE,10*SCALE,4*SCALE,12*SCALE))
    }
    store.apply(Settings(themes=listOf(json),active=json,goal=2200,proteinGoal=130*SCALE,fatGoal=65*SCALE,carbsGoal=250*SCALE,grouping=2,hideChad=true))
    store.confirm(store.diary.open(day).copy(changes=foods,items=foods.mapIndexed { i,p -> Item(p,meal=i) }))
    rule.activityRule.scenario.recreate()
    fun shot(name:String) {
        rule.waitForIdle()
        Thread.sleep(450)
        app.openFileOutput("qa-$name.png",0).use { screen.takeScreenshot().compress(Bitmap.CompressFormat.PNG,100,it) }
    }
    fun t(id:Int)=app.getString(id)
    fun back() { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
    rule.waitUntil(10000) { rule.onAllNodesWithText("Greek yogurt").fetchSemanticsNodes().isNotEmpty() }
    shot("diary")
    rule.onNodeWithContentDescription(t(R.string.day_menu)).performClick()
    rule.onNodeWithText(t(R.string.settings)).assertExists()
    shot("menu")
    rule.onNodeWithText(t(R.string.settings)).performClick()
    shot("settings")
    rule.onNodeWithText(t(R.string.style_menu)).performClick()
    shot("style")
    back(); back()
    rule.onNodeWithContentDescription(t(R.string.add)).performClick()
    shot("add")
    rule.onNodeWithText("Greek yogurt").performClick()
    shot("editor")
    rule.onNodeWithText(t(R.string.photo)).performClick()
    rule.onNodeWithText(t(R.string.camera_photo)).assertExists()
    shot("dialog")
    rule.onNodeWithText(t(R.string.cancel)).performClick()
    back()
    rule.onNodeWithText(t(R.string.search)).performClick()
    shot("search")
 }
}
