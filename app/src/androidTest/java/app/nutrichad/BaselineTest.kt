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
        fun image(index:Int):String {
            val bytes96=InstrumentationRegistry.getInstrumentation().context.assets.open("fixture$index.txt").use {
                android.util.Base64.decode(it.readBytes(),0)
            }
            fun value(i:Int)=bytes96[i].toInt() and 255
            val pixels=IntArray(96*96) { i-> Color.rgb(value(i*3),value(i*3+1),value(i*3+2)) }
            val b=Bitmap.createBitmap(pixels,96,96,Bitmap.Config.ARGB_8888)
            val bytes=ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG,95,it) }.toByteArray()
            return bytes.digest().also { store.temp(it).writeBytes(bytes) }
        }
        val photos=(0..3).map(::image)
        val products=listOf("Apple","Milk","Greek yogurt with toasted almonds and wild blueberries","Oats with banana and honey","Rice","Coffee","Salmon","Bread","Apple slices","Tea","Yogurt","Pear","Steamed rice","Kefir","Baked salmon","Carrots","Fuji apple","Toast").mapIndexed { i,n ->
            val v=listOf("52 0.3 0.2 14","60 3 3 5","248 17.5 9 24.3","389 16.9 6.9 66","1024 21 2.4 213","5 0.3 0 1","208 20 13 0","80 3 1 14")[i%8].split(" ").map(::number)
            Product("food$i",n,Portion(100*SCALE,"г"),Nutrients(v[0],v[1],v[2],v[3]),if(i%2==0) photos[(i/2)%4] else null)
        }
        val theme=app.assets.open("Gruvbox.json").bufferedReader().use { it.readText() }
        store.apply(Settings(themes=listOf(theme),active=theme,grouping=2,hideChad=true))
        store.confirm(store.diary.open(day).copy(changes=products,items=products.map { Item(it,meal=0) }))
        store.load(day.toString()).rows.forEachIndexed { i,(_,e)->store.edit(e,e.item.portion,480+i,0) }
        rule.activityRule.scenario.recreate()
        val start=rule.activity
        for(size in listOf("320x640","400x900")) {
            shell("wm size $size")
            Thread.sleep(1200)
            for(i in 0..6) {
                rule.runOnIdle { variant=i }
                shot("v$i-$size")
                val dots=rule.onAllNodesWithText("⋮")
                val menu=dots[0].fetchSemanticsNode().boundsInRoot
                check(menu.width>=36f && menu.height>=40f)
                dots[if(i==5) 2 else 0].performClick()
                rule.onNodeWithText(app.getString(R.string.duplicate)).assertIsDisplayed()
                rule.onNodeWithText(app.getString(R.string.delete)).assertIsDisplayed()
                if(i==5) shot("open-$size")
                shell("input keyevent 4")
                Thread.sleep(400)
                rule.waitForIdle()
            }
            rule.runOnIdle { variant=0 }
        }
        shell("wm size reset")
    }
}
