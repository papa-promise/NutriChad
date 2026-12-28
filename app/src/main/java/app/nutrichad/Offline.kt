package app.nutrichad

import java.math.RoundingMode.HALF_UP
import java.time.*
import kotlinx.serialization.json.*

typealias DiaryRow = Pair<Batch, Entry>
fun DiaryRow.time() = OffsetDateTime.parse(second.editedIso ?: first.iso)
// Only reinterpret the next morning's automatic breakfast slot when it belongs
// to the previous diary. Older backfills and manual meal assignments stay as before.
private fun DiaryRow.nextMorning(s:Settings):Boolean {
    val eaten=time()
    return eaten.toLocalDate()==LocalDate.parse(first.diaryDay).plusDays(1) &&
        eaten.toLocalTime().toSecondOfDay()/60 < s.starts[1]
}
internal fun List<DiaryRow>.inDiaryOrder(s:Settings):List<DiaryRow> {
    val (late,normal)=partition { it.nextMorning(s) }
    return normal.sortedWith(addedOrder)+late.sortedWith(compareBy<DiaryRow> { it.time().toInstant() }.then(addedOrder))
}
internal fun List<DiaryRow>.lastMealClock(day:String):String? =
    asSequence().filter { it.first.diaryDay==day }.maxByOrNull { it.time().toInstant() }
        ?.time()?.toLocalTime()?.toString()?.take(5)

fun DiaryRow.group(s: Settings): Int = when (s.grouping) {
    1 -> if(nextMorning(s)) s.starts.lastIndex else s.starts.indexOfLast { it <= time().toLocalTime().toSecondOfDay()/60 }.coerceAtLeast(0)
    2 -> second.item.meal ?: 4
    else -> 0
}
fun parseFoodEditorMinute(value: String): Int? {
    if (value.length in 1..2 && value.all { it in '0'..'9' }) {
        return value.toInt().takeIf { it in 0..23 }?.times(60)
    }
    return parseMinute(value)
}

fun parseMinute(value: String): Int? = runCatching { LocalTime.parse(value).toSecondOfDay()/60 }.getOrNull()
fun minuteText(minutes: Int) = LocalTime.ofSecondOfDay(minutes*60L).toString()

fun Nutrients.scaled(old: Long,new: Long): Nutrients {
    require(old > 0 && new > 0)
    fun scale(v: Long) = (v.toBigDecimal()*new.toBigDecimal()).divide(old.toBigDecimal(),0,HALF_UP)
        .longValueExact().also { require(it in 0 until SCALE*100000000) }
    return Nutrients(kcal?.let(::scale),protein?.let(::scale),fat?.let(::scale),carbs?.let(::scale),
        extras.mapValues { scale(it.value) })
}
private val keys = "qwertyuiop[]asdfghjkl;'zxcvbnm,."
private val rus = "йцукенгшщзхъфывапролджэячсмитьбю"
private val translit = "a b v g d e zh z i i k l m n o p r s t u f h ts ch sh sch _ y _ e yu ya".split(" ")
private fun String.latin() = lowercase().replace('й','y').key().map { ch ->
    translit.getOrNull("абвгдежзийклмнопрстуфхцчшщъыьэюя".indexOf(ch)) ?: ch.toString()
}.joinToString("").replace("_","")
private fun String.swap() = lowercase().map { keys.getOrNull(rus.indexOf(it)) ?: rus.getOrNull(keys.indexOf(it)) ?: it }.joinToString("")
private fun terms(text: String) = text.split(Regex("""\s+""")).map { token ->
    listOf(token.latin(),token.swap().latin()).filter { it.isNotBlank() }.distinct()
}
private fun matchesTerms(text: String, words: List<List<String>>) = words.all { options -> options.any { it in text } }
fun Product.matches(query: String): Boolean {
    val q=query.trim()
    return when {
        q.isEmpty() -> true
        q.all(Char::isDigit) -> q in codes
        else -> matchesTerms(name.latin(),terms(q))
    }
}
class SearchCatalog(val catalog:List<Product>,val changes:List<Product>) {
    private val ordered=(if(changes.isEmpty()) catalog else (catalog+changes).associateBy { it.id }.values)
        .filterNot { it.compressed || !it.saved }.sortedByDescending { it.pinned }
    val rows=ordered.map { "" to Item(it) }
    val index by lazy { ProductIndex(ordered) }
}

class ProductIndex(private val products: List<Product>) {
    private val names=products.map { it.name.latin() }
    private val codes=products.flatMapIndexed { i,p -> p.codes.map { it to i } }.groupBy({it.first},{it.second})
    fun find(query:String):List<Int> {
        val q=query.trim()
        if(q.isEmpty()) return products.indices.toList()
        if(q.all(Char::isDigit)) return codes[q].orEmpty()
        val words=terms(q)
        return names.indices.filter { matchesTerms(names[it],words) }
    }
}

fun Archive.normalized(): Archive {
    val grouped = entries.groupBy { it.batchId }
    val lines = grouped.values.flatMap { rows -> rows.sortedBy { it.position }.mapIndexed { i,e -> e.copy(position=i) } }
    val used = lines.map { it.item.snapshot.id }.toSet()
    val cards = products.filter { !it.compressed || it.id in used }
    val images = (cards.mapNotNull { it.photoId } + lines.mapNotNull { it.item.snapshot.photoId }).toSet()
    return copy(products=cards,entries=lines,batches=batches.filter { it.id in grouped },photos=photos.filter { it.id in images })
}
// A logged entry holds a historical snapshot but still needs a catalog row for
// its foreign key. Never reuse Archive.discard("products") here: that tombstone
// would also discard diary entries when importing older archives.
internal data class SavedFoodDeletion(val id:String,val name:String,val photo:String?,
    val otherNames:List<String>,val keepPhoto:Boolean,val revision:Long)
internal fun Archive.savedFoodDeletion(id:String):SavedFoodDeletion {
    val food=products.single { it.id==id && it.saved && !it.compressed }
    val photo=food.photoId
    val others=products.filter { photo!=null && it.id!=id && it.photoId==photo }
    val inDiary=photo!=null && entries.any { it.item.snapshot.photoId==photo }
    return SavedFoodDeletion(id,food.name,photo,others.filter { it.saved && !it.compressed }.map { it.name }.sorted(),
        others.isNotEmpty() || inDiary,food.revision)
}
internal fun Archive.withoutSavedFood(expected:SavedFoodDeletion):Archive {
    check(savedFoodDeletion(expected.id)==expected) { "saved_food_changed" }
    val referenced=entries.any { it.item.snapshot.id==expected.id }
    val next=products.mapNotNull { p -> when {
        p.id!=expected.id -> p
        referenced -> p.copy(saved=false,pinned=false,photoId=null,revision=p.revision+1)
        else -> null
    } }
    return copy(products=next,photos=photos.filterNot { it.id==expected.photo && !expected.keepPhoto },
        settings=settings.copy(removed=settings.removed+"unsaved/${expected.id}"))
}
fun Archive.removeMedia(ids: Set<String>): Archive {
    fun Product.clean() = if (photoId in ids) copy(photoId=null) else this
    return copy(products=products.map { it.clean() },entries=entries.map {
        it.copy(item=it.item.copy(snapshot=it.item.snapshot.clean()))
    },photos=photos.filterNot { it.id in ids })
}
fun Archive.days(): Map<String,List<Entry>> {
    val dates = batches.associate { it.id to it.diaryDay }
    return entries.groupBy { dates.getValue(it.batchId) }
}
fun Archive.discard(kind: String,ids: Set<String>): Archive {
    val drops = when (kind) {
        "days" -> days().filterKeys { it in ids }.values.flatten().map { it.id }.toSet()
        "entry" -> ids
        else -> emptySet()
    }
    val cards = if (kind == "products") ids else emptySet()
    require(entries.none { it.item.snapshot.id in cards })
    val changed = if (kind == "photos") removeMedia(ids) else this
    val marks = drops.map { "entry/$it" }+cards.map { "product/$it" }+
        (if (kind == "photos") ids.map { "photo/$it" } else emptyList())
    return changed.copy(products=changed.products.filterNot { it.id in cards },entries=changed.entries.filterNot { it.id in drops },
        settings=settings.copy(removed=settings.removed+marks)).normalized()
}
fun Archive.compact(range: Set<String>,diary: Diary,label: String): Archive {
    val selected = days().filterKeys { it in range }
    require(selected.isNotEmpty())
    val ids = batches.filter { it.diaryDay in range }.map { it.id }.toSet()
    val outside = entries.filterNot { it.batchId in ids }
    val keep = outside.mapNotNull { it.item.snapshot.photoId }.toSet()
    val remove = selected.values.flatten().mapNotNull { it.item.snapshot.photoId }.toSet()-keep
    val clean = removeMedia(remove)
    val products = clean.products.toMutableList()
    val batches = clean.batches.filterNot { it.diaryDay in range }.toMutableList()
    val rows = outside.toMutableList()
    for ((date,lines) in selected) {
        val partial = mutableSetOf<Int>()
        val sums = buildMap {
            for (i in 0..18) {
                val known = lines.mapNotNull { it.item.value(i) }
                if (known.isEmpty()) continue
                if (known.size != lines.size || lines.any { i in it.item.snapshot.partial }) partial.add(i)
                put(i,known.sumOf { it }.stripTrailingZeros().toPlainString())
            }
        }
        val product = Product(diary.id(),label,Portion(SCALE,"порц."),Nutrients(null,null,null,null),
            compressed=true,exact=sums,partial=partial)
        val (batch,items) = diary.confirm(diary.open(LocalDate.parse(date)).copy(items=listOf(Item(product))))
        products.add(product)
        batches.add(batch)
        rows.addAll(items)
    }
    return clean.copy(products=products,batches=batches,entries=rows).normalized()
}
fun Archive.combine(incoming: Archive): Archive {
    val removed = settings.removed+incoming.settings.removed
    val cards = (products+incoming.products).associateBy { it.id }.values.filterNot { "product/${it.id}" in removed }
    val rows = (entries+incoming.entries).associateBy { it.id }.values.filterNot {
        "entry/${it.id}" in removed || "product/${it.item.snapshot.id}" in removed
    }
    val combined = incoming.settings.copy(themes=(settings.themes+incoming.settings.themes).distinct(),active=settings.active,
        workouts=(settings.workouts+incoming.settings.workouts).associateBy { it.id }.values.filterNot {
            "workout/${it.id}" in removed
        },removed=removed)
    // An old archive may still mark the deleted library card as saved. Preserve
    // any imported diary line, but do not silently restore it to My Foods.
    val used=rows.mapTo(mutableSetOf()) { it.item.snapshot.id }
    val library=cards.mapNotNull { card ->
        if ("unsaved/${card.id}" !in removed) card else if(card.id in used)
            card.copy(saved=false,pinned=false,photoId=null) else null
    }
    return copy(products=library,batches=(batches+incoming.batches).associateBy { it.id }.values.toList(),
        entries=rows,photos=(photos+incoming.photos).distinctBy { it.id },settings=combined)
        .removeMedia(removed.filter { it.startsWith("photo/") }.map { it.substringAfter('/') }.toSet()).normalized()
}

val addedOrder=compareBy<DiaryRow>({ it.first.createdAtMs },
    { it.second.originalBatch ?: it.first.id }, { it.second.originalPosition ?: it.second.position }, { it.second.id })

fun moveEntry(source:Batch,line:Entry,day:String,id:String,now:Long):DiaryRow {
    val at=LocalDate.parse(day).atTime((source to line).time().toLocalTime()).atZone(ZoneId.of(source.zone))
    val target=source.copy(id=id,diaryDay=day,updatedAtMs=now,iso=at.toOffsetDateTime().toString(),
        offsetSeconds=at.offset.totalSeconds,eatenAtMs=at.toInstant().toEpochMilli())
    val moved=line.copy(batchId=id,position=0,editedIso=null,
        originalBatch=line.originalBatch ?: source.id,originalPosition=line.originalPosition ?: line.position)
    return target to moved
}

fun DiaryRow.consumedAtMs():Long {
    val time=time()
    val date=LocalDate.parse(first.diaryDay)
    val instant=if(date==time.toLocalDate()) time.toInstant()
        else date.atTime(time.toLocalTime()).atZone(ZoneId.of(first.zone)).toInstant()
    return instant.toEpochMilli()
}
