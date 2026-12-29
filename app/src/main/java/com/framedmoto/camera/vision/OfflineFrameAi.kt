package com.framedmoto.camera.vision

import android.graphics.Bitmap
import android.graphics.Color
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 100% Offline Multi-Model AI Frame & Focus Engine.
 *
 * Combines bundled neural models already inside Frame50 (zero download, zero internet):
 * 1) ML Kit Image Labeling (17.0.9, 400+ classes) -> identifies real subjects (Dog, Food, Flower, Text, etc.)
 * 2) ML Kit Face Detection (16.1.7) -> pinpoints exact face/eye focus coordinates & Portrait headroom
 * 3) Laplacian local sharpness & exposure map -> measures whether the AI subject is actually in focus,
 *    scores true FrameReadiness (OPTIMAL green / ADJUST amber / POOR red), and guides AF targeting.
 *
 * ML Kit clients are cached as lazy singletons to avoid per-tick TFLite/XNNPack model reload churn
 * (which previously caused ~700MB native heap allocation & GC stalls during live preview).
 */
object OfflineFrameAi {

    private val clientLock = Any()
    @Volatile private var cachedFaceDetector: FaceDetector? = null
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

    private fun imageLabeler(): ImageLabeler {
        cachedImageLabeler?.let { return it }
        synchronized(clientLock) {
            cachedImageLabeler?.let { return it }
            val opts = ImageLabelerOptions.Builder().setConfidenceThreshold(0.50f).build()
            return ImageLabeling.getClient(opts).also { cachedImageLabeler = it }
        }
    }

    /** Release cached ML Kit native interpreters (call on ViewModel teardown if desired). */
    fun releaseClients() {
        synchronized(clientLock) {
            cachedFaceDetector?.let { runCatching { it.close() } }
            cachedFaceDetector = null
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
     * Zero-UI-stall live NV21 evaluation: feeds YUV/NV21 directly to ML Kit (no Bitmap conversion
     * warnings or TextureView.getBitmap() readback) and builds a tiny upright bitmap off-thread.
     */
    suspend fun analyzeLiveFrame(
        analysis: com.framedmoto.camera.camera.Camera2Controller.AnalysisFrame,
        currentLens: LensKind,
        currentZoomRatio: Float,
        rollDeg: Float,
        hasShakeRisk: Boolean = false,
        iso: Int = 100,
        runImageLabeler: Boolean = true,
        isPortraitMode: Boolean = false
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

        // Run FaceDetector & ImageLabeler concurrently instead of sequentially (~2x lower latency)
        val (faces, labels) = coroutineScope {
            val facesDeferred = async {
                runCatching { detectFacesFromInput(input, uprightW, uprightH, analysis.isFront) }.getOrDefault(emptyList())
            }
            val labelsDeferred = if (runImageLabeler) {
                async<List<Pair<String, Float>>> {
                    runCatching { detectTopLabelsFromInput(input) }.getOrDefault(emptyList())
                }
            } else null
            facesDeferred.await() to (labelsDeferred?.await() ?: emptyList())
        }

        val smallBmp = analysis.toUprightBitmap(240, 320)
        try {
            scoreWithSignals(
                frame = smallBmp,
                faces = faces,
                labels = labels,
                currentLens = currentLens,
                currentZoomRatio = currentZoomRatio,
                rollDeg = rollDeg,
                hasShakeRisk = hasShakeRisk,
                iso = iso,
                isPortraitMode = isPortraitMode
            )
        } finally {
            if (!smallBmp.isRecycled) smallBmp.recycle()
        }
    }

    /**
     * Full offline AI frame + focus evaluation on a live viewfinder snapshot.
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
        isPortraitMode: Boolean = false
    ): ScanResult? = withContext(Dispatchers.Default) {
        val (faces, labels) = coroutineScope {
            val facesDeferred = async {
                runCatching { detectFaces(frame) }.getOrDefault(emptyList())
            }
            val labelsDeferred = if (runImageLabeler) {
                async<List<Pair<String, Float>>> {
                    runCatching { detectTopLabels(frame) }.getOrDefault(emptyList())
                }
            } else null
            facesDeferred.await() to (labelsDeferred?.await() ?: emptyList())
        }
        scoreWithSignals(
            frame = frame,
            faces = faces,
            labels = labels,
            currentLens = currentLens,
            currentZoomRatio = currentZoomRatio,
            rollDeg = rollDeg,
            hasShakeRisk = hasShakeRisk,
            iso = iso,
            isPortraitMode = isPortraitMode
        )
    }

    /** Shared singleton face-box lookup for CompositionScanner / SceneEnhanceEngine. */
    internal suspend fun detectFaceBoxesShared(frame: Bitmap): List<NormalizedBox> =
        runCatching { detectFaces(frame).map { it.box } }.getOrDefault(emptyList())

    /** Shared singleton image-label lookup for SceneEnhanceEngine (avoids reloading TFLite clients). */
    internal suspend fun detectLabelsShared(frame: Bitmap): List<Pair<String, Float>> =
        runCatching { detectTopLabels(frame) }.getOrDefault(emptyList())

    private fun scoreWithSignals(
        frame: Bitmap,
        faces: List<FaceHint>,
        labels: List<Pair<String, Float>>,
        currentLens: LensKind,
        currentZoomRatio: Float,
        rollDeg: Float,
        hasShakeRisk: Boolean,
        iso: Int,
        isPortraitMode: Boolean = false
    ): ScanResult? {
        val base = CompositionScanner.scanLiveWithFaces(
            frame = frame,
            currentLens = currentLens,
            currentZoomRatio = currentZoomRatio,
            faceBoxes = faces.map { it.box },
            isPortraitMode = isPortraitMode,
            aiLabels = labels.map { it.first }
        ) ?: return null

        val effLens = CompositionScanner.effectiveLensKind(currentLens, currentZoomRatio)

        // Compute exact AI focal point (eyes of largest face OR sharpest salient cluster inside targetBox)
        val focusMetrics = analyzeFocusGrid(frame, base.targetBox)
        val primaryFace = faces.maxByOrNull { it.box.width * it.box.height }
        // Suppress bogus "SKY / MONOCHROME · Leading Lines · REFOCUS" on covered / noisy dark-desk frames
        if (primaryFace == null && (focusMetrics.meanLuma < 0.06f || (iso >= 12800 && focusMetrics.meanLuma < 0.16f))) {
            return null
        }
        val focusX = primaryFace?.eyeCenterX ?: focusMetrics.peakX
        val focusY = primaryFace?.eyeCenterY ?: focusMetrics.peakY

        // Identify crisp human-friendly subject label from ML Kit neural model when confident
        val topLabelEntry = labels.firstOrNull { (txt, conf) ->
            conf >= 0.55f && txt.lowercase() !in setOf("event", "room", "interior", "pattern", "space")
        }
        val topLabel = topLabelEntry?.first
        val finalSubject = when {
            primaryFace != null && faces.size >= 2 -> "Group (${faces.size})"
            primaryFace != null -> if (base.subjectLabel.contains("Backlit")) "Backlit Portrait" else "Portrait"
            topLabel != null -> topLabel
            else -> base.subjectLabel
        }

        // Compute TRUE FrameReadiness (check raw face box for clipping on close-up portraits, not padded torso box!)
        val isCloseUpFace = primaryFace != null && (primaryFace.box.height >= 0.34f || primaryFace.box.width >= 0.36f)
        val edgeClipped = if (primaryFace != null && isCloseUpFace) {
            primaryFace.box.left <= 0.02f || primaryFace.box.right >= 0.98f || primaryFace.box.top <= 0.02f
        } else {
            base.targetBox.left <= 0.03f || base.targetBox.right >= 0.97f ||
                base.targetBox.top <= 0.03f || base.targetBox.bottom >= 0.97f
        }
        val needsLensSwitch = if (isPortraitMode && primaryFace != null) {
            abs(currentZoomRatio - base.recommendedZoomRatio) >= 0.45f
        } else {
            effLens != base.recommendedLens || abs(currentZoomRatio - base.recommendedZoomRatio) >= 1.2f
        }
        val readinessResult = evaluateReadiness(
            targetBox = base.targetBox,
            rollDeg = rollDeg,
            subjectSharpness = focusMetrics.subjectSharpness,
            frameSharpness = focusMetrics.frameSharpness,
            meanLuma = focusMetrics.meanLuma,
            clippedHighRatio = focusMetrics.clippedHighRatio,
            needsLensSwitch = needsLensSwitch,
            edgeClipped = edgeClipped,
            hasShakeRisk = hasShakeRisk,
            iso = iso,
            hasFace = primaryFace != null
        )

        val isFocused = focusMetrics.subjectSharpness >= 0.24f &&
            (focusMetrics.frameSharpness < 0.12f || focusMetrics.subjectSharpness >= focusMetrics.frameSharpness * 0.72f)

        val finalTip = readinessResult.tipOverride ?: base.instruction
        val finalConf = when {
            primaryFace != null -> 0.93f
            topLabelEntry != null -> topLabelEntry.second.coerceIn(0.65f, 0.95f)
            else -> base.confidence
        }

        return base.copy(
            subjectLabel = finalSubject,
            instruction = finalTip,
            confidence = finalConf,
            source = if (primaryFace != null || topLabel != null) ScanSource.OFFLINE_AI else ScanSource.ON_DEVICE,
            readiness = readinessResult.readiness,
            readinessScore = readinessResult.score,
            focusX = focusX.coerceIn(0.05f, 0.95f),
            focusY = focusY.coerceIn(0.05f, 0.95f),
            focusSharpness = focusMetrics.subjectSharpness,
            isSubjectInFocus = isFocused,
            aiLabels = labels.take(3).map { it.first }
        )
    }

    /**
     * Pure deterministic Frame Readiness scorer (0..100) exposed for unit testing.
     * Ensures Green (OPTIMAL) is only shown when framing, horizon level, focus sharpness,
     * exposure, and lens choice are genuinely great.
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

        // 6) Suboptimal lens suggestion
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
        val clippedHighRatio: Float
    )

    private fun analyzeFocusGrid(frame: Bitmap, targetBox: NormalizedBox): FocusGridStats {
        val gw = 72
        val gh = 96
        val small = Bitmap.createScaledBitmap(frame, gw, gh, true)
        val px = IntArray(gw * gh)
        small.getPixels(px, 0, gw, 0, 0, gw, gh)
        if (small !== frame) small.recycle()

        val luma = FloatArray(gw * gh)
        var sumL = 0f
        var clippedHi = 0
        for (i in px.indices) {
            val c = px[i]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            val l = (0.299f * r + 0.587f * g + 0.114f * b) * (1f / 255f)
            luma[i] = l
            sumL += l
            if (l > 0.94f) clippedHi++
        }

        // Laplacian focus sharpness inside targetBox vs full frame + find sharpest focus peak inside box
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
                    // Sample 3x3 local cluster energy for stable peak focus target
                    if (x % 3 == 0 && y % 3 == 0 && lap > peakVal) {
                        peakVal = lap
                        peakX = x.toFloat() / gw
                        peakY = y.toFloat() / gh
                    }
                }
            }
        }

        // Normalize Laplacian mean to intuitive 0..1 sharpness scale
        val normBox = ((boxLapSum / boxLapCnt.coerceAtLeast(1)) / 0.11f).coerceIn(0f, 1f)
        val normAll = ((allLapSum / allLapCnt.coerceAtLeast(1)) / 0.11f).coerceIn(0f, 1f)

        return FocusGridStats(
            peakX = peakX.coerceIn(0.08f, 0.92f),
            peakY = peakY.coerceIn(0.08f, 0.92f),
            subjectSharpness = normBox,
            frameSharpness = normAll,
            meanLuma = sumL / px.size.coerceAtLeast(1),
            clippedHighRatio = clippedHi.toFloat() / px.size.coerceAtLeast(1)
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

    private suspend fun detectTopLabels(frame: Bitmap): List<Pair<String, Float>> {
        val input = InputImage.fromBitmap(frame, 0)
        return detectTopLabelsFromInput(input)
    }

    private suspend fun detectTopLabelsFromInput(input: InputImage): List<Pair<String, Float>> =
        suspendCancellableCoroutine { cont ->
            val labeler = imageLabeler()
            labeler.process(input)
                .addOnSuccessListener { labels ->
                    val sorted = labels.sortedByDescending { it.confidence }.take(5).map { it.text to it.confidence }
                    if (cont.isActive) cont.resume(sorted)
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(emptyList())
                }
        }
}
