package app.nutrichad

data class Dose(val ms:Long,val mg:Double)
fun estimate(doses:List<Dose>,now:Long,hours:Double,target:Double):Pair<Double,Long> {
    require(hours.isFinite() && hours>0 && target.isFinite() && target>0)
    val remaining=doses.asSequence().filter { it.ms<=now }.sumOf {
        it.mg * Math.pow(2.0,-(now-it.ms)/3600000.0/hours)
    }
    val minutes=if(remaining<=target) 0L else kotlin.math.ceil(hours*60*kotlin.math.log2(remaining/target)).toLong()
    return remaining to minutes
}

internal data class DiaryDose(val day: String, val dose: Dose)
internal data class Threshold(val remainingMg: Double, val crossing: java.time.Instant?) {
    fun localTime(zone: java.time.ZoneId) = crossing?.atZone(zone)
}

// Diary dates are persisted ISO dates. A later diary day must never rewrite an earlier forecast.
internal fun List<DiaryDose>.thresholdOn(day: String, now: Long, hours: Double, target: Double): Threshold? {
    if (none { it.day == day && it.dose.ms <= now && it.dose.mg > 0 }) return null
    val history = filter { it.day <= day }.map { it.dose }
    val (mg, _) = estimate(history, now, hours, target)
    if (mg <= target) return Threshold(mg, null)
    // Round the absolute crossing, not the delay, so the clock stays stable between refreshes.
    val delta = hours * 3600000 * (kotlin.math.log2(mg) - kotlin.math.log2(target))
    val crossing = java.time.Instant.ofEpochMilli(Math.round(now + delta))
    return Threshold(mg, crossing)
}
