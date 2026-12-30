package com.framedmoto.camera.ui.components

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.framedmoto.camera.data.CameraCalibration
import com.framedmoto.camera.data.ColorWheelGrade
import com.framedmoto.camera.data.CurveChannel
import com.framedmoto.camera.data.CurvePoint
import com.framedmoto.camera.data.EditRecipe
import com.framedmoto.camera.data.HslAdjustment
import com.framedmoto.camera.data.HslChannel
import com.framedmoto.camera.data.HslMixer
import com.framedmoto.camera.data.ToneCurves
import com.framedmoto.camera.editor.FilmLabEngine
import com.framedmoto.camera.ui.theme.FrameColors
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * 8-band HSL Color Mixer matching Framed 2.0 (R / O / Y / G / A / B / P / M).
 */
@Composable
fun HslMixerPanel(
    hsl: HslMixer,
    onLive: (HslMixer) -> Unit,
    onCommit: () -> Unit
) {
    var selected by remember { mutableStateOf(HslChannel.RED) }
    val adj = hsl[selected]

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                HslChannel.entries.forEach { ch ->
                    val isSel = ch == selected
                    val modified = !hsl[ch].isNeutral
                    Box(
                        modifier = Modifier
                            .size(if (isSel) 30.dp else 26.dp)
                            .clip(CircleShape)
                            .background(Color(ch.swatchHex))
                            .border(
                                width = if (isSel) 2.2.dp else 1.dp,
                                color = if (isSel) FrameColors.Cream else Color.Black.copy(alpha = 0.45f),
                                shape = CircleShape
                            )
                            .clickable { selected = ch },
                        contentAlignment = Alignment.Center
                    ) {
                        if (modified) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(Color.White)
                                    .border(0.8.dp, Color.Black.copy(alpha = 0.6f), CircleShape)
                            )
                        }
                    }
                }
            }
            Text(
                "RST",
                color = if (!adj.isNeutral || !hsl.isNeutral) FrameColors.Amber else FrameColors.Muted,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(FrameColors.SurfaceHigh)
                    .clickable {
                        val next = if (!adj.isNeutral) hsl.withChannel(selected, HslAdjustment()) else HslMixer()
                        onLive(next)
                        onCommit()
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }

        Text(
            "${selected.label.uppercase()} CHANNEL",
            color = Color(selected.swatchHex),
            fontSize = 9.5.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp
        )
        CompactColorSlider("Hue", adj.hue, -1f..1f, onFinished = onCommit) {
            onLive(hsl.withChannel(selected, adj.copy(hue = it)))
        }
        CompactColorSlider("Saturation", adj.sat, -1f..1f, onFinished = onCommit) {
            onLive(hsl.withChannel(selected, adj.copy(sat = it)))
        }
        CompactColorSlider("Luminance", adj.lum, -1f..1f, onFinished = onCommit) {
            onLive(hsl.withChannel(selected, adj.copy(lum = it)))
        }
    }
}

private enum class GradingZone(val label: String) {
    SHADOWS("Shadows"),
    MIDTONES("Midtones"),
    HIGHLIGHTS("Highlights")
}

/**
 * Interactive 3-Way Color Grading Wheels (Shadows / Midtones / Highlights + Luminance + Balance).
 */
@Composable
fun ColorGradingWheelsPanel(
    recipe: EditRecipe,
    onLive: (EditRecipe) -> Unit,
    onCommit: () -> Unit
) {
    var zone by remember { mutableStateOf(GradingZone.SHADOWS) }
    val current = when (zone) {
        GradingZone.SHADOWS -> recipe.shadowsGrade
        GradingZone.MIDTONES -> recipe.midtonesGrade
        GradingZone.HIGHLIGHTS -> recipe.highlightsGrade
    }

    fun updateZone(next: ColorWheelGrade) {
        val updated = when (zone) {
            GradingZone.SHADOWS -> recipe.copy(shadowsGrade = next)
            GradingZone.MIDTONES -> recipe.copy(midtonesGrade = next)
            GradingZone.HIGHLIGHTS -> recipe.copy(highlightsGrade = next)
        }
        onLive(updated)
    }

    val latestCurrent by rememberUpdatedState(current)
    val latestUpdate by rememberUpdatedState(::updateZone)
    val latestCommit by rememberUpdatedState(onCommit)

    val sweepColors = remember {
        (0..12).map { i ->
            val hue = (i * 30f) % 360f
            Color(AndroidColor.HSVToColor(floatArrayOf(hue, 0.85f, 0.95f)))
        }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Draggable Circular HSL Wheel
        Box(
            modifier = Modifier
                .fillMaxHeight(0.92f)
                .aspectRatio(1f)
                .clip(CircleShape)
                .border(1.5.dp, FrameColors.Border, CircleShape)
                .pointerInput(zone) {
                    detectTapGestures(
                        onDoubleTap = {
                            latestUpdate(latestCurrent.copy(hueDeg = 0f, sat = 0f))
                            latestCommit()
                        },
                        onTap = { pt ->
                            val r = min(size.width, size.height) * 0.5f
                            val dx = pt.x - size.width * 0.5f
                            val dy = pt.y - size.height * 0.5f
                            val dist = hypot(dx, dy)
                            val sat = (dist / r).coerceIn(0f, 1f)
                            val hue = ((atan2(dy, dx) * 180.0 / PI).toFloat() + 360f) % 360f
                            latestUpdate(latestCurrent.copy(hueDeg = hue, sat = sat))
                            latestCommit()
                        }
                    )
                }
                .pointerInput(zone) {
                    detectDragGestures(
                        onDragEnd = { latestCommit() },
                        onDragCancel = { latestCommit() },
                        onDrag = { change, _ ->
                            change.consume()
                            val r = min(size.width, size.height) * 0.5f
                            val dx = change.position.x - size.width * 0.5f
                            val dy = change.position.y - size.height * 0.5f
                            val dist = hypot(dx, dy)
                            val sat = (dist / r).coerceIn(0f, 1f)
                            val hue = ((atan2(dy, dx) * 180.0 / PI).toFloat() + 360f) % 360f
                            latestUpdate(latestCurrent.copy(hueDeg = hue, sat = sat))
                        }
                    )
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = size.minDimension * 0.5f
                val center = Offset(size.width * 0.5f, size.height * 0.5f)
                drawCircle(brush = Brush.sweepGradient(sweepColors, center), radius = radius, center = center)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF404045), Color.Transparent),
                        center = center,
                        radius = radius
                    ),
                    radius = radius,
                    center = center
                )
                // Crosshair center
                drawLine(Color.White.copy(alpha = 0.25f), Offset(center.x - 8f, center.y), Offset(center.x + 8f, center.y), 1f)
                drawLine(Color.White.copy(alpha = 0.25f), Offset(center.x, center.y - 8f), Offset(center.x, center.y + 8f), 1f)

                // Active puck position
                val rad = Math.toRadians(current.hueDeg.toDouble())
                val px = center.x + cos(rad).toFloat() * current.sat * (radius - 8f)
                val py = center.y + sin(rad).toFloat() * current.sat * (radius - 8f)
                val puckColor = if (current.sat < 0.02f) FrameColors.Cream
                else Color(AndroidColor.HSVToColor(floatArrayOf(current.hueDeg, current.sat, 1f)))
                drawCircle(Color.Black.copy(alpha = 0.55f), radius = 12f, center = Offset(px, py))
                drawCircle(puckColor, radius = 9.5f, center = Offset(px, py))
                drawCircle(Color.White, radius = 9.5f, center = Offset(px, py), style = Stroke(2.2f))
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                GradingZone.entries.forEach { z ->
                    val sel = z == zone
                    val active = when (z) {
                        GradingZone.SHADOWS -> !recipe.shadowsGrade.isNeutral
                        GradingZone.MIDTONES -> !recipe.midtonesGrade.isNeutral
                        GradingZone.HIGHLIGHTS -> !recipe.highlightsGrade.isNeutral
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (sel) FrameColors.Amber else FrameColors.SurfaceHigh)
                            .clickable { zone = z }
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        if (active) {
                            Box(
                                modifier = Modifier
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(if (sel) FrameColors.Bg else FrameColors.Mint)
                            )
                            Spacer(Modifier.width(3.dp))
                        }
                        Text(
                            z.label.take(4).uppercase(),
                            color = if (sel) FrameColors.Bg else FrameColors.Cream,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            Text(
                "H ${current.hueDeg.toInt()}° · S ${(current.sat * 100).toInt()}% (2× tap reset)",
                color = FrameColors.Muted,
                fontSize = 8.5.sp,
                fontFamily = FontFamily.Monospace
            )
            CompactColorSlider("Amount", current.sat, 0f..1f, onFinished = onCommit) {
                updateZone(current.copy(sat = it))
            }
            CompactColorSlider("Lum", current.lum, -1f..1f, onFinished = onCommit) {
                updateZone(current.copy(lum = it))
            }
            CompactColorSlider("Balance", recipe.gradingBalance, -1f..1f, onFinished = onCommit) {
                onLive(recipe.copy(gradingBalance = it))
            }
        }
    }
}

/**
 * Interactive 5-point monotonic cubic spline Tone Curves Editor (RGB / R / G / B).
 */
@Composable
fun ToneCurvesPanel(
    curves: ToneCurves,
    onLive: (ToneCurves) -> Unit,
    onCommit: () -> Unit
) {
    var channel by remember { mutableStateOf(CurveChannel.RGB) }
    val pts = curves[channel]
    var draggingIndex by remember(channel) { mutableIntStateOf(-1) }
    val latestPts by rememberUpdatedState(pts)
    val latestCurves by rememberUpdatedState(curves)
    val latestChannel by rememberUpdatedState(channel)
    val latestOnLive by rememberUpdatedState(onLive)
    val latestOnCommit by rememberUpdatedState(onCommit)

    val curveColor = Color(channel.accentHex)
    val lut = remember(pts) { FilmLabEngine.buildCurveLut(pts) }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight(0.95f)
                .aspectRatio(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(FrameColors.Bg)
                .border(1.dp, FrameColors.Border, RoundedCornerShape(10.dp))
                .pointerInput(channel) {
                    detectDragGestures(
                        onDragStart = { start ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            val nx = (start.x / w).coerceIn(0f, 1f)
                            val ny = (1f - start.y / h).coerceIn(0f, 1f)
                            draggingIndex = latestPts.indices.minByOrNull { i ->
                                hypot(latestPts[i].x - nx, latestPts[i].y - ny)
                            } ?: -1
                        },
                        onDrag = { change, _ ->
                            val idx = draggingIndex
                            if (idx !in latestPts.indices) return@detectDragGestures
                            change.consume()
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            val nx = (change.position.x / w).coerceIn(0f, 1f)
                            val ny = (1f - change.position.y / h).coerceIn(0f, 1f)
                            val cur = latestPts.toMutableList()
                            val lockedX = when (idx) {
                                0 -> 0f
                                cur.lastIndex -> 1f
                                else -> nx.coerceIn(cur[idx - 1].x + 0.06f, cur[idx + 1].x - 0.06f)
                            }
                            cur[idx] = CurvePoint(lockedX, ny)
                            latestOnLive(latestCurves.withChannel(latestChannel, cur))
                        },
                        onDragEnd = {
                            draggingIndex = -1
                            latestOnCommit()
                        },
                        onDragCancel = {
                            draggingIndex = -1
                            latestOnCommit()
                        }
                    )
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                val w = size.width
                val h = size.height
                // 4x4 grid
                val grid = Color.White.copy(alpha = 0.12f)
                for (i in 1..3) {
                    val f = i / 4f
                    drawLine(grid, Offset(w * f, 0f), Offset(w * f, h), 1f)
                    drawLine(grid, Offset(0f, h * f), Offset(w, h * f), 1f)
                }
                // Diagonal neutral baseline
                drawLine(Color.White.copy(alpha = 0.24f), Offset(0f, h), Offset(w, 0f), 1.4f)

                // Smooth spline curve from exact 256-entry FilmLabEngine LUT
                val path = Path()
                for (i in 0..255 step 2) {
                    val x = (i / 255f) * w
                    val y = (1f - lut[i]) * h
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.lineTo(w, (1f - lut[255]) * h)
                drawPath(path, curveColor, style = Stroke(width = 3.2f, cap = StrokeCap.Round))

                // Draggable control point handles
                pts.forEachIndexed { idx, p ->
                    val cx = p.x * w
                    val cy = (1f - p.y) * h
                    drawCircle(FrameColors.Bg, radius = if (idx == draggingIndex) 9f else 7f, center = Offset(cx, cy))
                    drawCircle(curveColor, radius = if (idx == draggingIndex) 6.5f else 4.8f, center = Offset(cx, cy))
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Channel pills
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CurveChannel.entries.forEach { ch ->
                    val sel = ch == channel
                    val mod = !ToneCurves.isIdentityCurve(curves[ch])
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (sel) Color(ch.accentHex) else FrameColors.SurfaceHigh)
                            .clickable { channel = ch }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        if (mod && !sel) {
                            Box(modifier = Modifier.size(4.5.dp).clip(CircleShape).background(Color(ch.accentHex)))
                            Spacer(Modifier.width(3.dp))
                        }
                        Text(
                            ch.label,
                            color = if (sel) FrameColors.Bg else FrameColors.Cream,
                            fontSize = 9.5.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Text("Quick curves", color = FrameColors.Muted, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CurvePresetChip("S-Curve") {
                    val sCurve = listOf(
                        CurvePoint(0f, 0f), CurvePoint(0.25f, 0.18f), CurvePoint(0.50f, 0.50f),
                        CurvePoint(0.75f, 0.82f), CurvePoint(1f, 1f)
                    )
                    onLive(curves.withChannel(channel, sCurve))
                    onCommit()
                }
                CurvePresetChip("Fade") {
                    val fade = listOf(
                        CurvePoint(0f, 0.10f), CurvePoint(0.25f, 0.27f), CurvePoint(0.50f, 0.52f),
                        CurvePoint(0.75f, 0.78f), CurvePoint(1f, 0.94f)
                    )
                    onLive(curves.withChannel(channel, fade))
                    onCommit()
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CurvePresetChip("Linear") {
                    onLive(curves.withChannel(channel, ToneCurves.IDENTITY))
                    onCommit()
                }
                CurvePresetChip("Reset All") {
                    onLive(ToneCurves())
                    onCommit()
                }
            }
            Text(
                "Drag any of the 5 dots",
                color = FrameColors.Muted,
                fontSize = 8.5.sp,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
private fun CurvePresetChip(label: String, onClick: () -> Unit) {
    Text(
        label,
        color = FrameColors.Cream,
        fontSize = 9.sp,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(FrameColors.SurfaceHigh)
            .border(0.8.dp, FrameColors.Border, RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp)
    )
}

/**
 * Camera Calibration (Shadows Green/Magenta Tint + R/G/B Primary Hue & Saturation).
 */
@Composable
fun CalibrationPanel(
    cal: CameraCalibration,
    onLive: (CameraCalibration) -> Unit,
    onCommit: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "PRIMARY CALIBRATION",
                color = FrameColors.Amber,
                fontSize = 9.5.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
            Text(
                "RESET",
                color = if (!cal.isNeutral) FrameColors.Amber else FrameColors.Muted,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(FrameColors.SurfaceHigh)
                    .clickable {
                        onLive(CameraCalibration())
                        onCommit()
                    }
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
        CompactColorSlider("Shadows Tint", cal.shadowsTint, -1f..1f, onFinished = onCommit) {
            onLive(cal.copy(shadowsTint = it))
        }
        CompactColorSlider("Red Hue", cal.redHue, -1f..1f, onFinished = onCommit) {
            onLive(cal.copy(redHue = it))
        }
        CompactColorSlider("Red Sat", cal.redSat, -1f..1f, onFinished = onCommit) {
            onLive(cal.copy(redSat = it))
        }
        CompactColorSlider("Green Hue", cal.greenHue, -1f..1f, onFinished = onCommit) {
            onLive(cal.copy(greenHue = it))
        }
        CompactColorSlider("Green Sat", cal.greenSat, -1f..1f, onFinished = onCommit) {
            onLive(cal.copy(greenSat = it))
        }
        CompactColorSlider("Blue Hue", cal.blueHue, -1f..1f, onFinished = onCommit) {
            onLive(cal.copy(blueHue = it))
        }
        CompactColorSlider("Blue Sat", cal.blueSat, -1f..1f, onFinished = onCommit) {
            onLive(cal.copy(blueSat = it))
        }
    }
}

@Composable
private fun CompactColorSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onFinished: () -> Unit,
    onChange: (Float) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(30.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = FrameColors.Cream, fontSize = 10.sp, modifier = Modifier.width(86.dp), maxLines = 1)
        Slider(
            value = value,
            onValueChange = onChange,
            onValueChangeFinished = onFinished,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = FrameColors.Amber,
                activeTrackColor = FrameColors.Amber,
                inactiveTrackColor = FrameColors.SurfaceHigh
            ),
            modifier = Modifier.weight(1f)
        )
        Text(
            String.format(Locale.US, "%+.2f", value),
            color = FrameColors.Muted,
            fontSize = 9.5.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.width(38.dp)
        )
    }
}
