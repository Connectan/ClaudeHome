package io.github.connectan.lumen.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp

/** UI symbols drawn as lines (never text characters, which some phones render as emoji). 24×24 grid. */
enum class Sym(path: String) {
    BACK("M14.5,5 L8,12 L14.5,19"),
    FORWARD("M9.5,5 L16,12 L9.5,19"),
    UP("M12,19 V5 M6,11 L12,5 L18,11"),
    DOWN("M12,5 V19 M6,13 L12,19 L18,13"),
    PLUS("M12,5 V19 M5,12 H19"),
    MINUS("M5,12 H19"),
    GRID("M4,4 H10 V10 H4 Z M14,4 H20 V10 H14 Z M4,14 H10 V20 H4 Z M14,14 H20 V20 H14 Z"),
    SQUARE("M7,4 H17 Q20,4 20,7 V17 Q20,20 17,20 H7 Q4,20 4,17 V7 Q4,4 7,4 Z"),
    LIST("M4,7 H20 M4,12 H20 M4,17 H20"),
    PANEL("M4,5 H20 V19 H4 Z M10,5 V19"),
    UPDOWN("M8,9 L12,5 L16,9 M8,15 L12,19 L16,15"),
    CONTRAST("M12,4 a8,8 0 1,0 0.01,0 Z M12,4 V20 M12,8 H18 M12,12 H20 M12,16 H18"),
    WAVE("M3,14 C7,4 9,4 12,12 C15,20 17,20 21,10"),
    HIDE("M3,12 C7,5 17,5 21,12 C17,19 7,19 3,12 Z M5,20 L19,4"),
    TRANSFER("M8,20 V5 M4,9 L8,5 L12,9 M16,4 V19 M12,15 L16,19 L20,15"),
    INFO("M12,4 a8,8 0 1,0 0.01,0 Z M12,11 V16.5 M12,7.8 V8"),
    PILL("M8,8 H16 a4,4 0 0,1 0,8 H8 a4,4 0 0,1 0,-8 Z"),
    IMAGE("M4,5 H20 V19 H4 Z M4,16 L9,11 L14,16 M13,14 L16,12 L20,16"),
    STACK("M8,8 H20 V20 H8 Z M4,16 V4 H16"),
    GEAR("M12,9 a3,3 0 1,0 0.01,0 Z M12,3 V6 M12,18 V21 M3,12 H6 M18,12 H21 M5.6,5.6 L7.8,7.8 M16.2,16.2 L18.4,18.4 M18.4,5.6 L16.2,7.8 M7.8,16.2 L5.6,18.4"),
    PENCIL("M5,19 L6,15 L16,5 L19,8 L9,18 Z M14,7 L17,10"),
    GLOBE("M12,3 a9,9 0 1,0 0.01,0 Z M3,12 H21 M12,3 C7,8 7,16 12,21 M12,3 C17,8 17,16 12,21");

    val shape by lazy(LazyThreadSafetyMode.NONE) { PathParser().parsePathString(path).toPath() }
}

@Composable
fun SymIcon(sym: Sym, color: Color, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        scale(this.size.width / 24f, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(sym.shape, color, style = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
