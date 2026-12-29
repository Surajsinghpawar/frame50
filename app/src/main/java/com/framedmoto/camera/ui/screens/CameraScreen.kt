package com.framedmoto.camera.ui.screens

import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.FlipCameraAndroid
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.LocalFlorist
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.framedmoto.camera.data.CaptureMode
import com.framedmoto.camera.data.CaptureQualityMode
import com.framedmoto.camera.data.Edge50UltraProfile
import com.framedmoto.camera.data.FlashMode
import com.framedmoto.camera.data.FrameReadiness
import com.framedmoto.camera.data.GridMode
import com.framedmoto.camera.data.LensKind
import com.framedmoto.camera.data.NormalizedBox
import com.framedmoto.camera.data.PortraitFocalLength
import com.framedmoto.camera.data.PortraitLighting
import com.framedmoto.camera.data.TimerMode
import com.framedmoto.camera.data.WhiteBalancePreset
import com.framedmoto.camera.ui.CameraUiState
import com.framedmoto.camera.ui.components.ZoomScrollWheel
import com.framedmoto.camera.ui.theme.FrameColors
import com.framedmoto.camera.vision.PoseGuide
import com.framedmoto.camera.vision.PoseLibrary
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@Composable
fun CameraScreen(
    state: CameraUiState,
    onTextureAttached: (TextureView) -> Unit,
    onTextureSizeChanged: (TextureView) -> Unit,
    onTextureDestroyed: (SurfaceTexture) -> Unit = {},
    onSelectLens: (LensKind) -> Unit,
    onSetZoomRatio: (Float) -> Unit,
    onToggleMacro: () -> Unit,
    onFlipCamera: () -> Unit,
    onCycleAspect: () -> Unit,
    onCycleGrid: () -> Unit,
    onCycleFlash: () -> Unit,
    onCycleTimer: () -> Unit = {},
    onToggleQualityMode: () -> Unit = {},
    onSelectPortraitFocal: (PortraitFocalLength) -> Unit = {},
    onSetPortraitFStop: (Float) -> Unit = {},
    onSelectPortraitLighting: (PortraitLighting) -> Unit = {},
    onApplyAutoSuggestion: () -> Unit = {},
    onUndoCamera: () -> Unit = {},
    onRedoCamera: () -> Unit = {},
    onToggleAeAfLock: () -> Unit = {},
    onToggleHistogram: () -> Unit = {},
    onToggleFocusPeaking: () -> Unit = {},
    onSelectCaptureMode: (CaptureMode) -> Unit = {},
    onTapFocus: (Float, Float) -> Unit,
    onPinchZoom: (Float) -> Unit,
    onScanClick: () -> Unit,
    onFocusAiSubject: () -> Unit = {},
    onClearScan: () -> Unit,
    onApplyLensSuggestion: () -> Unit,
    onToggleDrawFrame: () -> Unit,
    onManualFrameDrawn: (NormalizedBox) -> Unit,
    onSelectPose: (PoseGuide?) -> Unit,
    onPoseOpacityChange: (Float) -> Unit,
    onSetIso: (Int?) -> Unit,
    onSetShutter: (Long?) -> Unit,
    onSetEvSteps: (Int) -> Unit,
    onSetManualFocus: (Float?) -> Unit,
    onSetWhiteBalance: (WhiteBalancePreset) -> Unit,
    onToggleRaw: () -> Unit,
    onToggleSingleBurst: () -> Unit = {},
    onOpenRecentBurst: () -> Unit = {},
    onDismissRecentBurst: () -> Unit = {},
    onCapture: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenInspector: () -> Unit,
    onOpenSettings: () -> Unit
) {
    var showProDrawer by remember { mutableStateOf(false) }
    var showPoseDrawer by remember { mutableStateOf(false) }
    var focusIndicator by remember { mutableStateOf<Offset?>(null) }
    var dragStart by remember { mutableStateOf<Offset?>(null) }
    var dragCurrent by remember { mutableStateOf<Offset?>(null) }

    val activeLens = state.activeLens
    val isAligned = state.trackingState?.isAligned == true
    val shutterGlowColor = when {
        isAligned -> FrameColors.Mint
        state.scanResult != null -> FrameColors.Amber
        else -> FrameColors.Cream
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FrameColors.Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top minimal telemetry bar (clean, balanced spacing; Camera2 Inspector lives in Settings)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(if (state.flashMode == FlashMode.OFF) FrameColors.SurfaceHigh else FrameColors.Amber.copy(alpha = 0.2f))
                        .border(
                            0.7.dp,
                            if (state.flashMode == FlashMode.OFF) FrameColors.Border else FrameColors.Amber,
                            CircleShape
                        )
                        .clickable(onClick = onCycleFlash),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        when (state.flashMode) {
                            FlashMode.OFF -> Icons.Rounded.FlashOff
                            FlashMode.AUTO -> Icons.Rounded.FlashAuto
                            FlashMode.ON -> Icons.Rounded.FlashOn
                            FlashMode.TORCH -> Icons.Rounded.FlashlightOn
                        },
                        contentDescription = "Flash",
                        tint = if (state.flashMode == FlashMode.OFF) FrameColors.Cream else FrameColors.Amber,
                        modifier = Modifier.size(17.dp)
                    )
                }
                Text(
                    state.aspectRatio.label,
                    color = FrameColors.Cream,
                    fontSize = 10.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(FrameColors.SurfaceHigh)
                        .border(0.7.dp, FrameColors.Border, RoundedCornerShape(8.dp))
                        .clickable(onClick = onCycleAspect)
                        .padding(horizontal = 9.dp, vertical = 6.dp)
                )
                Text(
                    state.qualityMode.label,
                    color = if (state.qualityMode == CaptureQualityMode.QUALITY) FrameColors.Bg else FrameColors.Cream,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (state.qualityMode == CaptureQualityMode.QUALITY) FrameColors.Amber else FrameColors.SurfaceHigh
                        )
                        .border(
                            0.7.dp,
                            if (state.qualityMode == CaptureQualityMode.QUALITY) FrameColors.Amber else FrameColors.Border,
                            RoundedCornerShape(8.dp)
                        )
                        .clickable(onClick = onToggleQualityMode)
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
                Text(
                    if (state.rawEnabled) "DNG" else "JPG",
                    color = if (state.rawEnabled) FrameColors.Bg else FrameColors.Muted,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (state.rawEnabled) FrameColors.Mint else FrameColors.SurfaceHigh)
                        .border(
                            0.7.dp,
                            if (state.rawEnabled) FrameColors.Mint else FrameColors.Border,
                            RoundedCornerShape(8.dp)
                        )
                        .clickable(onClick = onToggleRaw)
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (state.timerMode != TimerMode.OFF) FrameColors.Amber else FrameColors.SurfaceHigh)
                        .border(
                            0.7.dp,
                            if (state.timerMode != TimerMode.OFF) FrameColors.Amber else FrameColors.Border,
                            RoundedCornerShape(8.dp)
                        )
                        .clickable(onClick = onCycleTimer)
                        .padding(horizontal = 7.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.Timer,
                        contentDescription = "Self timer",
                        tint = if (state.timerMode != TimerMode.OFF) FrameColors.Bg else FrameColors.Muted,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        state.timerMode.label,
                        color = if (state.timerMode != TimerMode.OFF) FrameColors.Bg else FrameColors.Muted,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(if (state.gridMode == GridMode.OFF) FrameColors.SurfaceHigh else FrameColors.Amber.copy(alpha = 0.2f))
                        .border(
                            0.7.dp,
                            if (state.gridMode == GridMode.OFF) FrameColors.Border else FrameColors.Amber,
                            CircleShape
                        )
                        .clickable(onClick = onCycleGrid),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.GridOn,
                        contentDescription = "Grid",
                        tint = if (state.gridMode == GridMode.OFF) FrameColors.Muted else FrameColors.Amber,
                        modifier = Modifier.size(17.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(FrameColors.SurfaceHigh)
                        .border(0.7.dp, FrameColors.Border, CircleShape)
                        .clickable(onClick = onOpenSettings),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Settings,
                        contentDescription = "Settings",
                        tint = FrameColors.Cream,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }

        // Viewfinder Container (TextureView stays fixed fillMaxSize so changing aspect ratio NEVER freezes or blanks Camera2!)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black)
                    .pointerInput(state.drawFrameMode) {
                        if (state.drawFrameMode) {
                            detectDragGestures(
                                onDragStart = { start ->
                                    dragStart = start
                                    dragCurrent = start
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    dragCurrent = change.position
                                },
                                onDragEnd = {
                                    val s = dragStart
                                    val e = dragCurrent
                                    if (s != null && e != null && size.width > 0 && size.height > 0) {
                                        val box = NormalizedBox(
                                            left = min(s.x, e.x) / size.width,
                                            top = min(s.y, e.y) / size.height,
                                            right = max(s.x, e.x) / size.width,
                                            bottom = max(s.y, e.y) / size.height
                                        )
                                        if (box.width > 0.08f && box.height > 0.08f) {
                                            onManualFrameDrawn(box)
                                        }
                                    }
                                    dragStart = null
                                    dragCurrent = null
                                },
                                onDragCancel = {
                                    dragStart = null
                                    dragCurrent = null
                                }
                            )
                        } else {
                            detectTapGestures { pos ->
                                if (size.width > 0 && size.height > 0) {
                                    focusIndicator = Offset(pos.x / size.width, pos.y / size.height)
                                    onTapFocus(pos.x / size.width, pos.y / size.height)
                                }
                            }
                        }
                    }
                    .pointerInput(state.drawFrameMode) {
                        if (!state.drawFrameMode) {
                            detectTransformGestures { _, _, zoom, _ ->
                                if (abs(zoom - 1f) > 0.02f) {
                                    onPinchZoom(zoom)
                                }
                            }
                        }
                    }
            ) {
                // Live Camera2 TextureView Preview (FIXED bounds — never resized on aspect toggle!)
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).apply {
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                    onTextureAttached(this@apply)
                                }
                                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                                    onTextureSizeChanged(this@apply)
                                }
                                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                    onTextureDestroyed(st)
                                    return true
                                }
                                override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                // Live Focus Peaking Overlay (Mint Sobel edges for Macro & Manual Focus)
                if (state.showFocusPeaking) {
                    state.peakingBitmap?.let { peak ->
                        Image(
                            bitmap = peak.asImageBitmap(),
                            contentDescription = "Focus peaking",
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                // Viewfinder Canvas Overlay: Aspect-Ratio Matte + Grid + Horizon Level + Pose Silhouette + AI Tracking Brackets
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val fullW = size.width
                    val fullH = size.height
                    val targetAspect = state.aspectRatio.portraitAspect.coerceIn(0.5f, 1.5f)
                    val containerAspect = if (fullH > 0f) fullW / fullH else 0.75f

                    // Fit exact crop rectangle inside the fixed viewfinder container (works perfectly for 9:16, 3:4, 4:5, 1:1!)
                    val cropW: Float
                    val cropH: Float
                    if (containerAspect > targetAspect) {
                        cropH = fullH
                        cropW = fullH * targetAspect
                    } else {
                        cropW = fullW
                        cropH = fullW / targetAspect
                    }
                    val cropL = (fullW - cropW) * 0.5f
                    val cropT = (fullH - cropH) * 0.5f
                    val cropR = cropL + cropW
                    val cropB = cropT + cropH

                    // Dim area outside active aspect ratio frame
                    val matte = Color.Black.copy(alpha = 0.80f)
                    if (cropT > 1f) {
                        drawRect(matte, Offset(0f, 0f), Size(fullW, cropT))
                        drawRect(matte, Offset(0f, cropB), Size(fullW, fullH - cropB))
                    }
                    if (cropL > 1f) {
                        drawRect(matte, Offset(0f, cropT), Size(cropL, cropH))
                        drawRect(matte, Offset(cropR, cropT), Size(fullW - cropR, cropH))
                    }
                    // Crisp hairline border showing exact captured framing
                    drawRect(
                        color = FrameColors.Amber.copy(alpha = 0.55f),
                        topLeft = Offset(cropL, cropT),
                        size = Size(cropW, cropH),
                        style = Stroke(width = 2f)
                    )

                    // Composition Grid (aligned inside active crop rect)
                    val gridColor = Color.White.copy(alpha = 0.24f)
                    when (state.gridMode) {
                        GridMode.THIRDS -> {
                            drawLine(gridColor, Offset(cropL + cropW / 3f, cropT), Offset(cropL + cropW / 3f, cropB), 1f)
                            drawLine(gridColor, Offset(cropL + 2f * cropW / 3f, cropT), Offset(cropL + 2f * cropW / 3f, cropB), 1f)
                            drawLine(gridColor, Offset(cropL, cropT + cropH / 3f), Offset(cropR, cropT + cropH / 3f), 1f)
                            drawLine(gridColor, Offset(cropL, cropT + 2f * cropH / 3f), Offset(cropR, cropT + 2f * cropH / 3f), 1f)
                        }
                        GridMode.GOLDEN -> {
                            val g1 = 0.382f
                            val g2 = 0.618f
                            drawLine(gridColor, Offset(cropL + cropW * g1, cropT), Offset(cropL + cropW * g1, cropB), 1f)
                            drawLine(gridColor, Offset(cropL + cropW * g2, cropT), Offset(cropL + cropW * g2, cropB), 1f)
                            drawLine(gridColor, Offset(cropL, cropT + cropH * g1), Offset(cropR, cropT + cropH * g1), 1f)
                            drawLine(gridColor, Offset(cropL, cropT + cropH * g2), Offset(cropR, cropT + cropH * g2), 1f)
                        }
                        GridMode.DIAGONAL -> {
                            drawLine(gridColor, Offset(cropL, cropT), Offset(cropR, cropB), 1f)
                            drawLine(gridColor, Offset(cropR, cropT), Offset(cropL, cropB), 1f)
                        }
                        GridMode.OFF -> Unit
                    }

                    // Horizon Level Indicator
                    val cx = cropL + cropW * 0.5f
                    val cy = cropT + cropH * 0.5f
                    val levelColor = if (state.isLevel) FrameColors.Mint.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.45f)
                    rotate(degrees = state.rollDeg.coerceIn(-25f, 25f), pivot = Offset(cx, cy)) {
                        val half = cropW * 0.11f
                        drawLine(levelColor, Offset(cx - half, cy), Offset(cx - 14f, cy), 2.5f, StrokeCap.Round)
                        drawLine(levelColor, Offset(cx + 14f, cy), Offset(cx + half, cy), 2.5f, StrokeCap.Round)
                    }
                    drawCircle(levelColor, radius = 3.5f, center = Offset(cx, cy))

                    // Pose Silhouette Overlay (inside active crop rect)
                    state.activePose?.let { pose ->
                        val pColor = FrameColors.Cream.copy(alpha = state.poseOpacity)
                        val stroke = Stroke(width = 5f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f)))
                        drawCircle(
                            color = pColor,
                            radius = pose.headRadius * cropW,
                            center = Offset(cropL + pose.headCenter.x * cropW, cropT + pose.headCenter.y * cropH),
                            style = stroke
                        )
                        pose.joints.forEach { (a, b) ->
                            drawLine(
                                color = pColor,
                                start = Offset(cropL + a.x * cropW, cropT + a.y * cropH),
                                end = Offset(cropL + b.x * cropW, cropT + b.y * cropH),
                                strokeWidth = 5f,
                                cap = StrokeCap.Round,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))
                            )
                        }
                    }

                    // Active Drag-to-Draw Frame
                    val ds = dragStart
                    val dc = dragCurrent
                    if (ds != null && dc != null) {
                        val l = min(ds.x, dc.x)
                        val t = min(ds.y, dc.y)
                        val r = max(ds.x, dc.x)
                        val b = max(ds.y, dc.y)
                        drawRect(
                            color = FrameColors.Amber.copy(alpha = 0.14f),
                            topLeft = Offset(l, t),
                            size = Size(r - l, b - t)
                        )
                        drawRect(
                            color = FrameColors.Amber,
                            topLeft = Offset(l, t),
                            size = Size(r - l, b - t),
                            style = Stroke(width = 3f)
                        )
                    }

                    // Scanned / Tracked OR Live Offline Auto-Frame Composition Brackets
                    val activeScan = state.scanResult ?: state.autoSuggestion
                    val readinessColor = when (activeScan?.readiness) {
                        FrameReadiness.OPTIMAL -> FrameColors.Mint
                        FrameReadiness.POOR -> FrameColors.Danger
                        else -> FrameColors.Amber
                    }
                    val lockedBox = state.trackingState?.activeBox ?: state.scanResult?.targetBox
                    val autoBox = if (lockedBox == null && state.settings.autoOfflineSceneSuggestEnabled && !state.drawFrameMode) {
                        state.autoSuggestion?.targetBox
                    } else null
                    val box = lockedBox ?: autoBox
                    if (box != null) {
                        val isLocked = lockedBox != null
                        val l = box.left * fullW
                        val t = box.top * fullH
                        val r = box.right * fullW
                        val b = box.bottom * fullH
                        val corner = min(r - l, b - t) * (if (isLocked) 0.18f else 0.14f)
                        val c = when {
                            isLocked && isAligned -> FrameColors.Mint
                            isLocked -> readinessColor
                            else -> readinessColor.copy(alpha = 0.85f)
                        }

                        drawRect(
                            color = c.copy(alpha = if (isLocked) 0.08f else 0.04f),
                            topLeft = Offset(l, t),
                            size = Size(r - l, b - t)
                        )
                        val sw = if (isLocked && isAligned) 7f else if (isLocked) 5.5f else 3.8f
                        drawLine(c, Offset(l, t), Offset(l + corner, t), sw, StrokeCap.Round)
                        drawLine(c, Offset(l, t), Offset(l, t + corner), sw, StrokeCap.Round)
                        drawLine(c, Offset(r, t), Offset(r - corner, t), sw, StrokeCap.Round)
                        drawLine(c, Offset(r, t), Offset(r, t + corner), sw, StrokeCap.Round)
                        drawLine(c, Offset(l, b), Offset(l + corner, b), sw, StrokeCap.Round)
                        drawLine(c, Offset(l, b), Offset(l, b - corner), sw, StrokeCap.Round)
                        drawLine(c, Offset(r, b), Offset(r - corner, b), sw, StrokeCap.Round)
                        drawLine(c, Offset(r, b), Offset(r, b - corner), sw, StrokeCap.Round)
                        if (isLocked) {
                            drawCircle(c, radius = 5f, center = Offset((l + r) / 2f, (t + b) / 2f))
                        } else {
                            drawCircle(c, radius = 3.5f, center = Offset((l + r) / 2f, (t + b) / 2f))
                        }
                    }

                    // Offline AI Focus Target Crosshair at exact subject/eye coordinates
                    if (activeScan != null && !state.drawFrameMode && focusIndicator == null) {
                        val showFocus = state.scanResult != null || state.settings.autoOfflineSceneSuggestEnabled
                        if (showFocus) {
                            val fx = activeScan.focusX * fullW
                            val fy = activeScan.focusY * fullH
                            val focused = activeScan.isSubjectInFocus
                            val fc = if (state.scanResult != null && isAligned) FrameColors.Mint else readinessColor
                            val ringR = if (focused) 14f else 22f
                            val tickLen = if (focused) 7f else 10f
                            val fStroke = if (focused) 2.2f else 3.2f
                            drawCircle(
                                color = fc.copy(alpha = if (focused) 0.85f else 0.96f),
                                radius = ringR,
                                center = Offset(fx, fy),
                                style = Stroke(width = fStroke)
                            )
                            drawCircle(fc, radius = 2.6f, center = Offset(fx, fy))
                            drawLine(fc, Offset(fx - ringR - tickLen, fy), Offset(fx - ringR + 2f, fy), fStroke, StrokeCap.Round)
                            drawLine(fc, Offset(fx + ringR - 2f, fy), Offset(fx + ringR + tickLen, fy), fStroke, StrokeCap.Round)
                            drawLine(fc, Offset(fx, fy - ringR - tickLen), Offset(fx, fy - ringR + 2f), fStroke, StrokeCap.Round)
                            drawLine(fc, Offset(fx, fy + ringR - 2f), Offset(fx, fy + ringR + tickLen), fStroke, StrokeCap.Round)
                        }
                    }

                    // Tap-to-focus ring
                    focusIndicator?.let { f ->
                        drawCircle(
                            color = FrameColors.Amber.copy(alpha = 0.85f),
                            radius = 36f,
                            center = Offset(f.x * fullW, f.y * fullH),
                            style = Stroke(width = 2.5f)
                        )
                    }
                }

                // Clean top-left optical readout + optional Histogram + live Shake/Low-Light warnings
                Column(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    activeLens?.let { lens ->
                        val z = state.currentZoomRatio
                        val eqMm = Edge50UltraProfile.equivalentFocalMm(z, lens.kind.isFront)
                        val zStr = if (z < 1f) String.format(Locale.US, "%.2f×", z) else String.format(Locale.US, "%.1f×", z)
                        val ap = when {
                            lens.kind.isFront -> "f/1.9"
                            z <= 0.68f -> "f/2.0"
                            z >= 2.60f -> "f/2.4"
                            else -> "f/1.6"
                        }
                        Text(
                            "$zStr · ${eqMm}mm · $ap · ${if (lens.supportsRaw) "RAW" else lens.kind.mpLabel}",
                            color = FrameColors.Cream,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier
                                .background(FrameColors.OverlayDark.copy(alpha = 0.78f), RoundedCornerShape(8.dp))
                                .border(0.5.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    if (state.showHistogram) {
                        state.histogramData?.let { hd ->
                            com.framedmoto.camera.ui.components.LiveHistogramCard(data = hd)
                        }
                        Text(
                            "ISO ${state.liveIso} · ${Edge50UltraProfile.formatShutter(state.liveShutterNs)}",
                            color = FrameColors.Amber,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier
                                .background(FrameColors.OverlayDark, RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    // Advanced #5: Live Shake & Low-Light warnings
                    state.shakeWarning?.let { warn ->
                        Row(
                            modifier = Modifier
                                .background(FrameColors.Danger.copy(alpha = 0.88f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = Color.White, modifier = Modifier.size(11.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(warn, color = Color.White, fontSize = 9.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        }
                    }
                    state.lowLightWarning?.let { warn ->
                        Row(
                            modifier = Modifier
                                .background(FrameColors.OverlayDark.copy(alpha = 0.84f), RoundedCornerShape(8.dp))
                                .border(1.dp, FrameColors.Amber.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                                .clickable { onSelectCaptureMode(CaptureMode.NIGHT) }
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = FrameColors.Amber, modifier = Modifier.size(11.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(warn, color = FrameColors.Amber, fontSize = 9.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Draw-Frame toggle & Pose toggle quick pills on right edge
                Column(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = onToggleDrawFrame,
                        modifier = Modifier
                            .size(34.dp)
                            .background(
                                if (state.drawFrameMode) FrameColors.Amber else FrameColors.OverlayDark,
                                CircleShape
                            )
                    ) {
                        Icon(
                            Icons.Rounded.CropFree,
                            contentDescription = "Draw custom frame",
                            tint = if (state.drawFrameMode) FrameColors.Bg else FrameColors.Cream,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = { showPoseDrawer = !showPoseDrawer; if (showPoseDrawer) showProDrawer = false },
                        modifier = Modifier
                            .size(34.dp)
                            .background(
                                if (state.activePose != null || showPoseDrawer) FrameColors.Amber else FrameColors.OverlayDark,
                                CircleShape
                            )
                    ) {
                        Icon(
                            Icons.Rounded.AccessibilityNew,
                            contentDescription = "Pose guides",
                            tint = if (state.activePose != null || showPoseDrawer) FrameColors.Bg else FrameColors.Cream,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onToggleMacro,
                        modifier = Modifier
                            .size(34.dp)
                            .background(
                                if (state.manualFocusNormalized != null) FrameColors.Mint else FrameColors.OverlayDark,
                                CircleShape
                            )
                    ) {
                        Icon(
                            Icons.Rounded.LocalFlorist,
                            contentDescription = "Macro / Telemacro focus lock",
                            tint = if (state.manualFocusNormalized != null) FrameColors.Bg else FrameColors.Cream,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onToggleAeAfLock,
                        modifier = Modifier
                            .size(34.dp)
                            .background(
                                if (state.aeAfLocked) FrameColors.Amber else FrameColors.OverlayDark,
                                CircleShape
                            )
                    ) {
                        Icon(
                            if (state.aeAfLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                            contentDescription = "AE/AWB Lock",
                            tint = if (state.aeAfLocked) FrameColors.Bg else FrameColors.Cream,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    if (state.canUndoCamera) {
                        IconButton(
                            onClick = onUndoCamera,
                            modifier = Modifier
                                .size(34.dp)
                                .background(FrameColors.OverlayDark.copy(alpha = 0.85f), CircleShape)
                                .border(1.dp, FrameColors.Amber.copy(alpha = 0.65f), CircleShape)
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.Undo,
                                contentDescription = "Undo camera change",
                                tint = FrameColors.Amber,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                    if (state.canRedoCamera) {
                        IconButton(
                            onClick = onRedoCamera,
                            modifier = Modifier
                                .size(34.dp)
                                .background(FrameColors.OverlayDark.copy(alpha = 0.85f), CircleShape)
                                .border(1.dp, FrameColors.Mint.copy(alpha = 0.65f), CircleShape)
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.Redo,
                                contentDescription = "Redo camera change",
                                tint = FrameColors.Mint,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }

                // Live self-timer countdown overlay
                if (state.timerCountdownSec > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(96.dp)
                            .background(FrameColors.OverlayDark, CircleShape)
                            .border(2.dp, FrameColors.Amber, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "${state.timerCountdownSec}",
                            color = FrameColors.Amber,
                            fontSize = 48.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                // Quick tap-to-expose EV bar (shown after tapping focus or when EV != 0)
                if ((focusIndicator != null || state.evSteps != 0) && state.scanResult == null && state.timerCountdownSec == 0) {
                    val evMin = activeLens?.evMin ?: -6
                    val evMax = activeLens?.evMax ?: 6
                    val evStep = activeLens?.evStep ?: (1f / 3f)
                    val evVal = state.evSteps * evStep
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 24.dp, vertical = 10.dp)
                            .background(FrameColors.OverlayDark, RoundedCornerShape(20.dp))
                            .border(1.dp, FrameColors.Border, RoundedCornerShape(20.dp))
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            String.format(Locale.US, "EV %+.1f", evVal),
                            color = if (state.evSteps != 0) FrameColors.Amber else FrameColors.Cream,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.width(52.dp)
                        )
                        Slider(
                            value = state.evSteps.toFloat(),
                            onValueChange = { onSetEvSteps(it.toInt()) },
                            valueRange = evMin.toFloat()..evMax.toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = FrameColors.Amber,
                                activeTrackColor = FrameColors.Amber,
                                inactiveTrackColor = FrameColors.SurfaceHigh
                            ),
                            modifier = Modifier.width(150.dp).height(26.dp)
                        )
                        if (state.evSteps != 0) {
                            Text(
                                "0",
                                color = FrameColors.Muted,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier
                                    .clickable { onSetEvSteps(0) }
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                // Active AI Scan coaching card OR live Offline Auto-Frame coach card inside bottom of viewfinder
                val effCurLens = com.framedmoto.camera.vision.CompositionScanner.effectiveLensKind(
                    state.activeLens?.kind ?: LensKind.WIDE,
                    state.currentZoomRatio
                )
                androidx.compose.animation.AnimatedVisibility(
                    visible = state.scanResult != null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(10.dp)
                ) {
                    state.scanResult?.let { scan ->
                        val needsLensSwitch = effCurLens != scan.recommendedLens
                        val scanColor = when {
                            isAligned -> FrameColors.Mint
                            scan.readiness == FrameReadiness.OPTIMAL -> FrameColors.Mint
                            scan.readiness == FrameReadiness.POOR -> FrameColors.Danger
                            else -> FrameColors.Amber
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(FrameColors.OverlayDark.copy(alpha = 0.88f), RoundedCornerShape(14.dp))
                                .border(
                                    1.dp,
                                    scanColor.copy(alpha = 0.82f),
                                    RoundedCornerShape(14.dp)
                                )
                                .padding(horizontal = 12.dp, vertical = 9.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    state.trackingState?.nudgeText ?: "${scan.subjectLabel.uppercase()} · ${scan.compositionRule}",
                                    color = scanColor,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    letterSpacing = 0.5.sp,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f).padding(end = 6.dp)
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "${scan.readiness.label} ${scan.readinessScore}%",
                                        color = FrameColors.Bg,
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(scanColor)
                                            .padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        "${scan.source.label}",
                                        color = FrameColors.Muted,
                                        fontSize = 8.5.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "Clear scan",
                                        tint = FrameColors.Muted,
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clickable(onClick = onClearScan)
                                    )
                                }
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(scan.instruction, color = FrameColors.Cream, fontSize = 12.sp)
                            Spacer(Modifier.height(6.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    if (scan.isSubjectInFocus) "FOCUS" else "FOCUS NOW",
                                    color = if (scan.isSubjectInFocus) scanColor else FrameColors.Bg,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (scan.isSubjectInFocus) scanColor.copy(alpha = 0.16f) else scanColor)
                                        .border(0.8.dp, scanColor.copy(alpha = 0.72f), RoundedCornerShape(8.dp))
                                        .clickable(onClick = onFocusAiSubject)
                                        .padding(horizontal = 9.dp, vertical = 4.dp)
                                )
                                if (needsLensSwitch) {
                                    Text(
                                        "SWITCH → ${scan.recommendedLens.zoomLabel} (${scan.recommendedLens.shortSpec})",
                                        color = FrameColors.Bg,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(FrameColors.Amber)
                                            .clickable(onClick = onApplyLensSuggestion)
                                            .padding(horizontal = 9.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Sleek automatic Offline Frame Coach Card (shown immediately on camera open without pressing Scan!)
                androidx.compose.animation.AnimatedVisibility(
                    visible = state.scanResult == null &&
                        state.autoSuggestion != null &&
                        state.settings.autoOfflineSceneSuggestEnabled &&
                        state.timerCountdownSec == 0 &&
                        focusIndicator == null &&
                        state.evSteps == 0 &&
                        !state.drawFrameMode,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    state.autoSuggestion?.let { sug ->
                        val needsLensSwitch = effCurLens != sug.recommendedLens
                        val sugColor = when (sug.readiness) {
                            FrameReadiness.OPTIMAL -> FrameColors.Mint
                            FrameReadiness.POOR -> FrameColors.Danger
                            FrameReadiness.ADJUST -> FrameColors.Amber
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(FrameColors.OverlayDark.copy(alpha = 0.84f))
                                .border(
                                    0.9.dp,
                                    sugColor.copy(alpha = 0.72f),
                                    RoundedCornerShape(14.dp)
                                )
                                .clickable(onClick = onApplyAutoSuggestion)
                                .padding(horizontal = 11.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        "${sug.readiness.label} ${sug.readinessScore}%",
                                        color = FrameColors.Bg,
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(sugColor)
                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                    Text(
                                        "${sug.subjectLabel.uppercase()} · ${sug.compositionRule}",
                                        color = sugColor,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1
                                    )
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    sug.instruction,
                                    color = FrameColors.Cream,
                                    fontSize = 11.sp,
                                    maxLines = 1
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    "FOCUS",
                                    color = if (sug.isSubjectInFocus) sugColor else FrameColors.Bg,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (sug.isSubjectInFocus) sugColor.copy(alpha = 0.16f) else sugColor)
                                        .border(0.8.dp, sugColor.copy(alpha = 0.72f), RoundedCornerShape(8.dp))
                                        .clickable(onClick = onFocusAiSubject)
                                        .padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                                if (needsLensSwitch) {
                                    Text(
                                        "→ ${sug.recommendedLens.zoomLabel}",
                                        color = FrameColors.Bg,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(FrameColors.Amber)
                                            .padding(horizontal = 8.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Compact top-center Burst Capture Progress Pill (keeps center viewfinder unobstructed!)
                state.burstProgress?.let { bp ->
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 48.dp)
                            .background(FrameColors.OverlayDark.copy(alpha = 0.90f), RoundedCornerShape(16.dp))
                            .border(1.dp, FrameColors.Amber, RoundedCornerShape(16.dp))
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            bp.statusText,
                            color = FrameColors.Cream,
                            fontSize = 10.5.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(5.dp))
                        val frac = if (bp.total > 0) (bp.captured.toFloat() / bp.total).coerceIn(0f, 1f) else 0f
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { frac },
                            color = FrameColors.Amber,
                            trackColor = FrameColors.SurfaceHigh,
                            modifier = Modifier
                                .width(136.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                        )
                    }
                }

                // Floating non-blocking Post-Burst action pill ("BEST 86 · PICK 5 →")
                androidx.compose.animation.AnimatedVisibility(
                    visible = state.recentBurstPill != null && state.burstProgress == null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 48.dp)
                ) {
                    state.recentBurstPill?.let { pill ->
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .background(FrameColors.Mint)
                                .clickable(onClick = onOpenRecentBurst)
                                .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = FrameColors.Bg,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                pill,
                                color = FrameColors.Bg,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Dismiss",
                                tint = FrameColors.Bg.copy(alpha = 0.72f),
                                modifier = Modifier
                                    .size(14.dp)
                                    .clickable(onClick = onDismissRecentBurst)
                            )
                        }
                    }
                }

                // Ephemeral status banner or camera error
                val msg = state.cameraError ?: state.statusBanner
                if (msg != null && state.scanResult == null) {
                    val showAutoCard = state.autoSuggestion != null &&
                        state.settings.autoOfflineSceneSuggestEnabled &&
                        state.timerCountdownSec == 0 &&
                        focusIndicator == null &&
                        state.evSteps == 0 &&
                        !state.drawFrameMode
                    Text(
                        msg,
                        color = if (state.cameraError != null) FrameColors.Danger else FrameColors.Cream,
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = if (showAutoCard) 80.dp else 12.dp)
                            .background(FrameColors.OverlayDark.copy(alpha = 0.90f), RoundedCornerShape(10.dp))
                            .border(0.6.dp, FrameColors.Border, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }

        // Optional Slide-Up Pose Library Drawer
        AnimatedVisibility(visible = showPoseDrawer) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(FrameColors.Surface)
                    .padding(vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "POSE GUIDES",
                        color = FrameColors.Amber,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                    Text(
                        "OFF",
                        color = FrameColors.Muted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { onSelectPose(null) }
                    )
                }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(PoseLibrary.poses) { pose ->
                        val active = state.activePose?.id == pose.id
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) FrameColors.Amber else FrameColors.SurfaceHigh)
                                .clickable { onSelectPose(if (active) null else pose) }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Text(
                                pose.title,
                                color = if (active) FrameColors.Bg else FrameColors.Cream,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "${pose.category} · ${pose.bestLens.focalEqMm}mm",
                                color = if (active) FrameColors.Bg.copy(alpha = 0.8f) else FrameColors.Muted,
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
                if (state.activePose != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Opacity", color = FrameColors.Muted, fontSize = 10.sp)
                        Slider(
                            value = state.poseOpacity,
                            onValueChange = onPoseOpacityChange,
                            valueRange = 0.2f..0.9f,
                            colors = SliderDefaults.colors(
                                thumbColor = FrameColors.Amber,
                                activeTrackColor = FrameColors.Amber
                            ),
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                        )
                    }
                }
            }
        }

        // Optional Slide-Up Pro Manual Control Drawer
        AnimatedVisibility(visible = showProDrawer) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(FrameColors.Surface)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Pro HUD toggles (Histogram, Focus Peaking, AE/AWB Lock)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("HUD", color = FrameColors.Amber, fontSize = 10.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.width(34.dp))
                    Chip("HIST", state.showHistogram) { onToggleHistogram() }
                    Chip("PEAK", state.showFocusPeaking) { onToggleFocusPeaking() }
                    Chip(if (state.aeAfLocked) "LOCKED" else "LOCK", state.aeAfLocked) { onToggleAeAfLock() }
                }
                // ISO Stops (filtered dynamically to Edge 50 Ultra HAL range: 100–25500 rear, 100–6400 front)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("ISO", color = FrameColors.Amber, fontSize = 10.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.width(34.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(Edge50UltraProfile.isoStopsFor(activeLens)) { (label, value) ->
                            val selected = (value == -1 && state.isoManual == null) || state.isoManual == value
                            Chip(label, selected) { onSetIso(if (value == -1) null else value) }
                        }
                    }
                }
                // Shutter Speed Stops (filtered dynamically to real HAL limits: 1/15384s–1/4s rear)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("SS", color = FrameColors.Amber, fontSize = 10.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.width(34.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(Edge50UltraProfile.shutterStopsFor(activeLens)) { (label, value) ->
                            val selected = (value == -1L && state.shutterNsManual == null) || state.shutterNsManual == value
                            Chip(label, selected) { onSetShutter(if (value == -1L) null else value) }
                        }
                    }
                }
                // White Balance Presets
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("WB", color = FrameColors.Amber, fontSize = 10.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.width(34.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(WhiteBalancePreset.entries) { wb ->
                            Chip(wb.label, state.wbPreset == wb) { onSetWhiteBalance(wb) }
                        }
                    }
                }
                // EV Exposure Bias + Manual Focus
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val evMin = activeLens?.evMin ?: -6
                    val evMax = activeLens?.evMax ?: 6
                    val evStep = activeLens?.evStep ?: (1f / 3f)
                    Text(
                        String.format(Locale.US, "EV %+.1f", state.evSteps * evStep),
                        color = FrameColors.Cream,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.width(56.dp)
                    )
                    Slider(
                        value = state.evSteps.toFloat(),
                        onValueChange = { onSetEvSteps(it.toInt()) },
                        valueRange = evMin.toFloat()..evMax.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = FrameColors.Amber,
                            activeTrackColor = FrameColors.Amber
                        ),
                        modifier = Modifier.weight(1f)
                    )
                }
                if ((activeLens?.minFocusDistance ?: 0f) > 0f) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            Edge50UltraProfile.formatFocusDistance(
                                state.manualFocusNormalized,
                                activeLens?.minFocusDistance ?: 0f
                            ),
                            color = if (state.manualFocusNormalized == null) FrameColors.Amber else FrameColors.Mint,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier
                                .width(56.dp)
                                .clickable { onSetManualFocus(null) }
                        )
                        Slider(
                            value = state.manualFocusNormalized ?: 0f,
                            onValueChange = { onSetManualFocus(it) },
                            valueRange = 0f..1f,
                            colors = SliderDefaults.colors(
                                thumbColor = FrameColors.Cream,
                                activeTrackColor = FrameColors.Cream
                            ),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Portrait Mode Stock-Style Controls (24/35/50/85mm · f/1.4–f/16 aperture · Natural/Studio/Contour/Stage/Mono)
        AnimatedVisibility(visible = state.captureMode == CaptureMode.PORTRAIT) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(FrameColors.Surface)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PortraitFocalLength.entries.forEach { focal ->
                            val selected = state.portraitFocalLength == focal
                            Text(
                                focal.label,
                                color = if (selected) FrameColors.Bg else FrameColors.Cream,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) FrameColors.Amber else FrameColors.SurfaceHigh)
                                    .clickable { onSelectPortraitFocal(focal) }
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                            )
                        }
                    }
                    Text(
                        String.format(Locale.US, "f/%.1f", state.portraitFStop),
                        color = FrameColors.Mint,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("BOKEH", color = FrameColors.Muted, fontSize = 9.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.width(42.dp))
                    Slider(
                        value = state.portraitFStop,
                        onValueChange = onSetPortraitFStop,
                        valueRange = 1.4f..16f,
                        colors = SliderDefaults.colors(
                            thumbColor = FrameColors.Mint,
                            activeTrackColor = FrameColors.Mint,
                            inactiveTrackColor = FrameColors.SurfaceHigh
                        ),
                        modifier = Modifier.weight(1f).height(26.dp)
                    )
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(PortraitLighting.entries) { style ->
                        val active = state.portraitLighting == style
                        Text(
                            style.label,
                            color = if (active) FrameColors.Bg else FrameColors.Cream,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) FrameColors.Mint else FrameColors.SurfaceHigh)
                                .clickable { onSelectPortraitLighting(style) }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }

        // Tactile Rotary Zoom Scroll Wheel + AI SCAN Button Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val isFront = activeLens?.kind?.isFront == true
            ZoomScrollWheel(
                currentZoom = state.currentZoomRatio,
                minZoom = activeLens?.minZoomRatio ?: if (isFront) 1.0f else 0.5f,
                maxZoom = activeLens?.maxZoomRatio ?: if (isFront) 8.0f else 20.0f,
                isFront = isFront,
                hapticsEnabled = state.settings.hapticsEnabled,
                onZoomChange = onSetZoomRatio,
                modifier = Modifier.weight(1f)
            )

            // ✦ AI SCAN Button (Deep Gemini Vision when enabled or subject-locking CV scan)
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(FrameColors.SurfaceHigh)
                    .border(
                        1.5.dp,
                        if (state.scanResult != null) FrameColors.Mint else FrameColors.Amber,
                        RoundedCornerShape(14.dp)
                    )
                    .clickable(enabled = !state.isScanning, onClick = onScanClick)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                if (state.isScanning) {
                    CircularProgressIndicator(
                        color = FrameColors.Amber,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                } else {
                    Icon(
                        Icons.Rounded.AutoAwesome,
                        contentDescription = "AI Scan",
                        tint = if (state.scanResult != null) FrameColors.Mint else FrameColors.Amber,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    if (state.isScanning) "..." else "AI SCAN",
                    color = FrameColors.Cream,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 0.5.sp
                )
            }
        }

        // Redesigned Capture Mode Switcher (PHOTO · PORTRAIT · UHDR · NIGHT)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .background(FrameColors.SurfaceHigh, RoundedCornerShape(16.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                CaptureMode.entries.forEach { mode ->
                    val selected = state.captureMode == mode
                    val activeColor = when (mode) {
                        CaptureMode.NIGHT -> FrameColors.Mint
                        CaptureMode.PORTRAIT -> FrameColors.Amber
                        CaptureMode.ULTRA_HDR -> FrameColors.Amber
                        CaptureMode.PHOTO -> FrameColors.Cream
                    }
                    Text(
                        mode.label,
                        color = if (selected) FrameColors.Bg else FrameColors.Muted,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 0.6.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(13.dp))
                            .background(if (selected) activeColor else Color.Transparent)
                            .clickable(enabled = !state.isCapturing) { onSelectCaptureMode(mode) }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
            }
        }

        // Bottom Shutter Deck
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Library thumbnail button (decoded asynchronously off main thread)
            val latest = state.libraryRecords.firstOrNull()
            val thumbBmp by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(
                initialValue = null,
                key1 = latest?.thumbPath
            ) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    latest?.let { runCatching { BitmapFactory.decodeFile(it.thumbPath)?.asImageBitmap() }.getOrNull() }
                }
            }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(FrameColors.SurfaceHigh)
                    .border(
                        1.dp,
                        if (state.backgroundSaveCount > 0) FrameColors.Amber else FrameColors.Border,
                        RoundedCornerShape(10.dp)
                    )
                    .clickable(onClick = onOpenLibrary),
                contentAlignment = Alignment.Center
            ) {
                val bmpLocal = thumbBmp
                if (bmpLocal != null) {
                    Image(
                        bitmap = bmpLocal,
                        contentDescription = "Library",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = "Library", tint = FrameColors.Cream)
                }
                if (state.backgroundSaveCount > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(FrameColors.OverlayDark.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = FrameColors.Amber,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Pro Manual Drawer toggle
            IconButton(
                onClick = { showProDrawer = !showProDrawer; if (showProDrawer) showPoseDrawer = false },
                modifier = Modifier
                    .size(44.dp)
                    .background(
                        if (showProDrawer) FrameColors.Amber else FrameColors.SurfaceHigh,
                        CircleShape
                    )
            ) {
                Icon(
                    Icons.Rounded.Tune,
                    contentDescription = "Manual Pro controls",
                    tint = if (showProDrawer) FrameColors.Bg else FrameColors.Cream
                )
            }

            // Shutter Button (lights up Mint when aligned + level, shows live count while bursting)
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .border(3.5.dp, shutterGlowColor, CircleShape)
                    .clickable(enabled = !state.isCapturing, onClick = onCapture)
                    .padding(6.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            if (state.isCapturing) FrameColors.Amber else shutterGlowColor,
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    val bp = state.burstProgress
                    if (bp != null && bp.total > 0) {
                        Text(
                            "${bp.captured}/${bp.total}",
                            color = FrameColors.Bg,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Front 21mm PDAF Selfie flip
            IconButton(
                onClick = onFlipCamera,
                modifier = Modifier
                    .size(44.dp)
                    .background(
                        if (activeLens?.kind?.isFront == true) FrameColors.Amber else FrameColors.SurfaceHigh,
                        CircleShape
                    )
            ) {
                Icon(
                    Icons.Rounded.FlipCameraAndroid,
                    contentDescription = "Flip front/rear camera",
                    tint = if (activeLens?.kind?.isFront == true) FrameColors.Bg else FrameColors.Cream
                )
            }

            // Interactive Capture Mode Badge (tap to toggle instant 1× PHOTO ↔ fast ×N BURST right from camera!)
            val canToggleSingleBurst = state.captureMode == CaptureMode.PHOTO &&
                !state.rawEnabled &&
                !state.settings.exposureBracketHdrEnabled &&
                !(state.settings.multiFrameSuperResZoomEnabled && state.currentZoomRatio >= 2.5f)
            val (badgeTop, badgeBot, badgeColor) = when {
                state.captureMode == CaptureMode.NIGHT -> Triple("6×", "NIGHT", FrameColors.Mint)
                state.captureMode == CaptureMode.PORTRAIT -> Triple(String.format(Locale.US, "f/%.1f", state.portraitFStop), state.portraitLighting.shortLabel, FrameColors.Mint)
                state.captureMode == CaptureMode.ULTRA_HDR -> Triple("10b", "UHDR", FrameColors.Amber)
                state.rawEnabled -> Triple("DNG", "SINGLE", FrameColors.Mint)
                state.settings.exposureBracketHdrEnabled -> Triple("3×EV", "HDR", FrameColors.Amber)
                state.settings.multiFrameSuperResZoomEnabled && state.currentZoomRatio >= 2.5f -> Triple("4×", "MF-SR", FrameColors.Mint)
                state.settings.singleShotMode -> Triple("1×", "PHOTO", FrameColors.Mint)
                else -> Triple("×${state.settings.burstFrameCount}", "BURST", FrameColors.Amber)
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .width(52.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (canToggleSingleBurst) FrameColors.SurfaceHigh else Color.Transparent)
                    .border(
                        if (canToggleSingleBurst) 0.8.dp else 0.dp,
                        if (canToggleSingleBurst) badgeColor.copy(alpha = 0.55f) else Color.Transparent,
                        RoundedCornerShape(10.dp)
                    )
                    .clickable(enabled = canToggleSingleBurst && !state.isCapturing, onClick = onToggleSingleBurst)
                    .padding(vertical = 6.dp)
            ) {
                Text(
                    badgeTop,
                    color = badgeColor,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    badgeBot,
                    color = FrameColors.Muted,
                    fontSize = 7.5.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        color = if (selected) FrameColors.Bg else FrameColors.Cream,
        fontSize = 10.sp,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) FrameColors.Amber else FrameColors.SurfaceHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp)
    )
}
