package com.framedmoto.camera.vision

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import com.framedmoto.camera.data.BurstFrameScore
import kotlin.math.abs

/**
 * Fast, low-memory preview scorer used DURING burst capture to rank incoming frames
 * and evict non-top-5 full-size JPEGs immediately so even 50-frame bursts stay OOM-safe.
 *
 * Uses downscaled preview decode (~256px) to compute:
 * - Laplacian variance sharpness (focus / crispness)
 * - Histogram exposure balance (penalizes clipped highlights & crushed shadows)
 * - Frame-to-frame motion delta vs previous preview frame (motion stability)
 *
 * Step 2 extends the top-5 ranking with ML Kit face detection (open eyes & smiles).
 */
class QuickFrameScorer {

    private var prevLuma: FloatArray? = null
    private var prevW = 0
    private var prevH = 0

    fun reset() {
        prevLuma = null
        prevW = 0
        prevH = 0
    }

    fun scoreJpegBytes(jpegBytes: ByteArray): BurstFrameScore {
        val opts = BitmapFactory.Options().apply {
            inSampleSize = 16 // ~256x192 on 4096x3072 Edge 50 Ultra frames (~96 KB RAM in RGB_565)
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val preview = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, opts)
            ?: return BurstFrameScore()
        return try {
            scorePreviewBitmap(preview)
        } finally {
            preview.recycle()
        }
    }

    /**
     * Zero-decode Y-plane scorer for raw YUV_420_888 / NV21 burst buffers.
     * Subsamples the luma plane directly onto a ~160px grid with zero Bitmap allocation.
     */
    fun scoreYPlane(yPlane: ByteArray, width: Int, height: Int, rowStride: Int = width): BurstFrameScore {
        if (width < 16 || height < 16 || yPlane.size < width * height) return BurstFrameScore()
        val step = maxOf(1, maxOf(width, height) / 160)
        val sw = (width / step).coerceAtLeast(8)
        val sh = (height / step).coerceAtLeast(8)
        val luma = FloatArray(sw * sh)
        var sumLuma = 0.0
        var clippedHi = 0
        var clippedLo = 0

        for (gy in 0 until sh) {
            val srcRow = (gy * step).coerceAtMost(height - 1) * rowStride
            val dstRow = gy * sw
            for (gx in 0 until sw) {
                val srcCol = (gx * step).coerceAtMost(width - 1)
                val idx = srcRow + srcCol
                val l = if (idx < yPlane.size) (yPlane[idx].toInt() and 0xFF).toFloat() else 0f
                luma[dstRow + gx] = l
                sumLuma += l
                if (l >= 248f) clippedHi++
                if (l <= 8f) clippedLo++
            }
        }
        return scoreLumaGrid(luma, sw, sh, sumLuma, clippedHi, clippedLo)
    }

    private fun scoreLumaGrid(
        luma: FloatArray,
        w: Int,
        h: Int,
        sumLuma: Double,
        clippedHi: Int,
        clippedLo: Int
    ): BurstFrameScore {
        var lapSum = 0.0
        var lapSqSum = 0.0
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
                count++
            }
        }
        val lapMean = if (count > 0) lapSum / count else 0.0
        val lapVar = if (count > 0) (lapSqSum / count - lapMean * lapMean).coerceAtLeast(0.0) else 0.0
        val sharpnessScore = (lapVar / (lapVar + 220.0)).toFloat().coerceIn(0f, 1f)

        val totalPx = (w * h).toFloat()
        val meanLuma = (sumLuma / totalPx).toFloat()
        val midScore = (1f - abs(meanLuma - 126f) / 126f).coerceIn(0f, 1f)
        val clipPenalty = ((clippedHi + clippedLo) / totalPx) * 2.2f
        val exposureScore = (midScore - clipPenalty).coerceIn(0f, 1f)

        val prev = prevLuma
        val motionScore = if (prev != null && prevW == w && prevH == h) {
            var diffSum = 0.0
            val step = 4
            var samples = 0
            var i = 0
            while (i < luma.size) {
                diffSum += abs(luma[i] - prev[i]).toDouble()
                samples++
                i += step
            }
            val meanDiff = if (samples > 0) (diffSum / samples).toFloat() else 0f
            (1f - meanDiff / 42f).coerceIn(0f, 1f)
        } else {
            0.85f
        }
        prevLuma = luma
        prevW = w
        prevH = h

        val total = (sharpnessScore * 0.58f + exposureScore * 0.24f + motionScore * 0.18f)
            .coerceIn(0f, 1f) * 100f

        return BurstFrameScore(
            totalScore = total,
            sharpnessScore = sharpnessScore,
            exposureScore = exposureScore,
            motionStabilityScore = motionScore
        )
    }

    fun scorePreviewBitmap(bmp: Bitmap): BurstFrameScore {
        val w = bmp.width
        val h = bmp.height
        if (w < 8 || h < 8) return BurstFrameScore()

        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)

        val luma = FloatArray(w * h)
        var sumLuma = 0.0
        var clippedHi = 0
        var clippedLo = 0

        for (i in px.indices) {
            val c = px[i]
            val l = (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c))
            luma[i] = l
            sumLuma += l
            if (l >= 248f) clippedHi++
            if (l <= 8f) clippedLo++
        }

        // 1) Discrete 4-neighbor Laplacian variance (sharpness)
        var lapSum = 0.0
        var lapSqSum = 0.0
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
                count++
            }
        }
        val lapMean = if (count > 0) lapSum / count else 0.0
        val lapVar = if (count > 0) (lapSqSum / count - lapMean * lapMean).coerceAtLeast(0.0) else 0.0
        // Smooth normalization: typical handheld sharp JPEG preview sits ~120..900 variance
        val sharpnessScore = (lapVar / (lapVar + 220.0)).toFloat().coerceIn(0f, 1f)

        // 2) Exposure score (reward mid-key luminance ~115..140, penalize clipping)
        val totalPx = (w * h).toFloat()
        val meanLuma = (sumLuma / totalPx).toFloat()
        val midScore = (1f - abs(meanLuma - 126f) / 126f).coerceIn(0f, 1f)
        val clipPenalty = ((clippedHi + clippedLo) / totalPx) * 2.2f
        val exposureScore = (midScore - clipPenalty).coerceIn(0f, 1f)

        // 3) Motion stability vs previous burst frame
        val prev = prevLuma
        val motionScore = if (prev != null && prevW == w && prevH == h) {
            var diffSum = 0.0
            val step = 4
            var samples = 0
            var i = 0
            while (i < luma.size) {
                diffSum += abs(luma[i] - prev[i]).toDouble()
                samples++
                i += step
            }
            val meanDiff = if (samples > 0) (diffSum / samples).toFloat() else 0f
            (1f - meanDiff / 42f).coerceIn(0f, 1f)
        } else {
            0.85f // Neutral prior for very first frame in burst
        }
        prevLuma = luma
        prevW = w
        prevH = h

        val total = (sharpnessScore * 0.58f + exposureScore * 0.24f + motionScore * 0.18f)
            .coerceIn(0f, 1f) * 100f

        return BurstFrameScore(
            totalScore = total,
            sharpnessScore = sharpnessScore,
            exposureScore = exposureScore,
            motionStabilityScore = motionScore
        )
    }
}
