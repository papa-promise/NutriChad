package app.nutrichad

import androidx.activity.compose.setContent
import androidx.room.Room
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.util.UUID
import java.io.File
import org.junit.*
import org.junit.Assert.*

class SavedFoodRemovalScreenTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()

    @Test fun cancelThenDeleteFromMyFoodsKeepsOtherCardsAndHistoricalSnapshot() {
        val ctx=rule.activity
        val db=Room.inMemoryDatabaseBuilder(ctx,Local::class.java).build()
        val store=Store(db,ctx.cacheDir)
        fun asset(s:String)=ctx.assets.open("$s.json").bufferedReader().use { it.readText() }
        val themes=Themes(asset("AMOLED"),asset("Gruvbox"))
        try {
        val suffix=UUID.randomUUID().toString().take(6)
        val day=store.diary.today()
        // Unique synthetic media, so unrelated fixtures cannot reference this hash.
        val bytes="test-image-$suffix".toByteArray()
        val h=bytes.digest()
        store.temp(h).writeBytes(bytes)
        val a=Product("a-$suffix","Remove $suffix",Portion(SCALE,"г"),Nutrients(SCALE,0,0,0),photoId=h)
        val b=a.copy(id="b-$suffix",name="Other $suffix")
        val c=a.copy(id="c-$suffix",name="Third $suffix")
        listOf(a,b,c).forEach(store::saveProduct)
        store.confirm(store.diary.open(day).copy(items=listOf(Item(a))))
        rule.runOnIdle { ctx.setContent { App(store,Files(ctx.contentResolver,store),themes,SystemThemePreference(ctx),0) } }
        rule.onNodeWithContentDescription(ctx.getString(R.string.add)).performClick()
        rule.onNodeWithText(a.name).performScrollTo().performClick()
        val remove=ctx.getString(R.string.delete_saved_food)
        rule.onNodeWithText(remove).performScrollTo().performClick()
        val msg=ctx.getString(R.string.delete_photo_shared,listOf(b.name,c.name).sorted().joinToString(", "))
        rule.onNodeWithText(msg,substring=true).assertExists()
        rule.onNodeWithText(ctx.getString(R.string.cancel)).performClick()
        assertTrue(store.snapshot().products.single { it.id==a.id }.saved)
        rule.onNodeWithText(remove).performScrollTo().performClick()
        rule.onNodeWithText(ctx.getString(R.string.delete)).performClick()
        rule.waitUntil(5000) { !store.snapshot().products.single { it.id==a.id }.saved }
        rule.onNodeWithText(a.name).assertDoesNotExist()
        val snapshot=store.snapshot()
        assertTrue(snapshot.products.single { it.id==b.id }.saved)
        assertTrue(snapshot.products.single { it.id==c.id }.saved)
        assertEquals(h,snapshot.entries.single { it.item.snapshot.id==a.id }.item.snapshot.photoId)
        assertArrayEquals(bytes,store.image(h))
        val backup=File.createTempFile("saved-food-", ".zip",ctx.cacheDir)
        try {
            store.export(backup)
            val archived=Transfer.read(backup).data
            archived.checkData()
            assertEquals(snapshot.entries,archived.entries)
            assertFalse(archived.products.single { it.id==a.id }.saved)
        } finally { backup.delete() }
        } finally { rule.runOnIdle { ctx.setContent {} }; db.close() }
    }
}
