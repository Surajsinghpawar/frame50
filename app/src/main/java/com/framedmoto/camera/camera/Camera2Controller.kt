package com.framedmoto.camera.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraExtensionCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ExifInterface
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Size
import android.view.Surface
import android.view.TextureView
import com.framedmoto.camera.data.AspectRatioMode
import com.framedmoto.camera.data.BurstFrameScore
import com.framedmoto.camera.data.CameraCapabilityInfo
import com.framedmoto.camera.data.CaptureMode
import com.framedmoto.camera.data.CaptureQualityMode
import com.framedmoto.camera.data.Edge50UltraProfile
import com.framedmoto.camera.data.FlashMode
import com.framedmoto.camera.data.LensKind
import com.framedmoto.camera.data.ResolvedLens
import com.framedmoto.camera.data.ShotExifSpecs
import com.framedmoto.camera.data.WhiteBalancePreset
import com.framedmoto.camera.vision.QuickFrameScorer
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max

class Camera2Controller(private val context: Context) {

    private val tag = "Frame50Cam2"
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager

    private var bgThread: HandlerThread? = null
    private var bgHandler: Handler? = null
    private val sessionExecutor = Executors.newSingleThreadExecutor()

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewSurfaceTexture: SurfaceTexture? = null
    private var previewSurface: Surface? = null
    private var jpegReader: ImageReader? = null
    private var rawReader: ImageReader? = null
    private var analysisReader: ImageReader? = null
    private var analysisDisabledForSession: Boolean = false
    @Volatile private var pendingAnalysisCallback: ((AnalysisFrame?) -> Unit)? = null
    @Volatile private var pendingAnalysisRequestedAtMs: Long = 0L
    private var analysisSensorOrient: Int = 90
    private var analysisIsFront: Boolean = false
    private val analysisLock = Any()

    private var activeLens: ResolvedLens? = null
    private var activeCharacteristics: CameraCharacteristics? = null
    private var previewRequestBuilder: CaptureRequest.Builder? = null
    @Volatile private var openGeneration: Int = 0
    @Volatile private var activeIsUltraHdr: Boolean = false
    @Volatile private var activeHasRawStream: Boolean = false
    @Volatile private var sessionPinnedPhysicalId: String? = null
    @Volatile private var disablePhysicalPinForSession: Boolean = false
    @Volatile var teleFallbackActive: Boolean = false
        private set
    @Volatile var teleFallbackReason: String? = null
        private set
    @Volatile var lastActivePhysicalCameraId: String? = null
        private set
    private var teleFallbackBadSinceMs: Long = 0L
    private var teleFallbackGoodSinceMs: Long = 0L
    private var lastMacroHintAtMs: Long = 0L

    // Cached camera capability tables (populated once per opened camera, avoids per-request scans)
    private var cachedSupportsZsl: Boolean = false
    private var cachedZoomRange: android.util.Range<Float>? = null
    private var cachedNrModes: IntArray = IntArray(0)
    private var cachedEdgeModes: IntArray = IntArray(0)
    private var cachedAfModes: IntArray = IntArray(0)
    private var cachedCaModes: IntArray = IntArray(0)
    private var cachedShadingModes: IntArray = IntArray(0)
    private var cachedHpModes: IntArray = IntArray(0)
    private var cachedTmModes: IntArray = IntArray(0)
    private var cachedVideoStabModes: IntArray = IntArray(0)
    private var cachedFpsRanges: Array<android.util.Range<Int>> = emptyArray()
    private var cachedSupportsHlg10: Boolean = false

    // 10-bit HLG10 / SDR video recording state & user-selectable options
    private val videoRecorder = VideoRecorderHelper(context)
    var videoResolution: com.framedmoto.camera.data.VideoResolution = com.framedmoto.camera.data.VideoResolution.UHD_4K
    var videoFps: com.framedmoto.camera.data.VideoFps = com.framedmoto.camera.data.VideoFps.FPS_30
    var videoHlg10Enabled: Boolean = true
    @Volatile var isVideoRecording: Boolean = false
        private set
    @Volatile var isVideoPaused: Boolean = false
        private set
    @Volatile var currentVideoSpecLabel: String = "4K30"
        private set
    val supportsHlg10: Boolean get() = cachedSupportsHlg10
    val supports60Fps: Boolean get() = cachedFpsRanges.any { it.upper >= 60 }

    var previewBufferSize: Size = Size(1440, 1080)
        private set

    var resolvedLenses: List<ResolvedLens> = emptyList()
        private set
    var capabilityReport: List<CameraCapabilityInfo> = emptyList()
        private set

    // Live manual parameters
    var captureMode: CaptureMode = CaptureMode.PHOTO
    var qualityMode: CaptureQualityMode = CaptureQualityMode.QUALITY
    var isoManual: Int? = null
    var shutterNsManual: Long? = null
    var evSteps: Int = 0
    var focusDistanceManual: Float? = null
    var flashMode: FlashMode = FlashMode.OFF
    var wbPreset: WhiteBalancePreset = WhiteBalancePreset.AUTO
    var digitalZoomRatio: Float = 1.0f
    var rawEnabled: Boolean = false
    var aeAfLocked: Boolean = false

    // Last observed AE/AF telemetry for EXIF Specs, warnings, and burst lock
    @Volatile var lastObservedIso: Int = 100
        private set
    @Volatile var lastObservedShutterNs: Long = 1_000_000_000L / 125L
        private set
    @Volatile var lastObservedFocusDist: Float = 0f
        private set

    // Optional Moto / Qualcomm vendor telemetry (resolved strictly from availableCaptureResultKeys)
    @Volatile var lastLuxIdx: Float? = null
        private set
    @Volatile var lastHdrTriggered: Boolean? = null
        private set
    @Volatile var lastThermalLevel: Int? = null
        private set
    @Volatile var lastMfnrEnabled: Boolean? = null
        private set
    @Volatile var lastBlinkDetected: Boolean? = null
        private set

    private var vendorKeyLuxIdx: CaptureResult.Key<Float>? = null
    private var vendorKeyHdrTriggered: CaptureResult.Key<Byte>? = null
    private var vendorKeyThermalLevel: CaptureResult.Key<Byte>? = null
    private var vendorKeyMfnrEnabled: CaptureResult.Key<Byte>? = null
    private var vendorKeyBlinkDetected: CaptureResult.Key<Byte>? = null
    private var vendorSnapshotLoggedForCam: String? = null

    // Pending capture callback state (holds raw Image until CaptureResult arrives to prevent race drops)
    private var pendingCaptureCallback: ((Result<CapturedFrame>) -> Unit)? = null
    private var pendingJpegBytes: ByteArray? = null
    private var pendingRawBytes: ByteArray? = null
    private var pendingRawImage: Image? = null
    private var pendingExpectRaw: Boolean = false
    private var pendingIsUltraHdr: Boolean = false
    private var pendingCaptureResult: TotalCaptureResult? = null
    private var pendingLens: ResolvedLens? = null
    private var pendingOrientationDeg: Int = 90
    private var pendingCaptureZoom: Float = 1.0f

    var onLensChanged: ((ResolvedLens) -> Unit)? = null
    var onZoomChanged: ((Float) -> Unit)? = null
    var onError: ((String) -> Unit)? = null
    var onModeFallback: ((CaptureMode, String) -> Unit)? = null
    var onActivePhysicalChanged: ((String?) -> Unit)? = null
    var onLensRoutingNotice: ((String?) -> Unit)? = null

    data class CapturedFrame(
        val jpegBytes: ByteArray,
        val rawDngBytes: ByteArray?,
        val specs: ShotExifSpecs,
        val orientationDeg: Int
    )

    /**
     * Lightweight off-main-thread camera preview frame (YUV_420_888 -> NV21) used by
     * OfflineFrameAi, SubjectTracker, and ProAnalyzer to avoid synchronous TextureView.getBitmap().
     */
    class AnalysisFrame(
        val nv21: ByteArray,
        val width: Int,
        val height: Int,
        val rotationDeg: Int,
        val isFront: Boolean
    ) {
        fun toUprightBitmap(outW: Int, outH: Int): android.graphics.Bitmap {
            val bmp = android.graphics.Bitmap.createBitmap(outW, outH, android.graphics.Bitmap.Config.ARGB_8888)
            val pixels = IntArray(outW * outH)
            val yPlaneSize = width * height
            val wMax = (width - 1).coerceAtLeast(1)
            val hMax = (height - 1).coerceAtLeast(1)
            val outWDenom = (outW - 1).coerceAtLeast(1).toFloat()
            val outHDenom = (outH - 1).coerceAtLeast(1).toFloat()

            for (py in 0 until outH) {
                val ny = py / outHDenom
                val rowOff = py * outW
                for (px in 0 until outW) {
                    val nx = px / outWDenom
                    val sxNorm = mapUprightToSensorX(nx, ny, rotationDeg, isFront)
                    val syNorm = mapUprightToSensorY(nx, ny, rotationDeg, isFront)
                    val sx = (sxNorm * wMax).toInt().coerceIn(0, wMax)
                    val sy = (syNorm * hMax).toInt().coerceIn(0, hMax)
                    val yVal = (nv21[sy * width + sx].toInt() and 0xFF)
                    val uvIndex = yPlaneSize + (sy shr 1) * width + (sx and 1.inv())
                    val vVal = (nv21[uvIndex].toInt() and 0xFF) - 128
                    val uVal = (nv21[(uvIndex + 1).coerceAtMost(nv21.lastIndex)].toInt() and 0xFF) - 128

                    var r = yVal + ((1436 * vVal) shr 10)
                    var g = yVal - ((352 * uVal + 731 * vVal) shr 10)
                    var b = yVal + ((1815 * uVal) shr 10)
                    if (r < 0) r = 0 else if (r > 255) r = 255
                    if (g < 0) g = 0 else if (g > 255) g = 255
                    if (b < 0) b = 0 else if (b > 255) b = 255
                    pixels[rowOff + px] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
            bmp.setPixels(pixels, 0, outW, 0, 0, outW, outH)
            return bmp
        }

        /**
         * Fast zero-allocation Y-plane mean luma (0..1) sampling ~256 pixels.
         * Used to skip ML Kit neural inference on pocket/covered/pitch-black frames.
         */
        fun estimateMeanLuma(): Float {
            val ySize = width * height
            if (ySize <= 0 || nv21.size < ySize) return 0f
            val step = (ySize / 256).coerceAtLeast(1)
            var sum = 0L
            var count = 0
            var i = 0
            while (i < ySize) {
                sum += (nv21[i].toInt() and 0xFF)
                count++
                i += step
            }
            return if (count > 0) (sum.toFloat() / count) / 255f else 0f
        }

        companion object {
            /**
             * Maps normalized upright screen coordinates (nx, ny) to raw landscape sensor
             * coordinates. Front cameras mirror horizontally in upright portrait space
             * (ux = 1 - nx, uy = ny) before applying inverse sensor rotation.
             */
            fun mapUprightToSensorX(nx: Float, ny: Float, rotationDeg: Int, isFront: Boolean): Float {
                val ux = if (isFront) 1f - nx else nx
                return when (rotationDeg) {
                    90 -> ny
                    270 -> 1f - ny
                    180 -> 1f - ux
                    else -> ux
                }
            }

            fun mapUprightToSensorY(nx: Float, ny: Float, rotationDeg: Int, isFront: Boolean): Float {
                val ux = if (isFront) 1f - nx else nx
                return when (rotationDeg) {
                    90 -> 1f - ux
                    270 -> ux
                    180 -> 1f - ny
                    else -> ny
                }
            }
        }
    }

    data class BurstCandidate(
        val tempFile: File,
        val score: BurstFrameScore,
        val iso: Int,
        val shutterLabel: String
    )

    data class BurstResult(
        val topCandidates: List<BurstCandidate>,
        val totalRequested: Int,
        val totalCaptured: Int,
        val specs: ShotExifSpecs
    )

    data class NightStackResult(
        val framePaths: List<String>,
        val tempDir: File,
        val specs: ShotExifSpecs,
        val iso: Int,
        val shutterLabel: String
    )

    // Active chunked burst capture state (runs strictly on bgHandler)
    private var burstActive: Boolean = false
    private var burstLockActive: Boolean = false
    private var burstLockedFocusDist: Float? = null
    private var burstTotalRequested: Int = 0
    private var burstTotalCaptured: Int = 0
    private var burstChunkExpected: Int = 0
    private var burstChunkReceived: Int = 0
    private var burstMaxKeep: Int = 5
    private var burstTempDir: File? = null
    private val burstTopLock = Any()
    private val burstTopList = mutableListOf<BurstCandidate>()
    private val burstScorer = QuickFrameScorer()
    private var burstOrientationDeg: Int = 90
    private var burstZoom: Float = 1.0f
    private var burstLens: ResolvedLens? = null
    private val burstIoExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var burstGeneration: Int = 0
    @Volatile private var burstKeptCount: Int = 0
    private var burstPendingIo: Int = 0
    private var burstAwaitingFinalize: Boolean = false
    private var burstOnProgress: ((captured: Int, total: Int, kept: Int) -> Unit)? = null
    private var burstOnComplete: ((Result<BurstResult>) -> Unit)? = null
    private var burstTimeoutRunnable: Runnable? = null
    // Per-burst timing telemetry (nanoseconds, logged to Frame50Cam2)
    private var burstStartNs: Long = 0L
    private var burstFirstImageNs: Long = 0L
    private var burstLastImageNs: Long = 0L
    private var burstTotalScoreMs: Long = 0L
    private var burstTotalWriteMs: Long = 0L

    // Active computational Night Vision / Bracket HDR / SR Zoom sequence state (runs strictly on bgHandler)
    private var nightActive: Boolean = false
    private var nightTargetCount: Int = 6
    private var nightCapturedCount: Int = 0
    private var nightTempDir: File? = null
    private var nightFramePaths = mutableListOf<String>()
    private var nightTargetIso: Int = 1600
    private var nightTargetShutterNs: Long = 250_000_000L
    private var nightUseManualExposure: Boolean = true
    private var nightOrientationDeg: Int = 90
    private var nightZoom: Float = 1.0f
    private var nightLens: ResolvedLens? = null
    private var nightOnProgress: ((captured: Int, total: Int) -> Unit)? = null
    private var nightOnComplete: ((Result<NightStackResult>) -> Unit)? = null
    private var nightTimeoutRunnable: Runnable? = null
    private var seqEvOffsets: IntArray = intArrayOf()
    private var seqTagLabel: String = "NIGHT"
    private var seqIsNightMode: Boolean = true

    init {
        probeAllCameras()
    }

    fun startBackgroundThread() {
        if (bgThread != null) return
        bgThread = HandlerThread("Frame50Camera2").also { it.start() }
        bgHandler = Handler(bgThread!!.looper)
    }

    fun stopBackgroundThread() {
        bgThread?.quitSafely()
        runCatching { bgThread?.join(500) }
        bgThread = null
        bgHandler = null
    }

    /**
     * Probes every cameraId and logical physicalCameraIds exposed by Motorola Camera2 HAL,
     * mapping real sensors to Edge 50 Ultra's 12mm / 23mm / 72mm / 21mm profile.
     */
    fun probeAllCameras() {
        val reportList = mutableListOf<CameraCapabilityInfo>()
        val discoveredRear = mutableMapOf<LensKind, ResolvedLens>()
        var logicalRearId: String? = null
        var logicalRearMinZoom = 1.0f
        var logicalRearMaxZoom = 1.0f
        var frontLens: ResolvedLens? = null

        val ids = runCatching { cameraManager.cameraIdList }.getOrDefault(emptyArray())
        for (id in ids) {
            val chars = runCatching { cameraManager.getCameraCharacteristics(id) }.getOrNull() ?: continue
            val facingInt = chars.get(CameraCharacteristics.LENS_FACING) ?: continue
            val facing = when (facingInt) {
                CameraCharacteristics.LENS_FACING_BACK -> "REAR"
                CameraCharacteristics.LENS_FACING_FRONT -> "FRONT"
                else -> "EXTERNAL"
            }

            val hwLevel = hardwareLevelLabel(chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL))
            val caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
            val isLogical = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA)
            val hasRaw = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)
            val hasManual = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
            val physicalIds = if (isLogical) chars.physicalCameraIds.toList() else emptyList()

            val focals = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.toList() ?: emptyList()
            val apertures = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.toList() ?: emptyList()
            val sensorSize = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
            val activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            val isoRange = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
            val expRange = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
            val aeCompRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
            val aeCompStep = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat() ?: (1f / 3f)
            val oisModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: IntArray(0)
            val hasOis = oisModes.contains(CameraCharacteristics.LENS_OPTICAL_STABILIZATION_MODE_ON)
            val minFocusDist = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f

            val zoomRangeObj = chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            val zMin = zoomRangeObj?.lower ?: 1.0f
            val zMax = zoomRangeObj?.upper ?: (chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1.0f)

            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val jpegSizes = map?.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty()
            val maxJpeg = jpegSizes.maxByOrNull { it.width.toLong() * it.height.toLong() } ?: Size(4080, 3072)
            val rawSizes = if (hasRaw) map?.getOutputSizes(ImageFormat.RAW_SENSOR)?.toList().orEmpty() else emptyList()
            val maxRaw = rawSizes.maxByOrNull { it.width.toLong() * it.height.toLong() }

            val firstFocal = focals.firstOrNull() ?: 5.0f
            val firstAperture = apertures.firstOrNull() ?: 1.6f
            val fov = if (sensorSize != null) {
                Edge50UltraProfile.horizontalFovDegrees(sensorSize.width, firstFocal)
            } else null

            val resolvedBase = ResolvedLens(
                kind = LensKind.WIDE,
                cameraId = id,
                physicalCameraId = null,
                zoomRatio = 1.0f,
                supportsRaw = hasRaw && maxRaw != null,
                supportsManualSensor = hasManual,
                supportsOis = hasOis,
                isoMin = isoRange?.lower ?: 100,
                isoMax = isoRange?.upper ?: 25500,
                exposureMinNs = expRange?.lower ?: (1_000_000_000L / 15000L),
                exposureMaxNs = expRange?.upper ?: (1_000_000_000L / 4L),
                evMin = aeCompRange?.lower ?: -6,
                evMax = aeCompRange?.upper ?: 6,
                evStep = aeCompStep,
                minFocusDistance = minFocusDist,
                maxJpegWidth = maxJpeg.width,
                maxJpegHeight = maxJpeg.height,
                maxRawWidth = maxRaw?.width ?: 0,
                maxRawHeight = maxRaw?.height ?: 0,
                physicalFocalMm = firstFocal,
                aperture = firstAperture,
                minZoomRatio = zMin,
                maxZoomRatio = zMax,
                hardwareLevel = hwLevel
            )

            var mappedLabel = "Unmapped"
            val notes = StringBuilder()
            val subCamReports = mutableListOf<CameraCapabilityInfo>()

            if (facingInt == CameraCharacteristics.LENS_FACING_FRONT) {
                if (frontLens == null) {
                    frontLens = resolvedBase.copy(kind = LensKind.SELFIE)
                    mappedLabel = "Selfie 21mm f/1.9"
                }
            } else if (facingInt == CameraCharacteristics.LENS_FACING_BACK) {
                if (isLogical && logicalRearId == null) {
                    logicalRearId = id
                    logicalRearMinZoom = zMin
                    logicalRearMaxZoom = zMax
                    notes.append("Logical multi-cam")
                    if (physicalIds.isNotEmpty()) {
                        notes.append(" (${physicalIds.joinToString(",")})")
                    }
                    // Also inspect physical sub-cameras behind this logical ID (e.g. [2, 3, 5] on ctwo)
                    for (pid in physicalIds) {
                        val pChars = runCatching { cameraManager.getCameraCharacteristics(pid) }.getOrNull() ?: continue
                        val pFocals = pChars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.toList().orEmpty()
                        val pApertures = pChars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.toList().orEmpty()
                        val pSensor = pChars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
                        val pFocal = pFocals.firstOrNull() ?: continue
                        val pAperture = pApertures.firstOrNull() ?: firstAperture
                        val pFov = pSensor?.let { Edge50UltraProfile.horizontalFovDegrees(it.width, pFocal) }
                        val kind = Edge50UltraProfile.classifyRearLensByFocal(pFocal, pFov)
                        val pCaps = pChars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
                        val pRaw = pCaps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)
                        val pManual = pCaps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
                        val pOis = (pChars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: IntArray(0))
                            .contains(CameraCharacteristics.LENS_OPTICAL_STABILIZATION_MODE_ON)
                        val pIso = pChars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
                        val pExp = pChars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
                        val pActive = pChars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
                        val pMinFocus = pChars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
                        val pMap = pChars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                        val pMaxRaw = if (pRaw) pMap?.getOutputSizes(ImageFormat.RAW_SENSOR)?.maxByOrNull { it.width.toLong() * it.height.toLong() } else null
                        val pMaxJpeg = pMap?.getOutputSizes(ImageFormat.JPEG)?.maxByOrNull { it.width.toLong() * it.height.toLong() } ?: maxJpeg
                        val pZoom = when (kind) {
                            LensKind.ULTRAWIDE -> zMin.coerceAtMost(0.55f).coerceAtLeast(0.5f)
                            LensKind.WIDE -> 1.0f
                            LensKind.TELEPHOTO -> 3.0f.coerceAtMost(zMax)
                            LensKind.SELFIE -> 1.0f
                        }
                        if (!discoveredRear.containsKey(kind)) {
                            discoveredRear[kind] = resolvedBase.copy(
                                kind = kind,
                                cameraId = id,
                                physicalCameraId = pid,
                                zoomRatio = pZoom,
                                isVirtualZoomFallback = true,
                                supportsRaw = hasRaw || (pRaw && pMaxRaw != null),
                                supportsManualSensor = pManual || hasManual,
                                supportsOis = pOis,
                                isoMin = pIso?.lower ?: resolvedBase.isoMin,
                                isoMax = pIso?.upper ?: resolvedBase.isoMax,
                                exposureMinNs = pExp?.lower ?: resolvedBase.exposureMinNs,
                                exposureMaxNs = pExp?.upper ?: resolvedBase.exposureMaxNs,
                                minFocusDistance = if (pMinFocus > 0f) pMinFocus else minFocusDist,
                                maxJpegWidth = pMaxJpeg.width,
                                maxJpegHeight = pMaxJpeg.height,
                                maxRawWidth = pMaxRaw?.width ?: (maxRaw?.width ?: 0),
                                maxRawHeight = pMaxRaw?.height ?: (maxRaw?.height ?: 0),
                                physicalFocalMm = pFocal,
                                aperture = pAperture,
                                minZoomRatio = zMin,
                                maxZoomRatio = zMax
                            )
                        }
                        subCamReports.add(
                            CameraCapabilityInfo(
                                cameraId = pid,
                                facing = "REAR SUB",
                                hardwareLevel = hardwareLevelLabel(pChars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)),
                                isLogicalMultiCam = false,
                                physicalIds = emptyList(),
                                focalLengthsMm = pFocals,
                                apertures = pApertures,
                                zoomRange = "via ID $id @ ${String.format(Locale.US, "%.2f×", pZoom)}",
                                hasRawDng = pRaw && pMaxRaw != null,
                                hasManualSensor = pManual,
                                hasOis = pOis,
                                isoRange = pIso?.let { "${it.lower} – ${it.upper}" } ?: "Inherit ID $id",
                                shutterRange = pExp?.let {
                                    "${Edge50UltraProfile.formatShutter(it.lower)} – ${Edge50UltraProfile.formatShutter(it.upper)}"
                                } ?: "Inherit ID $id",
                                evRange = aeCompRange?.let {
                                    String.format(Locale.US, "%+.1f to %+.1f EV", it.lower * aeCompStep, it.upper * aeCompStep)
                                } ?: "N/A",
                                maxJpegSize = "${pMaxJpeg.width}×${pMaxJpeg.height}",
                                maxRawSize = pMaxRaw?.let { "${it.width}×${it.height}" } ?: "Not exposed",
                                activeArraySize = pActive?.let { "${it.width()}×${it.height()}" } ?: "Unknown",
                                mappedLensLabel = "${kind.focalEqMm}mm ${kind.zoomLabel} (${kind.sensorName})",
                                notes = buildString {
                                    pFov?.let { append("hFOV ${String.format(Locale.US, "%.0f°", it)}") }
                                    if (pMinFocus > 0f) {
                                        if (isNotEmpty()) append(" · ")
                                        append("Min focus ${String.format(Locale.US, "%.1fcm", 100f / pMinFocus)}")
                                    }
                                },
                                isPhysicalSubCam = true,
                                parentLogicalId = id
                            )
                        )
                    }
                    if (!discoveredRear.containsKey(LensKind.WIDE)) {
                        discoveredRear[LensKind.WIDE] = resolvedBase.copy(kind = LensKind.WIDE, zoomRatio = 1.0f)
                    }
                    mappedLabel = "Main Logical Rear"
                } else if (!isLogical) {
                    val kind = Edge50UltraProfile.classifyRearLensByFocal(firstFocal, fov)
                    if (!discoveredRear.containsKey(kind)) {
                        discoveredRear[kind] = resolvedBase.copy(kind = kind)
                    }
                    mappedLabel = "${kind.focalEqMm}mm ${kind.zoomLabel} (${kind.name})"
                }
            }

            if (hasRaw && maxRaw != null && maxRaw.width < 5000) {
                if (notes.isNotEmpty()) notes.append(" · ")
                notes.append("Pixel-binned RAW (${String.format(Locale.US, "%.1f", (maxRaw.width * maxRaw.height) / 1_000_000.0)}MP)")
            }

            // Probe Android Camera2 Extensions (vendor Auto/HDR/Night/Bokeh/Retouch)
            val vendorHits = mutableListOf<String>()
            runCatching {
                val resKeyNames = chars.availableCaptureResultKeys.map { it.name }.toSet()
                if (resKeyNames.contains("com.lenovo.moto.envinfo.lux_idx")) vendorHits.add("lux")
                if (resKeyNames.contains("com.lenovo.moto.envinfo.hdr_triggered")) vendorHits.add("hdrFlag")
                if (resKeyNames.contains("com.lenovo.moto.envinfo.thermal_level")) vendorHits.add("therm")
                if (resKeyNames.contains("com.lenovo.moto.envinfo.isMfnrEnabled")) vendorHits.add("mfnr")
                if (resKeyNames.contains("org.codeaurora.qcamera3.stats.blink_detected")) vendorHits.add("blink")
                val charKeyNames = chars.keys.map { it.name }.toSet()
                if (charKeyNames.contains("com.lenovo.moto.quadra_cfa.is_qcfa_sensor")) {
                    val qcfaDimKey = chars.keys.firstOrNull { it.name == "com.lenovo.moto.quadra_cfa.qcfa_dimension" }
                    @Suppress("UNCHECKED_CAST")
                    val qcfaDims = qcfaDimKey?.let { chars.get(it as CameraCharacteristics.Key<IntArray>) }
                    if (qcfaDims != null && qcfaDims.size >= 2) {
                        vendorHits.add("QCFA ${qcfaDims[0]}×${qcfaDims[1]}")
                    } else {
                        vendorHits.add("QCFA")
                    }
                }
                if (charKeyNames.contains("com.lenovo.moto.extension.support_mfnr_night")) vendorHits.add("mfnrNight")
            }
            if (vendorHits.isNotEmpty()) {
                if (notes.isNotEmpty()) notes.append(" · ")
                notes.append("Vendor[${vendorHits.joinToString(",")}]")
            }

            val supportedExtensions = mutableListOf<String>()
            runCatching {
                val extChars = cameraManager.getCameraExtensionCharacteristics(id)
                val extMap = listOf(
                    CameraExtensionCharacteristics.EXTENSION_AUTOMATIC to "Auto",
                    CameraExtensionCharacteristics.EXTENSION_HDR to "HDR",
                    CameraExtensionCharacteristics.EXTENSION_NIGHT to "Night",
                    CameraExtensionCharacteristics.EXTENSION_BOKEH to "Bokeh",
                    CameraExtensionCharacteristics.EXTENSION_FACE_RETOUCH to "Retouch"
                )
                val avail = extChars.supportedExtensions
                extMap.forEach { (code, label) ->
                    if (avail.contains(code)) supportedExtensions.add(label)
                }
            }

            // Probe Ultra HDR (ImageFormat.JPEG_R gainmap, API 34+)
            val ultraHdrInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val jpegrSizes = runCatching { map?.getOutputSizes(ImageFormat.JPEG_R)?.toList().orEmpty() }.getOrDefault(emptyList())
                val maxJpegr = jpegrSizes.maxByOrNull { it.width.toLong() * it.height.toLong() }
                if (maxJpegr != null) "YES (${maxJpegr.width}×${maxJpegr.height})" else "Not exposed"
            } else {
                "API < 34"
            }

            // Probe ZSL & HIGH_QUALITY ISP modes
            val supportsZsl = chars.availableCaptureRequestKeys.any { it.name == CaptureRequest.CONTROL_ENABLE_ZSL.name }
            val hqFlags = mutableListOf<String>()
            if ((chars.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES) ?: IntArray(0))
                    .contains(CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY)
            ) hqFlags.add("NR")
            if ((chars.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES) ?: IntArray(0))
                    .contains(CameraMetadata.EDGE_MODE_HIGH_QUALITY)
            ) hqFlags.add("Edge")
            if ((chars.get(CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_ABERRATION_MODES) ?: IntArray(0))
                    .contains(CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY)
            ) hqFlags.add("CA")
            if ((chars.get(CameraCharacteristics.SHADING_AVAILABLE_MODES) ?: IntArray(0))
                    .contains(CameraMetadata.SHADING_MODE_HIGH_QUALITY)
            ) hqFlags.add("Shade")
            if ((chars.get(CameraCharacteristics.HOT_PIXEL_AVAILABLE_HOT_PIXEL_MODES) ?: IntArray(0))
                    .contains(CameraMetadata.HOT_PIXEL_MODE_HIGH_QUALITY)
            ) hqFlags.add("HP")
            if ((chars.get(CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES) ?: IntArray(0))
                    .contains(CameraMetadata.TONEMAP_MODE_HIGH_QUALITY)
            ) hqFlags.add("TM")
            val hqSummary = if (hqFlags.isEmpty()) "Standard" else "HQ(${hqFlags.joinToString("+")})"

            reportList.add(
                CameraCapabilityInfo(
                    cameraId = id,
                    facing = facing,
                    hardwareLevel = hwLevel,
                    isLogicalMultiCam = isLogical,
                    physicalIds = physicalIds,
                    focalLengthsMm = focals,
                    apertures = apertures,
                    zoomRange = String.format(Locale.US, "%.2f× – %.1f×", zMin, zMax),
                    hasRawDng = hasRaw && maxRaw != null,
                    hasManualSensor = hasManual,
                    hasOis = hasOis,
                    isoRange = isoRange?.let { "${it.lower} – ${it.upper}" } ?: "Auto only",
                    shutterRange = expRange?.let {
                        "${Edge50UltraProfile.formatShutter(it.lower)} – ${Edge50UltraProfile.formatShutter(it.upper)}"
                    } ?: "Auto only",
                    evRange = aeCompRange?.let {
                        String.format(Locale.US, "%+.1f to %+.1f EV", it.lower * aeCompStep, it.upper * aeCompStep)
                    } ?: "N/A",
                    maxJpegSize = "${maxJpeg.width}×${maxJpeg.height}",
                    maxRawSize = maxRaw?.let { "${it.width}×${it.height}" } ?: "Not exposed",
                    activeArraySize = activeArray?.let { "${it.width()}×${it.height()}" } ?: "Unknown",
                    mappedLensLabel = mappedLabel,
                    notes = notes.toString(),
                    extensions = supportedExtensions,
                    ultraHdrJpegR = ultraHdrInfo,
                    supportsZsl = supportsZsl,
                    highQualityIsp = hqSummary
                )
            )
            reportList.addAll(subCamReports)
        }

        // Guarantee 0.5x / 1x / 3x buttons exist via logical zoom ratio fallback if Moto HAL hides individual IDs
        val wideRef = discoveredRear[LensKind.WIDE]
            ?: logicalRearId?.let { id ->
                ResolvedLens(kind = LensKind.WIDE, cameraId = id, zoomRatio = 1.0f)
            }

        if (wideRef != null) {
            if (!discoveredRear.containsKey(LensKind.ULTRAWIDE) && logicalRearMinZoom < 0.9f) {
                discoveredRear[LensKind.ULTRAWIDE] = wideRef.copy(
                    kind = LensKind.ULTRAWIDE,
                    zoomRatio = logicalRearMinZoom.coerceAtLeast(0.5f),
                    isVirtualZoomFallback = true
                )
            } else if (!discoveredRear.containsKey(LensKind.ULTRAWIDE)) {
                discoveredRear[LensKind.ULTRAWIDE] = wideRef.copy(
                    kind = LensKind.ULTRAWIDE,
                    zoomRatio = 1.0f,
                    isVirtualZoomFallback = true
                )
            }
            if (!discoveredRear.containsKey(LensKind.TELEPHOTO)) {
                val target3x = 3.0f.coerceAtMost(logicalRearMaxZoom.coerceAtLeast(3.0f))
                discoveredRear[LensKind.TELEPHOTO] = wideRef.copy(
                    kind = LensKind.TELEPHOTO,
                    zoomRatio = target3x,
                    isVirtualZoomFallback = true
                )
            }
        }

        val ordered = mutableListOf<ResolvedLens>()
        discoveredRear[LensKind.ULTRAWIDE]?.let { ordered.add(it) }
        discoveredRear[LensKind.WIDE]?.let { ordered.add(it) }
        discoveredRear[LensKind.TELEPHOTO]?.let { ordered.add(it) }
        frontLens?.let { ordered.add(it) }

        resolvedLenses = ordered
        capabilityReport = reportList
        // Log per-lens capability matrix for device verification (Ultra HDR / ZSL / Night / RAW / min focus)
        ordered.forEach { l ->
            val minCm = if (l.minFocusDistance > 0f) String.format(Locale.US, "%.1fcm", 100f / l.minFocusDistance) else "n/a"
            val caps = reportList.firstOrNull { it.cameraId == (l.physicalCameraId ?: l.cameraId) }
            Log.i(
                tag,
                "LENS MATRIX ${l.kind.name} id=${l.cameraId} phys=${l.physicalCameraId ?: "-"} " +
                    "zoom=${l.zoomRatio}x ois=${l.supportsOis} raw=${l.supportsRaw} " +
                    "zsl=${caps?.supportsZsl ?: false} uhdr=${caps?.ultraHdrJpegR ?: "n/a"} " +
                    "night=${caps?.extensions?.contains("Night") ?: false} minFocus=$minCm"
            )
        }
    }

    fun lensForKind(kind: LensKind): ResolvedLens? {
        return resolvedLenses.firstOrNull { it.kind == kind }
            ?: resolvedLenses.firstOrNull { it.kind == LensKind.WIDE }
            ?: resolvedLenses.firstOrNull()
    }

    private fun cacheActiveCharacteristics(chars: CameraCharacteristics?) {
        cachedSupportsZsl = chars?.availableCaptureRequestKeys?.any {
            it.name == CaptureRequest.CONTROL_ENABLE_ZSL.name
        } == true
        cachedZoomRange = chars?.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
        cachedNrModes = chars?.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES) ?: IntArray(0)
        cachedEdgeModes = chars?.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES) ?: IntArray(0)
        cachedAfModes = chars?.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: IntArray(0)
        cachedCaModes = chars?.get(CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_ABERRATION_MODES) ?: IntArray(0)
        cachedShadingModes = chars?.get(CameraCharacteristics.SHADING_AVAILABLE_MODES) ?: IntArray(0)
        cachedHpModes = chars?.get(CameraCharacteristics.HOT_PIXEL_AVAILABLE_HOT_PIXEL_MODES) ?: IntArray(0)
        cachedTmModes = chars?.get(CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES) ?: IntArray(0)
        cachedVideoStabModes = chars?.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES) ?: IntArray(0)
        cachedFpsRanges = chars?.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: emptyArray()
        cachedSupportsHlg10 = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                val profiles = chars?.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)
                profiles?.supportedProfiles?.contains(android.hardware.camera2.params.DynamicRangeProfiles.HLG10) == true
            }.getOrDefault(false)
        } else false
        updateVideoSpecLabel()

        // Safely resolve Motorola / Qualcomm live telemetry CaptureResult keys if exposed
        val resKeys = chars?.availableCaptureResultKeys.orEmpty()
        @Suppress("UNCHECKED_CAST")
        vendorKeyLuxIdx = resKeys.firstOrNull { it.name == "com.lenovo.moto.envinfo.lux_idx" } as? CaptureResult.Key<Float>
        @Suppress("UNCHECKED_CAST")
        vendorKeyHdrTriggered = resKeys.firstOrNull { it.name == "com.lenovo.moto.envinfo.hdr_triggered" } as? CaptureResult.Key<Byte>
        @Suppress("UNCHECKED_CAST")
        vendorKeyThermalLevel = resKeys.firstOrNull { it.name == "com.lenovo.moto.envinfo.thermal_level" } as? CaptureResult.Key<Byte>
        @Suppress("UNCHECKED_CAST")
        vendorKeyMfnrEnabled = resKeys.firstOrNull { it.name == "com.lenovo.moto.envinfo.isMfnrEnabled" } as? CaptureResult.Key<Byte>
        @Suppress("UNCHECKED_CAST")
        vendorKeyBlinkDetected = resKeys.firstOrNull { it.name == "org.codeaurora.qcamera3.stats.blink_detected" } as? CaptureResult.Key<Byte>
        vendorSnapshotLoggedForCam = null
    }

    private fun effectiveSubLensForZoom(lens: ResolvedLens, zoom: Float): ResolvedLens {
        if (lens.kind.isFront) return lens
        val targetKind = when {
            zoom <= 0.68f -> LensKind.ULTRAWIDE
            zoom >= 2.60f -> LensKind.TELEPHOTO
            else -> LensKind.WIDE
        }
        return lensForKind(targetKind) ?: lens
    }

    private fun configureOutputReaders(
        lens: ResolvedLens,
        chars: CameraCharacteristics?,
        surfaceTexture: SurfaceTexture,
        previewWidth: Int,
        previewHeight: Int,
        useUltraHdr: Boolean,
        wantRawStream: Boolean
    ) {
        val map = chars?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val jpegRSize = if (useUltraHdr && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                map?.getOutputSizes(ImageFormat.JPEG_R)?.maxByOrNull { it.width.toLong() * it.height.toLong() }
            }.getOrNull()
        } else null

        val previewCandidates = map?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()
        val previewSize = choosePreviewSize(previewCandidates, previewWidth, previewHeight)
        previewBufferSize = previewSize
        surfaceTexture.setDefaultBufferSize(previewSize.width, previewSize.height)
        if (previewSurface?.isValid != true || previewSurfaceTexture !== surfaceTexture) {
            runCatching { previewSurface?.release() }
            previewSurface = Surface(surfaceTexture)
        }

        val stillFormat = if (useUltraHdr && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ImageFormat.JPEG_R
        } else {
            ImageFormat.JPEG
        }
        val stillSize = jpegRSize?.takeIf { useUltraHdr }
            ?: map?.getOutputSizes(ImageFormat.JPEG)?.maxByOrNull { it.width.toLong() * it.height.toLong() }
            ?: Size(4096, 3072)

        runCatching { jpegReader?.close() }
        // Capacity 12 prevents backpressure stalls on 10-frame pipelined bursts
        jpegReader = ImageReader.newInstance(stillSize.width, stillSize.height, stillFormat, 12).apply {
            setOnImageAvailableListener({ reader ->
                val img = if (burstActive || nightActive) reader.acquireNextImage() else reader.acquireLatestImage()
                if (img == null) return@setOnImageAvailableListener
                try {
                    val buf = img.planes[0].buffer
                    val bytes = ByteArray(buf.remaining())
                    buf.get(bytes)
                    when {
                        nightActive -> handleNightFrame(bytes)
                        burstActive -> handleBurstFrame(bytes)
                        else -> {
                            pendingJpegBytes = bytes
                            maybeFinalizeCapture()
                        }
                    }
                } finally {
                    img.close()
                }
            }, bgHandler)
        }

        // Only allocate RAW_SENSOR stream when user explicitly enables DNG (avoids wasted HAL pools)
        runCatching { rawReader?.close() }
        rawReader = null
        activeHasRawStream = false
        if (wantRawStream && !useUltraHdr && lens.supportsRaw && chars != null) {
            val rawSizes = map?.getOutputSizes(ImageFormat.RAW_SENSOR)?.toList().orEmpty()
            val targetRaw = rawSizes.maxByOrNull { it.width.toLong() * it.height.toLong() }
            if (targetRaw != null) {
                rawReader = ImageReader.newInstance(targetRaw.width, targetRaw.height, ImageFormat.RAW_SENSOR, 2).apply {
                    setOnImageAvailableListener({ reader ->
                        val img = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                        pendingRawImage?.close()
                        pendingRawImage = img
                        maybeWritePendingDng()
                        maybeFinalizeCapture()
                    }, bgHandler)
                }
                activeHasRawStream = true
            }
        }

        // Lightweight YUV_420_888 stream for off-main-thread AI frame, focus, tracking, & histogram.
        // Reuse existing analysisReader when dimensions match to prevent -19 queueBuffer errors on mode switch.
        analysisSensorOrient = chars?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        analysisIsFront = lens.kind.isFront
        if (analysisDisabledForSession || chars == null) {
            runCatching { analysisReader?.close() }
            analysisReader = null
        } else {
            val yuvSizes = map?.getOutputSizes(ImageFormat.YUV_420_888)?.toList().orEmpty()
            val analysisSize = chooseAnalysisSize(yuvSizes)
            val existing = analysisReader
            val canReuse = existing != null &&
                analysisSize != null &&
                existing.width == analysisSize.width &&
                existing.height == analysisSize.height &&
                existing.surface.isValid
            if (!canReuse) {
                runCatching { existing?.close() }
                analysisReader = null
                if (analysisSize != null) {
                    analysisReader = ImageReader.newInstance(
                        analysisSize.width,
                        analysisSize.height,
                        ImageFormat.YUV_420_888,
                        2
                    ).apply {
                        setOnImageAvailableListener({ reader ->
                            val img = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                            val cb = synchronized(analysisLock) {
                                if (burstActive || nightActive) null
                                else pendingAnalysisCallback?.also { pendingAnalysisCallback = null }
                            }
                            if (cb == null) {
                                img.close()
                                return@setOnImageAvailableListener
                            }
                            val frame = try {
                                extractNv21Frame(img, analysisSensorOrient, analysisIsFront)
                            } catch (t: Throwable) {
                                null
                            } finally {
                                img.close()
                            }
                            cb(frame)
                        }, bgHandler)
                    }
                }
            }
        }
    }

    private fun chooseAnalysisSize(choices: List<Size>): Size? {
        if (choices.isEmpty()) return null
        val targetRatio = 4.0 / 3.0
        val fourThree = choices.filter {
            val r = it.width.toDouble() / it.height.toDouble()
            abs(r - targetRatio) < 0.08 && it.width in 320..640
        }
        return fourThree.minByOrNull { abs(it.width - 480) }
            ?: choices.filter { it.width in 320..640 }.minByOrNull { it.width * it.height }
            ?: choices.minByOrNull { it.width * it.height }
    }

    private fun extractNv21Frame(img: Image, rotationDeg: Int, isFront: Boolean): AnalysisFrame {
        val w = img.width
        val h = img.height
        val ySize = w * h
        val uvSize = ySize / 2
        val nv21 = ByteArray(ySize + uvSize)

        val yPlane = img.planes[0]
        val yBuf = yPlane.buffer
        val yRowStride = yPlane.rowStride
        val yPixStride = yPlane.pixelStride
        if (yPixStride == 1 && yRowStride == w) {
            yBuf.get(nv21, 0, ySize)
        } else {
            var dst = 0
            for (row in 0 until h) {
                yBuf.position(row * yRowStride)
                if (yPixStride == 1) {
                    yBuf.get(nv21, dst, w)
                    dst += w
                } else {
                    for (col in 0 until w) {
                        nv21[dst++] = yBuf.get(row * yRowStride + col * yPixStride)
                    }
                }
            }
        }

        val uPlane = img.planes[1]
        val vPlane = img.planes[2]
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer
        val uRowStride = uPlane.rowStride
        val vRowStride = vPlane.rowStride
        val uPixStride = uPlane.pixelStride
        val vPixStride = vPlane.pixelStride
        val halfH = h / 2
        val halfW = w / 2
        var uvDst = ySize
        for (row in 0 until halfH) {
            val uRowOff = row * uRowStride
            val vRowOff = row * vRowStride
            for (col in 0 until halfW) {
                nv21[uvDst++] = vBuf.get(vRowOff + col * vPixStride)
                nv21[uvDst++] = uBuf.get(uRowOff + col * uPixStride)
            }
        }
        return AnalysisFrame(nv21 = nv21, width = w, height = h, rotationDeg = rotationDeg, isFront = isFront)
    }

    /**
     * One-shot non-blocking request for the next live YUV_420_888 preview frame.
     * Returns null if camera isn't streaming or analysis stream isn't active.
     */
    fun requestAnalysisFrame(callback: (AnalysisFrame?) -> Unit) {
        if (analysisReader == null || captureSession == null || burstActive || nightActive) {
            callback(null)
            return
        }
        val prev = synchronized(analysisLock) {
            val old = pendingAnalysisCallback
            pendingAnalysisCallback = callback
            pendingAnalysisRequestedAtMs = System.currentTimeMillis()
            old
        }
        prev?.invoke(null)
    }

    @SuppressLint("MissingPermission")
    fun openLens(
        lens: ResolvedLens,
        surfaceTexture: SurfaceTexture,
        previewWidth: Int,
        previewHeight: Int
    ) {
        startBackgroundThread()
        val sameCameraId = cameraDevice != null && cameraDevice?.id == lens.cameraId
        val sameValidSurface = previewSurfaceTexture === surfaceTexture && previewSurface?.isValid == true
        val wantUltraHdr = captureMode == CaptureMode.ULTRA_HDR &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        val wantRawStream = !wantUltraHdr && rawEnabled && lens.supportsRaw
        val sameModeActive = activeIsUltraHdr == wantUltraHdr &&
            activeHasRawStream == wantRawStream &&
            captureSession != null

        if (sameCameraId && sameValidSurface && sameModeActive) {
            // Instant optical zoom-ratio lens switch on logical multi-camera (e.g. 0.5x ↔ 1x ↔ 3x)
            // and instant PHOTO ↔ NIGHT switch with zero session reload!
            activeLens = lens
            digitalZoomRatio = lens.zoomRatio
            applyRepeatingRequest()
            onLensChanged?.invoke(lens)
            return
        }

        val chars = runCatching { cameraManager.getCameraCharacteristics(lens.cameraId) }.getOrNull()
        val map = chars?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        // Verify JPEG_R (Ultra HDR 10-bit gainmap) is supported on this cameraId
        val jpegRSize = if (wantUltraHdr && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                map?.getOutputSizes(ImageFormat.JPEG_R)?.maxByOrNull { it.width.toLong() * it.height.toLong() }
            }.getOrNull()
        } else null
        val useUltraHdr = wantUltraHdr && jpegRSize != null
        if (wantUltraHdr && !useUltraHdr) {
            captureMode = CaptureMode.PHOTO
            onModeFallback?.invoke(CaptureMode.PHOTO, "Ultra HDR not exposed on this lens — using PHOTO")
        }

        // Fast path: reuse already-open CameraDevice on PHOTO ↔ UHDR or RAW toggles (~500ms faster!)
        val existingCamera = cameraDevice
        if (sameCameraId && sameValidSurface && existingCamera != null) {
            val t0 = System.nanoTime()
            val myGen = ++openGeneration
            activeLens = lens
            activeCharacteristics = chars
            cacheActiveCharacteristics(chars)
            activeIsUltraHdr = useUltraHdr
            digitalZoomRatio = lens.zoomRatio
            previewRequestBuilder = null
            runCatching {
                captureSession?.stopRepeating()
                captureSession?.abortCaptures()
                captureSession?.close()
            }
            captureSession = null
            configureOutputReaders(lens, chars, surfaceTexture, previewWidth, previewHeight, useUltraHdr, wantRawStream)
            createSession(existingCamera, myGen)
            onLensChanged?.invoke(lens)
            Log.i(tag, "Reconfigured session (reuse cam ${lens.cameraId}, uhdr=$useUltraHdr, raw=$activeHasRawStream) in ${(System.nanoTime() - t0) / 1_000_000}ms")
            return
        }

        closeCamera()
        val myGen = openGeneration
        activeLens = lens
        previewSurfaceTexture = surfaceTexture
        digitalZoomRatio = lens.zoomRatio
        activeCharacteristics = chars
        cacheActiveCharacteristics(chars)
        activeIsUltraHdr = useUltraHdr
        disablePhysicalPinForSession = false
        if (lens.kind != LensKind.TELEPHOTO) {
            teleFallbackActive = false
            teleFallbackReason = null
            teleFallbackBadSinceMs = 0L
            teleFallbackGoodSinceMs = 0L
        }

        configureOutputReaders(lens, chars, surfaceTexture, previewWidth, previewHeight, useUltraHdr, wantRawStream)

        try {
            cameraManager.openCamera(lens.cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (myGen != openGeneration) {
                        runCatching { camera.close() }
                        return
                    }
                    cameraDevice = camera
                    createSession(camera, myGen)
                    onLensChanged?.invoke(lens)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    runCatching { camera.close() }
                    if (myGen == openGeneration || camera === cameraDevice) {
                        cameraDevice = null
                        captureSession = null
                    }
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    runCatching { camera.close() }
                    if (myGen == openGeneration || camera === cameraDevice) {
                        cameraDevice = null
                        captureSession = null
                        onError?.invoke("Camera2 error ($error) on lens ${lens.kind.shortSpec}")
                    }
                }
            }, bgHandler)
        } catch (t: Throwable) {
            onError?.invoke("Could not open camera: ${t.message}")
        }
    }

    private fun createSession(camera: CameraDevice, gen: Int) {
        if (gen != openGeneration) return
        val pSurface = previewSurface ?: return
        val jSurface = jpegReader?.surface ?: return
        if (!pSurface.isValid) return
        val surfaces = mutableListOf(pSurface, jSurface)
        rawReader?.surface?.let { surfaces.add(it) }
        analysisReader?.surface?.let { surfaces.add(it) }

        val callback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                if (gen != openGeneration || camera !== cameraDevice) {
                    runCatching { session.close() }
                    return
                }
                captureSession = session
                val builder = runCatching {
                    camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                }.getOrNull() ?: return
                builder.addTarget(pSurface)
                analysisReader?.surface?.let { if (it.isValid) builder.addTarget(it) }
                previewRequestBuilder = builder
                applyRepeatingRequest()
            }

            override fun onConfigureFailed(session: CameraCaptureSession) {
                if (gen != openGeneration) return
                when {
                    // Retry without explicit physicalCameraId pinning if HAL rejects it
                    sessionPinnedPhysicalId != null -> {
                        Log.w(tag, "Session rejected physical pin $sessionPinnedPhysicalId; retrying logical zoom routing")
                        disablePhysicalPinForSession = true
                        sessionPinnedPhysicalId = null
                        createSession(camera, gen)
                    }
                    // Drop optional YUV analysis stream first so RAW / UHDR never fails
                    analysisReader != null -> {
                        Log.w(tag, "Session rejected with YUV analysis stream; retrying without it")
                        analysisDisabledForSession = true
                        runCatching { analysisReader?.close() }
                        analysisReader = null
                        createSession(camera, gen)
                    }
                    // Retry without RAW surface if HAL rejects combined JPEG+RAW stream
                    rawReader != null -> {
                        rawReader?.close()
                        rawReader = null
                        activeHasRawStream = false
                        createSession(camera, gen)
                    }
                    // Retry with standard JPEG if JPEG_R fails on a lens/session
                    activeIsUltraHdr -> {
                        Log.w(tag, "JPEG_R session rejected, falling back to standard JPEG")
                        activeIsUltraHdr = false
                        captureMode = CaptureMode.PHOTO
                        onModeFallback?.invoke(CaptureMode.PHOTO, "Ultra HDR rejected on this lens — using PHOTO")
                        val st = previewSurfaceTexture
                        val lens = activeLens
                        if (st != null && lens != null) {
                            bgHandler?.post { openLens(lens, st, previewBufferSize.height, previewBufferSize.width) }
                        }
                    }
                    else -> {
                        onError?.invoke("Camera2 session configuration failed.")
                    }
                }
            }
        }

        try {
            val active = activeLens
            val logicalPinId = when {
                disablePhysicalPinForSession || active == null -> null
                activeIsUltraHdr || activeHasRawStream -> null
                active.kind == LensKind.TELEPHOTO && !teleFallbackActive && !active.physicalCameraId.isNullOrBlank() -> active.physicalCameraId
                active.kind == LensKind.TELEPHOTO && teleFallbackActive -> resolvedLenses.firstOrNull { it.kind == LensKind.WIDE }?.physicalCameraId
                else -> null
            }
            val outputConfigs = surfaces.map { s ->
                OutputConfiguration(s).apply {
                    if (logicalPinId != null) {
                        runCatching { setPhysicalCameraId(logicalPinId) }
                    }
                }
            }
            sessionPinnedPhysicalId = logicalPinId
            if (logicalPinId != null) {
                Log.i(tag, "Routing logical ID ${camera.id} streams -> physical ID $logicalPinId (teleFallback=$teleFallbackActive)")
            }
            val sessionConfig = SessionConfiguration(
                SessionConfiguration.SESSION_REGULAR,
                outputConfigs,
                sessionExecutor,
                callback
            )
            camera.createCaptureSession(sessionConfig)
        } catch (t: Throwable) {
            Log.e(tag, "Session creation error", t)
            onError?.invoke("Session error: ${t.message}")
        }
    }

    fun applyRepeatingRequest() {
        val builder = previewRequestBuilder ?: return
        val session = captureSession ?: return
        configureRequestControls(builder, isStillCapture = false)
        runCatching {
            session.setRepeatingRequest(builder.build(), object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(
                    session: CameraCaptureSession,
                    request: CaptureRequest,
                    result: TotalCaptureResult
                ) {
                    result.get(CaptureResult.SENSOR_SENSITIVITY)?.let { lastObservedIso = it }
                    result.get(CaptureResult.SENSOR_EXPOSURE_TIME)?.let { lastObservedShutterNs = it }
                    result.get(CaptureResult.LENS_FOCUS_DISTANCE)?.let { if (it >= 0f) lastObservedFocusDist = it }
                    result.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID)?.let { phys ->
                        if (phys != lastActivePhysicalCameraId) {
                            lastActivePhysicalCameraId = phys
                            onActivePhysicalChanged?.invoke(phys)
                            Log.i(tag, "Active physical camera verified: id=$phys (zoom=${String.format(Locale.US, "%.2f", digitalZoomRatio)}x)")
                        }
                    }
                    evaluateSmartLensRouting()
                    runCatching { vendorKeyLuxIdx?.let { k -> result.get(k)?.let { lastLuxIdx = it } } }
                    runCatching { vendorKeyHdrTriggered?.let { k -> result.get(k)?.let { lastHdrTriggered = it.toInt() != 0 } } }
                    runCatching { vendorKeyThermalLevel?.let { k -> result.get(k)?.let { lastThermalLevel = it.toInt() } } }
                    runCatching { vendorKeyMfnrEnabled?.let { k -> result.get(k)?.let { lastMfnrEnabled = it.toInt() != 0 } } }
                    runCatching { vendorKeyBlinkDetected?.let { k -> result.get(k)?.let { lastBlinkDetected = it.toInt() != 0 } } }
                    val camId = activeLens?.cameraId
                    if (camId != null && vendorSnapshotLoggedForCam != camId) {
                        vendorSnapshotLoggedForCam = camId
                        Log.i(
                            tag,
                            "Moto vendor telemetry cam=$camId lux=${lastLuxIdx?.let { String.format(Locale.US, "%.1f", it) } ?: "n/a"} " +
                                "hdr=${lastHdrTriggered ?: "n/a"} therm=${lastThermalLevel ?: "n/a"} " +
                                "mfnr=${lastMfnrEnabled ?: "n/a"} blink=${lastBlinkDetected ?: "n/a"}"
                        )
                    }
                }
            }, bgHandler)
        }.onFailure {
            Log.w(tag, "setRepeatingRequest failed", it)
        }
    }

    fun setZoom(zoom: Float) {
        val chars = activeCharacteristics
        val range = chars?.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
        val minZ = range?.lower ?: 0.5f
        val maxZ = range?.upper ?: 20.0f
        digitalZoomRatio = zoom.coerceIn(minZ, maxZ)
        // If preview was pinned to physical ID 5 and user zoomed outside 3x range, reopen unpinned logical session
        val pinned = sessionPinnedPhysicalId
        val wideId = resolvedLenses.firstOrNull { it.kind == LensKind.WIDE }?.physicalCameraId
        val teleId = resolvedLenses.firstOrNull { it.kind == LensKind.TELEPHOTO }?.physicalCameraId
        if (pinned != null && ((pinned == teleId && digitalZoomRatio < 2.55f) || (pinned == wideId && digitalZoomRatio < 2.55f))) {
            val lens = activeLens
            val st = previewSurfaceTexture
            val cam = cameraDevice
            if (lens != null && st != null && cam != null) {
                disablePhysicalPinForSession = true
                sessionPinnedPhysicalId = null
                createSession(cam, openGeneration)
            }
        }
        applyRepeatingRequest()
        onZoomChanged?.invoke(digitalZoomRatio)
    }

    private fun evaluateSmartLensRouting() {
        val lens = activeLens ?: return
        if (lens.kind.isFront || isVideoRecording || burstActive || nightActive) return
        val nowMs = System.currentTimeMillis()
        val focusDiopters = lastObservedFocusDist
        val onTeleRange = digitalZoomRatio in 2.65f..6.5f && lens.kind == LensKind.TELEPHOTO

        if (onTeleRange) {
            val lowLight = lastObservedIso >= 2400 || (lastLuxIdx != null && lastLuxIdx!! >= 430f)
            val tooClose = focusDiopters >= 4.0f // 4.0 diopters = 25 cm
            val shouldFallback = lowLight || tooClose
            if (shouldFallback && !teleFallbackActive) {
                if (teleFallbackBadSinceMs == 0L) teleFallbackBadSinceMs = nowMs
                teleFallbackGoodSinceMs = 0L
                if (nowMs - teleFallbackBadSinceMs >= 1400L) {
                    val reason = if (tooClose) "3× under 25 cm — using main crop" else "3× low light — using main crop"
                    teleFallbackActive = true
                    teleFallbackReason = reason
                    Log.i(tag, "Telephoto fallback engaged: $reason (iso=$lastObservedIso, diopters=$focusDiopters)")
                    onLensRoutingNotice?.invoke(reason)
                    val cam = cameraDevice
                    if (cam != null && !disablePhysicalPinForSession) {
                        createSession(cam, openGeneration)
                    }
                }
            } else if (!shouldFallback && teleFallbackActive) {
                if (teleFallbackGoodSinceMs == 0L) teleFallbackGoodSinceMs = nowMs
                teleFallbackBadSinceMs = 0L
                if (nowMs - teleFallbackGoodSinceMs >= 3000L) {
                    teleFallbackActive = false
                    teleFallbackReason = null
                    Log.i(tag, "Telephoto fallback cleared — returning to physical 3× sensor")
                    onLensRoutingNotice?.invoke(null)
                    val cam = cameraDevice
                    if (cam != null && !disablePhysicalPinForSession) {
                        createSession(cam, openGeneration)
                    }
                }
            } else {
                teleFallbackBadSinceMs = 0L
                teleFallbackGoodSinceMs = 0L
            }
        } else if (digitalZoomRatio in 0.85f..1.35f && focusDiopters >= 5.5f && focusDistanceManual == null) {
            // Macro hint (< 18 cm) on main wide lens -> ultrawide macro gives closer sharp focus
            if (nowMs - lastMacroHintAtMs >= 8000L) {
                lastMacroHintAtMs = nowMs
                onLensRoutingNotice?.invoke("Macro (<18 cm) — tap 0.5× UW")
            }
        }
    }

    /**
     * Applies a center-crop matrix onto TextureView so 4:3 sensor frames never stretch
     * inside 4:5, 1:1, or 9:16 viewfinder aspect ratios on Edge 50 Ultra's 1.5K pOLED.
     */
    fun applyCenterCropTransform(textureView: TextureView) {
        if (!textureView.isAvailable) return
        val viewW = textureView.width.toFloat()
        val viewH = textureView.height.toFloat()
        if (viewW <= 0f || viewH <= 0f) return

        // Camera2 preview buffers on portrait phones arrive landscape (width > height)
        val bufW = previewBufferSize.height.toFloat()
        val bufH = previewBufferSize.width.toFloat()
        if (bufW <= 0f || bufH <= 0f) return

        val scale = max(viewW / bufW, viewH / bufH)
        if (!scale.isFinite() || scale <= 0f) return
        val sx = (bufW * scale) / viewW
        val sy = (bufH * scale) / viewH
        if (!sx.isFinite() || !sy.isFinite()) return
        val matrix = Matrix().apply {
            setScale(sx, sy, viewW * 0.5f, viewH * 0.5f)
        }
        runCatching { textureView.setTransform(matrix) }
    }

    /**
     * Computes the fraction (width, height) of the raw preview buffer visible inside
     * the active aspect-ratio frame on [textureView]. Compensates for TextureView.getBitmap()
     * ignoring View.setTransform(matrix) so AI framing, tracking, and AF stay aligned.
     */
    fun visibleBufferCropFractions(textureView: TextureView, aspectRatio: AspectRatioMode): Pair<Float, Float> {
        val viewW = textureView.width.toFloat()
        val viewH = textureView.height.toFloat()
        val bufW = previewBufferSize.height.toFloat()
        val bufH = previewBufferSize.width.toFloat()
        if (viewW <= 0f || viewH <= 0f || bufW <= 0f || bufH <= 0f) return 1f to 1f

        val scale = max(viewW / bufW, viewH / bufH)
        if (!scale.isFinite() || scale <= 0f) return 1f to 1f
        val visBufFracW = (viewW / (bufW * scale)).coerceIn(0.1f, 1f)
        val visBufFracH = (viewH / (bufH * scale)).coerceIn(0.1f, 1f)

        val targetAspect = aspectRatio.portraitAspect.coerceIn(0.5f, 1.5f)
        val containerAspect = viewW / viewH
        val cropFracW = if (containerAspect > targetAspect) {
            (targetAspect / containerAspect).coerceIn(0.1f, 1f)
        } else 1f
        val cropFracH = if (containerAspect > targetAspect) {
            1f
        } else {
            (containerAspect / targetAspect).coerceIn(0.1f, 1f)
        }

        return (visBufFracW * cropFracW).coerceIn(0.1f, 1f) to
            (visBufFracH * cropFracH).coerceIn(0.1f, 1f)
    }

    /**
     * Grabs a preview bitmap cropped strictly to the exact pixels visible inside the
     * active aspect-ratio framing rectangle (zero matte bleed, zero center-crop distortion).
     */
    fun captureVisiblePreviewBitmap(
        textureView: TextureView,
        maxEdge: Int = 360,
        aspectRatio: AspectRatioMode = AspectRatioMode.R4_5
    ): Bitmap? {
        if (!textureView.isAvailable) return null
        val bufW = previewBufferSize.height.coerceAtLeast(1)
        val bufH = previewBufferSize.width.coerceAtLeast(1)
        val rawScale = maxEdge.toFloat() / max(bufW, bufH).toFloat()
        val reqW = (bufW * rawScale * 1.25f).toInt().coerceIn(96, 540)
        val reqH = (bufH * rawScale * 1.25f).toInt().coerceIn(96, 720)
        val raw = runCatching { textureView.getBitmap(reqW, reqH) }.getOrNull() ?: return null
        val (fracW, fracH) = visibleBufferCropFractions(textureView, aspectRatio)
        if (fracW >= 0.985f && fracH >= 0.985f) return raw
        val cw = (raw.width * fracW).toInt().coerceIn(32, raw.width)
        val ch = (raw.height * fracH).toInt().coerceIn(32, raw.height)
        val x0 = ((raw.width - cw) / 2).coerceIn(0, raw.width - cw)
        val y0 = ((raw.height - ch) / 2).coerceIn(0, raw.height - ch)
        return try {
            val cropped = Bitmap.createBitmap(raw, x0, y0, cw, ch)
            if (cropped !== raw) raw.recycle()
            cropped
        } catch (_: Throwable) {
            raw
        }
    }

    /** Maps active-crop normalized (0..1) coords to raw sensor buffer normalized (0..1) coords. */
    fun mapCropNormToBufferNorm(
        textureView: TextureView,
        aspectRatio: AspectRatioMode,
        cropNormX: Float,
        cropNormY: Float
    ): Pair<Float, Float> {
        val (fracW, fracH) = visibleBufferCropFractions(textureView, aspectRatio)
        val bx = (0.5f + (cropNormX - 0.5f) * fracW).coerceIn(0f, 1f)
        val by = (0.5f + (cropNormY - 0.5f) * fracH).coerceIn(0f, 1f)
        return bx to by
    }

    /** Maps raw TextureView tap (0..1) coords to raw sensor buffer normalized (0..1) coords. */
    fun mapViewNormToBufferNorm(
        textureView: TextureView,
        viewNormX: Float,
        viewNormY: Float
    ): Pair<Float, Float> {
        val viewW = textureView.width.toFloat()
        val viewH = textureView.height.toFloat()
        val bufW = previewBufferSize.height.toFloat()
        val bufH = previewBufferSize.width.toFloat()
        if (viewW <= 0f || viewH <= 0f || bufW <= 0f || bufH <= 0f) return viewNormX to viewNormY
        val scale = max(viewW / bufW, viewH / bufH)
        if (!scale.isFinite() || scale <= 0f) return viewNormX to viewNormY
        val visW = (viewW / (bufW * scale)).coerceIn(0.1f, 1f)
        val visH = (viewH / (bufH * scale)).coerceIn(0.1f, 1f)
        return (0.5f + (viewNormX - 0.5f) * visW).coerceIn(0f, 1f) to
            (0.5f + (viewNormY - 0.5f) * visH).coerceIn(0f, 1f)
    }

    fun triggerTapToFocus(normX: Float, normY: Float) {
        val session = captureSession ?: return
        val builder = previewRequestBuilder ?: return
        val chars = activeCharacteristics ?: return
        val activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return
        val sensorOrient = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val isFront = activeLens?.kind?.isFront == true

        val nx = normX.coerceIn(0f, 1f)
        val ny = normY.coerceIn(0f, 1f)
        // Map portrait screen (nx, ny) into landscape sensor activeArray coordinates
        val sxNorm = AnalysisFrame.mapUprightToSensorX(nx, ny, sensorOrient, isFront)
        val syNorm = AnalysisFrame.mapUprightToSensorY(nx, ny, sensorOrient, isFront)

        val sensorX = (sxNorm.coerceIn(0f, 1f) * activeArray.width()).toInt()
        val sensorY = (syNorm.coerceIn(0f, 1f) * activeArray.height()).toInt()
        val halfW = (activeArray.width() * 0.08f).toInt().coerceAtLeast(80)
        val halfH = (activeArray.height() * 0.08f).toInt().coerceAtLeast(80)
        val rect = Rect(
            (sensorX - halfW).coerceAtLeast(0),
            (sensorY - halfH).coerceAtLeast(0),
            (sensorX + halfW).coerceAtMost(activeArray.width()),
            (sensorY + halfH).coerceAtMost(activeArray.height())
        )
        val region = MeteringRectangle(rect, MeteringRectangle.METERING_WEIGHT_MAX)

        builder.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(region))
        builder.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(region))
        builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO)
        builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)

        runCatching {
            session.capture(builder.build(), null, bgHandler)
            builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_IDLE)
            applyRepeatingRequest()
        }
    }

    fun capturePhoto(deviceRotationDeg: Int = 0, onComplete: (Result<CapturedFrame>) -> Unit) {
        val camera = cameraDevice
        val lens = activeLens
        val jSurface = jpegReader?.surface
        val session = captureSession
        if (camera == null || lens == null || jSurface == null || session == null) {
            onComplete(Result.failure(IllegalStateException("Camera is not ready")))
            return
        }

        val isUltraHdr = activeIsUltraHdr
        val useRaw = !isUltraHdr && rawEnabled && rawReader != null && lens.supportsRaw
        pendingRawImage?.close()
        pendingRawImage = null
        pendingCaptureCallback = onComplete
        pendingJpegBytes = null
        pendingRawBytes = null
        pendingCaptureResult = null
        pendingExpectRaw = useRaw
        pendingIsUltraHdr = isUltraHdr
        pendingLens = lens
        pendingCaptureZoom = digitalZoomRatio
        pendingOrientationDeg = computeJpegOrientation(lens, deviceRotationDeg)

        try {
            val wantsManual = (isoManual != null || shutterNsManual != null) && lens.supportsManualSensor
            val tryZsl = qualityMode == CaptureQualityMode.FAST &&
                cachedSupportsZsl &&
                !wantsManual &&
                !isUltraHdr &&
                !useRaw &&
                flashMode == FlashMode.OFF
            val builder = if (tryZsl) {
                runCatching {
                    camera.createCaptureRequest(CameraDevice.TEMPLATE_ZERO_SHUTTER_LAG)
                }.getOrElse {
                    camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
                }
            } else {
                camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
            }
            builder.addTarget(jSurface)
            if (useRaw) {
                rawReader?.surface?.let { builder.addTarget(it) }
            }
            builder.set(CaptureRequest.JPEG_QUALITY, 98.toByte())
            builder.set(CaptureRequest.JPEG_ORIENTATION, pendingOrientationDeg)
            configureRequestControls(builder, isStillCapture = true)
            if (tryZsl) {
                runCatching { builder.set(CaptureRequest.CONTROL_ENABLE_ZSL, true) }
            }
            session.capture(builder.build(), object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(
                    session: CameraCaptureSession,
                    request: CaptureRequest,
                    result: TotalCaptureResult
                ) {
                    pendingCaptureResult = result
                    result.get(CaptureResult.SENSOR_SENSITIVITY)?.let { lastObservedIso = it }
                    result.get(CaptureResult.SENSOR_EXPOSURE_TIME)?.let { lastObservedShutterNs = it }
                    result.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID)?.let { phys ->
                        lastActivePhysicalCameraId = phys
                        onActivePhysicalChanged?.invoke(phys)
                        Log.i(tag, "Still capture physical lens verified: id=$phys zoom=${String.format(Locale.US, "%.2f", pendingCaptureZoom)}x")
                    }
                    maybeWritePendingDng()
                    maybeFinalizeCapture()
                }
            }, bgHandler)
        } catch (t: Throwable) {
            pendingCaptureCallback = null
            onComplete(Result.failure(t))
        }
    }

    /**
     * Captures [frameCount] sequential long-exposure frames on the standard CameraCaptureSession
     * with OIS enabled and smart dark-scene exposure push (up to 1/4s, ISO up to real HAL max),
     * saving temporary JPEGs into cacheDir for multi-frame alignment & denoising in NightStackEngine.
     */
    fun captureNightStack(
        frameCount: Int = 6,
        deviceRotationDeg: Int = 0,
        onProgress: (captured: Int, total: Int) -> Unit,
        onComplete: (Result<NightStackResult>) -> Unit
    ) {
        val camera = cameraDevice
        val session = captureSession
        val lens = activeLens
        val jSurface = jpegReader?.surface
        if (camera == null || session == null || lens == null || jSurface == null) {
            onComplete(Result.failure(IllegalStateException("Camera is not ready")))
            return
        }
        if (burstActive || nightActive) {
            onComplete(Result.failure(IllegalStateException("Capture already running")))
            return
        }

        val handler = bgHandler ?: return onComplete(Result.failure(IllegalStateException("Camera thread unavailable")))
        handler.post {
            val subLens = effectiveSubLensForZoom(lens, digitalZoomRatio)
            val baseIso = lastObservedIso.coerceIn(subLens.isoMin, subLens.isoMax)
            val baseShutter = lastObservedShutterNs.coerceIn(subLens.exposureMinNs, subLens.exposureMaxNs)
            val maxHandheldNs = if (subLens.supportsOis || lens.supportsOis) 250_000_000L else 200_000_000L
            val capShutterNs = maxHandheldNs.coerceAtMost(subLens.exposureMaxNs)

            val useManual = lens.supportsManualSensor
            val targetShutterNs: Long
            val targetIso: Int
            if (isoManual != null || shutterNsManual != null) {
                targetShutterNs = (shutterNsManual ?: baseShutter).coerceIn(subLens.exposureMinNs, subLens.exposureMaxNs)
                targetIso = (isoManual ?: baseIso).coerceIn(subLens.isoMin, subLens.isoMax)
            } else {
                val isDark = baseIso >= 600 || baseShutter >= 25_000_000L
                val isVeryDark = baseIso >= 2400 || baseShutter >= 50_000_000L
                targetShutterNs = when {
                    isVeryDark -> capShutterNs
                    isDark -> (capShutterNs * 3L / 4L).coerceAtLeast(baseShutter).coerceAtMost(capShutterNs)
                    else -> maxOf(baseShutter, 33_333_333L).coerceAtMost(capShutterNs)
                }
                val boost = when {
                    isVeryDark -> 3.5
                    isDark -> 2.2
                    else -> 1.0
                }
                val computedIso = (baseIso.toDouble() * (baseShutter.toDouble() / targetShutterNs.toDouble()) * boost).toInt()
                targetIso = computedIso.coerceIn(subLens.isoMin, subLens.isoMax)
            }

            nightActive = true
            nightTargetCount = frameCount.coerceIn(2, 8)
            nightCapturedCount = 0
            nightFramePaths.clear()
            nightTargetIso = targetIso
            nightTargetShutterNs = targetShutterNs
            nightUseManualExposure = useManual
            nightOrientationDeg = computeJpegOrientation(lens, deviceRotationDeg)
            nightZoom = digitalZoomRatio
            nightLens = lens
            nightOnProgress = onProgress
            nightOnComplete = onComplete
            seqEvOffsets = intArrayOf()
            seqTagLabel = "NIGHT"
            seqIsNightMode = true

            val tmpDir = File(context.cacheDir, "night_tmp/${System.currentTimeMillis()}").apply { mkdirs() }
            nightTempDir = tmpDir

            Log.i(tag, "Starting Night Stack ${nightTargetCount}x on ${lens.kind.shortSpec}: ISO $nightTargetIso, ${Edge50UltraProfile.formatShutter(nightTargetShutterNs)} (base ISO $baseIso, ${Edge50UltraProfile.formatShutter(baseShutter)})")
            submitNextNightFrame()
        }
    }

    /**
     * Advanced #1: Captures 3 exposure-bracketed frames (-2 EV, 0 EV, +2 EV clamped to HAL range)
     * with locked white balance and focus for ghost-free Mertens HDR merge.
     */
    fun captureExposureBracket(
        deviceRotationDeg: Int = 0,
        onProgress: (captured: Int, total: Int) -> Unit,
        onComplete: (Result<NightStackResult>) -> Unit
    ) {
        val camera = cameraDevice
        val session = captureSession
        val lens = activeLens
        val jSurface = jpegReader?.surface
        if (camera == null || session == null || lens == null || jSurface == null) {
            onComplete(Result.failure(IllegalStateException("Camera is not ready")))
            return
        }
        if (burstActive || nightActive) {
            onComplete(Result.failure(IllegalStateException("Capture already running")))
            return
        }
        val handler = bgHandler ?: return onComplete(Result.failure(IllegalStateException("Camera thread unavailable")))
        handler.post {
            val step = lens.evStep.coerceAtLeast(0.16f)
            val twoStops = (2.0f / step).toInt().coerceAtLeast(2)
            val lowEv = (evSteps - twoStops).coerceIn(lens.evMin, lens.evMax)
            val midEv = evSteps.coerceIn(lens.evMin, lens.evMax)
            val highEv = (evSteps + twoStops).coerceIn(lens.evMin, lens.evMax)

            nightActive = true
            nightTargetCount = 3
            nightCapturedCount = 0
            nightFramePaths.clear()
            nightTargetIso = lastObservedIso.coerceIn(lens.isoMin, lens.isoMax)
            nightTargetShutterNs = lastObservedShutterNs.coerceIn(lens.exposureMinNs, lens.exposureMaxNs)
            nightUseManualExposure = false
            nightOrientationDeg = computeJpegOrientation(lens, deviceRotationDeg)
            nightZoom = digitalZoomRatio
            nightLens = lens
            nightOnProgress = onProgress
            nightOnComplete = onComplete
            seqEvOffsets = intArrayOf(lowEv, midEv, highEv)
            seqTagLabel = "BRKT-HDR"
            seqIsNightMode = false
            burstLockedFocusDist = if (lens.minFocusDistance > 0f) lastObservedFocusDist.coerceIn(0f, lens.minFocusDistance) else null

            nightTempDir = File(context.cacheDir, "bracket_tmp/${System.currentTimeMillis()}").apply { mkdirs() }
            Log.i(tag, "Starting Exposure Bracket HDR: EV steps [${seqEvOffsets.joinToString()}]")
            submitNextNightFrame()
        }
    }

    /**
     * Advanced #3 / #2: Captures [frameCount] aligned frames with AE/AWB/AF locked
     * for Multi-Frame Super-Resolution Zoom (or RAW-assisted merge fallback).
     */
    fun captureLockedSequence(
        frameCount: Int = 4,
        tagLabel: String = "MF-SR",
        deviceRotationDeg: Int = 0,
        onProgress: (captured: Int, total: Int) -> Unit,
        onComplete: (Result<NightStackResult>) -> Unit
    ) {
        val camera = cameraDevice
        val session = captureSession
        val lens = activeLens
        val jSurface = jpegReader?.surface
        if (camera == null || session == null || lens == null || jSurface == null) {
            onComplete(Result.failure(IllegalStateException("Camera is not ready")))
            return
        }
        if (burstActive || nightActive) {
            onComplete(Result.failure(IllegalStateException("Capture already running")))
            return
        }
        val handler = bgHandler ?: return onComplete(Result.failure(IllegalStateException("Camera thread unavailable")))
        handler.post {
            nightActive = true
            nightTargetCount = frameCount.coerceIn(2, 6)
            nightCapturedCount = 0
            nightFramePaths.clear()
            nightTargetIso = (isoManual ?: lastObservedIso).coerceIn(lens.isoMin, lens.isoMax)
            nightTargetShutterNs = (shutterNsManual ?: lastObservedShutterNs).coerceIn(lens.exposureMinNs, lens.exposureMaxNs)
            nightUseManualExposure = lens.supportsManualSensor && (isoManual != null || shutterNsManual != null)
            nightOrientationDeg = computeJpegOrientation(lens, deviceRotationDeg)
            nightZoom = digitalZoomRatio
            nightLens = lens
            nightOnProgress = onProgress
            nightOnComplete = onComplete
            seqEvOffsets = intArrayOf()
            seqTagLabel = tagLabel
            seqIsNightMode = false
            burstLockedFocusDist = if (lens.minFocusDistance > 0f) lastObservedFocusDist.coerceIn(0f, lens.minFocusDistance) else null

            nightTempDir = File(context.cacheDir, "seq_tmp/${System.currentTimeMillis()}").apply { mkdirs() }
            submitNextNightFrame()
        }
    }

    private fun submitNextNightFrame() {
        if (!nightActive) return
        if (nightCapturedCount >= nightTargetCount) {
            finalizeNightStack()
            return
        }
        val camera = cameraDevice
        val session = captureSession
        val lens = nightLens
        val jSurface = jpegReader?.surface
        val chars = activeCharacteristics
        if (camera == null || session == null || lens == null || jSurface == null || chars == null) {
            finalizeNightStack()
            return
        }

        try {
            val builder = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
            builder.addTarget(jSurface)
            builder.set(CaptureRequest.JPEG_QUALITY, 97.toByte())
            builder.set(CaptureRequest.JPEG_ORIENTATION, nightOrientationDeg)
            builder.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)

            val zoomRange = chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            if (zoomRange != null) {
                builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, nightZoom.coerceIn(zoomRange.lower, zoomRange.upper))
            }

            // Exposure mode: Bracket EV offsets | Night manual long exposure | Locked AE sequence
            when {
                seqEvOffsets.isNotEmpty() -> {
                    val idx = nightCapturedCount.coerceIn(0, seqEvOffsets.lastIndex)
                    builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
                    builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, seqEvOffsets[idx])
                    builder.set(CaptureRequest.CONTROL_AE_LOCK, false)
                    builder.set(CaptureRequest.CONTROL_AWB_LOCK, true)
                }
                nightUseManualExposure -> {
                    builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
                    builder.set(CaptureRequest.SENSOR_SENSITIVITY, nightTargetIso)
                    builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, nightTargetShutterNs)
                    val frameDurationNs = maxOf(nightTargetShutterNs + 5_000_000L, 33_333_333L)
                    runCatching { builder.set(CaptureRequest.SENSOR_FRAME_DURATION, frameDurationNs) }
                    builder.set(CaptureRequest.CONTROL_AWB_LOCK, true)
                }
                else -> {
                    builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
                    builder.set(
                        CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,
                        if (seqIsNightMode) lens.evMax else evSteps.coerceIn(lens.evMin, lens.evMax)
                    )
                    builder.set(CaptureRequest.CONTROL_AE_LOCK, !seqIsNightMode)
                    builder.set(CaptureRequest.CONTROL_AWB_LOCK, true)
                }
            }

            // Always turn flash off for multi-frame stacking / bracketing
            builder.set(CaptureRequest.FLASH_MODE, CameraMetadata.FLASH_MODE_OFF)

            // Disable ZSL for fresh bracket/long-exposure frames
            val hasZsl = chars.availableCaptureRequestKeys.any { it.name == CaptureRequest.CONTROL_ENABLE_ZSL.name }
            if (hasZsl) {
                runCatching { builder.set(CaptureRequest.CONTROL_ENABLE_ZSL, false) }
            }

            // Keep white balance, focus, and OIS consistent across all stacked frames
            val awbMode = when (wbPreset) {
                WhiteBalancePreset.AUTO -> CameraMetadata.CONTROL_AWB_MODE_AUTO
                WhiteBalancePreset.DAYLIGHT -> CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT
                WhiteBalancePreset.CLOUDY -> CameraMetadata.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT
                WhiteBalancePreset.TUNGSTEN -> CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT
                WhiteBalancePreset.FLUORESCENT -> CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT
                WhiteBalancePreset.SHADE -> CameraMetadata.CONTROL_AWB_MODE_SHADE
            }
            builder.set(CaptureRequest.CONTROL_AWB_MODE, awbMode)
            val lockedMfd = focusDistanceManual ?: if (!seqIsNightMode) burstLockedFocusDist else null
            if (lockedMfd != null && lens.minFocusDistance > 0f) {
                builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
                builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, lockedMfd.coerceIn(0f, lens.minFocusDistance))
            } else {
                val afModes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: IntArray(0)
                if (afModes.contains(CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)) {
                    builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                }
            }
            if (lens.supportsOis) {
                builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)
            }

            // High-quality NR + minimal pre-stack edge sharpening (prevents amplifying grain before merging)
            val nrModes = chars.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES) ?: IntArray(0)
            if (nrModes.contains(CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY)) {
                builder.set(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY)
            }
            val edgeModes = chars.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES) ?: IntArray(0)
            when {
                edgeModes.contains(CameraMetadata.EDGE_MODE_FAST) -> builder.set(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_FAST)
                edgeModes.contains(CameraMetadata.EDGE_MODE_OFF) -> builder.set(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_OFF)
            }
            val caModes = chars.get(CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_ABERRATION_MODES) ?: IntArray(0)
            if (caModes.contains(CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY)) {
                builder.set(CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE, CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY)
            }
            val shadeModes = chars.get(CameraCharacteristics.SHADING_AVAILABLE_MODES) ?: IntArray(0)
            if (shadeModes.contains(CameraMetadata.SHADING_MODE_HIGH_QUALITY)) {
                builder.set(CaptureRequest.SHADING_MODE, CameraMetadata.SHADING_MODE_HIGH_QUALITY)
            }
            val hpModes = chars.get(CameraCharacteristics.HOT_PIXEL_AVAILABLE_HOT_PIXEL_MODES) ?: IntArray(0)
            if (hpModes.contains(CameraMetadata.HOT_PIXEL_MODE_HIGH_QUALITY)) {
                builder.set(CaptureRequest.HOT_PIXEL_MODE, CameraMetadata.HOT_PIXEL_MODE_HIGH_QUALITY)
            }

            session.capture(builder.build(), object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(
                    session: CameraCaptureSession,
                    request: CaptureRequest,
                    result: TotalCaptureResult
                ) {
                    result.get(CaptureResult.SENSOR_SENSITIVITY)?.let { if (it > 0) nightTargetIso = it }
                    result.get(CaptureResult.SENSOR_EXPOSURE_TIME)?.let { if (it > 0L) nightTargetShutterNs = it }
                }
            }, bgHandler)

            nightTimeoutRunnable?.let { bgHandler?.removeCallbacks(it) }
            val timeoutMs = maxOf(3200L, (nightTargetShutterNs / 1_000_000L) * 4L + 1600L)
            val timeout = Runnable {
                if (nightActive) {
                    Log.w(tag, "Sequence frame ${nightCapturedCount + 1}/$nightTargetCount timed out; finalizing with $nightCapturedCount frame(s)")
                    finalizeNightStack()
                }
            }
            nightTimeoutRunnable = timeout
            bgHandler?.postDelayed(timeout, timeoutMs)
        } catch (t: Throwable) {
            Log.e(tag, "Sequence frame submit failed", t)
            finalizeNightStack()
        }
    }

    private fun handleNightFrame(bytes: ByteArray) {
        if (!nightActive) return
        nightTimeoutRunnable?.let { bgHandler?.removeCallbacks(it) }
        nightTimeoutRunnable = null

        nightCapturedCount++
        val tmpDir = nightTempDir
        if (tmpDir != null) {
            val file = File(tmpDir, "seq_${nightCapturedCount}.jpg")
            runCatching { file.writeBytes(bytes) }.onSuccess {
                nightFramePaths.add(file.absolutePath)
            }.onFailure {
                Log.w(tag, "Failed writing sequence frame $nightCapturedCount", it)
            }
        }
        nightOnProgress?.invoke(nightCapturedCount, nightTargetCount)

        if (nightCapturedCount >= nightTargetCount) {
            finalizeNightStack()
        } else {
            submitNextNightFrame()
        }
    }

    private fun finalizeNightStack() {
        nightTimeoutRunnable?.let { bgHandler?.removeCallbacks(it) }
        nightTimeoutRunnable = null
        nightActive = false
        burstLockedFocusDist = null

        val callback = nightOnComplete
        val lens = nightLens
        val tmpDir = nightTempDir
        val paths = nightFramePaths.toList()
        val iso = nightTargetIso
        val shutterLabel = Edge50UltraProfile.formatShutter(nightTargetShutterNs)
        val zoom = nightZoom
        val isNight = seqIsNightMode
        val tagLbl = seqTagLabel

        nightOnComplete = null
        nightOnProgress = null
        nightFramePaths.clear()
        nightTempDir = null
        seqEvOffsets = intArrayOf()

        // Restore live preview stream promptly
        applyRepeatingRequest()

        if (callback == null) {
            tmpDir?.deleteRecursively()
            return
        }
        if (paths.isEmpty() || lens == null || tmpDir == null) {
            tmpDir?.deleteRecursively()
            callback(Result.failure(IllegalStateException("No frames captured")))
            return
        }

        val evVal = evSteps * lens.evStep
        val eqMm = Edge50UltraProfile.equivalentFocalMm(zoom, lens.kind.isFront)
        val specs = ShotExifSpecs(
            deviceLabel = if (Edge50UltraProfile.isEdge50UltraDevice()) "EDGE 50 ULTRA" else (Build.MODEL ?: "ANDROID").uppercase().take(16),
            lensName = when {
                lens.kind.isFront -> "SELFIE AF"
                zoom <= 0.6f -> "UW 122°"
                zoom >= 2.7f -> "PERI 3×"
                else -> "OV50H"
            },
            focalEqMm = eqMm,
            aperture = when {
                lens.kind.isFront -> "f/1.9"
                zoom <= 0.6f -> "f/2.0"
                zoom >= 2.7f -> "f/2.4"
                else -> "f/1.6"
            },
            shutterLabel = shutterLabel,
            iso = iso,
            evLabel = String.format(Locale.US, "EV %+.1f", evVal),
            captureTimeMillis = System.currentTimeMillis(),
            isRawCaptured = false,
            isImported = false,
            isUltraHdr = false,
            isNightVision = isNight,
            qualityMode = qualityMode.label,
            captureTag = tagLbl
        )

        callback(
            Result.success(
                NightStackResult(
                    framePaths = paths,
                    tempDir = tmpDir,
                    specs = specs,
                    iso = iso,
                    shutterLabel = shutterLabel
                )
            )
        )
    }

    /**
     * Captures a burst of [totalCount] JPEG frames in HAL-friendly chunks of 4,
     * scores tiny downscaled preview copies as they arrive, and retains ONLY the
     * top [maxKeep] (default 5) full-size JPEGs on disk to prevent OOM even at 50 frames.
     */
    fun captureBurst(
        totalCount: Int,
        maxKeep: Int = 5,
        deviceRotationDeg: Int = 0,
        onProgress: (captured: Int, total: Int, kept: Int) -> Unit,
        onComplete: (Result<BurstResult>) -> Unit
    ) {
        val camera = cameraDevice
        val session = captureSession
        val lens = activeLens
        val jSurface = jpegReader?.surface
        if (camera == null || session == null || lens == null || jSurface == null) {
            onComplete(Result.failure(IllegalStateException("Camera is not ready")))
            return
        }
        if (burstActive || nightActive) {
            onComplete(Result.failure(IllegalStateException("Capture already running")))
            return
        }

        val handler = bgHandler ?: return onComplete(Result.failure(IllegalStateException("Camera thread unavailable")))
        handler.post {
            burstGeneration++
            burstActive = true
            burstLockActive = true
            burstAwaitingFinalize = false
            burstPendingIo = 0
            burstKeptCount = 0
            burstLockedFocusDist = if (lens.minFocusDistance > 0f) {
                lastObservedFocusDist.coerceIn(0f, lens.minFocusDistance)
            } else null
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
            val memInfo = android.app.ActivityManager.MemoryInfo()
            am?.getMemoryInfo(memInfo)
            val availBytes = memInfo.availMem.takeIf { it > 0L } ?: (512L * 1024L * 1024L)
            val approxFrameBytes = if (activeHasRawStream) 28L * 1024L * 1024L else 8L * 1024L * 1024L
            val memCap = computeMemorySafeBurstLimit(
                requested = totalCount,
                isRaw = activeHasRawStream,
                availableMemBytes = availBytes,
                approxFrameBytes = approxFrameBytes
            )
            burstTotalRequested = memCap
            burstTotalCaptured = 0
            burstChunkExpected = 0
            burstChunkReceived = 0
            burstMaxKeep = maxKeep.coerceIn(1, 5)
            if (memCap < totalCount) {
                Log.w(tag, "BURST memory cap: req=$totalCount -> capped=$memCap (avail=${availBytes / (1024 * 1024)}MB, raw=$activeHasRawStream)")
            }
            synchronized(burstTopLock) {
                burstTopList.forEach { it.tempFile.delete() }
                burstTopList.clear()
            }
            burstScorer.reset()
            burstOrientationDeg = computeJpegOrientation(lens, deviceRotationDeg)
            burstZoom = digitalZoomRatio
            burstLens = lens
            burstOnProgress = onProgress
            burstOnComplete = onComplete
            burstStartNs = System.nanoTime()
            burstFirstImageNs = 0L
            burstLastImageNs = 0L
            burstTotalScoreMs = 0L
            burstTotalWriteMs = 0L
            Log.i(tag, "BURST start: req=$burstTotalRequested keep=$burstMaxKeep zoom=${String.format(Locale.US, "%.2f", burstZoom)}x raw=$activeHasRawStream")

            val tmpDir = File(context.cacheDir, "burst_tmp/${System.currentTimeMillis()}").apply { mkdirs() }
            burstTempDir = tmpDir

            submitNextBurstChunk()
        }
    }

    private fun submitNextBurstChunk() {
        if (!burstActive) return
        val remaining = burstTotalRequested - burstTotalCaptured
        if (remaining <= 0) {
            requestFinalizeBurst()
            return
        }
        val camera = cameraDevice
        val session = captureSession
        val jSurface = jpegReader?.surface
        if (camera == null || session == null || jSurface == null) {
            requestFinalizeBurst()
            return
        }

        // Fire up to 10 frames in a single pipelined captureBurst (zero stop-wait gap on 10-frame bursts!)
        val chunkSize = remaining.coerceAtMost(10)
        burstChunkExpected = chunkSize
        burstChunkReceived = 0

        try {
            val requests = (0 until chunkSize).map {
                camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(jSurface)
                    set(CaptureRequest.JPEG_QUALITY, 92.toByte())
                    set(CaptureRequest.JPEG_ORIENTATION, burstOrientationDeg)
                    configureRequestControls(this, isStillCapture = true)
                    // Avoid blocking burst cadence on flash re-metering
                    if (flashMode == FlashMode.OFF || flashMode == FlashMode.TORCH) {
                        set(CaptureRequest.FLASH_MODE, if (flashMode == FlashMode.TORCH) CameraMetadata.FLASH_MODE_TORCH else CameraMetadata.FLASH_MODE_OFF)
                    }
                }.build()
            }

            session.captureBurst(requests, object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(
                    session: CameraCaptureSession,
                    request: CaptureRequest,
                    result: TotalCaptureResult
                ) {
                    result.get(CaptureResult.SENSOR_SENSITIVITY)?.let { lastObservedIso = it }
                    result.get(CaptureResult.SENSOR_EXPOSURE_TIME)?.let { lastObservedShutterNs = it }
                }
            }, bgHandler)

            // Safety timeout scales smoothly with chunk size so burst never hangs
            burstTimeoutRunnable?.let { bgHandler?.removeCallbacks(it) }
            val timeout = Runnable {
                if (burstActive && burstChunkReceived < burstChunkExpected) {
                    Log.w(tag, "Burst chunk timed out ($burstChunkReceived/$burstChunkExpected), advancing")
                    burstTotalRequested = burstTotalCaptured
                    requestFinalizeBurst()
                }
            }
            burstTimeoutRunnable = timeout
            bgHandler?.postDelayed(timeout, 3000L + chunkSize * 650L)
        } catch (t: Throwable) {
            Log.e(tag, "Burst chunk failed", t)
            requestFinalizeBurst()
        }
    }

    private fun handleBurstFrame(bytes: ByteArray) {
        if (!burstActive) return
        val imgNs = System.nanoTime()
        if (burstFirstImageNs == 0L) burstFirstImageNs = imgNs
        val deltaPrevMs = if (burstLastImageNs > 0L) (imgNs - burstLastImageNs) / 1_000_000L else (imgNs - burstStartNs) / 1_000_000L
        burstLastImageNs = imgNs
        burstTotalCaptured++
        burstChunkReceived++
        val frameIndex = burstTotalCaptured
        val totalReq = burstTotalRequested
        val myGen = burstGeneration
        val tmpDir = burstTempDir
        val maxKeep = burstMaxKeep
        val isoSnap = lastObservedIso
        val shutterSnap = Edge50UltraProfile.formatShutter(lastObservedShutterNs)
        Log.d(tag, "BURST frame $frameIndex/$totalReq arrived (+${deltaPrevMs}ms, ${(imgNs - burstStartNs) / 1_000_000L}ms total, ${bytes.size / 1024}KB)")

        burstPendingIo++
        burstOnProgress?.invoke(frameIndex, totalReq, burstKeptCount)

        // Offload preview decode + Laplacian score + disk write off Camera2 callback thread
        burstIoExecutor.execute {
            var scoreMs = 0L
            var writeMs = 0L
            try {
                if (myGen == burstGeneration && tmpDir != null) {
                    val tScore = System.nanoTime()
                    val score = burstScorer.scoreJpegBytes(bytes)
                    scoreMs = (System.nanoTime() - tScore) / 1_000_000L
                    var kept = false
                    var written = false
                    synchronized(burstTopLock) {
                        val lowest = burstTopList.minByOrNull { it.score.totalScore }
                        kept = burstTopList.size < maxKeep ||
                            (lowest != null && score.totalScore > lowest.score.totalScore)
                    }

                    if (kept) {
                        val tWrite = System.nanoTime()
                        val file = File(tmpDir, "cand_$frameIndex.jpg")
                        runCatching { file.writeBytes(bytes) }.onSuccess {
                            written = true
                            writeMs = (System.nanoTime() - tWrite) / 1_000_000L
                            synchronized(burstTopLock) {
                                if (myGen == burstGeneration) {
                                    burstTopList.add(
                                        BurstCandidate(
                                            tempFile = file,
                                            score = score,
                                            iso = isoSnap,
                                            shutterLabel = shutterSnap
                                        )
                                    )
                                    if (burstTopList.size > maxKeep) {
                                        val worst = burstTopList.minByOrNull { it.score.totalScore }
                                        if (worst != null) {
                                            burstTopList.remove(worst)
                                            worst.tempFile.delete()
                                        }
                                    }
                                    burstKeptCount = burstTopList.size
                                } else {
                                    file.delete()
                                }
                            }
                        }
                    }
                    Log.d(tag, "BURST io #$frameIndex score=${score.totalScore.toInt()} (${scoreMs}ms) write=${if (written) "${writeMs}ms" else "skip"}")
                }
            } finally {
                bgHandler?.post {
                    if (myGen != burstGeneration) return@post
                    burstTotalScoreMs += scoreMs
                    burstTotalWriteMs += writeMs
                    burstPendingIo = (burstPendingIo - 1).coerceAtLeast(0)
                    burstOnProgress?.invoke(burstTotalCaptured, burstTotalRequested, burstKeptCount)
                    if (burstAwaitingFinalize && burstPendingIo == 0) {
                        finalizeBurstNow()
                    }
                }
            }
        }

        if (burstChunkReceived >= burstChunkExpected) {
            burstTimeoutRunnable?.let { bgHandler?.removeCallbacks(it) }
            if (burstTotalCaptured >= burstTotalRequested) {
                requestFinalizeBurst()
            } else {
                submitNextBurstChunk()
            }
        }
    }

    private fun requestFinalizeBurst() {
        burstTimeoutRunnable?.let { bgHandler?.removeCallbacks(it) }
        burstTimeoutRunnable = null
        burstActive = false
        burstLockActive = false
        burstLockedFocusDist = null
        applyRepeatingRequest()
        if (burstPendingIo <= 0) {
            finalizeBurstNow()
        } else {
            burstAwaitingFinalize = true
        }
    }

    private fun finalizeBurstNow() {
        burstAwaitingFinalize = false
        burstActive = false
        burstLockActive = false
        burstLockedFocusDist = null

        val callback = burstOnComplete
        val lens = burstLens
        burstOnComplete = null
        burstOnProgress = null

        val sorted = synchronized(burstTopLock) {
            val copy = burstTopList.sortedByDescending { it.score.totalScore }
            burstTopList.clear()
            copy
        }
        if (callback == null) return
        if (sorted.isEmpty() || lens == null) {
            burstTempDir?.deleteRecursively()
            burstTempDir = null
            callback(Result.failure(IllegalStateException("No burst frames captured")))
            return
        }
        val totalMs = if (burstStartNs > 0L) (System.nanoTime() - burstStartNs) / 1_000_000L else 0L
        val firstMs = if (burstFirstImageNs > 0L && burstStartNs > 0L) (burstFirstImageNs - burstStartNs) / 1_000_000L else 0L
        val spanMs = if (burstLastImageNs > burstFirstImageNs) (burstLastImageNs - burstFirstImageNs) / 1_000_000L else 0L
        Log.i(tag, "BURST done: $burstTotalCaptured/$burstTotalRequested kept=${sorted.size} first=${firstMs}ms span=${spanMs}ms total=${totalMs}ms scoreSum=${burstTotalScoreMs}ms writeSum=${burstTotalWriteMs}ms")
        val best = sorted.first()
        val evVal = evSteps * lens.evStep
        val eqMm = Edge50UltraProfile.equivalentFocalMm(burstZoom, lens.kind.isFront)
        val specs = ShotExifSpecs(
            deviceLabel = if (Edge50UltraProfile.isEdge50UltraDevice()) "EDGE 50 ULTRA" else (Build.MODEL ?: "ANDROID").uppercase().take(16),
            lensName = when {
                lens.kind.isFront -> "SELFIE AF"
                burstZoom <= 0.6f -> "UW 122°"
                burstZoom >= 2.7f -> "PERI 3×"
                else -> "OV50H"
            },
            focalEqMm = eqMm,
            aperture = when {
                lens.kind.isFront -> "f/1.9"
                burstZoom <= 0.6f -> "f/2.0"
                burstZoom >= 2.7f -> "f/2.4"
                else -> "f/1.6"
            },
            shutterLabel = best.shutterLabel,
            iso = best.iso,
            evLabel = String.format(Locale.US, "EV %+.1f", evVal),
            captureTimeMillis = System.currentTimeMillis(),
            isRawCaptured = false,
            isImported = false,
            qualityMode = qualityMode.label
        )

        callback(
            Result.success(
                BurstResult(
                    topCandidates = sorted,
                    totalRequested = burstTotalRequested,
                    totalCaptured = burstTotalCaptured,
                    specs = specs
                )
            )
        )
        burstTempDir = null
    }

    private fun maybeWritePendingDng() {
        val img = pendingRawImage ?: return
        val res = pendingCaptureResult ?: return
        val ch = activeCharacteristics ?: return
        pendingRawImage = null
        try {
            val out = ByteArrayOutputStream()
            val exifOrient = when (pendingOrientationDeg) {
                90 -> ExifInterface.ORIENTATION_ROTATE_90
                180 -> ExifInterface.ORIENTATION_ROTATE_180
                270 -> ExifInterface.ORIENTATION_ROTATE_270
                else -> ExifInterface.ORIENTATION_NORMAL
            }
            DngCreator(ch, res).use { creator ->
                creator.setOrientation(exifOrient)
                creator.writeImage(out, img)
            }
            pendingRawBytes = out.toByteArray()
        } catch (t: Throwable) {
            Log.w(tag, "DNG write failed", t)
            pendingRawBytes = ByteArray(0)
        } finally {
            img.close()
        }
    }

    private fun maybeFinalizeCapture() {
        val callback = pendingCaptureCallback ?: return
        val jpeg = pendingJpegBytes ?: return
        val lens = pendingLens ?: return
        if (pendingExpectRaw && (pendingRawBytes == null || pendingCaptureResult == null)) return

        pendingCaptureCallback = null
        val raw = pendingRawBytes?.takeIf { it.isNotEmpty() }
        val res = pendingCaptureResult
        val iso = res?.get(CaptureResult.SENSOR_SENSITIVITY) ?: isoManual ?: lastObservedIso
        val expNs = res?.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: shutterNsManual ?: lastObservedShutterNs
        val evVal = evSteps * lens.evStep
        val eqMm = Edge50UltraProfile.equivalentFocalMm(pendingCaptureZoom, lens.kind.isFront)

        val specs = ShotExifSpecs(
            deviceLabel = if (Edge50UltraProfile.isEdge50UltraDevice()) "EDGE 50 ULTRA" else (Build.MODEL ?: "ANDROID").uppercase().take(16),
            lensName = when {
                lens.kind.isFront -> "SELFIE AF"
                pendingCaptureZoom <= 0.6f -> "UW 122°"
                pendingCaptureZoom >= 2.7f -> "PERI 3×"
                else -> "OV50H"
            },
            focalEqMm = eqMm,
            aperture = when {
                lens.kind.isFront -> "f/1.9"
                pendingCaptureZoom <= 0.6f -> "f/2.0"
                pendingCaptureZoom >= 2.7f -> "f/2.4"
                else -> "f/1.6"
            },
            shutterLabel = Edge50UltraProfile.formatShutter(expNs),
            iso = iso,
            evLabel = String.format(Locale.US, "EV %+.1f", evVal),
            captureTimeMillis = System.currentTimeMillis(),
            isRawCaptured = raw != null,
            isImported = false,
            isUltraHdr = pendingIsUltraHdr,
            isNightVision = false,
            qualityMode = qualityMode.label
        )

        callback(
            Result.success(
                CapturedFrame(
                    jpegBytes = jpeg,
                    rawDngBytes = raw,
                    specs = specs,
                    orientationDeg = 0 // JPEG_ORIENTATION already set via CaptureRequest
                )
            )
        )
    }

    private fun configureRequestControls(builder: CaptureRequest.Builder, isStillCapture: Boolean) {
        val lens = activeLens ?: return
        val subLens = effectiveSubLensForZoom(lens, digitalZoomRatio)

        // Optical / logical zoom ratio (API 30+)
        val zoomRange = cachedZoomRange
        if (zoomRange != null) {
            val z = digitalZoomRatio.coerceIn(zoomRange.lower, zoomRange.upper)
            builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, z)
        }

        // Manual ISO / Shutter vs Auto Exposure (clamped to active physical sub-camera limits)
        val wantsManual = (isoManual != null || shutterNsManual != null) && lens.supportsManualSensor
        if (wantsManual) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            val iso = (isoManual ?: lastObservedIso).coerceIn(subLens.isoMin, subLens.isoMax)
            val exp = (shutterNsManual ?: lastObservedShutterNs).coerceIn(subLens.exposureMinNs, subLens.exposureMaxNs)
            builder.set(CaptureRequest.SENSOR_SENSITIVITY, iso)
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, exp)
        } else {
            val aeMode = when (flashMode) {
                FlashMode.ON -> CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH
                FlashMode.AUTO -> CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH
                FlashMode.OFF, FlashMode.TORCH -> CameraMetadata.CONTROL_AE_MODE_ON
            }
            builder.set(CaptureRequest.CONTROL_AE_MODE, aeMode)
            val clampedEv = evSteps.coerceIn(lens.evMin, lens.evMax)
            builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, clampedEv)
        }

        // Flash / Torch
        if (flashMode == FlashMode.TORCH) {
            builder.set(CaptureRequest.FLASH_MODE, CameraMetadata.FLASH_MODE_TORCH)
        } else if (isStillCapture && flashMode == FlashMode.ON) {
            builder.set(CaptureRequest.FLASH_MODE, CameraMetadata.FLASH_MODE_SINGLE)
        } else {
            builder.set(CaptureRequest.FLASH_MODE, CameraMetadata.FLASH_MODE_OFF)
        }

        // White balance preset
        val awbMode = when (wbPreset) {
            WhiteBalancePreset.AUTO -> CameraMetadata.CONTROL_AWB_MODE_AUTO
            WhiteBalancePreset.DAYLIGHT -> CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT
            WhiteBalancePreset.CLOUDY -> CameraMetadata.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT
            WhiteBalancePreset.TUNGSTEN -> CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT
            WhiteBalancePreset.FLUORESCENT -> CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT
            WhiteBalancePreset.SHADE -> CameraMetadata.CONTROL_AWB_MODE_SHADE
        }
        builder.set(CaptureRequest.CONTROL_AWB_MODE, awbMode)

        // Manual focus vs burst focus lock vs continuous photo AF
        val mfd = focusDistanceManual ?: if (burstLockActive) burstLockedFocusDist else null
        if (mfd != null && lens.minFocusDistance > 0f) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
            builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, mfd.coerceIn(0f, lens.minFocusDistance))
        } else if (cachedAfModes.contains(CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        }

        // Enable OIS on OV50H & 64MP 3x periscope
        if (lens.supportsOis) {
            builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)
        }

        // Lock AE & AWB when user locks exposure OR during a burst capture
        val lockAeAwb = aeAfLocked || burstLockActive
        builder.set(CaptureRequest.CONTROL_AE_LOCK, lockAeAwb)
        builder.set(CaptureRequest.CONTROL_AWB_LOCK, lockAeAwb)

        // Quality mode (max ISP HQ) vs Fast mode (Zero Shutter Lag + fast ISP).
        // During multi-frame bursts, always use FAST ISP so 10-frame bursts fire rapidly without ISP stalls;
        // single shots in QUALITY mode still use full HIGH_QUALITY ISP.
        if (isStillCapture) {
            val isFast = qualityMode == CaptureQualityMode.FAST || burstActive
            if (isFast && cachedNrModes.contains(CameraMetadata.NOISE_REDUCTION_MODE_FAST)) {
                builder.set(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_FAST)
            } else if (cachedNrModes.contains(CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY)) {
                builder.set(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY)
            }
            if (isFast && cachedEdgeModes.contains(CameraMetadata.EDGE_MODE_FAST)) {
                builder.set(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_FAST)
            } else if (cachedEdgeModes.contains(CameraMetadata.EDGE_MODE_HIGH_QUALITY)) {
                builder.set(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_HIGH_QUALITY)
            }
            if (!isFast) {
                if (cachedCaModes.contains(CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY)) {
                    builder.set(CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE, CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY)
                }
                if (cachedShadingModes.contains(CameraMetadata.SHADING_MODE_HIGH_QUALITY)) {
                    builder.set(CaptureRequest.SHADING_MODE, CameraMetadata.SHADING_MODE_HIGH_QUALITY)
                }
                if (cachedHpModes.contains(CameraMetadata.HOT_PIXEL_MODE_HIGH_QUALITY)) {
                    builder.set(CaptureRequest.HOT_PIXEL_MODE, CameraMetadata.HOT_PIXEL_MODE_HIGH_QUALITY)
                }
                if (cachedTmModes.contains(CameraMetadata.TONEMAP_MODE_HIGH_QUALITY)) {
                    builder.set(CaptureRequest.TONEMAP_MODE, CameraMetadata.TONEMAP_MODE_HIGH_QUALITY)
                }
            }
            // Zero Shutter Lag: preferred in FAST mode where supported, disabled in strict QUALITY mode unless flash off
            if (cachedSupportsZsl && !wantsManual && flashMode == FlashMode.OFF && !burstActive && !nightActive) {
                runCatching { builder.set(CaptureRequest.CONTROL_ENABLE_ZSL, isFast) }
            }
        }
    }

    private fun computeJpegOrientation(lens: ResolvedLens, deviceRotationDeg: Int): Int {
        val sensorOrientation = activeCharacteristics?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        return if (lens.kind.isFront) {
            (sensorOrientation + deviceRotationDeg) % 360
        } else {
            (sensorOrientation - deviceRotationDeg + 360) % 360
        }
    }

    private fun choosePreviewSize(choices: List<Size>, viewW: Int, viewH: Int): Size {
        if (choices.isEmpty()) return Size(1440, 1080)
        // Prefer crisp 4:3 sensor-native stream matching 1.5K display without excess heat
        val targetRatio = 4.0 / 3.0
        val candidates = choices.filter {
            val r = it.width.toDouble() / it.height.toDouble()
            abs(r - targetRatio) < 0.08 && it.width <= 1920
        }
        return candidates.maxByOrNull { it.width * it.height }
            ?: choices.filter { it.width <= 1920 }.maxByOrNull { it.width * it.height }
            ?: choices.first()
    }

    private fun hardwareLevelLabel(level: Int?): String = when (level) {
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3 (Pro+RAW)"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL (Manual)"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
        else -> "UNKNOWN"
    }

    fun isCameraActiveOn(surfaceTexture: SurfaceTexture): Boolean {
        return cameraDevice != null &&
            captureSession != null &&
            previewSurfaceTexture === surfaceTexture &&
            previewSurface?.isValid == true
    }

    fun isUsingSurfaceTexture(surfaceTexture: SurfaceTexture): Boolean {
        return previewSurfaceTexture === surfaceTexture
    }

    fun updateVideoSpecLabel(): String {
        val fps = if (videoFps.fps >= 60 && supports60Fps) 60 else 30
        val hdr = if (videoHlg10Enabled && cachedSupportsHlg10) " HLG10" else ""
        return "${videoResolution.label}${fps}$hdr".also { currentVideoSpecLabel = it }
    }

    /**
     * Starts 4K/1080p @ 30/60fps video recording using MediaRecorder, enabling
     * 10-bit HLG10 via DynamicRangeProfiles.HLG10 on API 33+ where exposed by the HAL.
     * Automatically clamps to 30fps if 60fps isn't exposed and falls back to 8-bit SDR if rejected.
     */
    fun startVideoRecording(
        deviceRotationDeg: Int,
        withAudio: Boolean,
        onStarted: (label: String) -> Unit,
        onError: (String) -> Unit
    ) {
        val camera = cameraDevice
        val lens = activeLens
        val pSurface = previewSurface
        val chars = activeCharacteristics
        if (camera == null || lens == null || pSurface == null || !pSurface.isValid || chars == null) {
            onError("Camera is not ready for video")
            return
        }
        if (isVideoRecording || burstActive || nightActive) {
            onError("Another capture is active")
            return
        }

        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val mrSizes = map?.getOutputSizes(android.media.MediaRecorder::class.java)?.toList().orEmpty()
        val chosenSize = mrSizes.firstOrNull { it.width == videoResolution.width && it.height == videoResolution.height }
            ?: mrSizes.firstOrNull { it.width == 3840 && it.height == 2160 }
            ?: mrSizes.firstOrNull { it.width == 1920 && it.height == 1080 }
            ?: Size(1920, 1080)
        val targetFps = if (videoFps.fps >= 60 && supports60Fps) 60 else 30
        val orientDeg = computeJpegOrientation(lens, deviceRotationDeg)
        val tryHlg10 = videoHlg10Enabled && cachedSupportsHlg10 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

        startVideoSession(
            camera = camera,
            lens = lens,
            pSurface = pSurface,
            videoSize = chosenSize,
            fps = targetFps,
            useHlg10 = tryHlg10,
            withAudio = withAudio,
            orientDeg = orientDeg,
            allowSdrFallback = tryHlg10,
            allowFpsFallback = targetFps >= 60,
            onStarted = onStarted,
            onError = onError
        )
    }

    private fun startVideoSession(
        camera: CameraDevice,
        lens: ResolvedLens,
        pSurface: Surface,
        videoSize: Size,
        fps: Int,
        useHlg10: Boolean,
        withAudio: Boolean,
        orientDeg: Int,
        allowSdrFallback: Boolean,
        allowFpsFallback: Boolean,
        onStarted: (label: String) -> Unit,
        onError: (String) -> Unit
    ) {
        val prepared = try {
            videoRecorder.prepare(
                videoSize = videoSize,
                fps = fps,
                useHlg10 = useHlg10,
                withAudio = withAudio,
                orientationDeg = orientDeg
            )
        } catch (t: Throwable) {
            if (allowSdrFallback) {
                Log.w(tag, "HLG10 MediaRecorder prepare failed, retrying SDR", t)
                startVideoSession(camera, lens, pSurface, videoSize, fps, false, withAudio, orientDeg, false, allowFpsFallback, onStarted, onError)
            } else if (allowFpsFallback) {
                Log.w(tag, "60fps MediaRecorder prepare failed, retrying 30fps", t)
                startVideoSession(camera, lens, pSurface, videoSize, 30, useHlg10, withAudio, orientDeg, allowSdrFallback, false, onStarted, onError)
            } else {
                videoRecorder.release()
                onError("Video prepare failed: ${t.message}")
            }
            return
        }

        val myGen = ++openGeneration
        previewRequestBuilder = null
        runCatching {
            captureSession?.stopRepeating()
            captureSession?.abortCaptures()
            captureSession?.close()
        }
        captureSession = null

        val callback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                if (myGen != openGeneration || camera !== cameraDevice) {
                    videoRecorder.release()
                    runCatching { session.close() }
                    return
                }
                captureSession = session
                val builder = runCatching {
                    camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
                }.getOrNull()
                if (builder == null) {
                    videoRecorder.release()
                    onError("Could not create record request")
                    return
                }
                builder.addTarget(pSurface)
                builder.addTarget(prepared.surface)
                configureRequestControls(builder, isStillCapture = false)
                val bestRange = cachedFpsRanges.firstOrNull { it.lower == fps && it.upper == fps }
                    ?: cachedFpsRanges.firstOrNull { it.upper == fps }
                    ?: android.util.Range(fps.coerceAtMost(30), fps.coerceAtMost(30))
                builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, bestRange)
                if (cachedVideoStabModes.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON)) {
                    builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON)
                }
                previewRequestBuilder = builder
                try {
                    session.setRepeatingRequest(builder.build(), null, bgHandler)
                    videoRecorder.start()
                    isVideoRecording = true
                    isVideoPaused = false
                    currentVideoSpecLabel = prepared.label
                    Log.i(tag, "VIDEO started: ${prepared.label} fpsRange=$bestRange")
                    onStarted(prepared.label)
                } catch (t: Throwable) {
                    videoRecorder.release()
                    isVideoRecording = false
                    isVideoPaused = false
                    when {
                        allowSdrFallback -> {
                            Log.w(tag, "HLG10 video start failed, retrying SDR", t)
                            startVideoSession(camera, lens, pSurface, videoSize, fps, false, withAudio, orientDeg, false, allowFpsFallback, onStarted, onError)
                        }
                        allowFpsFallback -> {
                            Log.w(tag, "60fps video start failed, retrying 30fps", t)
                            startVideoSession(camera, lens, pSurface, videoSize, 30, useHlg10, withAudio, orientDeg, false, false, onStarted, onError)
                        }
                        else -> {
                            onError("Video start failed: ${t.message}")
                            restorePreviewAfterVideo()
                        }
                    }
                }
            }

            override fun onConfigureFailed(session: CameraCaptureSession) {
                videoRecorder.release()
                if (myGen != openGeneration) return
                when {
                    allowSdrFallback -> {
                        Log.w(tag, "HLG10 video session rejected by HAL, retrying 8-bit SDR")
                        startVideoSession(camera, lens, pSurface, videoSize, fps, false, withAudio, orientDeg, false, allowFpsFallback, onStarted, onError)
                    }
                    allowFpsFallback -> {
                        Log.w(tag, "60fps video session rejected by HAL, retrying 30fps")
                        startVideoSession(camera, lens, pSurface, videoSize, 30, useHlg10, withAudio, orientDeg, false, false, onStarted, onError)
                    }
                    else -> {
                        onError("Video session configuration failed")
                        restorePreviewAfterVideo()
                    }
                }
            }
        }

        try {
            val prevCfg = OutputConfiguration(pSurface)
            val recCfg = OutputConfiguration(prepared.surface)
            if (useHlg10 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                recCfg.dynamicRangeProfile = android.hardware.camera2.params.DynamicRangeProfiles.HLG10
            }
            val sessionConfig = SessionConfiguration(
                SessionConfiguration.SESSION_REGULAR,
                listOf(prevCfg, recCfg),
                sessionExecutor,
                callback
            )
            camera.createCaptureSession(sessionConfig)
        } catch (t: Throwable) {
            videoRecorder.release()
            when {
                allowSdrFallback -> {
                    Log.w(tag, "HLG10 session create failed, retrying SDR", t)
                    startVideoSession(camera, lens, pSurface, videoSize, fps, false, withAudio, orientDeg, false, allowFpsFallback, onStarted, onError)
                }
                allowFpsFallback -> {
                    Log.w(tag, "60fps session create failed, retrying 30fps", t)
                    startVideoSession(camera, lens, pSurface, videoSize, 30, useHlg10, withAudio, orientDeg, false, false, onStarted, onError)
                }
                else -> {
                    onError("Video error: ${t.message}")
                    restorePreviewAfterVideo()
                }
            }
        }
    }

    fun pauseVideoRecording(): Boolean {
        if (!isVideoRecording || isVideoPaused) return false
        val ok = videoRecorder.pause()
        if (ok) isVideoPaused = true
        return ok
    }

    fun resumeVideoRecording(): Boolean {
        if (!isVideoRecording || !isVideoPaused) return false
        val ok = videoRecorder.resume()
        if (ok) isVideoPaused = false
        return ok
    }

    fun stopVideoRecording(onComplete: (uri: android.net.Uri?, elapsedMs: Long, specLabel: String) -> Unit) {
        val label = currentVideoSpecLabel
        if (!isVideoRecording) {
            onComplete(null, 0L, label)
            return
        }
        isVideoRecording = false
        isVideoPaused = false
        runCatching { captureSession?.stopRepeating() }
        val (uri, elapsedMs) = videoRecorder.stop()
        restorePreviewAfterVideo()
        onComplete(uri, elapsedMs, label)
    }

    private fun restorePreviewAfterVideo() {
        val st = previewSurfaceTexture
        val lens = activeLens
        if (st != null && lens != null) {
            bgHandler?.post {
                val camera = cameraDevice ?: return@post
                val pSurface = previewSurface ?: return@post
                if (!pSurface.isValid) return@post
                val myGen = ++openGeneration
                previewRequestBuilder = null
                runCatching {
                    captureSession?.stopRepeating()
                    captureSession?.abortCaptures()
                    captureSession?.close()
                }
                captureSession = null
                createSession(camera, myGen)
            }
        }
    }

    fun closeCamera() {
        if (isVideoRecording) {
            isVideoRecording = false
            runCatching { videoRecorder.stop() }
        } else {
            videoRecorder.release()
        }
        openGeneration++
        burstGeneration++
        burstTimeoutRunnable?.let { bgHandler?.removeCallbacks(it) }
        burstTimeoutRunnable = null
        burstActive = false
        burstLockActive = false
        burstAwaitingFinalize = false
        burstPendingIo = 0
        burstLockedFocusDist = null
        burstOnProgress = null
        burstOnComplete = null
        synchronized(burstTopLock) {
            burstTopList.forEach { runCatching { it.tempFile.delete() } }
            burstTopList.clear()
        }
        nightTimeoutRunnable?.let { bgHandler?.removeCallbacks(it) }
        nightTimeoutRunnable = null
        nightActive = false
        nightOnProgress = null
        nightOnComplete = null
        nightFramePaths.clear()
        runCatching { nightTempDir?.deleteRecursively() }
        nightTempDir = null
        pendingCaptureCallback = null
        pendingJpegBytes = null
        pendingRawBytes = null
        pendingCaptureResult = null
        pendingIsUltraHdr = false
        runCatching { pendingRawImage?.close() }
        pendingRawImage = null
        previewRequestBuilder = null
        runCatching {
            captureSession?.stopRepeating()
            captureSession?.abortCaptures()
        }
        runCatching { captureSession?.close() }
        captureSession = null
        activeIsUltraHdr = false
        activeHasRawStream = false
        sessionPinnedPhysicalId = null
        lastActivePhysicalCameraId = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { jpegReader?.close() }
        jpegReader = null
        runCatching { rawReader?.close() }
        rawReader = null
        synchronized(analysisLock) {
            pendingAnalysisCallback?.invoke(null)
            pendingAnalysisCallback = null
        }
        runCatching { analysisReader?.close() }
        analysisReader = null
        analysisDisabledForSession = false
        runCatching { previewSurface?.release() }
        previewSurface = null
        previewSurfaceTexture = null
    }

    fun release() {
        closeCamera()
        stopBackgroundThread()
        sessionExecutor.shutdownNow()
        burstIoExecutor.shutdownNow()
    }

    companion object {
        /**
         * Pure RAM-safe burst frame limiter exposed for JVM unit testing.
         * Reserves 220 MB headroom for OS/Compose/ML Kit/Camera2 buffers so bursts
         * never OOM even when the user selects 50 frames.
         */
        fun computeMemorySafeBurstLimit(
            requested: Int,
            isRaw: Boolean,
            availableMemBytes: Long,
            approxFrameBytes: Long
        ): Int {
            val minFrames = if (isRaw) 3 else 5
            val maxFrames = if (isRaw) 12 else 50
            val headroom = 220L * 1024L * 1024L
            val usable = (availableMemBytes - headroom).coerceAtLeast(0L)
            val safePerFrame = approxFrameBytes.coerceAtLeast(2L * 1024L * 1024L)
            val maxByRam = (usable / safePerFrame).toInt().coerceAtLeast(minFrames)
            return requested.coerceIn(minFrames, maxFrames).coerceAtMost(maxByRam)
        }
    }
}
