package app.nutrichad
import androidx.compose.ui.unit.sp

import android.graphics.BitmapFactory
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.URI
import javax.net.ssl.HttpsURLConnection

internal data class SearchKey(val provider:FoodLookup,val account:Int,val market:java.util.Locale,
                              val query:String,val auto:Boolean)

internal class DraftSearch {
    val requests=Mutex()
    var current:SearchState?=null
}

internal fun FoodHit.listKey()=remoteId?.let { "remote:$it" } ?: "label:$label"

internal class SearchState(val auto:Boolean,val key:SearchKey?=null) {
    // LazyListState keeps the first visible item's key and pixel offset through
    // remeasurement, including when a newly saved local match precedes it.
    val list=LazyListState()
    var completedPage=-1
    val manual get()=!auto && attempt==0
    var page by mutableIntStateOf(0)
    var attempt by mutableIntStateOf(0)
    var busy by mutableStateOf(true)
    var more by mutableStateOf(false)
    var rows by mutableStateOf(emptyList<FoodHit>())
    var error by mutableIntStateOf(0)
}

@Composable internal fun rememberSearch(api:FoodLookup?,text:String,draft:DraftSearch=remember { DraftSearch() },active:Boolean=true):SearchState? {
    val query=text.trim()
    if(api==null || query.isBlank() || !api.connected("food")) {
        SideEffect { draft.current=null }
        return null
    }
    val preferences=LocalContext.current.getSharedPreferences("lookup",android.content.Context.MODE_PRIVATE)
    var auto by remember(preferences) { mutableStateOf(preferences.getBoolean("auto",true)) }
    DisposableEffect(preferences) {
        val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener { prefs,changed ->
            if(changed==null || changed=="auto") auto=prefs.getBoolean("auto",true)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    // Read the configuration so locale changes also invalidate a hidden search.
    androidx.compose.ui.platform.LocalConfiguration.current
    val key=SearchKey(api,api.accountVersion,java.util.Locale.getDefault(),query,auto)
    val state=remember(draft,key) { draft.current?.takeIf { it.key==key } ?: SearchState(auto,key) }
    SideEffect { draft.current=state }
    if(!active) return null
    if(state.manual) return state
    LaunchedEffect(state,state.page,state.attempt) {
        if(state.completedPage==state.page || state.error!=0) return@LaunchedEffect
        state.busy=true
        state.error=0
        try {
            if(state.auto && state.page==0 && state.attempt==0) delay(900)
            val previous=state.rows
            val page=state.page
            val (next,combined)=withContext(Dispatchers.IO) {
                val hits=draft.requests.withLock { ensureActive(); api.search(query,page) }
                ensureActive()
                hits to (previous+hits).distinctBy { it.listKey() }
            }
            state.more=next.size==20 && combined.size>state.rows.size && !isGtin(query)
            state.rows=combined
            state.completedPage=page
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) {
            state.error=if(e.message in listOf("HTTP 401","HTTP 403")) R.string.expired_food else R.string.provider_error
        } finally { state.busy=false }
    }
    return state
}

@Composable fun Comparison(p:Product) {
    val ctx=LocalContext.current
    val unit=if(factor("г",p.base.unit)!=null) "г" else "мл"
    p.comparison()?.let { values ->
        androidx.compose.material3.Text(androidx.compose.ui.text.buildAnnotatedString {
            append(tr(R.string.per_hundred,ctx.unitName(unit),""))
            values.split(" / ").forEachIndexed { index,value ->
                if(index>0) append(" / ")
                pushStyle(androidx.compose.ui.text.SpanStyle(color=colors[macroRoles[index]]))
                append(ctx.localized(value))
                pop()
            }
        },color=colors[Role.hint],fontSize=12.sp)
    }
}

internal fun LazyListScope.remoteResults(state:SearchState,choose:(FoodHit)->Unit) {
    if(state.manual) item {
        BrandAction(tr(R.string.provider_search)) { state.attempt++ }
    }
    items(state.rows,key={ it.listKey() }) { hit ->
        val p=hit.product
        if(p==null) {
            SourceBadge(false)
            Text(tintedNutrients(hit.label,colors),color=colors[Role.foodText],fontSize=13.sp)
        }
        else Row(Modifier.fillMaxWidth().clickable { choose(hit) }.padding(vertical=6.dp),
            verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SourceBadge(false)
                Label(p.name,Role.foodText,14,true)
                val ctx=LocalContext.current
                Label(tr(R.string.per,ctx.localized(p.base.amount.raw()),ctx.unitName(p.base.unit)),Role.hint,12)
                NutrientLine(Item(p))
                Comparison(p)
            }
            Action(tr(R.string.details_food)) { choose(hit) }
        }
        HorizontalDivider(color=colors[Role.divider])
    }
    item {
        when {
            state.manual -> Unit
            state.busy -> LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error!=0 -> Column {
                Label(tr(state.error),Role.warning)
                BrandAction(tr(R.string.retry_food)) { state.error=0; state.attempt++ }
            }
            state.more -> Action(tr(R.string.more_food),enabled=!state.busy) { if(!state.busy) { state.busy=true; state.page++ } }
            state.rows.isEmpty() -> Label(tr(R.string.no_results),Role.hint)
        }
    }
}

private fun thumbnail(url:String):android.graphics.Bitmap? {
    val uri=URI(url)
    require(uri.scheme=="https" && uri.userInfo==null && uri.port in listOf(-1,443) &&
        uri.host in setOf("m.ftscrt.com","a.ftscrt.com","static.fatsecret.com","www.fatsecret.com"))
    val c=uri.toURL().openConnection() as HttpsURLConnection
    try {
        c.instanceFollowRedirects=false
        c.useCaches=false
        c.connectTimeout=4000
        c.readTimeout=5000
        check(c.responseCode==200)
        val data=c.inputStream.use { it.limited(2097152) }
        val opts=BitmapFactory.Options().apply { inJustDecodeBounds=true }
        BitmapFactory.decodeByteArray(data,0,data.size,opts)
        require(opts.outWidth in 1..8192 && opts.outHeight in 1..8192)
        opts.inJustDecodeBounds=false
        while(maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize.coerceAtLeast(1)>512)
            opts.inSampleSize=opts.inSampleSize.coerceAtLeast(1)*2
        return BitmapFactory.decodeByteArray(data,0,data.size,opts)
    } finally { c.disconnect() }
}

@Composable fun FoodDetail(api:FoodLookup,query:String,hit:FoodHit,close:()->Unit,catalog:List<Product> = emptyList(),saveRemote:((Product)->Unit)?=null,choose:(Product,Portion)->Unit) {
    val ctx=LocalContext.current
    var detail by remember(hit) { mutableStateOf(hit) }
    var busy by remember(hit) { mutableStateOf(!hit.detailed && hit.remoteId!=null) }
    var failed by remember(hit) { mutableStateOf(false) }
    LaunchedEffect(hit) {
        if(busy) try {
            detail=withContext(Dispatchers.IO) { api.detail(query,requireNotNull(hit.remoteId)) }
        } catch(e:CancellationException) { throw e }
        catch(_:Exception) { failed=true }
        finally { busy=false }
    }
    val raw=hit.resolvedWith(detail)
    val key=remember(hit,raw) {
        hit.remoteId?.let { "fs/$it" } ?: ("fs/"+listOf(raw.name,raw.base,raw.nutrients).toString().toByteArray().digest())
    }
    val local by produceState<Product?>(null,catalog,key,raw) {
        value=withContext(Dispatchers.Default) { catalog.firstOrNull {
            it.saved && (it.providerKey==key || it.name==raw.name && it.base==raw.base && it.nutrients==raw.nutrients && it.codes.containsAll(raw.codes))
        } }
    }
    val p=raw.copy(saved=false,providerKey=key)
    val photo by produceState<android.graphics.Bitmap?>(null,detail.image) {
        detail.image?.let { url -> value=withContext(Dispatchers.IO) { runCatching { thumbnail(url) }.getOrNull() } }
    }
    val labels=listOf(tr(R.string.kcal),tr(R.string.protein_g),tr(R.string.fat_g),tr(R.string.carbs_g))+
        ctx.resources.getStringArray(R.array.extra_names)
    AlertDialog(onDismissRequest=close,title={ Text(p.name) },text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            SourceBadge(false)
            if(busy) LinearProgressIndicator()
            else if(local!=null) Label(tr(R.string.local_saved),Role.active,14,true)
            if(failed) Label(tr(R.string.detail_error),Role.warning)
            photo?.let { Image(it.asImageBitmap(),null,Modifier.height(120.dp)) }
            Label(tr(R.string.per,p.base.amount.raw(),ctx.unitName(p.base.unit)),Role.energy)
            labels.forEachIndexed { i,name ->
                val v=if(i<4) p.nutrients.values()[i] else p.nutrients.extras[i]
                if(v!=null) Label(name+" · "+ctx.localized(v.raw()),macroRoles.getOrElse(i) { Role.text })
            }
            Comparison(p)
            val grams=AmountDraft.open(p,p.last,false).switchTo("г")
            if(grams!=null && detail.options.isNotEmpty()) {
                Label(tr(R.string.servings),Role.energy)
                detail.options.forEach { option ->
                    val portion=grams.typed(option.grams.raw()).portion() ?: return@forEach
                    Action(option.title+" · "+ctx.localized(option.grams.raw())+" "+ctx.unitName("г")+
                        " · "+ctx.localized(listOf(Item(p,portion)).total(0))+" kcal",Modifier.fillMaxWidth(),tone=Role.energy) { choose(p,portion) }
                }
            }
        }
    },confirmButton={
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Action(tr(R.string.use_serving),Modifier.fillMaxWidth(),primary=true,enabled=!busy) { choose(p,p.last) }
            if(!busy && local==null && saveRemote!=null) {
                Action(tr(R.string.save_locally),Modifier.fillMaxWidth()) {
                    saveRemote(p.copy(id=java.util.UUID.randomUUID().toString(),saved=true))
                }
            }
            TextButton(onClick=close,modifier=Modifier.fillMaxWidth(),shape=rounded) { Text(tr(R.string.close)) }
        }
    })
}

// Provider identity stays constant when the diary palette changes.
private val fsGreen=androidx.compose.ui.graphics.Color(0xff259b24)
private val fsInk=androidx.compose.ui.graphics.Color(0xff313131)
private val fsSurface=androidx.compose.ui.graphics.Color(0xfff6fff6)

@Composable fun SourceBadge(local:Boolean,label:String=if(local) "Local" else "FatSecret") {
    val shape=androidx.compose.foundation.shape.RoundedCornerShape(6.dp)
    Row(Modifier.background(if(local) colors[Role.active] else fsSurface,shape)
        .then(if(local) Modifier else Modifier.border(1.dp,fsGreen,shape))
        .padding(horizontal=6.dp,vertical=2.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
        if(!local) {
            Box(Modifier.size(7.dp).background(fsGreen,androidx.compose.foundation.shape.CircleShape))
            Spacer(Modifier.width(4.dp))
        }
        Text(label,color=if(local) colors[Role.activeText] else fsInk,
            fontWeight=androidx.compose.ui.text.font.FontWeight.Bold,fontSize=12.sp,lineHeight=14.sp)
    }
}

@Composable internal fun BrandAction(label:String,open:()->Unit) {
    OutlinedButton(onClick=open,border=BorderStroke(1.dp,fsGreen),
        colors=ButtonDefaults.outlinedButtonColors(containerColor=fsSurface,contentColor=fsInk)) { Text(label) }
}
