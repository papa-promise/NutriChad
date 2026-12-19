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
            assertEquals(before,clean.load(draft.day))
            assertArrayEquals(bytes,clean.image(id))
        } finally { db.close(); context.deleteDatabase(name); file.delete(); temp.delete() }
    }
    @Test fun paletteContract() {
        fun read(name: String) = context.assets.open("$name.json").bufferedReader().use { it.readText() }
        val themes = Themes(read("AMOLED"),read("Gruvbox"))
        listOf("AMOLED","Gruvbox","Minimal","All-Tokens","Polar").forEach { themes.resolve(read(it)) }
        val raw = read("Minimal")
        val one = themes.resolve(raw.replace("\"a\"","\"protein\""))
        val black = themes.resolve(themes.black)
        assertNotEquals(one[Role.protein],black[Role.protein])
        assertEquals(one[Role.energy],black[Role.energy])
        assertTrue(runCatching { themes.resolve("{") }.isFailure)
        assertTrue(runCatching { themes.resolve(raw.replace("1,","2,")) }.isFailure)
    }
}
class FlowTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    @Test fun caloriesDraftAndThemes() {
        fun tap(s: String) = rule.onNodeWithText(s).performClick()
        tap("＋  Добавить")
        tap("+ Продукт / КБЖУ")
        rule.onNodeWithText("Название").performTextInput("Тест")
        rule.onNodeWithText("Ккал").performTextInput("500")
        rule.onNodeWithText("В набор").performScrollTo().performClick()
        rule.activityRule.scenario.recreate()
        rule.onAllNodesWithText("Тест").assertCountEquals(2)
        rule.onNodeWithText("Название").performTextInput("тес")
        repeat(11) { tap("+ 100 г") }
        rule.onNodeWithText("Выбрано · 12",substring = true).assertExists()
        tap("Готово")
        rule.waitUntil(10000) { rule.onAllNodesWithText("Отменить").fetchSemanticsNodes().isNotEmpty() }
        tap("Отменить")
        rule.waitUntil(10000) { rule.onAllNodesWithText("Отменить").fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText("Выбрано · 12",substring = true).assertExists()
        tap("Готово")
        rule.waitUntil(10000) { rule.onAllNodesWithText("Отменить").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("6000,0").assertExists()
        tap("⋯")
        tap("Тема")
        tap("Gruvbox")
        tap("Отмена")
        tap("Gruvbox")
        tap("Применить")
        rule.waitUntil(10000) { rule.onAllNodesWithText("Импорт JSON").fetchSemanticsNodes().isNotEmpty() }
    }
}
