package com.framedmoto.camera.vision

import com.framedmoto.camera.camera.Camera2Controller
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseDetector
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

data class PoseMatchResult(
    val scorePercent: Int,
    val isMatched: Boolean,
    val cue: String
)

/**
 * Real-time on-device ML Kit Pose Match Coach.
 * Compares live body limb vectors (upper arms, forearms, thighs, calves, shoulder tilt)
 * and head placement against the selected `PoseGuide` figure — lighting the shutter
 * mint green when the subject hits the pose!
 */
object PoseMatcher {

    private val lock = Any()
    @Volatile private var cachedDetector: PoseDetector? = null

    private fun detector(): PoseDetector {
        cachedDetector?.let { return it }
        synchronized(lock) {
            cachedDetector?.let { return it }
            val opts = PoseDetectorOptions.Builder()
                .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
                .build()
            return PoseDetection.getClient(opts).also { cachedDetector = it }
        }
    }

    fun release() {
        synchronized(lock) {
            cachedDetector?.let { runCatching { it.close() } }
            cachedDetector = null
        }
    }

    /** Pure limb-angle + position similarity scorer exposed for JVM unit testing. */
    fun scoreSimilarity(
        guide: PoseFigure,
        detected: PoseFigure,
        mirrored: Boolean = false
    ): PoseMatchResult {
        fun pt(p: PosePoint): PosePoint = if (mirrored) PosePoint(1f - p.x, p.y) else p

        val gShL = pt(guide.shoulderL); val gShR = pt(guide.shoulderR)
        val gElL = pt(guide.elbowL); val gElR = pt(guide.elbowR)
        val gHdL = pt(guide.handL); val gHdR = pt(guide.handR)
        val gHead = pt(guide.headCenter)

        fun segScore(a1: PosePoint, b1: PosePoint, a2: PosePoint, b2: PosePoint): Float {
            val ang1 = atan2((b1.y - a1.y).toDouble(), (b1.x - a1.x).toDouble())
            val ang2 = atan2((b2.y - a2.y).toDouble(), (b2.x - a2.x).toDouble())
            var diff = abs(ang1 - ang2)
            if (diff > Math.PI) diff = 2.0 * Math.PI - diff
            // Full score at 0°, gentle drop to 0 at >= 75°
            return (1.0 - (diff / Math.toRadians(75.0))).toFloat().coerceIn(0f, 1f)
        }

        val shTiltScore = segScore(gShL, gShR, detected.shoulderL, detected.shoulderR)
        val uArmL = segScore(gShL, gElL, detected.shoulderL, detected.elbowL)
        val fArmL = segScore(gElL, gHdL, detected.elbowL, detected.handL)
        val uArmR = segScore(gShR, gElR, detected.shoulderR, detected.elbowR)
        val fArmR = segScore(gElR, gHdR, detected.elbowR, detected.handR)

        val headDist = hypot(gHead.x - detected.headCenter.x, gHead.y - detected.headCenter.y)
        val headScore = (1f - headDist / 0.34f).coerceIn(0f, 1f)

        var total = shTiltScore * 0.16f + uArmL * 0.18f + fArmL * 0.14f +
            uArmR * 0.18f + fArmR * 0.14f + headScore * 0.20f
        var weightSum = 1.0f

        if (guide.hipL != null && guide.kneeL != null && detected.hipL != null && detected.kneeL != null) {
            val legL = segScore(pt(guide.hipL), pt(guide.kneeL), detected.hipL, detected.kneeL)
            total += legL * 0.14f
            weightSum += 0.14f
        }
        if (guide.hipR != null && guide.kneeR != null && detected.hipR != null && detected.kneeR != null) {
            val legR = segScore(pt(guide.hipR), pt(guide.kneeR), detected.hipR, detected.kneeR)
            total += legR * 0.14f
            weightSum += 0.14f
        }

        val pct = ((total / weightSum) * 100f).toInt().coerceIn(0, 100)
        val matched = pct >= 76
        val cue = when {
            matched -> "POSE MATCH $pct% · SHOOT"
            headDist > 0.18f -> if (detected.headCenter.x < gHead.x) "Step right →" else "← Step left"
            uArmL < 0.55f || uArmR < 0.55f -> "Adjust arm pose · $pct%"
            shTiltScore < 0.65f -> "Match shoulder angle · $pct%"
            else -> "Almost there · $pct%"
        }
        return PoseMatchResult(scorePercent = pct, isMatched = matched, cue = cue)
    }

    /** Runs bundled ML Kit Pose Detection directly on a live NV21 viewfinder frame. */
    suspend fun evaluateLiveFrame(
        analysis: Camera2Controller.AnalysisFrame,
        guide: PoseGuide,
        mirrored: Boolean
    ): PoseMatchResult? = suspendCancellableCoroutine { cont ->
        val input = InputImage.fromByteArray(
            analysis.nv21,
            analysis.width,
            analysis.height,
            analysis.rotationDeg,
            InputImage.IMAGE_FORMAT_NV21
        )
        val uprightW = (if (analysis.rotationDeg == 90 || analysis.rotationDeg == 270) analysis.height else analysis.width).coerceAtLeast(1).toFloat()
        val uprightH = (if (analysis.rotationDeg == 90 || analysis.rotationDeg == 270) analysis.width else analysis.height).coerceAtLeast(1).toFloat()
        val front = analysis.isFront

        detector().process(input)
            .addOnSuccessListener { pose ->
                fun lm(type: Int): PosePoint? {
                    val l = pose.getPoseLandmark(type) ?: return null
                    if (l.inFrameLikelihood < 0.45f) return null
                    val rawX = (l.position.x / uprightW).coerceIn(0f, 1f)
                    val x = if (front) 1f - rawX else rawX
                    val y = (l.position.y / uprightH).coerceIn(0f, 1f)
                    return PosePoint(x, y)
                }

                val nose = lm(PoseLandmark.NOSE)
                val sL = lm(PoseLandmark.LEFT_SHOULDER)
                val sR = lm(PoseLandmark.RIGHT_SHOULDER)
                val eL = lm(PoseLandmark.LEFT_ELBOW)
                val eR = lm(PoseLandmark.RIGHT_ELBOW)
                val wL = lm(PoseLandmark.LEFT_WRIST)
                val wR = lm(PoseLandmark.RIGHT_WRIST)

                if (nose == null || sL == null || sR == null || eL == null || eR == null || wL == null || wR == null) {
                    if (cont.isActive) cont.resume(null)
                    return@addOnSuccessListener
                }

                val detectedFig = PoseFigure(
                    headCenter = nose,
                    headRadius = 0.06f,
                    neck = PosePoint((sL.x + sR.x) * 0.5f, (sL.y + sR.y) * 0.5f),
                    shoulderL = sL,
                    shoulderR = sR,
                    elbowL = eL,
                    elbowR = eR,
                    handL = wL,
                    handR = wR,
                    hipL = lm(PoseLandmark.LEFT_HIP),
                    hipR = lm(PoseLandmark.RIGHT_HIP),
                    kneeL = lm(PoseLandmark.LEFT_KNEE),
                    kneeR = lm(PoseLandmark.RIGHT_KNEE)
                )
                val primary = guide.figures.first()
                if (cont.isActive) cont.resume(scoreSimilarity(primary, detectedFig, mirrored = mirrored))
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume(null)
            }
    }
}
