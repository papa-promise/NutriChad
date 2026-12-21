package app.nutrichad

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

@Composable
internal fun CaffeineIndicator(modifier:Modifier,rows:List<DiaryRow>,day:String,settings:Settings) {
    val store=(LocalContext.current.applicationContext as NutriApp).store
    val hours=settings.caffeineHours
    val target=settings.caffeineTarget
    val reading by produceState<CaffeineReading?>(null,day,rows,hours,target) {
        value=null
        val history=withContext(Dispatchers.IO) { store.caffeineHistory() }
        while(isActive) {
            val now=store.diary.clock.millis()
            value=withContext(Dispatchers.Default) { history.at(now,hours,target) }
            delay(60000L-Math.floorMod(now,60000L))
        }
    }
    val result=reading
    if(result==null) {
        Spacer(modifier)
        return
    }
    val amount=result.mg?.let {
        val rounded=if(result.partial) kotlin.math.floor(it) else kotlin.math.round(it)
        (if(result.partial) "≥" else "")+rounded.toLong()
    } ?: "—"
    val dose=stringResource(R.string.residual_mg,amount)
    val description=stringResource(R.string.caffeine_countdown,dose,target.toBigDecimal().stripTrailingZeros().toPlainString(),result.countdown)+
        (if(result.partial) " "+stringResource(R.string.caffeine_incomplete) else "")+
        " "+stringResource(R.string.model_hint)
    val ink=colors[Role.summaryText]
    // Measure only the new content. The enclosing Row allocates exactly the former spacer width.
    Layout(modifier=modifier.clearAndSetSemantics { contentDescription=description },content={
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            Icon(painterResource(R.drawable.caffeine_cup),null,Modifier.size(14.dp),tint=ink)
            Text(buildAnnotatedString {
                append(dose+" · ")
                withStyle(SpanStyle(fontWeight=FontWeight.Bold)) { append(result.countdown) }
            },color=ink,fontSize=12.sp,lineHeight=15.sp,maxLines=1,softWrap=false)
        }
    }) { children,limits ->
        val child=children.single().measure(Constraints())
        val width=limits.maxWidth
        val height=minOf(limits.maxHeight,15.sp.roundToPx())
        val scale=minOf(1f,width.toFloat()/child.width,height.toFloat()/child.height)
        layout(width,height) {
            child.placeWithLayer((width-child.width)/2,(height-child.height)/2) {
                scaleX=scale
                scaleY=scale
                transformOrigin=TransformOrigin.Center
            }
        }
    }
}
