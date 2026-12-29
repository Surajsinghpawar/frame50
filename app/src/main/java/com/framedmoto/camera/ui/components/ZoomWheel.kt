package com.framedmoto.camera.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.framedmoto.camera.data.Edge50UltraProfile
import com.framedmoto.camera.ui.theme.FrameColors
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Tactile horizontal rotary zoom scroll wheel tuned to Motorola Edge 50 Ultra (0.5x–20x rear, 1x–8x front).
 * Uses logarithmic mapping so 0.5x–3x gets generous fine precision while still reaching 20x effortlessly.
 */
@Composable
fun ZoomScrollWheel(
    currentZoom: Float,
    minZoom: Float,
    maxZoom: Float,
    isFront: Boolean,
    hapticsEnabled: Boolean = true,
    onZoomChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val safeMin = minZoom.coerceAtLeast(0.5f)
    val safeMax = maxZoom.coerceAtLeast(safeMin + 0.5f)
    val latestZoom by rememberUpdatedState(currentZoom.coerceIn(safeMin, safeMax))
    val latestCallback by rememberUpdatedState(onZoomChange)

    val presets = if (isFront) {
        listOf(1.0f, 1.5f, 2.0f, 4.0f)
    } else {
        listOf(0.5f, 1.0f, 2.0f, 3.0f, 6.0f, 10.0f).filter { it in safeMin..safeMax }
    }

    val eqMm = Edge50UltraProfile.equivalentFocalMm(latestZoom, isFront)
    val zText = if (latestZoom < 1f) String.format(Locale.US, "%.2f×", latestZoom)
    else if (latestZoom < 10f) String.format(Locale.US, "%.1f×", latestZoom)
    else String.format(Locale.US, "%.0f×", latestZoom)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(FrameColors.Surface.copy(alpha = 0.90f), RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Quick detent stops + live focal readout
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                presets.forEach { stop ->
                    val active = abs(latestZoom - stop) < if (stop < 1.2f) 0.14f else stop * 0.11f
                    val lbl = if (stop < 1f) ".5" else if (stop == stop.roundToInt().toFloat()) "${stop.roundToInt()}×" else String.format(Locale.US, "%.1f×", stop)
                    Text(
                        lbl,
                        color = if (active) FrameColors.Bg else FrameColors.Cream,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) FrameColors.Amber else FrameColors.SurfaceHigh)
                            .clickable {
                                if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                latestCallback(stop)
                            }
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            Text(
                "$zText · ${eqMm}mm",
                color = FrameColors.Amber,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
        }

        // Scrollable tick scale
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .pointerInput(safeMin, safeMax) {
                    val lnMin = ln(safeMin)
                    val lnMax = ln(safeMax)
                    var lastHapticBucket = -1
                    detectHorizontalDragGestures { change, dragAmount ->
                        change.consume()
                        val w = size.width.toFloat().coerceAtLeast(180f)
                        val curNorm = ((ln(latestZoom.coerceIn(safeMin, safeMax)) - lnMin) / (lnMax - lnMin)).coerceIn(0f, 1f)
                        // Dragging left zooms IN, dragging right zooms OUT (matches real camera dial!)
                        val nextNorm = (curNorm - (dragAmount / (w * 0.85f))).coerceIn(0f, 1f)
                        val nextZoom = exp(lnMin + nextNorm * (lnMax - lnMin))
                        val bucket = (nextNorm * 24f).roundToInt()
                        if (hapticsEnabled && bucket != lastHapticBucket) {
                            lastHapticBucket = bucket
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        latestCallback(nextZoom.coerceIn(safeMin, safeMax))
                    }
                }
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val w = size.width
                val h = size.height
                val midX = w * 0.5f
                val lnMin = ln(safeMin)
                val lnMax = ln(safeMax)
                val curNorm = ((ln(latestZoom.coerceIn(safeMin, safeMax)) - lnMin) / (lnMax - lnMin)).coerceIn(0f, 1f)

                val totalTicks = 40
                val spanPx = w * 0.85f
                for (i in 0..totalTicks) {
                    val t = i.toFloat() / totalTicks
                    val x = midX + (t - curNorm) * spanPx
                    if (x < 4f || x > w - 4f) continue
                    val distFade = (1f - (abs(x - midX) / (w * 0.52f))).coerceIn(0.15f, 1f)
                    val isMajor = i % 5 == 0
                    val tickTop = if (isMajor) h * 0.22f else h * 0.44f
                    val tickBot = h * 0.88f
                    drawLine(
                        color = if (isMajor) FrameColors.Cream.copy(alpha = 0.85f * distFade) else Color.White.copy(alpha = 0.35f * distFade),
                        start = Offset(x, tickTop),
                        end = Offset(x, tickBot),
                        strokeWidth = if (isMajor) 2.5f else 1.5f,
                        cap = StrokeCap.Round
                    )
                }

                // Fixed center amber needle
                drawLine(
                    color = FrameColors.Amber,
                    start = Offset(midX, h * 0.08f),
                    end = Offset(midX, h * 0.96f),
                    strokeWidth = 3.5f,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}
