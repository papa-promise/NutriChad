package app.nutrichad

import android.app.DatePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.PersistableBundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.LocalDate
import kotlinx.coroutines.*

@Composable internal fun AiRangeShare(day:LocalDate,store:Store,close:()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var from by rememberSaveable(day) { mutableStateOf(day.toString()) }
    var to by rememberSaveable(day) { mutableStateOf(day.toString()) }
    var confirmed by rememberSaveable(day) { mutableStateOf(false) }
    var choosingFile by rememberSaveable(day) { mutableStateOf(false) }
    var oversized by rememberSaveable(from,to) { mutableStateOf(false) }
    var message by rememberSaveable(day) { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val start=LocalDate.parse(from)
    val end=LocalDate.parse(to)
    val range=if(start<=end) AiDateRange(start,end) else null
    val blocked=busy || choosingFile
    fun leave() {
        if(blocked) return
        if(confirmed) {
            confirmed=false
            message=0
        } else close()
    }
    fun <T> deliver(work:suspend ()->T, done:(T)->Unit) {
        if(busy) return
        busy=true
        message=0
        scope.launch {
            try {
                done(withContext(Dispatchers.IO) { work() })
            } catch (_:AiCopyLimit) {
                oversized=true
                message=R.string.ai_copy_limit
            } catch(e:CancellationException) {
                throw e
            } catch (_:Exception) {
                message=R.string.ai_export_failed
            } finally { busy=false }
        }
    }
    val destination=rememberLauncherForActivityResult(CreateDocument("text/plain")) { uri ->
        choosingFile=false
        if(uri!=null && range!=null) deliver({
            val job=currentCoroutineContext()
            writeAiRangeDocument(context,uri) { store.writeAiRange(range,it) { job.ensureActive() } }
        }) { message=R.string.ai_export_saved }
    }
    fun datePicker(current:LocalDate,pick:(LocalDate)->Unit) {
        DatePickerDialog(context,{ _,year,month,date -> pick(LocalDate.of(year,month+1,date)) },
            current.year,current.monthValue-1,current.dayOfMonth).show()
    }

    Dialog(::leave,DialogProperties(usePlatformDefaultWidth=false,dismissOnBackPress=!blocked,dismissOnClickOutside=false)) {
        Surface(Modifier.fillMaxSize(),color=colors[Role.bg]) {
            Box(Modifier.fillMaxSize().safeDrawingPadding(),contentAlignment=Alignment.TopCenter) {
                Column(Modifier.widthIn(max=444.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp)
                    .testTag("ai-range-body"),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    Action("‹  AI",Modifier.fillMaxWidth(),click=::leave)
                    if(!confirmed) {
                        Label(tr(R.string.ai_date_range),Role.headerText,20,true)
                        Label(tr(R.string.ai_range_hint),Role.hint,14)
                        AiDateField(tr(R.string.ai_from),from) { datePicker(start) { from=it.toString(); message=0 } }
                        AiDateField(tr(R.string.ai_to),to) { datePicker(end) { to=it.toString(); message=0 } }
                        if(range!=null) Action(tr(R.string.ai_continue),Modifier.fillMaxWidth(),true) { confirmed=true; message=0 }
                        else Label(tr(R.string.ai_range_order),Role.warning,14)
                    } else if(range!=null) {
                        Label(tr(R.string.ai_range_display,from,to),Role.headerText,20,true)
                        AiRangeButtons(enabled=!blocked,canCopy=!oversized,
                            copy={
                                deliver({
                                    val job=currentCoroutineContext()
                                    aiClipboardText { store.writeAiRange(range,it) { job.ensureActive() } }
                                }) { text ->
                                    val clip=ClipData.newPlainText(range.fileName,text)
                                    clip.description.extras=PersistableBundle().apply {
                                        putBoolean("android.content.extra.IS_SENSITIVE",true)
                                    }
                                    requireNotNull(context.getSystemService(ClipboardManager::class.java)).setPrimaryClip(clip)
                                    message=R.string.day_copied
                                }
                            },
                            share={
                                deliver({
                                    val job=currentCoroutineContext()
                                    prepareAiRangeShare(context,range) { store.writeAiRange(range,it) { job.ensureActive() } }
                                }) { file -> context.startActivity(Intent.createChooser(file,null)) }
                            },
                            save={
                                choosingFile=true
                                message=0
                                try { destination.launch(range.fileName) }
                                catch (_:Exception) { choosingFile=false; message=R.string.ai_export_failed }
                            })
                        if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if(oversized) Label(tr(R.string.ai_copy_limit),Role.warning,14)
                        if(message!=0 && message!=R.string.ai_copy_limit) Label(tr(message),
                            if(message==R.string.ai_export_failed) Role.warning else Role.hint,14)
                    }
                }
            }
        }
    }
}

@Composable private fun AiDateField(label:String,date:String,pick:()->Unit) {
    Surface(onClick=pick,modifier=Modifier.fillMaxWidth(),shape=rounded,
        border=BorderStroke(1.dp,colors[Role.line]),color=colors[Role.card]) {
        Row(Modifier.heightIn(min=52.dp).padding(horizontal=12.dp,vertical=6.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Label(label,Role.hint,13)
                Label(date,Role.text,16,true)
            }
            Glyph.calendar.draw(Role.dim,18)
        }
    }
}

@Composable internal fun AiRangeButtons(enabled:Boolean,canCopy:Boolean,copy:()->Unit,share:()->Unit,save:()->Unit) {
    val labels=listOf(tr(R.string.copy_day),tr(R.string.share_action),tr(R.string.ai_save_txt))
    val icons=listOf(Glyph.copy,Glyph.share,Glyph.download)
    val names=listOf("copy","share","save")
    val actions=listOf(copy,share,save)
    val style=TextStyle(fontSize=14.sp,lineHeight=18.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
    val density=LocalDensity.current
    val measure=rememberTextMeasurer()
    val iconSize=18.dp
    val gap=5.dp
    val preferredPadding=5.dp
    val spacing=8.dp
    val textLayouts=labels.map { measure.measure(it,style,softWrap=false,maxLines=1) }
    // Give each label the actual measured width/height plus pixel-rounding slack.
    // Using the same foundation style for measurement and layout avoids inheriting
    // different typography/line constraints from the host Material surface.
    val labelWidths=with(density) { textLayouts.map { (it.size.width+2).toDp() } }
    val labelHeight=with(density) { (textLayouts.maxOf { it.size.height }+2).toDp() }
    val height=maxOf(56.dp,labelHeight+16.dp,iconSize+16.dp)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val buttonWidth=(maxWidth-spacing*2f)/3f
        val contentWidth=labelWidths.max()+iconSize+gap
        val fittedPadding=(buttonWidth-contentWidth)/2f
        // At narrow widths reduce padding uniformly, not label size or inter-button spacing.
        val inRow=fittedPadding>=3.dp
        val pad=if(inRow) minOf(preferredPadding,fittedPadding) else preferredPadding
        @Composable fun button(i:Int,modifier:Modifier) {
            val primary=i==2
            val allowed=enabled && (i!=0 || canCopy)
            val tone=if(!allowed) Role.dim else if(primary) Role.buttonText else Role.text
            Surface(onClick=actions[i],enabled=allowed,modifier=modifier.height(height).testTag("ai-action-${names[i]}"),
                shape=rounded,border=BorderStroke(1.dp,colors[if(allowed && primary) Role.button else Role.dim]),
                color=colors[if(allowed && primary) Role.button else Role.card]) {
                Row(Modifier.fillMaxSize().padding(horizontal=pad),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(gap,Alignment.CenterHorizontally)) {
                    icons[i].draw(tone,18,Modifier.testTag("ai-icon-${names[i]}"))
                    BasicText(labels[i],style=style.copy(color=colors[tone]),softWrap=false,maxLines=1,
                        modifier=Modifier.width(labelWidths[i]).height(labelHeight).testTag("ai-label-${names[i]}"))
                }
            }
        }
        if(inRow) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(spacing)) {
            repeat(3) { button(it,Modifier.weight(1f)) }
        } else Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(spacing)) {
            repeat(3) { button(it,Modifier.fillMaxWidth()) }
        }
    }
}
