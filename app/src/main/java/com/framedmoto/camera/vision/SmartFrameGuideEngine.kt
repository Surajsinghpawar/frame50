package com.framedmoto.camera.vision

import com.framedmoto.camera.data.CaptureMode
import com.framedmoto.camera.data.Edge50UltraProfile
import com.framedmoto.camera.data.LensKind
import com.framedmoto.camera.data.NormalizedBox
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Smart Frame Guide — pure deterministic on-device composition advisor covering all 12 scenarios
 * with 2-4 word hints, directional arrows, target frames, motion lead space, optical zoom warning,
 * and anti-flicker hint smoothing with a one-shot READY haptic trigger.
 *
 * Zero Android View dependencies so every scenario & transition is directly JVM unit-tested.
 */
object SmartFrameGuideEngine {

    enum class SmartScenario(val label: String) {
        FLOWER_CLOSEUP("Close-Up"),
        DISTANT_BUILDING("Building"),
        PORTRAIT("Portrait"),
        GROUP("Group"),
        PET_CHILD("Pet/Child"),
        FOOD("Food"),
        LANDSCAPE("Landscape"),
        SUNSET_BACKLIT("Sunset"),
        DOCUMENT("Document"),
        MOVING_SUBJECT("Motion"),
        NIGHT("Night"),
        UNKNOWN("Grid Only")
    }

    enum class GuideActionType {
        NONE,
        ZOOM_TO_FIT,
        ZOOM_2X,
        ENABLE_HDR,
        TAP_SKY,
        SWITCH_NIGHT
    }

    data class SmartGuideInput(
        val subjectBox: NormalizedBox,
        val hasTappedPoint: Boolean,
        val faceCount: Int,
        val primaryFaceBox: NormalizedBox?,
        val eyeY: Float?,
        val detectedByObjectModel: Boolean,
        val aiLabels: List<String>,
        val fallbackLabel: String,
        val currentLens: LensKind,
        val currentZoomRatio: Float,
        val captureMode: CaptureMode,
        val rollDeg: Float,
        val pitchDeg: Float, // ~0 upright, ~-90 flat facing ground, ~-45 angled down at food/pet
        val meanLuma: Float,
        val isBrightSky: Boolean,
        val isBacklit: Boolean,
        val isSunset: Boolean,
        val isDocumentHeuristic: Boolean,
        val isLowLight: Boolean,
        val hasShakeRisk: Boolean,
        val iso: Int,
        val subjectSharpness: Float,
        val liveFocusDist: Float,
        val minFocusDist: Float,
        val velX: Float, // per-tick normalized deltaX (>0 moving right)
        val velY: Float, // per-tick normalized deltaY (>0 moving down)
        val detectionConfidence: Float,
        val maxZoom: Float = 10.0f,
        val minZoom: Float = 0.5f,
        val visibleCrop: NormalizedBox = NormalizedBox(0f, 0f, 1f, 1f)
    )

    data class SmartGuideOutput(
        val scenario: SmartScenario,
        val showFrame: Boolean,
        val targetFrame: NormalizedBox,
        val shortHint: String, // strictly concise 2-4 words
        val arrowDx: Float,    // -1..1 direction cue
        val arrowDy: Float,    // -1..1 direction cue
        val isReady: Boolean,
        val actionType: GuideActionType = GuideActionType.NONE,
        val actionLabel: String? = null,
        val targetZoomRatio: Float? = null,
        val digitalZoomWarning: String? = null
    )

    private val FLOWER_CLOSEUP_KW = setOf(
        "flower", "petal", "rose", "blossom", "plant", "leaf", "tulip", "daisy",
        "orchid", "lotus", "sunflower", "insect", "butterfly", "bee", "drop",
        "macro", "close-up", "jewelry", "ring", "watch", "earring"
    )
    private val BUILDING_KW = setOf(
        "building", "architecture", "tower", "skyscraper", "house", "home",
        "castle", "monument", "bridge", "temple", "church", "cathedral",
        "mosque", "lighthouse", "palace", "facade", "dome", "arch", "apartment", "landmark"
    )
    private val PET_CHILD_KW = setOf(
        "dog", "cat", "puppy", "kitten", "pet", "animal", "bird", "mammal",
        "baby", "child", "kid", "toddler", "infant"
    )
    private val FOOD_KW = setOf(
        "food", "dish", "meal", "cuisine", "dessert", "cake", "pizza", "burger",
        "fruit", "vegetable", "salad", "coffee", "tea", "drink", "beverage",
        "bread", "breakfast", "lunch", "dinner", "tableware", "snack", "plate", "bowl"
    )
    private val DOCUMENT_KW = setOf(
        "document", "paper", "text", "book", "receipt", "page", "menu",
        "letter", "newspaper", "whiteboard", "poster", "note", "card", "handwriting"
    )
    private val LANDSCAPE_KW = setOf(
        "landscape", "mountain", "nature", "forest", "tree", "beach", "ocean",
        "sea", "lake", "river", "hill", "valley", "field", "horizon", "meadow", "sky"
    )

    private fun hasKeyword(labels: List<String>, keywords: Set<String>): Boolean =
        labels.any { lbl ->
            val low = lbl.lowercase()
            keywords.any { low.contains(it) }
        }

    fun classifyScenario(input: SmartGuideInput): SmartScenario {
        val labels = input.aiLabels
        val speed = hypot(input.velX, input.velY)
        val isNight = input.captureMode == CaptureMode.NIGHT ||
            input.meanLuma < 0.17f ||
            (input.isLowLight && (input.hasShakeRisk || input.iso >= 2400))

        return when {
            input.isDocumentHeuristic || hasKeyword(labels, DOCUMENT_KW) -> SmartScenario.DOCUMENT
            input.faceCount >= 2 -> SmartScenario.GROUP
            hasKeyword(labels, PET_CHILD_KW) && !input.isSunset -> SmartScenario.PET_CHILD
            input.faceCount == 1 -> if (input.isBacklit || input.isSunset) SmartScenario.SUNSET_BACKLIT else SmartScenario.PORTRAIT
            speed >= 0.065f && !input.hasShakeRisk && abs(input.rollDeg) <= 4.0f &&
                (input.detectedByObjectModel || input.hasTappedPoint) -> SmartScenario.MOVING_SUBJECT
            isNight -> SmartScenario.NIGHT
            input.isSunset || input.isBacklit -> SmartScenario.SUNSET_BACKLIT
            hasKeyword(labels, FOOD_KW) -> SmartScenario.FOOD
            hasKeyword(labels, FLOWER_CLOSEUP_KW) -> SmartScenario.FLOWER_CLOSEUP
            hasKeyword(labels, BUILDING_KW) -> SmartScenario.DISTANT_BUILDING
            hasKeyword(labels, LANDSCAPE_KW) || input.isBrightSky -> SmartScenario.LANDSCAPE
            input.hasTappedPoint -> {
                if (input.subjectSharpness >= 0.20f) SmartScenario.UNKNOWN else SmartScenario.UNKNOWN
            }
            else -> SmartScenario.UNKNOWN
        }
    }

    fun evaluate(input: SmartGuideInput): SmartGuideOutput {
        val scenario = classifyScenario(input)
        val crop = input.visibleCrop.clamped()
        val cropW = crop.width.coerceAtLeast(0.25f)
        val cropH = crop.height.coerceAtLeast(0.25f)
        val cropCx = crop.centerX
        val cropCy = crop.centerY
        val box = input.subjectBox.clamped()
        // Measure fill relative to the actual final photo crop (4:5, 1:1, 3:4, 9:16)
        val relW = (box.width / cropW).coerceIn(0f, 1f)
        val relH = (box.height / cropH).coerceIn(0f, 1f)
        val fill = max(relW, relH)
        val isFront = input.currentLens.isFront
        val digitalWarn = if (Edge50UltraProfile.isBeyondOpticalZoom(input.currentZoomRatio, isFront)) {
            "Digital zoom · May lose detail"
        } else null

        val absRoll = abs(input.rollDeg)
        val absPitch = abs(input.pitchDeg)
        val isLevel = absRoll <= 2.4f
        val edgePadX = cropW * 0.03f
        val edgePadY = cropH * 0.03f
        val isEdgeClipped = box.left <= crop.left + edgePadX ||
            box.right >= crop.right - edgePadX ||
            box.top <= crop.top + edgePadY ||
            box.bottom >= crop.bottom - edgePadY

        // UNKNOWN: clean rule-of-thirds grid only — zero distracting box or hint!
        if (scenario == SmartScenario.UNKNOWN && !input.hasTappedPoint) {
            return SmartGuideOutput(
                scenario = SmartScenario.UNKNOWN,
                showFrame = false,
                targetFrame = cropCenteredBox(crop, 0.60f, 0.60f),
                shortHint = "",
                arrowDx = 0f,
                arrowDy = 0f,
                isReady = false,
                digitalZoomWarning = digitalWarn
            )
        }

        val cx = box.centerX
        val cy = box.centerY

        return when (scenario) {
            SmartScenario.FLOWER_CLOSEUP -> {
                val tooNearFocus = (input.minFocusDist > 0.5f && input.liveFocusDist >= input.minFocusDist * 0.90f) ||
                    (fill >= 0.52f && input.subjectSharpness < 0.20f)
                val tooBig = fill > 0.74f
                val tooSmall = fill < 0.48f
                val dx = (cx - cropCx) / cropW
                val dy = (cy - (crop.top + cropH * 0.48f)) / cropH
                val target = cropCenteredBox(crop, 0.60f, 0.58f)
                when {
                    tooNearFocus || tooBig -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = target,
                        shortHint = "Move back slightly",
                        arrowDx = 0f, arrowDy = 0f, isReady = false,
                        digitalZoomWarning = digitalWarn
                    )
                    tooSmall && !isFront && input.currentZoomRatio < 1.85f -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = target,
                        shortHint = "Zoom in closer",
                        arrowDx = dx, arrowDy = dy, isReady = false,
                        actionType = GuideActionType.ZOOM_2X,
                        actionLabel = "Zoom 2×",
                        targetZoomRatio = 2.0f.coerceAtMost(input.maxZoom),
                        digitalZoomWarning = digitalWarn
                    )
                    tooSmall -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = target,
                        shortHint = "Move closer",
                        arrowDx = dx, arrowDy = dy, isReady = false,
                        digitalZoomWarning = digitalWarn
                    )
                    abs(dx) > 0.14f || abs(dy) > 0.14f -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = target,
                        shortHint = directionHint(dx, dy),
                        arrowDx = dx, arrowDy = dy, isReady = false,
                        digitalZoomWarning = digitalWarn
                    )
                    input.subjectSharpness < 0.22f -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = box,
                        shortHint = "Hold still to focus",
                        arrowDx = 0f, arrowDy = 0f, isReady = false,
                        digitalZoomWarning = digitalWarn
                    )
                    else -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = box,
                        shortHint = "Ready to shoot",
                        arrowDx = 0f, arrowDy = 0f, isReady = true,
                        digitalZoomWarning = digitalWarn
                    )
                }
            }

            SmartScenario.DISTANT_BUILDING -> {
                val roofCut = box.top <= crop.top + cropH * 0.04f
                val baseCut = box.bottom >= crop.bottom - cropH * 0.04f
                val tooSmall = fill < 0.50f
                val fitZoom = computeZoomToFit(input.currentZoomRatio, fill, targetFill = 0.68f, input.minZoom, input.maxZoom)
                val showZoomToFit = !isFront && tooSmall && fitZoom > input.currentZoomRatio * 1.18f
                when {
                    roofCut || baseCut -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = box,
                        shortHint = if (roofCut && baseCut) "Step back for roof" else if (roofCut) "Tilt up for roof" else "Tilt down for base",
                        arrowDx = 0f, arrowDy = if (roofCut) -0.2f else 0.2f, isReady = false,
                        digitalZoomWarning = digitalWarn
                    )
                    showZoomToFit -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = box,
                        shortHint = "Zoom to fit",
                        arrowDx = (cx - cropCx) / cropW, arrowDy = (cy - cropCy) / cropH, isReady = false,
                        actionType = GuideActionType.ZOOM_TO_FIT,
                        actionLabel = "Zoom to fit",
                        targetZoomRatio = fitZoom,
                        digitalZoomWarning = digitalWarn
                    )
                    !isLevel -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = box,
                        shortHint = "Level horizon",
                        arrowDx = 0f, arrowDy = 0f, isReady = false,
                        digitalZoomWarning = digitalWarn
                    )
                    else -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = box,
                        shortHint = "Roof & base framed",
                        arrowDx = 0f, arrowDy = 0f, isReady = true,
                        digitalZoomWarning = digitalWarn
                    )
                }
            }

            SmartScenario.PORTRAIT -> {
                val eyeY = input.eyeY ?: input.primaryFaceBox?.let { it.top + it.height * 0.38f } ?: (box.top + box.height * 0.32f)
                val idealEyeY = crop.top + cropH * 0.333f
                val eyesOff = (eyeY - idealEyeY) / cropH
                val bottomCut = box.bottom >= crop.bottom - cropH * 0.04f && relH >= 0.52f
                val topCut = (input.primaryFaceBox?.top ?: box.top) <= crop.top + cropH * 0.03f
                val target = NormalizedBox(
                    (cx - box.width * 0.5f).coerceIn(crop.left + cropW * 0.08f, crop.left + cropW * 0.42f),
                    crop.top + cropH * 0.16f,
                    (cx + box.width * 0.5f).coerceIn(crop.left + cropW * 0.58f, crop.right - cropW * 0.08f),
                    crop.top + cropH * 0.86f
                ).clamped()
                when {
                    topCut -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = target,
                        shortHint = "Leave head space",
                        arrowDx = 0f, arrowDy = -0.2f, isReady = false,
                        digitalZoomWarning = digitalWarn
                    )
                    bottomCut -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = target,
                        shortHint = "Don't cut feet",
                        arrowDx = 0f, arrowDy = 0.2f, isReady = false,
                        digitalZoomWarning = digitalWarn
                    )
                    eyesOff > 0.11f -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = target,
                        shortHint = "Eyes to top third",
                        arrowDx = 0f, arrowDy = eyesOff, isReady = false,
                        digitalZoomWarning = digitalWarn
                    )
                    eyesOff < -0.10f -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = target,
                        shortHint = "Tilt up slightly",
                        arrowDx = 0f, arrowDy = eyesOff, isReady = false,
                        digitalZoomWarning = digitalWarn
                    )
                    !isLevel -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = box,
                        shortHint = "Level horizon",
                        arrowDx = 0f, arrowDy = 0f, isReady = false,
                        digitalZoomWarning = digitalWarn
                    )
                    input.subjectSharpness < 0.20f -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = box,
                        shortHint = "Hold still to focus",
                        arrowDx = 0f, arrowDy = 0f, isReady = false,
                        digitalZoomWarning = digitalWarn
                    )
                    else -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = box,
                        shortHint = "Portrait ready",
                        arrowDx = 0f, arrowDy = 0f, isReady = true,
                        digitalZoomWarning = digitalWarn
                    )
                }
            }

            SmartScenario.GROUP -> {
                val tightMargins = box.left <= crop.left + cropW * 0.06f ||
                    box.right >= crop.right - cropW * 0.06f ||
                    box.top <= crop.top + cropH * 0.04f
                val target = NormalizedBox(
                    crop.left + cropW * 0.08f,
                    crop.top + cropH * 0.16f,
                    crop.right - cropW * 0.08f,
                    crop.top + cropH * 0.86f
                ).clamped()
                when {
                    tightMargins -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = target,
                        shortHint = "Step back",
                        arrowDx = 0f, arrowDy = 0f, isReady = false,
                        actionType = if (!isFront && input.currentZoomRatio > 1.2f) GuideActionType.ZOOM_TO_FIT else GuideActionType.NONE,
                        actionLabel = if (!isFront && input.currentZoomRatio > 1.2f) "Zoom 1×" else null,
                        targetZoomRatio = if (!isFront && input.currentZoomRatio > 1.2f) 1.0f else null,
                        digitalZoomWarning = digitalWarn
                    )
                    !isLevel -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = box,
                        shortHint = "Level horizon",
                        arrowDx = 0f, arrowDy = 0f, isReady = false,
                        digitalZoomWarning = digitalWarn
                    )
                    else -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = box,
                        shortHint = "Everyone in frame",
                        arrowDx = 0f, arrowDy = 0f, isReady = true,
                        digitalZoomWarning = digitalWarn
                    )
                }
            }

            SmartScenario.PET_CHILD -> {
                val pointingDown = input.pitchDeg < -18f
                when {
                    pointingDown -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = box,
                        shortHint = "Lower your phone",
                        arrowDx = 0f, arrowDy = 0.25f, isReady = false,
                        digitalZoomWarning = digitalWarn
                    )
                    isEdgeClipped -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = box,
                        shortHint = "Step back slightly",
                        arrowDx = (cx - cropCx) / cropW, arrowDy = (cy - cropCy) / cropH, isReady = false,
                        digitalZoomWarning = digitalWarn
                    )
                    input.subjectSharpness < 0.20f -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = box,
                        shortHint = "Hold still",
                        arrowDx = 0f, arrowDy = 0f, isReady = false,
                        digitalZoomWarning = digitalWarn
                    )
                    else -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = box,
                        shortHint = "Eye level · Ready",
                        arrowDx = 0f, arrowDy = 0f, isReady = true,
                        digitalZoomWarning = digitalWarn
                    )
                }
            }

            SmartScenario.FOOD -> {
                val isTopDown = absPitch >= 68f
                val is45Deg = absPitch in 32f..60f
                when {
                    !isTopDown && !is45Deg -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = cropCenteredBox(crop, 0.66f, 0.58f),
                        shortHint = if (absPitch < 32f) "Shoot from above" else "Tilt to 45°",
                        arrowDx = 0f, arrowDy = 0.2f, isReady = false,
                        digitalZoomWarning = digitalWarn
                    )
                    isEdgeClipped -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = cropCenteredBox(crop, 0.66f, 0.58f),
                        shortHint = "Move back slightly",
                        arrowDx = 0f, arrowDy = 0f, isReady = false,
                        digitalZoomWarning = digitalWarn
                    )
                    else -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = box,
                        shortHint = if (isTopDown) "Flat lay ready" else "45° angle ready",
                        arrowDx = 0f, arrowDy = 0f, isReady = true,
                        digitalZoomWarning = digitalWarn
                    )
                }
            }

            SmartScenario.LANDSCAPE -> {
                val targetHorizon = NormalizedBox(
                    crop.left + cropW * 0.06f,
                    crop.top + cropH * 0.333f,
                    crop.right - cropW * 0.06f,
                    crop.top + cropH * 0.667f
                ).clamped()
                when {
                    !isLevel -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = targetHorizon,
                        shortHint = "Level horizon",
                        arrowDx = 0f, arrowDy = 0f, isReady = false,
                        digitalZoomWarning = digitalWarn
                    )
                    else -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = targetHorizon,
                        shortHint = "Horizon level · Ready",
                        arrowDx = 0f, arrowDy = 0f, isReady = true,
                        digitalZoomWarning = digitalWarn
                    )
                }
            }

            SmartScenario.SUNSET_BACKLIT -> {
                val hdrOff = input.captureMode != CaptureMode.ULTRA_HDR
                when {
                    hdrOff && input.isBacklit -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = box,
                        shortHint = "Turn on HDR",
                        arrowDx = 0f, arrowDy = 0f, isReady = false,
                        actionType = GuideActionType.ENABLE_HDR,
                        actionLabel = "Turn on HDR",
                        digitalZoomWarning = digitalWarn
                    )
                    input.isSunset -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = box,
                        shortHint = "Tap the sky",
                        arrowDx = 0f, arrowDy = -0.25f, isReady = !hdrOff && isLevel,
                        actionType = GuideActionType.TAP_SKY,
                        actionLabel = "Tap the sky",
                        digitalZoomWarning = digitalWarn
                    )
                    else -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = box,
                        shortHint = "HDR ready",
                        arrowDx = 0f, arrowDy = 0f, isReady = isLevel,
                        digitalZoomWarning = digitalWarn
                    )
                }
            }

            SmartScenario.DOCUMENT -> {
                val isFlat = absPitch >= 70f
                val docTarget = NormalizedBox(
                    crop.left + cropW * 0.10f,
                    crop.top + cropH * 0.14f,
                    crop.right - cropW * 0.10f,
                    crop.bottom - cropH * 0.14f
                ).clamped()
                when {
                    !isFlat -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = docTarget,
                        shortHint = "Hold phone flat",
                        arrowDx = 0f, arrowDy = 0f, isReady = false,
                        digitalZoomWarning = digitalWarn
                    )
                    isEdgeClipped -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = docTarget,
                        shortHint = "Show all 4 corners",
                        arrowDx = (cx - cropCx) / cropW, arrowDy = (cy - cropCy) / cropH, isReady = false,
                        digitalZoomWarning = digitalWarn
                    )
                    else -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = box,
                        shortHint = "Document ready",
                        arrowDx = 0f, arrowDy = 0f, isReady = true,
                        digitalZoomWarning = digitalWarn
                    )
                }
            }

            SmartScenario.MOVING_SUBJECT -> {
                val movingRight = input.velX > 0.02f
                val movingLeft = input.velX < -0.02f
                val idealCx = when {
                    movingRight -> crop.left + cropW * 0.34f // leave lead space on the right
                    movingLeft -> crop.left + cropW * 0.66f  // leave lead space on the left
                    else -> cropCx
                }
                val hw = (box.width * 0.5f).coerceIn(cropW * 0.12f, cropW * 0.34f)
                val hh = (box.height * 0.5f).coerceIn(cropH * 0.12f, cropH * 0.34f)
                val leadTarget = NormalizedBox(idealCx - hw, cy - hh, idealCx + hw, cy + hh).clamped()
                val spaceAheadOk = when {
                    movingRight -> (crop.right - box.right) >= cropW * 0.24f
                    movingLeft -> (box.left - crop.left) >= cropW * 0.24f
                    else -> true
                }
                when {
                    !spaceAheadOk -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = leadTarget,
                        shortHint = "Leave space ahead",
                        arrowDx = if (movingRight) 0.3f else -0.3f,
                        arrowDy = 0f, isReady = false,
                        digitalZoomWarning = digitalWarn
                    )
                    else -> SmartGuideOutput(
                        scenario = scenario, showFrame = true, targetFrame = box,
                        shortHint = "Lead space ready",
                        arrowDx = if (movingRight) 0.15f else if (movingLeft) -0.15f else 0f,
                        arrowDy = 0f, isReady = true,
                        digitalZoomWarning = digitalWarn
                    )
                }
            }

            SmartScenario.NIGHT -> {
                val needsNightMode = input.captureMode == CaptureMode.PHOTO && input.meanLuma < 0.17f
                SmartGuideOutput(
                    scenario = scenario,
                    showFrame = true,
                    targetFrame = box,
                    shortHint = "Hold still",
                    arrowDx = 0f,
                    arrowDy = 0f,
                    isReady = !input.hasShakeRisk && input.subjectSharpness >= 0.18f,
                    actionType = if (needsNightMode) GuideActionType.SWITCH_NIGHT else GuideActionType.NONE,
                    actionLabel = if (needsNightMode) "Night mode" else null,
                    digitalZoomWarning = digitalWarn
                )
            }

            SmartScenario.UNKNOWN -> SmartGuideOutput(
                scenario = SmartScenario.UNKNOWN,
                showFrame = input.hasTappedPoint,
                targetFrame = box,
                shortHint = if (input.hasTappedPoint) {
                    if (input.subjectSharpness >= 0.22f) "Subject locked" else "Hold still to focus"
                } else "",
                arrowDx = 0f,
                arrowDy = 0f,
                isReady = input.hasTappedPoint && input.subjectSharpness >= 0.22f,
                digitalZoomWarning = digitalWarn
            )
        }
    }

    /**
     * Pure visible aspect-crop calculator matching `ViewfinderOverlayCanvas` matte bounds
     * so edge-clipping and thirds lines reflect the user's ACTUAL output photo (`4:5`, `1:1`, etc.).
     */
    fun computeVisibleCrop(targetAspectPortrait: Float, viewAspect: Float): NormalizedBox {
        val safeTarget = targetAspectPortrait.coerceIn(0.45f, 1.8f)
        val safeView = viewAspect.coerceIn(0.40f, 2.0f)
        return if (safeView > safeTarget) {
            val w = (safeTarget / safeView).coerceIn(0.35f, 1f)
            val l = (1f - w) * 0.5f
            NormalizedBox(l, 0f, l + w, 1f)
        } else {
            val h = (safeView / safeTarget).coerceIn(0.35f, 1f)
            val t = (1f - h) * 0.5f
            NormalizedBox(0f, t, 1f, t + h)
        }.clamped()
    }

    private fun computeZoomToFit(
        currentZoom: Float,
        subjectFill: Float,
        targetFill: Float,
        minZoom: Float,
        maxZoom: Float
    ): Float {
        val raw = currentZoom * (targetFill / max(subjectFill, 0.14f))
        // Snap to clean optical/sensor stops on Edge 50 Ultra (0.5x UW, 1x OV50H, 2x, 3x OV64B, 6x ISZ)
        val stops = floatArrayOf(0.5f, 1.0f, 2.0f, 3.0f, 6.0f)
        val clamped = raw.coerceIn(minZoom, min(maxZoom, 6.0f))
        return stops.minByOrNull { abs(it - clamped) }?.coerceIn(minZoom, maxZoom) ?: clamped
    }

    private fun cropCenteredBox(crop: NormalizedBox, wFrac: Float, hFrac: Float): NormalizedBox {
        val w = crop.width * wFrac
        val h = crop.height * hFrac
        val cx = crop.centerX
        val cy = crop.top + crop.height * 0.48f
        return NormalizedBox(cx - w * 0.5f, cy - h * 0.5f, cx + w * 0.5f, cy + h * 0.5f).clamped()
    }

    private fun directionHint(dx: Float, dy: Float): String = when {
        abs(dx) >= abs(dy) && dx > 0f -> "Move right"
        abs(dx) >= abs(dy) && dx < 0f -> "Move left"
        dy > 0f -> "Tilt down"
        else -> "Tilt up"
    }

    /**
     * Anti-flicker hint smoother with hysteresis + one-shot READY haptic trigger.
     * - A new hint must persist for 2 consecutive ticks before replacing the current hint
     *   (unless urgency rises, e.g. edge-clipped or shake warning, or transitioning from empty).
     * - Emits `justBecameReady = true` ONLY on the exact frame where `isReady` transitions
     *   from `false -> true`, preventing repeated vibration spam.
     */
    class HintSmoother {
        private var currentHint: String = ""
        private var currentScenario: SmartScenario = SmartScenario.UNKNOWN
        private var pendingHint: String = ""
        private var pendingCount: Int = 0
        private var lastStableAtMs: Long = 0L
        private var wasReady: Boolean = false

        data class SmoothedHint(
            val hint: String,
            val scenario: SmartScenario,
            val isReady: Boolean,
            val justBecameReady: Boolean
        )

        fun reset() {
            currentHint = ""
            currentScenario = SmartScenario.UNKNOWN
            pendingHint = ""
            pendingCount = 0
            lastStableAtMs = 0L
            wasReady = false
        }

        fun update(next: SmartGuideOutput, nowMs: Long): SmoothedHint {
            val dwellOk = (nowMs - lastStableAtMs) >= 1400L
            val urgent = next.shortHint == "Hold still" || next.shortHint == "Move back slightly" || next.shortHint == "Step back"

            if (next.shortHint.isEmpty()) {
                currentHint = ""
                currentScenario = next.scenario
                pendingHint = ""
                pendingCount = 0
                val ready = false
                wasReady = ready
                return SmoothedHint("", next.scenario, isReady = false, justBecameReady = false)
            }

            if (currentHint.isEmpty()) {
                currentHint = next.shortHint
                currentScenario = next.scenario
                pendingHint = ""
                pendingCount = 0
                lastStableAtMs = nowMs
            } else if (next.shortHint == currentHint && next.scenario == currentScenario) {
                pendingHint = ""
                pendingCount = 0
            } else if (urgent || next.isReady != wasReady) {
                if (pendingHint == next.shortHint) pendingCount++ else { pendingHint = next.shortHint; pendingCount = 1 }
                if (pendingCount >= 2 || (urgent && dwellOk)) {
                    currentHint = next.shortHint
                    currentScenario = next.scenario
                    pendingHint = ""
                    pendingCount = 0
                    lastStableAtMs = nowMs
                }
            } else if (dwellOk) {
                if (pendingHint == next.shortHint) {
                    pendingCount++
                    if (pendingCount >= 2) {
                        currentHint = next.shortHint
                        currentScenario = next.scenario
                        pendingHint = ""
                        pendingCount = 0
                        lastStableAtMs = nowMs
                    }
                } else {
                    pendingHint = next.shortHint
                    pendingCount = 1
                }
            }

            val stableReady = next.isReady && currentHint == next.shortHint
            val justReady = stableReady && !wasReady
            wasReady = stableReady
            return SmoothedHint(currentHint, currentScenario, stableReady, justReady)
        }
    }

    /**
     * Prevents Smart Frame Guide from endlessly jumping to a new frame or issuing
     * ping-pong zoom suggestions after the user zooms in/out.
     *
     * Rules:
     * 1) Once the user zooms manually or accepts a Zoom pill, hold a zoom-suppression
     *    window (`ZOOM_COOLDOWN_MS`) during which opposing/new zoom prompts (`ZOOM_2X`,
     *    `ZOOM_TO_FIT`, "Move closer", "Step back", "Zoom to fit") are silenced so the
     *    guide calmly helps align/level/focus the CURRENT zoomed composition instead.
     * 2) Sticky subject lock: a different scenario or far-away bounding box must persist
     *    for 3 consecutive ticks (`minSwitchDwellMs`) before switching the suggested frame,
     *    eliminating restless frame-hopping while keeping tap-to-override instant.
     */
    class FrameSuggestionStabilizer(
        private val zoomCooldownMs: Long = 6500L,
        private val minSwitchDwellMs: Long = 2600L,
        private val requiredSwitchTicks: Int = 3
    ) {
        data class StabilizedDecision(
            val keepPreviousFrame: Boolean,
            val suppressZoomAction: Boolean,
            val lockedScenario: SmartScenario
        )

        private var lockedScenario: SmartScenario = SmartScenario.UNKNOWN
        private var lockedBox: NormalizedBox? = null
        private var lockEstablishedAtMs: Long = 0L
        private var lastZoomActionAtMs: Long = Long.MIN_VALUE / 2
        private var lastZoomRatio: Float = 1.0f
        private var pendingScenario: SmartScenario? = null
        private var pendingTicks: Int = 0

        fun reset() {
            lockedScenario = SmartScenario.UNKNOWN
            lockedBox = null
            lockEstablishedAtMs = 0L
            lastZoomActionAtMs = Long.MIN_VALUE / 2
            pendingScenario = null
            pendingTicks = 0
        }

        /** Notify whenever user pinches, spins the zoom wheel, or taps a Zoom action pill. */
        fun onZoomChanged(prevZoom: Float, nextZoom: Float, nowMs: Long) {
            if (prevZoom <= 0f) return
            val relDelta = abs(nextZoom - prevZoom) / prevZoom.coerceAtLeast(0.5f)
            if (relDelta >= 0.08f) {
                lastZoomActionAtMs = nowMs
                lastZoomRatio = nextZoom
                // Extend lock on the current composition so zoom refines it instead of resetting!
                lockEstablishedAtMs = nowMs
                pendingScenario = null
                pendingTicks = 0
            }
        }

        fun evaluate(
            candidateScenario: SmartScenario,
            candidateBox: NormalizedBox,
            hasExplicitTap: Boolean,
            nowMs: Long
        ): StabilizedDecision {
            val inZoomCooldown = (nowMs - lastZoomActionAtMs) in 0L..zoomCooldownMs

            if (hasExplicitTap || lockedBox == null || lockedScenario == SmartScenario.UNKNOWN) {
                if (candidateScenario != SmartScenario.UNKNOWN || hasExplicitTap) {
                    lockedScenario = candidateScenario
                    lockedBox = candidateBox
                    lockEstablishedAtMs = nowMs
                    pendingScenario = null
                    pendingTicks = 0
                }
                return StabilizedDecision(
                    keepPreviousFrame = false,
                    suppressZoomAction = inZoomCooldown,
                    lockedScenario = candidateScenario
                )
            }

            // Same scenario -> stay locked smoothly & update reference box
            if (candidateScenario == lockedScenario) {
                lockedBox = candidateBox
                pendingScenario = null
                pendingTicks = 0
                return StabilizedDecision(
                    keepPreviousFrame = false,
                    suppressZoomAction = inZoomCooldown,
                    lockedScenario = lockedScenario
                )
            }

            // Inside zoom cooldown -> strongly stick to the current frame so zooming doesn't jump!
            val iou = UniversalObjectDetector.iou(lockedBox!!, candidateBox)
            if (inZoomCooldown) {
                return StabilizedDecision(
                    keepPreviousFrame = true,
                    suppressZoomAction = true,
                    lockedScenario = lockedScenario
                )
            }

            // Require sustained new scenario before switching (prevents 1-frame flicker jumps)
            val dwellPassed = (nowMs - lockEstablishedAtMs) >= minSwitchDwellMs
            val isSameArea = iou >= 0.25f
            if (dwellPassed && (!isSameArea || candidateScenario != SmartScenario.UNKNOWN)) {
                if (pendingScenario == candidateScenario) {
                    pendingTicks++
                } else {
                    pendingScenario = candidateScenario
                    pendingTicks = 1
                }
                if (pendingTicks >= requiredSwitchTicks) {
                    lockedScenario = candidateScenario
                    lockedBox = candidateBox
                    lockEstablishedAtMs = nowMs
                    pendingScenario = null
                    pendingTicks = 0
                    return StabilizedDecision(
                        keepPreviousFrame = false,
                        suppressZoomAction = false,
                        lockedScenario = candidateScenario
                    )
                }
            }

            return StabilizedDecision(
                keepPreviousFrame = true,
                suppressZoomAction = false,
                lockedScenario = lockedScenario
            )
        }
    }
}
