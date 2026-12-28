package app.nutrichad

import java.math.RoundingMode
import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

@Serializable data class Workout(val id: String, val date: String, val kind: String,
    val seconds: Int, val calories: Int?, val extra: Int = 0, val confirmed: Boolean = false) {
    fun suggested(percent: Int): Int {
        require(percent in 0..100)
        if (confirmed || extra > 0) return extra
        if (!id.startsWith("manual-")) return calories?.takeIf { it in 0..99999 } ?: 0
        return (((calories ?: 0).coerceAtLeast(0).toLong()*percent + 50)/100).coerceAtMost(99999).toInt()
    }
}

fun activities(json: String, day: LocalDate, start: LocalDate = day): List<Workout> =
    Json.parseToJsonElement(json).jsonArray.mapNotNull { element ->
        val row = element.jsonObject
        fun field(k: String) = row[k]?.jsonPrimitive?.contentOrNull
        val date = field("start_date_local")?.take(10)
        val duration = listOfNotNull(field("moving_time")?.toIntOrNull(),field("elapsed_time")?.toIntOrNull()).maxOrNull() ?: 0
        val id = field("id")
        if (id.isNullOrBlank() || date == null || date < start.toString() || date > day.toString() || duration <= 0) null
        else Workout(id,date,field("type") ?: "Activity",duration,field("calories")?.toBigDecimalOrNull()
            ?.takeIf { it.signum()>=0 && it<=Int.MAX_VALUE.toBigDecimal() }
            ?.setScale(0,RoundingMode.HALF_UP)?.toInt())
    }.distinctBy { it.id }

fun Settings.merge(incoming: List<Workout>): Settings {
    val index = workouts.associateBy { it.id }.toMutableMap()
    incoming.filterNot { "workout/${it.id}" in removed }.forEach { row ->
        val old = index[row.id]
        index[row.id] = if (old == null) row else row.copy(extra = old.extra,confirmed = old.confirmed)
    }
    return copy(workouts = index.values.toList())
}

val nutritionFields=listOf("kcalConsumed","protein","fatTotal","carbohydrates")
data class DailyNutrition(val values:JsonObject,val partial:Set<String>)

fun dailyNutrition(items:List<Item>):DailyNutrition {
    val partial=mutableSetOf<String>()
    val totals=buildJsonObject {
        nutritionFields.forEachIndexed { index,name ->
            val known=items.mapNotNull { it.value(index) }
            if(known.isEmpty()) return@forEachIndexed
            val sum=known.sumOf { it }.setScale(if(index==0) 0 else 2,RoundingMode.HALF_UP)
            if(index==0 && sum>Int.MAX_VALUE.toBigDecimal()) return@forEachIndexed
            if(known.size!=items.size || items.any { index in it.snapshot.partial }) partial+=name
            if(index==0) put(name,sum.toInt()) else put(name,sum)
        }
    }
    return DailyNutrition(totals,partial)
}

fun nutrition(items:List<Item>)=dailyNutrition(items).values

data class Update(val patch: JsonObject, val conflicts: Set<String>,val totals:DailyNutrition?=null)
fun planNutrition(desired: JsonObject, remote: JsonObject, owned: JsonObject): Update {
    if (remote["locked"]==JsonPrimitive(true))
        return Update(buildJsonObject {},nutritionFields.filter { it in desired || it in owned }.toSet())
    val conflicts = mutableSetOf<String>()
    val patch = buildJsonObject {
        for (key in nutritionFields) {
            val value=desired[key] ?: continue
            val current = remote[key]
            if (current == null || current == JsonNull) put(key,value)
            else if (!sameNumber(current,value)) {
                if (sameNumber(current,owned[key])) put(key,value) else conflicts.add(key)
            }
        }
        for (key in nutritionFields) {
            if (key !in desired && sameNumber(remote[key],owned[key])) put(key,JsonNull)
        }
    }
    return Update(patch,conflicts)
}
fun sameField(a: JsonElement?,b: JsonElement?) =
    ((a==null || a==JsonNull) && (b==null || b==JsonNull)) || sameNumber(a,b)
fun sameNumber(a: JsonElement?, b: JsonElement?): Boolean {
    val x = a?.jsonPrimitive?.contentOrNull?.toBigDecimalOrNull() ?: return false
    val y = b?.jsonPrimitive?.contentOrNull?.toBigDecimalOrNull() ?: return false
    return x.compareTo(y) == 0
}

data class Review(val day: LocalDate, val update: Update, val before: JsonObject) {
    fun recheck(current: JsonObject): Update {
        if(current["locked"]==JsonPrimitive(true)) return Update(buildJsonObject {},update.conflicts+update.patch.keys)
        val safe = update.patch.filterKeys { field ->
            val old = before[field] ?: JsonNull
            val now = current[field] ?: JsonNull
            (old == now || sameNumber(old,now)) && !sameField(now,update.patch[field])
        }
        val changed = update.patch.keys.filter { it !in safe && !sameField(current[it],update.patch[it]) }
        return Update(JsonObject(safe),update.conflicts + changed)
    }
}

fun syncToday(today:()->LocalDate, totals:(LocalDate)->JsonObject,
              review:(LocalDate,JsonObject)->Review, send:(Review,()->Unit)->Update): Update {
    val date=today()
    val desired=totals(date)
    val plan=review(date,desired)
    fun verify() {
        check(date==today() && plan.day==date && totals(date)==desired) { "day_changed" }
    }
    verify()
    return if(plan.update.patch.isEmpty()) plan.update else send(plan,::verify)
}
