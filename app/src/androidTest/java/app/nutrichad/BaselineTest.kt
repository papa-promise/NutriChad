package app.nutrichad
import android.graphics.*
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import org.junit.*

class BaselineTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()
    @Test fun capture() {
        val app=rule.activity.application as NutriApp
        val store=app.store
        val day=store.diary.today()
        val auto=InstrumentationRegistry.getInstrumentation().uiAutomation
        fun shell(command:String)=ParcelFileDescriptor.AutoCloseInputStream(auto.executeShellCommand(command)).bufferedReader().use { it.readText() }
        shell("mkdir -p /data/local/tmp/ncframes")
        shell("pm grant app.nutrichad.debug android.permission.CAMERA")
        fun shot(key:String) {
            rule.waitForIdle()
            Thread.sleep(900)
            val bmp=auto.takeScreenshot()
            val pipes=auto.executeShellCommandRw("dd of=/data/local/tmp/ncframes/$key.png")
            ParcelFileDescriptor.AutoCloseOutputStream(pipes[1]).use { bmp.compress(Bitmap.CompressFormat.PNG,100,it) }
            ParcelFileDescriptor.AutoCloseInputStream(pipes[0]).use { it.readBytes() }
            check(shell("stat -c %s /data/local/tmp/ncframes/$key.png").trim().toLong()>100)
        }
        fun node(id:Int)=rule.onNodeWithText(app.getString(id))
        val b=Bitmap.createBitmap(100,100,Bitmap.Config.ARGB_8888)
        Canvas(b).apply { drawColor(Color.LTGRAY);drawText("🍎",5f,80f,Paint().apply { textSize=76f }) }
        val bytes=ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG,95,it) }.toByteArray()
        val photo=bytes.digest()
        store.temp(photo).writeBytes(bytes)
        val products=listOf("Apple","Greek yogurt with toasted almonds and wild blueberries","Rice","Oats").mapIndexed { i,n ->
            val v=listOf("52 0.3 0.2 14","248 17.5 9 24.3","1024 21 2.4 213","389 16.9 6.9 66")[i].split(" ").map(::number)
            Product("food$i",n,Portion(100*SCALE,"г"),Nutrients(v[0],v[1],v[2],v[3]),if(i<2) photo else null)
        }
        val theme=app.assets.open("Gruvbox.json").bufferedReader().use { it.readText() }
        store.apply(Settings(themes=listOf(theme),active=theme,grouping=2,hideChad=true))
        for(i in listOf(70,4,2,1,0)) {
            val items=(when(i){70->listOf(3);4->listOf(0);2->listOf(1);1->listOf(0,0);else->listOf(0,1,2)}).map { Item(products[it],meal=0) }
            store.confirm(store.diary.open(day.minusDays(i.toLong())).copy(changes=products,items=items))
        }
        store.load(day.toString()).rows.forEachIndexed { i,(_,e)->store.edit(e,e.item.portion,480+i,0) }
        rule.activityRule.scenario.recreate()
        rule.runOnIdle { demo=32 }
        shot("diary")
        rule.runOnIdle { demo=37 }
        shot("diarymenu")
        rule.runOnIdle { demo=0 }
        store.changeSettings { it.copy(grouping=0) }
        rule.activityRule.scenario.recreate()
        rule.runOnIdle { demo=32 }
        shot("plain")
        rule.runOnIdle { demo=37 }
        shot("plainmenu")
        rule.runOnIdle { demo=0 }
        val locale=app.resources.configuration.locales[0]
        rule.onNodeWithText(day.format(java.time.format.DateTimeFormatter.ofPattern("EE, d MMMM",locale))).performClick()
        shot("calendar")
        node(R.string.today).performScrollTo().performClick()
        rule.onNodeWithText("⋯").performClick()
        shot("menu")
        node(R.string.settings).performClick()
        node(R.string.integrations).performScrollTo().performClick()
        node(R.string.key).performScrollTo().performTextReplacement("example")
        rule.runOnIdle { demo=33 }
        shot("masked")
        rule.runOnIdle { demo=0 }
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()

        rule.onNodeWithContentDescription(app.getString(R.string.add)).performClick()
        node(R.string.fast).performClick()
        shot("quick")
        node(R.string.history).performClick()
        shot("history")
        node(R.string.mine).performClick()
        rule.waitUntil(8000) { rule.onAllNodesWithText("Apple",substring=true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Apple",substring=true).performClick()
        shot("editor")
        node(R.string.add_item).performScrollTo()
        shot("bottom")
        node(R.string.add_item).performClick()
        shot("selected")
        node(R.string.search).performClick()
        node(R.string.search_code).performTextReplacement("Granola")
        rule.runOnIdle { demo=33 }
        shot("search")
        rule.runOnIdle { demo=0 }
        rule.onNodeWithContentDescription(app.getString(R.string.scan)).performClick()
        Thread.sleep(2000)
        shot("scan")
        shell("input keyevent 4")
        shot("return")
        auto.setRotation(android.app.UiAutomation.ROTATION_FREEZE_90)
        Thread.sleep(1300)
        shot("wide")
        rule.onNodeWithContentDescription(app.getString(R.string.scan)).performClick()
        Thread.sleep(2000)
        shot("widescan")
        shell("input keyevent 4")
        shot("widereturn")
        auto.setRotation(android.app.UiAutomation.ROTATION_UNFREEZE)
    }
}
