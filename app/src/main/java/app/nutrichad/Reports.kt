package app.nutrichad

import android.content.Context
import android.content.Intent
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

fun shareDay(ctx: Context,day: LocalDate,data: ViewData,json: Boolean) {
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
        appendLine("NutriChad · $day")
        rows.forEach { row ->
            val item=row.second.item
            appendLine("${row.time()} · ${item.snapshot.name} · ${item.portion.amount.raw()} ${ctx.unitName(item.portion.unit)} · ${listOf(item).total(0)} kcal")
        }
        fields.forEachIndexed { i,k -> if (items.any { it.value(i)!=null }) appendLine("$k · ${ctx.localized(items.total(i))}") }
    }
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        type=if (json) "application/json" else "text/plain"
        putExtra(Intent.EXTRA_TEXT,content)
    },ctx.getString(R.string.share)))
}

@Composable fun Report(day: LocalDate,data: ViewData,store: Store,back: () -> Unit,pick: (LocalDate) -> Unit) {
    val ctx=LocalContext.current
    val week by produceState<Map<LocalDate,List<Item>>>(emptyMap(),day) {
        value=withContext(Dispatchers.IO) { (6 downTo 0).associate { n ->
            val d=day.minusDays(n.toLong())
            d to store.load(d.toString()).rows.map { it.second.item }
        } }
    }
    val max=week.values.maxOfOrNull { rows -> rows.mapNotNull { it.value(0) }.sumOf { it } }?.toFloat()?.coerceAtLeast(1f) ?: 1f
    Panel(tr(R.string.report),back) {
        week.forEach { (d,items) ->
            Column(Modifier.fillMaxWidth().clickable { pick(d) }.padding(vertical=5.dp)) {
                Label(d.label("EEE dd.MM")+"     "+ctx.localized(items.total(0))+" kcal",if (day==d) Role.energy else Role.text)
                LinearProgressIndicator(progress={ items.mapNotNull { it.value(0) }.sumOf { it }.toFloat()/max },
                    modifier=Modifier.fillMaxWidth(),color=colors[Role.energy],trackColor=colors[Role.track])
            }
        }
        val items=data.rows.map { it.second.item }
        Label(day.toString(),Role.headerText,17,true)
        val fields=listOf(tr(R.string.kcal),tr(R.string.protein_g),tr(R.string.fat_g),tr(R.string.carbs_g))+ctx.resources.getStringArray(R.array.extra_names)
        fields.forEachIndexed { i,label ->
            if (i<4 || items.any { it.value(i)!=null }) Label("$label · "+ctx.localized(items.total(i)))
        }
        if (fields.indices.any { items.total(it).endsWith("*") }) Label(tr(R.string.partial),Role.warning,12)
        Label(tr(R.string.share),Role.headerText,16,true)
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            Action(tr(R.string.text_day),Modifier.weight(1f)) { shareDay(ctx,day,data,false) }
            Action("JSON",Modifier.weight(1f)) { shareDay(ctx,day,data,true) }
        }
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
