package app.nutrichad

import android.content.Context
import androidx.room.*
import java.io.File
import kotlinx.serialization.*
import kotlinx.serialization.json.Json

@Entity data class Media(@PrimaryKey val id: String, val bytes: ByteArray)
@Entity(foreignKeys = [ForeignKey(Media::class,["id"],["photo"])],
    indices = [Index("photo"), Index("search")])
data class Card(@PrimaryKey val id: String, val search: String, val photo: String?, val body: String)
@Entity(indices = [Index("day","ms","id")])
data class GroupRow(@PrimaryKey val id: String, val day: String, val ms: Long, val body: String)
@Entity(foreignKeys = [
    ForeignKey(GroupRow::class,["id"],["batch"],onDelete = ForeignKey.CASCADE),
    ForeignKey(Card::class,["id"],["product"]),
    ForeignKey(Media::class,["id"],["photo"])],
    indices = [Index("batch","position",unique = true), Index("product"), Index("photo")])
data class Line(@PrimaryKey val id: String, val batch: String, val position: Int, val product: String,
                val photo: String?, val body: String)
@Entity data class Preference(@PrimaryKey val id: Int, val body: String)
data class Row(val time: String, val body: String)
data class PhotoInfo(val id: String, val size: Int)
@Dao interface Queries {
    @Insert fun media(row: Media)
    @Upsert fun card(row: Card)
    @Insert fun group(row: GroupRow)
    @Insert fun line(row: Line)
    @Upsert fun pref(row: Preference)
    @Query("SELECT body FROM Preference WHERE id=1") fun settings(): String?
    @Query("SELECT bytes FROM Media WHERE id=:id") fun image(id: String): ByteArray?
    @Query("SELECT id, length(bytes) AS size FROM Media") fun photos(): List<PhotoInfo>
    @Query("SELECT body FROM Card ORDER BY search") fun cards(): List<String>
    @Query("SELECT body FROM GroupRow ORDER BY ms,id") fun batches(): List<String>
    @Query("SELECT l.body FROM Line l JOIN GroupRow g ON l.batch=g.id ORDER BY g.ms,g.id,l.position") fun entries(): List<String>
    @Query("SELECT DISTINCT day FROM GroupRow") fun days(): List<String>
    @Query("""SELECT g.body AS time,l.body AS body FROM GroupRow g JOIN Line l ON l.batch=g.id
        WHERE g.day=:day ORDER BY g.ms DESC,g.id,l.position""") fun day(day: String): List<Row>
    @Query("DELETE FROM GroupRow WHERE id=:id") fun undo(id: String): Int
    @Query("SELECT EXISTS(SELECT 1 FROM Card) OR EXISTS(SELECT 1 FROM Media) OR EXISTS(SELECT 1 FROM GroupRow)")
    fun occupied(): Boolean
}
@Database(entities = [Media::class,Card::class,GroupRow::class,Line::class,Preference::class],
    version = 1, exportSchema = true)
abstract class Local : RoomDatabase() { abstract fun queries(): Queries }
data class ViewData(val products: List<Product> = emptyList(), val rows: List<Pair<Batch,Entry>> = emptyList(),
    val days: List<String> = emptyList(), val settings: Settings = Settings())
class Store(private val db: Local, val cache: File, val diary: Diary = Diary()) {
    private val q = db.queries()
    private fun settings() = q.settings()?.let { Json.decodeFromString<Settings>(it) } ?: Settings()
    private fun products() = q.cards().map { Json.decodeFromString<Product>(it) }
    @Synchronized fun history() = q.entries().map { Json.decodeFromString<Entry>(it) }.asReversed()
    @Synchronized fun load(day: String) = ViewData(products(),q.day(day).map {
        Json.decodeFromString<Batch>(it.time) to Json.decodeFromString<Entry>(it.body)
    },q.days(),settings())
    fun temp(id: String): File {
        require(id.matches(Regex("[0-9a-f]{64}")))
        return File(cache,"preview-$id")
    }
    fun image(id: String) = q.image(id) ?: temp(id).takeIf { it.exists() }?.readBytes()
    private fun put(p: Product) = q.card(Card(p.id,p.name.key(),p.photoId,Json.encodeToString(p)))
    private fun put(b: Batch) = q.group(GroupRow(b.id,b.diaryDay,b.eatenAtMs,Json.encodeToString(b)))
    private fun put(e: Entry) = q.line(Line(e.id,e.batchId,e.position,e.item.snapshot.id,
        e.item.snapshot.photoId,Json.encodeToString(e)))
    @Synchronized fun confirm(d: Draft) {
        val (batch,lines) = diary.confirm(d)
        db.runInTransaction {
            val catalog = products().associateBy { it.id }.toMutableMap()
            val last = d.items.associateBy { it.snapshot.id }
            d.changes.filter { it.id in last }.forEach { catalog[it.id] = it }
            val cards = last.map { (id,item) -> catalog.getValue(id).copy(last = item.portion) }
            (cards + d.items.map { it.snapshot }).mapNotNull { it.photoId }.distinct().forEach { id ->
                if (q.image(id) == null) {
                    val bytes = temp(id).readBytes()
                    require(bytes.digest() == id)
                    q.media(Media(id,bytes))
                }
            }
            cards.forEach { put(it) }
            put(batch)
            lines.forEach { put(it) }
        }
    }
    @Synchronized fun undo(id: String) { check(q.undo(id) == 1) }
    @Synchronized fun apply(s: Settings) = q.pref(Preference(1,Json.encodeToString(s)))
    @Synchronized fun displayMode(percent: Boolean) = settings().copy(showPercent = percent).also { apply(it) }
    @Synchronized fun mergeActivities(rows: List<Workout>) = apply(settings().merge(rows))
    @Synchronized fun allowance(id: String,extra: Int) {
        val s = settings()
        apply(s.copy(workouts = s.workouts.map { if (it.id == id) it.copy(extra = extra,confirmed = true) else it }))
    }
    @Synchronized fun export(file: File) {
        val a = Archive(1,SCALE,products(),q.batches().map { Json.decodeFromString<Batch>(it) },
            q.entries().map { Json.decodeFromString<Entry>(it) }, q.photos().map { Photo(it.id,it.size) },settings())
        Transfer.write(file,a) { requireNotNull(q.image(it)) }
    }
    @Synchronized fun restore(file: File, validate: (String) -> Unit, commit: () -> Unit): Int {
        require(!q.occupied() && settings().workouts.isEmpty()) { "occupied" }
        var missing = 0
        db.runInTransaction {
            val result = Transfer.read(file) { id,bytes -> q.media(Media(id,bytes)) }
            val a = result.data
            a.settings.themes.forEach(validate)
            val old = settings()
            apply(a.settings.copy(themes = (old.themes+a.settings.themes).distinct(),active = old.active))
            a.products.forEach { put(it) }
            a.batches.forEach { put(it) }
            a.entries.forEach { put(it) }
            missing = result.missing
            commit()
        }
        return missing
    }
}
class NutriApp : android.app.Application() {
    override fun onCreate() {
        super.onCreate()
        // Only discard abandoned previews after the Saved State recovery window.
        Thread {
            val cutoff = System.currentTimeMillis() - 86400000
            cacheDir.listFiles()?.filter { file ->
                file.name.matches(Regex("preview-[0-9a-f]{64}|(restore|out)[0-9]+[.]zip")) &&
                    file.lastModified() < cutoff
            }?.forEach { it.delete() }
        }.start()
    }
    val providers by lazy { Providers(this) }
    val store by lazy { Store(Room.databaseBuilder(this,Local::class.java,"diary.db").build(),cacheDir) }
}
