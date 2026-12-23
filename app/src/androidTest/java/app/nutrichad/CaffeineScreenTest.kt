package app.nutrichad

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.*

class CaffeineScreenTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()

    @Test fun productToDiaryAndBackToAutomatic() {
        val app=rule.activity.application as NutriApp
        val day=app.store.diary.today().toString()
        val name="Coffee fixture"
        val labels=app.resources.getStringArray(R.array.extra_names)
        val amount=app.getString(R.string.amount,app.unitName("г"))
        fun tap(id:Int)=rule.onNodeWithText(app.getString(id)).performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        fun field(label:String,text:String)=rule.onNodeWithText(label).performScrollTo().performTextReplacement(text)
        fun expand()=rule.onNodeWithText(app.getString(R.string.extras)+" ▾").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        fun checkAuto(mg:Int)=rule.onNodeWithText(app.getString(R.string.auto_dose,mg.toString())).performScrollTo().assertIsDisplayed()
        fun entry()=app.store.load(day).rows.singleOrNull { it.second.item.snapshot.name==name }?.second
        fun open() {
            rule.waitUntil(5000) { rule.onAllNodesWithText(name).fetchSemanticsNodes().size==1 }
            rule.onNodeWithText(name).performClick()
            expand()
        }
        check(entry()==null)
        try {
            rule.onNodeWithContentDescription(app.getString(R.string.add)).performClick()
            rule.onNodeWithText(app.getString(R.string.new_food)).performClick()
            field(app.getString(R.string.name),name)
            field(app.getString(R.string.kcal),"10")
            field(amount,"150")
            expand()
            field(labels[1],"1")
            field(labels[2],"0")
            field(labels[14],"32")
            fun total(index:Int,value:String)=rule.onNodeWithText(labels[index]+" · "+app.localized(value))
                .performScrollTo().assertIsDisplayed()
            total(1,"1.5")
            total(2,"0")
            total(14,"48")
            rule.onNodeWithText(labels[0]+" · ",substring=true).assertDoesNotExist()
            tap(R.string.add_item)
            rule.onNodeWithText(app.getString(R.string.done)).performClick()
            rule.waitUntil(5000) { entry()!=null }
            val prefix=app.getString(R.string.caffeine_by,"30")+" "
            rule.waitUntil(5000) {
                rule.onAllNodesWithContentDescription(prefix,substring=true).fetchSemanticsNodes().isNotEmpty()
            }
            val header=rule.onNodeWithContentDescription(prefix,substring=true).fetchSemanticsNode()
            val description=header.config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription].single()
            check(description.substringAfter(prefix).substringBefore(". ").matches(Regex("[0-9]{2}:[0-9]{2}"))) { description }
            open()
            checkAuto(48)
            total(1,"1.5")
            total(2,"0")
            val saved=entry()!!.item
            check(saved.snapshot.nutrients.extras[18]==32*SCALE)
            check(saved.snapshot.nutrients.extras[5]==SCALE)
            check(saved.snapshot.nutrients.extras[4]==null)
            check(saved.value(5)?.toDouble()==1.5)
            check(app.store.load(day).rows.single { it.second.id==entry()!!.id }.caffeineDose()?.mg==48.0)
            if(InstrumentationRegistry.getArguments().getString("screen")=="true") {
                val bitmap=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
                app.openFileOutput("caffeine.png",0).use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
            }
            field(amount,"500")
            total(1,"5")
            checkAuto(160)
            tap(R.string.manual_dose)
            field(app.getString(R.string.dose),"25")
            tap(R.string.save)
            rule.waitUntil(5000) { entry()?.item?.caffeineMg==25*SCALE }
            val reached=app.getString(R.string.caffeine_reached,"30")
            rule.waitUntil(5000) {
                rule.onAllNodesWithContentDescription(reached,substring=true).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithContentDescription(reached,substring=true).assertIsDisplayed().assertHasClickAction()
            open()
            checkAuto(160)
            tap(R.string.auto_restore)
            tap(R.string.save)
            rule.waitUntil(5000) { entry()?.item?.value(18)?.toDouble()==160.0 }
            check(entry()!!.item.caffeineMg==null)
        } finally {
            entry()?.let { e -> app.store.update("delete") {
                it.discard("entry",setOf(e.id)).discard("products",setOf(e.item.snapshot.id))
            } }
        }
    }
}
