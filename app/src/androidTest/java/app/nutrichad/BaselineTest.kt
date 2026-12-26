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
        fun image(emoji:String):String {
            val b=Bitmap.createBitmap(100,100,Bitmap.Config.ARGB_8888)
            Canvas(b).apply { drawColor(Color.LTGRAY);drawText(emoji,5f,80f,Paint().apply { textSize=76f }) }
            val bytes=ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG,95,it) }.toByteArray()
            return bytes.digest().also { store.temp(it).writeBytes(bytes) }
        }
        val products=listOf("Apple","Greek yogurt with toasted almonds and wild blueberries","Rice","Oats with banana and honey","Salmon","Milk").mapIndexed { i,n ->
            val v=listOf("52 0.3 0.2 14","248 17.5 9 24.3","130 2.7 0.3 28","389 16.9 6.9 66","208 20 13 0","60 3 3 5")[i].split(" ").map(::number)
            Product("food$i",n,Portion(100*SCALE,"г"),Nutrients(v[0],v[1],v[2],v[3]),when(i){0->image("🍎");2->image("🍚");4->image("🍣");else->null})
        }
        val theme=app.assets.open("Gruvbox.json").bufferedReader().use { it.readText() }
        store.apply(Settings(themes=listOf(theme),active=theme,grouping=2,hideChad=true))
        store.confirm(store.diary.open(day).copy(changes=products,items=products.map { Item(it,meal=0) }))
        store.load(day.toString()).rows.forEachIndexed { i,(_,e)->store.edit(e,e.item.portion,480+i,0) }
        rule.activityRule.scenario.recreate()
        shot("diary")
        rule.runOnIdle { photoLayout=1 }
        shot("column")
        rule.runOnIdle { photoLayout=2 }
        shot("compact")
    }
}
