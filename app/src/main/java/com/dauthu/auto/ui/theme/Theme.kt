package com.dauthu.auto.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.dauthu.auto.model.Element

object TacticalColors {
    val Bg = Color(0xFF090D16)
    val Surface = Color(0xFF111827)
    val SurfaceElevated = Color(0xFF1A2438)
    val Border = Color(0xFF1F2E46)
    val TerminalBg = Color(0xFF050811)

    val Emerald = Color(0xFF10B981)
    val EmeraldBright = Color(0xFF34D399)
    val OnEmerald = Color(0xFF052E16)
    val Sky = Color(0xFF38BDF8)
    val Amber = Color(0xFFF59E0B)
    val OnAmber = Color(0xFF1F1300)
    val Violet = Color(0xFFA78BFA)
    val Red = Color(0xFFEF4444)
    val RedSoft = Color(0xFFF87171)

    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF94A3B8)

    fun forElement(element: Element): Color = when (element) {
        Element.WATER -> Color(0xFF38BDF8)
        Element.FIRE -> Color(0xFFF87171)
        Element.GRASS -> Color(0xFF4ADE80)
        Element.ROCK -> Color(0xFFF59E0B)
        Element.LIGHTNING -> Color(0xFFFACC15)
    }
}

private val TacticalDarkPalette = darkColorScheme(
    primary = TacticalColors.Emerald,
    onPrimary = TacticalColors.OnEmerald,
    secondary = TacticalColors.Sky,
    onSecondary = Color(0xFF062030),
    tertiary = TacticalColors.Violet,
    background = TacticalColors.Bg,
    surface = TacticalColors.Surface,
    surfaceVariant = TacticalColors.SurfaceElevated,
    outline = TacticalColors.Border,
    onBackground = TacticalColors.TextPrimary,
    onSurface = TacticalColors.TextPrimary,
    onSurfaceVariant = TacticalColors.TextSecondary,
    error = TacticalColors.RedSoft
)

@Composable
fun DauThuAutoTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = TacticalDarkPalette,
        content = content
    )
}
