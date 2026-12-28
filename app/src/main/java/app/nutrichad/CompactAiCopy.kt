package app.nutrichad

import java.math.BigDecimal
import java.text.Normalizer
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlinx.serialization.json.*

internal const val AI_COPY_TARGET_CHARS=3500

internal data class CompactAiLimits(
    val chars:Int=AI_COPY_TARGET_CHARS,
    val bytes:Int=AI_COPY_MAX_BYTES
) {
    init { require(chars>0 && bytes in 1..AI_COPY_MAX_BYTES) }
}
internal data class CompactAiPayload(val text:String,val chars:Int,val bytes:Int)

private val macroKeys=listOf("kcal","P_g","F_g","C_g")
private val mealCodes=listOf("breakfast","lunch","dinner","snack")
private val whitespace=Regex("[\\p{javaWhitespace}\\p{Z}\\u0085]+")
private val minute=DateTimeFormatter.ofPattern("HH:mm",java.util.Locale.ROOT)

internal fun compactFoodName(name:String):String =
    whitespace.replace(Normalizer.normalize(name,Normalizer.Form.NFC)," ").trim()

// JsonPrimitive(Number) keeps precision; convert the main four to the same whole-number
// HALF_UP convention as the dashboard, but use the compact schema's missing sentinel.
private fun compactWhole(value:BigDecimal?):JsonPrimitive =
    if(value==null) JsonPrimitive("-") else JsonPrimitive(diaryWhole(value).toBigDecimal())
private fun channelNumber(value:BigDecimal):JsonPrimitive {
    val n=value.stripTrailingZeros()
    return JsonPrimitive(if(n.scale()<0) n.setScale(0) else n)
}

private data class CopyRow(val cells:List<JsonElement>,val shortTime:Boolean) {
    val food:String get()=cells[1].jsonPrimitive.content
    fun wire(foodId:Int?=null)=JsonArray(
        if(foodId==null) cells else cells.toMutableList().apply { set(1,JsonPrimitive(foodId)) }
    )
}
private data class CopyDay(val date:LocalDate,val rows:List<CopyRow>,val terminal:JsonObject)
private class CopyDaySum(private val sumDisplayed:Boolean=false) {
    private var summary:CopyDaySum?=null
    private val values=MutableList<BigDecimal?>(4) { null }
    private val known=IntArray(4)
    private val incomplete=BooleanArray(4)
    private var count=0
    var compacted=false
        private set
    fun add(item:Item,macros:List<BigDecimal?>) {
        if(sumDisplayed && item.snapshot.compressed) {
            val part=summary ?: CopyDaySum().also { summary=it }
            part.add(item,macros)
        }
        count++
        compacted=compacted || item.snapshot.compressed
        macros.forEachIndexed { index,value ->
            if(value!=null) {
                // One visible contribution per food, plus one for the entire compacted part.
                val contribution=when {
                    !sumDisplayed -> value
                    item.snapshot.compressed -> null
                    else -> diaryWhole(value).toBigDecimal()
                }
                if(contribution!=null) values[index]=(values[index] ?: BigDecimal.ZERO)+contribution
                known[index]++
            }
            if(index in item.snapshot.partial) incomplete[index]=true
        }
    }
    fun terminal(hasFoods:Boolean):JsonObject=buildJsonObject {
        val totals=values.mapIndexed { i,value ->
            val part=summary?.values?.get(i)
            if(part==null) value else (value ?: BigDecimal.ZERO)+diaryWhole(part).toBigDecimal()
        }
        put("daySum",JsonArray(totals.map(::compactWhole)))
        summary?.let { put("compacted",it.terminal(false)) }
        val partial=macroKeys.filterIndexed { i,_ -> known[i]>0 && (known[i]<count || incomplete[i]) }
        if(partial.isNotEmpty()) put("partial",JsonArray(partial.map(::JsonPrimitive)))
        when {
            compacted && !hasFoods -> put("status","compacted")
            compacted -> put("status","mixed")
        }
    }
}
private fun copyRow(row:DiaryRow,date:LocalDate,offset:ZoneOffset,macros:List<BigDecimal?>):CopyRow {
    val time=row.time()
    val short=time.toLocalDate()==date && time.offset==offset
    val item=row.second.item
    val extras=buildJsonObject {
        for(i in 4 until aiNutrientKeys.size) item.value(i)?.let { put(aiNutrientKeys[i],channelNumber(it)) }
        // Only a group already stored on this food. Never derive it from a clock or current settings.
        item.meal?.let(mealCodes::getOrNull)?.let { put("meal",it) }
    }
    return CopyRow(buildList {
        add(JsonPrimitive(if(short) time.format(minute) else time.toString()))
        add(JsonPrimitive(compactFoodName(item.snapshot.name)))
        add(channelNumber(BigDecimal.valueOf(item.portion.amount,6)))
        add(JsonPrimitive(aiUnit(item.portion.unit)))
        addAll(macros.map(::compactWhole))
        if(extras.isNotEmpty()) add(extras)
    },short)
}

private fun String.singleLineJson()=replace("\u0085","\\u0085").replace("\u2028","\\u2028").replace("\u2029","\\u2029")
private fun String.payload()=CompactAiPayload(this,length,encodeToByteArray().size)
private fun CompactAiPayload.fits(limits:CompactAiLimits)=chars<=limits.chars && bytes<=limits.bytes

private fun payload(days:List<CopyDay>,offset:ZoneOffset?,dictionary:Boolean):CompactAiPayload {
    val aliases=linkedMapOf<String,Int>()
    if(dictionary) for(day in days) for(row in day.rows) aliases.getOrPut(row.food) { aliases.size }
    val doc=buildJsonObject {
        put("v",1)
        put("basis","consumed")
        put("missing","-")
        put("round","half-up")
        if(offset!=null && days.any { day -> day.rows.any { it.shortTime } }) put("offset",offset.toString())
        put("cols",JsonArray((listOf("time",if(dictionary) "food_id" else "food","qty","unit")+macroKeys+"extra")
            .map(::JsonPrimitive)))
        put("sumCols",JsonArray(macroKeys.map(::JsonPrimitive)))
        if(dictionary) put("foods",JsonArray(aliases.keys.map(::JsonPrimitive)))
        put("days",buildJsonObject {
            for(day in days) put(day.date.toString(),buildJsonObject {
                put("rows",JsonArray(day.rows.map { it.wire(if(dictionary) aliases.getValue(it.food) else null) }))
                for((name,value) in day.terminal) put(name,value)
            })
        })
    }
    // JSON already escapes CR/LF. Escape Unicode separators in custom units too:
    // line-oriented consumers should receive exactly one physical line.
    return doc.toString().singleLineJson().payload()
}

/** One bounded clipboard payload, or an exception before any clipboard write. */
internal fun encodeCompactAiCopy(
    range:AiDateRange,source:Iterator<DiaryRow>,limits:CompactAiLimits=CompactAiLimits(),
    checkCancelled:()->Unit={}
):CompactAiPayload = encodeCompact(range,source,limits,false,checkCancelled)

internal fun encodeCompactDay(day:LocalDate,source:Iterator<DiaryRow>,clipboard:Boolean):String =
    encodeCompact(AiDateRange(day,day),source,if(clipboard) CompactAiLimits() else null,true,{}).text

private fun encodeCompact(range:AiDateRange,source:Iterator<DiaryRow>,limits:CompactAiLimits?,
                          sumDisplayed:Boolean,checkCancelled:()->Unit):CompactAiPayload {
    val days=mutableListOf<CopyDay>()
    var current=if(source.hasNext()) source.next() else null
    var offset:ZoneOffset?=null
    var lowerChars=0L
    var lowerBytes=0L
    val distinctNames=hashSetOf<String>()
    fun reserveLowerBound(chars:Int,bytes:Int=chars) {
        if(limits==null) return
        lowerChars+=chars
        lowerBytes+=bytes
        if(lowerChars>limits.chars || lowerBytes>limits.bytes) throw AiCopyLimit()
    }
    while(current!=null) {
        checkCancelled()
        val key=current.first.diaryDay
        val date=LocalDate.parse(key)
        check(date>=range.start && date<=range.end)
        // The diary date key, row field, and delimiters use at least this much.
        reserveLowerBound(20)
        val rows=mutableListOf<CopyRow>()
        val sums=CopyDaySum(sumDisplayed)
        while(current?.first?.diaryDay==key) {
            checkCancelled()
            val row=requireNotNull(current)
            val item=row.second.item
            val macros=(0..3).map(item::value)
            sums.add(item,macros)
            if(!item.snapshot.compressed) {
                val common=offset ?: row.time().offset.also { offset=it }
                val food=copyRow(row,date,common,macros)
                if(limits!=null) {
                    val minimal=food.wire(0).toString().singleLineJson().payload()
                    reserveLowerBound(minimal.chars,minimal.bytes)
                    if(distinctNames.add(food.food)) {
                        // Every distinct name must occur at least once, inline or in a dictionary.
                        // Subtract the already reserved one-digit placeholder.
                        val escaped=food.cells[1].toString().singleLineJson().payload()
                        if(!escaped.fits(limits)) throw AiCopyLimit()
                        reserveLowerBound(escaped.chars-1,escaped.bytes-1)
                    }
                }
                rows.add(food)
            }
            current=if(source.hasNext()) source.next() else null
        }
        days.add(CopyDay(date,rows,sums.terminal(rows.isNotEmpty())))
        check(current?.first?.diaryDay?.let { it>key }!=false)
    }
    checkCancelled()
    val inline=payload(days,offset,false)
    if(limits==null || inline.fits(limits)) return inline
    checkCancelled()
    if(distinctNames.isNotEmpty()) {
        val compact=payload(days,offset,true)
        if(compact.fits(limits) && compact.chars<inline.chars && compact.bytes<inline.bytes) return compact
    }
    throw AiCopyLimit()
}
