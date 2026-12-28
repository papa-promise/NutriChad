package app.nutrichad

import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.*
import org.junit.Assert.*

class DraftSearchTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()

    @Test fun editorReturnsKeepBothPagesAndAnchor() {
        val ctx=rule.activity
        val db=Room.inMemoryDatabaseBuilder(ctx,Local::class.java).build()
        val store=Store(db,ctx.cacheDir)
        fun asset(s:String)=ctx.assets.open("$s.json").bufferedReader().use { it.readText() }
        val themes=Themes(asset("AMOLED"),asset("Gruvbox"))
        val calls=CopyOnWriteArrayList<Int>()
        val fake=object:FoodLookup {
            override fun connected(name:String)=true
            override fun detail(query:String,id:Long):FoodHit=error("already detailed")
            override fun search(query:String,page:Int):List<FoodHit> {
                check(query=="Rice")
                calls.add(page)
                return List(if(page==2) 1 else 20) {
                    val id=20L*page+it+1
                    val p=Product("","Rice $id",Portion(100*SCALE,"г"),Nutrients(110*SCALE,0,0,0))
                    FoodHit(p.name,p,id,detailed=true)
                }
            }
        }
        fun waitText(value:String)=rule.waitUntil(10000) {
            rule.onAllNodesWithText(value).fetchSemanticsNodes().isNotEmpty()
        }
        fun more() {
            val label=ctx.getString(R.string.more_food)
            rule.onAllNodes(hasScrollToIndexAction())[0].performScrollToNode(hasText(label))
            rule.onNodeWithText(label).performClick()
        }
        try {
            rule.runOnIdle { ctx.setContent {
                App(store,Files(ctx.contentResolver,store),themes,SystemThemePreference(ctx),0,fake)
            } }
            rule.onNodeWithContentDescription(ctx.getString(R.string.add)).performClick()
            rule.onNodeWithText(ctx.getString(R.string.search)).performClick()
            rule.onNode(hasSetTextAction()).performTextInput("Rice")
            waitText("Rice 1")
            more()
            waitText("Rice 21")
            rule.onNode(hasScrollToIndexAction()).performScrollToKey("remote:26")
            val row=rule.onNodeWithText("Rice 26")
            val top=row.assertIsDisplayed().getUnclippedBoundsInRoot().top
            for(action in listOf("‹",ctx.getString(R.string.save_locally),ctx.getString(R.string.add_item))) {
                row.performClick()
                rule.onNodeWithText(ctx.getString(R.string.use_serving)).performClick()
                waitText(ctx.getString(R.string.composition))
                rule.onNodeWithText(action).performScrollTo().performClick()
                waitText(ctx.getString(R.string.search_code))
                rule.mainClock.advanceTimeBy(1100)
                rule.onNode(hasSetTextAction()).assertTextContains("Rice")
                assertEquals(top,rule.onAllNodesWithText("Rice 26")[0].assertIsDisplayed().getUnclippedBoundsInRoot().top)
                assertEquals(listOf(0,1),calls.toList())
            }
            more()
            waitText("Rice 41")
            assertEquals(listOf(0,1,2),calls.toList())
        } finally {
            rule.runOnIdle { ctx.setContent {} }
            db.close()
        }
    }
}
