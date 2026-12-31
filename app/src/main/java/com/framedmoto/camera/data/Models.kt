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

enum class DateStampStyle(val label: String, val preview: String) {
    CLASSIC_YMD("Classic", "'26 12 30"),
    QUARTZ_7SEG("Quartz", "12 30 '26"),
    US_MDY("MDY", "12/30/26"),
    FULL_DOT("Full", "2026.12.30")
}

enum class HslChannel(val label: String, val shortLabel: String, val hueCenterDeg: Float, val swatchHex: Long) {
    RED("Red", "R", 0f, 0xFFE35B5B),
    ORANGE("Orange", "O", 30f, 0xFFEA8D43),
    YELLOW("Yellow", "Y", 60f, 0xFFE7C84B),
    GREEN("Green", "G", 120f, 0xFF56BD6C),
    AQUA("Aqua", "A", 180f, 0xFF42BFB9),
    BLUE("Blue", "B", 220f, 0xFF4F8DE6),
    PURPLE("Purple", "P", 275f, 0xFF9A68E2),
    MAGENTA("Magenta", "M", 325f, 0xFFDA5CA6)
}

data class HslAdjustment(
    val hue: Float = 0f,  // -1..1 (~ ±30°)
    val sat: Float = 0f,  // -1..1
    val lum: Float = 0f   // -1..1
) {
    val isNeutral: Boolean get() = hue == 0f && sat == 0f && lum == 0f
}

data class HslMixer(
    val red: HslAdjustment = HslAdjustment(),
    val orange: HslAdjustment = HslAdjustment(),
    val yellow: HslAdjustment = HslAdjustment(),
    val green: HslAdjustment = HslAdjustment(),
    val aqua: HslAdjustment = HslAdjustment(),
    val blue: HslAdjustment = HslAdjustment(),
    val purple: HslAdjustment = HslAdjustment(),
    val magenta: HslAdjustment = HslAdjustment()
) {
    operator fun get(channel: HslChannel): HslAdjustment = when (channel) {
        HslChannel.RED -> red
        HslChannel.ORANGE -> orange
        HslChannel.YELLOW -> yellow
        HslChannel.GREEN -> green
        HslChannel.AQUA -> aqua
        HslChannel.BLUE -> blue
        HslChannel.PURPLE -> purple
        HslChannel.MAGENTA -> magenta
    }

    fun withChannel(channel: HslChannel, adj: HslAdjustment): HslMixer = when (channel) {
        HslChannel.RED -> copy(red = adj)
        HslChannel.ORANGE -> copy(orange = adj)
        HslChannel.YELLOW -> copy(yellow = adj)
        HslChannel.GREEN -> copy(green = adj)
        HslChannel.AQUA -> copy(aqua = adj)
        HslChannel.BLUE -> copy(blue = adj)
        HslChannel.PURPLE -> copy(purple = adj)
        HslChannel.MAGENTA -> copy(magenta = adj)
    }

    val isNeutral: Boolean
        get() = red.isNeutral && orange.isNeutral && yellow.isNeutral && green.isNeutral &&
            aqua.isNeutral && blue.isNeutral && purple.isNeutral && magenta.isNeutral
}

data class ColorWheelGrade(
    val hueDeg: Float = 0f, // 0..360
    val sat: Float = 0f,    // 0..1
    val lum: Float = 0f     // -1..1
) {
    val isNeutral: Boolean get() = sat < 0.005f && kotlin.math.abs(lum) < 0.005f
}

enum class CurveChannel(val label: String, val accentHex: Long) {
    RGB("RGB", 0xFFF5F1E8),
    RED("R", 0xFFE35B5B),
    GREEN("G", 0xFF56BD6C),
    BLUE("B", 0xFF4F8DE6)
}

data class CurvePoint(val x: Float, val y: Float)

data class ToneCurves(
    val rgb: List<CurvePoint> = IDENTITY,
    val red: List<CurvePoint> = IDENTITY,
    val green: List<CurvePoint> = IDENTITY,
    val blue: List<CurvePoint> = IDENTITY
) {
    operator fun get(channel: CurveChannel): List<CurvePoint> = when (channel) {
        CurveChannel.RGB -> rgb
        CurveChannel.RED -> red
        CurveChannel.GREEN -> green
        CurveChannel.BLUE -> blue
    }

    fun withChannel(channel: CurveChannel, points: List<CurvePoint>): ToneCurves = when (channel) {
        CurveChannel.RGB -> copy(rgb = points)
        CurveChannel.RED -> copy(red = points)
        CurveChannel.GREEN -> copy(green = points)
        CurveChannel.BLUE -> copy(blue = points)
    }

    val isNeutral: Boolean
        get() = isIdentityCurve(rgb) && isIdentityCurve(red) &&
            isIdentityCurve(green) && isIdentityCurve(blue)

    companion object {
        val IDENTITY: List<CurvePoint> = listOf(
            CurvePoint(0f, 0f),
            CurvePoint(0.25f, 0.25f),
            CurvePoint(0.50f, 0.50f),
            CurvePoint(0.75f, 0.75f),
            CurvePoint(1f, 1f)
        )

        fun isIdentityCurve(points: List<CurvePoint>): Boolean =
            points.all { kotlin.math.abs(it.x - it.y) < 0.006f }
    }
}

data class CameraCalibration(
    val shadowsTint: Float = 0f, // -1..1 (green..magenta)
    val redHue: Float = 0f,      // -1..1
    val redSat: Float = 0f,      // -1..1
    val greenHue: Float = 0f,    // -1..1
    val greenSat: Float = 0f,    // -1..1
    val blueHue: Float = 0f,     // -1..1
    val blueSat: Float = 0f      // -1..1
) {
    val isNeutral: Boolean
        get() = shadowsTint == 0f && redHue == 0f && redSat == 0f &&
            greenHue == 0f && greenSat == 0f && blueHue == 0f && blueSat == 0f
}

enum class AiGradeStyle(val label: String, val shortLabel: String, val description: String) {
    CLEAN_PRO("Clean Pro", "PRO", "Balanced WB, highlight recovery & crisp skin"),
    CINEMATIC("Cinematic", "CINE", "Cool shadows, warm highlights & soft glow"),
    FILM_EDITORIAL("Editorial Film", "FILM", "Matched analog stock & organic grain")
}

data class EditRecipe(
    val lookId: String = "natural",
    val lookStrength: Float = 1f, // 0..1 intensity when dialing a film look preset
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
    // Color (Basic + HSL Mixer + 3-Way Color Grading + Curves + Calibration)
    val saturation: Float = 0f,   // -1..1
    val vibrance: Float = 0f,     // -1..1
    val shadowTint: Float = 0f,   // -1..1 (cool teal .. warm amber)
    val highlightTint: Float = 0f,// -1..1 (cool .. golden)
    val isMonochrome: Boolean = false,
    val hsl: HslMixer = HslMixer(),
    val shadowsGrade: ColorWheelGrade = ColorWheelGrade(),
    val midtonesGrade: ColorWheelGrade = ColorWheelGrade(),
    val highlightsGrade: ColorWheelGrade = ColorWheelGrade(),
    val gradingBalance: Float = 0f, // -1..1 (favor shadows .. highlights)
    val curves: ToneCurves = ToneCurves(),
    val calibration: CameraCalibration = CameraCalibration(),
    // Film Effects (0f..1f)
    val grain: Float = 0f,
    val halation: Float = 0f,
    val glow: Float = 0f,
    val lightLeak: Float = 0f,
    val scratches: Float = 0f,
    val vignette: Float = 0f,
    val dust: Float = 0f,
    val motionBlur: Float = 0f,
    val motionAngleDeg: Float = 0f, // 0..180
    // Offline AI local subject-masked pop (0f..1f; 0 = untouched)
    val subjectPop: Float = 0f,
    // Finishing
    val frameStyle: FrameStyle = FrameStyle.PLAIN,
    val showDateStamp: Boolean = false,
    val dateStampStyle: DateStampStyle = DateStampStyle.CLASSIC_YMD,
    val aspectCrop: AspectRatioMode? = null,
    val seed: Int = 42
) {
    val hasLightEdits: Boolean
        get() = exposure != 0f || contrast != 0f || highlights != 0f || shadows != 0f ||
            whites != 0f || blacks != 0f || fade != 0f || temperature != 0f || tint != 0f

    val hasColorGrading: Boolean
        get() = !shadowsGrade.isNeutral || !midtonesGrade.isNeutral || !highlightsGrade.isNeutral

    val hasColorEdits: Boolean
        get() = saturation != 0f || vibrance != 0f || shadowTint != 0f || highlightTint != 0f ||
            isMonochrome || !hsl.isNeutral || hasColorGrading || !curves.isNeutral || !calibration.isNeutral

    val hasEffectEdits: Boolean
        get() = grain != 0f || halation != 0f || glow != 0f || lightLeak != 0f ||
            scratches != 0f || vignette != 0f || dust != 0f || motionBlur != 0f

    val hasFrameEdits: Boolean
        get() = frameStyle != FrameStyle.PLAIN || showDateStamp || aspectCrop != null

    val isDefaultEdits: Boolean
        get() = lookId == "natural" && !hasLightEdits && !hasColorEdits &&
            !hasEffectEdits && subjectPop == 0f && !hasFrameEdits
}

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
    val rawBurstFrameCount: Int = 8,
    val cloudAiEditEnabled: Boolean = false,
    val qualityMode: CaptureQualityMode = CaptureQualityMode.QUALITY,
    val exposureBracketHdrEnabled: Boolean = false,
    val rawBurstMergeEnabled: Boolean = false,
    val multiFrameSuperResZoomEnabled: Boolean = false,
    val autoSceneEnhanceEnabled: Boolean = true,
    val shakeAndLowLightWarningsEnabled: Boolean = true,
    val blinkFixEnabled: Boolean = false,
    val autoOfflineSceneSuggestEnabled: Boolean = true,
    val singleShotMode: Boolean = false,
    val autoOpenBurstPicker: Boolean = false,
    val autoAiGradeOnCapture: Boolean = false,
    val autoAiGradeStyle: AiGradeStyle = AiGradeStyle.CLEAN_PRO
) {
    companion object {
        val BURST_OPTIONS = listOf(10, 15, 20, 30, 50)
        val RAW_BURST_OPTIONS = listOf(4, 6, 8, 10, 12)
    }
}
