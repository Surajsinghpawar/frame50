package com.framedmoto.camera.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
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
import com.framedmoto.camera.data.ResolvedLens
import com.framedmoto.camera.ui.theme.FrameColors
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class ManualDialParam {
    SS,
    ISO,
    EV
}

/**
 * Framed 2.0-style horizontal tick-mark exposure dial scrubber.
 * Provides parameter tabs (`AUTO`, `1/125`, `ISO 400`, `EV 0.0`) paired with
 * a crisp tactile horizontal tick-mark scale with haptic stop ticks.
 */
@Composable
fun ManualControlDial(
    activeLens: ResolvedLens?,
    isoManual: Int?,
    shutterNsManual: Long?,
    evSteps: Int,
    liveIso: Int,
    liveShutterNs: Long,
    hapticsEnabled: Boolean = true,
    onSetIso: (Int?) -> Unit,
    onSetShutter: (Long?) -> Unit,
    onSetEvSteps: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    var activeParam by remember { mutableStateOf(ManualDialParam.ISO) }

    val isoStops = remember(activeLens) {
        Edge50UltraProfile.isoStopsFor(activeLens).filter { it.second != -1 }
    }
    val ssStops = remember(activeLens) {
        Edge50UltraProfile.shutterStopsFor(activeLens).filter { it.second != -1L }
    }
    val evMin = activeLens?.evMin ?: -6
    val evMax = activeLens?.evMax ?: 6
    val evStep = activeLens?.evStep ?: (1f / 3f)
    val evCount = (evMax - evMin + 1).coerceAtLeast(3)

    val allAuto = isoManual == null && shutterNsManual == null && evSteps == 0
    val displaySs = shutterNsManual?.let { Edge50UltraProfile.formatShutter(it) }
        ?: Edge50UltraProfile.formatShutter(liveShutterNs)
    val displayIso = "ISO ${isoManual ?: liveIso}"
    val displayEv = String.format(Locale.US, "%+.1f EV", evSteps * evStep)

    val labels: List<String>
    val currentIndex: Int
    when (activeParam) {
        ManualDialParam.SS -> {
            labels = ssStops.map { it.first }
            val target = shutterNsManual ?: liveShutterNs
            currentIndex = ssStops.indices.minByOrNull { abs(ssStops[it].second - target) } ?: 0
        }
        ManualDialParam.ISO -> {
            labels = isoStops.map { it.first }
            val target = isoManual ?: liveIso
            currentIndex = isoStops.indices.minByOrNull { abs(isoStops[it].second - target) } ?: 0
        }
        ManualDialParam.EV -> {
            labels = (evMin..evMax).map { String.format(Locale.US, "%+.1f", it * evStep) }
            currentIndex = (evSteps - evMin).coerceIn(0, evCount - 1)
        }
    }

    val latestParam by rememberUpdatedState(activeParam)
    val latestIdx by rememberUpdatedState(currentIndex)
    val latestSize by rememberUpdatedState(labels.size.coerceAtLeast(1))
    val latestOnIso by rememberUpdatedState(onSetIso)
    val latestOnSs by rememberUpdatedState(onSetShutter)
    val latestOnEv by rememberUpdatedState(onSetEvSteps)
    var dragAccum by remember(activeParam) { mutableFloatStateOf(0f) }

    Column(modifier = modifier.fillMaxWidth()) {
        // Parameter selector row: AUTO | SS | ISO | EV
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            DialParamTab(
                text = "AUTO",
                selected = allAuto,
                onClick = {
                    if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    latestOnIso(null)
                    latestOnSs(null)
                    latestOnEv(0)
                }
            )
            DialParamTab(
                text = displaySs,
                selected = activeParam == ManualDialParam.SS,
                isManual = shutterNsManual != null,
                onClick = { activeParam = ManualDialParam.SS }
            )
            DialParamTab(
                text = displayIso,
                selected = activeParam == ManualDialParam.ISO,
                isManual = isoManual != null,
                onClick = { activeParam = ManualDialParam.ISO }
            )
            DialParamTab(
                text = displayEv,
                selected = activeParam == ManualDialParam.EV,
                isManual = evSteps != 0,
                onClick = { activeParam = ManualDialParam.EV }
            )
        }

        Spacer(Modifier.height(4.dp))

        // Horizontal tick-mark scale with center Amber needle
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(FrameColors.Bg.copy(alpha = 0.72f))
                .border(0.8.dp, FrameColors.Border, RoundedCornerShape(10.dp))
                .pointerInput(isoStops, ssStops, evMin, evMax) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragAccum = 0f },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val pxPerStep = (size.width.toFloat() / 8.5f).coerceAtLeast(28f)
                            dragAccum -= dragAmount
                            val stepsDelta = (dragAccum / pxPerStep).roundToInt()
                            if (stepsDelta != 0) {
                                dragAccum -= stepsDelta * pxPerStep
                                val nextIdx = (latestIdx + stepsDelta).coerceIn(0, latestSize - 1)
                                if (nextIdx != latestIdx) {
                                    if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    when (latestParam) {
                                        ManualDialParam.SS -> ssStops.getOrNull(nextIdx)?.let { latestOnSs(it.second) }
                                        ManualDialParam.ISO -> isoStops.getOrNull(nextIdx)?.let { latestOnIso(it.second) }
                                        ManualDialParam.EV -> latestOnEv(evMin + nextIdx)
                                    }
                                }
                            }
                        }
                    )
                }
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val w = size.width
                val h = size.height
                val midX = w * 0.5f
                val stepPx = w / 8.5f
                val maxIdx = (labels.size - 1).coerceAtLeast(0)

                for (i in 0..maxIdx) {
                    val x = midX + (i - currentIndex) * stepPx
                    if (x < -8f || x > w + 8f) continue
                    val distFade = (1f - abs(x - midX) / (w * 0.54f)).coerceIn(0.14f, 1f)
                    val isCenter = i == currentIndex
                    val topY = if (isCenter) h * 0.16f else h * 0.34f
                    drawLine(
                        color = if (isCenter) FrameColors.Amber else FrameColors.Cream.copy(alpha = 0.55f * distFade),
                        start = Offset(x, topY),
                        end = Offset(x, h * 0.86f),
                        strokeWidth = if (isCenter) 3.4f else 2f,
                        cap = StrokeCap.Round
                    )
                    // Minor sub-ticks between stops
                    if (i < maxIdx) {
                        for (sub in 1..2) {
                            val sx = x + stepPx * (sub / 3f)
                            if (sx in 6f..(w - 6f)) {
                                val sf = (1f - abs(sx - midX) / (w * 0.54f)).coerceIn(0.1f, 0.8f)
                                drawLine(
                                    color = Color.White.copy(alpha = 0.25f * sf),
                                    start = Offset(sx, h * 0.52f),
                                    end = Offset(sx, h * 0.84f),
                                    strokeWidth = 1.2f
                                )
                            }
                        }
                    }
                }
                // Fixed center amber needle triangle / bar
                drawLine(
                    color = FrameColors.Amber,
                    start = Offset(midX, 2f),
                    end = Offset(midX, h - 2f),
                    strokeWidth = 3f,
                    cap = StrokeCap.Round
                )
            }

            // Crisp side labels for prev / active / next stop
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 10.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    labels.getOrNull(currentIndex - 1).orEmpty(),
                    color = FrameColors.Muted,
                    fontSize = 8.5.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    labels.getOrNull(currentIndex).orEmpty(),
                    color = FrameColors.Amber,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    labels.getOrNull(currentIndex + 1).orEmpty(),
                    color = FrameColors.Muted,
                    fontSize = 8.5.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

@Composable
private fun DialParamTab(
    text: String,
    selected: Boolean,
    isManual: Boolean = false,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text,
            color = when {
                selected -> FrameColors.Amber
                isManual -> FrameColors.Cream
                else -> FrameColors.Muted
            },
            fontSize = 10.5.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = if (selected || isManual) FontWeight.Bold else FontWeight.Medium
        )
        Spacer(Modifier.height(2.dp))
        Box(
            modifier = Modifier
                .height(2.dp)
                .width(if (selected) 28.dp else 0.dp)
                .background(if (selected) FrameColors.Amber else Color.Transparent, CircleShape)
        )
    }
}
