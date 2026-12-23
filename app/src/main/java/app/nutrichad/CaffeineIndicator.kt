package app.nutrichad

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalConfiguration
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
    val context=LocalContext.current
    val locale=LocalConfiguration.current.locales[0]
    val reading by key(day,rows,hours,target) {
        produceState<Pair<Threshold,String?>?>(null,locale) {
            val history=withContext(Dispatchers.IO) { store.diaryDoses() }
            while(isActive) {
                val now=store.diary.clock.millis()
                value=withContext(Dispatchers.Default) {
                    history.thresholdOn(day,now,hours,target)?.let {
                        it to it.clockLabel(store.diary.zone(),locale)
                    }
                }
                delay(60000L-Math.floorMod(now,60000L))
            }
        }
    }
    val result=reading
    if(result==null) {
        Spacer(modifier)
        return
    }
    val dose=stringResource(R.string.residual_mg,Math.round(result.first.remainingMg).toString())
    val threshold=target.toBigDecimal().stripTrailingZeros().toPlainString()
    val clock=result.second
    val status=clock ?: "✓"
    val estimate=stringResource(R.string.model_hint)
    val explanation=if(clock==null) stringResource(R.string.caffeine_reached,threshold)
        else stringResource(R.string.caffeine_by,threshold)+" "+clock
    val hint=if(clock==null) "$explanation. $estimate" else estimate
    val description="$dose · $explanation. $estimate"
    val ink=colors[Role.summaryText]
    // Measure only the new content. The enclosing Row allocates exactly the former spacer width.
    Layout(modifier=modifier.clickable {
        android.widget.Toast.makeText(context,hint,android.widget.Toast.LENGTH_LONG).show()
    }.clearAndSetSemantics { contentDescription=description },content={
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            Icon(painterResource(R.drawable.caffeine_cup),null,Modifier.size(14.dp),tint=ink)
            Text(buildAnnotatedString {
                append(dose+" · ")
                withStyle(SpanStyle(fontWeight=FontWeight.Bold)) { append(status) }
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
