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

internal fun DiaryRow.caffeineDose():Dose? {
    val mg=second.item.value(18) ?: return null
    return Dose(consumedAtMs(),mg.toDouble())
}

internal fun List<Dose>.caffeineReading(now:Long,hours:Double,target:Double):CaffeineReading {
    val (mg,minutes)=estimate(this,now,hours,target)
    return CaffeineReading(mg,minutes)
}

internal data class CaffeineReading(val mg:Double,val minutes:Long) {
    val amount:String get() = kotlin.math.round(mg).toLong().toString()
    val countdown:String get() = (minutes/60).toString().padStart(2,'0') +
        ":" + (minutes%60).toString().padStart(2,'0')
}
