package com.rchaos.monedero.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.rchaos.monedero.R

object C {
    val Bg = Color(0xFF0D0E10)
    val Surface = Color(0xFF17191C)
    val High = Color(0xFF1F2226)
    val Line = Color(0xFF2C2F35)
    val LineStrong = Color(0xFF44474E)
    val Text = Color(0xFFF5F2EB)
    val Muted = Color(0xFFA6A8AE)
    val Gold = Color(0xFFD8B574)
    val GoldLine = Color(0xFF4B412B)
    val GoldTint = Color(0xFF2A2416)
    val OnGold = Color(0xFF1C1406)
    val In = Color(0xFF8FD6B0)
    val Out = Color(0xFFF4A58F)
    val OutTint = Color(0xFF2B1B17)
    val OutLine = Color(0xFF7A4A3D)
    val GoldBrush = Brush.linearGradient(0f to Color(0xFFF0D799), .55f to Color(0xFFD0A75C), 1f to Color(0xFFB98F45))
}

val Montserrat = FontFamily(
    Font(R.font.montserrat_medium, FontWeight.Medium),
    Font(R.font.montserrat_semibold, FontWeight.SemiBold),
    Font(R.font.montserrat_bold, FontWeight.Bold)
)

private val base = TextStyle(fontFamily = Montserrat, fontWeight = FontWeight.Medium)

@Composable
fun MonederoTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = C.Gold, onPrimary = C.OnGold, background = C.Bg, onBackground = C.Text, surface = C.Surface, onSurface = C.Text,
        surfaceVariant = C.High, onSurfaceVariant = C.Muted, surfaceContainerHigh = C.Surface, outline = C.Line, error = C.Out
    ),
    typography = Typography().run {
        copy(bodyLarge = bodyLarge.merge(base), bodyMedium = bodyMedium.merge(base), labelLarge = labelLarge.merge(base), headlineSmall = headlineSmall.merge(base))
    },
    content = content
)
