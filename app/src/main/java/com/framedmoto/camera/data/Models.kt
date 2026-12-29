package com.framedmoto.camera.data

import android.graphics.RectF

enum class LensKind(
    val zoomLabel: String,
    val focalEqMm: Int,
    val apertureLabel: String,
    val sensorName: String,
    val mpLabel: String,
    val isFront: Boolean = false
) {
    ULTRAWIDE(
        zoomLabel = "0.5×",
        focalEqMm = 12,
        apertureLabel = "f/2.0",
        sensorName = "50MP UW · 122° Macro",
        mpLabel = "50MP"
    ),
    WIDE(
        zoomLabel = "1×",
        focalEqMm = 23,
        apertureLabel = "f/1.6",
        sensorName = "OV50H · 1/1.3\" OIS",
        mpLabel = "50MP"
    ),
    TELEPHOTO(
        zoomLabel = "3×",
        focalEqMm = 72,
        apertureLabel = "f/2.4",
        sensorName = "64MP Periscope OIS",
        mpLabel = "64MP"
    ),
    SELFIE(
        zoomLabel = "1×",
        focalEqMm = 21,
        apertureLabel = "f/1.9",
        sensorName = "50MP Front PDAF",
        mpLabel = "50MP",
        isFront = true
    );

    val shortSpec: String get() = "${focalEqMm}mm $apertureLabel"
}

data class ResolvedLens(
    val kind: LensKind,
    val cameraId: String,
    val physicalCameraId: String? = null,
    val zoomRatio: Float = 1.0f,
    val isVirtualZoomFallback: Boolean = false,
    val supportsRaw: Boolean = false,
    val supportsManualSensor: Boolean = false,
    val supportsOis: Boolean = false,
    val isoMin: Int = 50,
    val isoMax: Int = 3200,
    val exposureMinNs: Long = 1_000_000L / 6000L,
    val exposureMaxNs: Long = 1_000_000_000L / 4L,
    val evMin: Int = -6,
    val evMax: Int = 6,
    val evStep: Float = 1f / 3f,
    val minFocusDistance: Float = 0f,
    val maxJpegWidth: Int = 4080,
    val maxJpegHeight: Int = 3072,
    val maxRawWidth: Int = 0,
    val maxRawHeight: Int = 0,
    val physicalFocalMm: Float = 0f,
    val aperture: Float = 0f,
    val minZoomRatio: Float = 1.0f,
    val maxZoomRatio: Float = 10.0f,
    val hardwareLevel: String = "UNKNOWN"
)

data class CameraCapabilityInfo(
    val cameraId: String,
    val facing: String,
    val hardwareLevel: String,
    val isLogicalMultiCam: Boolean,
    val physicalIds: List<String>,
    val focalLengthsMm: List<Float>,
    val apertures: List<Float>,
    val zoomRange: String,
    val hasRawDng: Boolean,
    val hasManualSensor: Boolean,
    val hasOis: Boolean,
    val isoRange: String,
    val shutterRange: String,
    val evRange: String,
    val maxJpegSize: String,
    val maxRawSize: String,
    val activeArraySize: String,
    val mappedLensLabel: String,
    val notes: String = "",
    val isPhysicalSubCam: Boolean = false,
    val parentLogicalId: String? = null,
    val extensions: List<String> = emptyList(),
    val ultraHdrJpegR: String = "Not exposed",
    val supportsZsl: Boolean = false,
    val highQualityIsp: String = "Standard"
)

enum class TimerMode(val label: String, val seconds: Int) {
    OFF("OFF", 0),
    T3("3s", 3),
    T10("10s", 10)
}

enum class CaptureQualityMode(val label: String, val subtitle: String) {
    QUALITY("QUAL", "Max ISP + NR + Align"),
    FAST("FAST", "Zero Shutter Lag")
}

enum class CaptureMode(val label: String) {
    PHOTO("PHOTO"),
    PORTRAIT("PORTRAIT"),
    ULTRA_HDR("UHDR"),
    NIGHT("NIGHT"),
    VIDEO("VIDEO")
}

enum class VideoResolution(val label: String, val width: Int, val height: Int) {
    UHD_4K("4K", 3840, 2160),
    FHD_1080("1080p", 1920, 1080)
}

enum class VideoFps(val label: String, val fps: Int) {
    FPS_30("30", 30),
    FPS_60("60", 60)
}

enum class PortraitFocalLength(val label: String, val mm: Int, val zoomRatio: Float) {
    MM24("24mm", 24, 1.0f),
    MM35("35mm", 35, 1.52f),
    MM50("50mm", 50, 2.17f),
    MM72("72mm", 72, 3.0f),
    MM85("85mm", 85, 3.70f),
    MM100("100mm", 100, 4.35f)
}

enum class PortraitLighting(val label: String, val shortLabel: String) {
    NATURAL("Natural", "NAT"),
    STUDIO("Studio", "STU"),
    CONTOUR("Contour", "CON"),
    STAGE("Stage", "STG"),
    STAGE_MONO("Stage Mono", "MONO")
}

enum class SceneTag(val label: String, val shortLabel: String) {
    PORTRAIT("Portrait", "PORT"),
    GROUP("Group", "GRP"),
    PETS_KIDS("Pets & Kids", "PET/KID"),
    LANDSCAPE("Landscape", "LAND"),
    FOOD("Food", "FOOD"),
    NIGHT("Night", "NIGHT"),
    INDOOR_LOW_LIGHT("Indoor Low Light", "LOW-LT"),
    SUNSET("Sunset", "SUNSET"),
    BACKLIT("Backlit", "BACKLIT"),
    DOCUMENT("Document", "DOC"),
    CLOSE_UP("Close-up", "MACRO"),
    ACTION("Action", "ACTION"),
    OTHER("General", "AUTO")
}

data class SceneAnalysis(
    val tags: List<SceneTag> = listOf(SceneTag.OTHER),
    val confidence: Float = 0.4f,
    val brightness: Float = 0.5f,     // 0..1 mean luma
    val noiseEstimate: Float = 0.1f,  // 0..1 high-freq noise proxy
    val warmth: Float = 0f,           // -1..1 (cool..warm cast)
    val saturation: Float = 0.3f,     // 0..1 mean sat
    val dynamicRange: Float = 0.6f,   // 0..1 p95-p05
    val isLowConfidence: Boolean = true,
    val mlLabels: List<String> = emptyList(),
    val faceCount: Int = 0
)

data class SceneEnhancementParams(
    val exposure: Float = 0f,
    val contrast: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val saturation: Float = 0f,
    val vibrance: Float = 0f,
    val sharpen: Float = 0.25f,
    val denoise: Float = 0.15f,
    val clarity: Float = 0f,
    val isDocumentClean: Boolean = false
)

enum class AspectRatioMode(val label: String, val ratioWidth: Float, val ratioHeight: Float) {
    R3_4("3:4", 3f, 4f),
    R4_5("4:5", 4f, 5f),
    R1_1("1:1", 1f, 1f),
    R9_16("9:16", 9f, 16f);

    /** Width / Height when held in portrait */
    val portraitAspect: Float get() = ratioWidth / ratioHeight
}

enum class GridMode(val label: String) {
    OFF("Off"),
    THIRDS("3×3"),
    GOLDEN("Φ"),
    DIAGONAL("╳")
}

enum class FlashMode(val label: String) {
    OFF("Off"),
    AUTO("Auto"),
    ON("On"),
    TORCH("Torch")
}

enum class WhiteBalancePreset(val label: String, val awbModeName: String) {
    AUTO("AWB", "AUTO"),
    DAYLIGHT("Day", "DAYLIGHT"),
    CLOUDY("Cloud", "CLOUDY_DAYLIGHT"),
    TUNGSTEN("Tung", "INCANDESCENT"),
    FLUORESCENT("Fluor", "FLUORESCENT"),
    SHADE("Shade", "SHADE")
}

data class NormalizedBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0.05f)
    val height: Float get() = (bottom - top).coerceAtLeast(0.05f)
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f

    fun toRectF(): RectF = RectF(left, top, right, bottom)

    fun clamped(): NormalizedBox {
        val l = left.coerceIn(0.02f, 0.90f)
        val t = top.coerceIn(0.02f, 0.90f)
        val r = right.coerceIn(l + 0.08f, 0.98f)
        val b = bottom.coerceIn(t + 0.08f, 0.98f)
        return NormalizedBox(l, t, r, b)
    }
}

enum class ScanSource(val label: String) {
    OFFLINE_AI("Offline AI"),
    ON_DEVICE("On-Device CV"),
    GEMINI_AI("Gemini Vision"),
    MANUAL("Your Frame")
}

enum class FrameReadiness(val label: String) {
    OPTIMAL("READY"),
    ADJUST("ADJUST"),
    POOR("REFOCUS")
}

data class ScanResult(
    val targetBox: NormalizedBox,
    val recommendedLens: LensKind,
    val recommendedZoomRatio: Float,
    val recommendedEv: Float,
    val recommendedAspect: AspectRatioMode,
    val instruction: String,
    val subjectLabel: String,
    val confidence: Float,
    val source: ScanSource,
    val compositionRule: String = "Rule of Thirds",
    val readiness: FrameReadiness = FrameReadiness.ADJUST,
    val readinessScore: Int = 65,
    val focusX: Float = 0.5f,
    val focusY: Float = 0.5f,
    val focusSharpness: Float = 0.5f,
    val isSubjectInFocus: Boolean = true,
    val aiLabels: List<String> = emptyList(),
    val idealBox: NormalizedBox? = null,
    val panDeltaX: Float = 0f,
    val panDeltaY: Float = 0f,
    val zoomHintLabel: String? = null,
    val framingAction: String? = null,
    val detectedByObjectModel: Boolean = false,
    val smartScenario: String? = null,
    val shortHint: String? = null,
    val isGuideReady: Boolean = false,
    val showTargetFrame: Boolean = true,
    val guideActionLabel: String? = null,
    val guideActionType: String? = null,
    val guideArrowX: Float = 0f,
    val guideArrowY: Float = 0f,
    val digitalZoomWarning: String? = null
)

data class TrackingState(
    val activeBox: NormalizedBox,
    val alignmentScore: Float, // 0..1
    val isAligned: Boolean,
    val nudgeText: String,
    val deltaX: Float, // negative = move left, positive = move right
    val deltaY: Float, // negative = move up, positive = move down
    val isLevel: Boolean
)

enum class FrameStyle(val label: String) {
    PLAIN("Plain"),
    WHITE("White"),
    PAPER("Paper"),
    BLACK("Black"),
    NEGATIVE("Negative"),
    SPECS("Specs")
}

enum class AiGradeStyle(val label: String, val shortLabel: String, val description: String) {
    CLEAN_PRO("Clean Pro", "PRO", "Balanced WB, highlight recovery & crisp skin"),
    CINEMATIC("Cinematic", "CINE", "Cool shadows, warm highlights & soft glow"),
    FILM_EDITORIAL("Editorial Film", "FILM", "Matched analog stock & organic grain")
}

data class EditRecipe(
    val lookId: String = "natural",
    // Light (-1f..1f unless noted)
    val exposure: Float = 0f,     // -1..1 (~ ±2 stops)
    val contrast: Float = 0f,     // -1..1
    val highlights: Float = 0f,   // -1..1
    val shadows: Float = 0f,      // -1..1
    val whites: Float = 0f,       // -1..1
    val blacks: Float = 0f,       // -1..1
    val fade: Float = 0f,         // 0..1
    val temperature: Float = 0f,  // -1..1 (cool..warm)
    val tint: Float = 0f,         // -1..1 (green..magenta)
    // Color
    val saturation: Float = 0f,   // -1..1
    val vibrance: Float = 0f,     // -1..1
    val shadowTint: Float = 0f,   // -1..1 (cool teal .. warm amber)
    val highlightTint: Float = 0f,// -1..1 (cool .. golden)
    val isMonochrome: Boolean = false,
    // Film Effects (0f..1f)
    val grain: Float = 0f,
    val halation: Float = 0f,
    val glow: Float = 0f,
    val lightLeak: Float = 0f,
    val vignette: Float = 0f,
    val dust: Float = 0f,
    // Offline AI local subject-masked pop (0f..1f; 0 = untouched)
    val subjectPop: Float = 0f,
    // Finishing
    val frameStyle: FrameStyle = FrameStyle.PLAIN,
    val showDateStamp: Boolean = false,
    val aspectCrop: AspectRatioMode? = null,
    val seed: Int = 42
)

data class FilmLook(
    val id: String,
    val name: String,
    val subtitle: String,
    val accentHex: Long,
    val recipe: EditRecipe
)

data class ShotExifSpecs(
    val deviceLabel: String = "EDGE 50 ULTRA",
    val lensName: String = "OV50H",
    val focalEqMm: Int = 23,
    val aperture: String = "f/1.6",
    val shutterLabel: String = "1/125s",
    val iso: Int = 100,
    val evLabel: String = "EV 0.0",
    val captureTimeMillis: Long = System.currentTimeMillis(),
    val isRawCaptured: Boolean = false,
    val isImported: Boolean = false,
    val isUltraHdr: Boolean = false,
    val isNightVision: Boolean = false,
    val qualityMode: String = "",
    val captureTag: String = "",
    val detectedScenes: List<String> = emptyList()
) {
    val compactSpecLine: String
        get() = buildString {
            append("$lensName · ${focalEqMm}mm · $aperture · $shutterLabel · ISO $iso · $evLabel")
            if (qualityMode.isNotEmpty()) append(" · $qualityMode")
            if (captureTag.isNotEmpty()) append(" · $captureTag")
            if (isUltraHdr) append(" · UHDR")
            if (isNightVision) append(" · NIGHT")
        }
}

data class BurstFrameScore(
    val totalScore: Float = 0f,
    val sharpnessScore: Float = 0f,
    val exposureScore: Float = 0f,
    val motionStabilityScore: Float = 1f,
    val eyesOpenScore: Float? = null,
    val smileScore: Float? = null,
    val faceCount: Int = 0
)

data class BurstSavedFrame(
    val index: Int,
    val filePath: String,
    val thumbPath: String,
    val score: BurstFrameScore,
    val iso: Int,
    val shutterLabel: String
)

data class BurstProgress(
    val captured: Int,
    val total: Int,
    val keptTopCount: Int,
    val statusText: String
)

data class CapturedPhotoRecord(
    val id: String,
    val originalPath: String,
    val rawDngPath: String? = null,
    val thumbPath: String,
    val recipe: EditRecipe,
    val specs: ShotExifSpecs,
    val createdAt: Long,
    val burstFrames: List<BurstSavedFrame> = emptyList()
)

data class AppSettings(
    val geminiApiKey: String = "",
    val useCloudAiWhenAvailable: Boolean = false,
    val defaultAspect: AspectRatioMode = AspectRatioMode.R4_5,
    val captureRawWhenSupported: Boolean = false,
    val defaultDateStamp: Boolean = false,
    val autoOpenDevelop: Boolean = false,
    val hapticsEnabled: Boolean = true,
    val burstFrameCount: Int = 15,
    val cloudAiEditEnabled: Boolean = false,
    val qualityMode: CaptureQualityMode = CaptureQualityMode.QUALITY,
    val exposureBracketHdrEnabled: Boolean = false,
    val rawBurstMergeEnabled: Boolean = false,
    val multiFrameSuperResZoomEnabled: Boolean = false,
    val autoSceneEnhanceEnabled: Boolean = true,
    val shakeAndLowLightWarningsEnabled: Boolean = true,
    val autoOfflineSceneSuggestEnabled: Boolean = true,
    val singleShotMode: Boolean = false,
    val autoOpenBurstPicker: Boolean = false,
    val autoAiGradeOnCapture: Boolean = false,
    val autoAiGradeStyle: AiGradeStyle = AiGradeStyle.CLEAN_PRO
) {
    companion object {
        val BURST_OPTIONS = listOf(10, 15, 20, 30, 50)
    }
}
