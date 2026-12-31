package com.framedmoto.camera.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.abs

/**
 * Optional 100% offline Blink Fix engine.
 * Detects closed eyes on a chosen photo via ML Kit Face Classification and softly feathers
 * open-eye patches from a matching open-eyed burst neighbor (only when explicitly enabled).
 */
object BlinkFixEngine {

    data class BlinkFixResult(
        val bitmap: Bitmap,
        val eyesFixedCount: Int,
        val statusMessage: String
    )

    suspend fun fixClosedEyes(
        target: Bitmap,
        donorCandidates: List<Bitmap>
    ): BlinkFixResult = withContext(Dispatchers.Default) {
        if (donorCandidates.isEmpty()) {
            return@withContext BlinkFixResult(target, 0, "No burst donor frames available")
        }
        val detector = FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .setMinFaceSize(0.08f)
                .build()
        )
        try {
            val targetFaces = detectFaces(detector, target)
            val blinking = targetFaces.filter {
                val l = it.leftEyeOpenProbability ?: 1f
                val r = it.rightEyeOpenProbability ?: 1f
                l < 0.35f || r < 0.35f
            }
            if (blinking.isEmpty()) {
                return@withContext BlinkFixResult(target, 0, "All eyes look open — no blink fix needed")
            }

            // Find best open-eyed donor frame
            var bestDonor: Bitmap? = null
            var bestDonorFaces: List<Face> = emptyList()
            var bestScore = -1f
            for (cand in donorCandidates) {
                val faces = detectFaces(detector, cand)
                val openScore = faces.mapNotNull { f ->
                    val l = f.leftEyeOpenProbability
                    val r = f.rightEyeOpenProbability
                    if (l != null && r != null) minOf(l, r) else null
                }.average().toFloat()
                if (faces.isNotEmpty() && openScore > bestScore && openScore >= 0.65f) {
                    bestScore = openScore
                    bestDonor = cand
                    bestDonorFaces = faces
                }
            }
            val donor = bestDonor ?: return@withContext BlinkFixResult(
                target, 0, "No open-eyed donor found in burst"
            )

            val out = target.copy(Bitmap.Config.ARGB_8888, true)
            val canvas = Canvas(out)
            val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            var fixed = 0

            for (tFace in blinking) {
                val dFace = bestDonorFaces.minByOrNull {
                    abs(it.boundingBox.centerX() - tFace.boundingBox.centerX()) +
                        abs(it.boundingBox.centerY() - tFace.boundingBox.centerY())
                } ?: continue
                val eyeW = (tFace.boundingBox.width() * 0.22f).coerceAtLeast(14f)
                val eyeH = (tFace.boundingBox.height() * 0.12f).coerceAtLeast(10f)

                val lClosed = (tFace.leftEyeOpenProbability ?: 1f) < 0.35f
                val rClosed = (tFace.rightEyeOpenProbability ?: 1f) < 0.35f
                if (lClosed && (dFace.leftEyeOpenProbability ?: 0f) >= 0.65f) {
                    val tp = tFace.getLandmark(FaceLandmark.LEFT_EYE)?.position
                    val dp = dFace.getLandmark(FaceLandmark.LEFT_EYE)?.position
                    if (tp != null && dp != null) {
                        blendEyePatch(canvas, donor, dp.x, dp.y, tp.x, tp.y, eyeW, eyeH, maskPaint)
                        fixed++
                    }
                }
                if (rClosed && (dFace.rightEyeOpenProbability ?: 0f) >= 0.65f) {
                    val tp = tFace.getLandmark(FaceLandmark.RIGHT_EYE)?.position
                    val dp = dFace.getLandmark(FaceLandmark.RIGHT_EYE)?.position
                    if (tp != null && dp != null) {
                        blendEyePatch(canvas, donor, dp.x, dp.y, tp.x, tp.y, eyeW, eyeH, maskPaint)
                        fixed++
                    }
                }
            }
            BlinkFixResult(
                bitmap = out,
                eyesFixedCount = fixed,
                statusMessage = if (fixed > 0) "Fixed $fixed closed eye(s)" else "Matched eyes were not open in donors"
            )
        } finally {
            runCatching { detector.close() }
        }
    }

    private fun blendEyePatch(
        dstCanvas: Canvas,
        donor: Bitmap,
        srcCx: Float,
        srcCy: Float,
        dstCx: Float,
        dstCy: Float,
        w: Float,
        h: Float,
        paint: Paint
    ) {
        val pw = w.toInt().coerceAtLeast(12)
        val ph = h.toInt().coerceAtLeast(8)
        val sx = (srcCx - pw * 0.5f).toInt().coerceIn(0, (donor.width - pw).coerceAtLeast(0))
        val sy = (srcCy - ph * 0.5f).toInt().coerceIn(0, (donor.height - ph).coerceAtLeast(0))
        val patch = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
        val pc = Canvas(patch)
        pc.drawBitmap(donor, Rect(sx, sy, sx + pw, sy + ph), Rect(0, 0, pw, ph), null)
        // Soft elliptical feather mask so seam blends naturally over skin
        val alphaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            shader = android.graphics.RadialGradient(
                pw * 0.5f, ph * 0.5f, maxOf(pw, ph) * 0.52f,
                intArrayOf(0xFFFFFFFF.toInt(), 0xCCFFFFFF.toInt(), 0x00FFFFFF),
                floatArrayOf(0.4f, 0.72f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
        }
        pc.drawOval(RectF(0f, 0f, pw.toFloat(), ph.toFloat()), alphaPaint)
        dstCanvas.drawBitmap(patch, dstCx - pw * 0.5f, dstCy - ph * 0.5f, paint)
        patch.recycle()
    }

    private suspend fun detectFaces(
        detector: com.google.mlkit.vision.face.FaceDetector,
        bitmap: Bitmap
    ): List<Face> = suspendCancellableCoroutine { cont ->
        detector.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
            .addOnFailureListener { if (cont.isActive) cont.resume(emptyList()) }
    }
}
