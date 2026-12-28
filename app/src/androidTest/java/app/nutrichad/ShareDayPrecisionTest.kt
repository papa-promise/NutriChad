package app.nutrichad

import android.content.res.Configuration
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.serialization.json.*
import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class ShareDayPrecisionTest {
    @Test fun bothFormatsUseTheAdjustedGoalAndKeepJsonExact() {
        val app=InstrumentationRegistry.getInstrumentation().targetContext
        val ctx=app.createConfigurationContext(Configuration(app.resources.configuration).apply { setLocale(Locale.US) })
        fun asset(s:String)=ctx.assets.open("$s.json").bufferedReader().use { it.readText() }
        val palette=Themes(asset("AMOLED"),asset("Gruvbox")).resolve(asset("Gruvbox"))
        val day=LocalDate.parse("2026-12-27")
        val diary=Diary()
        val p=Product("test","Example",Portion(SCALE,"г"),Nutrients(number("1.49"),null,0,number("1.50")))
        val (b,es)=diary.confirm(diary.open(day).copy(items=listOf(Item(p),Item(p))))
        val rows=es.map { b to it }
        fun workout(key:String,extra:Int)=Workout(key,day.toString(),"Ride",3600,1000,extra,true)
        var noExtra:android.graphics.Bitmap?=null
        for(ws in listOf(emptyList(),listOf(workout("a",757)),listOf(workout("b",400),workout("c",357)))) {
            // Equal final target: only the explanatory label should differ on the poster.
            val s=Settings(grouping=1,goal=if(ws.isEmpty()) 2920 else 2163,workouts=ws,hideChad=true)
            val data=ViewData(rows=rows,settings=s)
            val label=if(ws.isEmpty()) "Goal: 2,920 kcal" else "Goal: 2,920 kcal (757 workout)"
            assertEquals(label,ctx.shareGoal(s,day.toString()))
            assertTrue(dayContent(ctx,day,data.copy(rows=emptyList()),false).contains("0 kcal"))
            val txt=dayContent(ctx,day,data,false)
            assertTrue(txt.lines().contains(label))
            assertTrue(txt.contains("3 kcal"))
            assertTrue(txt.contains("1 kcal"))
            val json=Json.parseToJsonElement(dayContent(ctx,day,data,true)).jsonObject
                .getValue("days").jsonArray.single().jsonObject
            assertEquals(0,"2.98".toBigDecimal().compareTo(json.getValue("totals").jsonObject.getValue("kcal").jsonPrimitive.content.toBigDecimal()))
            assertFalse(json.containsKey("goal"))
            val bitmap=dayImage(ctx,day,data,palette).render(0)
            if(noExtra==null) noExtra=bitmap else {
                assertFalse(noExtra.sameAs(bitmap))
                bitmap.recycle()
            }
        }
        noExtra?.recycle()
    }
}
