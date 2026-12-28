package app.nutrichad

import android.content.*
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import android.text.StaticLayout
import java.io.*
import java.util.zip.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import androidx.compose.ui.text.AnnotatedString
import kotlinx.coroutines.*
import java.time.LocalDate

@Composable fun DayShare(day:LocalDate,data:ViewData,format:String,close:()->Unit) {
    val ctx=LocalContext.current
    val palette=colors
    val scope=rememberCoroutineScope()
    var text by remember { mutableStateOf<AnnotatedString?>(null) }
    var image by remember { mutableStateOf<DayPoster?>(null) }
    var copied by remember { mutableStateOf(false) }
    var cached by remember(day,data,format,palette) { mutableStateOf<android.net.Uri?>(null) }
    var sending by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var oversized by remember(day,data) { mutableStateOf(false) }
    LaunchedEffect(day,format,data,palette) {
        try {
            if(format=="png") image=withContext(Dispatchers.Default) { dayImage(ctx,day,data,palette) }
            else text=withContext(Dispatchers.Default) { tintedNutrients(dayContent(ctx,day,data,format=="json"),palette) }
        } catch(e:CancellationException) { throw e }
        catch(_:Exception) { failed=true }
    }
    Dialog(close,DialogProperties(usePlatformDefaultWidth=false)) {
        Column(Modifier.fillMaxSize().background(colors[Role.bg]).safeDrawingPadding().padding(horizontal=if(format=="png") 3.dp else 12.dp,vertical=12.dp),
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            val controls=Modifier.fillMaxWidth().padding(horizontal=if(format=="png") 9.dp else 0.dp)
            Action("‹  $day  ·  "+format.uppercase(),controls,click=close)
            val poster=image
            LaunchedEffect(copied) {
                if(copied) {
                    delay(4500)
                    copied=false
                }
            }
            fun deliver(copy:Boolean) {
                if(sending) return
                sending=true
                failed=false
                scope.launch {
                    try {
                        val content=if(copy && format=="json") withContext(Dispatchers.Default) {
                            dailyJson(day,data,true)
                        } else text?.text
                        val mime=when(format) {
                            "png" -> "image/png"
                            "json" -> "application/json"
                            else -> "text/plain"
                        }
                        val stream=content==null || (!copy && (format=="json" || content.length>100000))
                        val uri=if(!stream) null else cached ?: withContext(Dispatchers.IO) {
                            val dir=File(ctx.cacheDir,"day-images").apply { mkdirs() }
                            dir.listFiles()?.filter { it.lastModified()<System.currentTimeMillis()-86400000 }?.forEach { it.delete() }
                            val file=File.createTempFile("NutriChad-$day-", ".$format",dir)
                            file.outputStream().buffered().use { out ->
                                if(content!=null) out.write(content.toByteArray())
                                else requireNotNull(poster).writeTo(out)
                            }
                            FileProvider.getUriForFile(ctx,ctx.packageName+".days",file)
                        }.also { cached=it }
                        val title="NutriChad $day"
                        val clip=if(uri!=null) ClipData.newUri(ctx.contentResolver,title,uri)
                            else ClipData.newPlainText(title,content)
                        if(copy) {
                            ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                            copied=true
                        } else {
                            val send=Intent(Intent.ACTION_SEND).apply {
                                type=if(uri==null) "text/plain" else mime
                                putExtra(Intent.EXTRA_TITLE,title)
                                if(uri!=null) {
                                    putExtra(Intent.EXTRA_STREAM,uri)
                                    clipData=clip
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                } else putExtra(Intent.EXTRA_TEXT,content)
                            }
                            ctx.startActivity(Intent.createChooser(send,null))
                        }
                    } catch(e:CancellationException) { throw e }
                    catch(_:AiCopyLimit) {
                        oversized=true
                    }
                    catch(_:Exception) { failed=true }
                    finally { sending=false }
                }
            }
            if(text!=null || poster!=null || failed) {
                Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max=420.dp).padding(horizontal=10.dp),
                    verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    if(failed || oversized) Label(tr(if(failed) R.string.failed else R.string.ai_copy_limit),Role.warning)
                    if(sending) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if(text!=null || poster!=null) Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        ShareButton(tr(if(copied) R.string.day_copied else R.string.copy_day),Glyph.copy,
                            Modifier.weight(1f),false) { deliver(true) }
                        ShareButton(tr(R.string.share_action),Glyph.share,Modifier.weight(1f),true) { deliver(false) }
                    }
                }
            }
            // Keep actions in the safe top area, independent of the scrollable preview height.
            if(poster!=null) {
                LazyColumn(Modifier.weight(1f).fillMaxWidth(),contentPadding=PaddingValues(bottom=32.dp)) {
                    items(poster.count) { i ->
                        val part by produceState<Bitmap?>(null,poster,i) {
                            value=withContext(Dispatchers.Default) { poster.render(i) }
                        }
                        val size=Modifier.fillMaxWidth().aspectRatio(1080f/poster.heightAt(i))
                        part?.let { Image(it.asImageBitmap(),tr(R.string.day_image),size,filterQuality=androidx.compose.ui.graphics.FilterQuality.Medium) } ?: Spacer(size)
                    }
                }
            } else Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom=32.dp)) {
                if(!failed && text==null) LinearProgressIndicator()
                text?.let { SelectionContainer { Text(it,Modifier.fillMaxWidth()
                    .background(colors[Role.field],rounded).padding(12.dp),color=colors[Role.fieldText]) } }
            }
        }
    }
}

@Composable private fun ShareButton(title:String,icon:Glyph,modifier:Modifier,primary:Boolean,click:()->Unit) {
    val ink=if(primary) Role.buttonText else Role.text
    Surface(onClick=click,modifier=modifier,shape=rounded,shadowElevation=8.dp,
        border=BorderStroke(1.dp,colors[if(primary) Role.button else Role.dim]),
        color=colors[if(primary) Role.button else Role.card],contentColor=colors[ink]) {
        Row(Modifier.heightIn(min=56.dp).padding(horizontal=6.dp,vertical=8.dp),
            horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
            icon.draw(ink,19)
            Spacer(Modifier.width(6.dp))
            Label(title,ink,14,true)
        }
    }
}

internal class DayPoster(val height:Int,private val draw:(Canvas,Int,Int)->Unit) {
    private val strip=2048
    val count=(height+strip-1)/strip
    fun heightAt(i:Int)=minOf(strip,height-i*strip)
    fun render(i:Int):Bitmap {
        val bitmap=createBitmap(1080,heightAt(i))
        val canvas=Canvas(bitmap)
        canvas.translate(0f,-i*strip.toFloat())
        draw(canvas,i*strip,i*strip+bitmap.height)
        return bitmap
    }

    // One PNG stream, independent of GPU texture limits. Only one strip is encoded at a time.
    fun writeTo(output:OutputStream) {
        if(count==1) {
            check(render(0).compress(Bitmap.CompressFormat.PNG,100,output))
            return
        }
        val out=DataOutputStream(output)
        fun chunk(type:String,bytes:ByteArray,offset:Int=0,length:Int=bytes.size) {
            val tag=type.toByteArray(Charsets.US_ASCII)
            val crc=CRC32().apply { update(tag); update(bytes,offset,length) }
            out.writeInt(length)
            out.write(tag)
            out.write(bytes,offset,length)
            out.writeInt(crc.value.toInt())
        }
        out.writeLong(0x89504E470D0A1A0AuL.toLong())
        chunk("IHDR",java.nio.ByteBuffer.allocate(13).putInt(1080).putInt(height)
            .put(byteArrayOf(8,6,0,0,0)).array())
        val chunks=object:OutputStream() {
            override fun write(b:Int)=chunk("IDAT",byteArrayOf(b.toByte()))
            override fun write(b:ByteArray,off:Int,len:Int)=chunk("IDAT",b,off,len)
        }
        val pixels=IntArray(1080)
        val scan=ByteArray(1+1080*4)
        val compressor=Deflater(Deflater.BEST_SPEED)
        try {
            DeflaterOutputStream(chunks,compressor,32768).use { stream ->
                repeat(count) { i ->
                    val tile=render(i)
                    for(y in 0 until tile.height) {
                        tile.getPixels(pixels,0,1080,0,y,1080,1)
                        var k=1
                        for(argb in pixels) {
                            scan[k++]=(argb ushr 16).toByte()
                            scan[k++]=(argb ushr 8).toByte()
                            scan[k++]=argb.toByte()
                            scan[k++]=(argb ushr 24).toByte()
                        }
                        stream.write(scan)
                    }
                    tile.recycle()
                }
            }
        } finally { compressor.end() }
        chunk("IEND",byteArrayOf())
    }
}

internal fun dayImage(ctx:Context,day:LocalDate,data:ViewData,palette:Palette):DayPoster {
    val rows=data.rows.inDiaryOrder(data.settings)
    val titlePaint=TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color=palette[Role.itemName].toArgb()
        typeface=Typeface.DEFAULT_BOLD
        textSize=36f
    }
    val titles=rows.map { row ->
        val title=row.second.item.snapshot.name.ifBlank { ctx.getString(R.string.unnamed,row.time().toLocalTime().toString().take(5)) }
        StaticLayout.Builder.obtain(title,0,title.length,titlePaint,435).setIncludePad(false).build()
    }
    val goal=ctx.shareGoal(data.settings,day.toString())
    val offsets=titles.runningFold(172) { y,title -> y+title.height+70 }
    val height=offsets.last()+318+(if(goal!=null) 52 else 0)
    val stats=rows.map { it.second.item }.progress(data.settings,day.toString())
    val chad=if(data.settings.hideChad) null else Chad(ctx,palette)
    return DayPoster(height) { c,start,end ->
        val p=TextPaint(Paint.ANTI_ALIAS_FLAG)
        fun ink(role:Role)=palette[role].toArgb()
        fun box(x:Int,y:Int,w:Int,h:Int,role:Role,r:Float=18f) {
            p.color=if(role==Role.foodBg) palette.foodSurface(chad!=null).toArgb() else ink(role)
            c.drawRoundRect(x.toFloat(),y.toFloat(),(x+w).toFloat(),(y+h).toFloat(),r,r,p)
        }
        fun label(value:String,x:Int,y:Int,size:Int,role:Role,width:Int,end:Boolean=false,bold:Boolean=false) {
            p.color=ink(role)
            p.typeface=if(bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            p.textSize=size.toFloat()
            val measured=p.measureText(value)
            if(measured>width) p.textSize*=maxOf(0.65f,width/measured)
            p.textAlign=if(end) Paint.Align.RIGHT else Paint.Align.LEFT
            c.drawText(TextUtils.ellipsize(value,p,width.toFloat(),TextUtils.TruncateAt.END).toString(),x.toFloat(),y.toFloat(),p)
        }
        val names=listOf(R.string.short_kcal,R.string.short_p,R.string.short_f,R.string.short_c).map { ctx.getString(it) }
        val order=listOf(1,2,3,0)
        val ends=listOf(618,746,874,1018)
        c.drawColor(ink(Role.bg))
        val span=offsets.last()-172
        if(span<180) chad?.draw(c,570f,80f,150f)
        else chad?.draw(c,540f,172f+span/2f,minOf(900f,span*0.94f))
        label("NutriChad",48,78,50,Role.active,540,bold=true)
        label(day.toString(),1032,76,36,Role.headerText,440,true,true)
        label(ctx.getString(R.string.product_column),60,149,33,Role.dim,410)
        order.forEachIndexed { j,i -> label(names[i],ends[j],149,33,macroRoles[i],120,true,true) }
        rows.forEachIndexed { index,row ->
            val item=row.second.item
            val y=offsets[index]
            val h=offsets[index+1]-y-10
            if(y>=end || y+h<start) return@forEachIndexed
            box(32,y,1016,h,Role.foodBg)
            c.withTranslation(60f,y+11f) { titles[index].draw(this) }
            val amount=ctx.localized(item.portion.amount.raw())+" "+ctx.unitName(item.portion.unit)
            label(row.time().toLocalTime().toString().take(5)+"   ·   "+amount,60,y+h-16,31,Role.portion,430)
            order.forEachIndexed { j,i ->
                val value=listOf(item).visibleWhole(i)
                label(value,ends[j],y+h/2+13,38,macroRoles[i],124,true,true)
            }
        }
        val top=offsets.last()+26
        box(32,top,1016,250+(if(goal!=null) 52 else 0),Role.summaryBg,28f)
        if(goal!=null) label(goal,64,top+278,32,Role.summaryText,952,bold=true)
        stats.forEachIndexed { i,stat ->
            val x=64+if(i==0) 0 else (i-1)*322
            val y=top+if(i==0) 66 else 177
            val w=if(i==0) 952 else 305
            val role=macroRoles[i]
            val target=stat.target?.let { " / "+diaryWhole(it) }.orEmpty()
            val unit=if(i==0) "" else ctx.getString(R.string.grams)
            label(names[i]+"  "+diaryWhole(stat.amount)+target+unit,x,y,if(i==0) 46 else 33,role,w,bold=true)
            box(x,y+21,w,14,Role.track)
            val filled=((stat.percent?.toFloat() ?: 0f).coerceIn(0f,100f)*w/100).toInt()
            if(filled>0) box(x,y+21,filled,14,role)
        }
    }
}
