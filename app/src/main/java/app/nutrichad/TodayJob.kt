package app.nutrichad

import android.app.job.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import android.content.ComponentName
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.*
import kotlinx.serialization.json.jsonPrimitive
import androidx.compose.ui.unit.dp

private const val JOB=4140
private const val EDITED_NUTRITION_JOB=4141
private val lastSync=kotlinx.coroutines.flow.MutableStateFlow<String>("")

private fun NutriApp.describe(update:Update):String {
    val summary=update.totals ?: return getString(R.string.no_updates)
    val labels=listOf(R.string.kcal,R.string.protein_g,R.string.fat_g,R.string.carbs_g)
    return buildString {
        append(if(update.patch.isEmpty() && update.conflicts.isEmpty()) getString(R.string.no_updates)
            else getString(R.string.sent,update.patch.size,update.conflicts.size))
        nutritionFields.forEachIndexed { i,name ->
            val value=summary.values[name]?.jsonPrimitive?.content
            append("\n"+getString(labels[i])+"  ")
            append(value?.let { localized(it.toBigDecimal().stripTrailingZeros().toPlainString()) } ?: "—")
            if(name in update.conflicts) append(" · "+getString(R.string.sync_conflict))
        }
    }
}
private val NutriApp.prefs get()=getSharedPreferences("wellness",Context.MODE_PRIVATE)
internal val NutriApp.automaticNutrition get()=prefs.getBoolean("auto",true)

fun NutriApp.scheduleToday() {
    // A scheduler error must never make a committed diary edit appear to have failed.
    runCatching {
        val scheduler=getSystemService(JobScheduler::class.java)
        if (!automaticNutrition || !providers.connected("icu")) {
            scheduler.cancel(JOB)
            lastSync.value=""
        }
        else scheduler.schedule(JobInfo.Builder(JOB,ComponentName(this,TodayJob::class.java))
            .setMinimumLatency(2500)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
            .setBackoffCriteria(30000,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build())
    }
}

// A separate persisted job never substitutes today's date for an edited date.
internal fun NutriApp.scheduleEditedNutrition() {
    runCatching {
        val scheduler=getSystemService(JobScheduler::class.java)
        if (!automaticNutrition || !providers.connected("icu")) scheduler.cancel(EDITED_NUTRITION_JOB)
        else scheduler.schedule(JobInfo.Builder(EDITED_NUTRITION_JOB,ComponentName(this,TodayJob::class.java))
            .setMinimumLatency(2500)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
            .setBackoffCriteria(30000,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build())
    }
}

class TodayJob: JobService() {
    private val running=mutableMapOf<Int,Job>()
    override fun onStartJob(params:JobParameters):Boolean {
        val app=application as NutriApp
        running[params.jobId]=CoroutineScope(Dispatchers.Main).launch {
            if(params.jobId==EDITED_NUTRITION_JOB) {
                val retry=try {
                    withContext(Dispatchers.IO) {
                        val task=currentCoroutineContext()
                        app.providers.syncPendingNutrition(app.store) { task.isActive && app.automaticNutrition }
                    }
                } catch(e:CancellationException) {
                    throw e
                } catch(e:Exception) {
                    e is java.io.IOException || e.message=="day_changed" ||
                        e.message?.matches(Regex("HTTP (429|5[0-9]{2})"))==true
                }
                running.remove(params.jobId)
                jobFinished(params,retry)
                return@launch
            }
            val retry=withContext(Dispatchers.IO) {
                try {
                    if (app.automaticNutrition && app.providers.connected("icu")) {
                        val task=currentCoroutineContext()
                        val sent=app.providers.sync(app.store) { task.isActive && app.automaticNutrition }
                        if(task.isActive && app.automaticNutrition) lastSync.value=app.describe(sent)
                    }
                    false
                } catch(e:Exception) {
                    if(isActive) lastSync.value=app.getString(R.string.provider_error)
                    e is java.io.IOException || e.message=="day_changed" ||
                        e.message?.matches(Regex("HTTP (429|5[0-9]{2})"))==true
                }
            }
            running.remove(params.jobId)
            jobFinished(params,retry)
        }
        return true
    }
    override fun onStopJob(params:JobParameters):Boolean {
        running.remove(params.jobId)?.cancel()
        return true
    }
}

@Composable fun TodaySync(settings:Boolean=false) {
    val app=LocalContext.current.applicationContext as NutriApp
    if (!app.providers.connected("icu")) return
    var auto by remember { mutableStateOf(app.automaticNutrition) }
    var sending by remember { mutableStateOf(false) }
    val result by lastSync.collectAsState()
    val scope=rememberCoroutineScope()
    val ctx=LocalContext.current
    if(settings) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Label(stringResource(R.string.auto_today),Role.text,14,false,Modifier.weight(1f))
            Switch(auto,{ enabled ->
                auto=enabled
                app.prefs.edit().putBoolean("auto",enabled).apply()
                app.scheduleToday()
                app.scheduleEditedNutrition()
            })
        }
        Label(stringResource(R.string.sync_hint),Role.hint,12)
    }
    fun send() {
        sending=true
        lastSync.value=""
        scope.launch {
            lastSync.value=try {
                val sent=withContext(Dispatchers.IO) { app.providers.sync(app.store) }
                app.describe(sent)
            } catch(e:Exception) { ctx.getString(R.string.provider_error) }
            finally { sending=false }
        }
    }
    if(sending) LinearProgressIndicator(Modifier.fillMaxWidth())
    else Action(stringResource(R.string.sync_today),Modifier.fillMaxWidth(),click=::send)
    if(result.isNotEmpty()) {
        var expanded by remember(result) { mutableStateOf(settings) }
        val lines=result.lines()
        if(lines.size==1) Label(result,Role.warning,12)
        else Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Action(lines.first()+if(expanded) "  ▴" else "  ▾",Modifier.fillMaxWidth()) { expanded=!expanded }
            if(expanded) lines.drop(1).forEachIndexed { index,line ->
                Label(line,macroRoles.getOrElse(index) { Role.hint },13)
            }
        }
    }
}

@Composable internal fun DiarySyncToolbar(day:java.time.LocalDate,revision:String,store:Store,providers:Providers) {
    if(!providers.connected("icu")) return
    var sendingDay by remember { mutableStateOf<java.time.LocalDate?>(null) }
    val version by providers.statusChanges.collectAsState()
    val key=day.toString()
    val pending=sendingDay==day
    val current=remember(version,key,revision) { providers.synced(key,revision) } && !pending
    val enabled=day<=store.diary.today() && sendingDay==null
    val scope=rememberCoroutineScope()
    val description=stringResource(when {
        pending -> R.string.sync_pending_day
        current -> R.string.synced_day
        else -> R.string.sync_idle_day
    },key)
    val action=stringResource(R.string.sync_selected_day,key)
    Box(Modifier.size(42.dp).semantics { contentDescription=description }
        .then(if(enabled) Modifier.clickable(role=androidx.compose.ui.semantics.Role.Button,onClickLabel=action) {
            if(sendingDay==null) {
                val requestedDay=day
                val requestedRevision=revision
                sendingDay=requestedDay
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            val task=currentCoroutineContext()
                            providers.syncDate(store,requestedDay,requestedRevision) { task.isActive }
                        }
                    } catch(e:CancellationException) {
                        throw e
                    } catch(_:Exception) {
                        // The selected revision remains stale; the user can retry on that date.
                    } finally {
                        sendingDay=null
                    }
                }
            }
        } else Modifier),contentAlignment=Alignment.Center) {
        val logo=if(current) R.drawable.intervals_connected else R.drawable.intervals_gray
        Image(painterResource(logo),contentDescription=null,modifier=Modifier.size(24.dp))
    }
}
