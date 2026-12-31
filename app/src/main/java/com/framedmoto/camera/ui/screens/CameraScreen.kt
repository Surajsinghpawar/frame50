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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.CenterFocusStrong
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
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.framedmoto.camera.data.ResolvedLens
import com.framedmoto.camera.data.ScanResult
import com.framedmoto.camera.data.TimerMode
import com.framedmoto.camera.data.VideoFps
import com.framedmoto.camera.data.VideoResolution
import com.framedmoto.camera.data.WhiteBalancePreset
import com.framedmoto.camera.editor.FilmPresets
import com.framedmoto.camera.editor.FilmShaderRenderer
import com.framedmoto.camera.ui.CameraUiState
import com.framedmoto.camera.ui.components.LiveHistogramCard
import com.framedmoto.camera.ui.components.ManualControlDial
import com.framedmoto.camera.ui.components.PoseMannequinRenderer.drawPose
import com.framedmoto.camera.ui.components.PosePickerSheet
import com.framedmoto.camera.ui.components.ZoomScrollWheel
import com.framedmoto.camera.ui.theme.FrameColors
import com.framedmoto.camera.vision.CompositionScanner
import com.framedmoto.camera.vision.PoseGuide
import com.framedmoto.camera.vision.PoseLibrary
import com.framedmoto.camera.vision.UniversalObjectDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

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
    onLockAutoSuggestion: () -> Unit = {},
    onToggleSmartGuide: () -> Unit = {},
    onSmartGuideAction: (ScanResult) -> Unit = {},
    onUndoCamera: () -> Unit = {},
    onRedoCamera: () -> Unit = {},
    onToggleAeAfLock: () -> Unit = {},
    onToggleHistogram: () -> Unit = {},
    onToggleFocusPeaking: () -> Unit = {},
    onSelectCaptureMode: (CaptureMode) -> Unit = {},
    onSetVideoResolution: (VideoResolution) -> Unit = {},
    onSetVideoFps: (VideoFps) -> Unit = {},
    onToggleVideoHlg10: () -> Unit = {},
    onTogglePauseVideo: () -> Unit = {},
    onCaptureVideoSnapshot: () -> Unit = {},
    onTapFocus: (Float, Float) -> Unit,
    onPinchZoom: (Float) -> Unit,
    onScanClick: () -> Unit,
    onFocusAiSubject: () -> Unit = {},
    onClearScan: () -> Unit,
    onApplyLensSuggestion: () -> Unit,
    onToggleDrawFrame: () -> Unit,
    onManualFrameDrawn: (NormalizedBox) -> Unit,
    onSelectPose: (PoseGuide?) -> Unit,
    onPickCustomPose: () -> Unit = {},
    onClearAllPose: () -> Unit = {},
    onPoseOpacityChange: (Float) -> Unit,
    onTogglePoseMirror: () -> Unit = {},
    onTogglePoseEdgeOutline: () -> Unit = {},
    onAdjustScanFrame: (NormalizedBox, Boolean) -> Unit = { _, _ -> },
    onToggleFramePreviewInset: () -> Unit = {},
    onCycleLiveLook: () -> Unit = {},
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
    val latestZoom by rememberUpdatedState(state.currentZoomRatio)
    val latestIsFront by rememberUpdatedState(state.activeLens?.kind?.isFront == true)
    val latestScanBox by rememberUpdatedState(state.trackingState?.activeBox ?: state.scanResult?.targetBox)
    val latestHasScan by rememberUpdatedState(state.scanResult != null)
    val latestAdjustFrame by rememberUpdatedState(onAdjustScanFrame)
    val haptics = LocalHapticFeedback.current
    val hapticTick: () -> Unit = {
        if (state.settings.hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    var showProDrawer by remember { mutableStateOf(false) }
    var showPoseSheet by remember { mutableStateOf(false) }
    var textureViewInstance by remember { mutableStateOf<TextureView?>(null) }
    var frameInsetPreview by remember { mutableStateOf<ImageBitmap?>(null) }
    var focusIndicator by remember { mutableStateOf<Offset?>(null) }
    var dragStart by remember { mutableStateOf<Offset?>(null) }
    var dragCurrent by remember { mutableStateOf<Offset?>(null) }
    var frameDragMode by remember { mutableStateOf<String?>(null) } // "tl","tr","bl","br","move"
    var frameDragOriginBox by remember { mutableStateOf<NormalizedBox?>(null) }
    var frameDragAccumX by remember { mutableStateOf(0f) }
    var frameDragAccumY by remember { mutableStateOf(0f) }

    // Live "What Frame50 Sees" crop preview inset when an active frame is locked
    LaunchedEffect(state.scanResult != null, state.showFramePreviewInset, state.screen) {
        if (state.scanResult == null || !state.showFramePreviewInset) {
            frameInsetPreview = null
            return@LaunchedEffect
        }
        while (true) {
            val tv = textureViewInstance
            val box = latestScanBox
            if (tv != null && tv.isAvailable && box != null && !state.isCapturing) {
                val raw = runCatching { tv.getBitmap(160, 213) }.getOrNull()
                if (raw != null) {
                    val crop = withContext(Dispatchers.Default) {
                        val l = (box.left * raw.width).toInt().coerceIn(0, (raw.width - 8).coerceAtLeast(0))
                        val t = (box.top * raw.height).toInt().coerceIn(0, (raw.height - 8).coerceAtLeast(0))
                        val cw = (box.width * raw.width).toInt().coerceIn(8, (raw.width - l).coerceAtLeast(1))
                        val ch = (box.height * raw.height).toInt().coerceIn(8, (raw.height - t).coerceAtLeast(1))
                        val sub = android.graphics.Bitmap.createBitmap(raw, l, t, cw, ch)
                        if (sub !== raw) raw.recycle()
                        sub.asImageBitmap()
                    }
                    frameInsetPreview = crop
                }
            }
            delay(360L)
        }
    }

    // Auto-clear tap-to-focus ring after 2.8s so AI crosshair & coach card resume cleanly
    LaunchedEffect(focusIndicator) {
        if (focusIndicator != null) {
            delay(2800L)
            focusIndicator = null
        }
    }

    // Light one-shot haptic vibration when Smart Frame Guide transitions to READY (green)
    LaunchedEffect(state.guideReadyPulseId) {
        if (state.guideReadyPulseId > 0 && state.settings.hapticsEnabled) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    val activeLens = state.activeLens
    val isAligned = state.trackingState?.isAligned == true || state.poseMatch?.isMatched == true
    val shutterGlowColor = when {
        isAligned -> FrameColors.Mint
        state.scanResult != null -> FrameColors.Amber
        else -> FrameColors.Cream
    }

    // Apply live zero-copy GPU film look preview on TextureView (originals stay clean & untouched!)
    val activeLiveLook = remember(state.liveLookId, state.customLooks) {
        (FilmPresets.all + state.customLooks).firstOrNull { it.id == state.liveLookId }
    }
    LaunchedEffect(textureViewInstance, activeLiveLook) {
        textureViewInstance?.let { tv ->
            FilmShaderRenderer.applyToTextureView(tv, activeLiveLook?.recipe)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FrameColors.Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        CameraTopBar(
            state = state,
            onCycleFlash = onCycleFlash,
            onCycleAspect = onCycleAspect,
            onToggleQualityMode = onToggleQualityMode,
            onToggleRaw = onToggleRaw,
            onCycleTimer = onCycleTimer,
            onCycleGrid = onCycleGrid,
            onOpenSettings = onOpenSettings
        )

        // Viewfinder Container (TextureView stays fixed fillMaxSize so aspect toggle never freezes Camera2)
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
                            detectTapGestures(
                                onTap = { pos ->
                                    if (size.width > 0 && size.height > 0) {
                                        focusIndicator = Offset(pos.x / size.width, pos.y / size.height)
                                        onTapFocus(pos.x / size.width, pos.y / size.height)
                                    }
                                },
                                onDoubleTap = {
                                    val cur = latestZoom
                                    val target = when {
                                        latestIsFront -> if (cur < 1.5f) 2.0f else 1.0f
                                        cur < 0.8f -> 1.0f
                                        cur < 1.7f -> 2.0f
                                        else -> 1.0f
                                    }
                                    onSetZoomRatio(target)
                                }
                            )
                        }
                    }
                    .pointerInput(state.drawFrameMode) {
                        if (!state.drawFrameMode) {
                            detectDragGestures(
                                onDragStart = { start ->
                                    val box = latestScanBox
                                    if (!latestHasScan || box == null || size.width <= 0 || size.height <= 0) {
                                        frameDragMode = null
                                        return@detectDragGestures
                                    }
                                    val nx = start.x / size.width
                                    val ny = start.y / size.height
                                    val tolX = (34.dp.toPx() / size.width).coerceIn(0.05f, 0.14f)
                                    val tolY = (34.dp.toPx() / size.height).coerceIn(0.04f, 0.12f)
                                    val mode = when {
                                        hypot(nx - box.left, ny - box.top) <= max(tolX, tolY) -> "tl"
                                        hypot(nx - box.right, ny - box.top) <= max(tolX, tolY) -> "tr"
                                        hypot(nx - box.left, ny - box.bottom) <= max(tolX, tolY) -> "bl"
                                        hypot(nx - box.right, ny - box.bottom) <= max(tolX, tolY) -> "br"
                                        nx in box.left..box.right && ny in box.top..box.bottom -> "move"
                                        else -> null
                                    }
                                    frameDragMode = mode
                                    frameDragOriginBox = box
                                    frameDragAccumX = 0f
                                    frameDragAccumY = 0f
                                },
                                onDrag = { change, dragAmount ->
                                    val mode = frameDragMode ?: return@detectDragGestures
                                    val origin = frameDragOriginBox ?: return@detectDragGestures
                                    if (size.width <= 0 || size.height <= 0) return@detectDragGestures
                                    change.consume()
                                    frameDragAccumX += dragAmount.x / size.width
                                    frameDragAccumY += dragAmount.y / size.height
                                    val dx = frameDragAccumX
                                    val dy = frameDragAccumY
                                    val next = when (mode) {
                                        "tl" -> NormalizedBox(
                                            (origin.left + dx).coerceIn(0.02f, origin.right - 0.12f),
                                            (origin.top + dy).coerceIn(0.02f, origin.bottom - 0.12f),
                                            origin.right,
                                            origin.bottom
                                        )
                                        "tr" -> NormalizedBox(
                                            origin.left,
                                            (origin.top + dy).coerceIn(0.02f, origin.bottom - 0.12f),
                                            (origin.right + dx).coerceIn(origin.left + 0.12f, 0.98f),
                                            origin.bottom
                                        )
                                        "bl" -> NormalizedBox(
                                            (origin.left + dx).coerceIn(0.02f, origin.right - 0.12f),
                                            origin.top,
                                            origin.right,
                                            (origin.bottom + dy).coerceIn(origin.top + 0.12f, 0.98f)
                                        )
                                        "br" -> NormalizedBox(
                                            origin.left,
                                            origin.top,
                                            (origin.right + dx).coerceIn(origin.left + 0.12f, 0.98f),
                                            (origin.bottom + dy).coerceIn(origin.top + 0.12f, 0.98f)
                                        )
                                        else -> {
                                            val w = origin.width
                                            val h = origin.height
                                            val nl = (origin.left + dx).coerceIn(0.02f, (0.98f - w).coerceAtLeast(0.02f))
                                            val nt = (origin.top + dy).coerceIn(0.02f, (0.98f - h).coerceAtLeast(0.02f))
                                            NormalizedBox(nl, nt, nl + w, nt + h)
                                        }
                                    }.clamped()
                                    latestAdjustFrame(next, false)
                                },
                                onDragEnd = {
                                    if (frameDragMode != null) {
                                        latestScanBox?.let { latestAdjustFrame(it, true) }
                                    }
                                    frameDragMode = null
                                    frameDragOriginBox = null
                                },
                                onDragCancel = {
                                    frameDragMode = null
                                    frameDragOriginBox = null
                                }
                            )
                        }
                    }
                    .pointerInput(state.drawFrameMode) {
                        if (!state.drawFrameMode) {
                            awaitEachGesture {
                                do {
                                    val event = awaitPointerEvent()
                                    if (event.changes.count { it.pressed } >= 2) {
                                        val zoomDelta = event.calculateZoom()
                                        if (zoomDelta.isFinite() && abs(zoomDelta - 1f) > 0.004f) {
                                            onPinchZoom(zoomDelta)
                                            event.changes.forEach { it.consume() }
                                        }
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        }
                    }
            ) {
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).apply {
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                    textureViewInstance = this@apply
                                    onTextureAttached(this@apply)
                                }
                                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                                    textureViewInstance = this@apply
                                    onTextureSizeChanged(this@apply)
                                }
                                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                    if (textureViewInstance === this@apply) textureViewInstance = null
                                    onTextureDestroyed(st)
                                    return true
                                }
                                override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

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

                // Custom "Copy a pose" reference image overlay (with opacity & mirror flip)
                state.activePoseImage?.let { poseImg ->
                    Image(
                        bitmap = poseImg.asImageBitmap(),
                        contentDescription = "Custom pose reference",
                        contentScale = ContentScale.Fit,
                        alpha = state.poseOpacity,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(scaleX = if (state.poseMirrored) -1f else 1f)
                    )
                }

                ViewfinderOverlayCanvas(
                    state = state,
                    isAligned = isAligned,
                    focusIndicator = focusIndicator,
                    dragStart = dragStart,
                    dragCurrent = dragCurrent
                )

                // Live "What Frame50 Sees" cropped target inset (Polaroid card) when frame is locked
                if (state.scanResult != null && state.showFramePreviewInset) {
                    frameInsetPreview?.let { cropImg ->
                        val insetW = if (showProDrawer) 48.dp else 62.dp
                        val insetH = if (showProDrawer) 56.dp else 74.dp
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 46.dp, end = 10.dp)
                                .graphicsLayer(rotationZ = 2.5f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xFFFAF8F3))
                                .border(1.dp, Color.Black.copy(alpha = 0.25f), RoundedCornerShape(6.dp))
                                .clickable(onClick = onToggleFramePreviewInset)
                                .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 5.dp)
                        ) {
                            Image(
                                bitmap = cropImg,
                                contentDescription = "Target frame preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(width = insetW, height = insetH).clip(RoundedCornerShape(3.dp))
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "PREVIEW",
                                color = Color(0xFF2B2A26),
                                fontSize = if (showProDrawer) 5.5.sp else 6.5.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.6.sp
                            )
                        }
                    }
                }

                // Active Pose quick-control badge (opacity / flip / 1-tap lens jump / live Pose Match % / clear)
                if ((state.activePose != null || state.activePoseImage != null) && state.scanResult == null) {
                    val poseMatched = state.poseMatch?.isMatched == true
                    val recLens = state.activePose?.bestLens
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 46.dp, end = 10.dp)
                            .clip(CircleShape)
                            .background(FrameColors.OverlayDark.copy(alpha = 0.88f))
                            .border(
                                1.dp,
                                if (poseMatched) FrameColors.Mint else FrameColors.Amber.copy(alpha = 0.65f),
                                CircleShape
                            )
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Text(
                            state.poseMatch?.let { "${it.scorePercent}%" }
                                ?: (state.activePose?.title ?: "Ref Pose"),
                            color = if (poseMatched) FrameColors.Mint else FrameColors.Amber,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            modifier = Modifier.clickable { showPoseSheet = true }
                        )
                        if (recLens != null && state.activeLens?.kind != recLens) {
                            Text(
                                "${recLens.focalEqMm}mm",
                                color = FrameColors.Bg,
                                fontSize = 8.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(FrameColors.Amber)
                                    .clickable { onSelectLens(recLens) }
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                        Text(
                            if (state.poseMirrored) "FLIPPED" else "FLIP",
                            color = FrameColors.Cream,
                            fontSize = 8.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.clickable(onClick = onTogglePoseMirror)
                        )
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Clear pose",
                            tint = FrameColors.Muted,
                            modifier = Modifier.size(13.dp).clickable(onClick = onClearAllPose)
                        )
                    }
                }

                ViewfinderTelemetryOverlay(
                    state = state,
                    activeLens = activeLens,
                    liveLookName = activeLiveLook?.name ?: "Natural",
                    onCycleLiveLook = onCycleLiveLook,
                    onSelectCaptureMode = onSelectCaptureMode
                )

                ViewfinderRightRail(
                    state = state,
                    showPoseDrawer = showPoseSheet,
                    onToggleSmartGuide = onToggleSmartGuide,
                    onToggleDrawFrame = onToggleDrawFrame,
                    onTogglePoseDrawer = {
                        showPoseSheet = true
                        showProDrawer = false
                    },
                    onToggleMacro = onToggleMacro,
                    onToggleAeAfLock = onToggleAeAfLock,
                    onUndoCamera = onUndoCamera,
                    onRedoCamera = onRedoCamera
                )

                if (state.timerCountdownSec > 0) {
                    TimerCountdownOverlay(state.timerCountdownSec)
                }

                if ((focusIndicator != null || state.evSteps != 0) && state.scanResult == null && state.timerCountdownSec == 0) {
                    QuickEvSliderBar(
                        activeLens = activeLens,
                        evSteps = state.evSteps,
                        onSetEvSteps = onSetEvSteps
                    )
                }

                val effCurLens = CompositionScanner.effectiveLensKind(
                    state.activeLens?.kind ?: LensKind.WIDE,
                    state.currentZoomRatio
                )

                // Auto-hide coach card while dragging a frame corner so the bottom-right handle is always reachable
                if (frameDragMode == null) {
                    ScanCoachOverlay(
                        state = state,
                        effCurLens = effCurLens,
                        isAligned = isAligned,
                        onClearScan = onClearScan,
                        onFocusAiSubject = onFocusAiSubject,
                        onApplyLensSuggestion = onApplyLensSuggestion
                    )
                }

                val evBarVisible = (focusIndicator != null || state.evSteps != 0) &&
                    state.scanResult == null &&
                    state.timerCountdownSec == 0
                val showAutoCard = state.scanResult == null &&
                    state.autoSuggestion != null &&
                    !state.autoSuggestion.shortHint.isNullOrBlank() &&
                    state.settings.autoOfflineSceneSuggestEnabled &&
                    state.timerCountdownSec == 0 &&
                    !state.drawFrameMode

                AutoSuggestOverlay(
                    visible = showAutoCard,
                    suggestion = state.autoSuggestion,
                    effCurLens = effCurLens,
                    currentZoomRatio = state.currentZoomRatio,
                    isPortraitMode = state.captureMode == CaptureMode.PORTRAIT,
                    bottomOffsetDp = if (evBarVisible) 62 else 10,
                    onSmartGuideAction = { sug -> onSmartGuideAction(sug) },
                    onLockAutoSuggestion = onLockAutoSuggestion
                )

                BurstOverlayPills(
                    state = state,
                    onOpenRecentBurst = onOpenRecentBurst,
                    onDismissRecentBurst = onDismissRecentBurst
                )

                val msg = state.cameraError ?: state.statusBanner
                if (msg != null && state.scanResult == null) {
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

        AnimatedVisibility(visible = showProDrawer) {
            ProDrawer(
                state = state,
                activeLens = activeLens,
                onToggleHistogram = onToggleHistogram,
                onToggleFocusPeaking = onToggleFocusPeaking,
                onToggleAeAfLock = onToggleAeAfLock,
                onSetIso = onSetIso,
                onSetShutter = onSetShutter,
                onSetWhiteBalance = onSetWhiteBalance,
                onSetEvSteps = onSetEvSteps,
                onSetManualFocus = onSetManualFocus
            )
        }

        AnimatedVisibility(visible = state.captureMode == CaptureMode.PORTRAIT) {
            PortraitDrawer(
                state = state,
                onSelectPortraitFocal = { focal ->
                    hapticTick()
                    onSelectPortraitFocal(focal)
                },
                onSetPortraitFStop = { stop ->
                    if (abs(stop - state.portraitFStop) >= 0.05f) hapticTick()
                    onSetPortraitFStop(stop)
                },
                onSelectPortraitLighting = { style ->
                    hapticTick()
                    onSelectPortraitLighting(style)
                }
            )
        }

        AnimatedVisibility(visible = state.captureMode == CaptureMode.VIDEO && !state.isRecordingVideo) {
            VideoDrawer(
                state = state,
                onSetVideoResolution = onSetVideoResolution,
                onSetVideoFps = onSetVideoFps,
                onToggleVideoHlg10 = onToggleVideoHlg10
            )
        }

        ZoomAndScanRow(
            state = state,
            activeLens = activeLens,
            onSetZoomRatio = onSetZoomRatio,
            onScanClick = onScanClick
        )

        CaptureModeBar(
            captureMode = state.captureMode,
            isCapturing = state.isCapturing,
            onSelectCaptureMode = { mode ->
                hapticTick()
                onSelectCaptureMode(mode)
            }
        )

        ShutterDeck(
            state = state,
            activeLens = activeLens,
            showProDrawer = showProDrawer,
            shutterGlowColor = shutterGlowColor,
            onOpenLibrary = onOpenLibrary,
            onToggleProDrawer = {
                hapticTick()
                showProDrawer = !showProDrawer
                if (showProDrawer) showPoseSheet = false
            },
            onCapture = {
                if (state.settings.hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onCapture()
            },
            onFlipCamera = onFlipCamera,
            onTogglePauseVideo = onTogglePauseVideo,
            onCaptureVideoSnapshot = onCaptureVideoSnapshot,
            onToggleSingleBurst = onToggleSingleBurst
        )
    }

    if (showPoseSheet) {
        PosePickerSheet(
            activePose = state.activePose,
            hasCustomPoseImage = state.activePoseImage != null,
            poseOpacity = state.poseOpacity,
            poseMirrored = state.poseMirrored,
            poseEdgeOutline = state.poseEdgeOutline,
            onSelectPose = onSelectPose,
            onCopyCustomPoseClick = {
                showPoseSheet = false
                onPickCustomPose()
            },
            onClearAllPose = onClearAllPose,
            onOpacityChange = onPoseOpacityChange,
            onToggleMirror = onTogglePoseMirror,
            onToggleEdgeOutline = onTogglePoseEdgeOutline,
            onDismiss = { showPoseSheet = false }
        )
    }
    }
}

@Composable
private fun CameraTopBar(
    state: CameraUiState,
    onCycleFlash: () -> Unit,
    onCycleAspect: () -> Unit,
    onToggleQualityMode: () -> Unit,
    onToggleRaw: () -> Unit,
    onCycleTimer: () -> Unit,
    onCycleGrid: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(FrameColors.Surface)
            .border(1.dp, FrameColors.Border, RoundedCornerShape(12.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .padding(horizontal = 6.dp),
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
    }
}

@Composable
private fun ViewfinderOverlayCanvas(
    state: CameraUiState,
    isAligned: Boolean,
    focusIndicator: Offset?,
    dragStart: Offset?,
    dragCurrent: Offset?
) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val fullW = size.width
        val fullH = size.height
        val targetAspect = state.aspectRatio.portraitAspect.coerceIn(0.5f, 1.5f)
        val containerAspect = if (fullH > 0f) fullW / fullH else 0.75f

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

        val matte = Color.Black.copy(alpha = 0.80f)
        if (cropT > 1f) {
            drawRect(matte, Offset(0f, 0f), Size(fullW, cropT))
            drawRect(matte, Offset(0f, cropB), Size(fullW, fullH - cropB))
        }
        if (cropL > 1f) {
            drawRect(matte, Offset(0f, cropT), Size(cropL, cropH))
            drawRect(matte, Offset(cropR, cropT), Size(fullW - cropR, cropH))
        }
        drawRect(
            color = FrameColors.Amber.copy(alpha = 0.55f),
            topLeft = Offset(cropL, cropT),
            size = Size(cropW, cropH),
            style = Stroke(width = 2f)
        )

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

        val cx = cropL + cropW * 0.5f
        val cy = cropT + cropH * 0.5f
        val levelColor = if (state.isLevel) FrameColors.Mint.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.45f)
        rotate(degrees = state.rollDeg.coerceIn(-25f, 25f), pivot = Offset(cx, cy)) {
            val half = cropW * 0.11f
            drawLine(levelColor, Offset(cx - half, cy), Offset(cx - 14f, cy), 2.5f, StrokeCap.Round)
            drawLine(levelColor, Offset(cx + 14f, cy), Offset(cx + half, cy), 2.5f, StrokeCap.Round)
        }
        drawCircle(levelColor, radius = 3.5f, center = Offset(cx, cy))

        state.activePose?.let { pose ->
            drawPose(
                pose = pose,
                left = cropL,
                top = cropT,
                width = cropW,
                height = cropH,
                opacity = state.poseOpacity,
                mirrored = state.poseMirrored,
                forLightCard = false,
                dashed = true
            )
        }

        if (dragStart != null && dragCurrent != null) {
            val l = min(dragStart.x, dragCurrent.x)
            val t = min(dragStart.y, dragCurrent.y)
            val r = max(dragStart.x, dragCurrent.x)
            val b = max(dragStart.y, dragCurrent.y)
            drawRect(FrameColors.Amber.copy(alpha = 0.14f), Offset(l, t), Size(r - l, b - t))
            drawRect(FrameColors.Amber, Offset(l, t), Size(r - l, b - t), style = Stroke(width = 3f))
        }

        val activeScan = state.scanResult ?: state.autoSuggestion
        val isGuideReady = activeScan?.isGuideReady == true
        val guideFrameColor = if (isGuideReady) FrameColors.Mint else FrameColors.Cream.copy(alpha = 0.90f)
        val readinessColor = readinessColorFor(activeScan?.readiness)
        val lockedBox = state.trackingState?.activeBox ?: state.scanResult?.targetBox
        val autoBox = if (lockedBox == null &&
            state.settings.autoOfflineSceneSuggestEnabled &&
            !state.drawFrameMode &&
            state.autoSuggestion?.showTargetFrame == true
        ) {
            state.autoSuggestion.targetBox
        } else null
        val box = lockedBox ?: autoBox
        if (box != null) {
            val isLocked = lockedBox != null
            val rawL = box.left * fullW
            val rawT = box.top * fullH
            val rawR = box.right * fullW
            val rawB = box.bottom * fullH
            // Clamp drawn composition brackets cleanly inside the visible aspect crop matte
            val l = if (isLocked) rawL else rawL.coerceIn(cropL + 4f, cropR - 44f)
            val t = if (isLocked) rawT else rawT.coerceIn(cropT + 4f, cropB - 44f)
            val r = if (isLocked) rawR else rawR.coerceIn(l + 40f, cropR - 4f)
            val b = if (isLocked) rawB else rawB.coerceIn(t + 40f, cropB - 4f)
            val corner = min(r - l, b - t) * (if (isLocked) 0.18f else 0.15f)
            // White target frame while adjusting, Green (Mint) when READY
            val c = when {
                isLocked && isAligned -> FrameColors.Mint
                isLocked -> readinessColor
                else -> guideFrameColor
            }

            // Dashed "How to Frame" ghost target / zoom-crop preview box when repositioning or zooming helps
            val ideal = activeScan?.idealBox
            val showIdealGuide = !isLocked && ideal != null &&
                !state.drawFrameMode &&
                UniversalObjectDetector.iou(box, ideal) < 0.78f
            if (showIdealGuide) {
                val il = (ideal.left * fullW).coerceIn(cropL + 4f, cropR - 44f)
                val itTop = (ideal.top * fullH).coerceIn(cropT + 4f, cropB - 44f)
                val ir = (ideal.right * fullW).coerceIn(il + 40f, cropR - 4f)
                val ib = (ideal.bottom * fullH).coerceIn(itTop + 40f, cropB - 4f)
                val dashColor = FrameColors.Mint.copy(alpha = 0.74f)
                // Dashed "How to Frame" ghost target box when repositioning helps
                drawRect(
                    color = dashColor,
                    topLeft = Offset(il, itTop),
                    size = Size(ir - il, ib - itTop),
                    style = Stroke(
                        width = 2.4f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 9f))
                    )
                )
            }

            drawRect(c.copy(alpha = if (isLocked) 0.08f else 0.04f), Offset(l, t), Size(r - l, b - t))
            val sw = if (isLocked && isAligned) 7f else if (isLocked) 5.5f else 3.8f
            drawLine(c, Offset(l, t), Offset(l + corner, t), sw, StrokeCap.Round)
            drawLine(c, Offset(l, t), Offset(l, t + corner), sw, StrokeCap.Round)
            drawLine(c, Offset(r, t), Offset(r - corner, t), sw, StrokeCap.Round)
            drawLine(c, Offset(r, t), Offset(r, t + corner), sw, StrokeCap.Round)
            drawLine(c, Offset(l, b), Offset(l + corner, b), sw, StrokeCap.Round)
            drawLine(c, Offset(l, b), Offset(l, b - corner), sw, StrokeCap.Round)
            drawLine(c, Offset(r, b), Offset(r - corner, b), sw, StrokeCap.Round)
            drawLine(c, Offset(r, b), Offset(r, b - corner), sw, StrokeCap.Round)
            drawCircle(c, radius = if (isLocked) 5f else 3.5f, center = Offset((l + r) / 2f, (t + b) / 2f))
            // Subtle resize grip knobs on active locked/custom frame corners
            if (isLocked) {
                listOf(Offset(l, t), Offset(r, t), Offset(l, b), Offset(r, b)).forEach { pt ->
                    drawCircle(FrameColors.Bg.copy(alpha = 0.72f), radius = 10f, center = pt)
                    drawCircle(c, radius = 6.5f, center = pt)
                }
            }
        }

        if (activeScan != null && !state.drawFrameMode && focusIndicator == null) {
            val showFocus = state.scanResult != null ||
                (state.settings.autoOfflineSceneSuggestEnabled && activeScan.showTargetFrame)
            if (showFocus) {
                val fx = (activeScan.focusX * fullW).coerceIn(cropL + 16f, cropR - 16f)
                val fy = (activeScan.focusY * fullH).coerceIn(cropT + 16f, cropB - 16f)
                val focused = activeScan.isSubjectInFocus
                val fc = if ((state.scanResult != null && isAligned) || isGuideReady) FrameColors.Mint else FrameColors.Cream.copy(alpha = 0.92f)
                val ringR = if (focused) 14f else 22f
                val tickLen = if (focused) 7f else 10f
                val fStroke = if (focused) 2.2f else 3.2f
                drawCircle(fc.copy(alpha = if (focused) 0.85f else 0.96f), ringR, Offset(fx, fy), style = Stroke(width = fStroke))
                drawCircle(fc, 2.6f, Offset(fx, fy))
                drawLine(fc, Offset(fx - ringR - tickLen, fy), Offset(fx - ringR + 2f, fy), fStroke, StrokeCap.Round)
                drawLine(fc, Offset(fx + ringR - 2f, fy), Offset(fx + ringR + tickLen, fy), fStroke, StrokeCap.Round)
                drawLine(fc, Offset(fx, fy - ringR - tickLen), Offset(fx, fy - ringR + 2f), fStroke, StrokeCap.Round)
                drawLine(fc, Offset(fx, fy + ringR - 2f), Offset(fx, fy + ringR + tickLen), fStroke, StrokeCap.Round)

                // Consistent camera-pan arrow from viewfinder center -> subject center
                // (always matches the text pill hint direction: → Move right pans camera RIGHT toward subject)
                val targetCx = ((box?.centerX ?: activeScan.focusX) * fullW).coerceIn(cropL + 16f, cropR - 16f)
                val targetCy = ((box?.centerY ?: activeScan.focusY) * fullH).coerceIn(cropT + 16f, cropB - 16f)
                val dx = targetCx - cx
                val dy = targetCy - cy
                val dist = hypot(dx, dy)
                val minOffset = min(cropW, cropH) * 0.09f
                if (dist > minOffset && !isAligned && !isGuideReady) {
                    val ux = dx / dist
                    val uy = dy / dist
                    val startX = cx + ux * 18f
                    val startY = cy + uy * 18f
                    val endX = targetCx - ux * 20f
                    val endY = targetCy - uy * 20f
                    val arrowLen = hypot(endX - startX, endY - startY)
                    if (arrowLen > 14f) {
                        val guideColor = fc.copy(alpha = 0.88f)
                        drawLine(
                            color = guideColor,
                            start = Offset(startX, startY),
                            end = Offset(endX, endY),
                            strokeWidth = 3.2f,
                            cap = StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                        )
                        val head = 13f
                        val wing = 7f
                        drawLine(
                            guideColor,
                            Offset(endX, endY),
                            Offset(endX - ux * head + uy * wing, endY - uy * head - ux * wing),
                            3.2f,
                            StrokeCap.Round
                        )
                        drawLine(
                            guideColor,
                            Offset(endX, endY),
                            Offset(endX - ux * head - uy * wing, endY - uy * head + ux * wing),
                            3.2f,
                            StrokeCap.Round
                        )
                    }
                }
            }
        }

        focusIndicator?.let { f ->
            drawCircle(FrameColors.Amber.copy(alpha = 0.85f), 36f, Offset(f.x * fullW, f.y * fullH), style = Stroke(width = 2.5f))
        }
    }
}

private fun readinessColorFor(readiness: FrameReadiness?): Color = when (readiness) {
    FrameReadiness.OPTIMAL -> FrameColors.Mint
    FrameReadiness.POOR -> FrameColors.Danger
    else -> FrameColors.Amber
}

@Composable
private fun BoxScope.ViewfinderTelemetryOverlay(
    state: CameraUiState,
    activeLens: ResolvedLens?,
    liveLookName: String = "Natural",
    onCycleLiveLook: () -> Unit = {},
    onSelectCaptureMode: (CaptureMode) -> Unit
) {
    Column(
        modifier = Modifier
            .align(Alignment.TopStart)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(FrameColors.OverlayDark.copy(alpha = 0.88f))
                        .border(1.dp, FrameColors.Border, CircleShape)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(FrameColors.Amber)
                    )
                    val physTag = state.activePhysicalCameraId?.let { " · P$it" } ?: ""
                    Text(
                        "$zStr · ${eqMm}mm · $ap · ${if (state.rawEnabled && lens.supportsRaw) "DNG" else lens.kind.mpLabel}$physTag",
                        color = FrameColors.Cream,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            val lookActive = state.liveLookId != "natural"
            Text(
                if (lookActive) liveLookName.uppercase() else "LOOK",
                color = if (lookActive) FrameColors.Bg else FrameColors.Cream,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (lookActive) FrameColors.Amber else FrameColors.OverlayDark.copy(alpha = 0.88f))
                    .border(1.dp, if (lookActive) FrameColors.Amber else FrameColors.Border, CircleShape)
                    .clickable(onClick = onCycleLiveLook)
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            )
        }
        state.lensRoutingNotice?.let { notice ->
            Text(
                notice,
                color = FrameColors.Bg,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(FrameColors.Amber.copy(alpha = 0.92f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
        if (state.showHistogram) {
            state.histogramData?.let { hd ->
                LiveHistogramCard(data = hd)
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
        activeLens?.let { lens ->
            if (Edge50UltraProfile.isBeyondOpticalZoom(state.currentZoomRatio, lens.kind.isFront)) {
                Row(
                    modifier = Modifier
                        .background(FrameColors.OverlayDark.copy(alpha = 0.88f), RoundedCornerShape(8.dp))
                        .border(0.8.dp, FrameColors.Amber.copy(alpha = 0.72f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = FrameColors.Amber, modifier = Modifier.size(11.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Digital zoom · May lose detail", color = FrameColors.Amber, fontSize = 8.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                }
            }
        }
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
}

@Composable
private fun BoxScope.ViewfinderRightRail(
    state: CameraUiState,
    showPoseDrawer: Boolean,
    onToggleSmartGuide: () -> Unit,
    onToggleDrawFrame: () -> Unit,
    onTogglePoseDrawer: () -> Unit,
    onToggleMacro: () -> Unit,
    onToggleAeAfLock: () -> Unit,
    onUndoCamera: () -> Unit,
    onRedoCamera: () -> Unit
) {
    Column(
        modifier = Modifier
            .align(Alignment.CenterEnd)
            .padding(end = 8.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(FrameColors.OverlayDark.copy(alpha = 0.86f))
            .border(1.dp, FrameColors.Border, RoundedCornerShape(24.dp))
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        IconButton(
            onClick = onToggleSmartGuide,
            modifier = Modifier
                .size(38.dp)
                .background(if (state.settings.autoOfflineSceneSuggestEnabled) FrameColors.Mint.copy(alpha = 0.22f) else Color.Transparent, CircleShape)
        ) {
            Icon(
                Icons.Rounded.CenterFocusStrong,
                contentDescription = "Toggle Smart Frame Guide",
                tint = if (state.settings.autoOfflineSceneSuggestEnabled) FrameColors.Mint else FrameColors.Muted,
                modifier = Modifier.size(19.dp)
            )
        }
        IconButton(
            onClick = onToggleDrawFrame,
            modifier = Modifier
                .size(38.dp)
                .background(if (state.drawFrameMode) FrameColors.Amber else Color.Transparent, CircleShape)
        ) {
            Icon(
                Icons.Rounded.CropFree,
                contentDescription = "Draw custom frame",
                tint = if (state.drawFrameMode) FrameColors.Bg else FrameColors.Cream,
                modifier = Modifier.size(19.dp)
            )
        }
        IconButton(
            onClick = onTogglePoseDrawer,
            modifier = Modifier
                .size(38.dp)
                .background(if (state.activePose != null || state.activePoseImage != null || showPoseDrawer) FrameColors.Amber else Color.Transparent, CircleShape)
        ) {
            Icon(
                Icons.Rounded.AccessibilityNew,
                contentDescription = "Pose guides",
                tint = if (state.activePose != null || state.activePoseImage != null || showPoseDrawer) FrameColors.Bg else FrameColors.Cream,
                modifier = Modifier.size(19.dp)
            )
        }
        IconButton(
            onClick = onToggleMacro,
            modifier = Modifier
                .size(38.dp)
                .background(if (state.manualFocusNormalized != null) FrameColors.Mint else Color.Transparent, CircleShape)
        ) {
            Icon(
                Icons.Rounded.LocalFlorist,
                contentDescription = "Macro / Telemacro focus lock",
                tint = if (state.manualFocusNormalized != null) FrameColors.Bg else FrameColors.Cream,
                modifier = Modifier.size(19.dp)
            )
        }
        IconButton(
            onClick = onToggleAeAfLock,
            modifier = Modifier
                .size(38.dp)
                .background(if (state.aeAfLocked) FrameColors.Amber else Color.Transparent, CircleShape)
        ) {
            Icon(
                if (state.aeAfLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                contentDescription = "AE/AWB Lock",
                tint = if (state.aeAfLocked) FrameColors.Bg else FrameColors.Cream,
                modifier = Modifier.size(17.dp)
            )
        }
        if (state.canUndoCamera) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(FrameColors.Amber.copy(alpha = 0.16f))
                    .border(1.dp, FrameColors.Amber.copy(alpha = 0.65f), CircleShape)
                    .clickable(onClick = onUndoCamera),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo camera change", tint = FrameColors.Amber, modifier = Modifier.size(18.dp))
            }
        }
        if (state.canRedoCamera) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(FrameColors.Mint.copy(alpha = 0.16f))
                    .border(1.dp, FrameColors.Mint.copy(alpha = 0.65f), CircleShape)
                    .clickable(onClick = onRedoCamera),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "Redo camera change", tint = FrameColors.Mint, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun BoxScope.TimerCountdownOverlay(seconds: Int) {
    Box(
        modifier = Modifier
            .align(Alignment.Center)
            .size(96.dp)
            .background(FrameColors.OverlayDark, CircleShape)
            .border(2.dp, FrameColors.Amber, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            "$seconds",
            color = FrameColors.Amber,
            fontSize = 48.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun BoxScope.QuickEvSliderBar(
    activeLens: ResolvedLens?,
    evSteps: Int,
    onSetEvSteps: (Int) -> Unit
) {
    val evMin = activeLens?.evMin ?: -6
    val evMax = activeLens?.evMax ?: 6
    val evStep = activeLens?.evStep ?: (1f / 3f)
    val evVal = evSteps * evStep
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
            color = if (evSteps != 0) FrameColors.Amber else FrameColors.Cream,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.width(52.dp)
        )
        Slider(
            value = evSteps.toFloat(),
            onValueChange = { onSetEvSteps(it.toInt()) },
            valueRange = evMin.toFloat()..evMax.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = FrameColors.Amber,
                activeTrackColor = FrameColors.Amber,
                inactiveTrackColor = FrameColors.SurfaceHigh
            ),
            modifier = Modifier.width(150.dp).height(26.dp)
        )
        if (evSteps != 0) {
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

private data class LensSwitchHint(
    val needsSwitch: Boolean,
    val shortLabel: String,
    val longLabel: String
)

private fun resolveLensSwitchHint(
    scan: ScanResult,
    effCurLens: LensKind,
    currentZoomRatio: Float,
    isPortraitMode: Boolean
): LensSwitchHint {
    val isPortraitRear = isPortraitMode && !effCurLens.isFront
    val captureMode = if (isPortraitMode) CaptureMode.PORTRAIT else CaptureMode.PHOTO
    val needsSwitch = UniversalObjectDetector.needsLensOrZoomSwitch(
        currentLens = effCurLens,
        currentZoomRatio = currentZoomRatio,
        recommendedLens = scan.recommendedLens,
        recommendedZoomRatio = scan.recommendedZoomRatio
    )
    val hintLabel = scan.zoomHintLabel ?: UniversalObjectDetector.formatZoomHint(
        scan.recommendedZoomRatio, captureMode, scan.recommendedLens.isFront
    )
    val isZoomOut = scan.recommendedZoomRatio < currentZoomRatio * 0.88f
    val verb = if (isZoomOut) "ZOOM OUT" else if (scan.recommendedZoomRatio > currentZoomRatio * 1.12f) "ZOOM" else "SWITCH"
    val shortLabel = "→ $hintLabel"
    val longLabel = "$verb → $hintLabel"
    return LensSwitchHint(needsSwitch = needsSwitch, shortLabel = shortLabel, longLabel = longLabel)
}

@Composable
private fun BoxScope.ScanCoachOverlay(
    state: CameraUiState,
    effCurLens: LensKind,
    isAligned: Boolean,
    onClearScan: () -> Unit,
    onFocusAiSubject: () -> Unit,
    onApplyLensSuggestion: () -> Unit
) {
    AnimatedVisibility(
        visible = state.scanResult != null,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .padding(10.dp)
    ) {
        state.scanResult?.let { scan ->
            val lensHint = resolveLensSwitchHint(
                scan = scan,
                effCurLens = effCurLens,
                currentZoomRatio = state.currentZoomRatio,
                isPortraitMode = state.captureMode == CaptureMode.PORTRAIT
            )
            val scanColor = if (isAligned) FrameColors.Mint else readinessColorFor(scan.readiness)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(FrameColors.OverlayDark.copy(alpha = 0.88f), RoundedCornerShape(14.dp))
                    .border(1.dp, scanColor.copy(alpha = 0.82f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 11.dp, vertical = 7.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        state.trackingState?.nudgeText
                            ?: "${scan.subjectLabel.uppercase()} · ${scan.framingAction ?: scan.compositionRule}",
                        color = scanColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 0.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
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
                        Text(scan.source.label, color = FrameColors.Muted, fontSize = 8.5.sp, fontFamily = FontFamily.Monospace)
                        Spacer(Modifier.width(5.dp))
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Clear scan",
                            tint = FrameColors.Muted,
                            modifier = Modifier.size(16.dp).clickable(onClick = onClearScan)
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
                    if (lensHint.needsSwitch) {
                        Text(
                            lensHint.longLabel,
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
                    Spacer(Modifier.weight(1f))
                    Text(
                        "Drag corners",
                        color = FrameColors.Muted,
                        fontSize = 8.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }
}

@Composable
private fun BoxScope.AutoSuggestOverlay(
    visible: Boolean,
    suggestion: ScanResult?,
    effCurLens: LensKind,
    currentZoomRatio: Float,
    isPortraitMode: Boolean,
    bottomOffsetDp: Int = 10,
    onSmartGuideAction: (ScanResult) -> Unit,
    onLockAutoSuggestion: () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(start = 14.dp, end = 14.dp, bottom = bottomOffsetDp.dp)
    ) {
        suggestion?.let { sug ->
            val hintText = sug.shortHint ?: return@let
            val ready = sug.isGuideReady
            val accent = if (ready) FrameColors.Mint else FrameColors.Cream
            val arrow = when {
                abs(sug.guideArrowX) > abs(sug.guideArrowY) && sug.guideArrowX > 0.12f -> "→ "
                abs(sug.guideArrowX) > abs(sug.guideArrowY) && sug.guideArrowX < -0.12f -> "← "
                sug.guideArrowY > 0.12f -> "↓ "
                sug.guideArrowY < -0.12f -> "↑ "
                else -> ""
            }
            val actionLabel = sug.guideActionLabel ?: if (
                sug.smartScenario.isNullOrBlank() &&
                UniversalObjectDetector.needsLensOrZoomSwitch(effCurLens, currentZoomRatio, sug.recommendedLens, sug.recommendedZoomRatio)
            ) {
                resolveLensSwitchHint(sug, effCurLens, currentZoomRatio, isPortraitMode).shortLabel
            } else null

            val subjectPrefix = sug.subjectLabel.takeIf {
                it.isNotBlank() && !hintText.contains(it, ignoreCase = true) && sug.showTargetFrame
            }?.let { "$it · " } ?: ""

            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(FrameColors.OverlayDark.copy(alpha = 0.90f))
                    .border(1.1.dp, accent.copy(alpha = if (ready) 0.95f else 0.72f), CircleShape)
                    .clickable(onClick = onLockAutoSuggestion)
                    .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
                Text(
                    "$arrow$subjectPrefix$hintText",
                    color = accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (actionLabel != null) {
                    Text(
                        actionLabel,
                        color = FrameColors.Bg,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (ready) FrameColors.Mint else FrameColors.Amber)
                            .clickable { onSmartGuideAction(sug) }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                } else {
                    Text(
                        "LOCK",
                        color = if (ready) FrameColors.Bg else FrameColors.Mint,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (ready) FrameColors.Mint else FrameColors.Mint.copy(alpha = 0.16f))
                            .border(0.8.dp, FrameColors.Mint.copy(alpha = 0.65f), CircleShape)
                            .clickable(onClick = onLockAutoSuggestion)
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun BoxScope.BurstOverlayPills(
    state: CameraUiState,
    onOpenRecentBurst: () -> Unit,
    onDismissRecentBurst: () -> Unit
) {
    if (state.isRecordingVideo) {
        val mins = state.videoElapsedSec / 60
        val secs = state.videoElapsedSec % 60
        val prefix = if (state.isVideoPaused) "❚❚ PAUSED" else "● REC"
        val timeText = String.format(Locale.US, "%s %02d:%02d", prefix, mins, secs)
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 48.dp)
                .background(
                    if (state.isVideoPaused) FrameColors.OverlayDark.copy(alpha = 0.92f)
                    else FrameColors.Danger.copy(alpha = 0.92f),
                    RoundedCornerShape(16.dp)
                )
                .border(
                    width = if (state.isVideoPaused) 1.dp else 0.dp,
                    color = if (state.isVideoPaused) FrameColors.Amber else Color.Transparent,
                    shape = RoundedCornerShape(16.dp)
                )
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                timeText,
                color = if (state.isVideoPaused) FrameColors.Amber else Color.White,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
            Text(state.videoSpecLabel, color = Color.White.copy(alpha = 0.85f), fontSize = 9.sp, fontFamily = FontFamily.Monospace)
        }
    }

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
            LinearProgressIndicator(
                progress = { frac },
                color = FrameColors.Amber,
                trackColor = FrameColors.SurfaceHigh,
                modifier = Modifier.width(136.dp).height(4.dp).clip(RoundedCornerShape(2.dp))
            )
        }
    }

    AnimatedVisibility(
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
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = FrameColors.Bg, modifier = Modifier.size(13.dp))
                Text(pill, color = FrameColors.Bg, fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "Dismiss",
                    tint = FrameColors.Bg.copy(alpha = 0.72f),
                    modifier = Modifier.size(14.dp).clickable(onClick = onDismissRecentBurst)
                )
            }
        }
    }
}

@Composable
private fun PoseDrawer(
    activePose: PoseGuide?,
    poseOpacity: Float,
    onSelectPose: (PoseGuide?) -> Unit,
    onPoseOpacityChange: (Float) -> Unit
) {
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
            Text("POSE GUIDES", color = FrameColors.Amber, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Text("OFF", color = FrameColors.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { onSelectPose(null) })
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(PoseLibrary.poses) { pose ->
                val active = activePose?.id == pose.id
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) FrameColors.Amber else FrameColors.SurfaceHigh)
                        .clickable { onSelectPose(if (active) null else pose) }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text(pose.title, color = if (active) FrameColors.Bg else FrameColors.Cream, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "${pose.category} · ${pose.bestLens.focalEqMm}mm",
                        color = if (active) FrameColors.Bg.copy(alpha = 0.8f) else FrameColors.Muted,
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
        if (activePose != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Opacity", color = FrameColors.Muted, fontSize = 10.sp)
                Slider(
                    value = poseOpacity,
                    onValueChange = onPoseOpacityChange,
                    valueRange = 0.2f..0.9f,
                    colors = SliderDefaults.colors(thumbColor = FrameColors.Amber, activeTrackColor = FrameColors.Amber),
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun ProDrawer(
    state: CameraUiState,
    activeLens: ResolvedLens?,
    onToggleHistogram: () -> Unit,
    onToggleFocusPeaking: () -> Unit,
    onToggleAeAfLock: () -> Unit,
    onSetIso: (Int?) -> Unit,
    onSetShutter: (Long?) -> Unit,
    onSetWhiteBalance: (WhiteBalancePreset) -> Unit,
    onSetEvSteps: (Int) -> Unit,
    onSetManualFocus: (Float?) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(FrameColors.Surface)
            .border(1.dp, FrameColors.Border, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("HUD", color = FrameColors.Amber, fontSize = 9.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(34.dp))
            Chip("HIST", state.showHistogram) { onToggleHistogram() }
            Text(
                "PEAK",
                color = if (state.showFocusPeaking) FrameColors.Mint else FrameColors.Muted,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (state.showFocusPeaking) FrameColors.Mint.copy(alpha = 0.16f) else FrameColors.SurfaceHigh)
                    .border(1.dp, if (state.showFocusPeaking) FrameColors.Mint else FrameColors.Border, CircleShape)
                    .clickable(onClick = onToggleFocusPeaking)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            )
            Chip(if (state.aeAfLocked) "LOCKED" else "LOCK", state.aeAfLocked) { onToggleAeAfLock() }
        }
        ManualControlDial(
            activeLens = activeLens,
            isoManual = state.isoManual,
            shutterNsManual = state.shutterNsManual,
            evSteps = state.evSteps,
            liveIso = state.liveIso,
            liveShutterNs = state.liveShutterNs,
            hapticsEnabled = state.settings.hapticsEnabled,
            onSetIso = onSetIso,
            onSetShutter = onSetShutter,
            onSetEvSteps = onSetEvSteps
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("WB", color = FrameColors.Amber, fontSize = 9.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(34.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                items(WhiteBalancePreset.entries) { wb ->
                    Chip(wb.label, state.wbPreset == wb) { onSetWhiteBalance(wb) }
                }
            }
        }
        if ((activeLens?.minFocusDistance ?: 0f) > 0f) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    Edge50UltraProfile.formatFocusDistance(state.manualFocusNormalized, activeLens?.minFocusDistance ?: 0f),
                    color = if (state.manualFocusNormalized == null) FrameColors.Amber else FrameColors.Mint,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.width(60.dp).clickable { onSetManualFocus(null) }
                )
                Slider(
                    value = state.manualFocusNormalized ?: 0f,
                    onValueChange = { onSetManualFocus(it) },
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = FrameColors.Mint,
                        activeTrackColor = FrameColors.Mint,
                        inactiveTrackColor = FrameColors.SurfaceHigh
                    ),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun PortraitDrawer(
    state: CameraUiState,
    onSelectPortraitFocal: (PortraitFocalLength) -> Unit,
    onSetPortraitFStop: (Float) -> Unit,
    onSelectPortraitLighting: (PortraitLighting) -> Unit
) {
    val stops = com.framedmoto.camera.editor.PortraitBlurEngine.F_STOPS
    val activeStopIdx = com.framedmoto.camera.editor.PortraitBlurEngine.fStopToStopIndex(state.portraitFStop)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(FrameColors.Surface)
            .border(1.dp, FrameColors.Border, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            items(PortraitFocalLength.entries) { focal ->
                val selected = abs(state.currentZoomRatio - focal.zoomRatio) < 0.22f &&
                    state.activeLens?.kind?.isFront != true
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
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
        }
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("APERTURE BOKEH", color = FrameColors.Muted, fontSize = 9.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
                Text(String.format(Locale.US, "f/%.1f", state.portraitFStop), color = FrameColors.Amber, fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            }
            Slider(
                value = activeStopIdx.toFloat(),
                onValueChange = { idx ->
                    val clamped = idx.toInt().coerceIn(0, stops.lastIndex)
                    onSetPortraitFStop(stops[clamped])
                },
                valueRange = 0f..stops.lastIndex.toFloat(),
                steps = stops.size - 2,
                colors = SliderDefaults.colors(
                    thumbColor = FrameColors.Amber,
                    activeTrackColor = FrameColors.Amber,
                    inactiveTrackColor = FrameColors.SurfaceHigh,
                    activeTickColor = Color.Transparent,
                    inactiveTickColor = Color.Transparent
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf("f/1.4", "f/2.8", "f/5.6", "f/11", "f/16").forEach { tick ->
                    Text(tick, color = FrameColors.Muted, fontSize = 8.5.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(PortraitLighting.entries) { style ->
                val active = state.portraitLighting == style
                Text(
                    style.label,
                    color = if (active) FrameColors.Amber else FrameColors.Muted,
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (active) FrameColors.Amber.copy(alpha = 0.16f) else FrameColors.SurfaceHigh)
                        .border(1.dp, if (active) FrameColors.Amber else FrameColors.Border, CircleShape)
                        .clickable { onSelectPortraitLighting(style) }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun ZoomAndScanRow(
    state: CameraUiState,
    activeLens: ResolvedLens?,
    onSetZoomRatio: (Float) -> Unit,
    onScanClick: () -> Unit
) {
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

        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(FrameColors.SurfaceHigh)
                .border(1.dp, if (state.scanResult != null) FrameColors.Mint else FrameColors.Border, CircleShape)
                .clickable(enabled = !state.isScanning, onClick = onScanClick)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (state.isScanning) {
                CircularProgressIndicator(color = FrameColors.Amber, strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
            } else {
                Icon(
                    Icons.Rounded.AutoAwesome,
                    contentDescription = "AI Scan",
                    tint = if (state.scanResult != null) FrameColors.Mint else FrameColors.Amber,
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(
                if (state.isScanning) "..." else "AI SCAN",
                color = FrameColors.Cream,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 0.4.sp
            )
        }
    }
}

@Composable
private fun CaptureModeBar(
    captureMode: CaptureMode,
    isCapturing: Boolean,
    onSelectCaptureMode: (CaptureMode) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        CaptureMode.entries.forEach { mode ->
            val selected = captureMode == mode
            val activeColor = when (mode) {
                CaptureMode.NIGHT -> FrameColors.Mint
                CaptureMode.VIDEO -> FrameColors.Danger
                else -> FrameColors.Amber
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clickable(enabled = !isCapturing) { onSelectCaptureMode(mode) }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                Text(
                    mode.label,
                    color = if (selected) activeColor else FrameColors.Muted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 0.5.sp
                )
                Spacer(Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .width(if (selected) 24.dp else 0.dp)
                        .height(2.dp)
                        .background(if (selected) activeColor else Color.Transparent, RoundedCornerShape(1.dp))
                )
            }
        }
    }
}

@Composable
private fun VideoDrawer(
    state: CameraUiState,
    onSetVideoResolution: (VideoResolution) -> Unit,
    onSetVideoFps: (VideoFps) -> Unit,
    onToggleVideoHlg10: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(FrameColors.Surface)
                .border(1.dp, FrameColors.Border, CircleShape)
                .padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            VideoResolution.entries.forEach { res ->
                val sel = state.videoResolution == res
                Text(
                    res.label,
                    color = if (sel) FrameColors.Bg else FrameColors.Muted,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (sel) FrameColors.Amber else Color.Transparent)
                        .clickable { onSetVideoResolution(res) }
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
        }
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(FrameColors.Surface)
                .border(1.dp, FrameColors.Border, CircleShape)
                .padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            VideoFps.entries.forEach { fps ->
                val disabled60 = fps == VideoFps.FPS_60 && !state.supports60Fps
                val sel = state.videoFps == fps && !disabled60
                Text(
                    if (disabled60) "60×" else fps.label,
                    color = when {
                        sel -> FrameColors.Bg
                        disabled60 -> FrameColors.Muted.copy(alpha = 0.45f)
                        else -> FrameColors.Muted
                    },
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (sel) FrameColors.Amber else Color.Transparent)
                        .clickable { onSetVideoFps(fps) }
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
        }
        val hlgSelected = state.videoHlg10Enabled && state.supportsHlg10
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(FrameColors.Surface)
                .border(1.dp, FrameColors.Border, CircleShape)
                .padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                "HLG10",
                color = when {
                    hlgSelected -> FrameColors.Bg
                    !state.supportsHlg10 -> FrameColors.Muted.copy(alpha = 0.45f)
                    else -> FrameColors.Muted
                },
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (hlgSelected) FrameColors.Amber else Color.Transparent)
                    .clickable { if (!hlgSelected) onToggleVideoHlg10() }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
            Text(
                "SDR",
                color = if (!hlgSelected) FrameColors.Bg else FrameColors.Muted,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (!hlgSelected) FrameColors.Amber else Color.Transparent)
                    .clickable { if (hlgSelected) onToggleVideoHlg10() }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun ShutterDeck(
    state: CameraUiState,
    activeLens: ResolvedLens?,
    showProDrawer: Boolean,
    shutterGlowColor: Color,
    onOpenLibrary: () -> Unit,
    onToggleProDrawer: () -> Unit,
    onCapture: () -> Unit,
    onFlipCamera: () -> Unit,
    onTogglePauseVideo: () -> Unit,
    onCaptureVideoSnapshot: () -> Unit,
    onToggleSingleBurst: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val latest = state.libraryRecords.firstOrNull()
        val thumbBmp by produceState<ImageBitmap?>(initialValue = null, key1 = latest?.thumbPath) {
            value = withContext(Dispatchers.IO) {
                latest?.let { runCatching { BitmapFactory.decodeFile(it.thumbPath)?.asImageBitmap() }.getOrNull() }
            }
        }
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(FrameColors.SurfaceHigh)
                .border(1.dp, if (state.backgroundSaveCount > 0) FrameColors.Amber else FrameColors.Border, RoundedCornerShape(10.dp))
                .clickable(onClick = onOpenLibrary),
            contentAlignment = Alignment.Center
        ) {
            val bmpLocal = thumbBmp
            if (bmpLocal != null) {
                Image(bitmap = bmpLocal, contentDescription = "Library", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(Icons.Rounded.PhotoLibrary, contentDescription = "Library", tint = FrameColors.Cream)
            }
            if (state.backgroundSaveCount > 0) {
                Box(
                    modifier = Modifier.fillMaxSize().background(FrameColors.OverlayDark.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = FrameColors.Amber, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                }
            }
        }

        if (state.isRecordingVideo) {
            IconButton(
                onClick = onTogglePauseVideo,
                modifier = Modifier
                    .size(44.dp)
                    .background(if (state.isVideoPaused) FrameColors.Amber else FrameColors.SurfaceHigh, CircleShape)
            ) {
                Icon(
                    if (state.isVideoPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                    contentDescription = if (state.isVideoPaused) "Resume video" else "Pause video",
                    tint = if (state.isVideoPaused) FrameColors.Bg else FrameColors.Cream
                )
            }
        } else {
            IconButton(
                onClick = onToggleProDrawer,
                modifier = Modifier.size(44.dp).background(if (showProDrawer) FrameColors.Amber else FrameColors.SurfaceHigh, CircleShape)
            ) {
                Icon(
                    Icons.Rounded.Tune,
                    contentDescription = "Manual Pro controls",
                    tint = if (showProDrawer) FrameColors.Bg else FrameColors.Cream
                )
            }
        }

        val isVideoMode = state.captureMode == CaptureMode.VIDEO
        val ringColor = if (isVideoMode) FrameColors.Danger else shutterGlowColor
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .border(3.5.dp, ringColor, CircleShape)
                .clickable(enabled = !state.isCapturing || state.isRecordingVideo, onClick = onCapture)
                .padding(if (state.isRecordingVideo) 18.dp else 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        when {
                            state.isRecordingVideo || isVideoMode -> FrameColors.Danger
                            state.isCapturing -> FrameColors.Amber
                            else -> shutterGlowColor
                        },
                        if (state.isRecordingVideo) RoundedCornerShape(8.dp) else CircleShape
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

        if (state.isRecordingVideo) {
            IconButton(
                onClick = onCaptureVideoSnapshot,
                modifier = Modifier
                    .size(46.dp)
                    .background(FrameColors.Mint, CircleShape)
            ) {
                Icon(
                    Icons.Rounded.PhotoCamera,
                    contentDescription = "Video snapshot",
                    tint = FrameColors.Bg
                )
            }
        } else {
            IconButton(
                onClick = onFlipCamera,
                modifier = Modifier
                    .size(44.dp)
                    .background(if (activeLens?.kind?.isFront == true) FrameColors.Amber else FrameColors.SurfaceHigh, CircleShape)
            ) {
                Icon(
                    Icons.Rounded.FlipCameraAndroid,
                    contentDescription = "Flip front/rear camera",
                    tint = if (activeLens?.kind?.isFront == true) FrameColors.Bg else FrameColors.Cream
                )
            }
        }

        val canToggleSingleBurst = state.captureMode == CaptureMode.PHOTO &&
            !state.rawEnabled &&
            !state.settings.exposureBracketHdrEnabled &&
            !(state.settings.multiFrameSuperResZoomEnabled && state.currentZoomRatio >= 2.5f)
        val (badgeTop, badgeBot, badgeColor) = when {
            state.captureMode == CaptureMode.VIDEO -> {
                val parts = state.videoSpecLabel.split(" ")
                Triple(parts.getOrElse(0) { "4K30" }, parts.getOrElse(1) { "SDR" }, FrameColors.Danger)
            }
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
            Text(badgeTop, color = badgeColor, fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            Text(badgeBot, color = FrameColors.Muted, fontSize = 7.5.sp, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        color = if (selected) FrameColors.Bg else FrameColors.Cream,
        fontSize = 10.5.sp,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) FrameColors.Amber else FrameColors.SurfaceHigh)
            .border(0.8.dp, if (selected) FrameColors.Amber else FrameColors.Border, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp)
    )
}
