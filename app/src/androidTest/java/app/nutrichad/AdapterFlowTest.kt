package app.nutrichad

import android.os.Looper
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.*
import org.junit.Assert.*

class AdapterFlowTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()
    private fun label(id:Int)=rule.activity.getString(id)
    private fun show(theme:String="AMOLED",content:@Composable ()->Unit) {
        val ctx=rule.activity
        fun read(name:String)=ctx.assets.open("$name.json").bufferedReader().use { it.readText() }
        val palette=Themes(read("AMOLED"),read("Gruvbox")).resolve(read(theme))
        rule.runOnIdle {
            ctx.setContent { CompositionLocalProvider(LocalPalette provides palette) { Column { content() } } }
        }
        rule.waitForIdle()
    }

    @Test fun switchUnitsOnPortionScreenAndReopenDiary() {
        val ctx=rule.activity
        val store=(ctx.application as NutriApp).store
        val p=Product("conversion-fixture","Snack",Portion(SCALE,"порц."),
            Nutrients(160*SCALE,SCALE,7*SCALE,25*SCALE),
            last=Portion(40*SCALE,"г",number("0.025")))
        var saved by mutableStateOf<Item?>(null)
        var edited:Portion?=null
        val day=store.diary.today()
        show("Gruvbox") {
            val selected=saved
            if(selected==null) {
                Editor(Item(p),p.id,store,null,{},{},"",{},Settings(),null) { item,changed,only ->
                    check(!only && !changed)
                    saved=item
                }
            } else {
                val row=remember {
                    val (batch,entries)=store.diary.confirm(store.diary.open(day).copy(items=listOf(selected)))
                    batch to entries.single()
                }
                EditLine(row,Settings(),{},{ portion,_,_,_,_ -> edited=portion },{},{})
            }
        }
        fun amount(id:String)=rule.onNodeWithText(ctx.getString(R.string.amount,ctx.unitName(id)))
        fun switch(from:String,to:String) {
            rule.onAllNodesWithText(ctx.unitName(from)+" ▾").onLast().performScrollTo().performClick()
            rule.onNodeWithText(ctx.unitName(to)).performScrollTo().performClick()
        }
        fun checkTotal(kcal:String)=rule.onNodeWithText(ctx.localized(kcal)+" "+label(R.string.short_kcal),
            substring=true).performScrollTo().assertIsDisplayed()
        amount("г").assertTextContains("40")
        switch("г","порц.")
        amount("порц.").assertTextContains("1")
        checkTotal("160.0")
        amount("порц.").performScrollTo().performTextReplacement("2")
        checkTotal("320.0")
        switch("порц.","oz")
        amount("oz").assertTextContains("2.821917")
        checkTotal("320.0")
        assertNull(saved)
        rule.onNodeWithText(label(R.string.add_item)).performScrollTo().performClick()
        rule.waitUntil(5000) { saved!=null }
        amount("oz").assertTextContains("2.821917")
        switch("oz","г")
        amount("г").assertTextContains("80")
        checkTotal("320.0")
        assertNull(edited)
        rule.onNodeWithText(label(R.string.save)).performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals(80*SCALE,edited?.amount)
            assertEquals("oz",saved?.portion?.unit)
            assertEquals(p,saved?.snapshot)
        }
    }

    @Test fun providerServingToEditorKeepsNutritionAndRejectsUnknownVolume() {
        val ctx=rule.activity
        val store=(ctx.application as NutriApp).store
        val api=object:FoodLookup {
            override fun connected(name:String)=true
            override fun search(query:String,page:Int)=emptyList<FoodHit>()
            override fun detail(query:String,id:Long):FoodHit=error("fixture already has details")
        }
        val options=listOf(ServingOption("small bar",40*SCALE))
        val product=Product("provider-fixture","Test bar",Portion(100*SCALE,"г"),
            Nutrients(400*SCALE,10*SCALE,null,null,mapOf(14 to number("2.5"),18 to 0L))).withOptions(options)
        var chosen by mutableStateOf<Item?>(null)
        var saved:Item?=null
        show {
            val selected=chosen
            if(selected==null) {
                FoodDetail(api,"bar",FoodHit("Test bar",product,42L,options,detailed=true),{}) { food,portion ->
                    chosen=Item(food,portion)
                }
            } else {
                Editor(selected,product.id,store,null,{},{ },"",{},Settings(),null) { item,_,only ->
                    check(!only)
                    saved=item
                }
            }
        }
        rule.onNodeWithText("small bar ·",substring=true).performScrollTo().performClick()
        fun amount(id:String)=rule.onNodeWithText(ctx.getString(R.string.amount,ctx.unitName(id)))
        amount("г").assertTextContains("40")
        rule.onAllNodesWithText(ctx.unitName("г")+" ▾").onLast().performScrollTo().performClick()
        rule.onNodeWithText("small bar").performClick()
        amount("named:small bar").assertTextContains("1").performTextReplacement("2")
        rule.onNodeWithText("small bar ▾").performScrollTo().performClick()
        rule.onNodeWithText(ctx.unitName("мл")).performScrollTo().performClick()
        amount("named:small bar").assertTextContains("2")
        rule.onNodeWithText(ctx.localized("320.0")+" "+label(R.string.short_kcal),
            substring=true).performScrollTo().assertIsDisplayed()
        assertNull(saved)
        rule.onNodeWithText(label(R.string.add_item)).performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals("named:small bar",saved?.portion?.unit)
            assertEquals(320.0,saved!!.value(0)!!.toDouble(),0.0)
            assertEquals(2.0,saved!!.value(14)!!.toDouble(),0.0)
            assertEquals(0.0,saved!!.value(18)!!.toDouble(),0.0)
            assertNull(saved!!.value(13))
            assertFalse(saved!!.snapshot.saved)
            assertEquals(100*SCALE,saved!!.snapshot.last.amount)
        }
    }

    @Test fun remotePortionActionsGruvbox() = verifyPortionActions("Gruvbox")
    @Test fun remotePortionActionsAmoled() = verifyPortionActions("AMOLED")

    private fun verifyPortionActions(theme:String) {
        val store=(rule.activity.application as NutriApp).store
        val p=Product("portion-test","Test drink",Portion(100*SCALE,"г"),
            Nutrients(SCALE,null,null,null),saved=false)
        val events=mutableListOf<Pair<Boolean,Boolean>>()
        show(theme) {
            Editor(Item(p),p.id,store,null,{},{},"",{},Settings(),null) { item,_,only ->
                events.add(item.snapshot.saved to only)
            }
        }
        val add=rule.onNodeWithText(label(R.string.add_item)).performScrollTo()
        val save=rule.onNodeWithText(label(R.string.save_locally)).performScrollTo()
        val left=add.fetchSemanticsNode().boundsInRoot
        val right=save.fetchSemanticsNode().boundsInRoot
        assertTrue(left.right < right.left)
        assertEquals(left.top,right.top,1f)
        assertEquals(left.bottom,right.bottom,1f)
        add.performClick()
        save.performClick()
        rule.runOnIdle { assertEquals(listOf(false to false,true to true),events) }
    }

    @Test fun remoteCardSeparatesSaveAndLog() = verifyRemoteCard("AMOLED")
    @Test fun remoteCardGruvbox() = verifyRemoteCard("Gruvbox")

    private fun verifyRemoteCard(theme:String) {
        val api=object:FoodLookup {
            override fun connected(name:String)=true
            override fun search(query:String,page:Int)=emptyList<FoodHit>()
            override fun detail(query:String,id:Long):FoodHit=error("already detailed")
        }
        val p=Product("","Test drink",Portion(100*SCALE,"г"),Nutrients(SCALE,null,null,null))
        var catalog by mutableStateOf(emptyList<Product>())
        var logged:Product?=null
        val state=SearchState(false)
        var selected by mutableStateOf<FoodHit?>(null)
        show(theme) {
            androidx.compose.foundation.lazy.LazyColumn { remoteResults(state) { selected=it } }
            selected?.let { hit ->
                FoodDetail(api,"test",hit,{ selected=null },catalog,
                    { catalog=catalog+it }) { product,_ -> logged=product }
            }
        }
        rule.onNodeWithText(label(R.string.provider_search)).performClick()
        rule.runOnIdle {
            assertEquals(1,state.attempt)
            state.busy=false
            state.rows=listOf(FoodHit("Test drink",p,77L,detailed=true))
        }
        rule.onNodeWithText("Powered by FatSecret").assertDoesNotExist()
        rule.onNodeWithText("FatSecret",useUnmergedTree=true).assertExists()
        val details=rule.onNodeWithText(label(R.string.details_food))
        details.performClick()
        val use=rule.onNodeWithText(label(R.string.use_serving)).assertIsDisplayed()
        val save=rule.onNodeWithText(label(R.string.save_locally)).assertIsDisplayed()
        val close=rule.onNodeWithText(label(R.string.close)).assertIsDisplayed()
        val top=use.fetchSemanticsNode().boundsInRoot
        val middle=save.fetchSemanticsNode().boundsInRoot
        val bottom=close.fetchSemanticsNode().boundsInRoot
        assertTrue(top.bottom < middle.top && middle.bottom < bottom.top)
        assertEquals(top.width,middle.width,1f)
        close.performClick()
        use.assertDoesNotExist()
        details.performClick()
        use.performClick()
        assertFalse(requireNotNull(logged).saved)
        assertTrue(catalog.isEmpty())
        logged=null
        rule.onNodeWithText(label(R.string.save_locally)).performClick()
        rule.waitUntil(5000) { rule.onAllNodesWithText(label(R.string.local_saved)).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(catalog.single().saved)
        assertNull(logged)
        rule.onNodeWithText(label(R.string.save_locally)).assertDoesNotExist()
        rule.onNode(hasText("FatSecret") and hasAnyAncestor(isDialog()),useUnmergedTree=true).assertExists()
    }

    @Test fun waitForDetailBeforeUseServing() {
        val gate=CountDownLatch(1)
        val p=Product("","Fixture",Portion(100*SCALE,"г"),Nutrients(SCALE,null,null,null))
        val hit=FoodHit("Fixture",p,19L)
        val api=object:FoodLookup {
            override fun connected(name:String)=true
            override fun search(query:String,page:Int)=emptyList<FoodHit>()
            override fun detail(query:String,id:Long):FoodHit {
                check(gate.await(20,TimeUnit.SECONDS))
                return hit.copy(product=p.copy(nutrients=p.nutrients.copy(extras=mapOf(14 to number("0.02")))),detailed=true)
            }
        }
        var result:Product?=null
        show { FoodDetail(api,"fixture",hit,{}) { product,_ -> result=product } }
        val use=rule.onNodeWithText(label(R.string.use_serving))
        try { use.assertIsNotEnabled() } finally { gate.countDown() }
        rule.waitUntil(5000) { rule.onAllNodes(hasText(label(R.string.use_serving)) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        use.performClick()
        rule.runOnIdle { assertEquals(number("0.02"),result?.nutrients?.extras?.get(14)) }
    }

    @Test fun addTabsRetainFatSecretPagesAndAnchorUntilQueryChanges() {
        val ctx=rule.activity
        val store=(ctx.application as NutriApp).store
        val draft=Draft("pagination-test",LocalDate.now().toString())
        val cache=DraftSearch()
        val calls=CopyOnWriteArrayList<Pair<String,Int>>()
        val api=object:FoodLookup {
            override fun connected(name:String)=name=="food"
            override fun search(query:String,page:Int):List<FoodHit> {
                calls.add(query to page)
                val size=if(query=="oat" && page<2) 20 else 1
                return List(size) { i -> FoodHit("Fixture $query $page row $i",remoteId=(page*20+i+1).toLong()) }
            }
            override fun detail(query:String,id:Long):FoodHit=error("unexpected detail")
        }
        fun asset(name:String)=ctx.assets.open("$name.json").bufferedReader().use { it.readText() }
        val palette=Themes(asset("AMOLED"),asset("Gruvbox")).resolve(asset("AMOLED"))
        // Mount the fixture only after the activity's original diary composition detaches.
        val host=rule.runOnIdle {
            androidx.compose.ui.platform.ComposeView(ctx).also { ctx.setContentView(it) }
        }
        rule.waitForIdle()
        rule.runOnIdle {
            host.setContent {
                CompositionLocalProvider(LocalPalette provides palette) {
                    androidx.compose.material3.MaterialTheme(colorScheme=palette.asMaterialScheme()) {
                        Column {
                            Add(draft,emptyList(),emptyList(),store,{},{ _,_ -> },{},{},
                                api=api,initialTab=1,draftSearch=cache)
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        fun tap(id:Int) {
            rule.onNodeWithText(label(id)).assertIsEnabled().performSemanticsAction(
                androidx.compose.ui.semantics.SemanticsActions.OnClick) { click -> check(click()) }
        }
        fun waitRows(n:Int)=rule.waitUntil(5000) { rule.runOnIdle { cache.current?.rows?.size==n } }
        fun scrollToRemote(id:Int,offset:Int=0) {
            val list=rule.onAllNodes(hasScrollToIndexAction())[0]
            val node=list.fetchSemanticsNode()
            val index=rule.runOnIdle { node.config[androidx.compose.ui.semantics.SemanticsProperties.IndexForKey]("remote:$id") }
            check(index>=0) { "Missing remote result $id" }
            list.performScrollToIndex(index+offset)
        }
        fun more(lastId:Int) {
            scrollToRemote(lastId,offset=1)
            rule.onNodeWithText(label(R.string.more_food)).assertIsDisplayed()
            tap(R.string.more_food)
        }
        rule.onNode(hasSetTextAction()).performTextReplacement("oat")
        waitRows(20)
        more(20)
        waitRows(40)
        scrollToRemote(27)
        rule.onNodeWithText("Fixture oat 1 row 6").assertIsDisplayed()
        val first=rule.runOnIdle { cache.current!!.list.let { it.firstVisibleItemIndex to it.firstVisibleItemScrollOffset } }
        tap(R.string.mine)
        tap(R.string.search)
        rule.onNodeWithText("Fixture oat 1 row 6").assertIsDisplayed()
        assertEquals(first,rule.runOnIdle { cache.current!!.list.let { it.firstVisibleItemIndex to it.firstVisibleItemScrollOffset } })
        assertEquals(listOf("oat" to 0,"oat" to 1),calls.toList())
        more(40)
        waitRows(41)
        assertEquals(listOf("oat" to 0,"oat" to 1,"oat" to 2),calls.toList())
        tap(R.string.mine)
        rule.onNode(hasSetTextAction()).assertTextContains("oat").performTextReplacement("rice")
        assertEquals(3,calls.size)
        tap(R.string.search)
        waitRows(1)
        rule.onNodeWithText("Fixture rice 0 row 0").assertIsDisplayed()
        assertEquals(listOf("oat" to 0,"oat" to 1,"oat" to 2,"rice" to 0),calls.toList())
    }

    @Test fun lookupDebouncesAndRejectsLateResponses() {
        val calls=CopyOnWriteArrayList<String>()
        val pending=CountDownLatch(1)
        val api=object:FoodLookup {
            override fun connected(name:String)=true
            override fun search(query:String,page:Int):List<FoodHit> {
                check(Looper.myLooper()!=Looper.getMainLooper())
                calls.add(query)
                if(query=="old") pending.await(3,TimeUnit.SECONDS)
                return listOf(FoodHit(query))
            }
            override fun detail(query:String,id:Long):FoodHit=error("unexpected detail")
        }
        var input by mutableStateOf("  ")
        show { Label(rememberSearch(api,input)?.rows?.firstOrNull()?.label ?: "empty") }
        Thread.sleep(400)
        assertTrue(calls.isEmpty())
        fun type(text:String) { rule.runOnIdle { input=text }; rule.waitForIdle() }
        type("o")
        rule.mainClock.advanceTimeBy(500)
        assertTrue(calls.isEmpty())
        type("ol")
        type("old")
        rule.waitUntil(3000) { calls.contains("old") }
        type("new")
        pending.countDown()
        rule.waitUntil(3000) { rule.onAllNodesWithText("new").fetchSemanticsNodes().isNotEmpty() }
        type("")
        rule.onNodeWithText("empty").assertExists()
        assertEquals(listOf("old","new"),calls.toList())
    }

    @Test fun togglingUnitsKeepsExactGoals() {
        val ctx=rule.activity
        val goals=Settings(goal=2000,proteinGoal=number("149.123456"),fatGoal=80*SCALE,carbsGoal=170*SCALE)
        var saved:Settings?=null
        show { Goal(goals) { saved=it } }
        repeat(3) {
            rule.onNodeWithText("lbs").performClick()
            rule.onNodeWithText("%").performClick()
            rule.onNodeWithText("36").assertExists()
            rule.onNodeWithText(ctx.unitName("г")).performClick()
        }
        rule.onNodeWithText(ctx.localized("149.123456")).assertExists()
        rule.onNodeWithText(label(R.string.save_goal)).performClick()
        rule.runOnIdle { assertEquals(goals,saved) }
        rule.onNodeWithText(label(R.string.protein)+" "+ctx.unitName("г")).performTextReplacement("150")
        rule.onNodeWithText("2000").assertExists()
        rule.onNodeWithText("%").performClick()
        rule.onNodeWithText(label(R.string.goal)).performTextReplacement("2500")
        rule.onNodeWithText(label(R.string.save_goal)).performClick()
        rule.runOnIdle { assertEquals(100*SCALE,saved?.fatGoal) }
    }

    @Test fun loadWeekAndConfirm() {
        val ctx=rule.activity
        val db=Room.inMemoryDatabaseBuilder(ctx,Local::class.java).build()
        val store=Store(db,ctx.cacheDir)
        val date=LocalDate.parse("2026-03-07")
        val key=date.toString()
        store.apply(Settings(goal=2000)) // default manual-workout share is zero
        var state by mutableStateOf(store.load(key))
        val api=object:WorkoutSource {
            override fun connected(name:String)=true
            override fun download(day:LocalDate,start:LocalDate):List<Workout> {
                check(day==date && start==date.minusDays(6))
                return activities("""[{"id":"a","start_date_local":"2026-03-07","type":"Ride",
                    "moving_time":900,"calories":350.0}]""",day,start)
            }
        }
        try {
            show { Workouts(date,state.settings,store,api,{},{},{ state=it }) }
            fun tap(id:Int)=rule.onNodeWithText(label(id)).performScrollTo().performClick()
            tap(R.string.load_week)
            rule.waitUntil(5000) { state.settings.workouts.size==1 }
            rule.onNodeWithText("350").assertExists()
            assertEquals(2000L,state.settings.target(key))
            tap(R.string.confirm_extra)
            rule.waitUntil(5000) { state.settings.target(key)==2350L }
            tap(R.string.load_week)
            rule.waitUntil(5000) { rule.onAllNodesWithText(ctx.getString(R.string.loaded,1)).fetchSemanticsNodes().isNotEmpty() }
            assertEquals(2350L,state.settings.target(key))
            assertEquals(2000L,state.settings.target(date.minusDays(1).toString()))
            rule.onNodeWithText(label(R.string.allowance)).performTextReplacement("75")
            tap(R.string.confirm_extra)
            rule.waitUntil(5000) { state.settings.target(key)==2075L }
            rule.onNodeWithText(label(R.string.allowance)).performTextReplacement("0")
            tap(R.string.confirm_extra)
            rule.waitUntil(5000) { state.settings.target(key)==2000L }
            assertEquals(0,store.load(key).settings.workouts.single().suggested(0))
            tap(R.string.delete)
            rule.onNode(hasText(label(R.string.confirm_extra)) and hasAnyAncestor(isDialog())).performClick()
            rule.waitUntil(5000) { state.settings.workouts.isEmpty() }
            assertEquals(2000L,state.settings.target(key))
        } finally { db.close() }
    }
}
