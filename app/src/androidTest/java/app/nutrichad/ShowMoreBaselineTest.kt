package app.nutrichad
import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test

class ShowMoreBaselineTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()

    @Test fun capture() {
        val ctx=rule.activity
        val app=ctx.application as NutriApp
        val runner=InstrumentationRegistry.getInstrumentation()
        val name=InstrumentationRegistry.getArguments().getString("theme","AMOLED")
        fun read(theme:String)=ctx.assets.open("$theme.json").bufferedReader().use { it.readText() }
        val palette=Themes(read("AMOLED"),read("Gruvbox")).resolve(read(name))
        val fixture=object : FoodLookup {
            override fun connected(name:String)=name=="food"
            override fun search(query:String,page:Int)=if(page==0) (1..20).map { id ->
                val p=Product("fixture$id","Fixture food $id",Portion(100*SCALE,"г"),Nutrients(150*SCALE,8*SCALE,5*SCALE,15*SCALE))
                FoodHit(p.name,p,id.toLong())
            } else if(page==1) listOf(FoodHit("Next-page fixture",remoteId=21L)) else error("Unexpected extra page: $page")
            override fun detail(query:String,id:Long):FoodHit=error("Not needed for baseline")
        }
        var keyboard: androidx.compose.ui.platform.SoftwareKeyboardController? = null
        rule.runOnIdle {
            ctx.setContent {
                keyboard=LocalSoftwareKeyboardController.current
                CompositionLocalProvider(LocalPalette provides palette) {
                    MaterialTheme(colorScheme=palette.asMaterialScheme()) { Surface(Modifier.fillMaxSize(),color=palette[Role.bg]) {
                        Add(Draft("fixture","2026-12-28"),emptyList(),emptyList(),app.store,{}, { _,_ -> },{},{},
                            api=fixture,initialTab=1)
                    } }
                }
            }
        }
        rule.onNodeWithText(ctx.getString(R.string.search_code)).performTextInput("food")
        rule.runOnIdle { keyboard?.hide() }
        rule.waitUntil(10000) { rule.onAllNodesWithText("Fixture food 1").fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(ctx.getString(R.string.more_food)))
        rule.onNodeWithText(ctx.getString(R.string.more_food)).assertIsDisplayed()
        rule.waitForIdle()
        app.openFileOutput("show-more-$name.png",0).use { runner.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG,100,it) }
        rule.onNodeWithText(ctx.getString(R.string.more_food)).performClick()
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Next-page fixture"))
        rule.onNodeWithText("Next-page fixture").assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.more_food)).assertDoesNotExist()
    }
}