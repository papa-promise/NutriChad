package app.nutrichad

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.*
import org.junit.Assert.*
import java.io.*
import java.util.UUID

class OfflineTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    @Test fun restartTransferAndRollback() {
        val name = UUID.randomUUID().toString()
        fun open() = Room.databaseBuilder(context,Local::class.java,name).build()
        val file = File.createTempFile("test",".zip",context.cacheDir)
        val bytes = ByteArrayOutputStream().also {
            Bitmap.createBitmap(48,48,Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG,90,it)
        }.toByteArray()
        val id = bytes.digest()
        val p = Product("stable","Йогурт",Portion(number("100"),"г"),
            Nutrients(number("130"),number("17"),number("5"),number("2")),id)
        val diary = Diary()
        val draft = diary.open(diary.today()).copy(items = List(12) {
            Item(p,Portion(number((it+1).toString()),"г"))
        },changes = listOf(p))
        var db = open()
        val temp = Store(db,context.cacheDir).temp(id)
        try {
            val store = Store(db,context.cacheDir)
            temp.writeBytes(bytes)
            store.confirm(draft)
            assertTrue(runCatching { store.confirm(draft) }.isFailure)
            val before = store.load(draft.day)
            assertEquals(12,before.rows.size)
            assertEquals(1,before.rows.map { it.first.eatenAtMs }.distinct().size)
            temp.delete()
            db.close()
            db = open()
            val restarted = Store(db,context.cacheDir)
            assertEquals(before,restarted.load(draft.day))
            restarted.export(file)
            assertTrue(runCatching { restarted.restore(file,{},{}) }.isFailure)
            assertEquals(before,restarted.load(draft.day))
            val revised = p.copy(nutrients = p.nutrients.copy(kcal = number("200")),revision = 2)
            restarted.confirm(draft.copy(id = "other",items = listOf(Item(revised)),changes = listOf(revised)))
            val updated = restarted.load(draft.day)
            assertEquals(12,updated.rows.count { it.second.item.snapshot.nutrients == p.nutrients })
            assertEquals(revised,updated.products.single())
            restarted.undo(draft.id)
            assertEquals("other",restarted.load(draft.day).rows.single().first.id)
            db.close()
            context.deleteDatabase(name)
            db = open()
            val clean = Store(db,context.cacheDir)
            assertTrue(runCatching { clean.restore(file,{},{ error("abort") }) }.isFailure)
            assertEquals(ViewData(),clean.load(draft.day))
            assertNull(clean.image(id))
            assertEquals(0,clean.restore(file,{},{ }))
            val restored=clean.load(draft.day)
            assertNotEquals(before.revision,restored.revision)
            assertEquals(before.copy(revision=restored.revision),restored)
            assertArrayEquals(bytes,clean.image(id))
            val old = clean.snapshot()
            val stale = clean.inspect(file) {}
            clean.edit(old.entries.first(),Portion(number("42"),"г"),615,1)
            assertTrue(runCatching { clean.publish(stale) {} }.isFailure)
            val edited = clean.snapshot()
            assertEquals(old.entries.drop(1),edited.entries.drop(1))
            val preview = clean.inspect(file) {}
            val original = file.readBytes()
            file.appendBytes(byteArrayOf(1))
            assertTrue(runCatching { clean.publish(preview) {} }.isFailure)
            assertEquals(edited,clean.snapshot())
            file.writeBytes(original)
            val plan = clean.inspect(file) {}
            assertTrue(runCatching { clean.publish(plan) { error("abort") } }.isFailure)
            assertEquals(edited,clean.snapshot())
            clean.publish(plan) {}
            assertEquals(old.entries,clean.snapshot().entries)
            clean.undo(draft.id)
            clean.publish(clean.inspect(file) {}) {}
            assertTrue(clean.snapshot().entries.isEmpty())
        } finally { db.close(); context.deleteDatabase(name); file.delete(); temp.delete() }
    }
    @Test fun paletteContract() {
        fun read(name: String) = context.assets.open("$name.json").bufferedReader().use { it.readText() }
        val themes = Themes(read("AMOLED"),read("Gruvbox"))
        listOf("AMOLED","Gruvbox","Minimal","All-Tokens","Polar").forEach { themes.resolve(read(it)) }
        val raw = """{"format":"nutrichad.theme","version":1,"name":"Test","base":"black","colors":{"a":"#cbff67"}}"""
        val one = themes.resolve(raw.replace("\"a\"","\"protein\""))
        val black = themes.resolve(themes.black)
        assertNotEquals(one[Role.protein],black[Role.protein])
        assertNotEquals(black[Role.dim],black[Role.portion])
        val portion=themes.resolve(raw.replace("\"a\"","\"portion\""))
        assertEquals(one[Role.protein],portion[Role.portion])
        val custom=themes.resolve(raw.replace("\"a\"","\"syncSuccess\""))
        assertNotEquals(custom[Role.syncSuccess],black[Role.syncSuccess])
        assertEquals(one[Role.energy],black[Role.energy])
        assertTrue(runCatching { themes.resolve("{") }.isFailure)
        assertTrue(runCatching { themes.resolve(raw.replace("1,","2,")) }.isFailure)
    }
}
class FlowTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    @Test fun caloriesDraftAndThemes() {
        val app=rule.activity.application as NutriApp
        val initial=app.store.load(app.store.diary.today().toString()).rows.map { it.second.item }
        val expected=(initial.mapNotNull { it.value(0) }.sumOf { it } + 6000.toBigDecimal()).setScale(0,java.math.RoundingMode.HALF_UP).toPlainString()
        fun tap(s: String) = rule.onNodeWithText(s).performClick()
        rule.onNodeWithContentDescription(rule.activity.getString(R.string.add)).performClick()
        tap(rule.activity.getString(R.string.new_food))
        val instrumentation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        val result=android.content.Intent().putExtra("SCAN_RESULT","4603421355351").putExtra("SCAN_RESULT_FORMAT","EAN_13")
        val monitor=instrumentation.addMonitor("com.journeyapps.barcodescanner.CaptureActivity",
            android.app.Instrumentation.ActivityResult(android.app.Activity.RESULT_OK,result),true)
        try {
            repeat(2) {
                rule.onNodeWithContentDescription(rule.activity.getString(R.string.scan)).performScrollTo().performClick()
                rule.waitForIdle()
            }
            rule.onNodeWithText("4603421355351").assertExists()
        } finally { instrumentation.removeMonitor(monitor) }
        rule.onNodeWithText(rule.activity.getString(R.string.name)).performScrollTo().performTextInput("Тест")
        rule.onNodeWithText(rule.activity.getString(R.string.kcal)).performTextInput("500")
        rule.onNodeWithText(rule.activity.getString(R.string.add_item)).performScrollTo().performClick()
        rule.activityRule.scenario.recreate()
        // The catalog index is built off the UI thread after activity recreation.
        rule.waitUntil(5000) { rule.onAllNodesWithText("Тест").fetchSemanticsNodes().size==2 }
        rule.onAllNodesWithText("Тест").assertCountEquals(2)
        rule.onNodeWithText(rule.activity.getString(R.string.name)).performTextInput("тес")
        rule.waitForIdle()
        repeat(11) { tap("+ 100 "+rule.activity.unitName("г")) }
        rule.waitUntil(3000) { rule.onAllNodesWithText(rule.activity.getString(R.string.selected_foods,12,rule.activity.localized("6000,0"))).fetchSemanticsNodes().isNotEmpty() }
        tap(rule.activity.getString(R.string.done))
        rule.waitUntil(10000) { rule.onAllNodesWithText(rule.activity.localized(expected)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(rule.activity.getString(R.string.undo)).assertDoesNotExist()
        rule.onNodeWithText(rule.activity.localized(expected)).assertExists()
        tap("⋯")
        tap(rule.activity.getString(R.string.settings))
        tap(rule.activity.getString(R.string.style_menu))
        val hide=rule.activity.getString(R.string.hide_chad)
        tap(hide)
        rule.waitUntil(5000) { app.store.load(app.store.diary.today().toString()).settings.hideChad }
        rule.activityRule.scenario.recreate()
        rule.waitForIdle()
        tap(hide)
        rule.waitUntil(5000) { !app.store.load(app.store.diary.today().toString()).settings.hideChad }
        tap(rule.activity.getString(R.string.theme))
        tap("Gruvbox")
        tap(rule.activity.getString(R.string.cancel))
        tap("Gruvbox")
        tap(rule.activity.getString(R.string.apply_theme))
        rule.waitUntil(10000) { rule.onAllNodesWithText(rule.activity.getString(R.string.import_json)).fetchSemanticsNodes().isNotEmpty() }
    }
}

class WorkoutFlowTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    @Test fun manualWorkoutOnDiary() {
        fun label(id: Int) = rule.activity.getString(id)
        rule.onNodeWithContentDescription(label(R.string.add)).performClick()
        rule.onNodeWithText(label(R.string.workouts)).performClick()
        rule.onNodeWithText("＋ "+label(R.string.manual)).performClick()
        rule.onNodeWithText(label(R.string.manual_name)).performTextInput("RideTest")
        rule.onNodeWithText(label(R.string.minutes)).performTextInput("45")
        rule.onNodeWithText(label(R.string.burn)).performTextInput("350")
        rule.onNodeWithText(label(R.string.save)).performScrollTo().performClick()
        fun awaitRide() = rule.waitUntil(10000) {
            rule.onAllNodesWithText("RideTest",substring=true).fetchSemanticsNodes().size==1 &&
                rule.onAllNodesWithText(label(R.string.burn)).fetchSemanticsNodes().isEmpty()
        }
        awaitRide()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.activityRule.scenario.recreate()
        rule.onNodeWithText(label(R.string.workouts)).performClick()
        awaitRide()
    }
}
