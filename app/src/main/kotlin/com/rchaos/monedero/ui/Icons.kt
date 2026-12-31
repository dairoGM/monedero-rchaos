package com.rchaos.monedero.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private fun o(cx: Double, cy: Double, r: Double) = "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0"

/** Iconos de trazo de la propuesta aprobada. */
enum class Ic(path: String) {
    Scan("M4 8V5a1 1 0 0 1 1-1h3M16 4h3a1 1 0 0 1 1 1v3M20 16v3a1 1 0 0 1-1 1h-3M8 20H5a1 1 0 0 1-1-1v-3M4 12h16"),
    Home("M4 11l8-7 8 7v8a1 1 0 0 1-1 1h-4v-6H9v6H5a1 1 0 0 1-1-1z"),
    Card("M5.5 5h13a2.5 2.5 0 0 1 2.5 2.5v9a2.5 2.5 0 0 1-2.5 2.5h-13a2.5 2.5 0 0 1-2.5-2.5v-9a2.5 2.5 0 0 1 2.5-2.5zM3 10h18M7 15h4"),
    People(o(9.0, 8.0, 3.5) + "M2.5 20c.4-3.6 3-5.5 6.5-5.5s6.1 1.9 6.5 5.5M16 4.8a3.5 3.5 0 0 1 0 6.4M18.5 14.9c1.8.8 2.8 2.5 3 5.1"),
    Shield("M12 3l7.5 2.8v5.7c0 4.500-3 7.900-7.500 9.500-4.500-1.600-7.500-5-7.500-9.500V5.800zM9 12l2.200 2.200L15.200 10"),
    Sync("M20 11a8 8 0 0 0-14.500-3.800L4 9M4 4.500V9h4.500M4 13a8 8 0 0 0 14.500 3.800L20 15M20 19.500V15h-4.500"),
    Up("M12 19V5M6 11l6-6 6 6"), Down("M12 5v14M6 13l6 6 6-6"),
    Back("M15 5l-7 7 7 7"), Next("M9 5l7 7-7 7"),
    Offline("M3 3l18 18M8.500 16.500a5 5 0 0 1 7 0M5 13a10 10 0 0 1 5-2.700M14 10.300a10 10 0 0 1 5 2.700M2 9.500a15 15 0 0 1 5-3M11 5a15 15 0 0 1 11 4.500"),
    Clock(o(12.0, 12.0, 8.5) + "M12 7.500V12l3 2"),
    Check("M5 12.500l4.500 4.500L19 7.500"),
    Warn("M12 4l9 16H3zM12 10v4.500M12 17.300v.2"),
    Gear("M4 7h9M17 7h3M4 17h3M11 17h9" + o(15.0, 7.0, 2.0) + o(9.0, 17.0, 2.0)),
    Edit("M4 20h4L19 9l-4-4L4 16zM13 7l4 4"),
    Search(o(11.0, 11.0, 6.5) + "M16 16l4.500 4.500"),
    Plus("M12 5v14M5 12h14"),
    Light("M9 3h6l-1 7h4l-8 11 2-8H7z"),
    Keyboard("M4.500 6h15a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2h-15a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2zM6 10h.1M10 10h.1M14 10h.1M18 10h.1M8 14h8"),
    Delete("M9 6h11v12H9l-6-6zM12.500 9.500l5 5M17.500 9.500l-5 5"),
    Menu("M4 7h16M4 12h16M4 17h16"),
    Exit("M10 4H5v16h5M15 8l4 4-4 4M19 12H9"),
    Share("M12 15V3.500M8 7.500l4-4 4 4M8 11H5.500v9.500h13V11H16"),
    Eye("M2.500 12S6 5.500 12 5.500 21.500 12 21.500 12 18 18.500 12 18.500 2.500 12 2.500 12z" + o(12.0, 12.0, 2.8)),
    Trash("M5 7h14M10 7V4.500h4V7M7 7l1 12.500h8L17 7M10.500 10.500v5.500M13.500 10.500v5.500"),
    Ban(o(12.0, 12.0, 8.5) + "M6 6l12 12");

    val vector: ImageVector by lazy {
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            addPathNodes(path), stroke = SolidColor(Color.White), strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round
        ).build()
    }
}

@Composable
fun Icn(ic: Ic, tint: Color, size: Dp = 22.dp, description: String? = null, modifier: Modifier = Modifier) =
    Icon(ic.vector, description, modifier.size(size), tint)
