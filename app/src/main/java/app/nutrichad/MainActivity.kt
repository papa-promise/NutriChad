package app.nutrichad

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import java.time.*
import kotlinx.coroutines.*
import kotlinx.serialization.*
import kotlinx.serialization.json.Json

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = (application as NutriApp).store
        val files = Files(contentResolver,store)
        fun asset(name: String) = assets.open("$name.json").bufferedReader().use { it.readText() }
        val themes = Themes(asset("AMOLED"),asset("Gruvbox"))
        setContent { App(store,files,themes) }
    }
}

@Serializable data class Session(val date: String, val page: String = "day", val draft: Draft? = null,
    val edit: Item? = null, val index: Int = -1, val id: String = "", val photo: String? = null,
    val undo: String? = null)
private val sessionSaver = Saver<Session,String>({ Json.encodeToString(it) },{ Json.decodeFromString<Session>(it) })

@Composable fun App(store: Store, files: Files, themes: Themes) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val api = (ctx.applicationContext as NutriApp).providers
    val diary = store.diary
    var s by rememberSaveable(stateSaver = sessionSaver) { mutableStateOf(Session(diary.today().toString())) }
    val day = LocalDate.parse(s.date)
    var data by remember { mutableStateOf(ViewData()) }
    var preview by remember { mutableStateOf<String?>(null) }
    var repeat by remember { mutableStateOf<Item?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var gate by remember { mutableStateOf<ImportGate?>(null) }
    var confirmStop by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<android.net.Uri?>(null) }
    var history by remember { mutableStateOf(emptyList<Entry>()) }
    val scope = rememberCoroutineScope()
    fun <T> work(task: () -> T, success: (T) -> Unit) {
        if (busy) return
        busy = true
        message = ""
        scope.launch {
            try {
                success(withContext(Dispatchers.IO) { task() })
            } catch (e: Exception) {
                message = when (e) {
                    is SerializationException -> ctx.getString(R.string.bad_json)
                    is IllegalStateException -> ctx.problem(e, R.string.failed)
                    is IllegalArgumentException -> ctx.problem(e, R.string.invalid)
                    else -> ctx.getString(R.string.io_error, e.javaClass.simpleName)
                }
            } finally { gate = null; confirmStop = false; busy = false }
        }
    }
    LaunchedEffect(s.date) {
        val date = s.date
        data = data.copy(rows = emptyList())
        data = withContext(Dispatchers.IO) { store.load(date) }
    }
    LaunchedEffect(s.draft?.id) {
        if (s.draft != null) history = withContext(Dispatchers.IO) { store.history() }
    }
    fun home() {
        val old = s
        s = Session(old.date,undo = old.undo)
        scope.launch(Dispatchers.IO) {
            (old.draft?.items.orEmpty().mapNotNull { it.snapshot.photoId } + listOfNotNull(old.photo))
                .distinct().forEach { store.temp(it).delete() }
        }
    }
    fun back() {
        message = ""
        when {
            gate != null -> confirmStop = true
            busy -> Unit
            preview != null -> preview = null
            s.page == "editor" -> s = s.copy(page = "add",edit = null)
            s.page in listOf("themes","integrations") -> s = s.copy(page = "settings")
            else -> home()
        }
    }
    fun commit(d: Draft) {
        if (d.items.isEmpty()) { message = ctx.getString(R.string.select_first); return }
        work({ store.confirm(d); store.load(d.day) }) {
            data = it
            home()
            s = Session(d.day,undo = d.id)
        }
    }
    fun undo(id: String) {
        val rows = data.rows.filter { it.first.id == id }.map { it.second.item }
        work({ store.undo(id); store.load(s.date) }) {
            data = it
            s = if (rows.size > 1) Session(s.date,"add",diary.open(day).copy(items = rows)) else Session(s.date)
        }
    }
    val photoPicker = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) work({ files.photo(uri) }) { s = s.copy(photo = it) }
    }
    val themePicker = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) work({ files.theme(uri).also { themes.resolve(it) } }) { preview = it }
    }
    val output = rememberLauncherForActivityResult(CreateDocument("application/zip")) { uri ->
        if (uri != null) work({ files.export(uri) }) { message = ctx.getString(R.string.saved) }
    }
    val input = rememberLauncherForActivityResult(OpenDocument()) { pending = it }
    BackHandler(s.page != "day" || busy) { back() }
    val addState = rememberSaveableStateHolder()
    LaunchedEffect(s.draft == null) { if (s.draft == null) addState.removeState("add") }
    val active = preview ?: data.settings.active ?: themes.black
    val palette = remember(active) { themes.resolve(active) }
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = darkColorScheme(primary = colors[Role.a],onPrimary = colors[Role.ink],
            background = colors[Role.bg],surface = colors[Role.dialog],onSurface = colors[Role.dialogText],
            onSurfaceVariant = colors[Role.dim],error = colors[Role.danger])) {
            Column(Modifier.fillMaxSize().background(colors[Role.bg]).safeDrawingPadding().imePadding()
                .padding(horizontal = 10.dp, vertical = 6.dp)) {
                if (message.isNotBlank()) Label("$message   ×",Role.warning,14,true,
                    Modifier.fillMaxWidth().clickable { message = "" }.padding(8.dp))
                val draft = s.draft
                val candidate = preview
                when {
                    candidate != null -> key(candidate) {
                        Preview(themes.parse(candidate).name,store,day,{ preview = null }) {
                            val settings = data.settings.copy(themes = (data.settings.themes+candidate).distinct(),active = candidate)
                            work({ store.apply(settings) }) { data = data.copy(settings = settings); preview = null }
                        }
                    }
                    s.page == "integrations" -> Integrations(day,data,api,store,{ data = it },::back)
                    s.page == "settings" -> Column(Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Action("‹  NutriChad",click = ::back)
                        Label(ctx.getString(R.string.settings),Role.headerText,24,true)
                        Action(ctx.getString(R.string.theme),Modifier.fillMaxWidth()) { s = s.copy(page = "themes") }
                        Action(ctx.getString(R.string.integrations),Modifier.fillMaxWidth()) { s = s.copy(page = "integrations") }
                        Goal(data.settings) { updated ->
                            work({ store.apply(updated) }) {
                                data = data.copy(settings = updated)
                                message = ctx.getString(R.string.saved_goal)
                            }
                        }
                        Label(ctx.getString(R.string.transfer),Role.headerText,17,true)
                        Action(ctx.getString(R.string.export_zip),Modifier.fillMaxWidth(),true) { output.launch("NutriChad-$day.zip") }
                        Action(ctx.getString(R.string.import_zip),Modifier.fillMaxWidth()) { input.launch(arrayOf("*/*")) }
                        Label(ctx.getString(R.string.backup_hint),Role.dim)
                    }
                    s.page == "themes" -> Column(Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Action(ctx.getString(R.string.back_settings),click = ::back)
                        Label(ctx.getString(R.string.theme),Role.headerText,24,true)
                        (listOf(themes.black,themes.gruvbox)+data.settings.themes).distinct().forEach { theme ->
                            Action(remember(theme) { themes.parse(theme).name },Modifier.fillMaxWidth(),theme == active) { preview = theme }
                        }
                        Action(ctx.getString(R.string.import_json),Modifier.fillMaxWidth()) { themePicker.launch(arrayOf("*/*")) }
                    }
                    s.page == "calendar" -> Calendar(day,data.days,{ s = Session(it.toString()) },::back)
                    draft != null && s.page == "editor" -> Editor(s.edit,s.id,store,s.photo,
                        { photoPicker.launch(arrayOf("image/*")) },::back) { item,changed ->
                        val list = draft.items.toMutableList()
                        if (s.index < 0) list.add(item) else list[s.index] = item
                        val current = (data.products + draft.changes).lastOrNull { it.id == s.id }
                        val updated = if (changed && current != null) {
                            item.copy(snapshot = item.snapshot.copy(revision = current.revision+1))
                        } else item
                        list[if (s.index < 0) list.lastIndex else s.index] = updated
                        val changes = if (changed) draft.changes.filterNot { it.id == s.id }+updated.snapshot else draft.changes
                        s = s.copy(page = "add",draft = draft.copy(items = list,changes = changes),edit = null)
                    }
                    draft != null -> addState.SaveableStateProvider("add") { Add(draft,data.products,history,store,{ s = s.copy(draft = it) },{ item,i ->
                        s = s.copy(page = "editor",edit = item,index = i,id = item?.snapshot?.id ?: diary.id(),
                            photo = item?.snapshot?.photoId)
                    },{ commit(draft) },::back,api) }
                    else -> Day(day,data,s.undo,{ s = Session(it.toString()) },
                        { s = s.copy(page = "settings") },{ s = s.copy(page = "calendar") },
                        { s = Session(s.date,"add",diary.open(day)) },::undo,{ percent ->
                            work({ store.displayMode(percent) }) { data = data.copy(settings = it) }
                        }) { item,quick ->
                        val p = data.products.firstOrNull { it.id == item.snapshot.id }
                        if (!quick || (p != null && p.revision != item.snapshot.revision)) repeat = item
                        else commit(diary.open(day).copy(items = listOf(item)))
                    }
                }
            }
            if (busy) AlertDialog(
                onDismissRequest = { if (gate != null) confirmStop = true },
                title = { Text(if (gate == null) ctx.getString(R.string.saving) else ctx.getString(R.string.importing)) },
                text = { LinearProgressIndicator(Modifier.fillMaxWidth()) },
                confirmButton = { if (gate != null) TextButton({ confirmStop = true }) { Text(ctx.getString(R.string.stop)) } }
            )
            repeat?.let { old ->
                val latest = data.products.first { it.id == old.snapshot.id }
                AlertDialog(onDismissRequest = { repeat = null },title = { Text(old.snapshot.name) },
                    text = { Column {
                        PhotoView(old.snapshot.photoId,store)
                        listOf(old,Item(latest)).distinctBy { it.snapshot.revision }.forEachIndexed { i,item ->
                            val desc = if (i == 0) ctx.getString(R.string.original) else ctx.getString(R.string.current)
                            Label("$desc · ${ctx.localized(item.portion.amount.raw())} ${ctx.unitName(item.portion.unit)}")
                            Label((0..3).joinToString(" / ") { ctx.localized(listOf(item).total(it)) },Role.energy)
                            Action(ctx.getString(R.string.repeat_food)) { repeat = null; commit(diary.open(day).copy(items = listOf(item))) }
                        }
                    } },confirmButton = { TextButton({ repeat = null }) { Text(ctx.getString(R.string.close)) } })
            }
            pending?.let { uri ->
                AlertDialog(onDismissRequest = { pending = null },title = { Text(ctx.getString(R.string.import_title)) },
                    text = { Text(ctx.getString(R.string.confirm_import)) },
                    dismissButton = { TextButton({ pending = null }) { Text(ctx.getString(R.string.cancel)) } },
                    confirmButton = { TextButton({
                        pending = null
                        val token = ImportGate()
                        gate = token
                        work({ files.restore(uri,themes,token) to store.load(s.date) }) {
                            data = it.second
                            message = ctx.getString(R.string.restored, it.first)
                        }
                    }) { Text(ctx.getString(R.string.restore)) } })
            }
            if (confirmStop) AlertDialog(onDismissRequest = { confirmStop = false },title = { Text(ctx.getString(R.string.stop_import)) },
                confirmButton = { TextButton({ gate?.cancel(); confirmStop = false }) { Text(ctx.getString(R.string.abort)) } },
                dismissButton = { TextButton({ confirmStop = false }) { Text(ctx.getString(R.string.resume)) } })
        }
    }
}

@Composable fun Day(day: LocalDate, data: ViewData, undoId: String?, pick: (LocalDate) -> Unit,
                    settings: () -> Unit, calendar: () -> Unit, add: () -> Unit,
                    undo: (String) -> Unit, toggle: (Boolean) -> Unit, use: (Item,Boolean) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().background(colors[Role.headerBg]),verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Action("⋯",click = settings)
            Action(day.label("LLLL yyyy")+" ▾",Modifier.weight(1f),click = calendar)
            Action("‹") { pick(day.minusWeeks(1)) }
            Action("›") { pick(day.plusWeeks(1)) }
        }
        Week(day,data.days,pick)
        val rows = data.rows
        LazyColumn(Modifier.weight(1f)) {
            item { Summary(remember(rows) { rows.map { it.second.item } },data.settings,day.toString(),toggle) }
            val workouts = data.settings.workouts.filter { it.date == day.toString() }
            if (workouts.isNotEmpty()) item {
                Label(ctx.getString(R.string.workout_summary,workouts.size,workouts.sumOf { it.extra.toLong() }),Role.workout,12)
            }
            if (rows.isEmpty()) item {
                Spacer(Modifier.height(32.dp))
                Label(ctx.getString(R.string.empty_day),Role.dim,15)
            }
            items(rows,key = { it.second.id }) { (b,e) ->
                val time = OffsetDateTime.parse(b.iso).toLocalTime().toString().take(5)
                FoodRow(e.item,time,"+",{ use(e.item,false) },{ use(e.item,true) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (undoId != null) Action(ctx.getString(R.string.undo)) { undo(undoId) }
            Action(ctx.getString(R.string.add),Modifier.weight(1f),true,add)
        }
    }
}

@Composable fun ColumnScope.Preview(name: String,store: Store,day: LocalDate,cancel: () -> Unit,apply: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var page by remember { mutableStateOf(0) }
    var date by remember { mutableStateOf(day) }
    val product = remember(ctx) { Product("sample",ctx.getString(R.string.pear),Portion(number("100"),"г"),
        Nutrients(number("57"),number("0.4"),number("0.1"),number("15"))) }
    var draft by remember { mutableStateOf(store.diary.open(date)) }
    var demoSettings by remember { mutableStateOf(Settings(goal = 2250,proteinGoal = 150*SCALE,
        fatGoal = 75*SCALE,carbsGoal = 300*SCALE)) }
    val sample = remember { store.diary.confirm(draft.copy(items = listOf(Item(product)))) }
    BackHandler { cancel() }
    Label(name,Role.headerText,17,true)
    val colorsForContrast = colors
    fun contrast(a: Role,b: Role): Float {
        val x = colorsForContrast[a].luminance()
        val y = colorsForContrast[b].luminance()
        return (maxOf(x,y)+0.05f)/(minOf(x,y)+0.05f)
    }
    if (contrast(Role.text,Role.bg) < 4.5f || contrast(Role.buttonText,Role.button) < 4.5f)
        Label(ctx.getString(R.string.contrast),Role.warning)
    Column(Modifier.weight(1f)) {
        when (page) {
            0 -> Day(date,ViewData(listOf(product),listOf(sample.first to sample.second.first()),listOf(day.toString()),demoSettings),
                null,{ date = it },cancel,{ page = 2 },{ page = 1 },{},{ demoSettings = demoSettings.copy(showPercent = it) }) { _,_ -> page = 1 }
            1 -> Add(draft,listOf(product),sample.second,store,{ draft = it },{ item,_ ->
                draft = draft.copy(items = draft.items+(item ?: Item(product)))
            },{ page = 0 },{ page = 0 })
            else -> Calendar(date,listOf(day.toString()),{ date = it; page = 0 },{ page = 0 })
        }
    }
    Row(Modifier.padding(top = 6.dp),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Action(ctx.getString(R.string.cancel),Modifier.weight(1f),click = cancel)
        Action(ctx.getString(R.string.apply_theme),Modifier.weight(1f),true,apply)
    }
}
