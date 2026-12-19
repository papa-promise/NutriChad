package app.nutrichad

import java.math.RoundingMode
import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

@Serializable data class Workout(val id: String, val date: String, val kind: String,
    val seconds: Int, val calories: Int?, val extra: Int = 0, val confirmed: Boolean = false) {
    fun suggested(percent: Int): Int {
        require(percent in 0..100)
        return if (confirmed || extra > 0) extra else
            (((calories ?: 0).coerceAtLeast(0).toLong()*percent + 50)/100).coerceAtMost(99999).toInt()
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
        else Workout(id,date,field("type") ?: "Activity",duration,field("calories")?.toIntOrNull()?.takeIf { it >= 0 })
    }.distinctBy { it.id }

fun Settings.merge(incoming: List<Workout>): Settings {
    val index = workouts.associateBy { it.id }.toMutableMap()
    incoming.forEach { row ->
        val old = index[row.id]
        index[row.id] = if (old == null) row else row.copy(extra = old.extra,confirmed = old.confirmed)
    }
    return copy(workouts = index.values.toList())
}

fun nutrition(items: List<Item>): JsonObject = buildJsonObject {
    listOf("kcalConsumed","protein","fatTotal","carbohydrates").forEachIndexed { i,name ->
        val values = items.mapNotNull { it.value(i) }
        if (values.isNotEmpty() && values.size == items.size && items.none { i in it.snapshot.partial }) {
            val value = values.sumOf { it }.setScale(if (i == 0) 0 else 2,RoundingMode.HALF_UP)
            if (i != 0) put(name,value) else if (value <= Int.MAX_VALUE.toBigDecimal()) put(name,value.toInt())
        }
    }
}

data class Update(val patch: JsonObject, val conflicts: Set<String>)
fun planNutrition(desired: JsonObject, remote: JsonObject, owned: JsonObject): Update {
    val conflicts = mutableSetOf<String>()
    val patch = buildJsonObject {
        for ((key,value) in desired) {
            val current = remote[key]
            if (current == null || current == JsonNull) put(key,value)
            else if (!sameNumber(current,value)) {
                if (sameNumber(current,owned[key])) put(key,value) else conflicts.add(key)
            }
        }
    }
    return Update(patch,conflicts)
}
fun sameNumber(a: JsonElement?, b: JsonElement?): Boolean {
    val x = a?.jsonPrimitive?.contentOrNull?.toBigDecimalOrNull() ?: return false
    val y = b?.jsonPrimitive?.contentOrNull?.toBigDecimalOrNull() ?: return false
    return x.compareTo(y) == 0
}

data class Review(val day: LocalDate, val update: Update, val before: JsonObject) {
    fun recheck(current: JsonObject): Update {
        val safe = update.patch.filterKeys { field ->
            val old = before[field] ?: JsonNull
            val now = current[field] ?: JsonNull
            (old == now || sameNumber(old,now)) && !sameNumber(now,update.patch[field])
        }
        val changed = update.patch.keys.filter { it !in safe && !sameNumber(current[it],update.patch[it]) }
        return Update(JsonObject(safe),update.conflicts + changed)
    }
}
