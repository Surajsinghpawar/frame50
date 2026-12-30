package com.framedmoto.camera.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.framedmoto.camera.camera.Camera2Controller
import com.framedmoto.camera.camera.LevelSensorManager
import com.framedmoto.camera.data.AppSettings
import com.framedmoto.camera.data.AspectRatioMode
import com.framedmoto.camera.data.CameraCapabilityInfo
import com.framedmoto.camera.data.CapturedPhotoRecord
import com.framedmoto.camera.data.EditRecipe
import com.framedmoto.camera.data.FlashMode
import com.framedmoto.camera.data.GridMode
import com.framedmoto.camera.data.LensKind
import com.framedmoto.camera.data.NormalizedBox
import com.framedmoto.camera.data.PhotoRepository
import com.framedmoto.camera.data.ResolvedLens
import com.framedmoto.camera.data.ScanResult
import com.framedmoto.camera.data.ScanSource
import com.framedmoto.camera.data.SettingsStore
import com.framedmoto.camera.data.TrackingState
import com.framedmoto.camera.data.WhiteBalancePreset
import com.framedmoto.camera.editor.FilmPresets
import com.framedmoto.camera.vision.CompositionScanner
import com.framedmoto.camera.vision.PoseGuide
import com.framedmoto.camera.vision.PoseLibrary
import com.framedmoto.camera.vision.SubjectTracker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference

enum class AppScreen {
    CAMERA,
    BURST_PICKER,
    DEVELOP,
    LIBRARY,
    INSPECTOR,
    SETTINGS
}

data class CameraUiState(
    val screen: AppScreen = AppScreen.CAMERA,
    val settings: AppSettings = AppSettings(),
    val activeLens: ResolvedLens? = null,
    val currentZoomRatio: Float = 1.0f,
    val availableLenses: List<ResolvedLens> = emptyList(),
    val capabilityReport: List<CameraCapabilityInfo> = emptyList(),
    val aspectRatio: AspectRatioMode = AspectRatioMode.R4_5,
    val gridMode: GridMode = GridMode.THIRDS,
    val flashMode: FlashMode = FlashMode.OFF,
    val timerMode: com.framedmoto.camera.data.TimerMode = com.framedmoto.camera.data.TimerMode.OFF,
    val timerCountdownSec: Int = 0,
    val captureMode: com.framedmoto.camera.data.CaptureMode = com.framedmoto.camera.data.CaptureMode.PHOTO,
    val qualityMode: com.framedmoto.camera.data.CaptureQualityMode = com.framedmoto.camera.data.CaptureQualityMode.QUALITY,
    val portraitFocalLength: com.framedmoto.camera.data.PortraitFocalLength = com.framedmoto.camera.data.PortraitFocalLength.MM72,
    val portraitFStop: Float = 2.0f,
    val portraitLighting: com.framedmoto.camera.data.PortraitLighting = com.framedmoto.camera.data.PortraitLighting.NATURAL,
    val autoSuggestion: ScanResult? = null,
    val shakeWarning: String? = null,
    val lowLightWarning: String? = null,
    val showZoomWheel: Boolean = true,
    val aeAfLocked: Boolean = false,
    val showHistogram: Boolean = false,
    val showFocusPeaking: Boolean = false,
    val histogramData: com.framedmoto.camera.ui.components.HistogramData? = null,
    val peakingBitmap: Bitmap? = null,
    val liveIso: Int = 100,
    val liveShutterNs: Long = 1_000_000_000L / 125L,
    val wbPreset: WhiteBalancePreset = WhiteBalancePreset.AUTO,
    val isoManual: Int? = null,
    val shutterNsManual: Long? = null,
    val evSteps: Int = 0,
    val rawEnabled: Boolean = false,
    val manualFocusNormalized: Float? = null,
    val isScanning: Boolean = false,
    val scanResult: ScanResult? = null,
    val trackingState: TrackingState? = null,
    val drawFrameMode: Boolean = false,
    val activePose: PoseGuide? = null,
    val activePoseImage: Bitmap? = null,
    val poseOpacity: Float = 0.55f,
    val poseMirrored: Boolean = false,
    val poseEdgeOutline: Boolean = false,
    val showFramePreviewInset: Boolean = true,
    val rollDeg: Float = 0f,
    val pitchDeg: Float = 0f,
    val isLevel: Boolean = true,
    val guideReadyPulseId: Int = 0,
    val isCapturing: Boolean = false,
    val isRecordingVideo: Boolean = false,
    val isVideoPaused: Boolean = false,
    val videoElapsedSec: Int = 0,
    val videoSpecLabel: String = "4K30 HLG10",
    val videoResolution: com.framedmoto.camera.data.VideoResolution = com.framedmoto.camera.data.VideoResolution.UHD_4K,
    val videoFps: com.framedmoto.camera.data.VideoFps = com.framedmoto.camera.data.VideoFps.FPS_30,
    val videoHlg10Enabled: Boolean = true,
    val supportsHlg10: Boolean = true,
    val supports60Fps: Boolean = false,
    val burstProgress: com.framedmoto.camera.data.BurstProgress? = null,
    val backgroundSaveCount: Int = 0,
    val recentBurstRecord: CapturedPhotoRecord? = null,
    val recentBurstPill: String? = null,
    val activeRecord: CapturedPhotoRecord? = null,
    val libraryRecords: List<CapturedPhotoRecord> = emptyList(),
    val canUndoRecord: Boolean = false,
    val canRedoRecord: Boolean = false,
    val recordHistoryLabel: String = "",
    val canUndoCamera: Boolean = false,
    val canRedoCamera: Boolean = false,
    val copiedRecipe: EditRecipe? = null,
    val customLooks: List<com.framedmoto.camera.data.FilmLook> = emptyList(),
    val liveLookId: String = "natural",
    val poseMatch: com.framedmoto.camera.vision.PoseMatchResult? = null,
    val statusBanner: String? = null,
    val cameraError: String? = null
)

class CameraViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsStore = SettingsStore(application)
    private val customLookStore = com.framedmoto.camera.data.CustomLookStore(application)
    val photoRepository = PhotoRepository(application)
    val cameraController = Camera2Controller(application)
    private val tracker = SubjectTracker()
    private val initialSettings = settingsStore.load()

    private val _state = MutableStateFlow(
        CameraUiState(
            settings = initialSettings,
            aspectRatio = initialSettings.defaultAspect,
            rawEnabled = initialSettings.captureRawWhenSupported,
            qualityMode = initialSettings.qualityMode,
            availableLenses = cameraController.resolvedLenses,
            capabilityReport = cameraController.capabilityReport,
            activeLens = cameraController.lensForKind(LensKind.WIDE),
            customLooks = customLookStore.loadAll()
        )
    )
    val state: StateFlow<CameraUiState> = _state.asStateFlow()

    private var textureViewRef: WeakReference<TextureView>? = null
    private var trackingJob: Job? = null
    private var bannerJob: Job? = null
    private var timerJob: Job? = null
    private var proTelemetryJob: Job? = null
    private var autoSuggestJob: Job? = null
    private var recentBurstPillJob: Job? = null
    private var videoTimerJob: Job? = null
    private var autoSuggestTick: Int = 0
    private var lastAiAutoFocusMs: Long = 0L
    private var lastManualTapMs: Long = 0L
    private var tappedSubjectPoint: Pair<Float, Float>? = null
    private var lastCenterX: Float? = null
    private var lastCenterY: Float? = null
    private var zoomRelockJob: Job? = null
    private val hintSmoother = com.framedmoto.camera.vision.SmartFrameGuideEngine.HintSmoother()
    private val frameStabilizer = com.framedmoto.camera.vision.SmartFrameGuideEngine.FrameSuggestionStabilizer()

    private fun currentVisibleCrop(aspect: AspectRatioMode): NormalizedBox {
        val tv = textureViewRef?.get()
        val viewAspect = if (tv != null && tv.width > 0 && tv.height > 0) {
            tv.width.toFloat() / tv.height.toFloat()
        } else {
            0.75f
        }
        return com.framedmoto.camera.vision.SmartFrameGuideEngine.computeVisibleCrop(
            targetAspectPortrait = aspect.portraitAspect,
            viewAspect = viewAspect
        )
    }

    private fun handleZoomSideEffects(prevZoom: Float, nextZoom: Float) {
        if (prevZoom <= 0f) return
        val relDelta = kotlin.math.abs(nextZoom - prevZoom) / prevZoom.coerceAtLeast(0.5f)
        frameStabilizer.onZoomChanged(prevZoom, nextZoom, System.currentTimeMillis())
        if (relDelta >= 0.25f) {
            tappedSubjectPoint = null
        }
        // Re-lock SubjectTracker after zoom settles so scale change doesn't trigger SUBJECT LOST
        if (relDelta >= 0.08f && _state.value.scanResult != null) {
            zoomRelockJob?.cancel()
            zoomRelockJob = viewModelScope.launch {
                delay(350L)
                val box = _state.value.trackingState?.activeBox ?: _state.value.scanResult?.targetBox ?: return@launch
                if (_state.value.scanResult != null && _state.value.screen == AppScreen.CAMERA) {
                    lockTrackerOnCurrentFrame(box)
                }
            }
        }
    }

    private data class CameraSnapshot(
        val lensKind: LensKind,
        val zoomRatio: Float,
        val evSteps: Int,
        val aspectRatio: AspectRatioMode,
        val captureMode: com.framedmoto.camera.data.CaptureMode
    )

    private val cameraUndoStack = ArrayDeque<CameraSnapshot>()
    private val cameraRedoStack = ArrayDeque<CameraSnapshot>()
    private val recordUndoStack = ArrayDeque<CapturedPhotoRecord>()
    private val recordRedoStack = ArrayDeque<CapturedPhotoRecord>()

    private val levelSensor = LevelSensorManager(application) { roll, pitch, level ->
        _state.update { it.copy(rollDeg = roll, pitchDeg = pitch, isLevel = level) }
    }

    init {
        cameraController.qualityMode = initialSettings.qualityMode
        cameraController.onLensChanged = { lens ->
            _state.update {
                it.copy(
                    activeLens = lens,
                    currentZoomRatio = cameraController.digitalZoomRatio,
                    videoSpecLabel = cameraController.updateVideoSpecLabel(),
                    supportsHlg10 = cameraController.supportsHlg10,
                    supports60Fps = cameraController.supports60Fps,
                    cameraError = null
                )
            }
            textureViewRef?.get()?.let { tv ->
                tv.post { cameraController.applyCenterCropTransform(tv) }
            }
        }
        cameraController.onZoomChanged = { zoom ->
            _state.update { it.copy(currentZoomRatio = zoom) }
        }
        cameraController.onError = { msg ->
            _state.update { it.copy(cameraError = msg) }
        }
        cameraController.onModeFallback = { fallbackMode, reason ->
            _state.update { it.copy(captureMode = fallbackMode) }
            showBanner(reason)
        }
        cleanStaleTempDirs()
        refreshLibrary()
    }

    private fun cleanStaleTempDirs() {
        viewModelScope.launch(Dispatchers.IO) {
            val cache = getApplication<Application>().cacheDir
            val cutoff = System.currentTimeMillis() - 30L * 60L * 1000L
            listOf("burst_tmp", "night_tmp", "bracket_tmp", "seq_tmp").forEach { name ->
                val dir = java.io.File(cache, name)
                dir.listFiles()?.forEach { child ->
                    if (child.lastModified() < cutoff) {
                        runCatching { child.deleteRecursively() }
                    }
                }
            }
        }
    }

    fun startSensors(hasCameraPermission: Boolean = true) {
        levelSensor.start()
        if (hasCameraPermission && _state.value.screen == AppScreen.CAMERA) {
            reopenCameraIfNeeded()
        }
    }

    fun stopSensors() {
        levelSensor.stop()
        stopTrackingLoop()
        stopProTelemetry()
        stopAutoSuggestLoop()
        timerJob?.cancel()
        timerJob = null
        videoTimerJob?.cancel()
        videoTimerJob = null
        cameraController.closeCamera()
        _state.update {
            it.copy(
                isCapturing = false,
                isRecordingVideo = false,
                isVideoPaused = false,
                videoElapsedSec = 0,
                burstProgress = null,
                timerCountdownSec = 0
            )
        }
    }

    fun attachTextureView(tv: TextureView) {
        textureViewRef = WeakReference(tv)
        val st = tv.surfaceTexture ?: return
        val lens = _state.value.activeLens ?: cameraController.lensForKind(LensKind.WIDE) ?: return
        cameraController.rawEnabled = _state.value.rawEnabled
        cameraController.qualityMode = _state.value.qualityMode
        cameraController.openLens(lens, st, tv.width.coerceAtLeast(1080), tv.height.coerceAtLeast(1440))
        tv.post { cameraController.applyCenterCropTransform(tv) }
        startProTelemetryIfNeeded()
        startAutoSuggestLoop()
    }

    fun onTextureDestroyed(surfaceTexture: SurfaceTexture) {
        if (cameraController.isUsingSurfaceTexture(surfaceTexture)) {
            stopProTelemetry()
            stopAutoSuggestLoop()
            cameraController.closeCamera()
            textureViewRef?.clear()
            textureViewRef = null
        }
    }

    fun reopenCameraIfNeeded() {
        val tv = textureViewRef?.get() ?: return
        if (!tv.isAvailable) return
        val st = tv.surfaceTexture ?: return
        if (cameraController.isCameraActiveOn(st)) return
        val lens = _state.value.activeLens ?: cameraController.lensForKind(LensKind.WIDE) ?: return
        cameraController.rawEnabled = _state.value.rawEnabled
        cameraController.qualityMode = _state.value.qualityMode
        cameraController.openLens(lens, st, tv.width.coerceAtLeast(1080), tv.height.coerceAtLeast(1440))
        tv.post { cameraController.applyCenterCropTransform(tv) }
        if (_state.value.scanResult != null) {
            startTrackingLoop()
        }
        startProTelemetryIfNeeded()
        startAutoSuggestLoop()
    }

    fun onPreviewSizeChanged(tv: TextureView) {
        cameraController.applyCenterCropTransform(tv)
    }

    fun navigateTo(screen: AppScreen) {
        val previous = _state.value.screen
        _state.update { it.copy(screen = screen) }
        if (screen == AppScreen.LIBRARY) {
            refreshLibrary()
        }
        if (screen != AppScreen.CAMERA) {
            stopTrackingLoop()
            stopProTelemetry()
            stopAutoSuggestLoop()
            if (previous == AppScreen.CAMERA) {
                cameraController.closeCamera()
            }
        } else if (previous != AppScreen.CAMERA) {
            reopenCameraIfNeeded()
        }
    }

    fun selectLens(kind: LensKind) {
        val target = cameraController.lensForKind(kind) ?: return
        // Clamp manual ISO & shutter to the selected physical sub-camera's true HAL limits
        val clampedIso = cameraController.isoManual?.coerceIn(target.isoMin, target.isoMax)
        val clampedShutter = cameraController.shutterNsManual?.coerceIn(target.exposureMinNs, target.exposureMaxNs)
        cameraController.isoManual = clampedIso
        cameraController.shutterNsManual = clampedShutter
        cameraController.focusDistanceManual = null
        cameraController.aeAfLocked = false

        val tv = textureViewRef?.get()
        val st = tv?.surfaceTexture
        _state.update {
            it.copy(
                activeLens = target,
                currentZoomRatio = target.zoomRatio,
                isoManual = clampedIso,
                shutterNsManual = clampedShutter,
                manualFocusNormalized = null,
                aeAfLocked = false,
                cameraError = null
            )
        }
        if (tv != null && st != null) {
            cameraController.openLens(target, st, tv.width.coerceAtLeast(1080), tv.height.coerceAtLeast(1440))
            tv.post { cameraController.applyCenterCropTransform(tv) }
        }
        // Reset scan lock when lens switches optics
        clearScan()
    }

    /**
     * 1-tap Macro / Telemacro toggle tuned to Motorola Edge 50 Ultra real min focus distances:
     * - ID 3 (0.5x 12mm UW): 2.5cm Super Macro
     * - ID 5 (3x 72mm Periscope): 25cm Telemacro
     * - ID 2 (1x 23mm OV50H): jumps straight to 0.5x Super Macro
     */
    fun toggleMacroMode() {
        val cur = _state.value.activeLens
        if (_state.value.manualFocusNormalized != null) {
            setManualFocusNormalized(null)
            showBanner("Autofocus restored")
            return
        }
        when (cur?.kind) {
            LensKind.ULTRAWIDE -> {
                setManualFocusNormalized(0.86f) // ~2.9cm on 2.5cm-min UW lens
                showBanner("Super Macro · ~2.9cm locked (ID 3)")
            }
            LensKind.TELEPHOTO -> {
                setManualFocusNormalized(0.92f) // ~27cm on 25cm-min periscope
                showBanner("Telemacro · ~27cm locked (ID 5)")
            }
            else -> {
                selectLens(LensKind.ULTRAWIDE)
                setManualFocusNormalized(0.86f)
                showBanner("Switched to 0.5× Super Macro (~2.9cm)")
            }
        }
    }

    fun flipFrontRear() {
        val cur = _state.value.activeLens?.kind ?: LensKind.WIDE
        if (cur.isFront) {
            selectLens(LensKind.WIDE)
        } else {
            selectLens(LensKind.SELFIE)
        }
    }

    fun cycleAspectRatio() {
        val values = AspectRatioMode.entries
        val next = values[(values.indexOf(_state.value.aspectRatio) + 1) % values.size]
        _state.update { it.copy(aspectRatio = next, autoSuggestion = null) }
        showBanner("Aspect ${next.label}")
    }

    fun setAspectRatio(mode: AspectRatioMode) {
        _state.update { it.copy(aspectRatio = mode, autoSuggestion = null) }
    }

    fun cycleGrid() {
        val values = GridMode.entries
        val next = values[(values.indexOf(_state.value.gridMode) + 1) % values.size]
        _state.update { it.copy(gridMode = next) }
    }

    fun cycleFlash() {
        val values = FlashMode.entries
        val next = values[(values.indexOf(_state.value.flashMode) + 1) % values.size]
        cameraController.flashMode = next
        cameraController.applyRepeatingRequest()
        _state.update { it.copy(flashMode = next) }
    }

    fun cycleTimer() {
        val values = com.framedmoto.camera.data.TimerMode.entries
        val next = values[(values.indexOf(_state.value.timerMode) + 1) % values.size]
        timerJob?.cancel()
        timerJob = null
        _state.update { it.copy(timerMode = next, timerCountdownSec = 0) }
        showBanner("Timer: ${next.label}")
    }

    fun toggleAeAfLock() {
        val next = !_state.value.aeAfLocked
        cameraController.aeAfLocked = next
        cameraController.applyRepeatingRequest()
        _state.update { it.copy(aeAfLocked = next) }
        showBanner(if (next) "AE/AWB Locked" else "AE/AWB Unlocked")
    }

    fun toggleHistogram() {
        val next = !_state.value.showHistogram
        _state.update {
            it.copy(
                showHistogram = next,
                histogramData = if (!next) null else it.histogramData
            )
        }
        startProTelemetryIfNeeded()
        showBanner(if (next) "Live Histogram ON" else "Histogram OFF")
    }

    fun toggleFocusPeaking() {
        val next = !_state.value.showFocusPeaking
        _state.update {
            it.copy(
                showFocusPeaking = next,
                peakingBitmap = if (!next) null else it.peakingBitmap
            )
        }
        startProTelemetryIfNeeded()
        showBanner(if (next) "Focus Peaking ON (Mint edges)" else "Focus Peaking OFF")
    }

    private suspend fun awaitLiveAnalysisFrame(timeoutMs: Long = 300L): com.framedmoto.camera.camera.Camera2Controller.AnalysisFrame? {
        return kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
            kotlinx.coroutines.suspendCancellableCoroutine { cont ->
                cameraController.requestAnalysisFrame { frame ->
                    if (cont.isActive) cont.resumeWith(Result.success(frame))
                }
            }
        }
    }

    private fun startProTelemetryIfNeeded() {
        val wantHist = _state.value.showHistogram
        val wantPeak = _state.value.showFocusPeaking
        if (!wantHist && !wantPeak) {
            stopProTelemetry()
            return
        }
        if (proTelemetryJob?.isActive == true) return
        proTelemetryJob = viewModelScope.launch {
            while (isActive && _state.value.screen == AppScreen.CAMERA &&
                (_state.value.showHistogram || _state.value.showFocusPeaking)
            ) {
                val tv = textureViewRef?.get()
                if (tv != null && tv.isAvailable && !_state.value.isCapturing) {
                    val yuv = awaitLiveAnalysisFrame()
                    val bmp = if (yuv != null) {
                        withContext(Dispatchers.Default) { yuv.toUprightBitmap(128, 170) }
                    } else {
                        runCatching { tv.getBitmap(128, 170) }.getOrNull()
                    }
                    if (bmp != null) {
                        val hNeed = _state.value.showHistogram
                        val pNeed = _state.value.showFocusPeaking
                        val sample = withContext(Dispatchers.Default) {
                            com.framedmoto.camera.ui.components.ProTelemetrySample(
                                histogram = if (hNeed) com.framedmoto.camera.ui.components.ProAnalyzer.computeHistogram(bmp) else null,
                                peakingBitmap = if (pNeed) com.framedmoto.camera.ui.components.ProAnalyzer.computeFocusPeakingOverlay(bmp) else null
                            )
                        }
                        bmp.recycle()
                        _state.update {
                            it.copy(
                                histogramData = if (it.showHistogram) sample.histogram else null,
                                peakingBitmap = if (it.showFocusPeaking) sample.peakingBitmap else null,
                                liveIso = cameraController.lastObservedIso,
                                liveShutterNs = cameraController.lastObservedShutterNs
                            )
                        }
                    }
                }
                delay(240L)
            }
        }
    }

    private fun stopProTelemetry() {
        proTelemetryJob?.cancel()
        proTelemetryJob = null
    }

    private fun startAutoSuggestLoop() {
        if (autoSuggestJob?.isActive == true) return
        autoSuggestJob = viewModelScope.launch {
            delay(950L) // let preview stream warm up smoothly without cold-start ML Kit contention
            while (isActive && _state.value.screen == AppScreen.CAMERA) {
                val s = _state.value
                val tv = textureViewRef?.get()
                if (!s.isCapturing && tv != null && tv.isAvailable) {
                    // 1) Live Shake & Low-Light Warnings (Advanced #5)
                    val iso = cameraController.lastObservedIso
                    val shutterNs = cameraController.lastObservedShutterNs
                    val hasOis = s.activeLens?.supportsOis == true
                    val shakeWarn = if (s.settings.shakeAndLowLightWarningsEnabled) {
                        val minSafeShutterNs = if (hasOis) 1_000_000_000L / 15L else 1_000_000_000L / 40L
                        if (shutterNs > minSafeShutterNs) {
                            "Hold steady · ${com.framedmoto.camera.data.Edge50UltraProfile.formatShutter(shutterNs)}"
                        } else null
                    } else null
                    val lowLightWarn = if (s.settings.shakeAndLowLightWarningsEnabled && iso >= 1600) {
                        if (s.captureMode == com.framedmoto.camera.data.CaptureMode.PHOTO) {
                            "Low light · ISO $iso · Try NIGHT"
                        } else {
                            "Low light · ISO $iso"
                        }
                    } else null

                    // 2) Live Multi-Model Offline AI Frame + Focus Engine (zero UI-thread readback via YUV_420_888!)
                    var suggestion: ScanResult? = null
                    if (s.settings.autoOfflineSceneSuggestEnabled && s.scanResult == null && !s.drawFrameMode) {
                        val zoomNow = cameraController.digitalZoomRatio
                        val activeLensNow = s.activeLens
                        val curKind = activeLensNow?.kind ?: LensKind.WIDE
                        val minZ = activeLensNow?.minZoomRatio ?: if (curKind.isFront) 1.0f else 0.5f
                        val maxZ = activeLensNow?.maxZoomRatio ?: if (curKind.isFront) 8.0f else 20.0f
                        val runLabeler = (autoSuggestTick % 2 == 0) || s.autoSuggestion == null
                        autoSuggestTick++
                        val yuvFrame = awaitLiveAnalysisFrame()
                        val isPort = s.captureMode == com.framedmoto.camera.data.CaptureMode.PORTRAIT
                        val tapNow = if (System.currentTimeMillis() - lastManualTapMs <= 12_000L) tappedSubjectPoint else null
                        val velXNow = if (shakeWarn == null) {
                            s.autoSuggestion?.let { prev -> (prev.targetBox.centerX - (lastCenterX ?: prev.targetBox.centerX)) } ?: 0f
                        } else 0f
                        val velYNow = if (shakeWarn == null) {
                            s.autoSuggestion?.let { prev -> (prev.targetBox.centerY - (lastCenterY ?: prev.targetBox.centerY)) } ?: 0f
                        } else 0f
                        val cropNow = currentVisibleCrop(s.aspectRatio)
                        val raw = if (yuvFrame != null) {
                            com.framedmoto.camera.vision.OfflineFrameAi.analyzeLiveFrame(
                                analysis = yuvFrame,
                                currentLens = curKind,
                                currentZoomRatio = zoomNow,
                                rollDeg = s.rollDeg,
                                hasShakeRisk = shakeWarn != null,
                                iso = iso,
                                runImageLabeler = runLabeler,
                                isPortraitMode = isPort,
                                minZoom = minZ,
                                maxZoom = maxZ,
                                captureMode = s.captureMode,
                                pitchDeg = s.pitchDeg,
                                liveFocusDist = cameraController.lastObservedFocusDist,
                                minFocusDist = activeLensNow?.minFocusDistance ?: 0f,
                                tappedPoint = tapNow,
                                velX = velXNow,
                                velY = velYNow,
                                visibleCrop = cropNow
                            )
                        } else {
                            val bmp = runCatching { tv.getBitmap(240, 320) }.getOrNull()
                            if (bmp != null) {
                                try {
                                    com.framedmoto.camera.vision.OfflineFrameAi.analyzeLiveFrame(
                                        frame = bmp,
                                        currentLens = curKind,
                                        currentZoomRatio = zoomNow,
                                        rollDeg = s.rollDeg,
                                        hasShakeRisk = shakeWarn != null,
                                        iso = iso,
                                        runImageLabeler = runLabeler,
                                        isPortraitMode = isPort,
                                        minZoom = minZ,
                                        maxZoom = maxZ,
                                        captureMode = s.captureMode,
                                        pitchDeg = s.pitchDeg,
                                        liveFocusDist = cameraController.lastObservedFocusDist,
                                        minFocusDist = activeLensNow?.minFocusDistance ?: 0f,
                                        tappedPoint = tapNow,
                                        velX = velXNow,
                                        velY = velYNow,
                                        visibleCrop = cropNow
                                    )
                                } finally {
                                    bmp.recycle()
                                }
                            } else null
                        }
                        if (raw != null) {
                            // Track frame-to-frame motion velocity when staying on the same subject
                            val prevSug = s.autoSuggestion
                            val sameSubject = prevSug != null &&
                                prevSug.source == raw.source &&
                                com.framedmoto.camera.vision.UniversalObjectDetector.iou(
                                    prevSug.targetBox, raw.targetBox
                                ) >= 0.42f
                            lastCenterX = raw.targetBox.centerX
                            lastCenterY = raw.targetBox.centerY

                            val smoothBox = if (sameSubject) {
                                val prevBox = prevSug.targetBox
                                val a = 0.50f
                                NormalizedBox(
                                    prevBox.left + (raw.targetBox.left - prevBox.left) * a,
                                    prevBox.top + (raw.targetBox.top - prevBox.top) * a,
                                    prevBox.right + (raw.targetBox.right - prevBox.right) * a,
                                    prevBox.bottom + (raw.targetBox.bottom - prevBox.bottom) * a
                                ).clamped()
                            } else raw.targetBox
                            val smoothIdeal = if (sameSubject && prevSug.idealBox != null && raw.idealBox != null) {
                                val a = 0.50f
                                val pi = prevSug.idealBox
                                val ri = raw.idealBox
                                NormalizedBox(
                                    pi.left + (ri.left - pi.left) * a,
                                    pi.top + (ri.top - pi.top) * a,
                                    pi.right + (ri.right - pi.right) * a,
                                    pi.bottom + (ri.bottom - pi.bottom) * a
                                ).clamped()
                            } else raw.idealBox
                            val smoothFocusX = if (sameSubject) {
                                (prevSug.focusX + (raw.focusX - prevSug.focusX) * 0.55f).coerceIn(0.05f, 0.95f)
                            } else raw.focusX
                            val smoothFocusY = if (sameSubject) {
                                (prevSug.focusY + (raw.focusY - prevSug.focusY) * 0.55f).coerceIn(0.05f, 0.95f)
                            } else raw.focusY
                            val keptLabels = when {
                                raw.aiLabels.isNotEmpty() -> raw.aiLabels
                                sameSubject -> prevSug.aiLabels
                                else -> emptyList()
                            }
                            val keptSubject = when {
                                raw.aiLabels.isNotEmpty() -> raw.subjectLabel
                                runLabeler || !sameSubject -> raw.subjectLabel
                                else -> prevSug.subjectLabel
                            }
                            val nowMs = System.currentTimeMillis()
                            val scenarioEnum = runCatching {
                                com.framedmoto.camera.vision.SmartFrameGuideEngine.SmartScenario.valueOf(raw.smartScenario ?: "UNKNOWN")
                            }.getOrDefault(com.framedmoto.camera.vision.SmartFrameGuideEngine.SmartScenario.UNKNOWN)
                            val stab = frameStabilizer.evaluate(
                                candidateScenario = scenarioEnum,
                                candidateBox = raw.targetBox,
                                hasExplicitTap = tapNow != null,
                                nowMs = nowMs
                            )
                            val prevForStabilize = s.autoSuggestion
                            val effectiveRaw = if (stab.keepPreviousFrame && prevForStabilize != null) {
                                // Stay locked on the current suggested scenario, gently follow overlapping subject,
                                // and ALWAYS refresh live focus/level/shake readiness instead of freezing stale copy!
                                val overlapsAnchor = com.framedmoto.camera.vision.UniversalObjectDetector.iou(
                                    prevForStabilize.targetBox, raw.targetBox
                                ) >= 0.35f
                                val heldBox = if (overlapsAnchor) smoothBox else prevForStabilize.targetBox
                                val heldFocusX = if (overlapsAnchor) smoothFocusX else prevForStabilize.focusX
                                val heldFocusY = if (overlapsAnchor) smoothFocusY else prevForStabilize.focusY
                                val liveReady = raw.isSubjectInFocus && s.isLevel && shakeWarn == null &&
                                    (prevForStabilize.isGuideReady || stab.suppressZoomAction)
                                val liveHint = when {
                                    shakeWarn != null -> "Hold steady"
                                    !raw.isSubjectInFocus -> "Hold still to focus"
                                    !s.isLevel -> "Level horizon"
                                    stab.suppressZoomAction -> "Frame locked · Shoot"
                                    !prevForStabilize.isGuideReady && !prevForStabilize.shortHint.isNullOrBlank() ->
                                        prevForStabilize.shortHint
                                    else -> "Ready to shoot"
                                }
                                raw.copy(
                                    targetBox = heldBox,
                                    idealBox = prevForStabilize.idealBox,
                                    focusX = heldFocusX,
                                    focusY = heldFocusY,
                                    subjectLabel = prevForStabilize.subjectLabel,
                                    smartScenario = stab.lockedScenario.name,
                                    shortHint = liveHint,
                                    instruction = liveHint,
                                    guideActionType = if (stab.suppressZoomAction) null else prevForStabilize.guideActionType,
                                    guideActionLabel = if (stab.suppressZoomAction) null else prevForStabilize.guideActionLabel,
                                    recommendedZoomRatio = if (stab.suppressZoomAction) zoomNow else prevForStabilize.recommendedZoomRatio,
                                    guideArrowX = if (overlapsAnchor) raw.guideArrowX else 0f,
                                    guideArrowY = if (overlapsAnchor) raw.guideArrowY else 0f,
                                    isGuideReady = liveReady
                                )
                            } else if (stab.suppressZoomAction) {
                                val calmHint = when {
                                    raw.isGuideReady -> raw.shortHint ?: "Ready to shoot"
                                    !s.isLevel -> "Level horizon"
                                    !raw.isSubjectInFocus -> "Hold still to focus"
                                    else -> "Framing locked · Shoot"
                                }
                                val isZoomAction = raw.guideActionType == "ZOOM_2X" || raw.guideActionType == "ZOOM_TO_FIT"
                                raw.copy(
                                    shortHint = calmHint,
                                    instruction = calmHint,
                                    guideActionType = if (isZoomAction) null else raw.guideActionType,
                                    guideActionLabel = if (isZoomAction) null else raw.guideActionLabel,
                                    recommendedZoomRatio = if (isZoomAction) zoomNow else raw.recommendedZoomRatio,
                                    recommendedLens = if (isZoomAction) curKind else raw.recommendedLens,
                                    isGuideReady = if (isZoomAction) (s.isLevel && raw.isSubjectInFocus) else raw.isGuideReady
                                )
                            } else {
                                raw
                            }
                            val smoothed = hintSmoother.update(
                                com.framedmoto.camera.vision.SmartFrameGuideEngine.SmartGuideOutput(
                                    scenario = stab.lockedScenario,
                                    showFrame = effectiveRaw.showTargetFrame,
                                    targetFrame = smoothIdeal ?: effectiveRaw.idealBox ?: effectiveRaw.targetBox,
                                    shortHint = effectiveRaw.shortHint.orEmpty(),
                                    arrowDx = effectiveRaw.guideArrowX,
                                    arrowDy = effectiveRaw.guideArrowY,
                                    isReady = effectiveRaw.isGuideReady
                                ),
                                nowMs = nowMs
                            )
                            suggestion = effectiveRaw.copy(
                                targetBox = if (stab.keepPreviousFrame) effectiveRaw.targetBox else smoothBox,
                                idealBox = if (stab.keepPreviousFrame) effectiveRaw.idealBox else smoothIdeal,
                                focusX = smoothFocusX,
                                focusY = smoothFocusY,
                                subjectLabel = if (stab.keepPreviousFrame) effectiveRaw.subjectLabel else keptSubject,
                                shortHint = smoothed.hint.ifBlank { null },
                                instruction = smoothed.hint.ifBlank { effectiveRaw.instruction },
                                isGuideReady = smoothed.isReady,
                                aiLabels = keptLabels
                            )
                            if (smoothed.justBecameReady) {
                                _state.update { it.copy(guideReadyPulseId = it.guideReadyPulseId + 1) }
                            }

                            // Gentle rate-limited Smart Auto-Focus when AI subject is out of focus
                            // Never steal focus from a recent manual user tap (6s cooldown).
                            if (!raw.isSubjectInFocus &&
                                !s.aeAfLocked &&
                                s.manualFocusNormalized == null &&
                                nowMs - lastAiAutoFocusMs >= 3500L &&
                                nowMs - lastManualTapMs >= 6000L
                            ) {
                                lastAiAutoFocusMs = nowMs
                                cameraController.triggerTapToFocus(raw.focusX, raw.focusY)
                            }
                        }
                    }

                    var poseMatchNow: com.framedmoto.camera.vision.PoseMatchResult? = null
                    val activePoseNow = s.activePose
                    if (activePoseNow != null && s.activePoseImage == null && !s.drawFrameMode) {
                        val yuvPose = awaitLiveAnalysisFrame(timeoutMs = 220L)
                        if (yuvPose != null) {
                            poseMatchNow = runCatching {
                                com.framedmoto.camera.vision.PoseMatcher.evaluateLiveFrame(
                                    analysis = yuvPose,
                                    guide = activePoseNow,
                                    mirrored = s.poseMirrored
                                )
                            }.getOrNull()
                        }
                    }

                    _state.update {
                        val syncedLens = syncActiveLensForZoom(it.activeLens, cameraController.digitalZoomRatio)
                        it.copy(
                            activeLens = syncedLens,
                            autoSuggestion = if (it.scanResult == null) (suggestion ?: it.autoSuggestion) else null,
                            poseMatch = if (it.activePose != null && it.activePoseImage == null) poseMatchNow else null,
                            shakeWarning = shakeWarn,
                            lowLightWarning = lowLightWarn,
                            liveIso = iso,
                            liveShutterNs = shutterNs
                        )
                    }
                }
                delay(900L)
            }
        }
    }

    private fun syncActiveLensForZoom(current: ResolvedLens?, zoom: Float): ResolvedLens? {
        if (current == null || current.kind.isFront) return current
        val targetKind = CompositionScanner.effectiveLensKind(current.kind, zoom)
        if (current.kind == targetKind) return current
        return cameraController.lensForKind(targetKind) ?: current
    }

    private fun stopAutoSuggestLoop() {
        autoSuggestJob?.cancel()
        autoSuggestJob = null
    }

    private fun pushCameraSnapshot() {
        val s = _state.value
        val snap = CameraSnapshot(
            lensKind = s.activeLens?.kind ?: LensKind.WIDE,
            zoomRatio = cameraController.digitalZoomRatio,
            evSteps = s.evSteps,
            aspectRatio = s.aspectRatio,
            captureMode = s.captureMode
        )
        if (cameraUndoStack.lastOrNull() == snap) return
        cameraUndoStack.addLast(snap)
        while (cameraUndoStack.size > 20) cameraUndoStack.removeFirst()
        cameraRedoStack.clear()
        _state.update { it.copy(canUndoCamera = cameraUndoStack.isNotEmpty(), canRedoCamera = false) }
    }

    private fun restoreCameraSnapshot(snap: CameraSnapshot) {
        if (_state.value.captureMode != snap.captureMode) {
            selectCaptureMode(snap.captureMode, recordHistory = false)
        }
        val curKind = _state.value.activeLens?.kind
        if (curKind != snap.lensKind) {
            val target = cameraController.lensForKind(snap.lensKind)
            if (target != null) {
                cameraController.digitalZoomRatio = snap.zoomRatio
                val tv = textureViewRef?.get()
                val st = tv?.surfaceTexture
                if (tv != null && st != null) {
                    cameraController.openLens(target, st, tv.width.coerceAtLeast(1080), tv.height.coerceAtLeast(1440))
                }
                _state.update { it.copy(activeLens = target, currentZoomRatio = snap.zoomRatio) }
            }
        } else {
            cameraController.setZoom(snap.zoomRatio)
        }
        cameraController.evSteps = snap.evSteps
        cameraController.applyRepeatingRequest()
        _state.update {
            it.copy(
                evSteps = snap.evSteps,
                aspectRatio = snap.aspectRatio,
                currentZoomRatio = snap.zoomRatio,
                canUndoCamera = cameraUndoStack.isNotEmpty(),
                canRedoCamera = cameraRedoStack.isNotEmpty()
            )
        }
    }

    fun undoCameraAction() {
        val prev = cameraUndoStack.removeLastOrNull() ?: return
        val s = _state.value
        cameraRedoStack.addLast(
            CameraSnapshot(
                lensKind = s.activeLens?.kind ?: LensKind.WIDE,
                zoomRatio = cameraController.digitalZoomRatio,
                evSteps = s.evSteps,
                aspectRatio = s.aspectRatio,
                captureMode = s.captureMode
            )
        )
        restoreCameraSnapshot(prev)
        showBanner("Undid camera change")
    }

    fun redoCameraAction() {
        val next = cameraRedoStack.removeLastOrNull() ?: return
        val s = _state.value
        cameraUndoStack.addLast(
            CameraSnapshot(
                lensKind = s.activeLens?.kind ?: LensKind.WIDE,
                zoomRatio = cameraController.digitalZoomRatio,
                evSteps = s.evSteps,
                aspectRatio = s.aspectRatio,
                captureMode = s.captureMode
            )
        )
        restoreCameraSnapshot(next)
        showBanner("Redid camera change")
    }

    fun applyAutoSuggestion() {
        val sug = _state.value.autoSuggestion ?: return
        applyScanRecommendation(sug)
        _state.update { it.copy(autoSuggestion = null) }
    }

    private fun applyScanRecommendation(sug: ScanResult) {
        pushCameraSnapshot()
        val s = _state.value
        val curLens = s.activeLens?.kind ?: LensKind.WIDE
        val zoomNow = cameraController.digitalZoomRatio
        val recZoom = sug.recommendedZoomRatio
        val needsChange = com.framedmoto.camera.vision.UniversalObjectDetector.needsLensOrZoomSwitch(
            currentLens = curLens,
            currentZoomRatio = zoomNow,
            recommendedLens = sug.recommendedLens,
            recommendedZoomRatio = recZoom
        )
        if (needsChange) {
            if (curLens.isFront != sug.recommendedLens.isFront) {
                selectLens(sug.recommendedLens)
            } else if (s.captureMode == com.framedmoto.camera.data.CaptureMode.PORTRAIT && !sug.recommendedLens.isFront) {
                val focal = com.framedmoto.camera.vision.UniversalObjectDetector.nearestPortraitFocal(recZoom)
                if (kotlin.math.abs(focal.zoomRatio - recZoom) / focal.zoomRatio < 0.14f) {
                    selectPortraitFocalLength(focal)
                } else {
                    setZoomRatio(recZoom)
                }
            } else {
                setZoomRatio(recZoom)
            }
        }
        val step = _state.value.activeLens?.evStep ?: (1f / 3f)
        if (sug.recommendedEv != 0f) {
            setEvSteps((sug.recommendedEv / step).toInt())
        }
        val zHint = sug.zoomHintLabel
            ?: com.framedmoto.camera.vision.UniversalObjectDetector.formatZoomHint(
                recZoom, s.captureMode, sug.recommendedLens.isFront
            )
        showBanner("Applied: ${sug.subjectLabel} · $zHint")
    }

    fun toggleQualityMode() {
        val next = if (_state.value.qualityMode == com.framedmoto.camera.data.CaptureQualityMode.QUALITY) {
            com.framedmoto.camera.data.CaptureQualityMode.FAST
        } else {
            com.framedmoto.camera.data.CaptureQualityMode.QUALITY
        }
        cameraController.qualityMode = next
        cameraController.applyRepeatingRequest()
        val updatedSettings = _state.value.settings.copy(qualityMode = next)
        settingsStore.save(updatedSettings)
        _state.update { it.copy(qualityMode = next, settings = updatedSettings) }
        showBanner("${next.label} mode · ${next.subtitle}")
    }

    fun selectPortraitFocalLength(focal: com.framedmoto.camera.data.PortraitFocalLength) {
        _state.update { it.copy(portraitFocalLength = focal, autoSuggestion = null) }
        if (_state.value.activeLens?.kind?.isFront == true) {
            selectLens(LensKind.WIDE)
        }
        setZoomRatio(focal.zoomRatio)
        showBanner("Portrait ${focal.label}")
    }

    fun setPortraitFStop(fStop: Float) {
        _state.update { it.copy(portraitFStop = fStop.coerceIn(1.4f, 16f)) }
    }

    fun selectPortraitLighting(lighting: com.framedmoto.camera.data.PortraitLighting) {
        _state.update { it.copy(portraitLighting = lighting) }
        showBanner("Lighting: ${lighting.label}")
    }

    fun toggleZoomWheel() {
        _state.update { it.copy(showZoomWheel = !it.showZoomWheel) }
    }

    fun selectCaptureMode(mode: com.framedmoto.camera.data.CaptureMode, recordHistory: Boolean = true) {
        if (_state.value.isRecordingVideo) {
            stopVideoRecordingNow()
        }
        val previous = _state.value.captureMode
        if (mode == previous) return
        if (recordHistory) pushCameraSnapshot()
        cameraController.captureMode = mode
        val disableRaw = mode != com.framedmoto.camera.data.CaptureMode.PHOTO
        if (disableRaw && _state.value.rawEnabled) {
            cameraController.rawEnabled = false
        }
        autoSuggestTick = 0
        hintSmoother.reset()
        frameStabilizer.reset()
        tappedSubjectPoint = null
        lastCenterX = null
        lastCenterY = null
        zoomRelockJob?.cancel()
        _state.update {
            it.copy(
                captureMode = mode,
                rawEnabled = if (disableRaw) false else it.rawEnabled,
                autoSuggestion = null,
                videoSpecLabel = cameraController.updateVideoSpecLabel(),
                supportsHlg10 = cameraController.supportsHlg10,
                supports60Fps = cameraController.supports60Fps,
                cameraError = null
            )
        }
        if (mode == com.framedmoto.camera.data.CaptureMode.PORTRAIT) {
            setZoomRatio(_state.value.portraitFocalLength.zoomRatio)
        }
        val needSessionReopen = previous == com.framedmoto.camera.data.CaptureMode.ULTRA_HDR ||
            mode == com.framedmoto.camera.data.CaptureMode.ULTRA_HDR ||
            previous == com.framedmoto.camera.data.CaptureMode.VIDEO
        if (needSessionReopen) {
            val tv = textureViewRef?.get()
            val st = tv?.surfaceTexture
            val lens = _state.value.activeLens
            if (tv != null && st != null && lens != null) {
                cameraController.openLens(lens, st, tv.width.coerceAtLeast(1080), tv.height.coerceAtLeast(1440))
                tv.post { cameraController.applyCenterCropTransform(tv) }
            }
        }
        showBanner(
            when (mode) {
                com.framedmoto.camera.data.CaptureMode.PHOTO -> "Photo mode (burst / RAW / HDR)"
                com.framedmoto.camera.data.CaptureMode.PORTRAIT -> "Portrait mode · ${_state.value.portraitFocalLength.label} · f/${String.format(java.util.Locale.US, "%.1f", _state.value.portraitFStop)}"
                com.framedmoto.camera.data.CaptureMode.ULTRA_HDR -> "Ultra HDR 10-bit (JPEG_R)"
                com.framedmoto.camera.data.CaptureMode.NIGHT -> "Night Vision Stack (6× long exposure)"
                com.framedmoto.camera.data.CaptureMode.VIDEO -> "Video · ${cameraController.currentVideoSpecLabel}"
            }
        )
    }

    fun setVideoResolution(res: com.framedmoto.camera.data.VideoResolution) {
        if (_state.value.isRecordingVideo) return
        cameraController.videoResolution = res
        val label = cameraController.updateVideoSpecLabel()
        _state.update { it.copy(videoResolution = res, videoSpecLabel = label) }
        showBanner("Video: $label")
    }

    fun setVideoFps(fps: com.framedmoto.camera.data.VideoFps) {
        if (_state.value.isRecordingVideo) return
        if (fps == com.framedmoto.camera.data.VideoFps.FPS_60 && !cameraController.supports60Fps) {
            showBanner("Rear HAL caps regular video at 30fps (flip to front for 60fps)")
            return
        }
        cameraController.videoFps = fps
        val label = cameraController.updateVideoSpecLabel()
        _state.update { it.copy(videoFps = fps, videoSpecLabel = label) }
        showBanner("Video: $label")
    }

    fun toggleVideoHlg10() {
        if (_state.value.isRecordingVideo) return
        if (!cameraController.supportsHlg10) {
            showBanner("HLG10 not supported on this lens — SDR only")
            return
        }
        val next = !_state.value.videoHlg10Enabled
        cameraController.videoHlg10Enabled = next
        val label = cameraController.updateVideoSpecLabel()
        _state.update { it.copy(videoHlg10Enabled = next, videoSpecLabel = label) }
        showBanner(if (next) "Video HDR: HLG10 10-bit" else "Video: 8-bit SDR")
    }

    fun togglePauseVideo() {
        if (!_state.value.isRecordingVideo) return
        if (_state.value.isVideoPaused) {
            if (cameraController.resumeVideoRecording()) {
                _state.update { it.copy(isVideoPaused = false) }
                showBanner("Recording resumed")
            }
        } else {
            if (cameraController.pauseVideoRecording()) {
                _state.update { it.copy(isVideoPaused = true) }
                showBanner("Recording paused")
            }
        }
    }

    fun captureVideoSnapshot() {
        if (!_state.value.isRecordingVideo) return
        val tv = textureViewRef?.get() ?: return
        val bmp = runCatching { tv.getBitmap() }.getOrNull() ?: return
        val aspect = _state.value.aspectRatio
        val stamp = _state.value.settings.defaultDateStamp
        val lens = _state.value.activeLens
        val zoom = cameraController.digitalZoomRatio
        val eqMm = com.framedmoto.camera.data.Edge50UltraProfile.equivalentFocalMm(zoom, lens?.kind?.isFront == true)
        val iso = cameraController.lastObservedIso
        val shutterLabel = com.framedmoto.camera.data.Edge50UltraProfile.formatShutter(cameraController.lastObservedShutterNs)
        _state.update { it.copy(backgroundSaveCount = it.backgroundSaveCount + 1) }
        viewModelScope.launch {
            try {
                val bytes = withContext(Dispatchers.Default) {
                    val out = java.io.ByteArrayOutputStream()
                    try {
                        bmp.compress(Bitmap.CompressFormat.JPEG, 95, out)
                        out.toByteArray()
                    } finally {
                        if (!bmp.isRecycled) bmp.recycle()
                    }
                }
                val specs = com.framedmoto.camera.data.ShotExifSpecs(
                    deviceLabel = if (com.framedmoto.camera.data.Edge50UltraProfile.isEdge50UltraDevice()) "EDGE 50 ULTRA" else (android.os.Build.MODEL ?: "ANDROID").uppercase().take(16),
                    lensName = when {
                        lens?.kind?.isFront == true -> "SELFIE AF"
                        zoom <= 0.6f -> "UW 122°"
                        zoom >= 2.7f -> "PERI 3×"
                        else -> "OV50H"
                    },
                    focalEqMm = eqMm,
                    aperture = lens?.kind?.apertureLabel ?: "f/1.6",
                    shutterLabel = shutterLabel,
                    iso = iso,
                    evLabel = String.format(java.util.Locale.US, "EV %+.1f", _state.value.evSteps * (lens?.evStep ?: (1f / 3f))),
                    captureTimeMillis = System.currentTimeMillis(),
                    captureTag = "VID-SNAP"
                )
                val recipe = activeCaptureRecipe(
                    aspectCrop = aspect,
                    showDateStamp = stamp
                )
                photoRepository.saveCapture(bytes, specs, recipe)
                refreshLibrary()
                showBanner("Snapshot saved")
            } catch (t: Throwable) {
                showBanner("Snapshot failed: ${t.message}")
            } finally {
                _state.update { it.copy(backgroundSaveCount = (it.backgroundSaveCount - 1).coerceAtLeast(0)) }
            }
        }
    }

    private fun toggleVideoRecordingNow() {
        if (_state.value.isRecordingVideo) {
            stopVideoRecordingNow()
            return
        }
        val hasAudio = androidx.core.content.ContextCompat.checkSelfPermission(
            getApplication(),
            android.Manifest.permission.RECORD_AUDIO
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        _state.update { it.copy(isRecordingVideo = true, isVideoPaused = false, videoElapsedSec = 0) }
        cameraController.startVideoRecording(
            deviceRotationDeg = levelSensor.deviceRotationDeg,
            withAudio = hasAudio,
            onStarted = { label ->
                _state.update { it.copy(isRecordingVideo = true, isVideoPaused = false, videoElapsedSec = 0, videoSpecLabel = label) }
                videoTimerJob?.cancel()
                videoTimerJob = viewModelScope.launch {
                    var secs = 0
                    while (isActive && _state.value.isRecordingVideo) {
                        delay(1000L)
                        if (!_state.value.isVideoPaused) {
                            secs++
                            _state.update { it.copy(videoElapsedSec = secs) }
                        }
                    }
                }
            },
            onError = { msg ->
                videoTimerJob?.cancel()
                videoTimerJob = null
                _state.update { it.copy(isRecordingVideo = false, isVideoPaused = false, videoElapsedSec = 0) }
                showBanner(msg)
            }
        )
    }

    private fun stopVideoRecordingNow() {
        videoTimerJob?.cancel()
        videoTimerJob = null
        cameraController.stopVideoRecording { uri, elapsedMs, specLabel ->
            _state.update { it.copy(isRecordingVideo = false, isVideoPaused = false, videoElapsedSec = 0, videoSpecLabel = specLabel) }
            if (uri != null) {
                val secs = (elapsedMs / 1000L).coerceAtLeast(1L)
                showBanner("Saved $specLabel (${secs}s) → Movies/Frame50")
            } else {
                showBanner("Recording discarded (too short)")
            }
        }
    }

    fun setWhiteBalance(wb: WhiteBalancePreset) {
        cameraController.wbPreset = wb
        cameraController.applyRepeatingRequest()
        _state.update { it.copy(wbPreset = wb) }
    }

    fun setIso(iso: Int?) {
        cameraController.isoManual = iso
        cameraController.applyRepeatingRequest()
        _state.update { it.copy(isoManual = iso) }
    }

    fun setShutter(shutterNs: Long?) {
        cameraController.shutterNsManual = shutterNs
        cameraController.applyRepeatingRequest()
        _state.update { it.copy(shutterNsManual = shutterNs) }
    }

    fun setEvSteps(steps: Int) {
        cameraController.evSteps = steps
        cameraController.applyRepeatingRequest()
        _state.update { it.copy(evSteps = steps) }
    }

    fun setManualFocusNormalized(value: Float?) {
        val maxDist = _state.value.activeLens?.minFocusDistance ?: 0f
        cameraController.focusDistanceManual = value?.let { it * maxDist }
        cameraController.applyRepeatingRequest()
        _state.update { it.copy(manualFocusNormalized = value) }
    }

    fun toggleRaw() {
        val lens = _state.value.activeLens
        if (lens != null && !lens.supportsRaw) {
            showBanner("HAL did not expose RAW_SENSOR on ${lens.kind.shortSpec}")
            return
        }
        val next = !_state.value.rawEnabled
        cameraController.rawEnabled = next
        if (next && _state.value.captureMode != com.framedmoto.camera.data.CaptureMode.PHOTO) {
            cameraController.captureMode = com.framedmoto.camera.data.CaptureMode.PHOTO
            _state.update { it.copy(captureMode = com.framedmoto.camera.data.CaptureMode.PHOTO, rawEnabled = true) }
            val tv = textureViewRef?.get()
            val st = tv?.surfaceTexture
            if (tv != null && st != null && lens != null) {
                cameraController.openLens(lens, st, tv.width.coerceAtLeast(1080), tv.height.coerceAtLeast(1440))
            }
            showBanner("Switched to Photo RAW+JPEG")
            return
        }
        // Reconfigure active session cleanly (reuses open CameraDevice) to attach/detach RAW_SENSOR stream
        val tv = textureViewRef?.get()
        val st = tv?.surfaceTexture
        if (tv != null && st != null && lens != null && _state.value.captureMode == com.framedmoto.camera.data.CaptureMode.PHOTO) {
            cameraController.openLens(lens, st, tv.width.coerceAtLeast(1080), tv.height.coerceAtLeast(1440))
        }
        _state.update { it.copy(rawEnabled = next) }
        showBanner(if (next) "RAW+JPEG enabled" else "JPEG mode")
    }

    fun triggerTapToFocus(normX: Float, normY: Float) {
        lastManualTapMs = System.currentTimeMillis()
        tappedSubjectPoint = normX.coerceIn(0.02f, 0.98f) to normY.coerceIn(0.02f, 0.98f)
        hintSmoother.reset()
        frameStabilizer.reset()
        cameraController.triggerTapToFocus(normX, normY)
    }

    fun toggleSmartFrameGuide() {
        val next = !_state.value.settings.autoOfflineSceneSuggestEnabled
        val updated = _state.value.settings.copy(autoOfflineSceneSuggestEnabled = next)
        settingsStore.save(updated)
        if (!next) {
            hintSmoother.reset()
            frameStabilizer.reset()
            tappedSubjectPoint = null
        }
        _state.update {
            it.copy(
                settings = updated,
                autoSuggestion = if (!next) null else it.autoSuggestion
            )
        }
        showBanner(if (next) "Smart Frame Guide ON" else "Smart Frame Guide OFF (grid only)")
    }

    fun handleSmartGuideAction(scan: ScanResult) {
        when (scan.guideActionType) {
            "ZOOM_TO_FIT", "ZOOM_2X" -> {
                pushCameraSnapshot()
                val targetZ = scan.recommendedZoomRatio
                if (_state.value.captureMode == com.framedmoto.camera.data.CaptureMode.PORTRAIT &&
                    _state.value.activeLens?.kind?.isFront != true
                ) {
                    setZoomRatio(targetZ)
                } else if (targetZ >= 0.5f && _state.value.activeLens?.kind?.isFront != true) {
                    setZoomRatio(targetZ)
                }
                showBanner("Zoomed to ${String.format(java.util.Locale.US, "%.1f×", targetZ)}")
            }
            "ENABLE_HDR" -> selectCaptureMode(com.framedmoto.camera.data.CaptureMode.ULTRA_HDR)
            "TAP_SKY" -> {
                triggerTapToFocus(0.5f, 0.22f)
                showBanner("Metered sky")
            }
            "SWITCH_NIGHT" -> selectCaptureMode(com.framedmoto.camera.data.CaptureMode.NIGHT)
            else -> applyAutoSuggestion()
        }
    }

    fun onPinchZoom(scaleFactor: Float) {
        val lens = _state.value.activeLens
        val minZ = lens?.minZoomRatio ?: 0.5f
        val maxZ = lens?.maxZoomRatio ?: 20.0f
        val prevZoom = cameraController.digitalZoomRatio
        val next = (prevZoom * scaleFactor).coerceIn(minZ, maxZ)
        cameraController.setZoom(next)
        handleZoomSideEffects(prevZoom, next)
        _state.update { cur ->
            val synced = syncActiveLensForZoom(cur.activeLens, next)
            cur.copy(activeLens = synced)
        }
    }

    fun setZoomRatio(zoom: Float) {
        val lens = _state.value.activeLens
        val minZ = lens?.minZoomRatio ?: 0.5f
        val maxZ = lens?.maxZoomRatio ?: 20.0f
        val prevZoom = cameraController.digitalZoomRatio
        val clamped = zoom.coerceIn(minZ, maxZ)
        cameraController.setZoom(clamped)
        handleZoomSideEffects(prevZoom, clamped)
        _state.update { cur ->
            val synced = syncActiveLensForZoom(cur.activeLens, clamped)
            cur.copy(activeLens = synced)
        }
    }

    /** Immediately locks & tracks the currently suggested auto frame in 1 tap. */
    fun lockAutoSuggestion() {
        val sug = _state.value.autoSuggestion ?: return
        _state.update {
            it.copy(
                scanResult = sug,
                autoSuggestion = null,
                drawFrameMode = false
            )
        }
        lockTrackerOnCurrentFrame(sug.targetBox)
        if (!_state.value.aeAfLocked && _state.value.manualFocusNormalized == null) {
            lastAiAutoFocusMs = System.currentTimeMillis()
            cameraController.triggerTapToFocus(sug.focusX, sug.focusY)
        }
        showBanner("Locked ${sug.subjectLabel} · drag corners to resize")
    }

    fun toggleDrawFrameMode() {
        val next = !_state.value.drawFrameMode
        _state.update { it.copy(drawFrameMode = next) }
        if (next) showBanner("Drag on viewfinder to draw your frame")
    }

    fun setManualFrame(box: NormalizedBox) {
        val clamped = box.clamped()
        val lens = _state.value.activeLens?.kind ?: LensKind.WIDE
        val result = ScanResult(
            targetBox = clamped,
            recommendedLens = lens,
            recommendedZoomRatio = cameraController.digitalZoomRatio,
            recommendedEv = 0f,
            recommendedAspect = _state.value.aspectRatio,
            instruction = "Tracking your frame · align & shoot",
            subjectLabel = "Custom Frame",
            confidence = 1f,
            source = ScanSource.MANUAL,
            compositionRule = "Your Frame",
            focusX = clamped.centerX,
            focusY = clamped.centerY,
            idealBox = clamped
        )
        _state.update { it.copy(scanResult = result, drawFrameMode = false) }
        lockTrackerOnCurrentFrame(clamped)
    }

    fun focusOnAiSubject() {
        val target = _state.value.scanResult ?: _state.value.autoSuggestion ?: return
        lastAiAutoFocusMs = System.currentTimeMillis()
        cameraController.triggerTapToFocus(target.focusX, target.focusY)
        showBanner("AF locked · ${target.subjectLabel}")
    }

    fun triggerAiScan() {
        val tv = textureViewRef?.get() ?: return
        val snap = _state.value
        val activeLensNow = snap.activeLens
        val curLens = activeLensNow?.kind ?: LensKind.WIDE
        val minZ = activeLensNow?.minZoomRatio ?: if (curLens.isFront) 1.0f else 0.5f
        val maxZ = activeLensNow?.maxZoomRatio ?: if (curLens.isFront) 8.0f else 20.0f
        val zoomNow = cameraController.digitalZoomRatio
        val s = snap.settings
        val useCloud = s.useCloudAiWhenAvailable && s.geminiApiKey.isNotBlank()
        val cropNow = currentVisibleCrop(snap.aspectRatio)
        val tapNow = if (System.currentTimeMillis() - lastManualTapMs <= 12_000L) tappedSubjectPoint else null

        _state.update { it.copy(isScanning = true, drawFrameMode = false) }
        viewModelScope.launch {
            val result = if (useCloud) {
                val frame = tv.getBitmap(360, 480) ?: run {
                    _state.update { it.copy(isScanning = false) }
                    return@launch
                }
                try {
                    CompositionScanner.scan(
                        frame = frame,
                        currentLens = curLens,
                        useCloudAi = true,
                        geminiApiKey = s.geminiApiKey,
                        currentZoomRatio = zoomNow,
                        captureMode = snap.captureMode,
                        minZoom = minZ,
                        maxZoom = maxZ
                    )
                } finally {
                    if (!frame.isRecycled) frame.recycle()
                }
            } else {
                val yuv = awaitLiveAnalysisFrame(timeoutMs = 200L)
                val offlineRes = if (yuv != null) {
                    com.framedmoto.camera.vision.OfflineFrameAi.analyzeLiveFrame(
                        analysis = yuv,
                        currentLens = curLens,
                        currentZoomRatio = zoomNow,
                        rollDeg = _state.value.rollDeg,
                        hasShakeRisk = _state.value.shakeWarning != null,
                        iso = cameraController.lastObservedIso,
                        runImageLabeler = true,
                        isPortraitMode = snap.captureMode == com.framedmoto.camera.data.CaptureMode.PORTRAIT,
                        minZoom = minZ,
                        maxZoom = maxZ,
                        captureMode = snap.captureMode,
                        pitchDeg = _state.value.pitchDeg,
                        liveFocusDist = cameraController.lastObservedFocusDist,
                        minFocusDist = activeLensNow?.minFocusDistance ?: 0f,
                        tappedPoint = tapNow,
                        visibleCrop = cropNow
                    )
                } else null
                offlineRes ?: run {
                    val frame = tv.getBitmap(360, 480) ?: run {
                        _state.update { it.copy(isScanning = false) }
                        return@launch
                    }
                    try {
                        com.framedmoto.camera.vision.OfflineFrameAi.analyzeLiveFrame(
                            frame = frame,
                            currentLens = curLens,
                            currentZoomRatio = zoomNow,
                            rollDeg = _state.value.rollDeg,
                            hasShakeRisk = _state.value.shakeWarning != null,
                            iso = cameraController.lastObservedIso,
                            runImageLabeler = true,
                            isPortraitMode = snap.captureMode == com.framedmoto.camera.data.CaptureMode.PORTRAIT,
                            minZoom = minZ,
                            maxZoom = maxZ,
                            captureMode = snap.captureMode,
                            pitchDeg = _state.value.pitchDeg,
                            liveFocusDist = cameraController.lastObservedFocusDist,
                            minFocusDist = activeLensNow?.minFocusDistance ?: 0f,
                            tappedPoint = tapNow,
                            visibleCrop = cropNow
                        ) ?: CompositionScanner.scan(
                            frame = frame,
                            currentLens = curLens,
                            useCloudAi = false,
                            geminiApiKey = "",
                            currentZoomRatio = zoomNow,
                            captureMode = snap.captureMode,
                            minZoom = minZ,
                            maxZoom = maxZ
                        )
                    } finally {
                        if (!frame.isRecycled) frame.recycle()
                    }
                }
            }

            val snapState = _state.value
            _state.update {
                it.copy(
                    isScanning = false,
                    scanResult = result,
                    autoSuggestion = null
                )
            }
            // Start real-time tracking locked on the scanned composition box
            lockTrackerOnCurrentFrame(result.targetBox)
            // Focus on the AI-selected subject/eye coordinates unless user locked AE/AF or set manual focus
            if (!snapState.aeAfLocked && snapState.manualFocusNormalized == null) {
                lastAiAutoFocusMs = System.currentTimeMillis()
                cameraController.triggerTapToFocus(result.focusX, result.focusY)
            }
            showBanner("${result.source.label}: ${result.subjectLabel} · ${result.readiness.label} ${result.readinessScore}%")
        }
    }

    fun applyScanLensSuggestion() {
        val scan = _state.value.scanResult ?: return
        applyScanRecommendation(scan)
    }

    fun clearScan() {
        stopTrackingLoop()
        zoomRelockJob?.cancel()
        tracker.reset()
        hintSmoother.reset()
        frameStabilizer.reset()
        tappedSubjectPoint = null
        lastCenterX = null
        lastCenterY = null
        _state.update { it.copy(scanResult = null, trackingState = null, autoSuggestion = null) }
    }

    private var customPoseRawBitmap: Bitmap? = null
    private var customPoseOutlineBitmap: Bitmap? = null

    fun selectPose(pose: PoseGuide?) {
        _state.update {
            it.copy(
                activePose = pose,
                activePoseImage = if (pose != null) null else it.activePoseImage,
                poseMatch = null
            )
        }
        if (pose != null) {
            showBanner("Pose: ${pose.title} · Best on ${pose.bestLens.shortSpec}")
        }
    }

    fun clearAllPose() {
        customPoseRawBitmap?.recycle()
        customPoseOutlineBitmap?.recycle()
        customPoseRawBitmap = null
        customPoseOutlineBitmap = null
        _state.update {
            it.copy(
                activePose = null,
                activePoseImage = null,
                poseMatch = null
            )
        }
    }

    private fun activeCaptureRecipe(
        aspectCrop: AspectRatioMode?,
        showDateStamp: Boolean
    ): EditRecipe {
        val pool = FilmPresets.all + _state.value.customLooks
        val base = pool.firstOrNull { it.id == _state.value.liveLookId }?.recipe
            ?: FilmPresets.byId("natural").recipe
        return base.copy(
            aspectCrop = aspectCrop,
            showDateStamp = showDateStamp,
            seed = (System.currentTimeMillis() and 0xFFFF).toInt()
        )
    }

    fun cycleLiveViewfinderLook() {
        val pool = FilmPresets.all + _state.value.customLooks
        val curIdx = pool.indexOfFirst { it.id == _state.value.liveLookId }
        val next = pool[(curIdx + 1) % pool.size]
        _state.update { it.copy(liveLookId = next.id) }
        showBanner(if (next.id == "natural") "Live Look: OFF (Natural)" else "Live Look: ${next.name} (non-destructive)")
    }

    fun saveCustomLook(name: String, recipe: EditRecipe) {
        val updated = customLookStore.saveCustomLook(name, recipe)
        _state.update { it.copy(customLooks = updated) }
        showBanner("Saved custom look: ${name.trim().uppercase()}")
    }

    fun deleteCustomLook(id: String) {
        val updated = customLookStore.deleteCustomLook(id)
        _state.update {
            it.copy(
                customLooks = updated,
                liveLookId = if (it.liveLookId == id) "natural" else it.liveLookId
            )
        }
        showBanner("Deleted custom look")
    }

    fun setPoseOpacity(opacity: Float) {
        _state.update { it.copy(poseOpacity = opacity.coerceIn(0.15f, 0.90f)) }
    }

    fun togglePoseMirror() {
        _state.update { it.copy(poseMirrored = !it.poseMirrored) }
    }

    fun togglePoseEdgeOutline() {
        val next = !_state.value.poseEdgeOutline
        val raw = customPoseRawBitmap
        if (raw == null) {
            _state.update { it.copy(poseEdgeOutline = next) }
            return
        }
        if (next && customPoseOutlineBitmap == null) {
            viewModelScope.launch {
                val outline = withContext(Dispatchers.Default) { buildPoseContourBitmap(raw) }
                customPoseOutlineBitmap = outline
                _state.update { it.copy(poseEdgeOutline = true, activePoseImage = outline) }
            }
        } else {
            _state.update {
                it.copy(
                    poseEdgeOutline = next,
                    activePoseImage = if (next) (customPoseOutlineBitmap ?: raw) else raw
                )
            }
        }
    }

    fun loadCustomPoseFromUri(uri: Uri) {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    val ctx = getApplication<Application>()
                    val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
                    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    var sample = 1
                    val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
                    while (maxDim / sample > 960) sample *= 2
                    val opts = android.graphics.BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    val rawBmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                        ?: return@runCatching null
                    val rotDeg = runCatching {
                        val exif = androidx.exifinterface.media.ExifInterface(java.io.ByteArrayInputStream(bytes))
                        when (exif.getAttributeInt(
                            androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION,
                            androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL
                        )) {
                            androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                            androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                            androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                            else -> 0f
                        }
                    }.getOrDefault(0f)
                    if (rotDeg != 0f) {
                        val m = android.graphics.Matrix().apply { postRotate(rotDeg) }
                        val rotated = Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, m, true)
                        if (rotated !== rawBmp) rawBmp.recycle()
                        rotated
                    } else {
                        rawBmp
                    }
                }.getOrNull()
            }
            if (loaded == null) {
                showBanner("Could not load pose reference photo")
                return@launch
            }
            customPoseRawBitmap?.recycle()
            customPoseOutlineBitmap?.recycle()
            customPoseRawBitmap = loaded
            val useOutline = _state.value.poseEdgeOutline
            val outline = if (useOutline) withContext(Dispatchers.Default) { buildPoseContourBitmap(loaded) } else null
            customPoseOutlineBitmap = outline
            _state.update {
                it.copy(
                    activePose = null,
                    activePoseImage = if (useOutline && outline != null) outline else loaded
                )
            }
            showBanner("Reference pose active — adjust opacity or flip")
        }
    }

    private fun buildPoseContourBitmap(src: Bitmap): Bitmap {
        val w = src.width.coerceAtMost(420)
        val h = (src.height.toFloat() * w / src.width.coerceAtLeast(1)).toInt().coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(src, w, h, true)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        if (small !== src) small.recycle()

        val luma = FloatArray(w * h)
        for (i in px.indices) {
            val c = px[i]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            luma[i] = 0.299f * r + 0.587f * g + 0.114f * b
        }
        val outPx = IntArray(w * h)
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val gx = -luma[(y - 1) * w + (x - 1)] + luma[(y - 1) * w + (x + 1)] -
                    2f * luma[y * w + (x - 1)] + 2f * luma[y * w + (x + 1)] -
                    luma[(y + 1) * w + (x - 1)] + luma[(y + 1) * w + (x + 1)]
                val gy = -luma[(y - 1) * w + (x - 1)] - 2f * luma[(y - 1) * w + x] - luma[(y - 1) * w + (x + 1)] +
                    luma[(y + 1) * w + (x - 1)] + 2f * luma[(y + 1) * w + x] + luma[(y + 1) * w + (x + 1)]
                val mag = kotlin.math.sqrt(gx * gx + gy * gy)
                if (mag > 42f) {
                    val alpha = ((mag - 35f) * 2.1f).toInt().coerceIn(0, 255)
                    outPx[y * w + x] = (alpha shl 24) or 0x00F5F1E8
                }
            }
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(outPx, 0, w, 0, 0, w, h)
        }
    }

    /** Moves or resizes the active target frame (from AI Scan or Your Frame) and re-locks tracking. */
    fun adjustActiveFrame(box: NormalizedBox, relockTracker: Boolean = false) {
        val current = _state.value.scanResult ?: return
        val clamped = box.clamped()
        val updated = current.copy(
            targetBox = clamped,
            idealBox = clamped,
            focusX = clamped.centerX,
            focusY = clamped.centerY
        )
        _state.update {
            it.copy(
                scanResult = updated,
                trackingState = it.trackingState?.copy(activeBox = clamped)
            )
        }
        if (relockTracker) {
            lockTrackerOnCurrentFrame(clamped)
        }
    }

    fun toggleFramePreviewInset() {
        _state.update { it.copy(showFramePreviewInset = !it.showFramePreviewInset) }
    }

    private fun lockTrackerOnCurrentFrame(box: NormalizedBox) {
        val tv = textureViewRef?.get() ?: return
        viewModelScope.launch {
            val yuv = awaitLiveAnalysisFrame(timeoutMs = 150L)
            if (yuv != null) {
                withContext(Dispatchers.Default) { tracker.lockFromAnalysis(yuv, box) }
            } else {
                val snap = runCatching { tv.getBitmap(192, 256) }.getOrNull() ?: return@launch
                try {
                    withContext(Dispatchers.Default) { tracker.lock(snap, box) }
                } finally {
                    if (!snap.isRecycled) snap.recycle()
                }
            }
            if (_state.value.scanResult != null && _state.value.screen == AppScreen.CAMERA) {
                startTrackingLoop()
            }
        }
    }

    private fun startTrackingLoop() {
        trackingJob?.cancel()
        trackingJob = viewModelScope.launch {
            while (isActive && _state.value.scanResult != null && _state.value.screen == AppScreen.CAMERA) {
                val tv = textureViewRef?.get()
                if (tv != null && tv.isAvailable && !_state.value.isCapturing) {
                    val isLvl = _state.value.isLevel
                    val yuv = awaitLiveAnalysisFrame(timeoutMs = 150L)
                    val tState = if (yuv != null) {
                        withContext(Dispatchers.Default) {
                            tracker.updateFromAnalysis(yuv, isLvl)
                        }
                    } else {
                        val bmp = runCatching { tv.getBitmap(144, 192) }.getOrNull()
                        if (bmp != null) {
                            try {
                                withContext(Dispatchers.Default) { tracker.update(bmp, isLvl) }
                            } finally {
                                if (!bmp.isRecycled) bmp.recycle()
                            }
                        } else null
                    }
                    if (tState != null) {
                        _state.update { it.copy(trackingState = tState) }
                    }
                }
                delay(120L)
            }
        }
    }

    private fun stopTrackingLoop() {
        trackingJob?.cancel()
        trackingJob = null
    }

    fun capturePhoto() {
        if (_state.value.captureMode == com.framedmoto.camera.data.CaptureMode.VIDEO) {
            toggleVideoRecordingNow()
            return
        }
        if (_state.value.isCapturing) return
        // Tapping shutter while timer is running cancels countdown
        if (timerJob?.isActive == true) {
            timerJob?.cancel()
            timerJob = null
            _state.update { it.copy(timerCountdownSec = 0) }
            showBanner("Timer canceled")
            return
        }
        val delaySec = _state.value.timerMode.seconds
        if (delaySec > 0) {
            timerJob = viewModelScope.launch {
                for (rem in delaySec downTo 1) {
                    _state.update { it.copy(timerCountdownSec = rem) }
                    delay(1000L)
                }
                _state.update { it.copy(timerCountdownSec = 0) }
                timerJob = null
                executeCaptureNow()
            }
            return
        }
        executeCaptureNow()
    }

    private fun executeCaptureNow() {
        if (_state.value.isCapturing) return

        val activeMode = _state.value.captureMode

        // Computational Multi-Frame Night Vision (6× long exposure + OpenCV align/denoise + adaptive tone lift)
        if (activeMode == com.framedmoto.camera.data.CaptureMode.NIGHT) {
            val targetFrames = 6
            _state.update {
                it.copy(
                    isCapturing = true,
                    burstProgress = com.framedmoto.camera.data.BurstProgress(
                        captured = 0,
                        total = targetFrames,
                        keptTopCount = 0,
                        statusText = "Night Stack 0/$targetFrames · hold steady…"
                    )
                )
            }
            cameraController.captureNightStack(
                frameCount = targetFrames,
                deviceRotationDeg = levelSensor.deviceRotationDeg,
                onProgress = { captured, total ->
                    _state.update {
                        it.copy(
                            burstProgress = com.framedmoto.camera.data.BurstProgress(
                                captured = captured,
                                total = total,
                                keptTopCount = captured,
                                statusText = "Night Stack $captured/$total · hold steady…"
                            )
                        )
                    }
                },
                onComplete = { result ->
                    viewModelScope.launch {
                        result.onSuccess { res ->
                            try {
                                _state.update {
                                    it.copy(
                                        burstProgress = com.framedmoto.camera.data.BurstProgress(
                                            captured = res.framePaths.size,
                                            total = targetFrames,
                                            keptTopCount = res.framePaths.size,
                                            statusText = "Developing Night Vision…"
                                        )
                                    )
                                }
                                val stacked = com.framedmoto.camera.editor.NightStackEngine.stackAndDevelop(
                                    framePaths = res.framePaths,
                                    maxEdge = 2200
                                ) { label, _ ->
                                    _state.update {
                                        it.copy(
                                            burstProgress = com.framedmoto.camera.data.BurstProgress(
                                                captured = res.framePaths.size,
                                                total = targetFrames,
                                                keptTopCount = res.framePaths.size,
                                                statusText = label
                                            )
                                        )
                                    }
                                }
                                if (stacked == null) {
                                    _state.update { it.copy(isCapturing = false, burstProgress = null) }
                                    showBanner("Night Vision merge failed")
                                    return@launch
                                }
                                val jpegBytes = withContext(Dispatchers.Default) {
                                    val out = java.io.ByteArrayOutputStream()
                                    try {
                                        stacked.compress(Bitmap.CompressFormat.JPEG, 96, out)
                                        out.toByteArray()
                                    } finally {
                                        if (!stacked.isRecycled) stacked.recycle()
                                    }
                                }
                                val defaultRecipe = activeCaptureRecipe(
                                    aspectCrop = _state.value.aspectRatio,
                                    showDateStamp = _state.value.settings.defaultDateStamp
                                )
                                val record = photoRepository.saveCapture(
                                    jpegBytes = jpegBytes,
                                    specs = res.specs,
                                    initialRecipe = defaultRecipe
                                )
                                _state.update {
                                    it.copy(
                                        isCapturing = false,
                                        burstProgress = null,
                                        activeRecord = record,
                                        screen = if (it.settings.autoOpenDevelop) AppScreen.DEVELOP else AppScreen.CAMERA
                                    )
                                }
                                refreshLibrary()
                                showBanner("Night ${res.framePaths.size}× · ${res.shutterLabel} · ISO ${res.iso}")
                            } finally {
                                withContext(Dispatchers.IO) {
                                    runCatching { res.tempDir.deleteRecursively() }
                                }
                            }
                        }.onFailure { err ->
                            _state.update { it.copy(isCapturing = false, burstProgress = null) }
                            showBanner("Night capture failed: ${err.message}")
                        }
                    }
                }
            )
            return
        }

        // Portrait Mode: crisp original + on-device ML Kit bokeh & stock lighting style (keeps original untouched!)
        if (activeMode == com.framedmoto.camera.data.CaptureMode.PORTRAIT) {
            val fStop = _state.value.portraitFStop
            val lighting = _state.value.portraitLighting
            val blurStrength = com.framedmoto.camera.editor.PortraitBlurEngine.fStopToBlurStrength(fStop)
            _state.update {
                it.copy(
                    isCapturing = true,
                    burstProgress = com.framedmoto.camera.data.BurstProgress(
                        captured = 0, total = 2, keptTopCount = 0,
                        statusText = "Portrait · f/${String.format(java.util.Locale.US, "%.1f", fStop)} ${lighting.shortLabel}…"
                    )
                )
            }
            cameraController.capturePhoto(deviceRotationDeg = levelSensor.deviceRotationDeg) { result ->
                viewModelScope.launch {
                    result.onSuccess { frame ->
                        val defaultRecipe = activeCaptureRecipe(
                            aspectCrop = _state.value.aspectRatio,
                            showDateStamp = _state.value.settings.defaultDateStamp
                        )
                        val origRecord = photoRepository.saveCapture(
                            jpegBytes = frame.jpegBytes,
                            specs = frame.specs.copy(captureTag = "PORT f/${String.format(java.util.Locale.US, "%.1f", fStop)}"),
                            initialRecipe = defaultRecipe,
                            rawDngBytes = frame.rawDngBytes,
                            rotationCorrectionDeg = frame.orientationDeg
                        )
                        _state.update {
                            it.copy(
                                burstProgress = com.framedmoto.camera.data.BurstProgress(
                                    captured = 1, total = 2, keptTopCount = 1,
                                    statusText = "Applying ${lighting.label} bokeh…"
                                )
                            )
                        }
                        val srcBmp = withContext(Dispatchers.IO) {
                            photoRepository.loadScaledBitmap(origRecord.originalPath, maxEdge = 2200)
                        }
                        val finalRecord = if (srcBmp != null) {
                            val blurRes = com.framedmoto.camera.editor.PortraitBlurEngine.applyPortraitBlur(
                                source = srcBmp,
                                blurStrength = blurStrength,
                                lighting = lighting
                            )
                            srcBmp.recycle()
                            val bokehBmp = blurRes.getOrNull()
                            if (bokehBmp != null) {
                                try {
                                    photoRepository.saveDerivedEditAsNewRecord(
                                        origRecord,
                                        bokehBmp,
                                        "f/${String.format(java.util.Locale.US, "%.1f", fStop)} ${lighting.shortLabel}"
                                    )
                                } finally {
                                    bokehBmp.recycle()
                                }
                            } else {
                                showBanner("No person detected — saved crisp original")
                                origRecord
                            }
                        } else origRecord

                        if (finalRecord.id != origRecord.id) {
                            recordUndoStack.clear()
                            recordUndoStack.addLast(origRecord)
                            recordRedoStack.clear()
                        } else {
                            recordUndoStack.clear()
                            recordRedoStack.clear()
                        }
                        _state.update {
                            it.copy(
                                isCapturing = false,
                                burstProgress = null,
                                activeRecord = finalRecord,
                                canUndoRecord = recordUndoStack.isNotEmpty(),
                                canRedoRecord = recordRedoStack.isNotEmpty(),
                                recordHistoryLabel = if (recordUndoStack.isNotEmpty()) "v${recordUndoStack.size + 1}/${recordUndoStack.size + 1}" else "",
                                screen = if (it.settings.autoOpenDevelop) AppScreen.DEVELOP else AppScreen.CAMERA
                            )
                        }
                        refreshLibrary()
                    }.onFailure { err ->
                        _state.update { it.copy(isCapturing = false, burstProgress = null) }
                        showBanner("Portrait failed: ${err.message}")
                    }
                }
            }
            return
        }

        // Advanced #1: Exposure Bracketing HDR (-2 / 0 / +2 EV merge)
        val settingsSnap = _state.value.settings
        if (activeMode == com.framedmoto.camera.data.CaptureMode.PHOTO &&
            !_state.value.rawEnabled &&
            settingsSnap.exposureBracketHdrEnabled
        ) {
            _state.update {
                it.copy(
                    isCapturing = true,
                    burstProgress = com.framedmoto.camera.data.BurstProgress(
                        captured = 0, total = 3, keptTopCount = 0,
                        statusText = "Bracket HDR 0/3 (-2/0/+2 EV)…"
                    )
                )
            }
            cameraController.captureExposureBracket(
                deviceRotationDeg = levelSensor.deviceRotationDeg,
                onProgress = { captured, total ->
                    _state.update {
                        it.copy(
                            burstProgress = com.framedmoto.camera.data.BurstProgress(
                                captured = captured, total = total, keptTopCount = captured,
                                statusText = "Bracket HDR $captured/$total…"
                            )
                        )
                    }
                },
                onComplete = { result ->
                    viewModelScope.launch {
                        result.onSuccess { res ->
                            try {
                                val merged = com.framedmoto.camera.editor.OpenCvMergeEngine.mergeExposureBracket(
                                    framePaths = res.framePaths, maxEdge = 2400
                                ) { label, _ ->
                                    _state.update {
                                        it.copy(burstProgress = com.framedmoto.camera.data.BurstProgress(3, 3, 3, label))
                                    }
                                }
                                if (merged == null) {
                                    _state.update { it.copy(isCapturing = false, burstProgress = null) }
                                    showBanner("HDR merge failed")
                                    return@launch
                                }
                                val jpegBytes = withContext(Dispatchers.Default) {
                                    val out = java.io.ByteArrayOutputStream()
                                    try {
                                        merged.compress(Bitmap.CompressFormat.JPEG, 97, out)
                                        out.toByteArray()
                                    } finally {
                                        if (!merged.isRecycled) merged.recycle()
                                    }
                                }
                                val defaultRecipe = activeCaptureRecipe(
                                    aspectCrop = _state.value.aspectRatio,
                                    showDateStamp = settingsSnap.defaultDateStamp
                                )
                                val record = photoRepository.saveCapture(jpegBytes, res.specs, defaultRecipe)
                                _state.update {
                                    it.copy(
                                        isCapturing = false, burstProgress = null,
                                        activeRecord = record,
                                        screen = if (settingsSnap.autoOpenDevelop) AppScreen.DEVELOP else AppScreen.CAMERA
                                    )
                                }
                                refreshLibrary()
                                showBanner("Saved Bracket HDR (3× EV)")
                            } finally {
                                withContext(Dispatchers.IO) { runCatching { res.tempDir.deleteRecursively() } }
                            }
                        }.onFailure { err ->
                            _state.update { it.copy(isCapturing = false, burstProgress = null) }
                            showBanner("Bracket HDR failed: ${err.message}")
                        }
                    }
                }
            )
            return
        }

        // Advanced #3: Multi-Frame Super-Resolution Zoom (activates automatically at >= 2.5x zoom)
        if (activeMode == com.framedmoto.camera.data.CaptureMode.PHOTO &&
            !_state.value.rawEnabled &&
            settingsSnap.multiFrameSuperResZoomEnabled &&
            _state.value.currentZoomRatio >= 2.5f
        ) {
            _state.update {
                it.copy(
                    isCapturing = true,
                    burstProgress = com.framedmoto.camera.data.BurstProgress(
                        captured = 0, total = 4, keptTopCount = 0,
                        statusText = "MF-SR Zoom 0/4…"
                    )
                )
            }
            cameraController.captureLockedSequence(
                frameCount = 4,
                tagLabel = "MF-SR",
                deviceRotationDeg = levelSensor.deviceRotationDeg,
                onProgress = { captured, total ->
                    _state.update {
                        it.copy(
                            burstProgress = com.framedmoto.camera.data.BurstProgress(
                                captured = captured, total = total, keptTopCount = captured,
                                statusText = "MF-SR Zoom $captured/$total…"
                            )
                        )
                    }
                },
                onComplete = { result ->
                    viewModelScope.launch {
                        result.onSuccess { res ->
                            try {
                                val merged = com.framedmoto.camera.editor.OpenCvMergeEngine.alignAndMergeFrames(
                                    framePaths = res.framePaths, maxEdge = 2400
                                ) { label, _ ->
                                    _state.update {
                                        it.copy(burstProgress = com.framedmoto.camera.data.BurstProgress(4, 4, 4, label))
                                    }
                                }
                                if (merged == null) {
                                    _state.update { it.copy(isCapturing = false, burstProgress = null) }
                                    showBanner("Super-Res merge failed")
                                    return@launch
                                }
                                val sharpened = com.framedmoto.camera.editor.OpenCvMergeEngine.autoEnhanceAndSharpen(
                                    source = merged, sharpenStrength = 0.34f, autoExposureColor = false
                                )
                                merged.recycle()
                                val jpegBytes = withContext(Dispatchers.Default) {
                                    val out = java.io.ByteArrayOutputStream()
                                    try {
                                        sharpened.compress(Bitmap.CompressFormat.JPEG, 97, out)
                                        out.toByteArray()
                                    } finally {
                                        if (!sharpened.isRecycled) sharpened.recycle()
                                    }
                                }
                                val defaultRecipe = activeCaptureRecipe(
                                    aspectCrop = _state.value.aspectRatio,
                                    showDateStamp = settingsSnap.defaultDateStamp
                                )
                                val record = photoRepository.saveCapture(jpegBytes, res.specs, defaultRecipe)
                                _state.update {
                                    it.copy(
                                        isCapturing = false, burstProgress = null,
                                        activeRecord = record,
                                        screen = if (settingsSnap.autoOpenDevelop) AppScreen.DEVELOP else AppScreen.CAMERA
                                    )
                                }
                                refreshLibrary()
                                showBanner("Saved Multi-Frame SR (${String.format(java.util.Locale.US, "%.1f×", _state.value.currentZoomRatio)})")
                            } finally {
                                withContext(Dispatchers.IO) { runCatching { res.tempDir.deleteRecursively() } }
                            }
                        }.onFailure { err ->
                            _state.update { it.copy(isCapturing = false, burstProgress = null) }
                            showBanner("MF-SR failed: ${err.message}")
                        }
                    }
                }
            )
            return
        }

        // Single-shot path for Single Mode, RAW+JPEG (or Advanced #2 RAW-assisted fallback), and Ultra HDR (JPEG_R)
        val wantRawCapture = _state.value.rawEnabled ||
            (settingsSnap.rawBurstMergeEnabled && _state.value.activeLens?.supportsRaw == true && activeMode == com.framedmoto.camera.data.CaptureMode.PHOTO)
        val isSingleShotMode = wantRawCapture ||
            settingsSnap.singleShotMode ||
            activeMode == com.framedmoto.camera.data.CaptureMode.ULTRA_HDR
        if (isSingleShotMode) {
            if (wantRawCapture && !cameraController.rawEnabled) {
                cameraController.rawEnabled = true
            }
            _state.update {
                it.copy(
                    isCapturing = true,
                    burstProgress = null
                )
            }
            val captureAspect = _state.value.aspectRatio
            val captureStamp = _state.value.settings.defaultDateStamp
            val autoOpen = _state.value.settings.autoOpenDevelop
            cameraController.capturePhoto(deviceRotationDeg = levelSensor.deviceRotationDeg) { result ->
                result.onSuccess { frame ->
                    // Unlock shutter IMMEDIATELY so user can shoot multiple 1× photos nonstop!
                    _state.update {
                        it.copy(
                            isCapturing = false,
                            burstProgress = null,
                            backgroundSaveCount = it.backgroundSaveCount + 1
                        )
                    }
                    viewModelScope.launch {
                        try {
                            val baseRecipe = activeCaptureRecipe(
                                aspectCrop = captureAspect,
                                showDateStamp = captureStamp
                            )
                            val capSettings = _state.value.settings
                            val initialRecipe = if (capSettings.autoAiGradeOnCapture && !frame.specs.isUltraHdr) {
                                com.framedmoto.camera.editor.AiProGradeEngine.autoGradeForCapture(
                                    jpegBytes = frame.jpegBytes,
                                    specs = frame.specs,
                                    baseRecipe = baseRecipe,
                                    preferredStyle = capSettings.autoAiGradeStyle
                                )
                            } else baseRecipe
                            val record = photoRepository.saveCapture(
                                jpegBytes = frame.jpegBytes,
                                specs = frame.specs,
                                initialRecipe = initialRecipe,
                                rawDngBytes = frame.rawDngBytes,
                                rotationCorrectionDeg = frame.orientationDeg
                            )
                            _state.update { cur ->
                                val shouldOpen = autoOpen && cur.screen == AppScreen.CAMERA && !cur.isCapturing
                                cur.copy(
                                    backgroundSaveCount = (cur.backgroundSaveCount - 1).coerceAtLeast(0),
                                    activeRecord = record,
                                    screen = if (shouldOpen) AppScreen.DEVELOP else cur.screen
                                )
                            }
                            refreshLibrary()
                            if (!autoOpen) {
                                val modeTag = when {
                                    frame.specs.isUltraHdr -> "Ultra HDR 10-bit"
                                    wantRawCapture -> "DNG+JPEG"
                                    capSettings.autoAiGradeOnCapture -> "AI ${capSettings.autoAiGradeStyle.shortLabel}"
                                    else -> "Shot"
                                }
                                showBanner("Saved $modeTag · ${frame.specs.lensName} ${frame.specs.focalEqMm}mm")
                            }
                        } catch (t: Throwable) {
                            _state.update { it.copy(backgroundSaveCount = (it.backgroundSaveCount - 1).coerceAtLeast(0)) }
                            showBanner("Save failed: ${t.message}")
                        }
                    }
                }.onFailure { err ->
                    _state.update { it.copy(isCapturing = false, burstProgress = null) }
                    showBanner("Capture failed: ${err.message}")
                }
            }
            return
        }

        // Fast OOM-safe burst capture (10/15/20/30/50 frames; keeps top 5 full-size, saves & ranks in background)
        val count = _state.value.settings.burstFrameCount.coerceIn(10, 50)
        val captureAspect = _state.value.aspectRatio
        val captureStamp = _state.value.settings.defaultDateStamp
        val autoOpenPicker = _state.value.settings.autoOpenBurstPicker
        _state.update {
            it.copy(
                isCapturing = true,
                burstProgress = com.framedmoto.camera.data.BurstProgress(
                    captured = 0,
                    total = count,
                    keptTopCount = 0,
                    statusText = "BURST 0/$count"
                )
            )
        }
        cameraController.captureBurst(
            totalCount = count,
            maxKeep = 5,
            deviceRotationDeg = levelSensor.deviceRotationDeg,
            onProgress = { captured, total, kept ->
                _state.update {
                    it.copy(
                        burstProgress = com.framedmoto.camera.data.BurstProgress(
                            captured = captured,
                            total = total,
                            keptTopCount = kept,
                            statusText = "BURST $captured/$total · TOP $kept"
                        )
                    )
                }
            },
            onComplete = { result ->
                // Immediately unlock shutter so user can snap the next shot right away!
                result.onSuccess { burstResult ->
                    _state.update {
                        it.copy(
                            isCapturing = false,
                            burstProgress = null,
                            backgroundSaveCount = it.backgroundSaveCount + 1
                        )
                    }
                    viewModelScope.launch {
                        try {
                            val defaultRecipe = activeCaptureRecipe(
                                aspectCrop = captureAspect,
                                showDateStamp = captureStamp
                            )
                            val tSave = System.nanoTime()
                            val savedRecord = photoRepository.saveBurstCapture(burstResult, defaultRecipe)
                            val saveMs = (System.nanoTime() - tSave) / 1_000_000L
                            // Fast ML Kit face/eye/smile + directional blur re-ranking in background
                            val tRank = System.nanoTime()
                            val rankedFrames = com.framedmoto.camera.vision.BestFrameScorer.rankTopFrames(
                                savedRecord.burstFrames
                            )
                            val rankMs = (System.nanoTime() - tRank) / 1_000_000L
                            android.util.Log.i("Frame50Cam2", "BURST post: save=${saveMs}ms mlkitRank=${rankMs}ms kept=${rankedFrames.size}")
                            val record = photoRepository.updateBurstRanking(savedRecord, rankedFrames)
                            val best = rankedFrames.firstOrNull()
                            val bestScore = best?.score?.totalScore?.toInt() ?: 0
                            val faceNote = if ((best?.score?.faceCount ?: 0) > 0) " · ${best?.score?.faceCount}F" else ""
                            val pillText = "BEST $bestScore$faceNote · PICK ${rankedFrames.size}"

                            _state.update { cur ->
                                val shouldAutoOpen = autoOpenPicker &&
                                    rankedFrames.size > 1 &&
                                    cur.screen == AppScreen.CAMERA &&
                                    !cur.isCapturing
                                cur.copy(
                                    backgroundSaveCount = (cur.backgroundSaveCount - 1).coerceAtLeast(0),
                                    activeRecord = record,
                                    recentBurstRecord = if (!shouldAutoOpen && rankedFrames.size > 1) record else null,
                                    recentBurstPill = if (!shouldAutoOpen && rankedFrames.size > 1) pillText else null,
                                    screen = if (shouldAutoOpen) AppScreen.BURST_PICKER else cur.screen
                                )
                            }
                            refreshLibrary()
                            if (!autoOpenPicker && rankedFrames.size > 1) {
                                recentBurstPillJob?.cancel()
                                recentBurstPillJob = viewModelScope.launch {
                                    delay(6500L)
                                    _state.update { it.copy(recentBurstPill = null) }
                                }
                            } else if (rankedFrames.size <= 1) {
                                showBanner("Saved ${burstResult.totalCaptured}/${burstResult.totalRequested} · Best $bestScore")
                            }
                        } catch (t: Throwable) {
                            _state.update {
                                it.copy(backgroundSaveCount = (it.backgroundSaveCount - 1).coerceAtLeast(0))
                            }
                            showBanner("Burst save error: ${t.message}")
                        }
                    }
                }.onFailure { err ->
                    _state.update { it.copy(isCapturing = false, burstProgress = null) }
                    showBanner("Burst failed: ${err.message}")
                }
            }
        )
    }

    fun toggleSingleBurstMode() {
        val cur = _state.value.settings
        val next = cur.copy(singleShotMode = !cur.singleShotMode)
        settingsStore.save(next)
        _state.update { it.copy(settings = next) }
        showBanner(
            if (next.singleShotMode) "Single-shot mode (instant)"
            else "Fast Burst ×${next.burstFrameCount} (keeps top 5)"
        )
    }

    fun openRecentBurstPicker() {
        val rec = _state.value.recentBurstRecord ?: _state.value.activeRecord ?: return
        if (rec.burstFrames.size > 1) {
            recentBurstPillJob?.cancel()
            _state.update {
                it.copy(
                    activeRecord = rec,
                    recentBurstPill = null,
                    screen = AppScreen.BURST_PICKER
                )
            }
        }
    }

    fun dismissRecentBurstPill() {
        recentBurstPillJob?.cancel()
        _state.update { it.copy(recentBurstPill = null) }
    }

    fun selectBurstFrame(frame: com.framedmoto.camera.data.BurstSavedFrame) {
        val rec = _state.value.activeRecord ?: return
        viewModelScope.launch {
            val updated = photoRepository.selectBurstFrame(rec, frame)
            _state.update {
                it.copy(
                    activeRecord = updated,
                    screen = AppScreen.DEVELOP
                )
            }
            refreshLibrary()
        }
    }

    fun openBurstPicker() {
        if ((_state.value.activeRecord?.burstFrames?.size ?: 0) > 1) {
            _state.update { it.copy(screen = AppScreen.BURST_PICKER) }
        }
    }

    fun exportAllBurstFrames(
        record: CapturedPhotoRecord,
        onProgress: (Int, Int) -> Unit,
        onDone: (Int) -> Unit
    ) {
        viewModelScope.launch {
            val saved = photoRepository.exportBurstFramesToGallery(record, onProgress)
            onDone(saved)
            showBanner(
                if (saved > 0) "Saved $saved/${record.burstFrames.size} frames → Pictures/Frame50"
                else "No burst frames exported"
            )
        }
    }

    fun exportSelectedBurstFrames(
        record: CapturedPhotoRecord,
        indices: Set<Int>,
        onProgress: (Int, Int) -> Unit,
        onDone: (Int) -> Unit
    ) {
        viewModelScope.launch {
            val saved = photoRepository.exportSelectedBurstFrames(record, indices, onProgress)
            onDone(saved)
            showBanner(
                if (saved > 0) "Saved $saved/${indices.size} burst frames → Pictures/Frame50"
                else "No frames exported"
            )
        }
    }

    fun deleteBurstFrames(record: CapturedPhotoRecord, indices: Set<Int>) {
        viewModelScope.launch {
            val updated = photoRepository.deleteBurstFrames(record, indices)
            _state.update { it.copy(activeRecord = updated) }
            refreshLibrary()
            showBanner("Removed ${indices.size} burst frame(s)")
        }
    }

    fun copyRecipe(recipe: EditRecipe) {
        _state.update { it.copy(copiedRecipe = recipe) }
        val label = when (recipe.lookId) {
            "ai_clean" -> "AI PRO"
            "ai_cine" -> "AI CINE"
            else -> recipe.lookId.uppercase()
        }
        showBanner("Copied look ($label) — paste in Contact Sheet")
    }

    fun pasteRecipeBatch(
        records: List<CapturedPhotoRecord>,
        onProgress: (Int, Int) -> Unit,
        onDone: (Int) -> Unit
    ) {
        val src = _state.value.copiedRecipe ?: run {
            onDone(0)
            return
        }
        if (records.isEmpty()) {
            onDone(0)
            return
        }
        viewModelScope.launch {
            var applied = 0
            records.forEachIndexed { idx, rec ->
                // Preserve each target photo's own aspect crop & organic grain seed
                val targetRecipe = src.copy(
                    aspectCrop = rec.recipe.aspectCrop,
                    seed = rec.recipe.seed
                )
                photoRepository.updateRecipe(rec, targetRecipe)
                applied++
                onProgress(idx + 1, records.size)
            }
            refreshLibrary()
            onDone(applied)
            showBanner("Pasted look onto $applied photo(s)")
        }
    }

    fun applyAiGradeBatch(
        records: List<CapturedPhotoRecord>,
        style: com.framedmoto.camera.data.AiGradeStyle,
        onProgress: (Int, Int) -> Unit,
        onDone: (Int) -> Unit
    ) {
        if (records.isEmpty()) {
            onDone(0)
            return
        }
        viewModelScope.launch {
            var graded = 0
            records.forEachIndexed { idx, rec ->
                val bmp = withContext(Dispatchers.IO) {
                    photoRepository.loadScaledBitmap(rec.originalPath, maxEdge = 480)
                }
                if (bmp != null) {
                    try {
                        val stats = withContext(Dispatchers.Default) {
                            com.framedmoto.camera.editor.SceneEnhanceEngine.computeImageStats(bmp)
                        }
                        val analysis = com.framedmoto.camera.editor.SceneEnhanceEngine.analyze(bmp, rec.specs)
                        val newRecipe = com.framedmoto.camera.editor.AiProGradeEngine
                            .generateGrades(analysis, stats, rec.recipe, strength = 0.85f)
                            .firstOrNull { it.style == style }?.recipe ?: rec.recipe
                        photoRepository.updateRecipe(rec, newRecipe)
                        graded++
                    } finally {
                        if (!bmp.isRecycled) bmp.recycle()
                    }
                }
                onProgress(idx + 1, records.size)
            }
            refreshLibrary()
            onDone(graded)
            showBanner("AI ${style.shortLabel} graded $graded/${records.size} photo(s)")
        }
    }

    fun exportRecordsBatch(
        records: List<CapturedPhotoRecord>,
        onProgress: (Int, Int) -> Unit,
        onDone: (Int) -> Unit
    ) {
        viewModelScope.launch {
            var saved = 0
            records.forEachIndexed { idx, rec ->
                val uri = photoRepository.exportToGallery(rec, rec.recipe)
                if (uri != null) saved++
                onProgress(idx + 1, records.size)
            }
            onDone(saved)
            showBanner("Saved $saved/${records.size} photos → Pictures/Frame50")
        }
    }

    fun deleteRecordsBatch(records: List<CapturedPhotoRecord>) {
        if (records.isEmpty()) return
        val ids = records.map { it.id }.toSet()
        viewModelScope.launch {
            records.forEach { photoRepository.deleteRecord(it) }
            recordUndoStack.removeAll { it.id in ids }
            recordRedoStack.removeAll { it.id in ids }
            _state.update {
                if (it.activeRecord?.id in ids) {
                    it.copy(
                        activeRecord = null,
                        canUndoRecord = false,
                        canRedoRecord = false,
                        recordHistoryLabel = ""
                    )
                } else it
            }
            refreshLibrary()
            showBanner("Deleted ${records.size} photo(s)")
        }
    }

    fun createMultiShareIntent(
        records: List<CapturedPhotoRecord>,
        onReady: (android.content.Intent?) -> Unit
    ) {
        viewModelScope.launch {
            val intent = photoRepository.createMultiShareIntent(records)
            onReady(intent)
        }
    }

    fun exportContactSheet(
        records: List<CapturedPhotoRecord>,
        options: com.framedmoto.camera.editor.ContactSheetOptions,
        onDone: (Boolean) -> Unit
    ) {
        viewModelScope.launch {
            val uri = photoRepository.exportContactSheetToGallery(records, options)
            if (uri != null) showBanner("Contact sheet saved → Pictures/Frame50")
            onDone(uri != null)
        }
    }

    fun createContactSheetShareIntent(
        records: List<CapturedPhotoRecord>,
        options: com.framedmoto.camera.editor.ContactSheetOptions,
        onReady: (android.content.Intent?) -> Unit
    ) {
        viewModelScope.launch {
            val intent = photoRepository.createContactSheetShareIntent(records, options)
            onReady(intent)
        }
    }

    private fun pushRecordUndo(previous: CapturedPhotoRecord?) {
        if (previous != null) {
            recordUndoStack.addLast(previous)
            while (recordUndoStack.size > 12) recordUndoStack.removeFirst()
        }
        recordRedoStack.clear()
    }

    private fun recordHistoryLabel(): String {
        val total = recordUndoStack.size + 1 + recordRedoStack.size
        return if (total > 1) "v${recordUndoStack.size + 1}/$total" else ""
    }

    fun undoDerivedRecord() {
        val prev = recordUndoStack.removeLastOrNull() ?: return
        _state.value.activeRecord?.let { recordRedoStack.addLast(it) }
        _state.update {
            it.copy(
                activeRecord = prev,
                canUndoRecord = recordUndoStack.isNotEmpty(),
                canRedoRecord = recordRedoStack.isNotEmpty(),
                recordHistoryLabel = recordHistoryLabel()
            )
        }
        showBanner("Undid to previous version (${prev.specs.captureTag.ifEmpty { "Original" }})")
    }

    fun redoDerivedRecord() {
        val next = recordRedoStack.removeLastOrNull() ?: return
        _state.value.activeRecord?.let { recordUndoStack.addLast(it) }
        _state.update {
            it.copy(
                activeRecord = next,
                canUndoRecord = recordUndoStack.isNotEmpty(),
                canRedoRecord = recordRedoStack.isNotEmpty(),
                recordHistoryLabel = recordHistoryLabel()
            )
        }
        showBanner("Redid to ${next.specs.captureTag.ifEmpty { "edited copy" }}")
    }

    fun onDerivedRecordCreated(newRecord: CapturedPhotoRecord, toastLabel: String) {
        pushRecordUndo(_state.value.activeRecord)
        _state.update {
            it.copy(
                activeRecord = newRecord,
                screen = AppScreen.DEVELOP,
                canUndoRecord = recordUndoStack.isNotEmpty(),
                canRedoRecord = recordRedoStack.isNotEmpty(),
                recordHistoryLabel = recordHistoryLabel()
            )
        }
        refreshLibrary()
        showBanner(toastLabel)
    }

    fun mergeTopBurstFrames(
        record: CapturedPhotoRecord,
        onProgress: (String, Float) -> Unit,
        onComplete: (Boolean, String?) -> Unit
    ) {
        val paths = record.burstFrames.map { it.filePath }
        if (paths.size < 2) {
            onComplete(false, "Need at least 2 burst frames to merge")
            return
        }
        viewModelScope.launch {
            val merged = com.framedmoto.camera.editor.OpenCvMergeEngine.alignAndMergeFrames(
                framePaths = paths,
                maxEdge = 2200,
                onProgress = onProgress
            )
            if (merged == null) {
                onComplete(false, "OpenCV align/merge failed")
                return@launch
            }
            val newRec = try {
                photoRepository.saveDerivedEditAsNewRecord(record, merged, "HDR")
            } finally {
                merged.recycle()
            }
            pushRecordUndo(record)
            _state.update {
                it.copy(
                    activeRecord = newRec,
                    screen = AppScreen.DEVELOP,
                    canUndoRecord = recordUndoStack.isNotEmpty(),
                    canRedoRecord = recordRedoStack.isNotEmpty(),
                    recordHistoryLabel = recordHistoryLabel()
                )
            }
            refreshLibrary()
            onComplete(true, "Saved merged HDR+Denoise as new file")
        }
    }

    fun openInDevelop(record: CapturedPhotoRecord) {
        recordUndoStack.clear()
        recordRedoStack.clear()
        _state.update {
            it.copy(
                activeRecord = record,
                screen = AppScreen.DEVELOP,
                canUndoRecord = false,
                canRedoRecord = false,
                recordHistoryLabel = ""
            )
        }
    }

    fun saveRecipe(record: CapturedPhotoRecord, recipe: EditRecipe) {
        viewModelScope.launch {
            val updated = photoRepository.updateRecipe(record, recipe)
            _state.update { it.copy(activeRecord = updated) }
            refreshLibrary()
            showBanner("Recipe saved non-destructively")
        }
    }

    fun exportPhoto(record: CapturedPhotoRecord, recipe: EditRecipe, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val saved = photoRepository.updateRecipe(record, recipe)
            val uri = photoRepository.exportToGallery(saved, recipe)
            _state.update { it.copy(activeRecord = saved) }
            refreshLibrary()
            onDone(uri != null)
        }
    }

    fun deletePhoto(record: CapturedPhotoRecord) {
        viewModelScope.launch {
            photoRepository.deleteRecord(record)
            recordUndoStack.removeAll { it.id == record.id }
            recordRedoStack.removeAll { it.id == record.id }
            _state.update {
                if (it.activeRecord?.id == record.id) {
                    it.copy(
                        activeRecord = null,
                        screen = AppScreen.LIBRARY,
                        canUndoRecord = false,
                        canRedoRecord = false,
                        recordHistoryLabel = ""
                    )
                } else it.copy(
                    canUndoRecord = recordUndoStack.isNotEmpty(),
                    canRedoRecord = recordRedoStack.isNotEmpty(),
                    recordHistoryLabel = recordHistoryLabel()
                )
            }
            refreshLibrary()
        }
    }

    fun importFromGallery(uri: Uri) {
        viewModelScope.launch {
            val defaultRecipe = FilmPresets.byId("natural").recipe.copy(
                showDateStamp = _state.value.settings.defaultDateStamp
            )
            val record = photoRepository.importFromUri(uri, defaultRecipe)
            if (record != null) {
                refreshLibrary()
                _state.update { it.copy(activeRecord = record, screen = AppScreen.DEVELOP) }
            } else {
                showBanner("Could not import selected photo")
            }
        }
    }

    fun updateSettings(settings: AppSettings) {
        val rawChanged = cameraController.rawEnabled != settings.captureRawWhenSupported
        settingsStore.save(settings)
        cameraController.rawEnabled = settings.captureRawWhenSupported
        cameraController.qualityMode = settings.qualityMode
        if (rawChanged) {
            val tv = textureViewRef?.get()
            val st = tv?.surfaceTexture
            val lens = _state.value.activeLens
            if (tv != null && st != null && lens != null && _state.value.screen == AppScreen.CAMERA) {
                cameraController.openLens(lens, st, tv.width.coerceAtLeast(1080), tv.height.coerceAtLeast(1440))
            }
        } else {
            cameraController.applyRepeatingRequest()
        }
        _state.update {
            it.copy(
                settings = settings,
                rawEnabled = settings.captureRawWhenSupported,
                qualityMode = settings.qualityMode,
                aspectRatio = settings.defaultAspect,
                autoSuggestion = if (!settings.autoOfflineSceneSuggestEnabled) null else it.autoSuggestion,
                shakeWarning = if (!settings.shakeAndLowLightWarningsEnabled) null else it.shakeWarning,
                lowLightWarning = if (!settings.shakeAndLowLightWarningsEnabled) null else it.lowLightWarning
            )
        }
        showBanner("Settings saved")
    }

    fun refreshCapabilities() {
        cameraController.probeAllCameras()
        _state.update {
            it.copy(
                availableLenses = cameraController.resolvedLenses,
                capabilityReport = cameraController.capabilityReport
            )
        }
    }

    fun refreshLibrary() {
        viewModelScope.launch {
            val all = photoRepository.loadAll()
            _state.update { it.copy(libraryRecords = all) }
        }
    }

    fun showBanner(message: String) {
        bannerJob?.cancel()
        _state.update { it.copy(statusBanner = message) }
        bannerJob = viewModelScope.launch {
            delay(2600L)
            _state.update { it.copy(statusBanner = null) }
        }
    }

    override fun onCleared() {
        super.onCleared()
        levelSensor.stop()
        stopTrackingLoop()
        stopProTelemetry()
        stopAutoSuggestLoop()
        textureViewRef?.clear()
        textureViewRef = null
        com.framedmoto.camera.vision.OfflineFrameAi.releaseClients()
        com.framedmoto.camera.vision.PoseMatcher.release()
        com.framedmoto.camera.editor.PortraitBlurEngine.releaseClient()
        com.framedmoto.camera.editor.NeuralEnhanceEngine.releaseModel()
        customPoseRawBitmap?.recycle()
        customPoseOutlineBitmap?.recycle()
        customPoseRawBitmap = null
        customPoseOutlineBitmap = null
        cameraController.release()
    }
}
