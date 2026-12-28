package com.framedmoto.camera.vision

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import com.framedmoto.camera.data.BurstFrameScore
import com.framedmoto.camera.data.BurstSavedFrame
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Full Best-Frame scorer run on the top-5 burst candidates (background thread, OOM-safe).
 * Evaluates:
 * - Sharpness (Laplacian variance)
 * - Exposure (mid-key balance & clipping penalty)
 * - Motion blur (single-frame directional smear anisotropy blended with burst stability)
 * - Open eyes & smile probabilities (on-device ML Kit Face Detection 16.1.7)
 */
object BestFrameScorer {

    suspend fun rankTopFrames(
        frames: List<BurstSavedFrame>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): List<BurstSavedFrame> = withContext(Dispatchers.Default) {
        if (frames.isEmpty()) return@withContext emptyList()

        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setMinFaceSize(0.08f)
            .build()
        val detector = FaceDetection.getClient(options)

        try {
            val scored = frames.mapIndexed { idx, frame ->
                val bmp = decodeScaled(frame.filePath, maxEdge = 960)
                val updatedScore = if (bmp != null) {
                    try {
                        scoreBitmapWithFaces(bmp, frame.score.motionStabilityScore, detector)
                    } finally {
                        bmp.recycle()
                    }
                } else {
                    frame.score
                }
                onProgress(idx + 1, frames.size)
                frame.copy(score = updatedScore)
            }
            scored
                .sortedByDescending { it.score.totalScore }
                .mapIndexed { rank, item -> item.copy(index = rank) }
        } finally {
            runCatching { detector.close() }
        }
    }

    private suspend fun scoreBitmapWithFaces(
        bmp: Bitmap,
        burstMotionStability: Float,
        detector: com.google.mlkit.vision.face.FaceDetector
    ): BurstFrameScore {
        // 1) Compute pixel metrics on a crisp ~384px copy for speed
        val metricBmp = if (max(bmp.width, bmp.height) > 384) {
            val scale = 384f / max(bmp.width, bmp.height)
            Bitmap.createScaledBitmap(
                bmp,
                (bmp.width * scale).toInt().coerceAtLeast(16),
                (bmp.height * scale).toInt().coerceAtLeast(16),
                true
            )
        } else {
            bmp
        }

        val (sharpness, exposure, antiBlur) = try {
            computeImageMetrics(metricBmp, burstMotionStability)
        } finally {
            if (metricBmp !== bmp) metricBmp.recycle()
        }

        // 2) Run ML Kit Face Detection for open eyes & smile probabilities
        val faces = detectFacesSafe(detector, bmp)
        var eyesSum = 0f
        var eyesCount = 0
        var smileSum = 0f
        var smileCount = 0

        for (face in faces) {
            val lEye = face.leftEyeOpenProbability
            val rEye = face.rightEyeOpenProbability
            if (lEye != null && rEye != null) {
                // Penalize single-eye winks/blinks slightly by weighting minimum eye
                val eyeScore = (min(lEye, rEye) * 0.6f + (lEye + rEye) * 0.2f).coerceIn(0f, 1f)
                eyesSum += eyeScore
                eyesCount++
            } else if (lEye != null || rEye != null) {
                eyesSum += (lEye ?: rEye ?: 0.5f).coerceIn(0f, 1f)
                eyesCount++
            }
            face.smilingProbability?.let {
                smileSum += it.coerceIn(0f, 1f)
                smileCount++
            }
        }

        val eyesOpen = if (eyesCount > 0) eyesSum / eyesCount else null
        val smile = if (smileCount > 0) smileSum / smileCount else null

        // Adaptive weighting: portraits prioritize eyes open & smile strongly
        val rawTotal = if (faces.isNotEmpty() && (eyesOpen != null || smile != null)) {
            val eVal = eyesOpen ?: 0.5f
            val sVal = smile ?: 0.5f
            val blinkPenalty = if (eyesOpen != null && eyesOpen < 0.35f) 0.16f else 0f
            (sharpness * 0.35f +
                exposure * 0.15f +
                antiBlur * 0.15f +
                eVal * 0.20f +
                sVal * 0.15f -
                blinkPenalty).coerceIn(0f, 1f)
        } else {
            (sharpness * 0.55f + exposure * 0.25f + antiBlur * 0.20f).coerceIn(0f, 1f)
        }

        return BurstFrameScore(
            totalScore = rawTotal * 100f,
            sharpnessScore = sharpness,
            exposureScore = exposure,
            motionStabilityScore = antiBlur,
            eyesOpenScore = eyesOpen,
            smileScore = smile,
            faceCount = faces.size
        )
    }

    private fun computeImageMetrics(bmp: Bitmap, burstMotionStability: Float): Triple<Float, Float, Float> {
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)

        val luma = FloatArray(w * h)
        var sumLuma = 0.0
        var clippedHi = 0
        var clippedLo = 0

        for (i in px.indices) {
            val c = px[i]
            val l = 0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)
            luma[i] = l
            sumLuma += l
            if (l >= 248f) clippedHi++
            if (l <= 8f) clippedLo++
        }

        // Laplacian variance (sharpness) + Sobel directional smear (motion blur)
        var lapSum = 0.0
        var lapSqSum = 0.0
        var gxEnergy = 0.0
        var gyEnergy = 0.0
        var count = 0

        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val lap = (
                    -luma[row - w + x] -
                        luma[row + x - 1] +
                        4f * luma[row + x] -
                        luma[row + x + 1] -
                        luma[row + w + x]
                    ).toDouble()
                lapSum += lap
                lapSqSum += lap * lap

                val gx = abs(luma[row + x + 1] - luma[row + x - 1]).toDouble()
                val gy = abs(luma[row + w + x] - luma[row - w + x]).toDouble()
                gxEnergy += gx
                gyEnergy += gy
                count++
            }
        }

        val lapMean = if (count > 0) lapSum / count else 0.0
        val lapVar = if (count > 0) (lapSqSum / count - lapMean * lapMean).coerceAtLeast(0.0) else 0.0
        val sharpness = (lapVar / (lapVar + 260.0)).toFloat().coerceIn(0f, 1f)

        // Histogram exposure score
        val totalPx = (w * h).toFloat()
        val meanLuma = (sumLuma / totalPx).toFloat()
        val midScore = (1f - abs(meanLuma - 126f) / 126f).coerceIn(0f, 1f)
        val clipPenalty = ((clippedHi + clippedLo) / totalPx) * 2.1f
        val exposure = (midScore - clipPenalty).coerceIn(0f, 1f)

        // Single-frame directional motion blur check (balanced edges ≈ 1.0, smeared streak < 0.6)
        val maxGrad = max(gxEnergy, gyEnergy).coerceAtLeast(1.0)
        val minGrad = min(gxEnergy, gyEnergy)
        val isotropy = (minGrad / maxGrad).toFloat().coerceIn(0f, 1f)
        val singleFrameAntiBlur = (isotropy * 0.65f + sharpness * 0.35f).coerceIn(0f, 1f)
        val antiBlur = (burstMotionStability * 0.55f + singleFrameAntiBlur * 0.45f).coerceIn(0f, 1f)

        return Triple(sharpness, exposure, antiBlur)
    }

    private suspend fun detectFacesSafe(
        detector: com.google.mlkit.vision.face.FaceDetector,
        bmp: Bitmap
    ): List<Face> = suspendCancellableCoroutine { cont ->
        val input = InputImage.fromBitmap(bmp, 0)
        detector.process(input)
            .addOnSuccessListener { faces ->
                if (cont.isActive) cont.resume(faces)
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume(emptyList())
            }
    }

    private fun decodeScaled(path: String, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val largest = max(bounds.outWidth, bounds.outHeight)
        if (largest <= 0) return null
        var sample = 1
        while (largest / sample > maxEdge * 1.4f) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return runCatching { BitmapFactory.decodeFile(path, opts) }.getOrNull()
    }
}
