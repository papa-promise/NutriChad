package app.nutrichad

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.*

@Composable fun Goal(settings: Settings,save: (Settings) -> Unit) {
    var value by rememberSaveable(settings.goal) { mutableStateOf(settings.goal?.toString().orEmpty()) }
    val ctx = LocalContext.current
    var macros by rememberSaveable(settings.macros()) {
        mutableStateOf(settings.macros().map { ctx.localized(it?.raw().orEmpty()) })
    }
    val targets = macros.map { runCatching { number(it.trim()) }.getOrNull()?.takeIf { n -> n > 0 } }
    val labels = listOf(R.string.protein_g,R.string.fat_g,R.string.carbs_g)
    repeat(2) { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(2) { column ->
                val i = row*2+column-1
                if (i < 0) Field(stringResource(R.string.goal),value,Modifier.weight(1f),true) { value = it }
                else Field(stringResource(labels[i]),macros[i],Modifier.weight(1f),true) { text ->
                    macros = macros.toMutableList().apply { set(i,text) }
                }
            }
        }
    }
    Label(stringResource(R.string.optional_goals),Role.hint,12)
    var percent by rememberSaveable(settings.workoutPercent) { mutableStateOf(settings.workoutPercent.toString()) }
    Field(stringResource(R.string.share_workout),percent,Modifier.fillMaxWidth(),true) { percent = it }
    Label(stringResource(R.string.share_hint),Role.hint,12)
    val share = percent.toIntOrNull()
    val n = value.toIntOrNull()
    if (share == null || share !in 0..100) Label(stringResource(R.string.share_invalid),Role.warning,12)
    else if (macros.indices.any { macros[it].isNotBlank() && targets[it] == null })
        Label(stringResource(R.string.invalid_macro),Role.warning,12)
    else if (value.isBlank() || (n != null && n in 1..99999)) {
        Action(stringResource(R.string.save_goal),Modifier.fillMaxWidth(),true) { save(settings.copy(goal = n,workoutPercent = share,
            proteinGoal = targets[0],fatGoal = targets[1],carbsGoal = targets[2])) }
    } else Label(stringResource(R.string.goal_hint),Role.hint,12)
}

@Composable private fun Connection(api: Providers,food: Boolean,run: (() -> String) -> Unit) {
    val context = LocalContext.current
    val code = if (food) "food" else "icu"
    var mode by rememberSaveable { mutableIntStateOf(0) }
    val direct = food && mode == 0
    var deviceId by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    val ready = api.connected(code)
    Label(if (food) "FatSecret" else "Intervals.icu",Role.headerText,20,true)
    if (ready) {
        Label(stringResource(R.string.connected),Role.energy)
        Action(stringResource(R.string.disconnect)) {
            run { api.disconnect(code); "" }
        }
    } else {
        if (food) Chips(listOf(stringResource(R.string.fs_direct),"HTTPS Proxy"),mode) {
            deviceId = ""
            mode = it
            secret = ""
            url = ""
        }
        Label(stringResource(if (direct) R.string.fs_hint else if (food) R.string.food_hint else R.string.icu_hint),Role.hint)
        if (food) Field(stringResource(if (direct) R.string.fs_login else R.string.proxy_url),url,Modifier.fillMaxWidth()) { url = it }
        OutlinedTextField(secret,{ secret = it },Modifier.fillMaxWidth(),singleLine = true,
            visualTransformation = PasswordVisualTransformation(),shape = rounded,
            label = { Text(stringResource(if (direct) R.string.fs_password else if (food) R.string.proxy_token else R.string.key)) })
        if (direct) Field(stringResource(R.string.fs_device),deviceId,Modifier.fillMaxWidth()) { deviceId = it }
        Action(stringResource(R.string.connect),Modifier.fillMaxWidth(),true) {
            val fid = deviceId.trim()
            val value = if (direct) secret else secret.trim()
            val origin = if (direct) url.trim() else url.trim().trimEnd('/')
            secret = ""
            run {
                if (direct) api.connectMobile(origin,value,fid) else if (food) api.connectFood(origin,value) else api.connect(value)
                context.getString(R.string.connected)
            }
        }
    }
}

@Composable fun Integrations(day: LocalDate,data: ViewData,api: Providers,store: Store,
                            refresh: (ViewData) -> Unit, back: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var review by remember { mutableStateOf<Review?>(null) }
    val desired = remember(data) { nutrition(data.rows.map { it.second.item }) }
    fun run(block: () -> String) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                status = withContext(Dispatchers.IO) { block() }
                refresh(withContext(Dispatchers.IO) { store.load(day.toString()) })
            } catch (e: Exception) {
                status = ctx.getString(R.string.provider_error) + (e.message?.takeIf { it.matches(Regex("HTTP [0-9]{3}")) }?.let { " · $it" } ?: "")
            } finally { busy = false }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Action("‹  "+stringResource(R.string.integrations)+" · $day",click = back)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        else if (status.isNotBlank()) Label(status,Role.warning)
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
            key(busy) { Connection(api,false,::run) }
            if (api.connected("icu")) {
                Action(stringResource(R.string.read_workouts),Modifier.fillMaxWidth()) {
                    run {
                        val rows = api.download(day)
                        store.mergeActivities(rows)
                        ctx.getString(R.string.loaded,rows.size)
                    }
                }
                Action(stringResource(R.string.send_day),Modifier.fillMaxWidth()) {
                    if (desired.isEmpty()) status = ctx.getString(R.string.no_totals)
                    else if (!busy) {
                        busy = true
                        scope.launch {
                            try {
                                review = withContext(Dispatchers.IO) { api.review(day,desired) }
                                status = ""
                            } catch (e: Exception) {
                                status = ctx.getString(R.string.provider_error)
                            } finally { busy = false }
                        }
                    }
                }
            }
            data.settings.workouts.filter { it.date == day.toString() }.forEach { w ->
                key(w.id) {
                    Label(stringResource(R.string.activity_detail,w.kind,w.seconds/60,w.calories?.toString() ?: "—"),Role.workout)
                    val share = data.settings.workoutPercent
                    var extra by remember(w,share) { mutableStateOf(w.suggested(share).toString()) }
                    Label(stringResource(R.string.applied_extra,w.extra),Role.hint,12)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Field(stringResource(R.string.allowance),extra,Modifier.weight(1f),true) { extra = it }
                        Action(stringResource(R.string.confirm_extra)) {
                            val n = extra.toIntOrNull()
                            if (n != null && n in 0..99999) run { store.allowance(w.id,n); "" }
                        }
                    }
                }
            }
            HorizontalDivider(color = colors[Role.divider])
            key(busy) { Connection(api,true,::run) }
        }
    }
    val check = review
    if (check != null) AlertDialog(onDismissRequest = { review = null },
        title = { Text(stringResource(R.string.send_day)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val fields = mapOf("kcalConsumed" to R.string.kcal,"protein" to R.string.protein_g,
                    "fatTotal" to R.string.fat_g,"carbohydrates" to R.string.carbs_g)
                Text(if (check.update.patch.isEmpty()) stringResource(R.string.no_updates)
                     else stringResource(R.string.send_details,day.toString()))
                fields.forEach { (name,label) ->
                    val value = check.update.patch[name]
                    val description = when {
                        value != null -> ctx.localized(value.toString())
                        name in check.update.conflicts -> stringResource(R.string.changed_elsewhere)
                        name !in desired -> stringResource(R.string.incomplete)
                        else -> stringResource(R.string.unchanged)
                    }
                    Label(stringResource(label)+" · "+description,
                        if (value != null) Role.energy else Role.hint)
                }
            }
        },
        dismissButton = { TextButton({ review = null }) { Text(stringResource(R.string.close)) } },
        confirmButton = {
            if (check.update.patch.isNotEmpty()) TextButton({
                review = null
                run {
                    val result = api.upload(check)
                    ctx.getString(R.string.sent,result.patch.size,result.conflicts.size)
                }
            }) { Text(stringResource(R.string.send_confirm)) }
        })
}

@Composable fun FoodSearch(api: FoodLookup,query: String,choose: (Product) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var results by remember(query) { mutableStateOf(emptyList<FoodHit>()) }
    var busy by remember(query) { mutableStateOf(false) }
    if (!api.connected("food") || query.isBlank()) return
    if (busy) LinearProgressIndicator() else Action(stringResource(R.string.provider_search),Modifier.fillMaxWidth()) {
        busy = true
        scope.launch {
            results = try {
                withContext(Dispatchers.IO) { api.search(query) }.ifEmpty { listOf(FoodHit(ctx.getString(R.string.no_results))) }
            } catch (_: Exception) { listOf(FoodHit(ctx.getString(R.string.provider_error))) }
            busy = false
        }
    }
    if (results.isNotEmpty()) Label(stringResource(R.string.food_source),Role.energy)
    results.forEach { hit ->
        val product = hit.product
        if (product == null) Label(hit.label,Role.foodText,13)
        else Row(Modifier.fillMaxWidth().clickable { choose(product) }.padding(vertical=6.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Label(hit.label,Role.foodText,14,false,Modifier.weight(1f))
            Action("+ "+ctx.localized(product.base.amount.raw())+" "+ctx.unitName(product.base.unit)) { choose(product) }
        }
        HorizontalDivider(color = colors[Role.divider])
    }
}
