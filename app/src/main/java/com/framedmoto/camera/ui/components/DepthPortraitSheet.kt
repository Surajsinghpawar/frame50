package com.framedmoto.camera.ui.components

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.framedmoto.camera.editor.DepthPortraitPipeline
import com.framedmoto.camera.editor.PortraitBlurEngine
import com.framedmoto.camera.ui.theme.FrameColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class DepthToolMode(val label: String) {
    REFOCUS("Refocus"),
    OBJ_SELECT("Select Obj"),
    KEEP_BRUSH("+ Keep"),
    ERASE_BRUSH("- Erase")
}

/**
 * Full-screen in-Activity Depth Portrait Studio overlay (avoids Android 17 Dialog inset clipping).
 * Combines **Depth Anything V2 Small** + **MODNet**, tap-to-refocus, tap-to-select objects,
 * aperture slider `f/1.4–f/16`, disc bokeh, and a Keep/Erase mask fix brush.
 */
@Composable
fun DepthPortraitSheet(
    sourceBitmap: Bitmap,
    initialFStop: Float = 2.0f,
    onSave: (Bitmap, Float) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var statusText by remember { mutableStateOf("Loading Depth Anything V2 & MODNet…") }
    var isBusy by remember { mutableStateOf(true) }
    var buffers by remember { mutableStateOf<DepthPortraitPipeline.PortraitBuffers?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var editableMask by remember { mutableStateOf<FloatArray?>(null) }
    var maskRev by remember { mutableIntStateOf(0) }
    var focusDepth by remember { mutableFloatStateOf(0.75f) }
    var fStop by remember { mutableFloatStateOf(initialFStop.coerceIn(1.4f, 16f)) }
    var toolMode by remember { mutableStateOf(DepthToolMode.REFOCUS) }
    var previewBmp by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(sourceBitmap) {
        isBusy = true
        errorText = null
        val res = DepthPortraitPipeline.analyze(context, sourceBitmap, includeModnet = true) { msg ->
            statusText = msg
        }
        res.onSuccess { b ->
            buffers = b
            editableMask = b.personMatte?.copyOf()
            focusDepth = DepthPortraitPipeline.sampleDepthAt(b.depthMap, b.depthW, b.depthH, 0.5f, 0.45f)
            statusText = b.backendLabel
        }.onFailure { err ->
            errorText = err.message ?: "Depth pipeline failed"
        }
        isBusy = false
    }

    LaunchedEffect(buffers, focusDepth, fStop, maskRev) {
        val b = buffers ?: return@LaunchedEffect
        delay(60L)
        isBusy = true
        val out = DepthPortraitPipeline.renderDepthDiscBokeh(
            source = sourceBitmap,
            depth = b.depthMap,
            dw = b.depthW,
            dh = b.depthH,
            focusDepth = focusDepth,
            fStop = fStop,
            subjectMask = editableMask,
            maxEdge = 1024
        )
        previewBmp = out
        isBusy = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(25f)
            .background(FrameColors.Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("DEPTH PORTRAIT STUDIO", color = FrameColors.Amber, fontSize = 13.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    Text(
                        errorText ?: statusText,
                        color = if (errorText != null) FrameColors.Danger else FrameColors.Muted,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = FrameColors.Cream)
                }
            }

            Spacer(Modifier.height(8.dp))

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black)
                    .pointerInput(buffers, toolMode) {
                        if (toolMode == DepthToolMode.REFOCUS || toolMode == DepthToolMode.OBJ_SELECT) {
                            detectTapGestures { pos ->
                                val b = buffers ?: return@detectTapGestures
                                if (size.width <= 0 || size.height <= 0) return@detectTapGestures
                                val nx = (pos.x / size.width).coerceIn(0f, 1f)
                                val ny = (pos.y / size.height).coerceIn(0f, 1f)
                                if (toolMode == DepthToolMode.REFOCUS) {
                                    focusDepth = DepthPortraitPipeline.sampleDepthAt(b.depthMap, b.depthW, b.depthH, nx, ny)
                                    statusText = "Refocused · depth ${(focusDepth * 100).toInt()}%"
                                } else {
                                    editableMask = DepthPortraitPipeline.buildObjectMaskFromDepthTap(b.depthMap, b.depthW, b.depthH, nx, ny)
                                    focusDepth = DepthPortraitPipeline.sampleDepthAt(b.depthMap, b.depthW, b.depthH, nx, ny)
                                    maskRev++
                                    statusText = "Object selected at tap"
                                }
                            }
                        } else {
                            detectDragGestures { change, _ ->
                                val b = buffers ?: return@detectDragGestures
                                change.consume()
                                val nx = (change.position.x / size.width).coerceIn(0f, 1f)
                                val ny = (change.position.y / size.height).coerceIn(0f, 1f)
                                val m = editableMask ?: FloatArray(b.depthW * b.depthH) { 0f }.also { editableMask = it }
                                DepthPortraitPipeline.applyBrushStroke(
                                    mask = m,
                                    w = b.depthW,
                                    h = b.depthH,
                                    normX = nx,
                                    normY = ny,
                                    addToKeep = toolMode == DepthToolMode.KEEP_BRUSH
                                )
                                maskRev++
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Image(
                    bitmap = (previewBmp ?: sourceBitmap).asImageBitmap(),
                    contentDescription = "Depth portrait preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
                if (isBusy) {
                    CircularProgressIndicator(color = FrameColors.Amber, strokeWidth = 3.dp, modifier = Modifier.size(34.dp))
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DepthToolMode.entries.forEach { mode ->
                    val active = toolMode == mode
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) FrameColors.Amber else FrameColors.SurfaceHigh)
                            .clickable { toolMode = mode }
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val icon = when (mode) {
                            DepthToolMode.REFOCUS -> Icons.Rounded.CenterFocusStrong
                            DepthToolMode.OBJ_SELECT -> Icons.Rounded.TouchApp
                            else -> Icons.Rounded.Brush
                        }
                        Icon(icon, contentDescription = null, tint = if (active) FrameColors.Bg else FrameColors.Cream, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.size(3.dp))
                        Text(
                            mode.label,
                            color = if (active) FrameColors.Bg else FrameColors.Cream,
                            fontSize = 9.5.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("APERTURE · f/${String.format(java.util.Locale.US, "%.1f", fStop)}", color = FrameColors.Cream, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                Text("Disc bokeh · no halos", color = FrameColors.Muted, fontSize = 9.5.sp, fontFamily = FontFamily.Monospace)
            }
            Slider(
                value = PortraitBlurEngine.fStopToStopIndex(fStop).toFloat(),
                onValueChange = { idx -> fStop = PortraitBlurEngine.F_STOPS[idx.toInt().coerceIn(0, PortraitBlurEngine.F_STOPS.lastIndex)] },
                valueRange = 0f..PortraitBlurEngine.F_STOPS.lastIndex.toFloat(),
                steps = PortraitBlurEngine.F_STOPS.size - 2,
                colors = SliderDefaults.colors(thumbColor = FrameColors.Amber, activeTrackColor = FrameColors.Amber)
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(CircleShape)
                        .background(FrameColors.SurfaceHigh)
                        .clickable {
                            editableMask = buffers?.personMatte?.copyOf()
                            maskRev++
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text("RESET MASK", color = FrameColors.Cream, fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                }
                Box(
                    modifier = Modifier
                        .weight(1.4f)
                        .height(44.dp)
                        .clip(CircleShape)
                        .background(if (buffers != null) FrameColors.Amber else FrameColors.SurfaceHigh)
                        .clickable(enabled = buffers != null && !isBusy) {
                            val b = buffers ?: return@clickable
                            scope.launch {
                                isBusy = true
                                statusText = "Rendering full-res disc bokeh…"
                                val full = DepthPortraitPipeline.renderDepthDiscBokeh(
                                    source = sourceBitmap,
                                    depth = b.depthMap,
                                    dw = b.depthW,
                                    dh = b.depthH,
                                    focusDepth = focusDepth,
                                    fStop = fStop,
                                    subjectMask = editableMask,
                                    maxEdge = 2200
                                )
                                isBusy = false
                                onSave(full, fStop)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text("SAVE COPY", color = FrameColors.Bg, fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
