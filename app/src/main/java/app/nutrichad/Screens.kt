package app.nutrichad

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.unit.dp
import java.time.*
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

@Composable fun Confirm(title: String,detail: String,yes: String,close: () -> Unit,accept: () -> Unit) {
    AlertDialog(onDismissRequest=close,title={ Text(title) },text={ Text(detail,Modifier.verticalScroll(rememberScrollState())) },
        dismissButton={ TextButton(close) { Text(tr(R.string.cancel)) } },
        confirmButton={ TextButton(accept) { Text(yes) } })
}
@Composable fun Panel(title: String,back: () -> Unit,content: @Composable ColumnScope.() -> Unit) {
    Action("‹  $title",Modifier.fillMaxWidth(),click=back)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical=6.dp),
        verticalArrangement=Arrangement.spacedBy(7.dp),content=content)
}
@Composable fun Chips(names: List<String>,selected: Int,choose: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
        names.forEachIndexed { i,name -> Action(name,primary=i==selected) { choose(i) } }
    }
}
fun Context.meals(s: Settings): List<String> {
    val defaults = resources.getStringArray(R.array.meal_names)
    return s.mealNames.mapIndexed { i,n -> n.ifBlank { defaults[i] } }
}
@Composable fun Schedule(s: Settings,back: () -> Unit,save: (Settings) -> Unit) {
    var names by rememberSaveable { mutableStateOf(s.mealNames) }
    var times by rememberSaveable { mutableStateOf(s.starts.map(::minuteText)) }
    val labels = LocalContext.current.resources.getStringArray(R.array.meal_names)
    Panel(tr(R.string.schedule),back) {
        repeat(4) { i ->
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Field(labels[i],names[i],Modifier.weight(1f)) { names=names.toMutableList().apply { set(i,it.take(60)) } }
                Field(tr(R.string.start_time),times[i],Modifier.weight(1f)) { times=times.toMutableList().apply { set(i,it) } }
            }
        }
        val minutes = times.mapNotNull(::parseMinute)
        if (minutes.size == 4 && minutes.zipWithNext().all { it.first < it.second })
            Action(tr(R.string.save),Modifier.fillMaxWidth(),true) { save(s.copy(mealNames=names,starts=minutes)) }
        else Label(tr(R.string.invalid_time),Role.warning)
    }
}

@Composable fun Workouts(day: LocalDate,s: Settings,store: Store,api: WorkoutSource,back: () -> Unit,
                         connect: () -> Unit,refresh: (ViewData) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var manual by rememberSaveable { mutableStateOf(false) }
    var link by remember { mutableStateOf<Pair<Workout,Workout>?>(null) }
    val first = day.minusDays(6)
    val rows = s.workouts.filter { it.date in first.toString()..day.toString() }.sortedByDescending { it.date }
    fun execute(block: () -> String) {
        if (busy) return
        busy=true
        scope.launch {
            try {
                status=withContext(Dispatchers.IO) {
                    val started=System.nanoTime()
                    try { block().also { store.log("workouts",started) } }
                    catch (e: Exception) {
                        runCatching { store.log("workouts",started,e.javaClass.simpleName) }
                        throw e
                    }
                }
                refresh(withContext(Dispatchers.IO) { store.load(day.toString()) })
                manual=false
            } catch (_: Exception) { status=ctx.getString(R.string.provider_error) }
            finally { busy=false }
        }
    }
    fun update(f: (Settings) -> Settings) = execute {
        store.changeSettings(f)
        ctx.getString(R.string.done_changes)
    }
    Panel(tr(R.string.workouts)+" · "+day.label("dd.MM.yy"),back) {
        if (api.connected("icu")) {
            Action(tr(R.string.load_week),Modifier.fillMaxWidth(),true) {
                execute {
                    val workouts=api.download(day,first)
                    store.mergeActivities(workouts)
                    ctx.getString(R.string.loaded,workouts.size)
                }
            }
            Label(tr(R.string.read_only),Role.hint,12)
        } else Action("Intervals.icu · "+tr(R.string.connect),Modifier.fillMaxWidth(),click=connect)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (status.isNotBlank()) Label(status,Role.warning)
        Action("＋ "+tr(R.string.manual),Modifier.fillMaxWidth()) { manual=!manual }
        if (manual) {
            var name by rememberSaveable { mutableStateOf("") }
            var duration by rememberSaveable { mutableStateOf("") }
            var burn by rememberSaveable { mutableStateOf("") }
            Field(tr(R.string.manual_name),name,Modifier.fillMaxWidth()) { name=it.take(80) }
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Field(tr(R.string.minutes),duration,Modifier.weight(1f),true) { duration=it }
                Field(tr(R.string.burn),burn,Modifier.weight(1f),true) { burn=it }
            }
            val min=duration.toIntOrNull()
            val kcal=burn.toIntOrNull()
            if (min!=null && min in 1..1440 && kcal!=null && kcal in 0..99999) {
                Label(tr(R.string.manual_confirm),Role.hint,12)
                Action(tr(R.string.save),Modifier.fillMaxWidth(),true) {
                    val w=Workout("manual-"+store.diary.id(),day.toString(),name.ifBlank { ctx.getString(R.string.manual_name) },min*60,kcal)
                    update { it.merge(listOf(w)) }
                }
            }
        }
        if (rows.none { it.date==day.toString() }) Label(tr(R.string.empty_workouts),Role.hint,13)
        Label(tr(R.string.recent_workouts,day.toString()),Role.headerText,15,true)
        rows.forEach { w -> key(w.id) {
            HorizontalDivider(color=colors[Role.divider])
            Label(w.date+" · "+tr(R.string.activity_detail,w.kind,w.seconds/60,w.calories?.toString() ?: "—"),Role.workout,14,true)
            Label(tr(R.string.applied_extra,w.extra),Role.hint,12)
            var amount by remember(w,s.workoutPercent) { mutableStateOf(w.suggested(s.workoutPercent).toString()) }
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Field(tr(R.string.allowance),amount,Modifier.weight(1f),true) { amount=it }
                Action(tr(R.string.confirm_extra)) {
                    amount.toIntOrNull()?.takeIf { it in 0..99999 }?.let { n ->
                        execute { store.allowance(w.id,n); ctx.getString(R.string.done_changes) }
                    }
                }
            }
            if (w.id.startsWith("manual-")) {
                Action(tr(R.string.delete)) { link=w to w }
            } else rows.filter { it.id.startsWith("manual-") && it.date==w.date }.forEach { m ->
                Action(tr(R.string.link_manual)+" · "+m.kind) { link=w to m }
            }
        } }
    }
    link?.let { (w,m) ->
        Confirm(if (w==m) tr(R.string.delete) else tr(R.string.link_manual),
            if (w==m) m.kind else tr(R.string.link_hint),tr(R.string.confirm_extra),{link=null}) {
            link=null
            update { old -> old.copy(workouts=old.workouts.filterNot { it.id==m.id }.map {
                if (it.id==w.id && (m.confirmed || m.extra>0)) it.copy(extra=m.extra,confirmed=true) else it
            },removed=old.removed+("workout/"+m.id)) }
        }
    }
}

@Composable fun EditLine(row: DiaryRow,s: Settings,back: () -> Unit,save: (Portion,Int,Int?) -> Unit,
                       delete: () -> Unit,repeatItem: (Item) -> Unit) {
    val ctx=LocalContext.current
    val item=row.second.item
    val original=item.portion
    var amount by rememberSaveable { mutableStateOf(original.amount.raw()) }
    var unit by rememberSaveable { mutableStateOf(original.unit) }
    var ratio by rememberSaveable { mutableStateOf("") }
    var time by rememberSaveable { mutableStateOf(row.time().toLocalTime().toString().take(5)) }
    var group by rememberSaveable { mutableIntStateOf(item.meal ?: 4) }
    var ask by remember { mutableStateOf(false) }
    val minute=parseMinute(time)
    val f=if (unit==original.unit) original.factor else factor(unit,item.snapshot.base.unit)
        ?: runCatching { number(ratio) }.getOrNull()
    val next=runCatching { Portion(number(amount),unit,requireNotNull(f)).also { item.copy(portion=it).validate() } }.getOrNull()
    Panel(tr(R.string.edit_line),back) {
        Label(item.snapshot.name.ifBlank { tr(R.string.unknown) },Role.headerText,18,true)
        PhotoView(item.snapshot.photoId,LocalContext.current.let { (it.applicationContext as NutriApp).store })
        Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            Field(tr(R.string.amount,ctx.unitName(unit)),amount,Modifier.weight(1f),true) { amount=it }
            Field(tr(R.string.time_local),time,Modifier.weight(1f)) { time=it }
        }
        UnitChooser(unit) { unit=it; ratio="" }
        if (unit!=original.unit && factor(unit,item.snapshot.base.unit)==null) {
            Field(tr(R.string.equivalent)+" · "+ctx.unitName(item.snapshot.base.unit),ratio,Modifier.fillMaxWidth(),true) { ratio=it }
            Action(tr(R.string.manual_ratio)) { ratio="1" }
        }
        Chips(ctx.meals(s)+tr(R.string.free),group) { group=it }
        if (next!=null && minute!=null) {
            Label((0..3).joinToString(" / ") { ctx.localized(listOf(item.copy(portion=next)).total(it)) },Role.energy)
            Action(tr(R.string.save),Modifier.fillMaxWidth(),true) { save(next,minute,group.takeIf { it<4 }) }
        } else Label(tr(R.string.check_entry),Role.warning)
        Action(tr(R.string.repeat_food),Modifier.fillMaxWidth()) { repeatItem(item) }
        Action(tr(R.string.delete),Modifier.fillMaxWidth()) { ask=true }
    }
    if (ask) Confirm(tr(R.string.remove_line),item.snapshot.name,tr(R.string.delete),{ask=false},delete)
}

@Composable fun UnitChooser(unit: String,change: (String) -> Unit) {
    val ctx=LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    Box {
        Action(ctx.unitName(unit)+" ▾") { expanded=true }
        DropdownMenu(expanded,{expanded=false},Modifier.heightIn(max=300.dp)) {
            units.forEach { u -> DropdownMenuItem(text={ Text(ctx.unitName(u)) },onClick={ change(u); expanded=false }) }
        }
    }
}
