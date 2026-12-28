package app.nutrichad

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.*
import org.junit.Assert.*

class MealHeaderTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()

    @Test fun searchEditorAndExistingItemsKeepIndependentMeals() {
        val ctx=rule.activity
        val store=(ctx.application as NutriApp).store
        val food=Product("rice","Synthetic rice",Portion(100*SCALE,"г"),Nutrients(120*SCALE,0,null,0))
        val api=object:FoodLookup {
            override fun connected(name:String)=true
            override fun detail(query:String,id:Long):FoodHit=error("already detailed")
            override fun search(query:String,page:Int)=listOf(FoodHit(food.name,food,42L,detailed=true))
        }
        var draft by mutableStateOf(store.diary.open(store.diary.today()).copy(items=listOf(Item(food))))
        var mode by mutableIntStateOf(0)
        var editing by mutableIntStateOf(-1)
        var selected by mutableStateOf<Item?>(null)
        fun read(name:String)=ctx.assets.open("$name.json").bufferedReader().use { it.readText() }
        val palette=Themes(read("AMOLED"),read("Gruvbox")).resolve(read("AMOLED"))
        rule.runOnIdle { ctx.setContent {
            CompositionLocalProvider(LocalPalette provides palette) {
                Column {
                    val settings=Settings(grouping=mode)
                    val current=selected
                    if(current==null) Add(draft,emptyList(),emptyList(),store,{ draft=it },
                        { item,index -> selected=item; editing=index },{},{},api,1,settings)
                    else Editor(current,food.id,store,null,{},{ selected=null },"",{},settings,draft.meal,editing>=0) { item,_,_ ->
                        val items=draft.items.toMutableList()
                        if(editing<0) items.add(item) else items[editing]=item
                        draft=draft.copy(items=items)
                        selected=null
                    }
                }
            }
        } }
        val meals=ctx.meals(Settings())
        val meal=ctx.getString(R.string.meal)
        fun pick(current:String,next:String) {
            rule.onNodeWithText("$current ▾").performClick()
            rule.onNode(hasText(next) and hasAnyAncestor(isPopup())).performClick()
        }
        pick(meal,meals[1])
        rule.onNode(hasSetTextAction()).performTextInput("rice")
        val details=ctx.getString(R.string.details_food)
        rule.waitUntil(10000) { rule.onAllNodesWithText(details).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(details).performClick()
        rule.onNodeWithText(ctx.getString(R.string.use_serving)).performClick()
        rule.waitUntil(5000) { rule.onAllNodesWithText(ctx.getString(R.string.composition)).fetchSemanticsNodes().isNotEmpty() }
        pick(meals[1],meals[2])
        fun submit()=rule.onNodeWithText(ctx.getString(R.string.add_item)).performScrollTo().performClick()
        submit()
        rule.runOnIdle {
            assertEquals(listOf(null,2),draft.items.map { it.meal })
            assertEquals(1,draft.meal)
            mode=1
            editing=0
            selected=draft.items.first()
        }
        pick(meal,meals[0])
        submit()
        rule.runOnIdle {
            assertEquals(listOf(0,2),draft.items.map { it.meal })
            assertEquals(food,draft.items.first().snapshot)
        }
        pick(meals[1],ctx.getString(R.string.free))
        rule.runOnIdle { assertNull(draft.meal); mode=2 }
        rule.onNodeWithText("$meal ▾").assertDoesNotExist()
        rule.onNodeWithText(meals[1]).performScrollTo().performClick()
        rule.runOnIdle { assertEquals(1,draft.meal) }
    }
}
