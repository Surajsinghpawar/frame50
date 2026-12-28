package com.framedmoto.camera.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.calib3d.Calib3d
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.DMatch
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
import org.opencv.photo.Photo
import kotlin.math.abs
import kotlin.math.max

/**
 * Offline on-device computational photography engine powered by OpenCV 4.13.0:
 * - Multi-frame ORB homography alignment + robust ghost-rejecting denoise & Mertens HDR fusion
 * - Auto exposure / dynamic range (LAB CLAHE) + gentle Gray-World white balance
 * - Unsharp mask sharpening
 */
object OpenCvMergeEngine {

    @Volatile
    private var openCvReady = false

    fun ensureInitialized(): Boolean {
        if (openCvReady) return true
        synchronized(this) {
            if (!openCvReady) {
                openCvReady = runCatching { OpenCVLoader.initLocal() }.getOrDefault(false)
            }
        }
        return openCvReady
    }

    /**
     * Aligns and merges the top burst frames for lower noise and improved HDR dynamic range.
     * Uses frame #0 as the anchor so moving subjects stay sharp without heavy ghosting.
     */
    suspend fun alignAndMergeFrames(
        framePaths: List<String>,
        maxEdge: Int = 2200,
        onProgress: (label: String, fraction: Float) -> Unit = { _, _ -> }
    ): Bitmap? = withContext(Dispatchers.Default) {
        if (!ensureInitialized() || framePaths.isEmpty()) return@withContext null

        val usablePaths = framePaths.take(5)
        onProgress("Loading top ${usablePaths.size} frames…", 0.08f)

        val bitmaps = usablePaths.mapNotNull { loadScaled(it, maxEdge) }
        if (bitmaps.isEmpty()) return@withContext null
        if (bitmaps.size == 1) return@withContext bitmaps.first()

        val mats = mutableListOf<Mat>()
        val aligned = mutableListOf<Mat>()
        val alignedBgr = mutableListOf<Mat>()
        val refGray = Mat()
        var accSum: Mat? = null
        var accWeight: Mat? = null
        var mergedResult: Mat? = null

        try {
            for (b in bitmaps) {
                val rgba = Mat()
                Utils.bitmapToMat(b, rgba)
                mats.add(rgba)
                b.recycle()
            }

            val ref = mats.first()
            Imgproc.cvtColor(ref, refGray, Imgproc.COLOR_RGBA2GRAY)
            val orb = ORB.create(900)
            val refKp = MatOfKeyPoint()
            val refDesc = Mat()
            orb.detectAndCompute(refGray, Mat(), refKp, refDesc)

            val refBgr = Mat()
            Imgproc.cvtColor(ref, refBgr, Imgproc.COLOR_RGBA2BGR)
            aligned.add(ref.clone())
            alignedBgr.add(refBgr)

            val matcher = BFMatcher.create(Core.NORM_HAMMING, true)
            for (i in 1 until mats.size) {
                onProgress("Aligning frame ${i + 1}/${mats.size}…", 0.15f + 0.40f * (i.toFloat() / mats.size))
                val cur = mats[i]
                val curGray = Mat()
                val curKp = MatOfKeyPoint()
                val curDesc = Mat()
                try {
                    Imgproc.cvtColor(cur, curGray, Imgproc.COLOR_RGBA2GRAY)
                    orb.detectAndCompute(curGray, Mat(), curKp, curDesc)

                    val warped = warpToReference(cur, curKp, curDesc, refKp, refDesc, ref.size(), matcher)
                    if (warped != null) {
                        val wBgr = Mat()
                        Imgproc.cvtColor(warped, wBgr, Imgproc.COLOR_RGBA2BGR)
                        aligned.add(warped)
                        alignedBgr.add(wBgr)
                    }
                } finally {
                    curGray.release()
                    curKp.release()
                    curDesc.release()
                }
            }
            refKp.release()
            refDesc.release()

            onProgress("Merging ${aligned.size} aligned frames (denoise + HDR)…", 0.68f)

            // 1) Robust ghost-rejecting temporal denoise average (32-bit float accumulator)
            val h = ref.rows()
            val w = ref.cols()
            val refFloat = Mat()
            refBgr.convertTo(refFloat, CvType.CV_32FC3, 1.0 / 255.0)
            accSum = refFloat.clone()
            accWeight = Mat.ones(h, w, CvType.CV_32FC3)

            for (i in 1 until alignedBgr.size) {
                val curFloat = Mat()
                val diff = Mat()
                val grayDiff = Mat()
                val mask1 = Mat()
                val weight3 = Mat()
                val weighted = Mat()
                try {
                    alignedBgr[i].convertTo(curFloat, CvType.CV_32FC3, 1.0 / 255.0)
                    Core.absdiff(curFloat, refFloat, diff)
                    Imgproc.cvtColor(diff, grayDiff, Imgproc.COLOR_BGR2GRAY)
                    // Pixels that shifted heavily (moving people/objects) fall back to reference frame
                    Imgproc.threshold(grayDiff, mask1, 0.14, 1.0, Imgproc.THRESH_BINARY_INV)
                    Core.merge(listOf(mask1, mask1, mask1), weight3)
                    Core.multiply(curFloat, weight3, weighted)
                    Core.add(accSum, weighted, accSum)
                    Core.add(accWeight, weight3, accWeight)
                } finally {
                    curFloat.release()
                    diff.release()
                    grayDiff.release()
                    mask1.release()
                    weight3.release()
                    weighted.release()
                }
            }

            val denoisedFloat = Mat()
            Core.divide(accSum, accWeight, denoisedFloat)
            refFloat.release()

            // 2) OpenCV Mertens exposure-fusion HDR pass across aligned frames
            val mertensOut = Mat()
            var usedHdr = false
            if (alignedBgr.size >= 2) {
                runCatching {
                    val mertens = Photo.createMergeMertens(1.0f, 0.7f, 0.15f)
                    mertens.process(alignedBgr, mertensOut)
                    usedHdr = !mertensOut.empty()
                }
            }

            val blendedFloat = Mat()
            if (usedHdr) {
                // Blend 60% ghost-free denoised + 40% Mertens HDR for clean natural dynamic range
                Core.addWeighted(denoisedFloat, 0.60, mertensOut, 0.40, 0.0, blendedFloat)
            } else {
                denoisedFloat.copyTo(blendedFloat)
            }
            denoisedFloat.release()
            mertensOut.release()

            val clamped = Mat()
            val out8 = Mat()
            val outRgba = Mat()
            Core.min(blendedFloat, Scalar(1.0, 1.0, 1.0), clamped)
            Core.max(clamped, Scalar(0.0, 0.0, 0.0), clamped)
            blendedFloat.release()
            clamped.convertTo(out8, CvType.CV_8UC3, 255.0)
            clamped.release()
            Imgproc.cvtColor(out8, outRgba, Imgproc.COLOR_BGR2RGBA)
            out8.release()
            mergedResult = outRgba

            onProgress("Done", 1.0f)
            val outBmp = Bitmap.createBitmap(mergedResult.cols(), mergedResult.rows(), Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(mergedResult, outBmp)
            outBmp
        } finally {
            refGray.release()
            accSum?.release()
            accWeight?.release()
            mergedResult?.release()
            mats.forEach { it.release() }
            aligned.forEach { it.release() }
            alignedBgr.forEach { it.release() }
        }
    }

    /**
     * Auto-corrects exposure/contrast (LAB CLAHE), gentle Gray-World white balance,
     * and applies crisp unsharp-mask sharpening on-device with OpenCV.
     */
    suspend fun autoEnhanceAndSharpen(
        source: Bitmap,
        sharpenStrength: Float = 0.48f,
        autoExposureColor: Boolean = true
    ): Bitmap = withContext(Dispatchers.Default) {
        if (!ensureInitialized()) return@withContext source.copy(Bitmap.Config.ARGB_8888, true)

        val rgba = Mat()
        val bgr = Mat()
        val lab = Mat()
        val corrected = Mat()
        val blurred = Mat()
        val sharp = Mat()
        val outRgba = Mat()

        try {
            Utils.bitmapToMat(source, rgba)
            Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR)

            if (autoExposureColor) {
                // 1) Gentle Gray-World color balance (clamped so golden hour stays natural)
                val channels = ArrayList<Mat>(3)
                Core.split(bgr, channels)
                val meanB = Core.mean(channels[0]).`val`[0].coerceAtLeast(1.0)
                val meanG = Core.mean(channels[1]).`val`[0].coerceAtLeast(1.0)
                val meanR = Core.mean(channels[2]).`val`[0].coerceAtLeast(1.0)
                val avgGray = (meanB + meanG + meanR) / 3.0
                val gainB = (avgGray / meanB).coerceIn(0.88, 1.14)
                val gainG = (avgGray / meanG).coerceIn(0.92, 1.10)
                val gainR = (avgGray / meanR).coerceIn(0.88, 1.14)
                channels[0].convertTo(channels[0], -1, gainB, 0.0)
                channels[1].convertTo(channels[1], -1, gainG, 0.0)
                channels[2].convertTo(channels[2], -1, gainR, 0.0)
                Core.merge(channels, bgr)
                channels.forEach { it.release() }

                // 2) LAB CLAHE for balanced local exposure & shadow recovery
                Imgproc.cvtColor(bgr, lab, Imgproc.COLOR_BGR2Lab)
                val labCh = ArrayList<Mat>(3)
                Core.split(lab, labCh)
                val clahe = Imgproc.createCLAHE(1.6, Size(8.0, 8.0))
                val lClahe = Mat()
                clahe.apply(labCh[0], lClahe)
                Core.addWeighted(labCh[0], 0.55, lClahe, 0.45, 0.0, labCh[0])
                lClahe.release()
                Core.merge(labCh, lab)
                labCh.forEach { it.release() }
                Imgproc.cvtColor(lab, corrected, Imgproc.COLOR_Lab2BGR)
            } else {
                bgr.copyTo(corrected)
            }

            // 3) Unsharp mask sharpening
            val amount = sharpenStrength.coerceIn(0f, 1.2f)
            if (amount > 0.01f) {
                Imgproc.GaussianBlur(corrected, blurred, Size(0.0, 0.0), 1.4)
                Core.addWeighted(corrected, 1.0 + amount, blurred, -amount.toDouble(), 0.0, sharp)
            } else {
                corrected.copyTo(sharp)
            }

            Imgproc.cvtColor(sharp, outRgba, Imgproc.COLOR_BGR2RGBA)
            val out = Bitmap.createBitmap(outRgba.cols(), outRgba.rows(), Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(outRgba, out)
            out
        } finally {
            rgba.release()
            bgr.release()
            lab.release()
            corrected.release()
            blurred.release()
            sharp.release()
            outRgba.release()
        }
    }

    /**
     * Standalone OpenCV Gaussian blur helper (used by PortraitBlurEngine for creamy bokeh).
     */
    fun blurBitmap(source: Bitmap, radiusPx: Int): Bitmap {
        if (!ensureInitialized() || radiusPx <= 0) return source.copy(Bitmap.Config.ARGB_8888, true)
        val k = (radiusPx * 2 + 1).coerceIn(3, 99)
        val srcMat = Mat()
        val dstMat = Mat()
        return try {
            Utils.bitmapToMat(source, srcMat)
            Imgproc.GaussianBlur(srcMat, dstMat, Size(k.toDouble(), k.toDouble()), 0.0)
            val out = Bitmap.createBitmap(dstMat.cols(), dstMat.rows(), Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(dstMat, out)
            out
        } finally {
            srcMat.release()
            dstMat.release()
        }
    }

    private fun warpToReference(
        src: Mat,
        srcKp: MatOfKeyPoint,
        srcDesc: Mat,
        refKp: MatOfKeyPoint,
        refDesc: Mat,
        refSize: Size,
        matcher: BFMatcher
    ): Mat? {
        if (srcDesc.empty() || refDesc.empty() || srcKp.rows() < 12 || refKp.rows() < 12) return null
        val matchesMat = MatOfDMatch()
        try {
            matcher.match(srcDesc, refDesc, matchesMat)
            val matches = matchesMat.toList()
            if (matches.size < 12) return null

            val sorted = matches.sortedBy { it.distance }
            val good: List<DMatch> = sorted.take(minOf(sorted.size, 80)).filter { it.distance < 65f }
            if (good.size < 10) return null

            val srcArr = srcKp.toArray()
            val refArr = refKp.toArray()
            val srcPts = MatOfPoint2f(*good.map { Point(srcArr[it.queryIdx].pt.x, srcArr[it.queryIdx].pt.y) }.toTypedArray())
            val refPts = MatOfPoint2f(*good.map { Point(refArr[it.trainIdx].pt.x, refArr[it.trainIdx].pt.y) }.toTypedArray())

            val h = Calib3d.findHomography(srcPts, refPts, Calib3d.RANSAC, 4.0)
            srcPts.release()
            refPts.release()
            if (h.empty() || h.rows() != 3 || h.cols() != 3) {
                h.release()
                return null
            }

            // Reject extreme wild homographies (heavy camera shake / failed match)
            val h00 = h.get(0, 0)[0]
            val h11 = h.get(1, 1)[0]
            if (abs(h00 - 1.0) > 0.25 || abs(h11 - 1.0) > 0.25) {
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
        val curMax = max(decoded.width, decoded.height)
        if (curMax <= maxEdge) return decoded
        val s = maxEdge.toFloat() / curMax
        val scaled = Bitmap.createScaledBitmap(
            decoded,
            (decoded.width * s).toInt().coerceAtLeast(1),
            (decoded.height * s).toInt().coerceAtLeast(1),
            true
        )
        if (scaled !== decoded) decoded.recycle()
        return scaled
    }
}
