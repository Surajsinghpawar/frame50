package com.framedmoto.camera.vision

import android.graphics.Bitmap
import com.framedmoto.camera.data.CaptureMode
import com.framedmoto.camera.data.FrameReadiness
import com.framedmoto.camera.data.LensKind
import com.framedmoto.camera.data.NormalizedBox
import com.framedmoto.camera.data.ScanResult
import com.framedmoto.camera.data.ScanSource
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.label.ImageLabeler
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.ObjectDetector
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max

/**
 * 100% Offline Multi-Model AI Frame & Focus Engine.
 *
 * Combines 3 bundled neural models + pure-CV fallback (zero download, zero internet):
 * 1) ML Kit Face Detection (16.1.7) -> exact face/eye coordinates & Portrait headroom
 * 2) ML Kit Object Detection (17.0.2) -> neural bounding boxes for ALL everyday objects
 *    (cups, phones, laptops, shoes, watches, dishes, bags, bottles, pets, plants, buildings, etc.)
 * 3) UniversalObjectDetector (CIE Lab border-contrast + connected components) -> tight bounds
 *    fallback for macro shots, documents, vehicles, achromatic objects, and close-ups
 * 4) ML Kit Image Labeling (17.0.9, 400+ classes) run on a TIGHT CROP of the detected object
 *    so the subject label names the actual hero object (not background clutter!)
 * 5) Laplacian local sharpness & exposure map -> true FrameReadiness & AF target coordinates.
 *
 * ML Kit clients are cached as lazy singletons to avoid per-tick TFLite/XNNPack model reload churn.
 */
object OfflineFrameAi {

    private val VAGUE_LABELS = setOf(
        "event", "room", "interior", "space", "pattern", "design", "snapshot",
        "image", "photo", "photography", "art", "material", "rectangle", "circle",
        "line", "surface", "color", "texture", "light", "dark", "object", "product",
        "stuff", "thing", "background", "wallpaper", "visual arts",
        "wall", "door", "doorway", "ceiling", "floor", "plaster", "concrete",
        "wood", "tile", "brick", "shelf", "cabinet", "curtain", "window", "shadow"
    )

    private val COARSE_OBJECT_LABELS = setOf(
        "unknown", "home good", "fashion good", "place"
    )

    private val clientLock = Any()
    @Volatile private var cachedFaceDetector: FaceDetector? = null
    @Volatile private var cachedObjectDetector: ObjectDetector? = null
    @Volatile private var cachedImageLabeler: ImageLabeler? = null

    private fun faceDetector(): FaceDetector {
        cachedFaceDetector?.let { return it }
        synchronized(clientLock) {
            cachedFaceDetector?.let { return it }
            val opts = FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setMinFaceSize(0.07f)
                .build()
            return FaceDetection.getClient(opts).also { cachedFaceDetector = it }
        }
    }

    private fun objectDetector(): ObjectDetector {
        cachedObjectDetector?.let { return it }
        synchronized(clientLock) {
            cachedObjectDetector?.let { return it }
            val opts = ObjectDetectorOptions.Builder()
                .setDetectorMode(ObjectDetectorOptions.SINGLE_IMAGE_MODE)
                .enableMultipleObjects()
                .enableClassification()
                .build()
            return ObjectDetection.getClient(opts).also { cachedObjectDetector = it }
        }
    }

    private fun imageLabeler(): ImageLabeler {
        cachedImageLabeler?.let { return it }
        synchronized(clientLock) {
            cachedImageLabeler?.let { return it }
            val opts = ImageLabelerOptions.Builder().setConfidenceThreshold(0.45f).build()
            return ImageLabeling.getClient(opts).also { cachedImageLabeler = it }
        }
    }

    /** Release cached ML Kit native interpreters (call on ViewModel teardown if desired). */
    fun releaseClients() {
        synchronized(clientLock) {
            cachedFaceDetector?.let { runCatching { it.close() } }
            cachedFaceDetector = null
            cachedObjectDetector?.let { runCatching { it.close() } }
            cachedObjectDetector = null
            cachedImageLabeler?.let { runCatching { it.close() } }
            cachedImageLabeler = null
        }
    }

    data class FaceHint(
        val box: NormalizedBox,
        val eyeCenterX: Float,
        val eyeCenterY: Float
    )

    data class ReadinessResult(
        val readiness: FrameReadiness,
        val score: Int,
        val tipOverride: String?
    )

    /**
     * Zero-UI-stall live NV21 evaluation: feeds YUV/NV21 directly to ML Kit FaceDetector +
     * ObjectDetector + ImageLabeler concurrently, then refines the label on a tight crop of
     * the detected object so it identifies the real hero subject.
     */
    suspend fun analyzeLiveFrame(
        analysis: com.framedmoto.camera.camera.Camera2Controller.AnalysisFrame,
        currentLens: LensKind,
        currentZoomRatio: Float,
        rollDeg: Float,
        hasShakeRisk: Boolean = false,
        iso: Int = 100,
        runImageLabeler: Boolean = true,
        isPortraitMode: Boolean = false,
        minZoom: Float = 0.5f,
        maxZoom: Float = 10.0f,
        captureMode: CaptureMode = if (isPortraitMode) CaptureMode.PORTRAIT else CaptureMode.PHOTO,
        pitchDeg: Float = 0f,
        liveFocusDist: Float = 0f,
        minFocusDist: Float = 0f,
        tappedPoint: Pair<Float, Float>? = null,
        velX: Float = 0f,
        velY: Float = 0f,
        visibleCrop: NormalizedBox = NormalizedBox(0f, 0f, 1f, 1f)
    ): ScanResult? = withContext(Dispatchers.Default) {
        // Fast Y-plane darkness pre-check: skip ML Kit neural inference on pocket/covered frames
        if (analysis.estimateMeanLuma() < 0.045f) return@withContext null

        val input = InputImage.fromByteArray(
            analysis.nv21,
            analysis.width,
            analysis.height,
            analysis.rotationDeg,
            InputImage.IMAGE_FORMAT_NV21
        )
        val uprightW = if (analysis.rotationDeg == 90 || analysis.rotationDeg == 270) analysis.height else analysis.width
        val uprightH = if (analysis.rotationDeg == 90 || analysis.rotationDeg == 270) analysis.width else analysis.height

        // Run FaceDetector, ObjectDetector & ImageLabeler concurrently for low latency
        val (faces, objects, fullLabels) = coroutineScope {
            val facesDeferred = async {
                runCatching { detectFacesFromInput(input, uprightW, uprightH, analysis.isFront) }.getOrDefault(emptyList())
            }
            val objectsDeferred = async {
                runCatching { detectObjectsFromInput(input, uprightW, uprightH, analysis.isFront) }.getOrDefault(emptyList())
            }
            val labelsDeferred = if (runImageLabeler) {
                async<List<Pair<String, Float>>> {
                    runCatching { detectTopLabelsFromInput(input) }.getOrDefault(emptyList())
                }
            } else null
            Triple(
                facesDeferred.await(),
                objectsDeferred.await(),
                labelsDeferred?.await() ?: emptyList()
            )
        }

        // Subject priority #1: tapped point first, #2: faces, #3: most prominent object
        val tappedFace = if (tappedPoint != null) {
            val (tx, ty) = tappedPoint
            faces.firstOrNull { tx in it.box.left..it.box.right && ty in it.box.top..it.box.bottom }
        } else null
        val bestObject = if (tappedFace == null && (tappedPoint != null || faces.isEmpty())) {
            UniversalObjectDetector.pickBestObjectCandidate(objects, preferredPoint = tappedPoint)
        } else null

        val smallBmp = analysis.toUprightBitmap(240, 320)
        try {
            scoreWithSignals(
                frame = smallBmp,
                faces = faces,
                bestObject = bestObject,
                fullLabels = fullLabels,
                currentLens = currentLens,
                currentZoomRatio = currentZoomRatio,
                rollDeg = rollDeg,
                hasShakeRisk = hasShakeRisk,
                iso = iso,
                runCropLabeler = runImageLabeler,
                isPortraitMode = isPortraitMode,
                minZoom = minZoom,
                maxZoom = maxZoom,
                captureMode = captureMode,
                pitchDeg = pitchDeg,
                liveFocusDist = liveFocusDist,
                minFocusDist = minFocusDist,
                tappedPoint = tappedPoint,
                tappedFace = tappedFace,
                velX = velX,
                velY = velY,
                visibleCrop = visibleCrop
            )
        } finally {
            if (!smallBmp.isRecycled) smallBmp.recycle()
        }
    }

    /**
     * Full offline AI frame + focus evaluation on a live upright bitmap snapshot.
     * Returns null if frame is completely black/uninitialized.
     */
    suspend fun analyzeLiveFrame(
        frame: Bitmap,
        currentLens: LensKind,
        currentZoomRatio: Float,
        rollDeg: Float,
        hasShakeRisk: Boolean = false,
        iso: Int = 100,
        runImageLabeler: Boolean = true,
        isPortraitMode: Boolean = false,
        minZoom: Float = 0.5f,
        maxZoom: Float = 10.0f,
        captureMode: CaptureMode = if (isPortraitMode) CaptureMode.PORTRAIT else CaptureMode.PHOTO,
        pitchDeg: Float = 0f,
        liveFocusDist: Float = 0f,
        minFocusDist: Float = 0f,
        tappedPoint: Pair<Float, Float>? = null,
        velX: Float = 0f,
        velY: Float = 0f,
        visibleCrop: NormalizedBox = NormalizedBox(0f, 0f, 1f, 1f)
    ): ScanResult? = withContext(Dispatchers.Default) {
        val (faces, objects, fullLabels) = coroutineScope {
            val facesDeferred = async {
                runCatching { detectFaces(frame) }.getOrDefault(emptyList())
            }
            val objectsDeferred = async {
                runCatching { detectObjects(frame) }.getOrDefault(emptyList())
            }
            val labelsDeferred = if (runImageLabeler) {
                async<List<Pair<String, Float>>> {
                    runCatching { detectTopLabels(frame) }.getOrDefault(emptyList())
                }
            } else null
            Triple(
                facesDeferred.await(),
                objectsDeferred.await(),
                labelsDeferred?.await() ?: emptyList()
            )
        }
        val tappedFace = if (tappedPoint != null) {
            val (tx, ty) = tappedPoint
            faces.firstOrNull { tx in it.box.left..it.box.right && ty in it.box.top..it.box.bottom }
        } else null
        val bestObject = if (tappedFace == null && (tappedPoint != null || faces.isEmpty())) {
            UniversalObjectDetector.pickBestObjectCandidate(objects, preferredPoint = tappedPoint)
        } else null

        scoreWithSignals(
            frame = frame,
            faces = faces,
            bestObject = bestObject,
            fullLabels = fullLabels,
            currentLens = currentLens,
            currentZoomRatio = currentZoomRatio,
            rollDeg = rollDeg,
            hasShakeRisk = hasShakeRisk,
            iso = iso,
            runCropLabeler = runImageLabeler,
            isPortraitMode = isPortraitMode,
            minZoom = minZoom,
            maxZoom = maxZoom,
            captureMode = captureMode,
            pitchDeg = pitchDeg,
            liveFocusDist = liveFocusDist,
            minFocusDist = minFocusDist,
            tappedPoint = tappedPoint,
            tappedFace = tappedFace,
            velX = velX,
            velY = velY
        )
    }

    /** Shared singleton face-box lookup for CompositionScanner / SceneEnhanceEngine. */
    internal suspend fun detectFaceBoxesShared(frame: Bitmap): List<NormalizedBox> =
        runCatching { detectFaces(frame).map { it.box } }.getOrDefault(emptyList())

    /** Shared singleton image-label lookup for SceneEnhanceEngine (avoids reloading TFLite clients). */
    internal suspend fun detectLabelsShared(frame: Bitmap): List<Pair<String, Float>> =
        runCatching { detectTopLabels(frame) }.getOrDefault(emptyList())

    private suspend fun scoreWithSignals(
        frame: Bitmap,
        faces: List<FaceHint>,
        bestObject: UniversalObjectDetector.CandidateObject?,
        fullLabels: List<Pair<String, Float>>,
        currentLens: LensKind,
        currentZoomRatio: Float,
        rollDeg: Float,
        hasShakeRisk: Boolean,
        iso: Int,
        runCropLabeler: Boolean,
        isPortraitMode: Boolean,
        minZoom: Float,
        maxZoom: Float,
        captureMode: CaptureMode = if (isPortraitMode) CaptureMode.PORTRAIT else CaptureMode.PHOTO,
        pitchDeg: Float = 0f,
        liveFocusDist: Float = 0f,
        minFocusDist: Float = 0f,
        tappedPoint: Pair<Float, Float>? = null,
        tappedFace: FaceHint? = null,
        velX: Float = 0f,
        velY: Float = 0f,
        visibleCrop: NormalizedBox = NormalizedBox(0f, 0f, 1f, 1f)
    ): ScanResult? {
        val effMode = captureMode
        // If user tapped a non-face region and ML Kit found a matching object, prioritize that object;
        // if ML Kit found neither face nor object at the tap point, still focus & frame gently on the tap point.
        val prioritizeTappedObj = tappedPoint != null && tappedFace == null && bestObject != null
        val faceBoxesForScan = when {
            tappedFace != null -> listOf(tappedFace.box)
            prioritizeTappedObj -> emptyList()
            else -> faces.map { it.box }
        }
        val base = CompositionScanner.scanLiveWithFaces(
            frame = frame,
            currentLens = currentLens,
            currentZoomRatio = currentZoomRatio,
            faceBoxes = faceBoxesForScan,
            isPortraitMode = isPortraitMode,
            aiLabels = fullLabels.map { it.first },
            detectedObject = if (prioritizeTappedObj || faceBoxesForScan.isEmpty()) bestObject else null,
            captureMode = effMode,
            minZoom = minZoom,
            maxZoom = maxZoom
        ) ?: return null

        val effLens = CompositionScanner.effectiveLensKind(currentLens, currentZoomRatio)

        // Refine label on a tight padded crop of the detected hero object so background clutter doesn't win
        val effectiveTargetBox = if (tappedPoint != null && tappedFace == null && bestObject == null) {
            val (tx, ty) = tappedPoint
            val crop = visibleCrop.clamped()
            NormalizedBox(tx - 0.16f, ty - 0.16f, tx + 0.16f, ty + 0.16f).clamped().let { b ->
                NormalizedBox(
                    b.left.coerceIn(crop.left, crop.right - 0.08f),
                    b.top.coerceIn(crop.top, crop.bottom - 0.08f),
                    b.right.coerceIn(crop.left + 0.08f, crop.right),
                    b.bottom.coerceIn(crop.top + 0.08f, crop.bottom)
                ).clamped()
            }
        } else {
            base.targetBox
        }
        val labels = if (runCropLabeler && faceBoxesForScan.isEmpty()) {
            val cropLabels = runCatching { detectLabelsOnRegion(frame, effectiveTargetBox) }.getOrDefault(emptyList())
            if (cropLabels.isNotEmpty()) cropLabels else fullLabels
        } else fullLabels

        // Compute exact AI focal point + scene lighting cues in ONE pass (no extra bitmap allocation!)
        val focusMetrics = analyzeFocusGrid(frame, effectiveTargetBox)
        val primaryFace = tappedFace ?: if (prioritizeTappedObj) null else faces.maxByOrNull { it.box.width * it.box.height }
        // Suppress bogus "SKY / MONOCHROME · Leading Lines · REFOCUS" on covered / noisy dark-desk frames
        if (primaryFace == null && (focusMetrics.meanLuma < 0.06f || (iso >= 12800 && focusMetrics.meanLuma < 0.16f))) {
            return null
        }
        val focusX = tappedPoint?.first ?: primaryFace?.eyeCenterX ?: focusMetrics.peakX
        val focusY = tappedPoint?.second ?: primaryFace?.eyeCenterY ?: focusMetrics.peakY

        // Identify crisp human-friendly subject label for ANY object category
        val specificLabelEntry = labels.firstOrNull { (txt, conf) ->
            conf >= 0.48f && txt.lowercase() !in VAGUE_LABELS
        }
        val specificLabel = specificLabelEntry?.first
        val coarseObjLabel = bestObject?.label?.takeIf {
            it.isNotBlank() && it.lowercase() !in COARSE_OBJECT_LABELS
        }
        val finalSubject = when {
            primaryFace != null && faces.size >= 2 -> "Group (${faces.size})"
            primaryFace != null -> if (base.subjectLabel.contains("Backlit")) "Backlit Portrait" else "Portrait"
            base.subjectLabel == "Distant Building" -> "Distant Building"
            specificLabel != null -> specificLabel
            coarseObjLabel != null -> coarseObjLabel
            !bestObject?.label.isNullOrBlank() && bestObject!!.label!!.lowercase() != "unknown" -> bestObject.label!!
            else -> base.subjectLabel
        }

        // Substitute generic fallback label in coaching copy with exact detected object name
        val refreshedTip = if (finalSubject != base.subjectLabel && primaryFace == null && base.subjectLabel != "Distant Building") {
            base.instruction.replace(base.subjectLabel, finalSubject)
        } else {
            base.instruction
        }

        // Compute TRUE FrameReadiness (check raw face box for clipping on close-up portraits, not padded torso box!)
        val isCloseUpFace = primaryFace != null && (primaryFace.box.height >= 0.34f || primaryFace.box.width >= 0.36f)
        val edgeClipped = if (primaryFace != null && isCloseUpFace) {
            primaryFace.box.left <= 0.02f || primaryFace.box.right >= 0.98f || primaryFace.box.top <= 0.02f
        } else {
            base.targetBox.left <= 0.03f || base.targetBox.right >= 0.97f ||
                base.targetBox.top <= 0.03f || base.targetBox.bottom >= 0.97f
        }
        val needsZoomOrLens = UniversalObjectDetector.needsLensOrZoomSwitch(
            currentLens = effLens,
            currentZoomRatio = currentZoomRatio,
            recommendedLens = base.recommendedLens,
            recommendedZoomRatio = base.recommendedZoomRatio
        )
        val readinessResult = evaluateReadiness(
            targetBox = base.targetBox,
            rollDeg = rollDeg,
            subjectSharpness = focusMetrics.subjectSharpness,
            frameSharpness = focusMetrics.frameSharpness,
            meanLuma = focusMetrics.meanLuma,
            clippedHighRatio = focusMetrics.clippedHighRatio,
            needsLensSwitch = needsZoomOrLens,
            edgeClipped = edgeClipped,
            hasShakeRisk = hasShakeRisk,
            iso = iso,
            hasFace = primaryFace != null
        )

        val isFocused = focusMetrics.subjectSharpness >= 0.24f &&
            (focusMetrics.frameSharpness < 0.12f || focusMetrics.subjectSharpness >= focusMetrics.frameSharpness * 0.72f)

        // Prioritize zoom/reframe tip over mild tilt tip when zoom is clearly off
        val finalTip = when {
            readinessResult.readiness == FrameReadiness.POOR -> readinessResult.tipOverride ?: refreshedTip
            needsZoomOrLens -> refreshedTip
            readinessResult.tipOverride != null -> readinessResult.tipOverride
            else -> refreshedTip
        }
        val finalConf = when {
            primaryFace != null -> 0.94f
            bestObject != null && specificLabelEntry != null ->
                max(bestObject.confidence, specificLabelEntry.second).coerceIn(0.65f, 0.96f)
            specificLabelEntry != null -> specificLabelEntry.second.coerceIn(0.60f, 0.95f)
            bestObject != null -> bestObject.confidence.coerceIn(0.58f, 0.90f)
            else -> base.confidence
        }

        val mergedLabels = (labels + fullLabels).map { it.first }.distinct().take(4)
        val brightSkyCue = focusMetrics.topLuma - focusMetrics.botLuma > 0.22f && focusMetrics.topLuma > 0.60f
        val backlitCue = focusMetrics.topLuma - focusMetrics.centerLuma > 0.24f && focusMetrics.topLuma > 0.62f && focusMetrics.centerLuma < 0.48f
        val sunsetCue = focusMetrics.topWarmth > 0.20f && focusMetrics.topLuma in 0.28f..0.82f && focusMetrics.meanSat > 0.28f && focusMetrics.topLuma > focusMetrics.botLuma * 1.08f
        val lowLightCue = focusMetrics.meanLuma < 0.26f
        val docHeuristic = base.subjectLabel == "Document"
        val smartOut = SmartFrameGuideEngine.evaluate(
            SmartFrameGuideEngine.SmartGuideInput(
                subjectBox = effectiveTargetBox,
                hasTappedPoint = tappedPoint != null,
                faceCount = if (prioritizeTappedObj) 0 else faces.size,
                primaryFaceBox = primaryFace?.box,
                eyeY = primaryFace?.eyeCenterY,
                detectedByObjectModel = primaryFace != null || bestObject != null,
                aiLabels = mergedLabels,
                fallbackLabel = finalSubject,
                currentLens = effLens,
                currentZoomRatio = currentZoomRatio,
                captureMode = effMode,
                rollDeg = rollDeg,
                pitchDeg = pitchDeg,
                meanLuma = focusMetrics.meanLuma,
                isBrightSky = brightSkyCue,
                isBacklit = backlitCue,
                isSunset = sunsetCue,
                isDocumentHeuristic = docHeuristic,
                isLowLight = lowLightCue,
                hasShakeRisk = hasShakeRisk,
                iso = iso,
                subjectSharpness = focusMetrics.subjectSharpness,
                liveFocusDist = liveFocusDist,
                minFocusDist = minFocusDist,
                velX = velX,
                velY = velY,
                detectionConfidence = finalConf,
                maxZoom = maxZoom,
                minZoom = minZoom,
                visibleCrop = visibleCrop
            )
        )

        // SmartFrameGuideEngine is the single source of truth for zoom prompts so bogus legacy
        // `recommendedZoomRatio` chips (e.g. `→ 0.5×` on a wall or `→ 2×` on flat paper) never appear.
        val smartWantsZoom = smartOut.actionType == SmartFrameGuideEngine.GuideActionType.ZOOM_2X ||
            smartOut.actionType == SmartFrameGuideEngine.GuideActionType.ZOOM_TO_FIT
        val effectiveRecZoom = when {
            smartOut.targetZoomRatio != null -> smartOut.targetZoomRatio
            smartOut.scenario != SmartFrameGuideEngine.SmartScenario.UNKNOWN && !smartWantsZoom -> currentZoomRatio
            else -> base.recommendedZoomRatio
        }
        val effectiveRecLens = when {
            smartOut.targetZoomRatio != null -> CompositionScanner.effectiveLensKind(LensKind.WIDE, smartOut.targetZoomRatio)
            smartOut.scenario != SmartFrameGuideEngine.SmartScenario.UNKNOWN && !smartWantsZoom -> effLens
            else -> base.recommendedLens
        }

        return base.copy(
            targetBox = effectiveTargetBox,
            idealBox = if (smartOut.showFrame) smartOut.targetFrame else null,
            recommendedLens = effectiveRecLens,
            recommendedZoomRatio = effectiveRecZoom,
            subjectLabel = finalSubject,
            instruction = if (smartOut.shortHint.isNotEmpty()) smartOut.shortHint else finalTip,
            confidence = finalConf,
            source = if (primaryFace != null || bestObject != null || specificLabel != null) {
                ScanSource.OFFLINE_AI
            } else {
                ScanSource.ON_DEVICE
            },
            readiness = if (smartOut.isReady) FrameReadiness.OPTIMAL else readinessResult.readiness,
            readinessScore = readinessResult.score,
            focusX = focusX.coerceIn(0.05f, 0.95f),
            focusY = focusY.coerceIn(0.05f, 0.95f),
            focusSharpness = focusMetrics.subjectSharpness,
            isSubjectInFocus = isFocused,
            aiLabels = mergedLabels,
            detectedByObjectModel = primaryFace != null || bestObject != null,
            smartScenario = smartOut.scenario.name,
            shortHint = smartOut.shortHint.ifBlank { null },
            isGuideReady = smartOut.isReady,
            showTargetFrame = smartOut.showFrame,
            guideActionLabel = smartOut.actionLabel,
            guideActionType = smartOut.actionType.name.takeIf { smartOut.actionType != SmartFrameGuideEngine.GuideActionType.NONE },
            guideArrowX = smartOut.arrowDx,
            guideArrowY = smartOut.arrowDy,
            digitalZoomWarning = smartOut.digitalZoomWarning
        )
    }

    /**
     * Pure deterministic Frame Readiness scorer (0..100) exposed for unit testing.
     * Ensures Green (OPTIMAL) is only shown when framing, horizon level, focus sharpness,
     * exposure, and lens/zoom choice are genuinely great.
     */
    fun evaluateReadiness(
        targetBox: NormalizedBox,
        rollDeg: Float,
        subjectSharpness: Float,
        frameSharpness: Float,
        meanLuma: Float,
        clippedHighRatio: Float,
        needsLensSwitch: Boolean,
        edgeClipped: Boolean,
        hasShakeRisk: Boolean,
        iso: Int,
        hasFace: Boolean
    ): ReadinessResult {
        var score = 100
        var priorityTip: String? = null

        // 1) Focus & sharpness check (most important!)
        val relativeFocus = if (frameSharpness > 0.08f) subjectSharpness / frameSharpness else 1.0f
        when {
            subjectSharpness < 0.16f -> {
                score -= 36
                priorityTip = if (hasFace) "Face soft — tap FOCUS" else "Soft focus — tap FOCUS"
            }
            subjectSharpness < 0.24f || relativeFocus < 0.72f -> {
                score -= 22
                priorityTip = if (hasFace) "Tap FOCUS to lock eyes" else "Focus slightly soft — tap FOCUS"
            }
            relativeFocus < 0.88f -> {
                score -= 8
            }
        }

        // 2) Shake / motion blur risk
        if (hasShakeRisk) {
            score -= 24
            if (priorityTip == null) priorityTip = "Hold steady — slow shutter"
        }

        // 3) Exposure / darkness / highlight clip
        when {
            meanLuma < 0.14f -> {
                score -= 32
                if (priorityTip == null) priorityTip = "Too dark — switch to NIGHT"
            }
            meanLuma < 0.23f || iso >= 2400 -> {
                score -= 16
                if (priorityTip == null) priorityTip = "Low light — hold steady or NIGHT"
            }
            clippedHighRatio > 0.22f -> {
                score -= 18
                if (priorityTip == null) priorityTip = "Bright highlights — lower EV"
            }
        }

        // 4) Horizon tilt check
        val absTilt = abs(rollDeg)
        when {
            absTilt > 5.0f -> {
                score -= 24
                if (priorityTip == null) priorityTip = "↻ Level horizon (${absTilt.toInt()}° tilt)"
            }
            absTilt > 2.2f -> {
                score -= 12
                if (priorityTip == null) priorityTip = "↻ Straighten slightly (${absTilt.toInt()}°)"
            }
        }

        // 5) Framing alignment (thirds / center balance + edge clipping)
        if (edgeClipped) {
            score -= 18
            if (priorityTip == null) priorityTip = "↔ Subject near edge — step back"
        }
        val dx = abs(targetBox.centerX - 0.5f)
        val dy = abs(targetBox.centerY - 0.5f)
        val isSignificantlyOffCenter = dx > 0.22f || dy > 0.22f
        if (isSignificantlyOffCenter) {
            score -= 16
            if (priorityTip == null) {
                priorityTip = when {
                    targetBox.centerX - 0.5f > 0.22f -> "→ Pan right to center"
                    targetBox.centerX - 0.5f < -0.22f -> "← Pan left to center"
                    targetBox.centerY - 0.5f > 0.22f -> "↓ Tilt down to center"
                    else -> "↑ Tilt up to center"
                }
            }
        } else if (dx > 0.14f || dy > 0.14f) {
            score -= 6
        }

        // 6) Suboptimal lens / zoom suggestion
        if (needsLensSwitch) {
            score -= 14
        }

        val clamped = score.coerceIn(0, 100)
        val readiness = when {
            clamped >= 82 && !needsLensSwitch && !hasShakeRisk && !edgeClipped &&
                !isSignificantlyOffCenter && absTilt <= 2.5f && subjectSharpness >= 0.24f -> FrameReadiness.OPTIMAL
            clamped >= 52 -> FrameReadiness.ADJUST
            else -> FrameReadiness.POOR
        }
        return ReadinessResult(
            readiness = readiness,
            score = clamped,
            tipOverride = priorityTip
        )
    }

    private data class FocusGridStats(
        val peakX: Float,
        val peakY: Float,
        val subjectSharpness: Float,
        val frameSharpness: Float,
        val meanLuma: Float,
        val clippedHighRatio: Float,
        val topLuma: Float,
        val botLuma: Float,
        val centerLuma: Float,
        val topWarmth: Float,
        val meanSat: Float
    )

    private fun analyzeFocusGrid(frame: Bitmap, targetBox: NormalizedBox): FocusGridStats {
        val gw = 72
        val gh = (72f * frame.height.coerceAtLeast(1) / frame.width.coerceAtLeast(1)).toInt().coerceIn(48, 108)
        val small = Bitmap.createScaledBitmap(frame, gw, gh, true)
        val px = IntArray(gw * gh)
        try {
            small.getPixels(px, 0, gw, 0, 0, gw, gh)
        } finally {
            if (small !== frame && !small.isRecycled) small.recycle()
        }

        val luma = FloatArray(gw * gh)
        var sumL = 0f
        var sumSat = 0f
        var topL = 0f; var topW = 0f; var topCnt = 0
        var botL = 0f; var botCnt = 0
        var ctrL = 0f; var ctrCnt = 0
        var clippedHi = 0
        val inv255 = 1f / 255f
        val topLim = gh / 3
        val botLim = (gh * 2) / 3
        val cx0 = gw / 4; val cx1 = (gw * 3) / 4
        val cy0 = gh / 4; val cy1 = (gh * 3) / 4

        for (y in 0 until gh) {
            val rowOff = y * gw
            val inTop = y < topLim
            val inBot = y >= botLim
            val inCtrY = y in cy0..cy1
            for (x in 0 until gw) {
                val i = rowOff + x
                val c = px[i]
                val r = ((c ushr 16) and 0xFF) * inv255
                val g = ((c ushr 8) and 0xFF) * inv255
                val b = (c and 0xFF) * inv255
                val l = 0.299f * r + 0.587f * g + 0.114f * b
                luma[i] = l
                sumL += l
                if (l > 0.94f) clippedHi++
                val maxC = max(r, max(g, b))
                val minC = kotlin.math.min(r, kotlin.math.min(g, b))
                sumSat += if (maxC > 0f) (maxC - minC) / maxC else 0f
                if (inTop) { topL += l; topW += (r - b); topCnt++ }
                if (inBot) { botL += l; botCnt++ }
                if (inCtrY && x in cx0..cx1) { ctrL += l; ctrCnt++ }
            }
        }

        var boxLapSum = 0f
        var boxLapCnt = 0
        var allLapSum = 0f
        var allLapCnt = 0
        var peakVal = -1f
        var peakX = targetBox.centerX
        var peakY = targetBox.centerY

        val bx0 = (targetBox.left * gw).toInt().coerceIn(1, gw - 2)
        val bx1 = (targetBox.right * gw).toInt().coerceIn(bx0 + 1, gw - 2)
        val by0 = (targetBox.top * gh).toInt().coerceIn(1, gh - 2)
        val by1 = (targetBox.bottom * gh).toInt().coerceIn(by0 + 1, gh - 2)

        for (y in 1 until gh - 1) {
            val row = y * gw
            for (x in 1 until gw - 1) {
                val idx = row + x
                val lap = abs(4f * luma[idx] - luma[idx - 1] - luma[idx + 1] - luma[idx - gw] - luma[idx + gw])
                allLapSum += lap
                allLapCnt++
                if (x in bx0..bx1 && y in by0..by1) {
                    boxLapSum += lap
                    boxLapCnt++
                    if (x % 3 == 0 && y % 3 == 0 && lap > peakVal) {
                        peakVal = lap
                        peakX = x.toFloat() / gw
                        peakY = y.toFloat() / gh
                    }
                }
            }
        }

        val normBox = ((boxLapSum / boxLapCnt.coerceAtLeast(1)) / 0.11f).coerceIn(0f, 1f)
        val normAll = ((allLapSum / allLapCnt.coerceAtLeast(1)) / 0.11f).coerceIn(0f, 1f)

        val n = px.size.coerceAtLeast(1)
        return FocusGridStats(
            peakX = peakX.coerceIn(0.08f, 0.92f),
            peakY = peakY.coerceIn(0.08f, 0.92f),
            subjectSharpness = normBox,
            frameSharpness = normAll,
            meanLuma = sumL / n,
            clippedHighRatio = clippedHi.toFloat() / n,
            topLuma = topL / topCnt.coerceAtLeast(1),
            botLuma = botL / botCnt.coerceAtLeast(1),
            centerLuma = ctrL / ctrCnt.coerceAtLeast(1),
            topWarmth = topW / topCnt.coerceAtLeast(1),
            meanSat = sumSat / n
        )
    }

    private suspend fun detectFaces(frame: Bitmap): List<FaceHint> {
        val input = InputImage.fromBitmap(frame, 0)
        return detectFacesFromInput(input, frame.width, frame.height, mirrorX = false)
    }

    private suspend fun detectFacesFromInput(
        input: InputImage,
        uprightW: Int,
        uprightH: Int,
        mirrorX: Boolean
    ): List<FaceHint> = suspendCancellableCoroutine { cont ->
        val detector = faceDetector()
        val fw = uprightW.coerceAtLeast(1).toFloat()
        val fh = uprightH.coerceAtLeast(1).toFloat()
        detector.process(input)
            .addOnSuccessListener { faces ->
                val hints = faces.map { f ->
                    val r = f.boundingBox
                    val rawL = r.left / fw
                    val rawR = r.right / fw
                    val nb = if (mirrorX) {
                        NormalizedBox(1f - rawR, r.top / fh, 1f - rawL, r.bottom / fh).clamped()
                    } else {
                        NormalizedBox(rawL, r.top / fh, rawR, r.bottom / fh).clamped()
                    }
                    FaceHint(
                        box = nb,
                        eyeCenterX = nb.centerX,
                        eyeCenterY = (nb.top + nb.height * 0.38f).coerceIn(0.05f, 0.95f)
                    )
                }
                if (cont.isActive) cont.resume(hints)
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume(emptyList())
            }
    }

    private suspend fun detectObjects(frame: Bitmap): List<UniversalObjectDetector.CandidateObject> {
        val input = InputImage.fromBitmap(frame, 0)
        return detectObjectsFromInput(input, frame.width, frame.height, mirrorX = false)
    }

    private suspend fun detectObjectsFromInput(
        input: InputImage,
        uprightW: Int,
        uprightH: Int,
        mirrorX: Boolean
    ): List<UniversalObjectDetector.CandidateObject> = suspendCancellableCoroutine { cont ->
        val detector = objectDetector()
        val fw = uprightW.coerceAtLeast(1).toFloat()
        val fh = uprightH.coerceAtLeast(1).toFloat()
        detector.process(input)
            .addOnSuccessListener { objects ->
                val cands = objects.map { obj ->
                    val r = obj.boundingBox
                    val rawL = r.left / fw
                    val rawR = r.right / fw
                    val nb = if (mirrorX) {
                        NormalizedBox(1f - rawR, r.top / fh, 1f - rawL, r.bottom / fh).clamped()
                    } else {
                        NormalizedBox(rawL, r.top / fh, rawR, r.bottom / fh).clamped()
                    }
                    val bestLbl = obj.labels.maxByOrNull { it.confidence }
                    UniversalObjectDetector.CandidateObject(
                        box = nb,
                        label = bestLbl?.text,
                        confidence = bestLbl?.confidence ?: 0.65f
                    )
                }
                if (cont.isActive) cont.resume(cands)
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume(emptyList())
            }
    }

    private suspend fun detectLabelsOnRegion(frame: Bitmap, box: NormalizedBox): List<Pair<String, Float>> {
        val w = frame.width
        val h = frame.height
        val padX = box.width * 0.14f
        val padY = box.height * 0.14f
        val x0 = ((box.left - padX) * w).toInt().coerceIn(0, (w - 32).coerceAtLeast(0))
        val y0 = ((box.top - padY) * h).toInt().coerceIn(0, (h - 32).coerceAtLeast(0))
        val x1 = ((box.right + padX) * w).toInt().coerceIn((x0 + 32).coerceAtMost(w), w)
        val y1 = ((box.bottom + padY) * h).toInt().coerceIn((y0 + 32).coerceAtMost(h), h)
        val cw = x1 - x0
        val ch = y1 - y0
        if (cw < 32 || ch < 32 || (cw >= w * 0.90f && ch >= h * 0.90f)) {
            return emptyList()
        }
        val crop = runCatching { Bitmap.createBitmap(frame, x0, y0, cw, ch) }.getOrNull() ?: return emptyList()
        return try {
            detectTopLabels(crop)
        } finally {
            if (crop !== frame && !crop.isRecycled) crop.recycle()
        }
    }

    private suspend fun detectTopLabels(frame: Bitmap): List<Pair<String, Float>> {
        val input = InputImage.fromBitmap(frame, 0)
        return detectTopLabelsFromInput(input)
    }

    private suspend fun detectTopLabelsFromInput(input: InputImage): List<Pair<String, Float>> =
        suspendCancellableCoroutine { cont ->
            val labeler = imageLabeler()
            labeler.process(input)
                .addOnSuccessListener { labels ->
                    val sorted = labels
                        .filter { it.text.lowercase() !in VAGUE_LABELS }
                        .sortedByDescending { it.confidence }
                        .take(5)
                        .map { it.text to it.confidence }
                    if (cont.isActive) cont.resume(sorted)
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(emptyList())
                }
        }
}
