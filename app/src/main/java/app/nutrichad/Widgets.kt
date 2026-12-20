package app.nutrichad

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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


@Composable fun GroupModes(grouping: Int, mode: (Int) -> Unit) {
    val labels = listOf(R.string.no_groups, R.string.by_time, R.string.by_hand)
    Row(Modifier.fillMaxWidth().padding(vertical=6.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed { i,label ->
            val active = i == grouping
            Box(Modifier.weight(1f).clip(rounded).background(colors[if (active) Role.modeSelected else Role.modeBg])
                .selectable(active, role = UiRole.RadioButton) { mode(i) }
                .heightIn(min = 36.dp).padding(horizontal = 5.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                Label(tr(label), if (active) Role.modeText else Role.text, 12, true)
            }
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
@Composable fun PhotoView(id: String?, store: Store, size:Dp=44.dp) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    if (id == null) return
    val pixels=with(LocalDensity.current) { size.roundToPx() }
    val image by produceState<android.graphics.Bitmap?>(null,id,pixels) {
        value = withContext(Dispatchers.IO) {
            store.image(id)?.let { bytes ->
                val options=android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds=true; inSampleSize=1 }
                android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
                options.inJustDecodeBounds=false
                while(minOf(options.outWidth,options.outHeight)/options.inSampleSize >= pixels*2) {
                    options.inSampleSize*=2
                }
                android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
            }
        }
    }
    image?.let { Image(it.asImageBitmap(),ctx.getString(R.string.photo),Modifier.size(size).clip(RoundedCornerShape(6.dp)),contentScale=androidx.compose.ui.layout.ContentScale.Crop) }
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
    Box(Modifier.fillMaxWidth().height(3.dp).clip(rounded)
        .background(colors[Role.track])) {
        Box(Modifier.fillMaxWidth(ratio).fillMaxHeight().background(colors[role]))
    }
}

@Composable fun HeaderButton(text:String,role:Role=Role.active,description:String=text,click:()->Unit) {
    Box(Modifier.size(42.dp).semantics { contentDescription=description }
        .clickable(role=UiRole.Button,onClick=click),contentAlignment=Alignment.Center) {
        Label(text,role,22,true)
    }
}

@Composable fun DiaryCells(items:List<Item>?,open:(()->Unit)?=null,repeat:(()->Unit)?=null,
                          product:@Composable RowScope.()->Unit) {
    val ctx=androidx.compose.ui.platform.LocalContext.current
    val isFood=open!=null
    val titles=listOf(R.string.short_p,R.string.short_f,R.string.short_c,R.string.short_kcal)
    val values=remember(items) {
        items?.let { group -> listOf(1,2,3,0).map { i ->
            group.total(i).replace(",0*","*").removeSuffix(",0")
        } }
    }
    val tall=androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp>=700
    val height=if(tall) 54.dp else 46.dp
    val large=LocalDensity.current.fontScale>1.18f
    Row(Modifier.fillMaxWidth().background(colors[when {
        isFood -> Role.rowBg
        items==null -> Role.headerBg
        else -> Role.groupBg
    }]).then(if(open!=null) Modifier.clickable(onClick=open) else Modifier)
        .heightIn(min=if(isFood) height else 25.dp),verticalAlignment=Alignment.CenterVertically) {
        Row(Modifier.weight(if(large) 3f else 3.65f),verticalAlignment=Alignment.CenterVertically,content=product)
        titles.forEachIndexed { i,id ->
            val role=when {
                items==null -> Role.dim
                i==3 -> Role.itemKcal
                !isFood -> Role.groupText
                else -> Role.text
            }
            Text(values?.get(i)?.let { ctx.localized(it) } ?: tr(id),Modifier.weight(if(i==3) 1.35f else 1f),
                color=colors[role],fontSize=if(isFood) 14.sp else 13.sp,lineHeight=17.sp,textAlign=TextAlign.End,
                fontWeight=if(i==3 || !isFood) FontWeight.Bold else FontWeight.Normal)
        }
        if(repeat==null) Spacer(Modifier.width(30.dp))
        else Box(Modifier.width(30.dp).height(height).clickable(onClickLabel=tr(R.string.repeat_food),onClick=repeat),
            contentAlignment=Alignment.Center) { Label("+",Role.repeat,21,true) }
    }
}

@Composable fun DiaryLine(item:Item,time:String,open:()->Unit,repeat:()->Unit) {
    val ctx=androidx.compose.ui.platform.LocalContext.current
    DiaryCells(listOf(item),open,repeat) {
        if(item.snapshot.photoId!=null) {
            PhotoView(item.snapshot.photoId,(ctx.applicationContext as NutriApp).store,32.dp)
            Spacer(Modifier.width(4.dp))
        }
        Column(Modifier.weight(1f).padding(top=3.dp,bottom=3.dp,end=3.dp),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            Text(item.snapshot.name.ifBlank { tr(R.string.unnamed,time) },color=colors[Role.itemName],
                fontSize=18.sp,lineHeight=21.sp,fontWeight=FontWeight.SemiBold)
            Text("$time · "+ctx.localized(item.portion.amount.raw())+" "+ctx.unitName(item.portion.unit),
                color=colors[Role.portion],fontSize=13.sp,lineHeight=16.sp)
        }
    }
}

@Composable fun Summary(rows:List<DiaryRow>,settings:Settings,day:String,toggle:(Boolean)->Unit,workouts:()->Unit) {
    val ctx=androidx.compose.ui.platform.LocalContext.current
    val stats=remember(rows,settings,day) { rows.map { it.second.item }.progress(settings,day) }
    val percent=settings.showPercent
    val energy=stats.first()
    val goal=settings.target(day)
    val extra=settings.workouts.filter { it.date==day }.sumOf { it.extra.toLong() }
    val last=rows.firstOrNull()?.time()?.toLocalTime()?.toString()?.take(5) ?: "—"
    Column(Modifier.background(colors[Role.summaryBg],rounded).padding(horizontal=6.dp,vertical=5.dp),
        verticalArrangement=Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Label(ctx.localized(energy.value(percent)),Role.energy,17,true)
            if(!percent) Label(" "+tr(R.string.short_kcal),Role.energy,12,true)
            Spacer(Modifier.weight(1f))
            if(goal!=null && !energy.partial && energy.amount!=null) {
                val left=goal.toBigDecimal()-energy.amount
                Label(tr(if(left.signum()<0) R.string.over_goal else R.string.left_goal,
                    ctx.localized(left.abs().display())),if(left.signum()<0) Role.warning else Role.remaining,12)
            }
        }
        GoalBar(energy,Role.energy)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Label(tr(R.string.short_goal)+" "+(goal ?: "—")+"  (+"+extra+" "+tr(R.string.workout_kcal)+")",
                Role.workout,12,true,Modifier.clickable(onClick=workouts))
            Label(tr(R.string.last_meal)+" "+last,Role.summaryText,12)
        }
        Row(Modifier.clickable { toggle(!percent) },horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            listOf(R.string.short_p,R.string.short_f,R.string.short_c).forEachIndexed { i,id ->
                val role=listOf(Role.protein,Role.fat,Role.carbs)[i]
                val stat=stats[i+1]
                val target=stat.target?.setScale(1,java.math.RoundingMode.HALF_UP)?.stripTrailingZeros()?.toPlainString()
                val suffix=if(percent) "" else (target?.let { "/"+ctx.localized(it) } ?: "")+tr(R.string.grams)
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                    Label(tr(id)+" "+ctx.localized(stat.value(percent))+suffix,role,12,true)
                    GoalBar(stat,role)
                }
            }
        }
        if(stats.any { it.partial }) Label(tr(R.string.partial),Role.warning,11)
        if(percent && stats.any { it.target==null }) Label(tr(R.string.missing_goal),Role.hint,11)
    }
}
