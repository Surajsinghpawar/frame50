package com.framedmoto.camera.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object FrameColors {
    val Bg = Color(0xFF0D0D0F)
    val Surface = Color(0xFF161619)
    val SurfaceHigh = Color(0xFF212126)
    val Border = Color(0xFF2D2D34)
    val Amber = Color(0xFFE89D3C)
    val Cream = Color(0xFFF5F1E8)
    val Muted = Color(0xFF9A9891)
    val Mint = Color(0xFF3AD29F)
    val Danger = Color(0xFFE55B4D)
    val OverlayDark = Color(0xB80D0D0F)
}

private val DarkPalette = darkColorScheme(
    primary = FrameColors.Amber,
    onPrimary = FrameColors.Bg,
    secondary = FrameColors.Mint,
    onSecondary = FrameColors.Bg,
    background = FrameColors.Bg,
    onBackground = FrameColors.Cream,
    surface = FrameColors.Surface,
    onSurface = FrameColors.Cream,
    surfaceVariant = FrameColors.SurfaceHigh,
    onSurfaceVariant = FrameColors.Muted,
    outline = FrameColors.Border,
    error = FrameColors.Danger
)

@Composable
fun Frame50Theme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkPalette,
        content = content
    )
}
