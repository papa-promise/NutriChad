package app.nutrichad

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.*

val colors: Palette @Composable get() = LocalPalette.current
val rounded = RoundedCornerShape(14.dp)
@Composable fun LocalDate.label(pattern: String) = format(DateTimeFormatter.ofPattern(pattern,androidx.compose.ui.platform.LocalConfiguration.current.locales[0]))
@Composable fun Label(s: String, role: Role = Role.text, size: Int = 14, bold: Boolean = false) =
    Label(s,role,size,bold,Modifier)
@Composable fun Label(s: String, role: Role, size: Int, bold: Boolean, modifier: Modifier) {
    Text(s,modifier,color = colors[role],fontSize = size.sp,lineHeight = (size+3).sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
}
@Composable fun Action(s: String, modifier: Modifier = Modifier, primary: Boolean = false,
                       click: () -> Unit) {
    Box(modifier.clip(rounded).background(colors[if (primary) Role.button else Role.card])
        .clickable(onClick = click).heightIn(min = 46.dp).padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center) {
        Label(s,if (primary) Role.buttonText else Role.text,14,true)
    }
}
@Composable fun Field(label: String, value: String, modifier: Modifier = Modifier,
                      numeric: Boolean = false, change: (String) -> Unit) {
    OutlinedTextField(value,change,modifier,singleLine = true,label = { Text(label) },shape = rounded,
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text),
        colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = colors[Role.field],
            unfocusedContainerColor = colors[Role.field],focusedTextColor = colors[Role.fieldText],
            unfocusedTextColor = colors[Role.fieldText],focusedBorderColor = colors[Role.focus],
            unfocusedBorderColor = colors[Role.line],unfocusedLabelColor = colors[Role.hint]))
}
@Composable fun PhotoView(id: String?, store: Store) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    if (id == null) return
    val image by produceState<android.graphics.Bitmap?>(null,id) {
        value = withContext(Dispatchers.IO) { store.image(id)?.let { android.graphics.BitmapFactory.decodeByteArray(it,0,it.size) } }
    }
    image?.let { Image(it.asImageBitmap(),ctx.getString(R.string.photo),Modifier.size(44.dp).clip(rounded)) }
}
@Composable fun FoodRow(item: Item, time: String, symbol: String, open: () -> Unit, click: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Row(Modifier.fillMaxWidth().background(colors[Role.rowBg]).clickable(onClick = open)
        .heightIn(min = 25.dp),verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (time.isNotEmpty()) Label(time,Role.time,11)
        Label(item.snapshot.name.ifBlank { ctx.getString(R.string.unnamed, time) },Role.itemName,13,true,Modifier.weight(1f))
        Label("${ctx.localized(item.portion.amount.raw())} ${ctx.unitName(item.portion.unit)}",Role.portion,11)
        Label(ctx.localized(listOf(item).total(0)),Role.itemKcal,12,true)
        Label(symbol,if (symbol == "+") Role.repeat else Role.remove,18,true,
            Modifier.clickable(onClick = click).padding(horizontal = 8.dp, vertical = 1.dp))
    }
    HorizontalDivider(color = colors[Role.divider])
}
@Composable private fun GoalBar(stat: GoalProgress,role: Role) {
    val ratio = stat.percent?.movePointLeft(2)?.toFloat()?.coerceIn(0f,1f) ?: return
    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(4.dp).clip(rounded)
        .background(colors[Role.track])) {
        Box(Modifier.fillMaxWidth(ratio).fillMaxHeight().background(colors[role]))
    }
}

@Composable fun Summary(items: List<Item>,settings: Settings,day: String,toggle: (Boolean) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val stats = remember(items,settings,day) { items.progress(settings,day) }
    val percent = settings.showPercent
    val energy = stats.first()
    val goal = settings.target(day)
    Column(Modifier.fillMaxWidth().clip(rounded).background(colors[Role.summaryBg]).padding(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label(ctx.getString(if (percent) R.string.goal_progress else R.string.consumed),
                Role.summaryText,12,false,Modifier.weight(1f))
            Row(Modifier.clip(rounded).background(colors[Role.modeBg]).padding(2.dp)) {
                listOf(R.string.amount_mode,R.string.percent_mode).forEachIndexed { index,id ->
                    val selected = (index == 1) == percent
                    Label(ctx.getString(id),if (selected) Role.activeText else Role.modeText,12,true,
                        Modifier.clip(rounded).background(colors[if (selected) Role.active else Role.modeBg])
                            .clickable { if (!selected) toggle(!percent) }.padding(horizontal = 12.dp,vertical = 7.dp))
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label(ctx.localized(energy.value(percent)),Role.energy,26,true,Modifier.weight(1f))
            if (goal != null) Label(ctx.getString(R.string.goal_value,goal),Role.remaining,13,true)
        }
        if (goal != null && !energy.partial && energy.amount != null) {
            val left = goal.toBigDecimal() - energy.amount
            Label(ctx.getString(if (left.signum() < 0) R.string.over_goal else R.string.left_goal,
                ctx.localized(left.abs().display())),if (left.signum() < 0) Role.warning else Role.remaining,12)
        }
        GoalBar(energy,Role.energy)
        Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(R.string.protein,R.string.fat,R.string.carbs).forEachIndexed { i,name ->
                val role = listOf(Role.protein,Role.fat,Role.carbs)[i]
                val stat = stats[i+1]
                Column(Modifier.weight(1f)) {
                    Label(ctx.getString(name),role,12)
                    val target = stat.target?.stripTrailingZeros()?.toPlainString()
                    val value = ctx.localized(stat.value(percent))
                    val suffix = when {
                        percent -> ""
                        target != null -> " / "+ctx.localized(target)+ctx.getString(R.string.grams)
                        stat.amount != null -> ctx.getString(R.string.grams)
                        else -> ""
                    }
                    Label(value+suffix,role,13,true)
                    GoalBar(stat,role)
                }
            }
        }
        if (stats.any { it.partial }) Label(ctx.getString(R.string.partial),Role.warning,11)
        if (percent && stats.any { it.target == null }) Label(ctx.getString(R.string.missing_goal),Role.hint,11)
    }
}
@Composable fun Week(day: LocalDate, days: List<String>, pick: (LocalDate) -> Unit) {
    val monday = day.minusDays(day.dayOfWeek.value-1L)
    Row(Modifier.fillMaxWidth()) {
        for (i in 0L..6L) {
            val date = monday.plusDays(i)
            val chosen = date == day
            Column(Modifier.weight(1f).clip(rounded)
                .background(colors[if (chosen) Role.daySelected else Role.headerBg])
                .clickable { pick(date) }.padding(vertical = 3.dp),horizontalAlignment = Alignment.CenterHorizontally) {
                val role = if (chosen) Role.dayText else if (date == LocalDate.now()) Role.today else Role.day
                Label(date.label("EE"),role,11)
                Label(date.dayOfMonth.toString(),role,14,true)
                Label(if (date.toString() in days) "●" else "",if (chosen) Role.selectedDot else Role.dot,7)
            }
        }
    }
}
@Composable fun Calendar(day: LocalDate, days: List<String>, pick: (LocalDate) -> Unit, back: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var month by rememberSaveable { mutableStateOf(day.withDayOfMonth(1).toString()) }
    val start = LocalDate.parse(month)
    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Action("‹") { month = start.minusMonths(1).toString() }
            Action(start.label("LLLL yyyy"),Modifier.weight(1f)) { pick(LocalDate.now()) }
            Action("›") { month = start.plusMonths(1).toString() }
        }
        repeat(6) { i ->
            val first = start.minusDays(start.dayOfWeek.value-1L).plusWeeks(i.toLong())
            if (first <= start.withDayOfMonth(start.lengthOfMonth()))
                WeekLine(first,day,days,pick)
        }
        Action(ctx.getString(R.string.today),Modifier.fillMaxWidth(),true) { pick(LocalDate.now()) }
        Action(ctx.getString(R.string.back),Modifier.fillMaxWidth(),click = back)
    }
}
@Composable private fun WeekLine(first: LocalDate, day: LocalDate, days: List<String>, pick: (LocalDate) -> Unit) {
    Row {
        repeat(7) { i ->
            val d = first.plusDays(i.toLong())
            Action(d.dayOfMonth.toString()+if (d.toString() in days) "·" else "",Modifier.weight(1f),d == day) { pick(d) }
        }
    }
}
