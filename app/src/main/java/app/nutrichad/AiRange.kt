package app.nutrichad

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.Writer
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.serialization.json.*

internal data class AiDateRange(val start: LocalDate,val end: LocalDate) {
    // ISO diary-day text uses four-digit years in the underlying ordered query.
    init { require(start.year in 1..9999 && end.year in 1..9999 && start<=end) }
    val fileName get() = "NutriChad-AI-${start}_${end}.txt"
}

internal val aiNutrientKeys=listOf(
    "kcal","protein_g","fat_g","carbs_g","alcohol_g","fiber_g","sugars_g","salt_g","sodium_mg",
    "saturated_fat_g","polyols_g","potassium_mg","calcium_mg","magnesium_mg","iron_mg",
    "vitamin_d_ug","vitamin_c_mg","vitamin_b12_ug","caffeine_mg"
)
private val aiMeals=listOf("breakfast","lunch","dinner","snack","unassigned")
private val aiMealNames=listOf("Breakfast","Lunch","Dinner","Snack","Unassigned")

// The serving identifiers are locale-neutral except for these older v1 backup values.
internal fun aiUnit(unit:String) = when(unit) {
    "г" -> "g"
    "мл" -> "mL"
    "шт" -> "piece"
    "порц." -> "serving"
    "уп." -> "package"
    "ст. л. (15 мл)" -> "tbsp_15mL"
    else -> unit.removePrefix("named:")
}
private fun jsonAmount(value:BigDecimal?):JsonElement {
    val n=value?.stripTrailingZeros() ?: return JsonNull
    // Keep integers as plain decimal in the text, without rounding measured values.
    return JsonPrimitive(if (n.scale()<0) n.setScale(0) else n)
}
private fun nutrients(amounts:List<BigDecimal?>) = buildJsonObject {
    aiNutrientKeys.forEachIndexed { index,key -> put(key,jsonAmount(amounts[index])) }
}

private class DailySum {
    private val values=MutableList<BigDecimal?>(aiNutrientKeys.size) { null }
    private val known=IntArray(aiNutrientKeys.size)
    private val explicitlyPartial=BooleanArray(aiNutrientKeys.size)
    private var count=0
    fun add(item:Item,amounts:List<BigDecimal?>) {
        count++
        amounts.forEachIndexed { index,amount ->
            if(amount!=null) {
                values[index]=(values[index] ?: BigDecimal.ZERO)+amount
                known[index]++
            }
        }
        item.snapshot.partial.forEach { explicitlyPartial[it]=true }
    }
    fun totals()=nutrients(values)
    fun partial()=buildJsonArray {
        aiNutrientKeys.forEachIndexed { index,key ->
            if (known[index]>0 && (known[index]<count || explicitlyPartial[index])) add(key)
        }
    }
}
private fun aiEntry(row:DiaryRow,settings:Settings,amounts:List<BigDecimal?>) = buildJsonObject {
    val entry=row.second
    val item=entry.item
    val group=if(settings.grouping==1) row.group(settings) else item.meal ?: 4
    put("name",item.snapshot.name)
    put("amount",jsonAmount(BigDecimal.valueOf(item.portion.amount,6)))
    put("unit",aiUnit(item.portion.unit))
    put("meal_group",aiMeals[group])
    put("meal_label",settings.mealNames.getOrNull(group)?.takeIf { it.isNotBlank() } ?: aiMealNames[group])
    put("timestamp",row.time().toString())
    put("zone",row.first.zone)
    put("nutrition",nutrients(amounts))
}

/** Streams only logged diary days and each real food row once. */
internal fun writeAiRangeReport(writer:Writer,range:AiDateRange,source:Iterator<DiaryRow>,settings:Settings,
                               checkCancelled:()->Unit={}) {
    writer.append("{\"format\":\"nutrichad.ai-range\",\"version\":1,\"start_date\":")
    writer.append(JsonPrimitive(range.start.toString()).toString())
    writer.append(",\"end_date\":").append(JsonPrimitive(range.end.toString()).toString()).append(",\"days\":[\n")
    var current=if (source.hasNext()) source.next() else null
    var wroteDay=false
    while(current!=null) {
        checkCancelled()
        val key=current.first.diaryDay
        val date=LocalDate.parse(key)
        check(date>=range.start && date<=range.end)
        if (wroteDay) writer.append(",\n")
        wroteDay=true
        writer.append("{\"date\":").append(JsonPrimitive(key).toString()).append(",\"entries\":[")
        val total=DailySum()
        var compacted:DailySum?=null
        var entries=0
        while(current?.first?.diaryDay==key) {
            checkCancelled()
            val row=requireNotNull(current)
            val item=row.second.item
            val amounts=aiNutrientKeys.indices.map(item::value)
            total.add(item,amounts)
            if(item.snapshot.compressed) {
                val summary=compacted ?: DailySum().also { compacted=it }
                summary.add(item,amounts)
            } else {
                if (entries++>0) writer.append(',')
                writer.append(aiEntry(row,settings,amounts).toString())
            }
            current=if (source.hasNext()) source.next() else null
        }
        val state=when {
            compacted!=null && entries>0 -> "mixed"
            compacted!=null -> "compacted"
            else -> "logged"
        }
        writer.append("],\"status\":").append(JsonPrimitive(state).toString())
        writer.append(",\"totals\":").append(total.totals().toString())
        writer.append(",\"partial_nutrients\":").append(total.partial().toString())
        compacted?.let {
            writer.append(",\"compacted_totals\":").append(it.totals().toString())
            writer.append(",\"compacted_partial_nutrients\":").append(it.partial().toString())
        }
        writer.append('}')
        check(current?.first?.diaryDay?.let { it>key }!=false)
    }
    if(!wroteDay) checkCancelled()
    writer.append("\n]}\n")
}

internal const val AI_COPY_MAX_BYTES=96*1024
internal class AiCopyLimit:IOException()
internal fun aiClipboardText(write:(OutputStream)->Unit):String {
    val bytes=ByteArrayOutputStream()
    val bounded=object:OutputStream() {
        override fun write(b:Int) {
            if(bytes.size()>=AI_COPY_MAX_BYTES) throw AiCopyLimit()
            bytes.write(b)
        }
        override fun write(b:ByteArray,off:Int,len:Int) {
            if(len>AI_COPY_MAX_BYTES-bytes.size()) throw AiCopyLimit()
            bytes.write(b,off,len)
        }
    }
    write(bounded)
    return bytes.toByteArray().decodeToString(throwOnInvalidSequence=true)
}
