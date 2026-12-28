package app.nutrichad

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

enum class Glyph(val path:String) {
    calendar("M5 5h14q2 0 2 2v12q0 2-2 2H5q-2 0-2-2V7q0-2 2-2M7 3v4m10-4v4M3 10h18m-13 4h3m-3 3h7"),
    morning("M2 18h20m-16 3h12M6.5 15a5.5 5.5 0 0 1 11 0M12 2v4M4 6l2 2m12 0 2-2M2 13h1m18 0h1"),
    noon("M17 12a5 5 0 1 1-10 0 5 5 0 1 1 10 0M12 2v2m0 16v2M2 12h2m16 0h2M5 5l1.5 1.5m11 11L19 19M5 19l1.5-1.5m11-11L19 5"),
    evening("M20.5 14A9 9 0 0 1 10 3.5a9 9 0 1 0 10.5 10.5Z"),
    workout("M3 9v6m3-9v12m12-12v12m3-9v6M1 12h2m3 0h12m3 0h2"),
    meals("M3 3v6a3 3 0 0 0 6 0V3M6 3v18M19 21V3c-3 1-5 5-5 10h5"),
    bowl("M3 12h18c-.7 4.5-3.8 7-7.7 7h-2.6C6.8 19 3.7 16.5 3 12Zm8 0 7.5-10M15 12 21 3"),
    share("M8 11L16 6M8 13l8 5M8 12a3 3 0 1 1-6 0 3 3 0 1 1 6 0M22 5a3 3 0 1 1-6 0 3 3 0 1 1 6 0M22 19a3 3 0 1 1-6 0 3 3 0 1 1 6 0"),
    copy("M10 8h9q2 0 2 2v10q0 2-2 2h-9q-2 0-2-2V10q0-2 2-2M5 16H4q-2 0-2-2V4q0-2 2-2h10q2 0 2 2v1"),
    download("M12 3v12m-5-5 5 5 5-5M4 16v5h16v-5"),
    bin("M3 6h18M9 6V3h6v3M5 6l1 14q0 1 1 1h10q1 0 1-1l1-14M10 10v7m4-7v7"),
    add("M4 12h16M12 4v16"),
    stats("M4 20v-7m8 7V4m8 16V9"),
    gear("M4 13l-2-2 2-4 3 .3 2-1.5.6-3h4.8l.6 3 2 1.5 3-.3 2 4-2 2v2l1 2-3 3-3-1-1 2H10l-1-2-3 1-3-3 1-2z M15 12a3 3 0 1 1-6 0 3 3 0 1 1 6 0"),
    pct("M5 19L19 5M9 7a2 2 0 1 1-4 0 2 2 0 1 1 4 0M19 17a2 2 0 1 1-4 0 2 2 0 1 1 4 0"),
}

@Composable fun Glyph.draw(role:Role,size:Int=20,modifier:Modifier=Modifier,opacity:Float=1f,stroke:Float=2f) {
    val outline=remember(this) { PathParser().parsePathString(path).toPath() }
    val tint=colors[role].let { it.copy(alpha=it.alpha*opacity) }
    Canvas(modifier.size(size.dp)) {
        scale(this.size.width/24f,pivot=androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(outline,tint,style=Stroke(stroke,cap=StrokeCap.Round,join=StrokeJoin.Round))
        }
    }
}
