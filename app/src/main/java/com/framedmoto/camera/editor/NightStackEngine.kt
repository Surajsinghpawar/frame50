package com.framedmoto.camera.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.opencv.android.Utils
import org.opencv.calib3d.Calib3d
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDMatch
import org.opencv.core.MatOfKeyPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.features2d.BFMatcher
import org.opencv.features2d.ORB
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Computational Multi-Frame Night Vision engine tailored for Motorola Edge 50 Ultra (OV50H / 64MP 3x / UW).
 *
 * Replaces Motorola's underexposed Camera2 EXTENSION_NIGHT (which produced mean=3.3/255 black shots on ctwo)
 * with real long-exposure multi-frame stacking (up to 6 frames at 1/4s, ISO up to 25500):
 * 1) ORB + RANSAC homography alignment with ghost rejection
 * 2) 32-bit float temporal averaging (cuts high-ISO luminance & color noise)
 * 3) Adaptive Night tone-mapping (lifts dark rooms cleanly toward natural visibility without blowing highlights)
 * 4) YCrCb chroma-only denoise (removes purple/green night blotches while preserving fine detail)
 * 5) Gentle white balance + mild detail sharpening
 */
object NightStackEngine {

    private const val TAG = "Frame50Night"
    private const val TIMING_TAG = "Frame50Cam2"

    suspend fun stackAndDevelop(
        framePaths: List<String>,
        maxEdge: Int = 2200,
        onProgress: (label: String, fraction: Float) -> Unit = { _, _ -> }
    ): Bitmap? = withContext(Dispatchers.Default) {
        suspend fun report(label: String, frac: Float) {
            withContext(Dispatchers.Main) { onProgress(label, frac) }
        }
        if (framePaths.isEmpty()) return@withContext null

        val tStart = System.nanoTime()
        val usablePaths = framePaths.take(8)
        report("Loading ${usablePaths.size} night frames…", 0.08f)

        val tLoad = System.nanoTime()
        val bitmaps = coroutineScope {
            usablePaths.map { path -> async(Dispatchers.IO) { loadScaled(path, maxEdge) } }.awaitAll()
        }.filterNotNull()
        val loadMs = (System.nanoTime() - tLoad) / 1_000_000L
        if (bitmaps.isEmpty()) return@withContext null

        if (OpenCvMergeEngine.ensureInitialized()) {
            val cvOut = runCatching {
                stackWithOpenCv(bitmaps, loadMs, tStart, ::report)
            }.onFailure {
                Log.e(TAG, "OpenCV night stack failed, using Kotlin fallback", it)
            }.getOrNull()
            if (cvOut != null) {
                bitmaps.forEach { if (!it.isRecycled) it.recycle() }
                return@withContext cvOut
            }
        }

        val ktOut = stackKotlinFallback(bitmaps, ::report)
        Log.i(TIMING_TAG, "NIGHT timing (kotlin): frames=${bitmaps.size} load=${loadMs}ms total=${(System.nanoTime() - tStart) / 1_000_000L}ms")
        bitmaps.forEach { if (!it.isRecycled) it.recycle() }
        ktOut
    }

    private suspend fun stackWithOpenCv(
        bitmaps: List<Bitmap>,
        loadMs: Long,
        tStart: Long,
        report: suspend (String, Float) -> Unit
    ): Bitmap {
        val mats = mutableListOf<Mat>()
        val alignedFloat = mutableListOf<Mat>()
        val refGray = Mat()
        var accSum: Mat? = null
        var accWeight: Mat? = null
        val tAlign = System.nanoTime()
        var alignMs = 0L
        var mergeMs = 0L

        try {
            for (b in bitmaps) {
                val rgba = Mat()
                val bgr = Mat()
                Utils.bitmapToMat(b, rgba)
                Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR)
                rgba.release()
                mats.add(bgr)
            }

            val ref = mats.first()
            val refFloat = Mat()
            ref.convertTo(refFloat, CvType.CV_32FC3, 1.0 / 255.0)
            alignedFloat.add(refFloat)

            if (mats.size >= 2) {
                Imgproc.cvtColor(ref, refGray, Imgproc.COLOR_BGR2GRAY)
                val alignScale = min(1.0, 900.0 / max(ref.cols(), ref.rows()).coerceAtLeast(1))
                val refSmall = Mat()
                if (alignScale < 0.99) {
                    Imgproc.resize(refGray, refSmall, Size(), alignScale, alignScale, Imgproc.INTER_AREA)
                } else {
                    refGray.copyTo(refSmall)
                }
                val orb = ORB.create(700)
                val refKp = MatOfKeyPoint()
                val refDesc = Mat()
                orb.detectAndCompute(refSmall, Mat(), refKp, refDesc)
                val matcher = BFMatcher.create(Core.NORM_HAMMING, true)

                for (i in 1 until mats.size) {
                    report("Aligning night frame ${i + 1}/${mats.size}…", 0.14f + 0.38f * (i.toFloat() / mats.size))
                    val cur = mats[i]
                    val curGray = Mat()
                    val curSmall = Mat()
                    val curKp = MatOfKeyPoint()
                    val curDesc = Mat()
                    try {
                        Imgproc.cvtColor(cur, curGray, Imgproc.COLOR_BGR2GRAY)
                        if (alignScale < 0.99) {
                            Imgproc.resize(curGray, curSmall, refSmall.size(), 0.0, 0.0, Imgproc.INTER_AREA)
                        } else {
                            curGray.copyTo(curSmall)
                        }
                        orb.detectAndCompute(curSmall, Mat(), curKp, curDesc)
                        val warped = warpToRef(cur, curKp, curDesc, refKp, refDesc, ref.size(), matcher, alignScale)
                        val wf = Mat()
                        (warped ?: cur).convertTo(wf, CvType.CV_32FC3, 1.0 / 255.0)
                        warped?.release()
                        alignedFloat.add(wf)
                    } finally {
                        curGray.release()
                        curSmall.release()
                        curKp.release()
                        curDesc.release()
                    }
                }
                refSmall.release()
                refKp.release()
                refDesc.release()
            }
            alignMs = (System.nanoTime() - tAlign) / 1_000_000L
            val tMerge = System.nanoTime()

            report("Denoising ${alignedFloat.size} frames in 32-bit float…", 0.62f)
            val h = ref.rows()
            val w = ref.cols()
            accSum = refFloat.clone()
            accWeight = Mat(h, w, CvType.CV_32FC3, Scalar(1.0, 1.0, 1.0))

            val diff = Mat()
            val grayDiff = Mat()
            val mask = Mat()
            val w3 = Mat()
            val weighted = Mat()
            try {
                for (i in 1 until alignedFloat.size) {
                    val curF = alignedFloat[i]
                    Core.absdiff(curF, refFloat, diff)
                    Imgproc.cvtColor(diff, grayDiff, Imgproc.COLOR_BGR2GRAY)
                    // Slightly forgiving threshold in extreme dark so noisy frames still average down
                    Imgproc.threshold(grayDiff, mask, 0.22, 1.0, Imgproc.THRESH_BINARY_INV)
                    Core.merge(listOf(mask, mask, mask), w3)
                    Core.multiply(curF, w3, weighted)
                    Core.add(accSum, weighted, accSum)
                    Core.add(accWeight, w3, accWeight)
                }
            } finally {
                diff.release()
                grayDiff.release()
                mask.release()
                w3.release()
                weighted.release()
            }

            val stackedFloat = Mat()
            Core.divide(accSum, accWeight, stackedFloat)
            mergeMs = (System.nanoTime() - tMerge) / 1_000_000L
            val tTone = System.nanoTime()

            report("Lifting shadows & removing night color noise…", 0.80f)
            val developed = Mat()
            val avg8 = Mat()
            stackedFloat.convertTo(avg8, CvType.CV_8UC3, 255.0)
            stackedFloat.release()

            // Convert to YCrCb for clean chroma-only denoise (kills purple/green blotches!)
            val ycc = Mat()
            Imgproc.cvtColor(avg8, ycc, Imgproc.COLOR_BGR2YCrCb)
            avg8.release()
            val ch = ArrayList<Mat>(3)
            Core.split(ycc, ch)

            // Smooth Cr & Cb at half resolution (visually identical chroma denoise, ~4× faster!)
            val halfSize = Size((w * 0.5).coerceAtLeast(16.0), (h * 0.5).coerceAtLeast(16.0))
            val cSmall = Mat()
            for (idx in 1..2) {
                Imgproc.resize(ch[idx], cSmall, halfSize, 0.0, 0.0, Imgproc.INTER_AREA)
                Imgproc.GaussianBlur(cSmall, cSmall, Size(5.0, 5.0), 0.0)
                Imgproc.resize(cSmall, ch[idx], Size(w.toDouble(), h.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR)
            }
            cSmall.release()

            // Measure scene darkness & lift luminance adaptively via LUT (soft shoulder protects lamps!)
            val lut = buildAdaptiveNightLut(ch[0])
            val lumaLifted = Mat()
            Core.LUT(ch[0], lut, lumaLifted)
            lut.release()

            // Mild CLAHE at half-resolution for fast, halo-free local micro-contrast in dark rooms
            val lSmall = Mat()
            val lClaheSmall = Mat()
            val lDeltaSmall = Mat()
            val lDeltaFull = Mat()
            Imgproc.resize(lumaLifted, lSmall, halfSize, 0.0, 0.0, Imgproc.INTER_AREA)
            val clahe = Imgproc.createCLAHE(1.8, Size(6.0, 6.0))
            clahe.apply(lSmall, lClaheSmall)
            // Compute signed delta at 0.5× and upscale cleanly onto full-res luma
            lSmall.convertTo(lSmall, CvType.CV_16SC1)
            lClaheSmall.convertTo(lClaheSmall, CvType.CV_16SC1)
            Core.subtract(lClaheSmall, lSmall, lDeltaSmall)
            Imgproc.resize(lDeltaSmall, lDeltaFull, Size(w.toDouble(), h.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR)
            val luma16 = Mat()
            lumaLifted.convertTo(luma16, CvType.CV_16SC1)
            Core.addWeighted(luma16, 1.0, lDeltaFull, 0.42, 0.0, luma16)
            luma16.convertTo(ch[0], CvType.CV_8UC1)
            lSmall.release(); lClaheSmall.release(); lDeltaSmall.release(); lDeltaFull.release(); luma16.release()
            lumaLifted.release()

            Core.merge(ch, ycc)
            ch.forEach { it.release() }
            Imgproc.cvtColor(ycc, developed, Imgproc.COLOR_YCrCb2BGR)
            ycc.release()

            // Gentle clamped Gray-World WB so tungsten / cool LED rooms stay natural
            val bgrCh = ArrayList<Mat>(3)
            Core.split(developed, bgrCh)
            val mB = Core.mean(bgrCh[0]).`val`[0].coerceAtLeast(1.0)
            val mG = Core.mean(bgrCh[1]).`val`[0].coerceAtLeast(1.0)
            val mR = Core.mean(bgrCh[2]).`val`[0].coerceAtLeast(1.0)
            val avgG = (mB + mG + mR) / 3.0
            bgrCh[0].convertTo(bgrCh[0], -1, (avgG / mB).coerceIn(0.86, 1.16), 0.0)
            bgrCh[1].convertTo(bgrCh[1], -1, (avgG / mG).coerceIn(0.92, 1.10), 0.0)
            bgrCh[2].convertTo(bgrCh[2], -1, (avgG / mR).coerceIn(0.86, 1.16), 0.0)
            Core.merge(bgrCh, developed)
            bgrCh.forEach { it.release() }

            // Mild detail sharpening (avoiding over-sharpening residual shadow grain)
            report("Finishing crisp Night Vision frame…", 0.94f)
            val blurred = Mat()
            val sharp = Mat()
            Imgproc.GaussianBlur(developed, blurred, Size(0.0, 0.0), 1.4)
            Core.addWeighted(developed, 1.38, blurred, -0.38, 0.0, sharp)
            blurred.release()
            developed.release()

            val outRgba = Mat()
            Imgproc.cvtColor(sharp, outRgba, Imgproc.COLOR_BGR2RGBA)
            sharp.release()
            val outBmp = Bitmap.createBitmap(outRgba.cols(), outRgba.rows(), Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(outRgba, outBmp)
            outRgba.release()
            val toneMs = (System.nanoTime() - tTone) / 1_000_000L
            val totalMs = (System.nanoTime() - tStart) / 1_000_000L
            Log.i(TIMING_TAG, "NIGHT timing (cv): frames=${bitmaps.size} ${outBmp.width}x${outBmp.height} load=${loadMs}ms align=${alignMs}ms merge=${mergeMs}ms tone=${toneMs}ms total=${totalMs}ms")
            return outBmp
        } finally {
            refGray.release()
            accSum?.release()
            accWeight?.release()
            mats.forEach { it.release() }
            alignedFloat.forEach { it.release() }
        }
    }

    /**
     * Computes a 256-entry luminance LUT that cleanly lifts dark scenes toward ~median 0.25 (64/255)
     * with a smooth filmic highlight shoulder so lamps never harshly clip.
     */
    private fun buildAdaptiveNightLut(yMat: Mat): Mat {
        val hist = IntArray(256)
        val total = yMat.rows() * yMat.cols()
        val histMat = Mat()
        try {
            Imgproc.calcHist(
                listOf(yMat),
                org.opencv.core.MatOfInt(0),
                Mat(),
                histMat,
                org.opencv.core.MatOfInt(256),
                org.opencv.core.MatOfFloat(0f, 256f)
            )
            val fArr = FloatArray(256)
            histMat.get(0, 0, fArr)
            for (i in 0..255) hist[i] = fArr[i].toInt()
        } finally {
            histMat.release()
        }
        val p50 = percentileFromHist(hist, total, 0.50)
        val p95 = percentileFromHist(hist, total, 0.95).coerceAtLeast(1)

        // Compute adaptive gain & gamma from actual darkness (handles pitch-black mean=3 up to dim street mean=80)
        val normMed = (p50 / 255.0).coerceIn(0.008, 0.65)
        val normP95 = (p95 / 255.0).coerceIn(0.04, 1.0)
        val targetMed = 0.26
        val gain = ((targetMed / normMed).pow(0.58)).coerceIn(1.0, 5.2)
        val gamma = when {
            normMed < 0.04 -> 0.56
            normMed < 0.10 -> 0.64
            normMed < 0.20 -> 0.76
            else -> 0.90
        }
        // Gentle black floor subtraction only when noise floor is lifted
        val blackBias = if (normP95 < 0.25) 0.004 else 0.0

        val lut = Mat(1, 256, CvType.CV_8UC1)
        val table = ByteArray(256)
        for (i in 0..255) {
            val x = ((i / 255.0) - blackBias).coerceAtLeast(0.0)
            val lifted = (x * gain).pow(gamma)
            // Soft Reinhard highlight shoulder keeps bright bulbs looking natural
            val mapped = lifted / (1.0 + 0.22 * lifted) * 1.22
            // Small natural toe protects deep blacks from looking milky gray
            val finalV = (mapped * (0.94 + 0.06 * mapped)).coerceIn(0.0, 1.0)
            table[i] = (finalV * 255.0).toInt().coerceIn(0, 255).toByte()
        }
        lut.put(0, 0, table)
        return lut
    }

    private suspend fun stackKotlinFallback(
        bitmaps: List<Bitmap>,
        report: suspend (String, Float) -> Unit
    ): Bitmap {
        val w = bitmaps.first().width
        val h = bitmaps.first().height
        val n = w * h
        val sumR = FloatArray(n)
        val sumG = FloatArray(n)
        val sumB = FloatArray(n)
        val tmp = IntArray(n)

        for ((idx, bmp) in bitmaps.withIndex()) {
            report("Stacking frame ${idx + 1}/${bitmaps.size}…", 0.15f + 0.55f * (idx.toFloat() / bitmaps.size))
            val scaled = if (bmp.width == w && bmp.height == h) bmp else Bitmap.createScaledBitmap(bmp, w, h, true)
            scaled.getPixels(tmp, 0, w, 0, 0, w, h)
            if (scaled !== bmp) scaled.recycle()
            for (i in 0 until n) {
                val c = tmp[i]
                sumR[i] += ((c shr 16) and 0xFF) / 255f
                sumG[i] += ((c shr 8) and 0xFF) / 255f
                sumB[i] += (c and 0xFF) / 255f
            }
        }

        val inv = 1f / bitmaps.size.coerceAtLeast(1)
        val hist = IntArray(256)
        for (i in 0 until n) {
            sumR[i] *= inv
            sumG[i] *= inv
            sumB[i] *= inv
            val lum = ((sumR[i] * 0.299f + sumG[i] * 0.587f + sumB[i] * 0.114f) * 255f).toInt().coerceIn(0, 255)
            hist[lum]++
        }

        report("Lifting shadows…", 0.85f)
        val p50 = percentileFromHist(hist, n, 0.50)
        val normMed = (p50 / 255.0).coerceIn(0.008, 0.65)
        val gain = ((0.26 / normMed).pow(0.58)).coerceIn(1.0, 5.2).toFloat()
        val gamma = when {
            normMed < 0.04 -> 0.56f
            normMed < 0.10 -> 0.64f
            normMed < 0.20 -> 0.76f
            else -> 0.90f
        }

        val outPx = IntArray(n)
        for (i in 0 until n) {
            val r = mapNightChannel(sumR[i], gain, gamma)
            val g = mapNightChannel(sumG[i], gain, gamma)
            val b = mapNightChannel(sumB[i], gain, gamma)
            outPx[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(outPx, 0, w, 0, 0, w, h)
        }
    }

    private fun mapNightChannel(v: Float, gain: Float, gamma: Float): Int {
        val lifted = (v.coerceAtLeast(0f) * gain).toDouble().pow(gamma.toDouble())
        val mapped = (lifted / (1.0 + 0.22 * lifted)) * 1.22
        return (mapped.coerceIn(0.0, 1.0) * 255.0).toInt().coerceIn(0, 255)
    }

    private fun percentileFromHist(hist: IntArray, total: Int, q: Double): Int {
        val target = total * q
        var acc = 0
        for (i in 0..255) {
            acc += hist[i]
            if (acc >= target) return i
        }
        return 255
    }

    private fun warpToRef(
        src: Mat,
        srcKp: MatOfKeyPoint,
        srcDesc: Mat,
        refKp: MatOfKeyPoint,
        refDesc: Mat,
        refSize: Size,
        matcher: BFMatcher,
        detectScale: Double = 1.0
    ): Mat? {
        if (srcDesc.empty() || refDesc.empty() || srcKp.rows() < 10 || refKp.rows() < 10) return null
        val matchesMat = MatOfDMatch()
        try {
            matcher.match(srcDesc, refDesc, matchesMat)
            val good = matchesMat.toList().sortedBy { it.distance }.take(70).filter { it.distance < 72f }
            if (good.size < 8) return null
            val inv = if (detectScale > 0.01 && detectScale < 0.99) 1.0 / detectScale else 1.0
            val srcArr = srcKp.toArray()
            val refArr = refKp.toArray()
            val srcPts = MatOfPoint2f(*good.map { Point(srcArr[it.queryIdx].pt.x * inv, srcArr[it.queryIdx].pt.y * inv) }.toTypedArray())
            val refPts = MatOfPoint2f(*good.map { Point(refArr[it.trainIdx].pt.x * inv, refArr[it.trainIdx].pt.y * inv) }.toTypedArray())
            val h = Calib3d.findHomography(srcPts, refPts, Calib3d.RANSAC, 4.5)
            srcPts.release()
            refPts.release()
            if (h.empty() || h.rows() != 3 || h.cols() != 3) {
                h.release()
                return null
            }
            if (abs(h.get(0, 0)[0] - 1.0) > 0.25 || abs(h.get(1, 1)[0] - 1.0) > 0.25) {
                h.release()
                return null
            }
            val warped = Mat()
            Imgproc.warpPerspective(src, warped, h, refSize, Imgproc.INTER_LINEAR, Core.BORDER_REPLICATE)
            h.release()
            return warped
        } finally {
            matchesMat.release()
        }
    }

    private fun loadScaled(path: String, maxEdge: Int): Bitmap? {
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
        val decoded = runCatching { BitmapFactory.decodeFile(path, opts) }.getOrNull() ?: return null
        val exifDeg = runCatching {
            when (ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
        val oriented = if (exifDeg != 0f) {
            val m = Matrix().apply { postRotate(exifDeg) }
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else decoded
        val curMax = max(oriented.width, oriented.height)
        if (curMax <= maxEdge) return oriented
        val s = maxEdge.toFloat() / curMax
        val scaled = Bitmap.createScaledBitmap(
            oriented,
            (oriented.width * s).toInt().coerceAtLeast(1),
            (oriented.height * s).toInt().coerceAtLeast(1),
            true
        )
        if (scaled !== oriented) oriented.recycle()
        return scaled
    }
}
