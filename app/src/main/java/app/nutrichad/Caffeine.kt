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

internal data class CaffeineHistory(val doses:List<Dose>,val firstMissingMs:Long?) {
    fun at(now:Long,hours:Double,target:Double):CaffeineReading {
        val (mg,minutes)=estimate(doses,now,hours,target)
        val partial=firstMissingMs!=null && firstMissingMs<=now
        // With missing entries only a lower bound can be inferred.
        return CaffeineReading(if(partial && mg==0.0) null else mg,minutes,partial)
    }
}

internal data class CaffeineReading(val mg:Double?,val minutes:Long,val partial:Boolean) {
    val countdown:String get() = when {
        partial && minutes==0L -> "—:—"
        else -> (if(partial) "≥" else "") + (minutes/60).toString().padStart(2,'0') +
            ":" + (minutes%60).toString().padStart(2,'0')
    }
}
