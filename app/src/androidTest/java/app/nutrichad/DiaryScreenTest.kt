package app.nutrichad

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import org.junit.*

class DiaryScreenTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()

    @Test fun smallScreenAndFiles() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("screen")=="true")
        val app=rule.activity.application as NutriApp
        val store=app.store
        val day=store.diary.today().minusDays(1)
        check(store.snapshot().entries.isEmpty())
        val bitmap=Bitmap.createBitmap(80,80,Bitmap.Config.ARGB_8888)
        val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        Canvas(bitmap).apply {
            paint.color=android.graphics.Color.LTGRAY
            drawPaint(paint)
            paint.textSize=62f
            drawText("🍎",0f,63f,paint)
        }
        val bytes=ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG,95,it) }.toByteArray()
        val photo=bytes.digest()
        store.temp(photo).writeBytes(bytes)
        val foods=listOf("Oats","Milk","Apple","Rice","Chicken","Carrots","Salmon","Potato")
        val macros=listOf("389 16.9 6.9 66","60 3 3 5","52 0.3 0.2 14",
            "130 2.7 0.3 28","165 31 3.6 0","41 0.9 0.2 10",
            "208 20 13 0","77 2 0.1 17")
        val products=foods.mapIndexed { i,name ->
            val n=macros[i].split(" ").map(::number)
            Product("fixture$i",name,Portion(100*SCALE,"г"),Nutrients(n[0],n[1],n[2],n[3]),if(i==2) photo else null)
        }
        store.apply(Settings(goal=1800,proteinGoal=120*SCALE,fatGoal=65*SCALE,carbsGoal=220*SCALE,grouping=2,
            workouts=listOf(Workout("ride",day.toString(),"Ride",1800,300,300,true))))
        store.confirm(store.diary.open(day).copy(changes=products,items=products.mapIndexed { i,p -> Item(p,meal=i/3) }))
        store.load(day.toString()).rows.forEachIndexed { i,(_,e) -> store.edit(e,e.item.portion,480+300*(i/3),i/3) }
        rule.onNodeWithText("‹").performClick()
        fun waitFor(name:String)=rule.waitUntil(10000) { rule.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
        val auto=InstrumentationRegistry.getInstrumentation().uiAutomation
        fun screenshot(name:String) {
            rule.waitForIdle()
            Thread.sleep(500)
            app.openFileOutput(name,0).use { auto.takeScreenshot().compress(Bitmap.CompressFormat.PNG,100,it) }
        }
        waitFor("Apple")
        val list=rule.onNode(hasScrollToIndexAction()).getUnclippedBoundsInRoot()
        foods.forEach { name ->
            val bounds=rule.onNodeWithText(name).assertIsDisplayed().getUnclippedBoundsInRoot()
            check(bounds.top>=list.top && bounds.bottom<=list.bottom) { "Clipped row: $name" }
        }
        rule.onNodeWithText(app.getString(R.string.last_meal)+" 18:00").assertIsDisplayed()
        screenshot("diary.png")
        rule.onNodeWithText("⋯").performClick()
        rule.onNodeWithText(app.getString(R.string.stats_title)).performClick()
        waitFor(app.getString(R.string.logged_days))
        rule.onNodeWithText(app.getString(R.string.metric)).performClick()
        rule.onNode(hasText(app.getString(R.string.protein_g)) and hasAnyAncestor(isPopup())).performClick()
        rule.onNodeWithText(app.getString(R.string.metric)).assertIsDisplayed()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("Apple")
        for(ext in listOf("JSON","TXT")) {
            rule.onNodeWithText("⋯").performClick()
            rule.onNodeWithText("$ext · $day").performClick()
            rule.waitUntil(10000) {
                val save=auto.rootInActiveWindow?.findAccessibilityNodeInfosByText("Save")?.firstOrNull {
                    it.isClickable && it.isEnabled && it.packageName.toString().contains("documentsui")
                }
                save?.performAction(AccessibilityNodeInfo.ACTION_CLICK)==true
            }
            val saved=app.getString(R.string.day_saved)+"   ×"
            waitFor(saved)
            rule.onNodeWithText(saved).performClick()
        }
        rule.onAllNodesWithText("⋮")[0].performClick()
        rule.onNodeWithText(app.getString(R.string.duplicate)).performClick()
        waitFor(app.getString(R.string.undo))
        check(store.load(day.toString()).rows.size==9)
        rule.onAllNodesWithText("⋮")[0].performClick()
        rule.onNodeWithText(app.getString(R.string.delete)).performClick()
        rule.onNode(hasText(app.getString(R.string.delete)) and hasAnyAncestor(isDialog())).performClick()
        rule.waitUntil(5000) { store.load(day.toString()).rows.size==8 }
        rule.onNodeWithText("Apple").performClick()
        rule.onNodeWithText(app.getString(R.string.time_local)).performTextReplacement("21:45")
        rule.onNodeWithText(app.getString(R.string.save)).performScrollTo().performClick()
        waitFor(app.getString(R.string.last_meal)+" 21:45")
        val long=products.first().copy(id="long",name="Whole grain bread with sunflower seeds and walnuts",photoId=photo)
        store.confirm(store.diary.open(day).copy(changes=listOf(long),items=listOf(Item(long,meal=0))))
        rule.activityRule.scenario.recreate()
        waitFor(long.name)
        screenshot("long.png")
        rule.onNodeWithText("›").performClick()
        waitFor(app.getString(R.string.empty_day))
        rule.onNodeWithContentDescription(app.getString(R.string.add)).performClick()
        rule.onNodeWithText(app.getString(R.string.fast)).performClick()
        waitFor("Apple")
        rule.onNodeWithText("Apple").performClick()
        rule.onNodeWithText(app.getString(R.string.workouts)).performClick()
        rule.onNodeWithText(app.getString(R.string.food_tab)).performClick()
        rule.onNodeWithText(app.getString(R.string.done)).performClick()
        waitFor(app.getString(R.string.undo))
        val added=store.load(store.diary.today().toString()).rows.single()
        waitFor(app.getString(R.string.last_meal)+" "+added.time().toLocalTime().toString().take(5))
    }
}
