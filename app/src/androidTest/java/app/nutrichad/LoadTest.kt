package app.nutrichad

import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.*
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class LoadTest {
    @Test fun fiveYears() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("load")=="true")
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val db=Room.inMemoryDatabaseBuilder(ctx,Local::class.java).build()
        val q=db.queries()
        val diary=Diary()
        val start=LocalDate.of(2022,1,1)
        val bmp=Bitmap.createBitmap(12,12,Bitmap.Config.ARGB_8888)
        fun timed(block:()->Unit):Long {
            val t=System.nanoTime()
            block()
            return (System.nanoTime()-t)/1000
        }
        fun report(name:String,block:(Int)->Unit) {
            val times=List(40) { i -> timed { block(i) } }.sorted()
            android.util.Log.i("NutriBenchmark","$name p95_us=${times[37]}")
        }
        try {
            for (unique in listOf(false,true)) {
                val store=Store(db,ctx.cacheDir,diary)
                db.runInTransaction {
                    q.clearGroups(); q.clearCards(); q.trimPhotos()
                    val cards=List(if(unique) 21912 else 120) { i ->
                        val photo=if (i%3!=0) null else {
                            bmp.eraseColor(android.graphics.Color.rgb(i%256,i/256,30))
                            val bytes=ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG,90,it) }.toByteArray()+i.toString().toByteArray()
                            val id=bytes.digest()
                            q.media(Media(id,bytes))
                            id
                        }
                        val p=Product("p$i","Овсянка $i",Portion(100*SCALE,"г"),Nutrients(200*SCALE,null,null,null),photo)
                        q.card(Card(p.id,p.name.key(),photo,Json.encodeToString(p)))
                        p
                    }
                    fun insert(day:Int,count:Int) {
                        val d=store.diary.open(start.plusDays(day.toLong()))
                        val (b,lines)=store.diary.confirm(d.copy(items=List(count){ Item(cards[(day*12+it)%cards.size]) }))
                        q.group(GroupRow(b.id,b.diaryDay,b.eatenAtMs,Json.encodeToString(b)))
                        lines.forEach { q.line(Line(it.id,b.id,it.position,it.item.snapshot.id,it.item.snapshot.photoId,Json.encodeToString(it))) }
                    }
                    repeat(1826) { insert(it,12) }
                }
                check(q.entries().size==21912 && q.photos().size==if(unique) 7304 else 40)
                val products=store.load(start.toString()).products
                report("day unique=$unique") { check(store.load(start.plusDays(it.toLong()).toString()).rows.size==12) }
                val index=ProductIndex(products)
                report("search unique=$unique") { check(index.find("овсянка $it").isNotEmpty()) }
                for (n in listOf(0,12,50,500,1500,3000)) {
                    val date=start.minusDays(n+1L)
                    if(n>0) store.confirm(store.diary.open(date).copy(items=List(n) { Item(products.first()) }))
                    val elapsed=timed { check(store.load(date.toString()).rows.size==n) }
                    android.util.Log.i("NutriBenchmark","unique=$unique rows=$n load_us=$elapsed")
                }
            }
        } finally { bmp.recycle(); db.close() }
    }
}
