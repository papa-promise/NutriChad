package app.nutrichad

import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class LivePaletteCaptureTest {
 @get:Rule val rule=createAndroidComposeRule<MainActivity>()
 @Test fun liveSystemColorsAndFixedDarkMode() {
    val app=rule.activity.application as NutriApp
    val store=app.store
    val gruvbox=app.assets.open("Gruvbox.json").bufferedReader().use { it.readText() }
    val screen=InstrumentationRegistry.getInstrumentation().uiAutomation
    val pref=SystemThemePreference(app)
    val day=store.diary.today()
    val b=Portion(100*SCALE,"г")
    val foods=listOf("Greek yogurt","Pasta","Salmon").mapIndexed { i,name ->
       Product("preview-$i",name,b,Nutrients((80+i*60)*SCALE,10*SCALE,4*SCALE,12*SCALE))
    }
    pref.enabled=false
    store.apply(Settings(themes=listOf(gruvbox),active=gruvbox,goal=2200,proteinGoal=130*SCALE,fatGoal=65*SCALE,carbsGoal=250*SCALE,grouping=2,hideChad=true))
    store.confirm(store.diary.open(day).copy(changes=foods,items=foods.mapIndexed { i,p -> Item(p,meal=i) }))
    rule.activityRule.scenario.recreate()

    fun cmd(s:String)=ParcelFileDescriptor.AutoCloseInputStream(screen.executeShellCommand(s))
        .bufferedReader().use { it.readText().trim() }
    fun t(id:Int)=app.getString(id)
    fun shot(name:String) {
        rule.waitForIdle()
        Thread.sleep(250)
        app.openFileOutput("qa-$name.png",0).use { screen.takeScreenshot().compress(Bitmap.CompressFormat.PNG,100,it) }
    }
    fun back() { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
    fun expected()=requireNotNull(readSystemTheme(rule.activity,true))
    fun picker() {
        rule.onNodeWithContentDescription(t(R.string.day_menu)).performClick()
        rule.onNodeWithText(t(R.string.settings)).performClick()
        rule.onNodeWithText(t(R.string.style_menu)).performScrollTo().performClick()
        rule.onNodeWithText(t(R.string.theme)).performScrollTo().performClick()
    }
    fun diaryFromPicker() { back(); back(); back() }
    fun pickerColor():Color {
        val n=rule.onNodeWithText(t(R.string.material_you))
        val pix=n.captureToImage().toPixelMap()
        return pix[pix.width/10,pix.height/2]
    }
    fun match(s:Map<Role,Color>) = pickerColor().toArgb()==s.getValue(Role.button).toArgb()
    fun dialog(name:String) {
        rule.onNodeWithContentDescription(t(R.string.add)).performClick()
        rule.onNodeWithText("Greek yogurt").performClick()
        rule.onNodeWithText(t(R.string.photo)).performClick()
        rule.onNodeWithText(t(R.string.camera_photo)).assertExists()
        shot(name)
        rule.onNodeWithText(t(R.string.cancel)).performClick()
        back(); back()
    }
    rule.waitUntil(10000) { rule.onAllNodesWithText("Greek yogurt").fetchSemanticsNodes().isNotEmpty() }
    shot("static")
    picker()
    shot("picker")
    rule.onNodeWithText(t(R.string.material_you)).performScrollTo().performClick()
    rule.onNodeWithText(t(R.string.apply_theme)).performClick()
    val first=expected()
    rule.waitUntil(10000) { runCatching { match(first) }.getOrDefault(false) }
    assertTrue(pref.enabled)
    diaryFromPicker()
    shot("system-a-diary")
    dialog("system-a-dialog")

    // Flip the emulator's global setting without changing the app's selected theme.
    picker()
    cmd("cmd uimode night no")
    rule.waitUntil(10000) { runCatching { cmd("cmd uimode night").contains("no") && match(first) }.getOrDefault(false) }
    assertEquals(first,expected())
    assertTrue(pref.enabled)
    diaryFromPicker()
    shot("system-a-android-light")

    // A real SystemUI color override changes the system resources while NutriChad is open.
    picker()
    val seed="""{"android.theme.customization.system_palette":"8b5981","android.theme.customization.accent_color":"8b5981","android.theme.customization.color_source":"preset","android.theme.customization.theme_style":"TONAL_SPOT"}"""
    cmd("settings put secure theme_customization_overlay_packages '$seed'")
    rule.waitUntil(20000) {
        runCatching { val next=expected(); next[Role.button]!=first[Role.button] && match(next) }.getOrDefault(false)
    }
    val second=expected()
    assertNotEquals(first[Role.button],second[Role.button])
    assertTrue(pref.enabled)
    diaryFromPicker()
    shot("system-b-diary")
    dialog("system-b-dialog")
    assertEquals(gruvbox,store.snapshot().settings.active)
 }
}
