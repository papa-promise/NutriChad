package app.nutrichad

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role as UiRole
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.ui.res.stringResource as tr
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions

@Composable private fun CodeScanner(read:(String)->Unit) {
    val prompt=tr(R.string.scan)
    val ctx=androidx.compose.ui.platform.LocalContext.current
    val scanner=rememberLauncherForActivityResult(ScanContract()) { result ->
        val code=result.contents?.takeIf(::isGtin)
        if(code==null) android.widget.Toast.makeText(ctx,R.string.scan_failed,android.widget.Toast.LENGTH_SHORT).show()
        else code.let {
            read(if(result.formatName=="UPC_E") com.google.zxing.oned.UPCEReader.convertUPCEtoUPCA(it) else it)
        }
    }
    ScanButton {
        scanner.launch(ScanOptions().setDesiredBarcodeFormats("EAN_8","EAN_13","UPC_A","UPC_E")
            .setPrompt(prompt).setBeepEnabled(false).setOrientationLocked(false))
    }
}

@Composable private fun ScanButton(open:()->Unit) {
    val label=tr(R.string.scan)
    val ink=colors[Role.active]
    Box(Modifier.padding(top=8.dp).size(56.dp).clip(rounded).background(colors[Role.card])
        .border(1.dp,colors[Role.line],rounded).semantics { contentDescription=label }
        .clickable(role=UiRole.Button,onClick=open),contentAlignment=Alignment.Center) {
        Canvas(Modifier.size(30.dp,24.dp)) {
            val step=size.width/30
            for ((x,w) in listOf(1 to 2,5 to 1,9 to 3,13 to 1,16 to 2,20 to 1,24 to 3,29 to 1)) {
                drawLine(ink,Offset(x*step,0f),Offset(x*step,size.height),strokeWidth=w*step)
            }
        }
    }
}

@Composable private fun MealMenu(settings:Settings,meal:Int?,choose:(Int?)->Unit) {
    val ctx=androidx.compose.ui.platform.LocalContext.current
    val names=ctx.meals(settings)
    var expanded by remember { mutableStateOf(false) }
    Box {
        val title=meal?.let { names.getOrNull(it) } ?: tr(R.string.meal)
        Action("$title ▾",Modifier.widthIn(min=96.dp,max=116.dp).then(
            if(LocalDensity.current.fontScale<=1f && title.length<=10) Modifier.height(42.dp) else Modifier),
            tone=if(meal==null) Role.text else Role.active) { expanded=true }
        DropdownMenu(expanded,{ expanded=false },shape=rounded,containerColor=colors[Role.card]) {
            (names+tr(R.string.free)).forEachIndexed { index,name ->
                val value=index.takeIf { it<names.size }
                DropdownMenuItem(text={ Label(if(value==meal) "✓ $name" else name,
                    if(value==meal) Role.active else Role.text) },onClick={
                    expanded=false
                    choose(value)
                })
            }
        }
    }
}

@Composable fun AddHeader(day:LocalDate,training:Boolean,switch:(()->Unit)?,
                          mealMenu:(@Composable ()->Unit)?=null,back:()->Unit) {
    Row(verticalAlignment=Alignment.CenterVertically) {
        HeaderButton("‹",click=back)
        Label(tr(R.string.add_title).trim().removeSuffix("·").trim(),Role.headerText,17,true,Modifier.weight(1f))
        if(mealMenu!=null) {
            mealMenu()
            Spacer(Modifier.width(8.dp))
        }
        Label(day.label("d MMMM"),Role.dim,13)
    }
    if(switch==null) return
    Row(Modifier.fillMaxWidth().clip(rounded).background(colors[Role.card]).padding(4.dp)) {
        listOf(R.string.food_tab,R.string.workouts).forEachIndexed { i,id ->
            val selected=(i==1)==training
            Box(Modifier.weight(1f).clip(rounded).background(colors[if(selected) Role.button else Role.card])
                .selectable(selected,role=UiRole.Tab) { if(!selected) switch() }.heightIn(min=40.dp),
                contentAlignment=Alignment.Center) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    val tone=if(selected) Role.buttonText else Role.text
                    (if(i==1) Glyph.workout else Glyph.meals).draw(tone,18)
                    Label(tr(id),tone,14,true)
                }
            }
        }
    }
}

@Composable fun Add(d: Draft, catalog: List<Product>, history: List<Pair<String,Item>>, store: Store,
                    change: (Draft) -> Unit, edit: (Item?,Int) -> Unit, done: () -> Unit, back: () -> Unit, api: FoodLookup? = null,
                    initialTab: Int = 0, settings: Settings = Settings(), workouts:(()->Unit)?=null, saveRemote:((Product)->Unit)?=null, openMyFood:((Item)->Unit)?=null, prefill: (String) -> Unit = {}) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(initialTab) }
    var query by rememberSaveable { mutableStateOf("") }
    val browsingHistory=tab==2
    val hasQuery=query.isNotBlank()
    val showCatalog=tab!=1 || hasQuery
    // Keep the search field interactive before touching the catalog or history.
    val source=remember(catalog,d.changes,browsingHistory,showCatalog,d.id) { Any() }
    val choices by key(source) {
        produceState<List<Pair<String,Item>>?>(null) {
            value=when {
                !showCatalog -> emptyList()
                browsingHistory && api!=null -> withContext(Dispatchers.IO) { store.recentFoods().map { "" to it } }
                browsingHistory -> history
                else -> withContext(Dispatchers.Default) { store.searchCatalog(catalog,d.changes).rows }
            }
        }
    }
    val text=query.trim()
    val historyIndex=remember(choices,browsingHistory) {
        if (browsingHistory) choices?.let { rows -> lazy { ProductIndex(rows.map { it.second.snapshot }) } } else null
    }
    val matches by key(source,text) {
        produceState<List<Pair<String,Item>>?>(null,choices) {
            val rows=choices ?: return@produceState
            if (hasQuery) value=withContext(Dispatchers.Default) {
                val index=if (browsingHistory) requireNotNull(historyIndex).value
                    else store.searchCatalog(catalog,d.changes).index
                index.find(text).map { rows[it] }
            }
        }
    }
    val loading=choices==null || (hasQuery && matches==null)
    val filtered=if (hasQuery) matches.orEmpty() else choices.orEmpty()
    val found=if(tab==3) filtered.take(12) else filtered
    val search = rememberSearch(if(tab==1) api else null,query.trim())
    var selected by remember(query,tab) { mutableStateOf<FoodHit?>(null) }
    val lookupScope=rememberCoroutineScope()
    selected?.let { hit ->
        FoodDetail(requireNotNull(api),query.trim(),hit,{ selected=null },catalog,saveRemote) { result,portion ->
            lookupScope.launch {
                val existing=withContext(Dispatchers.Default) {
                    val changed=d.changes.mapTo(mutableSetOf()) { it.id }
                    (d.changes.asSequence()+catalog.asSequence().filterNot { it.id in changed }).firstOrNull {
                        it.saved && it.name==result.name && it.base==result.base && it.nutrients==result.nutrients &&
                            it.codes.containsAll(result.codes)
                    }
                }
                if(selected==hit) {
                    selected=null
                    edit(Item(existing ?: result,portion,d.meal),-1)
                }
            }
        }
    }
    val yesterday=LocalDate.parse(d.day).minusDays(1)
    val previous by produceState<List<Item>>(emptyList(),tab,d.day) {
        if (tab==2 && api!=null) value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            store.load(yesterday.toString()).rows.map { it.second.item }
        }
    }
    val group = d.meal ?: 4
    fun select(item: Item) = change(d.copy(items=d.items+item.copy(meal=group.takeIf { it<4 })))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AddHeader(LocalDate.parse(d.day),false,workouts,back=back,mealMenu=if(settings.grouping==2) null else ({
            MealMenu(settings,d.meal) { change(d.copy(meal=it)) }
        }))
        val big=LocalDensity.current.fontScale>1.45f
        Row(if(big) Modifier.horizontalScroll(rememberScrollState()) else Modifier.fillMaxWidth(),
            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            listOf(R.string.mine,R.string.search,R.string.history,R.string.fast).forEachIndexed { i,id ->
                val selectedTab=tab==i
                val width=if(big) Modifier else Modifier.weight(if(i==2) 1.2f else 1f)
                Box(width.clip(rounded).background(colors[if(selectedTab) Role.modeSelected else Role.bg]).border(1.dp,colors[if(selectedTab) Role.active else Role.line],rounded)
                    .selectable(selectedTab,role=UiRole.Tab) { tab=i }.heightIn(min=46.dp)
                    .padding(horizontal=if(big) 10.dp else 3.dp,vertical=6.dp),contentAlignment=Alignment.Center) {
                    Text(tr(id),color=colors[if(selectedTab) Role.active else Role.text],
                        fontSize=13.sp,lineHeight=16.sp,fontWeight=FontWeight.Bold)
                }
            }
        }
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Field(if (tab == 1) tr(R.string.search_code) else tr(R.string.name),query,Modifier.weight(1f)) { query = it }
            if (api!=null) CodeScanner { tab=1; query=it }
        }
        if (settings.grouping==2) Chips(ctx.meals(settings)+tr(R.string.free),group) { change(d.copy(meal=it.takeIf { index -> index<4 })) }
        LazyColumn(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if(search!=null && found.isNotEmpty()) item { Label(tr(R.string.local_food),Role.active) }
            if (tab==2 && previous.isNotEmpty() && query.isBlank()) item {
                Action(tr(R.string.copy_all)+" · "+tr(R.string.yesterday)+" · "+ctx.localized(previous.total(0))+" kcal",Modifier.fillMaxWidth()) { change(d.copy(items=d.items+previous.map { it.copy(meal=d.meal) })) }
            }
            if (query.isNotBlank() && query.all(Char::isDigit) && found.size>1) item { Label(tr(R.string.choose_match),Role.warning) }
            if(!showCatalog) item { Label(tr(R.string.search_start),Role.hint,13) }
            else if(loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            else if (found.isEmpty() && search==null) item {
                Label(if (query.isBlank()) ctx.getString(R.string.empty) else ctx.getString(R.string.no_results),Role.hint)
            }
            if (!loading && found.isEmpty() && query.isNotBlank() && api!=null && search==null) item {
                Action(tr(R.string.create_food)) { prefill(query.trim()) }
            }
            itemsIndexed(found) { _,(_,item) ->
                Row(Modifier.fillMaxWidth().clip(rounded).background(colors[Role.foodBg])
                    .clickable { if(tab==3) select(item) else if(tab==0 && openMyFood!=null && catalog.any { it.id==item.snapshot.id && it.saved }) openMyFood(item) else edit(item.copy(meal=d.meal),-1) }.padding(7.dp),
                    verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PhotoView(item.snapshot.photoId,store)
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                        SourceBadge(item.snapshot.saved)
                        Label((if (item.snapshot.pinned) "★ " else "")+item.snapshot.name.ifBlank { ctx.getString(R.string.unknown) },Role.foodText,17,true)
                        NutrientLine(item)
                        if(search!=null) Comparison(item.snapshot)
                    }
                    val portionLabel = "${ctx.localized(item.portion.amount.raw())} ${ctx.unitName(item.portion.unit)}"
                    if (tab == 3) Label(portionLabel, Role.dim, 13)
                    else Action("+ $portionLabel") {
                        select(item)
                    }
                }
            }
            if (search!=null) {
                remoteResults(search,{ selected=it })
                if ((!search.busy || search.manual) && found.isEmpty() && search.rows.isEmpty() && !loading) item {
                    Action(tr(R.string.create_food)) { prefill(query.trim()) }
                }
            }
        }
        if (d.items.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().weight(0.9f).border(1.dp,colors[Role.line],rounded).padding(6.dp)) {
                Label(ctx.getString(R.string.selected_foods, d.items.size, ctx.localized(d.items.total(0))),Role.energy,14,true)
                LazyColumn(Modifier.fillMaxWidth()) {
                    itemsIndexed(d.items) { i,item ->
                        FoodRow(item,"","×",{ edit(item,i) }) {
                            val left = d.items.toMutableList().apply { removeAt(i) }
                            change(d.copy(items = left, changes = d.changes.filter { p -> left.any { it.snapshot.id == p.id } }))
                        }
                    }
                }
            }
        }
        Row(Modifier.height(IntrinsicSize.Min),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Action(ctx.getString(R.string.new_food),Modifier.weight(1.3f).fillMaxHeight()) { if (api==null) edit(null,-1) else prefill("") }
            Action(ctx.getString(R.string.done),Modifier.weight(1f).fillMaxHeight(),true,click=done)
        }
    }
}

@Composable fun Editor(original: Item?, id: String, store: Store, photo: String?, pick: () -> Unit,
                       back: () -> Unit, seed: String, remove: () -> Unit, settings: Settings, defaultMeal: Int?, editing:Boolean=false, deleteSaved:(()->Unit)?=null,
                       save: (Item,Boolean,Boolean) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val p = original?.snapshot
    val recent by produceState<Portion?>(null,id) {
        if(p!=null) value=withContext(Dispatchers.IO) { store.latest(id) }
    }
    var name by rememberSaveable { mutableStateOf(p?.name ?: seed.takeUnless { it.all(Char::isDigit) }.orEmpty()) }
    var unit by rememberSaveable { mutableStateOf(p?.base?.unit ?: "г") }
    var base by rememberSaveable { mutableStateOf(p?.base?.amount?.raw() ?: "100") }

    var fields by rememberSaveable {
        mutableStateOf(List(4) { p?.nutrients?.values()?.get(it)?.raw().orEmpty() })
    }
    var codes by rememberSaveable { mutableStateOf(p?.codes?.joinToString(", ") ?: seed.takeIf { it.all(Char::isDigit) }.orEmpty()) }
    var pinned by rememberSaveable { mutableStateOf(p?.pinned ?: false) }
    var group by rememberSaveable { mutableIntStateOf((if(editing) original?.meal else defaultMeal) ?: 4) }
    var draft by rememberAmount {
        if(original==null) AmountDraft(unit,unit,"100")
        else AmountDraft.open(original.snapshot,original.portion,!editing)
    }
    val current=draft.resolved()
    val amount=current ?: draft
    var density by rememberSaveable { mutableStateOf("") }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var extras by rememberSaveable { mutableStateOf(List(15) { p?.nutrients?.extras?.get(it+4)?.raw().orEmpty() }) }
    var previousBase by rememberSaveable { mutableStateOf(base) }
    var previousUnit by rememberSaveable { mutableStateOf(unit) }
    val extraLabels=ctx.resources.getStringArray(R.array.extra_names)
    val barcodeList=codes.split(",").map { it.trim() }.filter { it.isNotBlank() }.distinct()
    var error by rememberSaveable { mutableStateOf(false) }
    val n = runCatching {
        val v = fields.map { if (it.isBlank()) null else number(it) }
        Nutrients(v[0],v[1],v[2],v[3],extras.mapIndexedNotNull { i,x -> if (x.isBlank()) null else i+4 to number(x) }.toMap())
    }.getOrNull()
    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Action("‹",click = back)
            Spacer(Modifier.width(8.dp))
            Label(if (p == null) ctx.getString(R.string.create_food) else ctx.getString(R.string.composition),Role.headerText,18,true,Modifier.weight(1f))
            if(settings.grouping!=2) MealMenu(settings,group.takeIf { it<4 }) { group=it ?: 4 }
        }
        if(p!=null) SourceBadge(p.saved)
        Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PhotoView(photo,store)
            Action(ctx.getString(R.string.photo),click = pick)
            Field(ctx.getString(R.string.name),name,Modifier.weight(1f)) { name = it.take(180) }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Action(tr(if (pinned) R.string.unpin else R.string.pin)) { pinned=!pinned }
            if (photo!=null) Action(tr(R.string.remove_photo),click=remove)
        }
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            Field(tr(R.string.base,ctx.unitName(unit)),base,Modifier.weight(1f),true) { base=it }
            UnitChooser(unit) { selected ->
                if(selected!=unit) {
                    unit=selected
                    draft=AmountDraft(unit,unit,amount.text)
                    density=""
                }
            }
        }
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            Field(tr(R.string.amount,ctx.unitName(amount.unit)),amount.text,Modifier.weight(1f),true) {
                draft=amount.typed(it)
            }
            UnitChooser(amount.unit,amount.choices()) { draft=draft.select(it) }
        }
        val item=runCatching {
            val portion=requireNotNull(amount.portion())
            val product=Product(id,name.trim(),Portion(number(base),unit),requireNotNull(n),photo,
                p?.revision ?: 1,if(p!=null && p.base.unit==unit) p.last else portion,barcodeList,pinned,
                saved=p?.saved ?: true,providerKey=p?.providerKey)
            Item(product,portion,group.takeIf { it<4 }).also { it.validate() }
        }.getOrNull()
        if (item!=null) {
            Label(tr(R.string.portion_estimate)+" · "+ctx.localized(item.portion.amount.raw())+" "+ctx.unitName(item.portion.unit),Role.hint,13)
            NutrientLine(item)
        }
        recent?.takeIf { it!=p?.last && unit==p?.base?.unit }?.let { last ->
            Action(tr(R.string.recent_portion,ctx.localized(last.amount.raw()),ctx.unitName(last.unit)),tone=Role.active) {
                draft=AmountDraft.open(requireNotNull(p),last,false)
            }
        }
        MissingEquivalent(draft) { draft=it }
        if (factor(unit,previousUnit)==null && factor(unit,previousUnit,"1")!=null) {
            Field(tr(R.string.density),density,Modifier.fillMaxWidth(),true) { density=it }
        }
        if (base!=previousBase || unit!=previousUnit) {
            val recalculated=runCatching {
                val multiplier=requireNotNull(factor(unit,previousUnit,density))
                val converted=number(base).toBigDecimal().multiply(multiplier.toBigDecimal()).movePointLeft(6)
                    .setScale(0,java.math.RoundingMode.HALF_UP).longValueExact()
                n?.scaled(number(previousBase),converted)
            }.getOrNull()
            if (recalculated!=null && n?.values()?.any { it!=null }==true) Action(tr(R.string.convert)) {
                fields=recalculated.values().map { it?.raw().orEmpty() }
                extras=List(15) { recalculated.extras[it+4]?.raw().orEmpty() }
                previousBase=base; previousUnit=unit
            } else if (unit!=previousUnit) Label(tr(R.string.unit_warning,ctx.unitName(unit)),Role.warning)
        }
        Label(ctx.getString(R.string.per, base, ctx.unitName(unit)),Role.dim)
        repeat(2) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(2) { col ->
                    val i = row*2+col
                    Field(listOf(ctx.getString(R.string.kcal),ctx.getString(R.string.protein_g),ctx.getString(R.string.fat_g),ctx.getString(R.string.carbs_g))[i],fields[i],Modifier.weight(1f),true,macroRoles[i]) {
                        fields = fields.toMutableList().apply { set(i,it) }
                    }
                }
            }
        }
        n?.calculate()?.let { result ->
            Action(ctx.getString(R.string.calculate)) { fields = result.values().map { it?.raw().orEmpty() } }
        }
        n?.warning()?.let { Label(ctx.getString(R.string.difference, it),Role.energy) }
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Field(tr(R.string.barcode),codes,Modifier.weight(1f)) { codes=it.take(1056) }
            CodeScanner { code -> codes=(barcodeList+code).distinct().joinToString(", ") }
        }
        if (barcodeList.size>32 || barcodeList.any { !it.matches(Regex("[0-9]{1,32}")) }) Label(tr(R.string.additional_codes),Role.warning)
        Action(tr(R.string.extras)+(if (expanded) " ▴" else " ▾"),Modifier.fillMaxWidth()) { expanded=!expanded }
        if (expanded) {
            Label(tr(R.string.per,ctx.localized(base),ctx.unitName(unit)),Role.dim)
            extraLabels.forEachIndexed { i,label ->
                Field(label,extras[i],Modifier.fillMaxWidth(),true) { text -> extras=extras.toMutableList().apply { set(i,text) } }
            }
        }
        if (settings.grouping==2) Chips(ctx.meals(settings)+tr(R.string.free),group) { group=it }
        if (item!=null) {
            extraLabels.forEachIndexed { i,label ->
                item.value(i+4)?.let { total ->
                    val shown=total.setScale(6,java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
                    Label(label+" · "+ctx.localized(shown))
                }
            }
        }
        if (error && item==null) Label(tr(R.string.check_fields),Role.danger)
        fun finish(only: Boolean) {
            if (item==null) error=true
            else {
                val result=if(only) item.copy(snapshot=item.snapshot.copy(saved=true,last=item.portion)) else item
                save(result,result.snapshot!=p,only)
            }
        }
        if(p?.saved==false) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                val button=Modifier.weight(1f).fillMaxHeight()
                Action(tr(R.string.add_item),button,true) { finish(false) }
                Action(tr(R.string.save_locally),button) { finish(true) }
            }
        } else {
            Action(tr(R.string.add_item),Modifier.fillMaxWidth(),true) { finish(false) }
            Action(tr(R.string.save_card),Modifier.fillMaxWidth()) { finish(true) }
            if(deleteSaved!=null) Action(tr(R.string.delete_saved_food),Modifier.fillMaxWidth(),tone=Role.danger,click=deleteSaved)
        }
    }
}
