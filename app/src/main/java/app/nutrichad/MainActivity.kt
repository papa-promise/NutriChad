package app.nutrichad

import android.os.Bundle
import android.app.WallpaperManager
import android.content.res.Configuration
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.*
import kotlinx.coroutines.*
import kotlinx.serialization.*
import kotlinx.serialization.json.Json

class MainActivity : ComponentActivity() {
    private var systemColorEpoch by mutableIntStateOf(0)
    private var stopObservingColors: (() -> Unit)? = null

    override fun onStart() {
        super.onStart()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val manager = getSystemService(WallpaperManager::class.java) ?: return
        val listener = WallpaperManager.OnColorsChangedListener { _, _ -> systemColorEpoch++ }
        try {
            manager.addOnColorsChangedListener(listener,Handler(Looper.getMainLooper()))
            stopObservingColors = { manager.removeOnColorsChangedListener(listener) }
        } catch (_: SecurityException) {
            // Foreground/configuration refresh still works if callbacks are restricted.
        } catch (_: UnsupportedOperationException) {
            // Some devices do not expose wallpaper callbacks.
        }
    }

    override fun onStop() {
        stopObservingColors?.invoke()
        stopObservingColors = null
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        systemColorEpoch++
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        systemColorEpoch++
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = (application as NutriApp).store
        (application as NutriApp).apply {
            scheduleToday()
            scheduleEditedNutrition()
        }
        val files = Files(contentResolver,store)
        fun asset(name: String) = assets.open("$name.json").bufferedReader().use { it.readText() }
        val themes = Themes(asset("AMOLED"),asset("Gruvbox"))
        val systemTheme = SystemThemePreference(this)
        setContent { App(store,files,themes,systemTheme,systemColorEpoch) }
    }
}

@Serializable data class Session(val date: String, val page: String = "day", val draft: Draft? = null,
    val edit: Item? = null, val index: Int = -1, val id: String = "", val photo: String? = null,
    val seed: String = "", val tab: Int = 0,val myFood:Boolean=false)
private val sessionSaver = Saver<Session,String>({ Json.encodeToString(it) },{ Json.decodeFromString<Session>(it) })

@Composable internal fun App(
    store: Store, files: Files, themes: Themes, systemTheme: SystemThemePreference, systemColorEpoch: Int, foodLookup:FoodLookup?=null
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val api = (ctx.applicationContext as NutriApp).providers
    val diary = store.diary
    var s by rememberSaveable(stateSaver = sessionSaver) { mutableStateOf(Session(diary.today().toString())) }
    val day = LocalDate.parse(s.date)
    var data by remember { mutableStateOf(ViewData()) }
    var preview by remember { mutableStateOf<String?>(null) }
    var previewSystem by rememberSaveable { mutableStateOf(false) }
    var followsColors by remember(systemTheme) { mutableStateOf(systemTheme.enabled) }
    // Local style preference, deliberately not part of diary exports or backup settings.
    val diaryStyle=remember(ctx.applicationContext) {
        ctx.applicationContext.getSharedPreferences("diary_style",android.content.Context.MODE_PRIVATE)
    }
    var limitFoodTitles by remember(diaryStyle) { mutableStateOf(diaryStyle.getBoolean("limit_food_titles",false)) }
    var repeat by remember { mutableStateOf<Item?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var sharing by rememberSaveable(day) { mutableStateOf<String?>(null) }
    val currentSharing by rememberUpdatedState(sharing)
    var gate by remember { mutableStateOf<ImportGate?>(null) }
    var confirmStop by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Plan?>(null) }
    var deleting by remember { mutableStateOf<SavedFoodDeletion?>(null) }
    var discard by remember { mutableStateOf(false) }
    var seen by rememberSaveable { mutableStateOf(diary.today().toString()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(10000)
            val now=diary.today().toString()
            if (!busy && currentSharing!="ai" && preview==null && !previewSystem && s.page=="day" && now!=seen) {
                if (s.date==seen) s=Session(now)
                seen=now
            }
        }
    }
    val scope = rememberCoroutineScope()
    fun <T> work(task: () -> T, success: (T) -> Unit) {
        if (busy) return
        busy = true
        message = ""
        scope.launch {
            try {
                success(withContext(Dispatchers.IO) {
                    val started=System.nanoTime()
                    try { task() } catch (e: Exception) {
                        runCatching { store.log("operation",started,e.javaClass.simpleName) }
                        throw e
                    }
                })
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
        data = data.copy(rows = emptyList(),revision = "")
        data = withContext(Dispatchers.IO) { store.load(date) }
    }
    fun home() {
        val old = s
        s = Session(old.date)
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
            previewSystem -> previewSystem = false
            preview != null -> preview = null
            s.page=="integrations" && s.draft!=null -> s=s.copy(page="workouts")
            s.page=="workouts" && s.draft!=null -> s=s.copy(page="add")
            s.page == "editor" -> s = s.copy(page = "add",edit = null,myFood=false)
            s.page=="add" && s.draft?.items?.isNotEmpty()==true -> discard=true
            s.page=="themes" -> s=s.copy(page="style")
            s.page in listOf("style","integrations","storage","journal","compact","schedule") -> s = s.copy(page = "settings")
            else -> home()
        }
    }
    fun reload(action: () -> Unit) {
        val date=s.date
        work({ action(); store.load(date) }) { data=it; s=Session(date) }
    }
    fun commit(d: Draft) {
        if (d.items.isEmpty()) { message = ctx.getString(R.string.select_first); return }
        work({ store.confirm(d); store.load(d.day) }) {
            data = it
            home()
            // The user intentionally picked this diary even if midnight passed in Add.
            seen=diary.today().toString()
            s = Session(d.day)
        }
    }
    val photoPicker = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) work({ files.photo(uri) }) { s = s.copy(photo = it) }
    }
    var photoMenu by rememberSaveable { mutableStateOf(false) }
    var capture by rememberSaveable { mutableStateOf<String?>(null) }
    val camera=rememberLauncherForActivityResult(TakePicture()) { success ->
        val path=capture
        capture=null
        if(path!=null) {
            val file=java.io.File(ctx.cacheDir,"camera/$path")
            if(success) work({
                try { files.photo(android.net.Uri.fromFile(file)) } finally { file.delete() }
            }) { s=s.copy(photo=it) } else file.delete()
        }
    }
    val cameraPermission=rememberLauncherForActivityResult(RequestPermission()) { allowed ->
        if(allowed) {
            val name=java.util.UUID.randomUUID().toString()+".jpg"
            val file=java.io.File(ctx.cacheDir,"camera/$name")
            try {
                file.parentFile?.mkdirs()
                capture=name
                camera.launch(androidx.core.content.FileProvider.getUriForFile(ctx,ctx.packageName+".days",file))
            } catch(_:Exception) {
                capture=null
                file.delete()
                message=ctx.getString(R.string.no_camera)
            }
        } else message=ctx.getString(R.string.no_camera)
    }
    val themePicker = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) work({ files.theme(uri).also { themes.resolve(it) } }) { preview = it }
    }
    val output = rememberLauncherForActivityResult(CreateDocument("application/zip")) { uri ->
        if (uri != null) work({ files.export(uri) }) { message = ctx.getString(R.string.saved) }
    }
    val input = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri!=null) {
            val token=ImportGate()
            gate=token
            work({ files.prepare(uri,themes,token) }) { pending=it }
        }
    }
    BackHandler(s.page != "day" || busy) { back() }
    val addState = rememberSaveableStateHolder()
    val draftSearch=remember(s.draft?.id) { DraftSearch() }
    LaunchedEffect(s.draft == null) { if (s.draft == null) addState.removeState("add") }
    val active = data.settings.active ?: themes.black
    val local = remember(active) { themes.resolve(active) }
    // Material You borrows system colors, never the system's light/dark setting.
    val readColors = followsColors || previewSystem || s.page == "themes"
    val dynamic = remember(ctx,active,systemColorEpoch,readColors) {
        if(readColors) readSystemTheme(ctx,local.prefersDarkColors()) else null
    }
    LaunchedEffect(dynamic,previewSystem) { if (dynamic==null && previewSystem) previewSystem=false }
    val useSystem = previewSystem || (preview==null && followsColors)
    val palette = remember(preview,active,useSystem,dynamic) {
        when {
            preview!=null -> themes.resolve(requireNotNull(preview))
            useSystem && dynamic!=null -> themes.resolve(themes.withSystemRoles(active,dynamic))
            else -> local
        }
    }
    val view=androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(view,palette) {
        val window=(view.context as? ComponentActivity)?.window ?: return@LaunchedEffect
        val darkIcons=palette[Role.bg].luminance()>0.18f
        androidx.core.view.WindowCompat.getInsetsController(window,view).apply {
            isAppearanceLightStatusBars=darkIcons
            isAppearanceLightNavigationBars=darkIcons
        }
    }
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme=palette.asMaterialScheme()) {
            deleting?.let { plan ->
                val d=s.draft
                val detail=buildString {
                    if(plan.otherNames.isNotEmpty()) appendLine(ctx.getString(R.string.delete_photo_shared,plan.otherNames.joinToString(", ")))
                    else if(plan.photo!=null) appendLine(ctx.getString(if(plan.keepPhoto) R.string.delete_photo_kept else R.string.delete_photo_unique))
                    append(ctx.getString(R.string.delete_keeps_diary))
                }
                Confirm(ctx.getString(R.string.delete_saved_title,plan.name),detail,tr(R.string.delete),{ deleting=null }) {
                    deleting=null
                    if(d!=null) work({
                        store.deleteSavedFood(plan,d)
                        store.load(d.day)
                    }) { loaded ->
                        data=loaded
                        // Drafts aren't in Room yet; preserve their quantity and original photo snapshot.
                        val items=d.items.map { i -> if(i.snapshot.id==plan.id) i.copy(snapshot=i.snapshot.copy(saved=false,pinned=false)) else i }
                        val changes=d.changes.filterNot { it.id==plan.id }+
                            listOfNotNull(items.lastOrNull { it.snapshot.id==plan.id }?.snapshot)
                        s=s.copy(page="add",draft=d.copy(items=items,changes=changes),edit=null,myFood=false)
                    }
                }
            }
            if(photoMenu) AlertDialog(onDismissRequest={ photoMenu=false },title={ Text(tr(R.string.photo)) },
                text={ Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Action(tr(R.string.pick_image),Modifier.fillMaxWidth()) {
                        photoMenu=false
                        photoPicker.launch(arrayOf("image/*"))
                    }
                    Action(tr(R.string.camera_photo),Modifier.fillMaxWidth()) {
                        photoMenu=false
                        cameraPermission.launch(android.Manifest.permission.CAMERA)
                    }
                } },confirmButton={ TextButton({ photoMenu=false }) { Text(tr(R.string.cancel)) } })
            sharing?.let { format ->
                if(format=="ai") AiRangeShare(day,store) { sharing=null }
                else DayShare(day,data,format) { sharing=null }
            }
            Column(Modifier.fillMaxSize().background(colors[Role.bg]).safeDrawingPadding().imePadding()
                .padding(horizontal = 6.dp, vertical = 2.dp)) {
                if (message.isNotBlank()) Label("$message   ×",Role.warning,14,true,
                    Modifier.fillMaxWidth().clickable { message = "" }.padding(8.dp))
                val draft = s.draft
                val candidate = preview
                when {
                    previewSystem && dynamic != null -> key("system palette") {
                        Preview(tr(R.string.material_you),store,day,data.settings.hideChad,{ previewSystem = false }) {
                            systemTheme.enabled = true
                            followsColors = true
                            previewSystem = false
                        }
                    }
                    candidate != null -> key(candidate) {
                        Preview(themes.parse(candidate).name,store,day,data.settings.hideChad,{ preview = null }) {
                            work({
                                store.changeSettings { current ->
                                    current.copy(themes=(current.themes+candidate).distinct(),active=candidate)
                                }
                                store.load(day.toString())
                            }) { loaded ->
                                systemTheme.enabled = false
                                followsColors = false
                                data = loaded
                                preview = null
                            }
                        }
                    }
                    s.page=="workouts" -> {
                        if(draft!=null) AddHeader(day,true,::back) {
                            if(draft.items.isEmpty()) home() else back()
                        }
                        Workouts(day,data.settings,store,api,::back,
                            { s=s.copy(page="integrations") },{ data=it },draft!=null)
                    }
                    s.page=="report" -> Report(day,data,store,::back,{ hours,target ->
                        work({
                            store.changeSettings { it.copy(caffeineHours=hours,caffeineTarget=target) }
                            store.load(day.toString())
                        }) { data=it }
                    }) { s=Session(it.toString()) }
                    s.page=="schedule" -> Schedule(data.settings,::back) { reload { store.apply(it) } }
                    s.page=="journal" -> Journal(store,data.settings,::back) { updated ->
                        work({ store.apply(updated) }) { data=data.copy(settings=updated) }
                    }
                    s.page=="storage" || s.page=="compact" -> Storage(store,s.page=="compact",day,::back) { action,transform ->
                        reload { store.update(action,transform) }
                    }
                    s.page=="entry" -> {
                        val row=data.rows.find { it.second.id==s.id }
                        if (row==null) Action(tr(R.string.back),click=::back)
                        else EditLine(row,data.settings,::back,{ portion,minute,meal,date,caffeine ->
                            reload { store.edit(row.second,portion,minute,meal,date,caffeine) }
                        },{ val id=s.id; reload { store.update("delete") { it.discard("entry",setOf(id)) } } },
                            { repeat=it })
                    }
                    s.page == "integrations" -> Integrations(day,data,api,store,{ data = it },::back)
                    s.page == "settings" -> Column(Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Action("‹  NutriChad",click = ::back)
                        Label(ctx.getString(R.string.settings),Role.headerText,24,true)
                        Action(tr(R.string.style_menu),Modifier.fillMaxWidth()) { s=s.copy(page="style") }
                        Action(ctx.getString(R.string.integrations),Modifier.fillMaxWidth()) { s = s.copy(page = "integrations") }
                        Goal(data.settings) { updated ->
                            work({ store.apply(updated) }) {
                                data = data.copy(settings = updated)
                                message = ctx.getString(R.string.saved_goal)
                            }
                        }
                        Action(tr(R.string.schedule),Modifier.fillMaxWidth()) { s=s.copy(page="schedule") }
                        Label(ctx.getString(R.string.transfer),Role.headerText,17,true)
                        Action(ctx.getString(R.string.export_zip),Modifier.fillMaxWidth(),true) { output.launch("NutriChad-$day.zip") }
                        Action(ctx.getString(R.string.import_zip),Modifier.fillMaxWidth()) { input.launch(arrayOf("*/*")) }
                        Label(tr(R.string.backup_new),Role.dim)
                        Action(tr(R.string.storage),Modifier.fillMaxWidth()) { s=s.copy(page="storage") }
                        Action(tr(R.string.compress),Modifier.fillMaxWidth()) { s=s.copy(page="compact") }
                        Action(tr(R.string.journal),Modifier.fillMaxWidth()) { s=s.copy(page="journal") }
                    }
                    s.page=="style" -> Column(Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Action(tr(R.string.back_settings),click=::back)
                        Label(tr(R.string.style_menu),Role.headerText,24,true)
                        Action(tr(R.string.theme),Modifier.fillMaxWidth()) { s=s.copy(page="themes") }
                        val hidden=data.settings.hideChad
                        Row(Modifier.fillMaxWidth().background(colors[Role.card],rounded)
                            .clickable {
                                val updated=data.settings.copy(hideChad=!hidden)
                                work({ store.apply(updated) }) { data=data.copy(settings=updated) }
                            }.padding(horizontal=14.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
                            Label(tr(R.string.hide_chad),Role.text,16,true,Modifier.weight(1f))
                            Switch(hidden,onCheckedChange=null)
                        }
                        val limitTitleLabel=tr(R.string.limit_diary_food_titles)
                        Row(Modifier.fillMaxWidth().background(colors[Role.card],rounded)
                            .toggleable(value=limitFoodTitles,role=androidx.compose.ui.semantics.Role.Switch) { enabled ->
                                limitFoodTitles=enabled
                                diaryStyle.edit().putBoolean("limit_food_titles",enabled).apply()
                            }.padding(horizontal=14.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
                            Label(limitTitleLabel,Role.text,16,true,Modifier.weight(1f))
                            Switch(limitFoodTitles,onCheckedChange=null)
                        }
                    }
                    s.page == "themes" -> Column(Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Action("‹  "+tr(R.string.style_menu),click=::back)
                        Label(ctx.getString(R.string.theme),Role.headerText,24,true)
                        (listOf(themes.black,themes.gruvbox)+data.settings.themes).distinct().forEach { theme ->
                            Action(remember(theme) { themes.parse(theme).name },Modifier.fillMaxWidth(),
                                theme == active && !(followsColors && dynamic!=null)) { preview = theme }
                        }
                        if(dynamic!=null) Action(tr(R.string.material_you),Modifier.fillMaxWidth(),followsColors) {
                            previewSystem = true
                        }
                        Action(ctx.getString(R.string.import_json),Modifier.fillMaxWidth()) { themePicker.launch(arrayOf("*/*")) }
                    }
                    s.page == "calendar" -> Calendar(day,data.days,{ s = Session(it.toString()) },::back)
                    draft != null && s.page == "editor" -> Editor(s.edit,s.id,store,s.photo,
                        { photoMenu=true },::back,s.seed,{s=s.copy(photo=null)},data.settings,draft.meal,editing=s.index>=0,
                        deleteSaved=if(!s.myFood) null else ({
                            work({ store.deletionPlan(s.id) }) { deleting=it }
                        })) { item,changed,only ->
                        val list = draft.items.toMutableList()
                        if (s.index < 0) list.add(item) else list[s.index] = item
                        val current = (data.products + draft.changes).lastOrNull { it.id == s.id }
                        val updated = if (changed && current != null) {
                            item.copy(snapshot = item.snapshot.copy(revision = current.revision+1))
                        } else item
                        list[if (s.index < 0) list.lastIndex else s.index] = updated
                        val changes = if (changed || current == null) draft.changes.filterNot { it.id == s.id }+updated.snapshot else draft.changes
                        if (only) {
                            work({ store.saveProduct(updated.snapshot); store.load(draft.day) }) {
                                data=it
                                s=s.copy(page="add",draft=draft.copy(changes=draft.changes.filterNot { it.id==updated.snapshot.id }),edit=null,myFood=false)
                            }
                        } else s = s.copy(page = "add",draft = draft.copy(items = list,changes = changes),edit = null,myFood=false)
                    }
                    draft != null -> addState.SaveableStateProvider("add") { Add(draft,data.products,emptyList(),store,{ s = s.copy(draft = it) },{ item,i ->
                        if (item?.snapshot?.compressed==true) {
                            if (i<0) s=s.copy(draft=draft.copy(items=draft.items+item))
                        } else if (item != null && item.snapshot.id.isEmpty()) {
                            val id = diary.id()
                            s = s.copy(page = "editor",seed="",edit=item.copy(snapshot=item.snapshot.copy(id=id)),index=-1,id=id,photo=null)
                        } else s = s.copy(page = "editor",seed="",edit = item,index = i,id = item?.snapshot?.id ?: diary.id(),
                            photo = item?.snapshot?.photoId)
                    },{ commit(draft) },::back,foodLookup ?: api,s.tab,data.settings,{s=s.copy(page="workouts")},saveRemote={ product ->
                        work({ store.saveProduct(product); store.load(draft.day) }) { data=it }
                    },draftSearch=draftSearch,openMyFood={ item ->
                        s=s.copy(page="editor",seed="",edit=item,index=-1,id=item.snapshot.id,photo=item.snapshot.photoId,myFood=true)
                    }) { seed ->
                        s=s.copy(page="editor",edit=null,photo=null,index=-1,id=diary.id(),seed=seed,myFood=false)
                    } }
                    else -> Day(day,data,{ s = Session(it.toString()) },
                        { s = s.copy(page = "settings") },{ s = s.copy(page = "calendar") },
                        { s = Session(s.date,"add",diary.open(day)) },{ percent ->
                            work({ store.displayMode(percent) }) { data = data.copy(settings = it) }
                        },{ page ->
                            when(page) {
                                "json","txt","png","ai" -> sharing=page
                                "search" -> s=Session(s.date,"add",diary.open(day),tab=1)
                                else -> s=s.copy(page=page)
                            }
                        },{ mode ->
                            val updated=data.settings.copy(grouping=mode)
                            work({ store.apply(updated) }) { data=data.copy(settings=updated) }
                        },{ entry -> s=s.copy(page="entry",id=entry.id) },sync=api.connected("icu"),animateChad=sharing==null,limitFoodTitles=limitFoodTitles,delete={ entry ->
                            reload { store.update("delete") { it.discard("entry",setOf(entry.id)) } }
                        }) { item -> commit(diary.open(day).copy(items=listOf(item))) }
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
                            NutrientLine(item)
                            Action(ctx.getString(R.string.repeat_food)) { repeat = null; commit(diary.open(day).copy(items = listOf(item))) }
                        }
                    } },confirmButton = { TextButton({ repeat = null }) { Text(ctx.getString(R.string.close)) } })
            }
            if (discard) Confirm(tr(R.string.discard),tr(R.string.discard_hint),tr(R.string.discard_yes),{ discard=false }) {
                discard=false; home()
            }
            pending?.let { plan ->
                Confirm(tr(R.string.import_title),
                    tr(R.string.merge_info,plan.added,plan.overlaps,plan.products,plan.missing,plan.blocked,plan.deleted)+"\n\n"+tr(R.string.merge_hint),
                    tr(R.string.restore),{ pending=null; plan.file.delete() }) {
                    pending=null
                    val token=ImportGate()
                    gate=token
                    work({
                        try { store.publish(plan,token::commit) to store.load(s.date) }
                        finally { plan.file.delete() }
                    }) {
                        data=it.second
                        s=Session(s.date)
                        message=ctx.getString(R.string.restored,it.first)
                    }
                }
            }
            if (confirmStop) AlertDialog(onDismissRequest = { confirmStop = false },title = { Text(ctx.getString(R.string.stop_import)) },
                confirmButton = { TextButton({ gate?.cancel(); confirmStop = false }) { Text(ctx.getString(R.string.abort)) } },
                dismissButton = { TextButton({ confirmStop = false }) { Text(ctx.getString(R.string.resume)) } })
        }
    }
}

@Composable internal fun DiaryTopBar(day:LocalDate,pick:(LocalDate)->Unit,calendar:()->Unit,
                                  leading:@Composable ()->Unit,trailing:@Composable ()->Unit) {
    // Equal outer slots keep the date and arrows centered, including when sync is disconnected.
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.width(42.dp),contentAlignment=Alignment.Center) { leading() }
        Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically) {
            DiaryChevron(next=false,description=tr(R.string.prev_day)) { pick(day.minusDays(1)) }
            val full=day.label("EE, d MMMM")
            BoxWithConstraints(Modifier.weight(1f).heightIn(min=42.dp)
                .clickable(onClickLabel=tr(R.string.open_calendar),onClick=calendar)
                .semantics { text=AnnotatedString(full) },contentAlignment=Alignment.Center) {
                val style=LocalTextStyle.current.copy(fontSize=16.sp,lineHeight=19.sp,fontWeight=FontWeight.Bold)
                val measure=rememberTextMeasurer()
                val density=androidx.compose.ui.platform.LocalDensity.current
                val available=with(density) { (maxWidth-23.dp).roundToPx() }
                val longFits=measure.measure(full,style=style,softWrap=false,maxLines=1).size.width<=available
                val short=day.label("EE, d MMM")
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    Glyph.calendar.draw(Role.dim,17)
                    Text(if(longFits) full else short,Modifier.clearAndSetSemantics {},
                        color=colors[Role.headerText],style=style,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
            }
            DiaryChevron(next=true,description=tr(R.string.next_day)) { pick(day.plusDays(1)) }
        }
        Box(Modifier.width(42.dp),contentAlignment=Alignment.Center) { trailing() }
    }
}

@Composable private fun DiaryChevron(next:Boolean,description:String,click:()->Unit) {
    val ink=colors[Role.active]
    Box(Modifier.size(42.dp).semantics {
        contentDescription=description
        text=AnnotatedString(if(next) "›" else "‹")
    }.clickable(role=androidx.compose.ui.semantics.Role.Button,onClick=click),contentAlignment=Alignment.Center) {
        // A drawn chevron centers its ink, unlike the descent of the font glyph.
        Canvas(Modifier.size(5.dp,8.5.dp)) {
            val stroke=1.8.dp.toPx()
            val outer=if(next) stroke/2 else size.width-stroke/2
            val inner=size.width-outer
            val tip=Offset(inner,center.y)
            drawLine(ink,Offset(outer,stroke/2),tip,stroke,StrokeCap.Round)
            drawLine(ink,tip,Offset(outer,size.height-stroke/2),stroke,StrokeCap.Round)
        }
    }
}

@Composable fun Day(day: LocalDate, data: ViewData, pick: (LocalDate) -> Unit,
                    settings: () -> Unit, calendar: () -> Unit, add: () -> Unit,
                    toggle: (Boolean) -> Unit,
                    navigate: (String) -> Unit, mode: (Int) -> Unit, edit: (Entry) -> Unit, sync:Boolean=false,animateChad:Boolean=false, delete:(Entry)->Unit={}, limitFoodTitles:Boolean=false, use: (Item) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val rows=remember(data.rows,data.settings.starts) { data.rows.inDiaryOrder(data.settings) }
    val current=data.settings
    var menu by remember { mutableStateOf(false) }
    var formats by remember { mutableStateOf(false) }
    Column(Modifier.pointerInput(day) {
        var distance=0f
        detectHorizontalDragGestures(onDragStart={distance=0f},onDragEnd={
            if (kotlin.math.abs(distance)>45.dp.toPx()) pick(day.plusDays(if (distance<0) 1 else -1))
        }) { _,dx -> distance+=dx }
    }) {
        DiaryTopBar(day,pick,calendar,leading={
            if(sync) {
                val app=ctx.applicationContext as NutriApp
                DiarySyncToolbar(day,data.revision,app.store,app.providers)
            }
        }) {
            Box {
                HeaderButton("⋯",description=tr(R.string.day_menu)) { menu=true }
                DropdownMenu(menu,{menu=false},shape=rounded,containerColor=colors[Role.card]) {
                    @Composable fun option(name:String,glyph:Glyph?=null,click:()->Unit) {
                        DropdownMenuItem({ Text(name,color=colors[if(glyph==Glyph.pct) Role.energy else Role.text]) },{ menu=false; click() },leadingIcon=glyph?.let { { it.draw(Role.dim) } })
                    }
                    option(tr(R.string.stats_title),Glyph.stats) { navigate("report") }
                    option(tr(R.string.groups),Glyph.meals) { navigate("schedule") }
                    Box(Modifier.width(280.dp).padding(horizontal=8.dp)) { GroupModes(current.grouping,mode={ menu=false; mode(it) }) }
                    HorizontalDivider(color=colors[Role.line])
                    option(tr(R.string.goal_progress)+" · "+tr(if(current.showPercent) R.string.amount_mode else R.string.percent_mode),Glyph.pct) { toggle(!current.showPercent) }
                    option(tr(R.string.settings),Glyph.gear,settings)
                    HorizontalDivider(color=colors[Role.line])
                    option(tr(R.string.share_action)) { formats=true }
                }
                DropdownMenu(formats,{formats=false},shape=rounded,containerColor=colors[Role.card]) {
                    DropdownMenuItem({ Label("‹  "+tr(R.string.share_action),Role.active,15,true) },
                        { formats=false; menu=true })
                    HorizontalDivider(color=colors[Role.line])
                    listOf("JSON" to "json","TXT" to "txt","IMG" to "png").forEach { (label,format) ->
                        DropdownMenuItem({ Label("$label · $day",Role.text,15,true) },
                            { formats=false; navigate(format) })
                    }
                    HorizontalDivider(color=colors[Role.line])
                    DropdownMenuItem({ Label("AI",Role.text,15,true) },{ formats=false; navigate("ai") },
                        leadingIcon={ Glyph.calendar.draw(Role.dim) })
                }
            }
        }
        Summary(rows,current,day.toString(),toggle) { navigate("workouts") }
        val names=ctx.meals(current)+tr(R.string.free)
        val groups=remember(rows,current) { rows.groupBy { it.group(current) }.toSortedMap() }
        val photoColumn=remember(rows) { rows.any { it.second.item.snapshot.photoId!=null } }
        DiaryCells(null,photoColumn=photoColumn) { Label(tr(R.string.product_column),Role.dim,13,true) }
        val visible=!current.hideChad
        key(day) {
            val list=rememberLazyListState()
            val surface=colors.foodSurface(visible)
            val compact=androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp<700
            val addHeight=if(compact) 48.dp else 56.dp
            val addInset=if(compact) 6.dp else 12.dp
            val mealGap=if(compact) 4.dp else 8.dp
            val firstGroup=groups.keys.firstOrNull()
            val grouped=current.grouping!=0
            val divider=colors[Role.divider]
            // Paint the card surfaces below the moving layer and all content above it.
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().drawBehind {
                val gap=diaryGap.roundToPx()
                val radius=CornerRadius(diaryRadius.toPx())
                for(row in list.layoutInfo.visibleItemsInfo) {
                    val top=row.offset.toFloat()
                    val height=(row.size-gap).toFloat()
                    when(row.contentType) {
                        "food" -> if(height>0f) drawRoundRect(surface,Offset(0f,top),Size(size.width,height),radius)
                        "meal-food" -> drawRect(surface,Offset(0f,top),Size(size.width,row.size.toFloat()))
                        "meal-last" -> if(height>0f) clipRect(top=top,bottom=top+height) {
                            drawRoundRect(surface,Offset(0f,top-radius.y),
                                Size(size.width,height+radius.y),radius)
                        }
                        "meal-heading" -> {
                            // The opaque tinted heading draws its own top corners. Join its
                            // existing trailing space to the body without another divider.
                            val join=mealGap.roundToPx().toFloat()
                            drawRect(surface,Offset(0f,top+row.size-join),Size(size.width,join))
                        }
                    }
                }
            }) {
                if(visible) DiaryPortrait(animateChad && !menu && !formats,rows.isEmpty())
                LazyColumn(Modifier.fillMaxSize(),state=list,
                    contentPadding=PaddingValues(bottom=addHeight+addInset+mealGap)) {
                    if(rows.isEmpty()) item { Label(tr(R.string.empty_day),Role.dim,15) }
                    groups.forEach { (i,group) ->
                        if(grouped) item(key="meal:$i",contentType="meal-heading") {
                            Spacer(Modifier.height(if(i==firstGroup) 2.dp else mealGap))
                            DiaryCells(remember(group) { group.map { it.second.item } },watermark=visible,
                                photoColumn=photoColumn,groupHeader=true) {
                                listOf(Glyph.morning,Glyph.noon,Glyph.evening).getOrNull(i)?.let {
                                    it.draw(Role.dim,15)
                                    Spacer(Modifier.width(4.dp))
                                }
                                Label(names[i],Role.protein,13,true,Modifier.weight(1f))
                            }
                            Spacer(Modifier.height(mealGap))
                        }
                        itemsIndexed(group,key={_,row -> row.second.id},contentType={index,_ ->
                            when {
                                !grouped -> "food"
                                index==group.lastIndex -> "meal-last"
                                else -> "meal-food"
                            }
                        }) { index,row ->
                            val item=row.second.item
                            val groupEnd=grouped && index==group.lastIndex
                            val separator=grouped && !groupEnd
                            val join=if(separator) Modifier.drawBehind {
                                val stroke=1.dp.roundToPx().toFloat()
                                val inset=diaryContentInset.roundToPx().toFloat()
                                val top=size.height-diaryGap.roundToPx()+
                                    ((diaryGap.roundToPx()-stroke)/2f).toInt()
                                drawRect(divider,Offset(inset,top),Size((size.width-2*inset).coerceAtLeast(0f),stroke))
                            } else Modifier
                            Box(join.fillMaxWidth()) {
                                DiaryLine(item,row.time().toLocalTime().toString().take(5),
                                    {edit(row.second)},{use(item)},{delete(row.second)},photoColumn,
                                    limitTitle=limitFoodTitles,grouped=grouped,groupEnd=groupEnd)
                            }
                        }
                    }
                }
                val title=tr(R.string.add)
                val pill=androidx.compose.foundation.shape.CircleShape
                Box(Modifier.align(Alignment.BottomCenter).padding(bottom=addInset)
                    .size(114.dp,addHeight).shadow(6.dp,pill).clip(pill)
                    .background(colors[Role.button]).clickable(onClickLabel=title,onClick=add)
                    .semantics { contentDescription=title },contentAlignment=Alignment.Center) {
                    Glyph.add.draw(Role.buttonText,34)
                }
            }
        }
    }
}

@Composable fun ColumnScope.Preview(name: String,store: Store,day: LocalDate,hideChad:Boolean,cancel: () -> Unit,apply: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var page by remember { mutableStateOf(0) }
    var date by remember { mutableStateOf(day) }
    val product = remember(ctx) { Product("sample",ctx.getString(R.string.pear),Portion(number("100"),"г"),
        Nutrients(number("57"),number("0.4"),number("0.1"),number("15"))) }
    var draft by remember { mutableStateOf(store.diary.open(date)) }
    var demoSettings by remember { mutableStateOf(Settings(hideChad=hideChad,goal = 2250,proteinGoal = 150*SCALE,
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
                { date = it },cancel,{ page = 2 },{ page = 1 },{ demoSettings = demoSettings.copy(showPercent = it) },{page=1},{demoSettings=demoSettings.copy(grouping=it)},{page=1}) { page = 1 }
            1 -> Add(draft,listOf(product),sample.second.map { sample.first.diaryDay to it.item },store,{ draft = it },{ item,_ ->
                draft = draft.copy(items = draft.items+(item ?: Item(product)))
            },{ page = 0 },{ page = 0 })
            else -> Calendar(date,listOf(day.toString()),{ date = it; page = 0 },{ page = 0 })
        }
    }
    Row(Modifier.padding(top = 8.dp),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Action(ctx.getString(R.string.cancel),Modifier.weight(1f),click = cancel)
        Action(ctx.getString(R.string.apply_theme),Modifier.weight(1f),true,click=apply)
    }
}
