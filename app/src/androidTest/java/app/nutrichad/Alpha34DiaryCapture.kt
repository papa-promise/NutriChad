package app.nutrichad

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import org.junit.*

class Alpha34DiaryCapture {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()

    @Test fun smallScreenAndFiles() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("screen")=="true")
        val app=rule.activity.application as NutriApp
        val store=app.store
        app.getSharedPreferences("wellness",android.content.Context.MODE_PRIVATE).edit().putBoolean("auto",false).commit()
        val synthetic=Providers(app) { _,_,_,_ -> """{"id":"synthetic"}""" }
        synthetic.connect("fixture-only")
        check(app.providers.connected("icu"))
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
        val withPhoto=InstrumentationRegistry.getArguments().getString("photos")!="off"
        val foods=listOf("Rice","Rice and vegetables with grilled chicken","Oats","Large portion","Unknown macros")
        val macros=listOf("367 9 2 80","932 13 8 188","270 18 2 40","1234 706 21 183","52 - - -")
        val products=foods.mapIndexed { i,name ->
            val n=macros[i].split(" ").map { if(it=="-") null else number(it) }
            Product("fixture$i",name,Portion((if(i==3) 1000 else 100)*SCALE,"г"),Nutrients(n[0],n[1],n[2],n[3]),if(i==1 && withPhoto) photo else null)
        }
        val themeName=InstrumentationRegistry.getArguments().getString("theme","Gruvbox")
        val selected=app.assets.open("$themeName.json").bufferedReader().use { it.readText() }
        store.apply(Settings(themes=listOf(selected),active=selected,goal=1800,proteinGoal=120*SCALE,fatGoal=65*SCALE,carbsGoal=220*SCALE,grouping=0,
            workouts=listOf(Workout("ride",day.toString(),"Ride",1800,300,300,true))))
        store.confirm(store.diary.open(day).copy(changes=products,items=products.mapIndexed { i,p -> Item(p,meal=0) }))
        store.load(day.toString()).rows.forEachIndexed { i,(_,e) -> store.edit(e,e.item.portion,480+300*0,i/3) }
        rule.onNodeWithText("‹").performClick()
        fun waitFor(name:String)=rule.waitUntil(10000) { rule.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
        val auto=InstrumentationRegistry.getInstrumentation().uiAutomation
        fun screenshot(name:String) {
            rule.waitForIdle()
            Thread.sleep(500)
            app.openFileOutput(name,0).use { auto.takeScreenshot().compress(Bitmap.CompressFormat.PNG,100,it) }
        }
        waitFor("Rice")

        rule.onNodeWithContentDescription(app.getString(R.string.sync_idle)).assertIsDisplayed()
        screenshot("diary.png")
        synthetic.disconnect("icu")
    }
}
