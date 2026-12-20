package app.nutrichad

import android.animation.ValueAnimator
import android.view.Choreographer
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.PathParser
import androidx.core.graphics.withSave

// Keep the same separation between the portrait and food text in the diary and PNG.
internal fun Palette.foodSurface(watermark:Boolean):androidx.compose.ui.graphics.Color {
    val surface=this[Role.foodBg]
    return if(watermark) surface.copy(alpha=surface.alpha*0.88f) else surface
}

// Same path and even-odd cutouts as the adaptive launcher foreground.
internal class Chad(ctx:Context,palette:Palette,opacity:Float=0.095f) {
    private val face=PathParser.createPathFromPathData(ctx.getString(R.string.chad_path))!!.apply {
        fillType=Path.FillType.EVEN_ODD
    }
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        val tone=palette[Role.chad]
        color=tone.copy(alpha=tone.alpha*opacity).toArgb()
    }
    fun draw(canvas:Canvas,x:Float,y:Float,side:Float) {
        canvas.withSave {
            translate(x,y)
            scale(side/1340f,side/1340f)
            translate(-505f,-646f)
            drawPath(face,paint)
        }
    }
}

// Reflect each axis independently, preserving the distance travelled past a wall.
internal fun reflectedPosition(distance:Float,limit:Float):Float {
    if(limit<=0f) return 0f
    val phase=distance%(2f*limit)
    return if(phase<=limit) phase else 2f*limit-phase
}

@Composable internal fun DiaryPortrait(active:Boolean,empty:Boolean) {
    val ctx=LocalContext.current
    val palette=colors
    val density=LocalDensity.current.density
    val focused=LocalWindowInfo.current.isWindowFocused
    BoxWithConstraints(Modifier.fillMaxSize().padding(4.dp)) {
        val width=constraints.maxWidth.toFloat()
        val height=constraints.maxHeight.toFloat()
        val side=minOf(minOf(width,height)*0.68f,260f*density).toInt()
        if(side<2) return@BoxWithConstraints
        // A single cached, non-interactive sprite. Frame callbacks change only the
        // Android render node translation, without invalidating the Compose list.
        val sprite=remember(side,palette,empty) {
            val bitmap=createBitmap(side,side)
            Chad(ctx,palette,if(empty) 0.13f else 0.075f).draw(Canvas(bitmap),side/2f,side/2f,side.toFloat())
            bitmap
        }
        val host=remember(ctx) { FrameLayout(ctx) }
        val image=remember(host) { ImageView(ctx).also { host.addView(it) } }
        AndroidView(factory={ host },modifier=Modifier.fillMaxSize(),update={
            image.setImageBitmap(sprite)
            image.layoutParams=FrameLayout.LayoutParams(side,side)
        })
        val motion=remember(image,width,height,side,density) {
            PortraitMotion(image,width,height,side,density)
        }
        DisposableEffect(motion,active,focused) {
            if(active && focused && ValueAnimator.areAnimatorsEnabled()) motion.start()
            onDispose { motion.stop() }
        }
    }
}

private class PortraitMotion(
    val image:ImageView,width:Float,height:Float,side:Int,val density:Float
):Choreographer.FrameCallback {
    private val frames=Choreographer.getInstance()
    // The contour occupies roughly 74% of the SVG width and 98% of its height.
    private val insetX=side*0.13f
    private val insetY=side*0.01f
    private val dx=width-side+2*insetX
    private val dy=height-side+2*insetY
    private var x=dx*0.5f
    private var y=dy*0.5f
    private var previous=0L
    init { place() }
    private fun place() {
        image.translationX=reflectedPosition(x,dx)-insetX
        image.translationY=reflectedPosition(y,dy)-insetY
    }
    fun start() {
        previous=0L
        frames.postFrameCallback(this)
    }
    fun stop() { frames.removeFrameCallback(this) }
    override fun doFrame(frameTimeNanos:Long) {
        if(previous!=0L) {
            val dt=(frameTimeNanos-previous).coerceIn(0L,64000000L)/1e9f
            if(dx>0) x=(x+dt*40f*density)%(2f*dx)
            if(dy>0) y=(y+dt*31f*density)%(2f*dy)
            place()
        }
        previous=frameTimeNanos
        // Avoid driving a 90/120 Hz panel at full rate for a slow background.
        frames.postFrameCallbackDelayed(this,18L)
    }
}
