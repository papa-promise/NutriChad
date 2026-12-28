package app.nutrichad

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import org.junit.*

class MealGroupsCaptureTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()
    @Test fun capture() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("capture")!=null)
        val app=rule.activity.application as NutriApp
        val store=app.store
        val day=store.diary.today()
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
        val foods=listOf("Oats","Milk","Apple","Rice","Chicken")
        val macros=listOf("389 16.9 6.9 66","60 3 3 5","52 0.3 0.2 14",
            "130 2.7 0.3 28","165 31 3.6 0","41 0.9 0.2 10",
            "208 20 13 0","77 2 0.1 17")
        val products=foods.mapIndexed { i,name ->
            val n=macros[i].split(" ").map(::number)
            Product("fixture$i",name,Portion(100*SCALE,"г"),Nutrients(n[0],n[1],n[2],n[3]),if(i==2 || i==3) photo else null)
        }
        val themeName=InstrumentationRegistry.getArguments().getString("theme","Gruvbox")
        val selected=app.assets.open("$themeName.json").bufferedReader().use { it.readText() }
        val mode=InstrumentationRegistry.getArguments().getString("mode","2").toInt()
        val output=InstrumentationRegistry.getArguments().getString("capture","manual")
        val unassigned=output=="narrow"
        store.apply(Settings(themes=listOf(selected),active=selected,goal=1800,proteinGoal=120*SCALE,fatGoal=65*SCALE,carbsGoal=220*SCALE,grouping=mode,
            workouts=listOf(Workout("ride",day.toString(),"Ride",1800,300,300,true))))
        store.confirm(store.diary.open(day).copy(changes=products,items=products.mapIndexed { i,p -> Item(p,meal=if(unassigned && i==4) null else i/3) }))
        store.load(day.toString()).rows.forEach { (_,e) ->
            val i=foods.indexOf(e.item.snapshot.name)
            check(i>=0)
            store.edit(e,e.item.portion,480+300*(i/3),e.item.meal)
        }
        rule.activityRule.scenario.recreate()
        fun waitFor(name:String)=rule.waitUntil(10000) { rule.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
        val auto=InstrumentationRegistry.getInstrumentation().uiAutomation
        fun screenshot(name:String) {
            rule.waitForIdle()
            Thread.sleep(1200)
            app.openFileOutput(name,0).use { auto.takeScreenshot().compress(Bitmap.CompressFormat.PNG,100,it) }
        }
        waitFor("Apple")
        if(!unassigned) foods.forEach { rule.onNodeWithText(it).assertIsDisplayed() }
        if(mode==0) rule.onNodeWithText("Breakfast").assertDoesNotExist()
        if(!unassigned) {
            val nodes=foods.map { rule.onNodeWithText(it).fetchSemanticsNode().boundsInRoot }
            app.openFileOutput("meal-groups-$output-bounds.txt",0).bufferedWriter().use { out ->
                out.write(nodes.joinToString("\n")); out.newLine()
                out.write(rule.onNodeWithContentDescription(app.getString(R.string.add)).fetchSemanticsNode().boundsInRoot.toString())
            }
        }
        rule.onNodeWithContentDescription(app.getString(R.string.add)).assertIsDisplayed()
        screenshot("meal-groups-$output.png")
    }
}
