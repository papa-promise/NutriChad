package app.nutrichad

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
internal class Chad(ctx:Context,palette:Palette) {
    private val face=PathParser.createPathFromPathData(ctx.getString(R.string.chad_path))!!.apply {
        fillType=Path.FillType.EVEN_ODD
    }
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        val tone=palette[Role.chad]
        color=tone.copy(alpha=tone.alpha*0.095f).toArgb()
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
