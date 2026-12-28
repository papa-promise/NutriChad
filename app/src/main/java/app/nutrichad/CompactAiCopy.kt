package app.nutrichad

import java.io.IOException
import java.math.BigDecimal
import java.text.Normalizer
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.serialization.json.*

internal const val AI_COPY_TARGET_CHARS=3500
internal const val AI_COPY_MAX_PARTS=24

internal data class CompactAiLimits(
    val chars:Int=AI_COPY_TARGET_CHARS,
    val bytes:Int=AI_COPY_MAX_BYTES,
    val parts:Int=AI_COPY_MAX_PARTS
) {
    init { require(chars>0 && bytes in 1..AI_COPY_MAX_BYTES && parts in 1..AI_COPY_MAX_PARTS) }
}
internal enum class CompactAiLimitReason { RECORD_TOO_LARGE, TOO_MANY_PARTS }
internal class CompactAiLimit(val reason:CompactAiLimitReason):IOException()
internal data class CompactAiPacket(val text:String,val chars:Int,val bytes:Int)
internal data class CompactAiCopy(val id:String,val packets:List<CompactAiPacket>)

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
private data class CopyFragment(val day:CopyDay,val from:Int,val until:Int,val terminal:Boolean) {
    val rows:List<CopyRow> get()=day.rows.subList(from,until)
}
private class CopyDaySum {
    private val values=MutableList<BigDecimal?>(4) { null }
    private val known=IntArray(4)
    private val incomplete=BooleanArray(4)
    private var count=0
    var compacted=false
        private set
    fun add(item:Item,macros:List<BigDecimal?>) {
        count++
        compacted=compacted || item.snapshot.compressed
        macros.forEachIndexed { index,value ->
            if(value!=null) {
                values[index]=(values[index] ?: BigDecimal.ZERO)+value
                known[index]++
            }
            if(index in item.snapshot.partial) incomplete[index]=true
        }
    }
    fun terminal(hasFoods:Boolean)=buildJsonObject {
        put("daySum",JsonArray(values.map(::compactWhole)))
        val partial=macroKeys.filterIndexed { i,_ -> known[i]>0 && (known[i]<count || incomplete[i]) }
        if(partial.isNotEmpty()) put("partial",JsonArray(partial.map(::JsonPrimitive)))
        when {
            count==0 -> put("status","empty")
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
private fun String.packet()=CompactAiPacket(this,length,encodeToByteArray().size)
private fun CompactAiPacket.fits(limits:CompactAiLimits)=chars<=limits.chars && bytes<=limits.bytes

private fun packet(
    items:List<CopyFragment>,exportId:String,index:Int,total:Int,offset:ZoneOffset?,dictionary:Boolean
):CompactAiPacket {
    val aliases=linkedMapOf<String,Int>()
    if(dictionary) for(fragment in items) for(row in fragment.rows) aliases.getOrPut(row.food) { aliases.size }
    val doc=buildJsonObject {
        put("v",1)
        put("basis","consumed")
        put("missing","-")
        put("round","half-up")
        put("id",exportId)
        put("part",JsonArray(listOf(JsonPrimitive(index),JsonPrimitive(total))))
        if(offset!=null && items.any { f -> f.rows.any { it.shortTime } }) put("offset",offset.toString())
        put("cols",JsonArray((listOf("time",if(dictionary) "food_id" else "food","qty","unit")+macroKeys+"extra")
            .map(::JsonPrimitive)))
        put("sumCols",JsonArray(macroKeys.map(::JsonPrimitive)))
        if(dictionary) put("foods",JsonArray(aliases.keys.map(::JsonPrimitive)))
        put("days",buildJsonObject {
            for(fragment in items) put(fragment.day.date.toString(),buildJsonObject {
                put("rows",JsonArray(fragment.rows.map { it.wire(if(dictionary) aliases.getValue(it.food) else null) }))
                if(fragment.terminal) for((name,value) in fragment.day.terminal) put(name,value)
            })
        })
    }
    // JSON already escapes CR/LF. Also escape Unicode separators so line-based tools
    // see a single physical line even for a custom unit containing one.
    return doc.toString().singleLineJson().packet()
}

private fun takePacket(
    items:List<CopyFragment>,id:String,index:Int,total:Int,offset:ZoneOffset?,limits:CompactAiLimits
):CompactAiPacket? {
    val inline=packet(items,id,index,total,offset,false)
    if(inline.fits(limits)) return inline
    if(items.none { it.rows.isNotEmpty() }) return null
    val compact=packet(items,id,index,total,offset,true)
    return compact.takeIf { it.fits(limits) && it.chars<inline.chars && it.bytes<inline.bytes }
}

private fun pack(
    days:List<CopyDay>,id:String,totalHint:Int,offset:ZoneOffset?,limits:CompactAiLimits,checkCancelled:()->Unit
):List<List<CopyFragment>> {
    val chunks=mutableListOf<List<CopyFragment>>()
    val pending=mutableListOf<CopyFragment>()
    fun fits(items:List<CopyFragment>)=takePacket(items,id,chunks.size+1,totalHint,offset,limits)!=null
    fun flush() {
        if(pending.isEmpty()) return
        if(chunks.size==limits.parts) throw CompactAiLimit(CompactAiLimitReason.TOO_MANY_PARTS)
        chunks.add(pending.toList())
        pending.clear()
    }
    for(day in days) {
        checkCancelled()
        val end=day.rows.size
        val whole=CopyFragment(day,0,end,true)
        if(fits(pending+whole)) {
            pending.add(whole)
            continue
        }
        // Protect whole days. Only try splitting if a solitary day cannot fit.
        flush()
        if(fits(listOf(whole))) {
            pending.add(whole)
            continue
        }
        var from=0
        while(from<end) {
            var until=from
            while(until<end) {
                checkCancelled()
                val next=CopyFragment(day,from,until+1,until+1==end)
                if(!fits(listOf(next))) break
                until++
            }
            if(until==from) {
                // A last row and its summary may not fit together, even though each fits.
                val single=CopyFragment(day,from,from+1,false)
                if(from+1!=end || !fits(listOf(single))) {
                    throw CompactAiLimit(CompactAiLimitReason.RECORD_TOO_LARGE)
                }
                pending.add(single)
                flush()
                from=end
                val summary=CopyFragment(day,end,end,true)
                if(!fits(listOf(summary))) throw CompactAiLimit(CompactAiLimitReason.RECORD_TOO_LARGE)
                pending.add(summary)
            } else {
                val terminal=until==end
                pending.add(CopyFragment(day,from,until,terminal))
                from=until
                if(!terminal) flush()
            }
        }
        if(end==0) throw CompactAiLimit(CompactAiLimitReason.RECORD_TOO_LARGE)
    }
    flush()
    return chunks
}

/** A frozen, bounded clipboard snapshot. Either all packets fit or no clipboard text is returned. */
internal fun encodeCompactAiCopy(
    range:AiDateRange,source:Iterator<DiaryRow>,limits:CompactAiLimits=CompactAiLimits(),
    exportId:String=UUID.randomUUID().toString(),checkCancelled:()->Unit={}
):CompactAiCopy {
    require(exportId.isNotBlank())
    val days=mutableListOf<CopyDay>()
    var current=if(source.hasNext()) source.next() else null
    var offset:ZoneOffset?=null
    var date=range.start
    var lowerChars=0L
    var lowerBytes=0L
    val distinctNames=hashSetOf<String>()
    fun reserveLowerBound(chars:Int,bytes:Int=chars) {
        lowerChars+=chars
        lowerBytes+=bytes
        if(lowerChars>limits.parts.toLong()*limits.chars || lowerBytes>limits.parts.toLong()*limits.bytes) {
            throw CompactAiLimit(CompactAiLimitReason.TOO_MANY_PARTS)
        }
    }
    while(true) {
        checkCancelled()
        // The diary date key plus row field and delimiters always occupy at least this much.
        reserveLowerBound(20)
        val rows=mutableListOf<CopyRow>()
        val sums=CopyDaySum()
        val key=date.toString()
        check(current?.first?.diaryDay?.let { it>=key }!=false)
        while(current?.first?.diaryDay==key) {
            checkCancelled()
            val row=requireNotNull(current)
            val item=row.second.item
            val macros=(0..3).map(item::value)
            sums.add(item,macros)
            if(!item.snapshot.compressed) {
                val common=offset ?: row.time().offset.also { offset=it }
                val food=copyRow(row,date,common,macros)
                val minimal=food.wire(0).toString().singleLineJson().packet()
                reserveLowerBound(minimal.chars,minimal.bytes)
                if(distinctNames.add(food.food)) {
                    // Every distinct name must occur at least once, inline or in a dictionary.
                    // Subtract the already reserved one-digit placeholder.
                    val escaped=food.cells[1].toString().singleLineJson().packet()
                    if(!escaped.fits(limits)) throw CompactAiLimit(CompactAiLimitReason.RECORD_TOO_LARGE)
                    reserveLowerBound(escaped.chars-1,escaped.bytes-1)
                }
                rows.add(food)
            }
            current=if(source.hasNext()) source.next() else null
        }
        days.add(CopyDay(date,rows,sums.terminal(rows.isNotEmpty())))
        if(date==range.end) break
        date=date.plusDays(1)
    }
    check(current==null)
    // The total's digit count is the only unknown length. If it needs two
    // digits, repack using two digits; actual index is known while packing.
    var chunks=pack(days,exportId,1,offset,limits,checkCancelled)
    if(chunks.size>=10) chunks=pack(days,exportId,10,offset,limits,checkCancelled)
    val result=chunks.mapIndexed { i,chunk ->
        checkCancelled()
        checkNotNull(takePacket(chunk,exportId,i+1,chunks.size,offset,limits))
    }
    return CompactAiCopy(exportId,result)
}
