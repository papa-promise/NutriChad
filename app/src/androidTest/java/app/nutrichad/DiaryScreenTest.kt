package app.nutrichad

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import org.junit.*

class DiaryScreenTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()

    @Test fun diaryStyleSwitchDefaultsOffAndSurvivesRecreation() {
        val ctx=rule.activity
        val prefs=ctx.getSharedPreferences("diary_style",android.content.Context.MODE_PRIVATE)
        val old=prefs.all["limit_food_titles"] as? Boolean
        prefs.edit().remove("limit_food_titles").commit()
        fun toggle()=rule.onNodeWithText(ctx.getString(R.string.limit_diary_food_titles))
        try {
            rule.activityRule.scenario.recreate()
            rule.onNodeWithContentDescription(ctx.getString(R.string.day_menu)).performClick()
            rule.onNodeWithText(ctx.getString(R.string.settings)).performClick()
            rule.onNodeWithText(ctx.getString(R.string.style_menu)).performScrollTo().performClick()
            toggle().performScrollTo().assertIsOff().performClick()
            toggle().assertIsOn()
            rule.activityRule.scenario.recreate()
            toggle().assertIsOn().performClick()
            toggle().assertIsOff()
        } finally {
            val edit=prefs.edit()
            if(old==null) edit.remove("limit_food_titles") else edit.putBoolean("limit_food_titles",old)
            edit.commit()
        }
    }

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
        val themeName=InstrumentationRegistry.getArguments().getString("theme","Gruvbox")
        val selected=app.assets.open("$themeName.json").bufferedReader().use { it.readText() }
        store.apply(Settings(themes=listOf(selected),active=selected,goal=1800,proteinGoal=120*SCALE,fatGoal=65*SCALE,carbsGoal=220*SCALE,grouping=2,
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
        fun addBounds()=rule.onNodeWithContentDescription(app.getString(R.string.add)).getUnclippedBoundsInRoot()
        check(list.bottom>=addBounds().bottom)
        foods.forEach { name ->
            val bounds=rule.onNodeWithText(name).assertIsDisplayed().getUnclippedBoundsInRoot()
            check(bounds.top>=list.top && bounds.bottom<=addBounds().top) { "Clipped row: $name" }
        }
        rule.onNodeWithText(app.getString(R.string.last_meal)+" 18:00").assertIsDisplayed()
        screenshot("diary.png")
        screenshot("moving.png")
        val icon=app.packageManager.getApplicationIcon(app.packageName)
        icon.setBounds(0,0,256,256)
        val rendered=Bitmap.createBitmap(256,256,Bitmap.Config.ARGB_8888)
        icon.draw(Canvas(rendered))
        app.openFileOutput("icon.png",0).use { rendered.compress(Bitmap.CompressFormat.PNG,100,it) }
        val photoBounds=rule.onNodeWithContentDescription(app.getString(R.string.photo),useUnmergedTree=true).getUnclippedBoundsInRoot()
        val expectedThumb=if(rule.activity.resources.configuration.screenHeightDp>=700) 48f else 40f
        check(kotlin.math.abs((photoBounds.bottom-photoBounds.top).value-expectedThumb)<1f)
        check(kotlin.math.abs((photoBounds.right-photoBounds.left).value-expectedThumb)<1f)
        val apple=rule.onNodeWithText("Apple",useUnmergedTree=true).getUnclippedBoundsInRoot()
        check(photoBounds.right<=apple.left)
        for(food in foods) {
            val nameBounds=rule.onNodeWithText(food,useUnmergedTree=true).getUnclippedBoundsInRoot()
            check(kotlin.math.abs((apple.left-nameBounds.left).value)<1f)
        }
        rule.onNodeWithText("⋯").performClick()
        rule.onNodeWithText(app.getString(R.string.stats_title)).performClick()
        waitFor(app.getString(R.string.logged_days))
        rule.onNodeWithText(app.getString(R.string.metric)).performClick()
        rule.onNode(hasText(app.getString(R.string.protein_g)) and hasAnyAncestor(isPopup())).performClick()
        rule.onNodeWithText(app.getString(R.string.metric)).assertIsDisplayed()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("Apple")
        val share=app.getString(R.string.share_action)
        for(ext in listOf("IMG","JSON","TXT")) {
            rule.onNodeWithText("⋯").performClick()
            rule.onNodeWithText(share).performClick()
            if(ext=="IMG") screenshot("formats.png")
            rule.onNodeWithText("$ext · $day").performClick()
            val copy=app.getString(R.string.copy_day)
            waitFor(copy)
            val initialTop=rule.onNodeWithText(copy).assertIsDisplayed().getUnclippedBoundsInRoot().top
            val limits=rule.onNode(isDialog()).getUnclippedBoundsInRoot()
            for(label in listOf(copy,share)) {
                val bounds=rule.onNodeWithText(label).assertIsDisplayed().getUnclippedBoundsInRoot()
                check(bounds.top>=limits.top && bounds.bottom<limits.top+(limits.bottom-limits.top)*0.5f)
            }
            if(ext=="IMG") screenshot("share.png")
            if(ext=="JSON") {
                rule.onNode(hasScrollAction() and hasAnyAncestor(isDialog())).performTouchInput { swipeUp() }
                rule.waitForIdle()
                check(rule.onNodeWithText(copy).assertIsDisplayed().getUnclippedBoundsInRoot().top==initialTop)
                rule.onNodeWithText(share).assertIsDisplayed()
                screenshot("scroll.png")
            }
            rule.onNodeWithText(copy).performClick()
            waitFor(app.getString(R.string.day_copied))
            if(ext=="IMG") screenshot("copied.png")
            val clip=checkNotNull(app.getSystemService(android.content.ClipboardManager::class.java).primaryClip)
            if(ext=="IMG") {
                check(clip.description.hasMimeType("image/png"))
                app.contentResolver.openInputStream(clip.getItemAt(0).uri)!!.use {
                    check(android.graphics.BitmapFactory.decodeStream(it).width==1080)
                }
            } else {
                val expected=dayContent(app,day,store.load(day.toString()),ext=="JSON")
                rule.onNodeWithText(expected).assertExists()
                val copied=if(ext=="JSON") dailyJson(day,store.load(day.toString()),true) else expected
                check(clip.getItemAt(0).text.toString()==copied)
            }
            rule.onNodeWithText(share).performClick()
            rule.waitUntil(10000) {
                auto.rootInActiveWindow?.packageName?.toString()?.let { it=="android" || it.contains("intentresolver") }==true
            }
            auto.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
            val title="‹  $day  ·  "+if(ext=="IMG") "PNG" else ext
            waitFor(title)
            rule.onNodeWithText(title).performClick()
        }
        rule.onAllNodesWithContentDescription(app.getString(R.string.entry_menu))[0].performClick()
        rule.onNodeWithText(app.getString(R.string.duplicate)).performClick()
        rule.waitUntil(5000) { store.load(day.toString()).rows.size==9 }
        check(store.load(day.toString()).rows.size==9)
        rule.onAllNodesWithContentDescription(app.getString(R.string.entry_menu))[0].performClick()
        rule.onNodeWithText(app.getString(R.string.delete)).performClick()
        rule.onNode(hasText(app.getString(R.string.delete)) and hasAnyAncestor(isDialog())).performClick()
        rule.waitUntil(5000) { store.load(day.toString()).rows.size==8 }
        rule.onNodeWithText("Apple").performClick()
        rule.onNodeWithText(app.getString(R.string.time_local)).performTextReplacement("23:59")
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.save)).performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        waitFor(app.getString(R.string.last_meal)+" 23:59")
        rule.onNodeWithText("Apple").performClick()
        rule.onNodeWithText(app.getString(R.string.time_local)).performTextReplacement("17")
        rule.onNodeWithText(app.getString(R.string.save)).performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.waitUntil(5000) { store.load(day.toString()).rows.any { it.second.item.snapshot.name=="Apple" && it.time().toLocalTime().toString()=="17:00" } }
        rule.onNodeWithText("Apple").performClick()
        rule.onNodeWithText("17:00").assertExists()
        rule.onNodeWithText(app.getString(R.string.save)).performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        waitFor("Apple")
        val long=products.first().copy(id="long",name="Whole grain bread with sunflower seeds and walnuts",photoId=photo)
        store.confirm(store.diary.open(day).copy(changes=listOf(long),items=listOf(Item(long,meal=0))))
        rule.activityRule.scenario.recreate()
        waitFor(long.name)
        rule.waitUntil(8000) { auto.rootInActiveWindow?.packageName?.toString()==app.packageName }
        screenshot("long.png")
        val button=addBounds()
        rule.onNode(hasScrollToIndexAction()).performTouchInput { swipeUp() }
        rule.waitForIdle()
        check(addBounds()==button)
        val last=rule.onNodeWithText("Potato").assertIsDisplayed().getUnclippedBoundsInRoot()
        check((button.top-last.bottom).value>=6) { "Final row $last overlaps Add $button" }
        screenshot("end.png")
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        val data=store.load(day.toString())
        val theme=Themes(app.assets.open("AMOLED.json").bufferedReader().use { it.readText() },
            app.assets.open("Gruvbox.json").bufferedReader().use { it.readText() })
        val palette=theme.resolve(selected)
        val started=System.nanoTime()
        val small=dayImage(app,day,data,palette)
        val marked=small.render(0)
        android.util.Log.i("DiaryRender","Preview ms="+(System.nanoTime()-started)/1000000)
        check(!marked.sameAs(dayImage(app,day,data.copy(settings=data.settings.copy(hideChad=true)),palette).render(0)))
        app.openFileOutput("poster.png",0).use { small.writeTo(it) }
        val large=dayImage(app,day,data.copy(rows=List(5) { data.rows }.flatten()),palette)
        val emptyHeight=dayImage(app,day,data.copy(rows=emptyList()),palette).height
        check(large.height==emptyHeight+5*(small.height-emptyHeight))
        val png=ByteArrayOutputStream().also { large.writeTo(it) }.toByteArray()
        app.openFileOutput("many.png",0).use { it.write(png) }
        val decoded=android.graphics.BitmapFactory.decodeByteArray(png,0,png.size)
        check(decoded.height==large.height && decoded.width==1080)
        repeat(large.count) { i ->
            val tile=large.render(i)
            check(Bitmap.createBitmap(decoded,0,i*2048,1080,tile.height).sameAs(tile))
        }
        rule.onNodeWithText("⋯").performClick()
        rule.onNodeWithText(app.getString(R.string.settings)).performClick()
        rule.onNodeWithText(app.getString(R.string.style_menu)).performClick()
        val hide=app.getString(R.string.hide_chad)
        waitFor(hide)
        screenshot("style.png")
        rule.onNodeWithText(hide).performClick()
        rule.waitUntil(5000) { store.load(day.toString()).settings.hideChad }
        rule.activityRule.scenario.recreate()
        waitFor(hide)
        repeat(2) { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
        waitFor(long.name)
        screenshot("hidden.png")
        rule.onNodeWithText("›").performClick()
        waitFor(app.getString(R.string.empty_day))
        rule.onNodeWithContentDescription(app.getString(R.string.add)).performClick()
        rule.onNodeWithText(app.getString(R.string.search)).performClick()
        screenshot("search.png")
        rule.onNodeWithText(app.getString(R.string.new_food)).performClick()
        rule.onNodeWithText(app.getString(R.string.photo)).performClick()
        rule.onNodeWithText(app.getString(R.string.camera_photo)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.pick_image)).assertIsDisplayed()
        screenshot("photo.png")
        rule.onNodeWithText(app.getString(R.string.cancel)).performClick()
        rule.onNodeWithText("‹").performClick()
        rule.onNodeWithText(app.getString(R.string.fast)).performClick()
        waitFor("Apple")
        rule.onNodeWithText("Apple").performClick()
        rule.onNodeWithText(app.getString(R.string.workouts)).performClick()
        rule.onNodeWithText(app.getString(R.string.food_tab)).performClick()
        rule.onNodeWithText(app.getString(R.string.done)).performClick()
        rule.waitUntil(5000) { store.load(store.diary.today().toString()).rows.size==1 }
        val added=store.load(store.diary.today().toString()).rows.single()
        waitFor(app.getString(R.string.last_meal)+" "+added.time().toLocalTime().toString().take(5))
    }
}
