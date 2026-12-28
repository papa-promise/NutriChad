package app.nutrichad

import java.math.BigDecimal
import java.math.RoundingMode.HALF_UP
import java.text.Normalizer
import java.time.*
import java.util.UUID
import kotlinx.serialization.Serializable

const val SCALE = 1_000_000L
fun number(s: String): Long {
    require(s.matches(Regex("""\d{1,8}([.,]\d{1,6})?""")))
    return s.replace(',', '.').toBigDecimal().movePointRight(6).longValueExact()
}
fun Long.raw() = BigDecimal.valueOf(this, 6).stripTrailingZeros().toPlainString()
fun BigDecimal.display() = setScale(1, HALF_UP).toPlainString().replace('.', ',')
fun String.key() = Normalizer.normalize(lowercase(), Normalizer.Form.NFD)
    .replace(Regex("\\p{M}+"), "").trim()

@Serializable data class Nutrients(val kcal: Long?, val protein: Long?, val fat: Long?, val carbs: Long?, val extras: Map<Int,Long> = emptyMap()) {
    fun values() = listOf(kcal, protein, fat, carbs)
    fun warning(): String? {
        val delta = (kcal ?: return null) - 4*(protein ?: return null) -
            9*(fat ?: return null) - 4*(carbs ?: return null)
        return kotlin.math.abs(delta).takeIf { it >= SCALE }?.raw()
    }
    fun calculate(): Nutrients? {
        val fields = values().toMutableList()
        if (fields.count { it == null } != 1) return null
        val i = fields.indexOf(null)
        val weights = listOf(-1,4,9,4)
        val result = -fields.indices.sumOf { (fields[it] ?: 0L)*weights[it] } / weights[i]
        if (result !in 0 until SCALE*100000000) return null
        fields[i] = result
        return Nutrients(fields[0], fields[1], fields[2], fields[3], extras)
    }
}
val units = listOf("г","мл","шт","порц.","уп.","ст. л. (15 мл)","kg","mg","oz","lb","l","cl","dl",
    "tsp","cup","glass","usCup","flOz","slice","scoop","bottle","can","bar","bowl","handful","drop",
    "impFlOz","usTsp","usTbsp","auTbsp","impCup")
@Serializable data class Portion(val amount: Long, val unit: String, val factor: Long = SCALE,
    // Optional fields keep older v1 portions readable. Links are base units per one selected unit.
    val links: Map<String,String> = emptyMap(), val inBase: String? = null)
@Serializable data class Product(val id: String, val name: String, val base: Portion,
    val nutrients: Nutrients, val photoId: String? = null, val revision: Long = 1,
    val last: Portion = base, val codes: List<String> = emptyList(),
    val pinned: Boolean = false, val compressed: Boolean = false,
    val exact: Map<Int,String> = emptyMap(), val partial: Set<Int> = emptySet(),
    val saved:Boolean=true, val providerKey:String?=null)
@Serializable data class Item(val snapshot: Product, val portion: Portion = snapshot.last, val meal: Int? = null,
    val caffeineMg:Long?=null) {
    fun value(index: Int): BigDecimal? {
        if(index==18 && caffeineMg!=null) return BigDecimal.valueOf(caffeineMg,6)
        val n = snapshot.nutrients
        val base = snapshot.exact[index]?.toBigDecimal()?.movePointRight(6)
            ?: (if (index < 4) n.values()[index] else n.extras[index])?.toBigDecimal() ?: return null
        return base.multiply(portion.baseQuantity())
            .divide(snapshot.base.amount.toBigDecimal(), 24, HALF_UP)
    }
    fun validate() {
        require(caffeineMg==null || caffeineMg in 0 until SCALE*100000000)
        val p = snapshot
        require(p.providerKey==null || p.providerKey.length in 1..100)
        require(p.id.isNotBlank() && p.id.length <= 100 && p.name.length <= 180 && p.revision > 0)
        require(p.nutrients.values().any { it != null } || p.nutrients.extras.isNotEmpty() ||
            p.compressed && p.exact.isNotEmpty())
        require(meal == null || meal in 0..3)
        require(p.codes.size <= 32 && p.codes.all { it.matches(Regex("[0-9]{1,32}")) })
        require(p.nutrients.extras.all { (i,v) -> i in 4..18 && v in 0 until SCALE*100000000 })
        require(p.partial.all { it in 0..18 } && (p.compressed || p.exact.isEmpty() && p.partial.isEmpty()))
        require(p.exact.all { (i,v) -> i in 0..18 && v.matches(Regex("""[0-9]{1,50}([.][0-9]{1,36})?""")) })
        require(p.nutrients.values().filterNotNull().all { it in 0 until SCALE*100000000 })
        require(p.base.factor == SCALE)
        listOf(p.base, p.last, portion).forEach {
            it.checkLinks()
            require(it.amount in 1 until SCALE*100000000 && it.factor in 1 until SCALE*100000000)
        }
    }
}
internal fun List<Item>.visibleWhole(index:Int):String {
    val amounts=mapNotNull { it.value(index) }
    return diaryWhole(amounts.takeIf { it.isNotEmpty() }?.sumOf { it })
}

fun List<Item>.total(index: Int): String {
    val known = mapNotNull { it.value(index) }
    if (known.isEmpty()) return "—"
    return known.sumOf { it }.display() + if (index!=18 && (known.size < size || any { index in it.snapshot.partial })) "*" else ""
}
@Serializable data class Draft(val id: String, val day: String, val items: List<Item> = emptyList(),
    val changes: List<Product> = emptyList(), val meal: Int? = null)
@Serializable data class Batch(val id: String, val diaryDay: String, val eatenAtMs: Long,
    val zone: String, val offsetSeconds: Int, val iso: String,
    val createdAtMs: Long = eatenAtMs, val updatedAtMs: Long = eatenAtMs)
@Serializable data class Entry(val id: String, val batchId: String, val position: Int, val item: Item, val editedIso: String? = null, val modifiedMs: Long? = null,
    val originalBatch:String?=null,val originalPosition:Int?=null)
class Diary(val clock: Clock = Clock.systemUTC(), val zone: () -> ZoneId = { ZoneId.systemDefault() },
            val id: () -> String = { UUID.randomUUID().toString() }) {
    fun today() = LocalDate.now(clock.withZone(zone()))
    fun open(day: LocalDate) = Draft(id(), day.toString())
    fun confirm(d: Draft): Pair<Batch,List<Entry>> {
        require(d.items.isNotEmpty())
        val ms = clock.millis()
        val at = Instant.ofEpochMilli(ms).atZone(zone())
        val batch = Batch(d.id,d.day,ms,at.zone.id,at.offset.totalSeconds,at.toOffsetDateTime().toString())
        return batch to d.items.mapIndexed { i,item ->
            item.validate()
            Entry(id(),d.id,i,item)
        }
    }
}

data class GoalProgress(val amount: BigDecimal?, val target: BigDecimal?, val partial: Boolean) {
    val percent: BigDecimal? = if (amount == null || target == null) null
        else amount.movePointRight(2).divide(target,1,HALF_UP)

    fun value(asPercent: Boolean): String {
        val n = (if (asPercent) percent else amount) ?: return "—"
        return n.display() + (if (asPercent) "%" else "") + (if (partial) "*" else "")
    }
}

fun List<Item>.progress(settings: Settings,day: String): List<GoalProgress> {
    val targets = listOf(settings.target(day)?.toBigDecimal()) +
        settings.macros().map { it?.let { n -> BigDecimal.valueOf(n,6) } }
    return targets.mapIndexed { i,target ->
        val known = mapNotNull { it.value(i) }
        val sum = if (known.isEmpty() && isNotEmpty()) null else known.sumOf { it }
        GoalProgress(sum,target,known.isNotEmpty() && (known.size < size || any { i in it.snapshot.partial }))
    }
}

private val kcalPerGram=listOf(4L,9L,4L)
private val gramsPerPound="453.59237".toBigDecimal()

fun macroCalories(grams:List<Long?>):Long =
    (grams.indices.sumOf { requireNotNull(grams[it])*kcalPerGram[it] } + SCALE/2)/SCALE

fun macroDisplay(grams:Long,index:Int,mode:Int,goal:Int?):String {
    val g=BigDecimal.valueOf(grams,6)
    return when(mode) {
        1 -> g.divide(gramsPerPound,8,HALF_UP)
        2 -> g.multiply((100*kcalPerGram[index]).toBigDecimal()).divide(
            requireNotNull(goal).toBigDecimal(),6,HALF_UP)
        else -> g
    }.stripTrailingZeros().toPlainString()
}

fun macroGrams(input:String,index:Int,mode:Int,goal:Int?):Long? = runCatching {
    val v=if(mode==1) {
        require(input.matches(Regex("""\d{1,8}([.,]\d{1,8})?""")))
        input.replace(',','.').toBigDecimal()
    } else BigDecimal.valueOf(number(input),6)
    val grams=when(mode) {
        1 -> v.multiply(gramsPerPound)
        2 -> {
            require(goal in 1..99999 && v<=100.toBigDecimal())
            v.multiply(requireNotNull(goal).toBigDecimal()).divide((100*kcalPerGram[index]).toBigDecimal(),6,HALF_UP)
        }
        else -> v
    }
    grams.movePointRight(6).setScale(0,HALF_UP).longValueExact().also { require(it in 1 until SCALE*100000000) }
}.getOrNull()
