package app.nutrichad

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle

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
internal var variant by mutableIntStateOf(0)
val rounded = RoundedCornerShape(14.dp)
@Composable fun LocalDate.label(pattern: String) = format(DateTimeFormatter.ofPattern(pattern,androidx.compose.ui.platform.LocalConfiguration.current.locales[0]))
@Composable fun Label(s: String, role: Role = Role.text, size: Int = 14, bold: Boolean = false) =
    Label(s,role,size,bold,Modifier)
@Composable fun Label(s: String, role: Role, size: Int, bold: Boolean, modifier: Modifier) {
    Text(s,modifier,color = colors[role],fontSize = size.sp,lineHeight = (size+3).sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
}
@Composable fun Action(s: String, modifier: Modifier = Modifier, primary: Boolean = false, tone:Role?=null,
                       click: () -> Unit) {
    val border = if (primary) Modifier else Modifier.border(1.dp,colors[Role.line],rounded)
    Box(modifier.clip(rounded).background(colors[if (primary) Role.button else Role.card]).then(border)
        .clickable(role = UiRole.Button, onClick = click).sizeIn(minWidth = 48.dp, minHeight = 48.dp)
        .padding(horizontal = 10.dp, vertical = 7.dp), contentAlignment = Alignment.Center) {
        Text(s, color = colors[tone ?: if (primary) Role.buttonText else Role.text], fontWeight = FontWeight.Bold,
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
                      numeric: Boolean = false, tone:Role?=null, change: (String) -> Unit) {
    OutlinedTextField(value,change,modifier,singleLine = true,label = { Text(label) },shape = rounded,
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text),
        colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = colors[Role.field],
            unfocusedContainerColor = colors[Role.field],focusedTextColor = colors[tone ?: Role.fieldText],
            unfocusedTextColor = colors[tone ?: Role.fieldText],focusedBorderColor = colors[Role.focus],
            unfocusedBorderColor = colors[Role.line],focusedLabelColor=colors[tone ?: Role.active],unfocusedLabelColor = colors[tone ?: Role.hint]))
}
@Composable fun PhotoView(id: String?, store: Store, size:Dp=44.dp,modifier:Modifier=Modifier.size(size).clip(RoundedCornerShape(6.dp))) {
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
    image?.let { Image(it.asImageBitmap(),ctx.getString(R.string.photo),modifier,contentScale=androidx.compose.ui.layout.ContentScale.Crop) }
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
                        Label(kcal, Role.energy, 12, true)
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (time.isNotEmpty()) Label(time, Role.time, 11)
                    Label(name, Role.itemName, 13, true, Modifier.weight(1f))
                    Label(portion, Role.portion, 11)
                    Label(kcal, Role.energy, 12, true)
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

val macroRoles=listOf(Role.energy,Role.protein,Role.fat,Role.carbs)

@Composable fun NutrientLine(item:Item) {
    val ctx=androidx.compose.ui.platform.LocalContext.current
    val labels=listOf(R.string.short_kcal,R.string.short_p,R.string.short_f,R.string.short_c)
    Text(androidx.compose.ui.text.buildAnnotatedString {
        for(i in listOf(1,2,3,0)) {
            val value=ctx.localized(listOf(item).total(i))
            val title=ctx.getString(labels[i])
            pushStyle(androidx.compose.ui.text.SpanStyle(color=colors[macroRoles[i]]))
            append(if(i==0) "$value $title" else "$title $value   ")
            pop()
        }
    },fontSize=12.sp,lineHeight=16.sp)
}

internal val diaryGap=3.dp
internal val diaryRadius=10.dp

@Composable fun DiaryCells(items:List<Item>?,open:(()->Unit)?=null,selected:Boolean=false,
                          name:String?=null,photo:String?=null,watermark:Boolean=false,actions:(@Composable ()->Unit)?=null,product:@Composable RowScope.()->Unit) {
    val ctx=androidx.compose.ui.platform.LocalContext.current
    val isFood=open!=null
    val titles=listOf(R.string.short_p,R.string.short_f,R.string.short_c,R.string.short_kcal)
    val values=remember(items) {
        items?.let { group -> listOf(1,2,3,0).map { i ->
            group.total(i).replace(",0*","*").removeSuffix(",0")
        } }
    }
    val tall=androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp>=700
    val shape=RoundedCornerShape(diaryRadius)
    val card=if(open==null) Modifier else Modifier.padding(bottom=diaryGap).clip(shape)
        .then(if(selected) Modifier.border(1.dp,colors[Role.active],shape) else Modifier)
        .clickable(onClick=open)
    val thumb=if(tall) 48.dp else 40.dp
    val inset=if(photo==null) 0.dp else thumb-3.dp
    @Composable fun tile(w:Int,h:Int,modifier:Modifier=Modifier) {
        if(photo!=null) {
            val frame=RoundedCornerShape(6.dp)
            PhotoView(photo,(ctx.applicationContext as NutriApp).store,maxOf(w,h).dp,modifier.size(w.dp,h.dp)
                .clip(frame).border(1.dp,colors[Role.itemName].copy(alpha=.28f),frame))
        }
    }
    val meal=when {
        !isFood && items!=null -> Modifier.clip(RoundedCornerShape(6.dp))
            .background(colors[Role.card]).background(colors[Role.protein].copy(alpha=.17f))
        !isFood && watermark -> Modifier.background(colors[Role.bg].copy(alpha=.76f))
        else -> Modifier
    }
    Box(Modifier.fillMaxWidth().then(meal).then(card)) {
        if(photo!=null && variant==0) Box(Modifier.matchParentSize()) {
            PhotoView(photo,(ctx.applicationContext as NutriApp).store,thumb,Modifier.width(thumb).fillMaxHeight().clip(shape).border(1.dp,colors[Role.itemName].copy(alpha=.28f),shape))
        }
        Row(Modifier.fillMaxWidth().padding(start=10.dp)
            .heightIn(min=if(isFood) { if(tall) 54.dp else 40.dp } else if(tall) 22.dp else 20.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                if(name!=null) Row(Modifier.padding(start=if(variant==0) inset else 0.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text(name,Modifier.weight(1f,fill=variant!=6),color=colors[Role.itemName],fontSize=18.sp,lineHeight=20.sp,fontWeight=FontWeight.SemiBold)
                    if(photo!=null) when(variant) {
                        1 -> tile(30,30,Modifier.padding(start=4.dp,top=1.dp))
                        3 -> tile(56,36,Modifier.padding(start=4.dp))
                        6 -> tile(38,24,Modifier.padding(start=6.dp))
                    }
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.weight(3.45f),contentAlignment=Alignment.CenterStart) {
                        if(variant==4 && photo!=null) tile(34,22)
                        Row(Modifier.fillMaxWidth().padding(start=inset),verticalAlignment=Alignment.CenterVertically,content=product)
                    }
                    titles.forEachIndexed { i,id ->
                        Text(values?.get(i)?.let { ctx.localized(it) } ?: tr(id),Modifier.weight(if(i==3) 1.3f else 1f).padding(start=2.dp),
                            color=colors[macroRoles[(i+1)%4]],fontSize=if((values?.get(i)?.length ?: 0)>=5) 11.sp else if(isFood) 14.sp else 13.sp,lineHeight=17.sp,textAlign=TextAlign.End,
                            fontWeight=if(i==3 || !isFood) FontWeight.Bold else FontWeight.Medium)
                    }
                }
            }
            if(variant==2 && photo!=null) Column(Modifier.width(36.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                Box { actions?.invoke() }
                tile(32,32,Modifier.padding(bottom=2.dp))
            } else Box(Modifier.width(36.dp).align(if(variant==3 && photo!=null) Alignment.Top else Alignment.CenterVertically),contentAlignment=Alignment.Center) { actions?.invoke() }
        }
    }
}

@Composable fun DiaryLine(item:Item,time:String,open:()->Unit,repeat:()->Unit,delete:()->Unit) {
    val ctx=androidx.compose.ui.platform.LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    val name=item.snapshot.name.ifBlank { tr(R.string.unnamed,time) }
    val portion=ctx.localized(item.portion.amount.raw())+" "+ctx.unitName(item.portion.unit)
    DiaryCells(listOf(item),open,menu,name,item.snapshot.photoId,actions={
        Box(Modifier.size(36.dp,40.dp).clickable(role=UiRole.Button,onClickLabel=tr(R.string.entry_menu)) { menu=true },
            contentAlignment=Alignment.Center) { Label("⋮",if(menu) Role.active else Role.dim,23,true) }
        DropdownMenu(menu,{menu=false},modifier=Modifier.widthIn(min=194.dp),shape=rounded,containerColor=colors[Role.card]) {
            if(variant==5 && item.snapshot.photoId!=null) {
                PhotoView(item.snapshot.photoId,(ctx.applicationContext as NutriApp).store,170.dp,Modifier.padding(horizontal=12.dp).size(170.dp).clip(rounded))
            }
            DropdownMenuItem({ Label(tr(R.string.duplicate),Role.text,15,true) },{ menu=false;repeat() },leadingIcon={ Glyph.copy.draw(Role.active) })
            HorizontalDivider(color=colors[Role.line])
            DropdownMenuItem({ Label(tr(R.string.delete),Role.danger,15,true) },{ menu=false;ask=true },leadingIcon={ Glyph.bin.draw(Role.danger) })
        }
    }) {
        Text("$time · $portion",color=colors[Role.portion],fontSize=12.sp,lineHeight=15.sp,fontWeight=FontWeight.Medium)
    }
    if(ask) Confirm(tr(R.string.remove_line),"$name · $portion · $time",tr(R.string.delete),{ask=false}) {
        ask=false; delete()
    }
}

@Composable fun Summary(rows:List<DiaryRow>,settings:Settings,day:String,toggle:(Boolean)->Unit,workouts:()->Unit) {
    val ctx=androidx.compose.ui.platform.LocalContext.current
    val stats=remember(rows,settings,day) { rows.map { it.second.item }.progress(settings,day) }
    val percent=settings.showPercent
    val energy=stats.first()
    val goal=settings.target(day)
    val extra=settings.workouts.filter { it.date==day }.sumOf { it.extra.toLong() }
    val last=rows.maxOfOrNull { it.time().toLocalTime() }?.toString()?.take(5) ?: "—"
    val compact=androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp<700
    Column(Modifier.background(colors[Role.summaryBg],rounded).padding(horizontal=6.dp,vertical=if(compact) 3.dp else 5.dp),
        verticalArrangement=Arrangement.spacedBy(if(compact) 1.dp else 2.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Label(ctx.localized(energy.value(percent)),Role.energy,17,true)
            if(!percent) Label(" "+tr(R.string.short_kcal),Role.energy,12,true)
            CaffeineIndicator(Modifier.weight(1f),rows,day,settings)
            if(goal!=null && !energy.partial && energy.amount!=null) {
                val left=goal.toBigDecimal()-energy.amount
                Label(tr(if(left.signum()<0) R.string.over_goal else R.string.left_goal,
                    ctx.localized(left.abs().display())),Role.energy,12)
            }
        }
        GoalBar(energy,Role.energy)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Label(tr(R.string.short_goal)+" "+(goal ?: "—")+"  (+"+extra+" "+tr(R.string.workout_kcal)+")",
                Role.energy,12,true,Modifier.clickable(onClick=workouts))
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

private val nutrientPattern=Regex("""(?i)(kcal|calories|protein_g|fat_g|carbs_g|protein|fat|carbs|carbohydrate)"?\s*(?::|·)\s*(?:[0-9.,]+(?:kcal|g)?|null)|[0-9.,*—]+ kcal""")

internal fun tintedNutrients(content:String,palette:Palette):AnnotatedString {
    val builder=AnnotatedString.Builder(content)
    for(match in nutrientPattern.findAll(content)) {
        val role=when(match.groupValues[1].lowercase()) {
            "protein_g","protein" -> Role.protein
            "fat_g","fat" -> Role.fat
            "carbs_g","carbs","carbohydrate" -> Role.carbs
            else -> Role.energy
        }
        builder.addStyle(SpanStyle(color=palette[role]),match.range.first,match.range.last+1)
    }
    return builder.toAnnotatedString()
}
