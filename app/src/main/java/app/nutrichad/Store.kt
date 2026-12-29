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
    @Query("DELETE FROM GroupRow") fun clearGroups()
    @Query("DELETE FROM Card") fun clearCards()
    @Query("DELETE FROM Media WHERE NOT EXISTS (SELECT 1 FROM Line WHERE photo=Media.id) AND NOT EXISTS (SELECT 1 FROM Card WHERE photo=Media.id)") fun trimPhotos()
    @Query("SELECT g.body AS time,l.body AS body FROM Line l JOIN GroupRow g ON l.batch=g.id WHERE l.product=:id")
    fun latest(id:String):List<Row>
    @Query("SELECT body FROM Line WHERE id=:id") fun lineById(id: String): String?
    @Query("SELECT body FROM GroupRow WHERE id=:id") fun batchById(id: String): String?
    @Query("UPDATE Line SET body=:body WHERE id=:id") fun updateLine(id: String,body: String): Int
    @Query("SELECT body FROM Preference WHERE id=3") fun revisions(): String?
    @Query("SELECT body FROM Preference WHERE id=4") fun nutritionEdits(): String?
    @Query("SELECT body FROM Preference WHERE id=2") fun logs(): String?
    @Query("SELECT body FROM Preference WHERE id=1") fun settings(): String?
    @Query("SELECT bytes FROM Media WHERE id=:id") fun image(id: String): ByteArray?
    @Query("SELECT id, length(bytes) AS size FROM Media") fun photos(): List<PhotoInfo>
    @Query("SELECT c.body FROM Card c LEFT JOIN Line l ON c.id=l.product LEFT JOIN GroupRow g ON g.id=l.batch GROUP BY c.id ORDER BY MAX(g.ms) DESC,c.search,c.id") fun cards(): List<String>
    @Query("SELECT c.id FROM Card c LEFT JOIN Line l ON c.id=l.product LEFT JOIN GroupRow g ON g.id=l.batch GROUP BY c.id ORDER BY MAX(g.ms) DESC,c.search,c.id") fun cardOrder(): List<String>
    @Query("SELECT body FROM GroupRow ORDER BY ms,id") fun batches(): List<String>
    @Query("SELECT l.body FROM Line l JOIN GroupRow g ON l.batch=g.id ORDER BY g.ms,g.id,l.position") fun entries(): List<String>
    @Query("""SELECT g.body AS time,l.body AS body FROM GroupRow g JOIN Line l ON l.batch=g.id
        WHERE g.day BETWEEN :start AND :end""") fun historyRows(start:String,end:String):List<Row>
    @Query("SELECT DISTINCT day FROM GroupRow") fun days(): List<String>
    @Query("""SELECT g.body AS time,l.body AS body FROM GroupRow g JOIN Line l ON l.batch=g.id
        WHERE g.day=:day ORDER BY g.ms DESC,g.id,l.position""") fun day(day: String): List<Row>
    @Query("""SELECT g.day AS time,l.body AS body FROM GroupRow g JOIN Line l ON l.batch=g.id
        WHERE g.day BETWEEN :start AND :end ORDER BY g.day DESC""") fun range(start:String,end:String):List<Row>
    @Query("""SELECT g.body,l.body FROM GroupRow g JOIN Line l ON l.batch=g.id
        WHERE g.day BETWEEN :start AND :end ORDER BY g.day,g.ms,g.id,l.position""")
    fun aiRange(start:String,end:String):android.database.Cursor
    @Query("SELECT id FROM Line WHERE batch=:id") fun members(id: String): List<String>
    @Query("DELETE FROM GroupRow WHERE id=:id") fun undo(id: String): Int
    @Query("SELECT EXISTS(SELECT 1 FROM Card) OR EXISTS(SELECT 1 FROM Media) OR EXISTS(SELECT 1 FROM GroupRow)")
    fun occupied(): Boolean
}
@Database(entities = [Media::class,Card::class,GroupRow::class,Line::class,Preference::class],
    version = 1, exportSchema = true)
abstract class Local : RoomDatabase() { abstract fun queries(): Queries }
data class ViewData(val products: List<Product> = emptyList(), val rows: List<Pair<Batch,Entry>> = emptyList(),
    val days: List<String> = emptyList(), val settings: Settings = Settings(), val revision:String = "initial")
@Serializable data class Event(val ms: Long,val action: String,val duration: Long=0,val error: String?=null,val id: String="")
data class Plan(val file: File,val fingerprint:String,val before: Archive,val added: Int,val overlaps: Int,val products: Int,
    val missing: Int,val blocked: Int,val deleted: Int)
class Store(private val db: Local, val cache: File, val diary: Diary = Diary(), private val autoNutritionAccount:()->String? = { null },
            private val nutritionEdited:(()->Unit)? = null, private val changed:()->Unit = {}) {
    private val q = db.queries()
    // Local only. Update in the same Room transaction as the affected lines.
    private fun revisions() = q.revisions()?.let { Json.decodeFromString<Map<String,String>>(it) }.orEmpty()
    @Synchronized fun revision(day:String) = revisions()[day] ?: "initial"
    private fun touch(days:Set<String>) {
        if (days.isEmpty()) return
        val next = revisions() + days.associateWith { java.util.UUID.randomUUID().toString() }
        q.pref(Preference(3,Json.encodeToString(next)))
    }
    private fun settings() = q.settings()?.let { Json.decodeFromString<Settings>(it) } ?: Settings()
    private var catalogCache: List<Product>? = null
    private fun products():List<Product> = catalogCache ?: q.cards().map { Json.decodeFromString<Product>(it) }
        .also { if (!db.inTransaction()) catalogCache=it }
    private val lookupLock=Any()
    private var lookup:SearchCatalog?=null
    fun searchCatalog(catalog:List<Product>,changes:List<Product>):SearchCatalog = synchronized(lookupLock) {
        lookup?.takeIf { it.catalog === catalog && it.changes == changes }
            ?: SearchCatalog(catalog,changes).also { lookup=it }
    }
    @Synchronized fun latest(id:String):Portion? =
        q.latest(id).map { Json.decodeFromString<Batch>(it.time) to Json.decodeFromString<Entry>(it.body) }
            .maxWithOrNull(addedOrder)?.second?.item?.portion

    fun doses():List<Dose> = diaryDoses().map { it.dose }

    @Synchronized internal fun diaryDoses():List<DiaryDose> {
        val batches=q.batches().map { Json.decodeFromString<Batch>(it) }.associateBy { it.id }
        return q.entries().mapNotNull { body ->
            val entry=Json.decodeFromString<Entry>(body)
            val batch = batches.getValue(entry.batchId)
            (batch to entry).caffeineDose()?.let { DiaryDose(batch.diaryDay, it) }
        }
    }

    @Synchronized fun recentFoods(today:java.time.LocalDate=diary.today()):List<Item> {
        val batches=mutableMapOf<String,Batch>()
        val rows=q.historyRows(today.minusMonths(2).toString(),today.toString()).map { row ->
            batches.getOrPut(row.time) { Json.decodeFromString<Batch>(row.time) } to Json.decodeFromString<Entry>(row.body)
        }
        return latestFoods(rows).map { it.second.item }
    }
    @Synchronized fun history(): List<Pair<String,Item>> {
        val dates=q.batches().map { Json.decodeFromString<Batch>(it) }.associate { it.id to it.diaryDay }
        return q.entries().asReversed().map {
            val entry=Json.decodeFromString<Entry>(it)
            dates.getValue(entry.batchId) to entry.item
        }.sortedByDescending { it.first }
    }
    @Synchronized fun range(start:String,end:String) = q.range(start,end).groupBy({it.time},{Json.decodeFromString<Entry>(it.body).item})
    private fun <T> readAiRange(range:AiDateRange,read:(Iterator<DiaryRow>)->T):T =
        db.runInTransaction(java.util.concurrent.Callable {
            q.aiRange(range.start.toString(),range.end.toString()).use { cursor ->
                val rows=object:Iterator<DiaryRow> {
                    private var hasRow=cursor.moveToNext()
                    private var batchBody:String?=null
                    private var batch:Batch?=null
                    override fun hasNext()=hasRow
                    override fun next():DiaryRow {
                        if(!hasRow) throw NoSuchElementException()
                        val body=cursor.getString(0)
                        if (batchBody!=body) {
                            batch=Json.decodeFromString<Batch>(body)
                            batchBody=body
                        }
                        val row=requireNotNull(batch) to Json.decodeFromString<Entry>(cursor.getString(1))
                        hasRow=cursor.moveToNext()
                        return row
                    }
                }
                read(rows)
            }
        })
    internal fun writeAiRange(range:AiDateRange,out:java.io.OutputStream,checkCancelled:()->Unit={}) {
        // Keep the original cursor and streaming format for Share and Save TXT.
        val writer=out.bufferedWriter(Charsets.UTF_8)
        readAiRange(range) { rows -> writeAiRangeReport(writer,range,rows,settings(),checkCancelled) }
        writer.flush()
    }
    internal fun prepareCompactAiCopy(range:AiDateRange,checkCancelled:()->Unit={}):CompactAiPayload =
        readAiRange(range) { rows -> encodeCompactAiCopy(range,rows,checkCancelled=checkCancelled) }
    @Synchronized fun totals(date:java.time.LocalDate) = dailyNutrition(q.day(date.toString()).map {
        Json.decodeFromString<Entry>(it.body).item
    })
    @Synchronized fun load(day: String): ViewData {
        val batches=mutableMapOf<String,Batch>()
        val rows=q.day(day).map { row ->
            batches.getOrPut(row.time) { Json.decodeFromString<Batch>(row.time) } to Json.decodeFromString<Entry>(row.body)
        }
        val sorted=rows.sortedWith(addedOrder)
        return ViewData(products(),sorted,q.days(),settings(),revision(day))
    }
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
        val started = System.nanoTime()
        val (batch,lines) = diary.confirm(d)
        val catalog = products().associateBy { it.id }.toMutableMap()
        var updated:List<Product>?=null
        val account=runCatching { autoNutritionAccount() }.getOrNull()
        var queued=false
        db.runInTransaction {
            val before=nutritionBefore(account,batch.diaryDay)
            val last = d.items.associateBy { it.snapshot.id }
            d.changes.filter { it.id in last }.forEach { catalog[it.id] = it }
            val cards = last.keys.map { catalog.getValue(it) }
            (cards + d.items.map { it.snapshot }).mapNotNull { it.photoId }.distinct().forEach { id ->
                if (q.image(id) == null) {
                    val bytes = temp(id).readBytes()
                    require(bytes.digest() == id)
                    q.media(Media(id,bytes))
                }
            }
            cards.forEach { put(it) }
            put(batch)
            touch(setOf(batch.diaryDay))
            lines.forEach { put(it) }
            cards.forEach { catalog[it.id]=it }
            updated=q.cardOrder().map { catalog.getValue(it) }
            queued=enqueueChangedNutrition(account,before)
            log("add",started)
        }
        catalogCache=updated
        notifyDiaryMutation(queued)
    }
    @Synchronized fun undo(id: String) {
        val started = System.nanoTime()
        val account=runCatching { autoNutritionAccount() }.getOrNull()
        var queued=false
        db.runInTransaction {
            val day=Json.decodeFromString<Batch>(requireNotNull(q.batchById(id))).diaryDay
            val before=nutritionBefore(account,day)
            val removed = q.members(id)
            touch(setOf(day))
            catalogCache=null
            check(q.undo(id) == 1)
            apply(settings().let { it.copy(removed = it.removed + removed.map { key -> "entry/$key" }) })
            queued=enqueueChangedNutrition(account,before)
            log("undo",started)
        }
        notifyDiaryMutation(queued)
    }
    @Synchronized fun apply(s: Settings) = q.pref(Preference(1,Json.encodeToString(s)))
    @Synchronized fun displayMode(percent: Boolean) = settings().copy(showPercent = percent).also { apply(it) }
    @Synchronized fun mergeActivities(rows: List<Workout>) = apply(settings().merge(rows))
    @Synchronized fun allowance(id: String,extra: Int) {
        val s = settings()
        apply(s.copy(workouts = s.workouts.map { if (it.id == id) it.copy(extra = extra,confirmed = true) else it }))
    }
    @Synchronized internal fun deletionPlan(id:String)=snapshot().savedFoodDeletion(id)
    @Synchronized internal fun deleteSavedFood(plan:SavedFoodDeletion,draft:Draft?=null) {
        val pending=plan.photo!=null && (draft?.items.orEmpty().any { it.snapshot.photoId==plan.photo } ||
            draft?.changes.orEmpty().any { it.photoId==plan.photo })
        if(pending && !plan.keepPhoto) {
            val id=requireNotNull(plan.photo)
            temp(id).writeBytes(requireNotNull(q.image(id)))
        }
        // Recheck all references inside the same transaction. Cancel never calls here.
        update("unsave") { it.withoutSavedFood(plan) }
        if(plan.photo!=null && !plan.keepPhoto && !pending) temp(plan.photo).delete()
    }
    @Synchronized fun saveProduct(p: Product) {
        val started = System.nanoTime()
        Item(p).validate()
        if(p.providerKey!=null && products().any { it.saved && it.id!=p.id && it.providerKey==p.providerKey }) return
        catalogCache=null
        db.runInTransaction {
            p.photoId?.let { id ->
                if (q.image(id) == null) {
                    val bytes = temp(id).readBytes()
                    require(bytes.digest() == id)
                    q.media(Media(id,bytes))
                }
            }
            put(p)
            val state=settings()
            if(p.saved && "unsaved/${p.id}" in state.removed)
                apply(state.copy(removed=state.removed-"unsaved/${p.id}"))
            q.trimPhotos()
            log("product",started)
        }
    }
    @Synchronized fun snapshot() = Archive(1,SCALE,products(),q.batches().map { Json.decodeFromString<Batch>(it) },
        q.entries().map { Json.decodeFromString<Entry>(it) }, q.photos().map { Photo(it.id,it.size) },settings())
    private fun replace(previous:Archive,a: Archive) {
        catalogCache=null
        synchronized(lookupLock) { lookup=null }
        a.checkData()
        fun Archive.byDay():Map<String,List<DiaryRow>> {
            val groups=batches.associateBy { it.id }
            return entries.map { groups.getValue(it.batchId) to it }.groupBy { it.first.diaryDay }
        }
        val old=previous.byDay()
        val new=a.byDay()
        touch((old.keys+new.keys).filterTo(mutableSetOf()) { old[it]!=new[it] })
        q.clearGroups()
        q.clearCards()
        a.products.forEach { put(it) }
        a.batches.forEach { put(it) }
        a.entries.forEach { put(it) }
        apply(a.settings)
        q.trimPhotos()
    }
    @Synchronized fun update(action: String,transform: (Archive) -> Archive) {
        val started = System.nanoTime()
        db.runInTransaction {
            val current = snapshot()
            val next = transform(current)
            if (next != current) replace(current,next)
            log(action,started)
        }
        changed()
    }
    @Synchronized fun changeSettings(transform: (Settings) -> Settings) {
        db.runInTransaction { apply(transform(settings())) }
    }
    @Synchronized fun deleteEntry(id:String) {
        val started=System.nanoTime()
        val account=runCatching { autoNutritionAccount() }.getOrNull()
        var queued=false
        db.runInTransaction {
            val current=snapshot()
            val entry=current.entries.firstOrNull { it.id==id }
            if(entry!=null) {
                val batch=current.batches.first { it.id==entry.batchId }
                val before=nutritionBefore(account,batch.diaryDay)
                replace(current,current.discard("entry",setOf(id)))
                queued=enqueueChangedNutrition(account,before)
            }
            log("delete",started)
        }
        notifyDiaryMutation(queued)
    }

    private fun nutritionBefore(account:String?,vararg days:String?):Map<String,kotlinx.serialization.json.JsonObject> =
        if(account==null) emptyMap() else days.filterNotNull().distinct()
            .filter { java.time.LocalDate.parse(it)<=diary.today() }
            .associateWith { totals(java.time.LocalDate.parse(it)).values }

    private fun enqueueChangedNutrition(account:String?,before:Map<String,kotlinx.serialization.json.JsonObject>):Boolean {
        if(account==null) return false
        val changedDays=before.keys.filter { before[it]!=totals(java.time.LocalDate.parse(it)).values }
        if(changedDays.isEmpty()) return false
        writeNutritionEdits(pendingNutritionEdits()+changedDays.associateWith { account })
        return true
    }

    private fun notifyDiaryMutation(queued:Boolean) {
        if(nutritionEdited==null) changed() else if(queued) nutritionEdited.invoke()
    }

    @Synchronized fun pendingNutritionEdits():Map<String,String> =
        q.nutritionEdits()?.let { Json.decodeFromString<Map<String,String>>(it) }.orEmpty()
    private fun writeNutritionEdits(pending:Map<String,String>) {
        q.pref(Preference(4,Json.encodeToString(pending)))
    }
    @Synchronized fun finishNutritionEdit(day:String,account:String,revision:String):Boolean {
        val pending=pendingNutritionEdits()
        if(pending[day]!=account || this.revision(day)!=revision) return false
        writeNutritionEdits(pending-day)
        return true
    }
    @Synchronized fun edit(entry: Entry,portion: Portion,minute: Int,meal: Int?,day:String?=null,caffeine:Long?=entry.item.caffeineMg) {
        val started = System.nanoTime()
        val today = diary.clock.millis()
        val account=runCatching { autoNutritionAccount() }.getOrNull()
        var queued=false
        db.runInTransaction {
            val old = q.lineById(entry.id)?.let { Json.decodeFromString<Entry>(it) }
            check(old == entry)
            val batch = Json.decodeFromString<Batch>(requireNotNull(q.batchById(entry.batchId)))
            val before=nutritionBefore(account,batch.diaryDay,day)
            val time = (batch to entry).time()
            val updated = if (time.toLocalTime().toSecondOfDay()/60 == minute) entry.editedIso
                else time.withHour(minute/60).withMinute(minute%60).withSecond(0).withNano(0).toString()
            val next = entry.copy(item=entry.item.copy(portion=portion,meal=meal,caffeineMg=caffeine),editedIso=updated,modifiedMs=today)
            next.item.validate()
            if(day!=null && day!=batch.diaryDay) {
                val (target,moved)=moveEntry(batch,next,day,diary.id(),today)
                // Reindex only the source batch. The archive requires contiguous positions.
                val siblings=q.members(batch.id).filterNot { it==entry.id }
                    .map { Json.decodeFromString<Entry>(requireNotNull(q.lineById(it))) }
                    .sortedBy { it.position }
                check(q.undo(batch.id)==1)
                if(siblings.isNotEmpty()) {
                    put(batch)
                    siblings.forEachIndexed { index,row ->
                        put(row.copy(position=index,originalPosition=row.originalPosition ?: row.position))
                    }
                }
                put(target)
                put(moved)
                catalogCache=null
                touch(setOf(batch.diaryDay,day))
            } else {
                check(q.updateLine(entry.id,Json.encodeToString(next)) == 1)
                touch(setOf(batch.diaryDay))
            }
            queued=enqueueChangedNutrition(account,before)
            log("edit",started)
        }
        notifyDiaryMutation(queued)
    }
    @Synchronized fun events(): List<Event> {
        val cutoff = diary.clock.millis()-settings().retention*86400000L
        val old = q.logs()?.let { Json.decodeFromString<List<Event>>(it) }.orEmpty()
        val recent = old.filter { it.ms >= cutoff }
        if (old.size != recent.size) q.pref(Preference(2,Json.encodeToString(recent)))
        return recent
    }
    @Synchronized fun clearLog() = q.pref(Preference(2,"[]"))
    @Synchronized fun log(action: String,started: Long,error: String?=null) {
        val rows = listOf(Event(diary.clock.millis(),action,(System.nanoTime()-started)/1000000,error,diary.id()))+events().take(499)
        q.pref(Preference(2,Json.encodeToString(rows)))
    }
    @Synchronized fun export(file: File) {
        val started = System.nanoTime()
        Transfer.write(file,snapshot()) { requireNotNull(q.image(it)) }
        log("export",started)
    }
    private fun fingerprint(file:File):String {
        val digest=java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val bytes=ByteArray(65536)
            while(true) {
                val n=input.read(bytes)
                if(n<0) break
                digest.update(bytes,0,n)
            }
        }
        return android.util.Base64.encodeToString(digest.digest(),android.util.Base64.NO_WRAP)
    }
    @Synchronized fun inspect(file: File,validate: (String) -> Unit): Plan {
        val before = snapshot()
        val hash=fingerprint(file)
        val result = Transfer.read(file,before.photos)
        val a = result.data
        a.settings.themes.forEach(validate)
        val ids = before.entries.map { it.id }.toSet()
        val cards = before.products.map { it.id }.toSet()
        val merged = before.combine(a)
        merged.checkData()
        val kept = merged.entries.map { it.id }.toSet()
        return Plan(file,hash,before,a.entries.count { it.id !in ids && it.id in kept },
            a.entries.count { it.id in ids && it.id in kept },a.products.count { it.id in cards },
            result.missing,a.entries.count { it.id !in kept },ids.count { it !in kept })
    }
    @Synchronized fun restore(file: File,validate: (String) -> Unit,commit: () -> Unit): Int {
        require(!q.occupied() && settings().workouts.isEmpty()) { "occupied" }
        return publish(inspect(file,validate),commit)
    }
    @Synchronized fun publish(plan: Plan,commit: () -> Unit): Int {
        val started = System.nanoTime()
        check(fingerprint(plan.file)==plan.fingerprint)
        var missing = 0
        db.runInTransaction {
            val before = snapshot()
            check(before == plan.before)
            val result = Transfer.read(plan.file,before.photos) { id,bytes ->
                if (q.image(id) == null) q.media(Media(id,bytes))
            }
            replace(before,before.combine(result.data))
            missing = result.missing
            log(if (missing == 0) "import" else "import_missing",started)
            commit()
        }
        changed()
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
    val store by lazy {
        Store(Room.databaseBuilder(this,Local::class.java,"diary.db").build(),cacheDir,
            autoNutritionAccount={ if(automaticNutrition) providers.nutritionAccount() else null },
            nutritionEdited={ scheduleEditedNutrition() }) { scheduleToday() }
    }
}
