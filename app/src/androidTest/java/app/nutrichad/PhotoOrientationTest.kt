package app.nutrichad

import android.graphics.*
import android.media.ExifInterface
import android.net.Uri
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class PhotoOrientationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun previewAndReopenedDiaryHaveTheSameCorners() {
        // Four brightness levels, row-major. The source also forces downsampling.
        val source = Bitmap.createBitmap(800, 400, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(source)
        for (i in 0..3) {
            val x = i % 2 * 400f
            val y = i / 2 * 200f
            val level = i * 80
            canvas.drawRect(x, y, x + 400, y + 200, Paint().apply { color = Color.rgb(level, level, level) })
        }
        val corners = listOf("0123", "0123", "1032", "3210", "2301", "0213", "2031", "3120", "1302")
        for ((tag, expected) in corners.withIndex()) {
            val name = UUID.randomUUID().toString()
            fun open() = Room.databaseBuilder(context, Local::class.java, name).build()
            var db = open()
            val file = File.createTempFile("orientation", ".jpg", context.cacheDir)
            try {
                file.outputStream().use { assertTrue(source.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
                if (tag != 0) ExifInterface(file.path).apply {
                    setAttribute(ExifInterface.TAG_ORIENTATION, tag.toString())
                    saveAttributes()
                }
                val store = Store(db, context.cacheDir)
                val id = Files(context.contentResolver, store).photo(Uri.fromFile(file))
                fun verify(bytes: ByteArray, sample: Int) {
                    val options = BitmapFactory.Options().apply { inSampleSize = sample }
                    val b = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
                    assertEquals(tag >= 5, b.height > b.width)
                    for (i in 0..3) {
                        val pixel = b.getPixel((1 + i % 2 * 2) * b.width / 4, (1 + i / 2 * 2) * b.height / 4)
                        assertEquals("EXIF $tag corner $i", expected[i].digitToInt() * 80.0, Color.red(pixel).toDouble(), 8.0)
                    }
                }
                verify(requireNotNull(store.image(id)), 1)
                val p = Product(name, "Photo", Portion(100*SCALE, "г"), Nutrients(SCALE,null,null,null), id)
                val diary = Diary()
                val draft = diary.open(diary.today()).copy(items=listOf(Item(p)), changes=listOf(p))
                store.confirm(draft)
                store.temp(id).delete()
                db.close()
                db = open()
                val reopened = Store(db, context.cacheDir)
                val saved = reopened.load(draft.day).rows.single().second.item.snapshot
                assertEquals(id, saved.photoId)
                val bytes = requireNotNull(reopened.image(id))
                verify(bytes, 1)
                verify(bytes, 4)
            } finally {
                db.close()
                context.deleteDatabase(name)
                file.delete()
            }
        }
    }
}
