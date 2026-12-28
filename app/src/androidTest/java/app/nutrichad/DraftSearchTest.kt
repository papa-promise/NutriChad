package app.nutrichad

import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.*
import org.junit.Assert.*

class DraftSearchTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()

    @OptIn(ExperimentalTestApi::class)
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
        fun waitText(value:String)=rule.waitUntilAtLeastOneExists(hasText(value),timeoutMillis=10_000)
        fun SemanticsNodeInteraction.activate() {
            assertIsEnabled()
            performSemanticsAction(SemanticsActions.OnClick) { click -> check(click()) }
        }
        fun scrollToRemote(id:Int,offset:Int=0) {
            val list=rule.onAllNodes(hasScrollToIndexAction())[0]
            val node=list.fetchSemanticsNode()
            val index=rule.runOnIdle { node.config[SemanticsProperties.IndexForKey]("remote:$id") }
            check(index>=0) { "Missing remote result $id" }
            list.performScrollToIndex(index+offset)
        }
        fun more(lastId:Int) {
            // The pagination footer immediately follows the last remote result.
            // Scroll directly to the footer even when the keyboard shrinks the list.
            scrollToRemote(lastId,offset=1)
            val label=ctx.getString(R.string.more_food)
            waitText(label)
            rule.onNodeWithText(label).assertIsDisplayed().activate()
        }
        fun topOf(node:SemanticsNodeInteraction):Float {
            val displayed=node.assertIsDisplayed().fetchSemanticsNode()
            return rule.runOnIdle { displayed.positionInRoot.y }
        }
        var dismissSearchIme:()->Unit={}
        val host=rule.runOnIdle { ComposeView(ctx).also { ctx.setContentView(it) } }
        try {
            rule.waitForIdle()
            rule.runOnIdle { host.setContent {
                val focus=LocalFocusManager.current
                val keyboard=LocalSoftwareKeyboardController.current
                SideEffect { dismissSearchIme={ focus.clearFocus(force=true); keyboard?.hide() } }
                App(store,Files(ctx.contentResolver,store),themes,SystemThemePreference(ctx),0,fake)
            } }
            rule.waitForIdle()
            rule.onNodeWithContentDescription(ctx.getString(R.string.add)).performClick()
            rule.onNodeWithText(ctx.getString(R.string.search)).performClick()
            rule.onNode(hasSetTextAction()).performTextInput("Rice")
            // Do not leave an IME window competing for focus with the food dialog.
            rule.runOnIdle { dismissSearchIme() }
            rule.mainClock.advanceTimeByFrame()
            waitText("Rice 1")
            more(20)
            waitText("Rice 21")
            scrollToRemote(26)
            val row=rule.onNodeWithText("Rice 26")
            val top=topOf(row)
            val serving=hasText(ctx.getString(R.string.use_serving)) and hasAnyAncestor(isDialog())
            val editorTitle=ctx.getString(R.string.composition)
            var previousServingId:Int?=null
            for(action in listOf("‹",ctx.getString(R.string.save_locally),ctx.getString(R.string.add_item))) {
                val previous=previousServingId
                // The preceding window can still be registered after returning from the editor.
                // Activate only the confirmation from this newly opened dialog.
                val currentServing=serving and SemanticsMatcher("new serving action") { it.id!=previous }
                row.assertIsDisplayed().activate()
                rule.waitUntilAtLeastOneExists(currentServing,timeoutMillis=10_000)
                val confirm=rule.onNode(currentServing).assertIsDisplayed()
                previousServingId=confirm.fetchSemanticsNode().id
                confirm.activate()
                rule.mainClock.advanceTimeByFrame()
                // The required end state is a visible editor. An outgoing Android dialog
                // can remain in the Compose root registry during window handoff.
                val editorHeading=rule.onNode(hasText(editorTitle) and !hasAnyAncestor(isDialog()))
                try {
                    rule.waitUntil(10_000) { editorHeading.isDisplayed() }
                } catch (_:ComposeTimeoutException) {
                    val modal=rule.onAllNodes(serving).fetchSemanticsNodes().size
                    val headings=rule.onAllNodesWithText(editorTitle).fetchSemanticsNodes().size
                    fun count(label:Int)=rule.onAllNodesWithText(ctx.getString(label)).fetchSemanticsNodes().size
                    val search=count(R.string.search_code)
                    val create=count(R.string.create_food)
                    val editorActions=count(R.string.add_item)+count(R.string.save_locally)
                    throw AssertionError("Editor did not become visible before '$action': serving=$modal, editor=$headings, search=$search, create=$create, editor actions=$editorActions")
                }
                editorHeading.assertIsDisplayed()
                // The editor is a composed Column: actions can be invoked via semantics
                // without relying on pointer coordinates during the screen transition.
                rule.onNodeWithText(action).activate()
                val searchLabel=ctx.getString(R.string.search_code)
                rule.waitUntil(10_000) {
                    rule.onAllNodesWithText(editorTitle).fetchSemanticsNodes().isEmpty() &&
                        rule.onAllNodesWithText(searchLabel).fetchSemanticsNodes().isNotEmpty()
                }
                rule.mainClock.advanceTimeBy(1100)
                rule.onNode(hasSetTextAction()).assertTextContains("Rice")
                assertEquals(top,topOf(rule.onAllNodesWithText("Rice 26")[0]))
                assertEquals(listOf(0,1),calls.toList())
            }
            more(40)
            waitText("Rice 41")
            assertEquals(listOf(0,1,2),calls.toList())
        } finally {
            try {
                rule.runOnIdle { host.disposeComposition() }
                rule.waitForIdle()
            } finally { db.close() }
        }
    }
}
