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

internal class SearchState(val auto:Boolean) {
    val manual get()=!auto && attempt==0
    var page by mutableIntStateOf(0)
    var attempt by mutableIntStateOf(0)
    var busy by mutableStateOf(true)
    var more by mutableStateOf(false)
    var rows by mutableStateOf(emptyList<FoodHit>())
    var error by mutableIntStateOf(0)
}

@Composable internal fun rememberSearch(api:FoodLookup?,text:String):SearchState? {
    if(api==null) return null
    val requests=remember(api) { Mutex() }
    if(text.isBlank() || !api.connected("food")) return null
    val auto=LocalContext.current.getSharedPreferences("lookup",android.content.Context.MODE_PRIVATE).getBoolean("auto",true)
    val state=remember(api,text,auto) { SearchState(auto) }
    if(state.manual) return state
    LaunchedEffect(state,state.page,state.attempt) {
        state.busy=true
        state.error=0
        if(state.auto && state.page==0 && state.attempt==0) delay(900)
        try {
            val previous=state.rows
            val page=state.page
            val (next,combined)=withContext(Dispatchers.IO) {
                val hits=requests.withLock { ensureActive(); api.search(text,page) }
                ensureActive()
                hits to (previous+hits).distinctBy { it.remoteId?.toString() ?: it.label }
            }
            state.more=next.size==20 && combined.size>state.rows.size && !isGtin(text)
            state.rows=combined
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
    item {
        Label(tr(R.string.food_source),Role.energy,14,true)
        if(state.manual) {
            Action(tr(R.string.provider_search),Modifier.fillMaxWidth()) { state.attempt++ }
        }
    }
    items(state.rows) { hit ->
        val p=hit.product
        if(p==null) Text(tintedNutrients(hit.label,colors),color=colors[Role.foodText],fontSize=13.sp)
        else Row(Modifier.fillMaxWidth().clickable { choose(hit) }.padding(vertical=6.dp),
            verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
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
                Action(tr(R.string.retry_food)) { state.attempt++ }
            }
            state.more -> Action(tr(R.string.more_food),Modifier.fillMaxWidth()) { state.page++ }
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

@Composable fun FoodDetail(api:FoodLookup,query:String,hit:FoodHit,close:()->Unit,choose:(Product,Portion)->Unit) {
    val ctx=LocalContext.current
    val original=requireNotNull(hit.product)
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
    val p=detail.product?.copy(name=original.name,codes=original.codes) ?: original
    val photo by produceState<android.graphics.Bitmap?>(null,detail.image) {
        detail.image?.let { url -> value=withContext(Dispatchers.IO) { runCatching { thumbnail(url) }.getOrNull() } }
    }
    val labels=listOf(tr(R.string.kcal),tr(R.string.protein_g),tr(R.string.fat_g),tr(R.string.carbs_g))+
        ctx.resources.getStringArray(R.array.extra_names)
    AlertDialog(onDismissRequest=close,title={ Text(p.name) },text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            if(busy) LinearProgressIndicator()
            if(failed) Label(tr(R.string.detail_error),Role.warning)
            photo?.let { Image(it.asImageBitmap(),null,Modifier.height(120.dp)) }
            Label(tr(R.string.per,p.base.amount.raw(),ctx.unitName(p.base.unit)),Role.energy)
            labels.forEachIndexed { i,name ->
                val v=if(i<4) p.nutrients.values()[i] else p.nutrients.extras[i]
                if(v!=null) Label(name+" · "+ctx.localized(v.raw()),macroRoles.getOrElse(i) { Role.text })
            }
            Comparison(p)
            if(p.base.unit=="г" && detail.options.isNotEmpty()) {
                Label(tr(R.string.servings),Role.energy)
                detail.options.forEach { option ->
                    val portion=Portion(option.grams,"г")
                    Action(option.title+" · "+ctx.localized(option.grams.raw())+" "+ctx.unitName("г")+
                        " · "+ctx.localized(listOf(Item(p,portion)).total(0))+" kcal",Modifier.fillMaxWidth(),tone=Role.energy) { choose(p,portion) }
                }
            }
        }
    },confirmButton={ TextButton({ choose(p,p.base) }) { Text(tr(R.string.use_serving)) } },
        dismissButton={ TextButton(close) { Text(tr(R.string.close)) } })
}
