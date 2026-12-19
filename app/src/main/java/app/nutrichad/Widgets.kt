package app.nutrichad

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.semantics.Role as UiRole
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import java.time.*
import java.time.format.DateTimeFormatter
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
    val border = if (primary) Modifier else Modifier.border(1.dp,colors[Role.line],rounded)
    Box(modifier.clip(rounded).background(colors[if (primary) Role.button else Role.card]).then(border)
        .clickable(role = UiRole.Button, onClick = click).sizeIn(minWidth = 48.dp, minHeight = 48.dp)
        .padding(horizontal = 10.dp, vertical = 7.dp), contentAlignment = Alignment.Center) {
        Text(s, color = colors[if (primary) Role.buttonText else Role.text], fontWeight = FontWeight.Bold,
            fontSize = 14.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
    }
}

// Keep text and controls together, switching to full-width rows when scaled text needs the space.
@Composable fun AdaptiveCells(count: Int, rowWidth: Dp, cell: @Composable (Int, Modifier) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < rowWidth * LocalDensity.current.fontScale) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(count) { cell(it, Modifier.fillMaxWidth()) }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(count) { cell(it, Modifier.weight(1f)) }
            }
        }
    }
}

@Composable fun DiaryActions(navigate: (String) -> Unit) {
    val actions = listOf("workouts" to R.string.workouts, "search" to R.string.search,
        "report" to R.string.stats_title, "schedule" to R.string.groups)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        val columns = if (maxWidth >= 380.dp * LocalDensity.current.fontScale) 4 else 2
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            actions.chunked(columns).forEach { row ->
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { (page, label) ->
                        Box(Modifier.weight(1f).fillMaxHeight().clip(rounded).border(1.dp, colors[Role.line], rounded)
                            .clickable(role = UiRole.Button) { navigate(page) }.heightIn(min = 38.dp)
                            .padding(horizontal = 4.dp, vertical = 7.dp), contentAlignment = Alignment.Center) {
                            Text(tr(label), color = colors[if (page == "workouts") Role.workout else Role.active],
                                fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}

@Composable fun GroupModes(grouping: Int, mode: (Int) -> Unit) {
    val labels = listOf(R.string.no_groups, R.string.by_time, R.string.by_hand)
    AdaptiveCells(labels.size, 250.dp) { i, modifier ->
        val active = i == grouping
        Box(modifier.clip(rounded).background(colors[if (active) Role.modeSelected else Role.modeBg])
            .selectable(active, role = UiRole.RadioButton) { mode(i) }
            .heightIn(min = 36.dp).padding(horizontal = 5.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            Label(tr(labels[i]), if (active) Role.modeText else Role.text, 12, true)
        }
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
    val name = item.snapshot.name.ifBlank { ctx.getString(R.string.unnamed, time) }
    val portion = "${ctx.localized(item.portion.amount.raw())} ${ctx.unitName(item.portion.unit)}"
    val kcal = ctx.localized(listOf(item).total(0))
    val repeat = symbol == "+"
    Row(Modifier.fillMaxWidth().background(colors[Role.rowBg]).clickable(onClick = open)
        .heightIn(min = 28.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        BoxWithConstraints(Modifier.weight(1f)) {
            if (maxWidth < 242.dp * LocalDensity.current.fontScale || portion.length + kcal.length > 18) {
                Column(Modifier.padding(vertical = 5.dp)) {
                    Label(name, Role.itemName, 13, true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (time.isNotEmpty()) Label(time, Role.time, 11)
                        Label(portion, Role.portion, 11, false, Modifier.weight(1f))
                        Label(kcal, Role.itemKcal, 12, true)
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (time.isNotEmpty()) Label(time, Role.time, 11)
                    Label(name, Role.itemName, 13, true, Modifier.weight(1f))
                    Label(portion, Role.portion, 11)
                    Label(kcal, Role.itemKcal, 12, true)
                }
            }
        }
        Box(Modifier.widthIn(min = 36.dp).clip(rounded)
            .clickable(role = UiRole.Button, onClickLabel = tr(if (repeat) R.string.repeat_food else R.string.delete),
                onClick = click).padding(vertical = 3.dp), contentAlignment = Alignment.Center) {
            Label(symbol, if (repeat) Role.repeat else Role.remove, 18, true)
        }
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
        AdaptiveCells(2, 252.dp) { column, modifier ->
            if (column == 0) Label(ctx.getString(if (percent) R.string.goal_progress else R.string.consumed),
                Role.summaryText, 12, false, modifier)
            else Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End)) {
                listOf(R.string.amount_mode, R.string.percent_mode).forEachIndexed { index, id ->
                    val selected = (index == 1) == percent
                    Box(Modifier.clip(rounded).background(colors[if (selected) Role.active else Role.modeBg])
                        .border(1.dp, colors[if (selected) Role.active else Role.line], rounded)
                        .selectable(selected, role = UiRole.RadioButton) { if (!selected) toggle(!percent) }
                        .sizeIn(minWidth = 44.dp, minHeight = 32.dp).padding(horizontal = 8.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center) {
                        Label(ctx.getString(id), if (selected) Role.activeText else Role.modeText, 12, true)
                    }
                }
            }
        }
        AdaptiveCells(if (goal == null) 1 else 2, 244.dp) { i, modifier ->
            if (i == 0) Label(ctx.localized(energy.value(percent)), Role.energy, 26, true, modifier)
            else Box(modifier, contentAlignment = Alignment.CenterEnd) {
                Label(ctx.getString(R.string.goal_value,goal),Role.remaining,13,true)
            }
        }
        if (goal != null && !energy.partial && energy.amount != null) {
            val left = goal.toBigDecimal() - energy.amount
            Label(ctx.getString(if (left.signum() < 0) R.string.over_goal else R.string.left_goal,
                ctx.localized(left.abs().display())),if (left.signum() < 0) Role.warning else Role.remaining,12)
        }
        GoalBar(energy,Role.energy)
        AdaptiveCells(3, 268.dp) { i, modifier ->
            val name = listOf(R.string.protein,R.string.fat,R.string.carbs)[i]
            val role = listOf(Role.protein,Role.fat,Role.carbs)[i]
            val stat = stats[i+1]
            Column(modifier) {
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
        if (stats.any { it.partial }) Label(ctx.getString(R.string.partial),Role.warning,11)
        if (percent && stats.any { it.target == null }) Label(ctx.getString(R.string.missing_goal),Role.hint,11)
    }
}
