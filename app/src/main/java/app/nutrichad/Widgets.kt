package app.nutrichad

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer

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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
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
@Composable fun Action(s: String, modifier: Modifier = Modifier, primary: Boolean = false, tone:Role?=null,
                       click: () -> Unit) {
    Action(s,modifier,primary,tone,enabled=true,click=click)
}
@Composable fun Action(s:String,modifier:Modifier=Modifier,primary:Boolean=false,tone:Role?=null,
                       enabled:Boolean,click:()->Unit) {
    val border = if (primary) Modifier else Modifier.border(1.dp,colors[Role.line],rounded)
    Box(modifier.clip(rounded).background(colors[if (primary) Role.button else Role.card]).then(border)
        .clickable(enabled=enabled,role = UiRole.Button, onClick = click).sizeIn(minWidth = 48.dp, minHeight = 48.dp)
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

@Composable fun ClearFieldButton(label: String, click: () -> Unit) {
    val description = tr(R.string.clear_field, label)
    IconButton(onClick = click, modifier = Modifier.semantics { contentDescription = description }) {
        Text("×", color = colors[Role.hint], fontSize = 16.sp)
    }
}

@Composable fun Field(label: String, value: String, modifier: Modifier = Modifier,
                      numeric: Boolean = false, tone:Role?=null, change: (String) -> Unit) {
    OutlinedTextField(value,change,modifier,singleLine = true,label = { Text(label) },shape = rounded,
        trailingIcon = if (value.isEmpty()) null else { { ClearFieldButton(label) { change("") } } },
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
internal val diaryContentInset=6.dp
private val diaryMenuWidth=36.dp
private val diaryMenuTargetHeight=40.dp
private val diaryLabelGap=2.dp
private val diaryTightLabelGap=1.dp
private const val diaryDetailWeight=3.45f
private val diaryValueWeights=listOf(1f,1f,1f,1.3f)
private val diaryLabelStyle=TextStyle(fontSize=9.sp,lineHeight=12.sp,fontWeight=FontWeight.Bold)
private fun diaryValueStyle(weight:FontWeight)=TextStyle(fontSize=13.sp,lineHeight=17.sp,fontWeight=weight,
    fontFeatureSettings="tnum",textAlign=TextAlign.Center)

private fun TextMeasurer.diaryInkWidth(value:String,style:TextStyle):Float {
    val result=measure(value,style=style,softWrap=false,maxLines=1)
    return maxOf(result.size.width.toFloat(),
        if(value.isEmpty()) 0f else result.getBoundingBox(value.lastIndex).right)
}

@Composable fun DiaryCells(items:List<Item>?,open:(()->Unit)?=null,selected:Boolean=false,
                          name:String?=null,photo:String?=null,watermark:Boolean=false,photoColumn:Boolean=photo!=null,limitTitle:Boolean=false,detailText:String?=null,actions:(@Composable ()->Unit)?=null,
                          groupHeader:Boolean=false,grouped:Boolean=false,groupEnd:Boolean=false,product:@Composable RowScope.()->Unit) {
    val ctx=androidx.compose.ui.platform.LocalContext.current
    val isFood=open!=null
    val titles=listOf(tr(R.string.short_p),tr(R.string.short_f),tr(R.string.short_c),tr(R.string.diary_short_k))
    val values=remember(items,ctx.resources.configuration.locales[0]) {
        items?.let { group -> listOf(1,2,3,0).map { i ->
            ctx.localized(group.visibleWhole(i))
        } }
    }
    val tall=androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp>=700
    val shape=RoundedCornerShape(diaryRadius)
    val cardEdge=when {
        !grouped -> shape
        groupEnd -> RoundedCornerShape(bottomStart=diaryRadius,bottomEnd=diaryRadius)
        else -> RoundedCornerShape(0.dp)
    }
    val card=if(open==null) Modifier else Modifier.padding(bottom=diaryGap).clip(cardEdge)
        .then(if(selected) Modifier.border(1.dp,colors[Role.active],shape) else Modifier)
        .clickable(onClick=open)
    val thumb=if(tall) 48.dp else 40.dp
    // Only the existing side controls establish a minimum for the center content.
    // Longer text determines its own natural card height.
    val bodyMin=if(isFood) maxOf(if(photoColumn) thumb else 0.dp,
        if(actions!=null) diaryMenuTargetHeight else 0.dp) else 0.dp
    val meal=when {
        !isFood && items!=null -> Modifier.clip(if(groupHeader)
            RoundedCornerShape(topStart=diaryRadius,topEnd=diaryRadius) else RoundedCornerShape(6.dp))
            .background(colors[Role.card]).background(colors[Role.protein].copy(alpha=.17f))
        !isFood && watermark -> Modifier.background(colors[Role.bg].copy(alpha=.76f))
        else -> Modifier
    }
    Box(Modifier.fillMaxWidth().then(meal).then(card)) {
        Row(Modifier.fillMaxWidth()
            .padding(horizontal=diaryContentInset,vertical=if(isFood) diaryContentInset else 0.dp)
            .heightIn(min=if(isFood) { if(photoColumn) thumb else 0.dp } else if(tall) 22.dp else 20.dp),
            verticalAlignment=Alignment.CenterVertically) {
            if(photoColumn) Box(Modifier.width(thumb).align(Alignment.Top)) {
                val frame=Modifier.size(thumb).clip(shape).border(1.dp,colors[Role.itemName].copy(alpha=.28f),shape)
                if(photo!=null) PhotoView(photo,(ctx.applicationContext as NutriApp).store,thumb,
                    frame)
                else if(isFood) Box(frame,contentAlignment=Alignment.Center) {
                    Glyph.bowl.draw(Role.hint,20,Modifier.testTag("diaryPhotoPlaceholder"),opacity=.72f,stroke=1.65f)
                }
            }
            Column(Modifier.weight(1f).then(if(isFood) Modifier.align(Alignment.Top) else Modifier)
                .heightIn(min=bodyMin).padding(start=if(photoColumn) diaryContentInset else 10.dp),
                verticalArrangement=if(isFood) Arrangement.SpaceBetween else Arrangement.Top) {
                if(name!=null) Column {
                    Text(name,color=colors[Role.itemName],fontSize=17.sp,lineHeight=20.sp,fontWeight=FontWeight.SemiBold,
                        maxLines=if(limitTitle) 2 else Int.MAX_VALUE,
                        overflow=if(limitTitle) TextOverflow.Ellipsis else TextOverflow.Clip)
                    Spacer(Modifier.height(2.dp))
                }
                val measurer=rememberTextMeasurer()
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    // Compute one density from the shared viewport and font scale. The table keeps
                    // its same weighted cells. Inline labels may borrow an adjacent cell's trailing gap.
                    val inline=if(isFood && values!=null) with(LocalDensity.current) {
                        val unit=constraints.maxWidth/(diaryDetailWeight+diaryValueWeights.sum())
                        val labelBudget=(unit/3f).coerceAtLeast(1f)
                        fun labelWidths(style:TextStyle)=titles.map {
                            measurer.measure(it,style=style,softWrap=false,maxLines=1).size.width
                        }
                        val labelScale=(labelBudget/labelWidths(diaryLabelStyle).max().coerceAtLeast(1)).coerceAtMost(1f)
                        val labelStyle=diaryLabelStyle.copy(fontSize=(9f*labelScale).sp)
                        val tagWidths=labelWidths(labelStyle)
                        fun profile(size:TextUnit)=titles.indices.map { i ->
                            val sample=ctx.localized(if(i==3) "8888" else "888")
                            val weight=if(i==3) FontWeight.Bold else FontWeight.Medium
                            measurer.diaryInkWidth(sample,diaryValueStyle(weight).copy(fontSize=size)).coerceAtLeast(1f)
                        }
                        val baselineWidths=profile(13.sp)
                        fun fit(gap:Dp,widths:List<Float>):Float {
                            val gapPx=gap.roundToPx()+3 // weighted pixel rounding + separation from the previous value
                            return titles.indices.minOf { i ->
                                val cell=(unit*diaryValueWeights[i]-2.dp.roundToPx())/widths[i]
                                if(i==0) cell else {
                                    val distance=unit*(diaryValueWeights[i-1]+diaryValueWeights[i])/2
                                    minOf(cell,2*(distance-tagWidths[i]-gapPx)/(widths[i-1]+widths[i]))
                                }
                            }.coerceIn(.05f,1f)
                        }
                        val gap=if(fit(diaryLabelGap,baselineWidths)==1f) diaryLabelGap else diaryTightLabelGap
                        var scale=fit(gap,baselineWidths)
                        // Font hinting and platform font scaling can round a fitted size differently.
                        repeat(3) { scale*=fit(gap,profile((13f*scale).sp)) }
                        val numberFont=(13f*scale).sp
                        val budgets=profile(numberFont).map { kotlin.math.ceil(it).toInt()+1 }
                        val actualProteinWidth=measurer.diaryInkWidth(values[0],
                            diaryValueStyle(FontWeight.Medium).copy(fontSize=numberFont)).coerceAtMost(budgets[0].toFloat())
                        // Preserve the time/amount's original width. If a long last line and a wide P
                        // value happen to meet, fit only that small label into the remaining ink gap.
                        val leadingLabelStyle=detailText?.let { text ->
                            val detailWidth=(unit*diaryDetailWeight).toInt().coerceAtLeast(1)
                            val detail=measurer.measure(text,style=LocalTextStyle.current.copy(fontSize=12.sp,lineHeight=15.sp,
                                fontWeight=FontWeight.Medium),constraints=Constraints(maxWidth=detailWidth))
                            val paintEnd=detail.getLineRight((detail.lineCount-1).coerceAtLeast(0))
                            val firstCenter=detailWidth+unit/2f
                            val available=(firstCenter-actualProteinWidth/2f-gap.roundToPx()-paintEnd-2f).coerceAtLeast(1f)
                            val fit=(available/tagWidths[0].coerceAtLeast(1)).coerceAtMost(1f)
                            labelStyle.copy(fontSize=(labelStyle.fontSize.value*fit).sp)
                        } ?: labelStyle
                        DiaryInlineFit(gap,labelStyle,leadingLabelStyle,numberFont,budgets)
                    } else null
                    Row(verticalAlignment=Alignment.Bottom) {
                        Row(Modifier.weight(diaryDetailWeight),
                            verticalAlignment=Alignment.CenterVertically,content=product)
                        titles.forEachIndexed { i,title ->
                            val value=values?.get(i)
                            val color=colors[macroRoles[(i+1)%4]]
                            val fontWeight=if(i==3 || !isFood) FontWeight.Bold else FontWeight.Medium
                            val cell=Modifier.weight(diaryValueWeights[i]).padding(horizontal=1.dp)
                            if(value==null) Text(title,cell,color=color,fontSize=13.sp,lineHeight=17.sp,
                                textAlign=TextAlign.Center,fontWeight=fontWeight)
                            else DiaryNumber(value,cell,color,fontWeight,title,inline,i)
                        }
                    }
                }
            }
            Box(Modifier.width(diaryMenuWidth).align(Alignment.Top),contentAlignment=Alignment.TopEnd) { actions?.invoke() }
        }
    }
}

private data class DiaryInlineFit(val gap:Dp,val labelStyle:TextStyle,val leadingLabelStyle:TextStyle,
                                  val numberFont:TextUnit,val numberBudgets:List<Int>)
@Composable private fun DiaryNumber(value:String,modifier:Modifier,color:androidx.compose.ui.graphics.Color,fontWeight:FontWeight,
                                    label:String,inline:DiaryInlineFit?,index:Int) {
    val measurer=rememberTextMeasurer()
    val style=diaryValueStyle(fontWeight).copy(fontSize=inline?.numberFont ?: 13.sp)
    BoxWithConstraints(modifier,contentAlignment=Alignment.Center) {
        val available=minOf(constraints.maxWidth,inline?.numberBudgets?.get(index) ?: Int.MAX_VALUE)
        if(inline==null) {
            val width=measurer.measure(value,style=style,softWrap=false,maxLines=1).size.width
            val scale=if(width>available && available>1) (available-1f)/width else 1f
            Text(value,Modifier.fillMaxWidth(),color=color,style=style.copy(fontSize=(style.fontSize.value*scale).sp),
                softWrap=false,maxLines=1)
        } else {
            // Keep every digit of unusual values or a hinting outlier visible at its usual center.
            var valueStyle=style
            repeat(3) {
                val ink=measurer.diaryInkWidth(value,valueStyle)
                if(ink>available && available>1)
                    valueStyle=valueStyle.copy(fontSize=(valueStyle.fontSize.value*(available-1f)/ink).sp)
            }
            Layout(
                content={
                    Text(label,Modifier.testTag("diaryNutrientLabel$index"),color=color.copy(alpha=.78f),style=if(index==0) inline.leadingLabelStyle else inline.labelStyle,softWrap=false,maxLines=1)
                    Text(value,Modifier.testTag("diaryNutrientValue$index"),color=color,style=valueStyle,softWrap=false,maxLines=1)
                },
                modifier=Modifier.fillMaxWidth()
            ) { measurables,constraints ->
                val loose=constraints.copy(minWidth=0,minHeight=0)
                val tag=measurables[0].measure(loose)
                val number=measurables[1].measure(loose)
                val height=number.height
                val center=(constraints.maxWidth-number.width)/2
                val baseline=number[FirstBaseline]-tag[FirstBaseline]
                layout(constraints.maxWidth,height) {
                    number.placeRelative(center,0)
                    tag.placeRelative(center-inline.gap.roundToPx()-tag.width,
                        baseline.coerceIn(0,(height-tag.height).coerceAtLeast(0)))
                }
            }
        }
    }
}

@Composable fun DiaryLine(item:Item,time:String,open:()->Unit,repeat:()->Unit,delete:()->Unit,photoColumn:Boolean=item.snapshot.photoId!=null,limitTitle:Boolean=false,
                          grouped:Boolean=false,groupEnd:Boolean=false) {
    val ctx=androidx.compose.ui.platform.LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    val name=item.snapshot.name.ifBlank { tr(R.string.unnamed,time) }
    val portion=ctx.localized(item.portion.amount.raw())+" "+ctx.unitName(item.portion.unit)
    val detailText="$time · $portion"
    DiaryCells(listOf(item),open,menu,name,item.snapshot.photoId,photoColumn=photoColumn,limitTitle=limitTitle,
        detailText=detailText,grouped=grouped,groupEnd=groupEnd,actions={
        val description=tr(R.string.entry_menu)
        val menuTint=colors[if(menu) Role.active else Role.dim]
        // Compose expands the clickable region to the system minimum touch target.
        // Leave the painted glyph anchored to the padded content edge.
        Box(Modifier.size(diaryMenuWidth,diaryMenuTargetHeight).semantics { contentDescription=description }
            .clickable(role=UiRole.Button,onClickLabel=description) { menu=true },
            contentAlignment=Alignment.TopEnd) {
            Canvas(Modifier.size(width=4.dp,height=15.dp).testTag("diaryOverflowGlyph")) {
                val radius=size.width/2
                listOf(radius,size.height/2,size.height-radius).forEach {
                    drawCircle(menuTint,radius,Offset(size.width/2,it))
                }
            }
        }
        DropdownMenu(menu,{menu=false},modifier=Modifier.widthIn(min=194.dp),shape=rounded,containerColor=colors[Role.card]) {
            DropdownMenuItem({ Label(tr(R.string.duplicate),Role.text,15,true) },{ menu=false;repeat() },leadingIcon={ Glyph.copy.draw(Role.active) })
            HorizontalDivider(color=colors[Role.line])
            DropdownMenuItem({ Label(tr(R.string.delete),Role.danger,15,true) },{ menu=false;ask=true },leadingIcon={ Glyph.bin.draw(Role.danger) })
        }
    }) {
        Text(detailText,color=colors[Role.portion],fontSize=12.sp,lineHeight=15.sp,fontWeight=FontWeight.Medium)
    }
    if(ask) Confirm(tr(R.string.remove_line),"$name · $portion · $time",tr(R.string.delete),{ask=false}) {
        ask=false; delete()
    }
}

internal fun diaryWhole(value:java.math.BigDecimal?):String =
    value?.setScale(0,java.math.RoundingMode.HALF_UP)?.toPlainString() ?: "—"

private fun GoalProgress.diaryValue(asPercent:Boolean):String =
    if(asPercent) value(true).removeSuffix("*") else diaryWhole(amount)

@Composable fun Summary(rows:List<DiaryRow>,settings:Settings,day:String,toggle:(Boolean)->Unit,workouts:()->Unit) {
    val ctx=androidx.compose.ui.platform.LocalContext.current
    val stats=remember(rows,settings,day) { rows.map { it.second.item }.progress(settings,day) }
    val percent=settings.showPercent
    val energy=stats.first()
    val goal=settings.target(day)
    val extra=settings.workouts.filter { it.date==day }.sumOf { it.extra.toLong() }
    val last=rows.lastMealClock(day) ?: "—"
    val compact=androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp<700
    Column(Modifier.background(colors[Role.summaryBg],rounded).padding(horizontal=6.dp,vertical=if(compact) 3.dp else 5.dp),
        verticalArrangement=Arrangement.spacedBy(if(compact) 1.dp else 2.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Label(ctx.localized(energy.diaryValue(percent)),Role.energy,17,true)
            if(!percent) Label(" "+tr(R.string.short_kcal),Role.energy,12,true)
            CaffeineIndicator(Modifier.weight(1f),rows,day,settings)
            if(goal!=null && !energy.partial && energy.amount!=null) {
                val left=goal.toBigDecimal()-energy.amount
                Label(tr(if(left.signum()<0) R.string.over_goal else R.string.left_goal,
                    ctx.localized(diaryWhole(left.abs()))),Role.energy,12)
            }
        }
        GoalBar(energy,Role.energy)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Label(tr(R.string.short_goal)+" "+(goal ?: "—")+(if(extra==0L) "" else "  (+"+extra+" "+tr(R.string.workout_kcal)+")"),
                Role.energy,12,true,Modifier.clickable(onClick=workouts))
            Label(tr(R.string.last_meal)+" "+last,Role.summaryText,12)
        }
        Row(Modifier.clickable { toggle(!percent) },horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            listOf(R.string.short_p,R.string.short_f,R.string.short_c).forEachIndexed { i,id ->
                val role=listOf(Role.protein,Role.fat,Role.carbs)[i]
                val stat=stats[i+1]
                val target=stat.target?.let { diaryWhole(it) }
                val suffix=if(percent) "" else (target?.let { "/"+ctx.localized(it) } ?: "")+tr(R.string.grams)
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                    Label(tr(id)+" "+ctx.localized(stat.diaryValue(percent))+suffix,role,12,true)
                    GoalBar(stat,role)
                }
            }
        }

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
