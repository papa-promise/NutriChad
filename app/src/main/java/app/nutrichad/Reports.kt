package app.nutrichad

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.unit.dp
import java.time.*
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

internal fun Context.shareGoal(settings:Settings,day:String):String? {
    val target=settings.target(day) ?: return null
    val extra=settings.workouts.filter { it.date==day }.sumOf { it.extra.toLong() }
    val format=java.text.NumberFormat.getIntegerInstance(resources.configuration.locales[0])
    val goal=getString(R.string.share_goal,format.format(target))
    return if(extra>0) getString(R.string.share_workout_goal,goal,format.format(extra)) else goal
}

fun dayContent(ctx: Context,day: LocalDate,data: ViewData,json: Boolean):String {
    val labels=ctx.resources.getStringArray(R.array.extra_names)
    val rows=data.rows
    val items=rows.map { it.second.item }
    val fields=listOf("kcal","protein_g","fat_g","carbs_g")+labels.toList()
    val content=if (json) buildJsonObject {
        put("format","nutrichad.day")
        put("date",day.toString())
        putJsonArray("entries") {
            rows.forEach { row ->
                val item=row.second.item
                addJsonObject {
                    put("name",item.snapshot.name)
                    put("timestamp",row.time().toString())
                    put("zone",row.first.zone)
                    put("quantity",item.portion.amount.raw().toBigDecimal())
                    put("unit",ctx.unitName(item.portion.unit))
                    put("factor",item.portion.factor.raw().toBigDecimal())
                    put("id",row.second.id)
                    put("batchId",row.first.id)
                    put("meal",ctx.meals(data.settings).getOrNull(row.group(data.settings)))
                    putJsonObject("nutrition") { fields.forEachIndexed { i,k -> put(k,item.value(i)) } }
                    putJsonArray("partial") { item.snapshot.partial.forEach { add(fields[it]) } }
                }
            }
        }
        putJsonObject("totals") { fields.forEachIndexed { i,k ->
            val known=items.mapNotNull { it.value(i) }
            if (known.isNotEmpty()) put(k,known.sumOf { it })
        } }
    }.toString() else buildString {
        val locale=ctx.resources.configuration.locales[0]
        fun List<Item>.valueAt(i:Int)=if(isEmpty()) "0" else visibleWhole(i)
        fun List<Item>.energy()=ctx.getString(R.string.energy_value,valueAt(0))
        fun List<Item>.macros(units:Boolean=false)=listOf(R.string.short_p,R.string.short_f,R.string.short_c)
            .mapIndexed { i,label -> ctx.getString(label)+" "+valueAt(i+1)+(if(units) " "+ctx.unitName("г") else "") }
            .joinToString(" · ")
        appendLine(day.format(DateTimeFormatter.ofPattern("d MMMM yyyy",locale))+" · "+items.energy())
        if(rows.isEmpty()) appendLine(ctx.getString(R.string.empty_day)) else appendLine(items.macros(true))
        ctx.shareGoal(data.settings,day.toString())?.let { appendLine(it) }
        val names=ctx.meals(data.settings)+ctx.getString(R.string.free)
        rows.inDiaryOrder(data.settings).groupBy { it.group(data.settings) }.toSortedMap().forEach { (index,group) ->
            appendLine()
            if(data.settings.grouping!=0) {
                val parts=group.map { it.second.item }
                appendLine(names[index]+" · "+parts.energy())
                appendLine(parts.macros())
                appendLine()
            }
            group.forEach { row ->
                val item=row.second.item
                val time=row.time().toLocalTime().toString().take(5)
                val name=item.snapshot.name.ifBlank { ctx.getString(R.string.unnamed,time) }
                appendLine("$time $name · "+ctx.localized(item.portion.amount.raw())+" "+ctx.unitName(item.portion.unit))
                appendLine(listOf(item).energy()+" · "+listOf(item).macros())
            }
        }
    }
    return content
}

@Composable fun Report(day: LocalDate,data: ViewData,store: Store,back: () -> Unit,saveModel:(Double,Double)->Unit,pick: (LocalDate) -> Unit) {
    val ctx=LocalContext.current
    var sharing by rememberSaveable(day) { mutableStateOf<String?>(null) }
    sharing?.let { DayShare(day,data,it) { sharing=null } }
    var from by rememberSaveable(day) { mutableStateOf(day.minusDays(6).toString()) }
    var to by rememberSaveable(day) { mutableStateOf(day.toString()) }
    var metric by rememberSaveable { mutableIntStateOf(0) }
    val start=runCatching { LocalDate.parse(from) }.getOrNull()
    val end=runCatching { LocalDate.parse(to) }.getOrNull()
    val valid=start!=null && end!=null && start<=end && from.length==10 && to.length==10
    val fields=listOf(tr(R.string.kcal),tr(R.string.protein_g),tr(R.string.fat_g),tr(R.string.carbs_g))+ctx.resources.getStringArray(R.array.extra_names)
    val role=listOf(Role.energy,Role.protein,Role.fat,Role.carbs).getOrElse(metric) { Role.active }
    val color=colors[role]
    val result by produceState<Map<String,List<Item>>?>(null,from,to) {
        value=null
        if(valid) {
            delay(180)
            value=withContext(Dispatchers.IO) { store.range(from,to) }
        }
    }
    val days=result.orEmpty()
    val stats=remember(days,metric) { days.mapValues { (_,items) ->
        val known=items.mapNotNull { it.value(metric) }
        val sum=if(known.isEmpty()) null else known.sumOf { it }
        sum to (metric!=18 && (items.size!=known.size || items.any { metric in it.snapshot.partial }))
    } }
    val values=stats.values.mapNotNull { it.first }
    val max=values.maxOrNull()?.toFloat()?.coerceAtLeast(1f) ?: 1f
    var choosing by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(vertical=6.dp,horizontal=4.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item { Action("‹  "+tr(R.string.stats_title),Modifier.fillMaxWidth(),click=back) }
        item {
            AdaptiveCells(2,290.dp) { i,modifier ->
                if(i==0) Field(tr(R.string.from_date),from,modifier) { from=it.take(10) }
                else Field(tr(R.string.to_date),to,modifier) { to=it.take(10) }
            }
        }
        item {
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf(7,30,90,365).forEach { n ->
                    Action(n.toString(),Modifier.weight(1f),from==day.minusDays(n-1L).toString() && to==day.toString()) {
                        from=day.minusDays(n-1L).toString()
                        to=day.toString()
                    }
                }
            }
        }
        item {
            Box {
                Row(Modifier.fillMaxWidth().background(colors[Role.card],rounded)
                    .clickable { choosing=true }.heightIn(min=48.dp).padding(horizontal=14.dp,vertical=10.dp),
                    verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Label(tr(R.string.metric),Role.hint,14)
                    Label(fields[metric],role,15,true,Modifier.weight(1f))
                    Label("▾",Role.active,16,true)
                }
                DropdownMenu(choosing,{ choosing=false }) {
                    fields.forEachIndexed { index,name ->
                        DropdownMenuItem({ Label(name,macroRoles.getOrElse(index) { if(index==metric) role else Role.text },14,index==metric) },
                            { metric=index; choosing=false })
                    }
                }
            }
        }
        if(metric==18) item { CaffeinePanel(store,data.settings,saveModel) }
        item {
            Column(Modifier.fillMaxWidth().background(colors[Role.summaryBg],rounded).padding(12.dp),
                verticalArrangement=Arrangement.spacedBy(7.dp)) {
                when {
                    !valid -> Label(tr(R.string.empty_range),Role.warning)
                    result==null -> LinearProgressIndicator()
                    days.isEmpty() -> Label(tr(R.string.empty_range),Role.warning)
                    else -> {
                        ReportValue(tr(R.string.logged_days),days.size.toString(),Role.hint)
                        if(values.isNotEmpty()) {
                            val sum=values.sumOf { it }

                            ReportValue(tr(R.string.range_sum),ctx.localized(sum.display()),role)
                            val avg=sum.divide(values.size.toBigDecimal(),1,java.math.RoundingMode.HALF_UP)
                            ReportValue(tr(R.string.mean_day)+" ("+values.size+")",ctx.localized(avg.display()),role)

                        } else Label("—",Role.hint)
                    }
                }
            }
        }
        items(stats.entries.toList(),key={it.key}) { (date,row) ->
            Column(Modifier.fillMaxWidth().clickable { pick(LocalDate.parse(date)) }.padding(vertical=6.dp),
                verticalArrangement=Arrangement.spacedBy(8.dp)) {
                ReportValue(date,row.first?.let { ctx.localized(it.display()) } ?: "—",role)
                LinearProgressIndicator(progress={ (row.first?.toFloat() ?: 0f)/max },
                    modifier=Modifier.fillMaxWidth(),color=color,trackColor=colors[Role.track])
            }
        }
        item {
            val items=data.rows.map { it.second.item }
            Column(Modifier.fillMaxWidth().background(colors[Role.card],rounded).padding(12.dp),
                verticalArrangement=Arrangement.spacedBy(7.dp)) {
                Label(day.toString(),Role.headerText,17,true)
                fields.forEachIndexed { i,label ->
                    if(i<4 || items.any { it.value(i)!=null }) {
                        val tone=listOf(Role.energy,Role.protein,Role.fat,Role.carbs).getOrElse(i) { Role.text }
                        ReportValue(label,ctx.localized(items.total(i)),tone)
                    }
                }
            }
        }
        item { Label(tr(R.string.share),Role.headerText,16,true) }
        item { Action(tr(R.string.day_image),Modifier.fillMaxWidth()) { sharing="png" } }
        item {
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Action(tr(R.string.text_day),Modifier.weight(1f)) { sharing="txt" }
                Action("JSON",Modifier.weight(1f)) { sharing="json" }
            }
        }
    }
}

@Composable private fun ReportValue(name:String,value:String,role:Role) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp),
        verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
        Label(name,role,14,false,Modifier.weight(1f))
        Label(value,role,15,true)
    }
}

@Composable fun Journal(store: Store,settings: Settings,back: () -> Unit,save: (Settings) -> Unit) {
    var keep by rememberSaveable { mutableStateOf(settings.retention.toString()) }
    var events by remember { mutableStateOf(emptyList<Event>()) }
    var ask by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    LaunchedEffect(settings.retention) { events=withContext(Dispatchers.IO) { store.events() } }
    Panel(tr(R.string.journal),back) {
        Field(tr(R.string.keep),keep,Modifier.fillMaxWidth(),true) { keep=it }
        val days=keep.toIntOrNull()
        if (days!=null && days in 1..365) Action(tr(R.string.save)) { save(settings.copy(retention=days)) }
        Action(tr(R.string.clear_log)) { ask=true }
        events.forEach {
            val time=Instant.ofEpochMilli(it.ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd.MM.yy HH:mm:ss"))
            val stage = when (it.action) {
                "add" -> tr(R.string.add)
                "edit" -> tr(R.string.edit_line)
                "undo" -> tr(R.string.undo)
                "product" -> tr(R.string.save_card)
                "delete","cleanup" -> tr(R.string.delete)
                "compact" -> tr(R.string.compress)
                "workouts" -> tr(R.string.workouts)
                "operation" -> tr(R.string.journal)
                else -> it.action.uppercase()
            }
            Label("$time · $stage · ${it.duration} ms",Role.hint,13)
            Label("#${it.id.take(8)} · ${it.error ?: "OK"}",Role.hint,11)
        }
    }
    if (ask) Confirm(tr(R.string.clear_log),events.size.toString(),tr(R.string.delete),{ask=false}) {
        ask=false
        scope.launch { withContext(Dispatchers.IO) { store.clearLog() }; events=emptyList() }
    }
}

@Composable fun Storage(store: Store,compact: Boolean,day: LocalDate,back: () -> Unit,apply: (String,(Archive)->Archive) -> Unit) {
    val ctx=LocalContext.current
    val snapshot by produceState<Archive?>(null) { value=withContext(Dispatchers.IO) { store.snapshot() } }
    val archive=snapshot ?: return LinearProgressIndicator()
    val days=remember(archive) { archive.days() }
    var ask by remember { mutableStateOf(false) }
    if (compact) {
        var from by rememberSaveable { mutableStateOf(day.toString()) }
        var until by rememberSaveable { mutableStateOf(day.toString()) }
        val selected=remember(from,until) {
            runCatching { LocalDate.parse(from); LocalDate.parse(until); days.keys.filter { it in from..until }.toSet() }.getOrDefault(emptySet())
        }
        Panel(tr(R.string.compress),back) {
            Field(tr(R.string.from_date),from,Modifier.fillMaxWidth()) { from=it }
            Field(tr(R.string.to_date),until,Modifier.fillMaxWidth()) { until=it }
            if (selected.isEmpty()) Label(tr(R.string.empty_range),Role.warning)
            else Action(tr(R.string.review),Modifier.fillMaxWidth(),true) { ask=true }
        }
        if (ask) {
            val inside=selected.flatMap { days.getValue(it) }
            val photos=inside.mapNotNull { it.item.snapshot.photoId }.toSet()
            val others=days.filterKeys { it !in selected }.values.flatten().mapNotNull { it.item.snapshot.photoId }.toSet()
            Confirm(tr(R.string.compress),tr(R.string.compact_warning,inside.size,selected.size,(photos-others).size,photos.intersect(others).size),
                tr(R.string.compress),{ask=false}) {
                ask=false
                apply("compact") { check(it==archive); it.compact(selected,store.diary,ctx.getString(R.string.total_day)) }
            }
        }
        return
    }
    var mode by remember { mutableIntStateOf(0) }
    var descending by remember { mutableStateOf(true) }
    var selected by remember(mode) { mutableStateOf(emptySet<String>()) }
    val kind=listOf("photos","days","products")[mode]
    val rows=remember(mode,descending,archive) {
        val used=archive.entries.map { it.item.snapshot.id }.toSet()
        val sizes=archive.photos.associate { it.id to it.size }
        val list=when(mode) {
            0 -> archive.photos.map { p -> Triple(p.id,archive.products.firstOrNull { it.photoId==p.id }?.name ?: p.id.take(8),p.size) }
            1 -> days.map { (date,items) -> Triple(date,"$date · ${items.size}",items.sumOf { kotlinx.serialization.json.Json.encodeToString(Entry.serializer(),it).toByteArray().size }) }
            else -> archive.products.filter { it.id !in used }.map { Triple(it.id,it.name,(sizes[it.photoId] ?: 0)+Json.encodeToString(Product.serializer(),it).toByteArray().size) }
        }
        list.sortedBy { if (descending) -it.third else it.third }
    }
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Action("‹  "+tr(R.string.storage),click=back)
        Chips(listOf(tr(R.string.photos),tr(R.string.days),tr(R.string.unused)),mode) { mode=it }
        Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            Action(tr(if (descending) R.string.largest else R.string.smallest),Modifier.weight(1f)) { descending=!descending }
            Action(tr(if (selected.size==rows.size) R.string.unselect else R.string.select_all),Modifier.weight(1f)) {
                selected=if (selected.size==rows.size) emptySet() else rows.map { it.first }.toSet()
            }
        }
        Label("≈ ${rows.sumOf { it.third.toLong() }/1024} KiB",Role.hint)
        LazyColumn(Modifier.weight(1f)) {
            if (rows.isEmpty()) item { Label(tr(R.string.empty)) }
            items(rows,key={it.first}) { (id,title,bytes) ->
                Row(Modifier.fillMaxWidth().clickable { selected=if (id in selected) selected-id else selected+id }.padding(vertical=6.dp)) {
                    Checkbox(id in selected,null)
                    if (mode==0) PhotoView(id,store)
                    Label("  $title",modifier=Modifier.weight(1f),role=Role.text,size=14,bold=false)
                    Label("≈ ${(bytes+1023)/1024} KiB",Role.hint,12)
                }
            }
        }
        if (selected.isNotEmpty()) Action(tr(R.string.delete)+" · "+selected.size,Modifier.fillMaxWidth()) { ask=true }
    }
    if (ask) Confirm(tr(R.string.delete),tr(R.string.delete_many),tr(R.string.delete),{ask=false}) {
        ask=false
        apply("cleanup") { check(it==archive); it.discard(kind,selected) }
    }
}

@Composable private fun CaffeinePanel(store:Store,current:Settings,save:(Double,Double)->Unit) {
    var hours by rememberSaveable { mutableStateOf(current.caffeineHours.toString()) }
    var target by rememberSaveable { mutableStateOf(current.caffeineTarget.toString()) }
    val half=hours.replace(',','.').toDoubleOrNull()?.takeIf { it.isFinite() && it>0 }
    val goal=target.replace(',','.').toDoubleOrNull()?.takeIf { it.isFinite() && it>0 }
    val doses by produceState<List<Dose>?>(null) { value=withContext(Dispatchers.IO) { store.doses() } }
    val result by produceState<Pair<Double,Long>?>(null,doses,half,goal) {
        value=null
        val known=doses ?: return@produceState
        if(half==null || goal==null) return@produceState
        while(true) {
            value=withContext(Dispatchers.Default) { estimate(known,store.diary.clock.millis(),half,goal) }
            delay(60000)
        }
    }
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        result?.let { (amount,minutes) ->
            Label(tr(R.string.caffeine_now,amount)+" · "+if(minutes==0L) tr(R.string.below_goal)
                else tr(R.string.eta,minutes/60,minutes%60),Role.active,15,true)
        }
        Label(tr(R.string.model_hint),Role.hint,13)
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            Field(tr(R.string.half_life),hours,Modifier.weight(1f),true) { hours=it }
            Field(tr(R.string.mg_target),target,Modifier.weight(1f),true) { target=it }
        }
        if(half==null || goal==null) Label(tr(R.string.check_fields),Role.warning)
        else if(half!=current.caffeineHours || goal!=current.caffeineTarget)
            Action(tr(R.string.save)) { save(half,goal) }
    }
}
