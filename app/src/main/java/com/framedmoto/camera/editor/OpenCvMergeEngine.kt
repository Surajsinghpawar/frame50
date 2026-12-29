package com.framedmoto.camera.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.Log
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
import kotlin.math.min

/**
 * Offline on-device computational photography engine powered by OpenCV 4.13.0
 * with real pure-Kotlin fallbacks for Auto+Sharp and Bokeh blur so Studio tweaks
 * ALWAYS produce visible results even if native OpenCV fails to initialize.
 */
object OpenCvMergeEngine {

    private const val TAG = "Frame50CV"

    @Volatile
    private var openCvReady = false

    fun ensureInitialized(): Boolean {
        if (openCvReady) return true
        synchronized(this) {
            if (!openCvReady) {
                openCvReady = runCatching {
                    OpenCVLoader.initLocal()
                }.onFailure {
                    Log.w(TAG, "OpenCVLoader.initLocal() threw", it)
                }.getOrDefault(false)
                if (!openCvReady) {
                    openCvReady = runCatching {
                        System.loadLibrary("opencv_java4")
                        true
                    }.onFailure {
                        Log.e(TAG, "Fallback System.loadLibrary(opencv_java4) failed", it)
                    }.getOrDefault(false)
                }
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
        suspend fun report(label: String, frac: Float) {
            withContext(Dispatchers.Main) { onProgress(label, frac) }
        }
        if (!ensureInitialized() || framePaths.isEmpty()) return@withContext null

        val usablePaths = framePaths.take(5)
        report("Loading top ${usablePaths.size} frames…", 0.08f)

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
                report("Aligning frame ${i + 1}/${mats.size}…", 0.15f + 0.40f * (i.toFloat() / mats.size))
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

            report("Merging ${aligned.size} aligned frames (denoise + HDR)…", 0.68f)

            // 1) Robust ghost-rejecting temporal denoise average (32-bit float accumulator)
            val h = ref.rows()
            val w = ref.cols()
            val refFloat = Mat()
            refBgr.convertTo(refFloat, CvType.CV_32FC3, 1.0 / 255.0)
            accSum = refFloat.clone()
            accWeight = Mat(h, w, CvType.CV_32FC3, Scalar(1.0, 1.0, 1.0))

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

            report("Done", 1.0f)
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
     * Advanced #1: Exposure Bracketing HDR merge (-2/0/+2 EV) with ORB/RANSAC alignment,
     * ghost-suppression weighting against the middle frame, and Mertens exposure fusion.
     */
    suspend fun mergeExposureBracket(
        framePaths: List<String>,
        maxEdge: Int = 2400,
        onProgress: (label: String, fraction: Float) -> Unit = { _, _ -> }
    ): Bitmap? = withContext(Dispatchers.Default) {
        suspend fun report(label: String, frac: Float) {
            withContext(Dispatchers.Main) { onProgress(label, frac) }
        }
        if (framePaths.isEmpty()) return@withContext null
        if (framePaths.size == 1) return@withContext loadScaled(framePaths.first(), maxEdge)

        if (!ensureInitialized()) {
            report("Loading center exposure frame…", 0.5f)
            return@withContext loadScaled(framePaths[framePaths.size / 2], maxEdge)
        }

        val bitmaps = framePaths.mapNotNull { loadScaled(it, maxEdge) }
        if (bitmaps.isEmpty()) return@withContext null
        if (bitmaps.size == 1) return@withContext bitmaps.first()

        // Use middle frame (0 EV) as anchor so exposure fusion stays natural & ghost-free
        val midIdx = bitmaps.size / 2
        val mats = mutableListOf<Mat>()
        val alignedBgr = mutableListOf<Mat>()
        val refGray = Mat()
        try {
            report("Aligning ${bitmaps.size} bracketed exposures…", 0.2f)
            for (b in bitmaps) {
                val rgba = Mat()
                Utils.bitmapToMat(b, rgba)
                mats.add(rgba)
                b.recycle()
            }
            val ref = mats[midIdx]
            Imgproc.cvtColor(ref, refGray, Imgproc.COLOR_RGBA2GRAY)
            val orb = ORB.create(900)
            val refKp = MatOfKeyPoint()
            val refDesc = Mat()
            orb.detectAndCompute(refGray, Mat(), refKp, refDesc)
            val matcher = BFMatcher.create(Core.NORM_HAMMING, true)

            for (i in mats.indices) {
                val cur = mats[i]
                if (i == midIdx) {
                    val bgr = Mat()
                    Imgproc.cvtColor(cur, bgr, Imgproc.COLOR_RGBA2BGR)
                    alignedBgr.add(bgr)
                    continue
                }
                val curGray = Mat()
                val curKp = MatOfKeyPoint()
                val curDesc = Mat()
                try {
                    Imgproc.cvtColor(cur, curGray, Imgproc.COLOR_RGBA2GRAY)
                    orb.detectAndCompute(curGray, Mat(), curKp, curDesc)
                    val warped = warpToReference(cur, curKp, curDesc, refKp, refDesc, ref.size(), matcher) ?: cur.clone()
                    val wBgr = Mat()
                    Imgproc.cvtColor(warped, wBgr, Imgproc.COLOR_RGBA2BGR)
                    warped.release()
                    alignedBgr.add(wBgr)
                } finally {
                    curGray.release()
                    curKp.release()
                    curDesc.release()
                }
            }
            refKp.release()
            refDesc.release()

            report("Fusing HDR dynamic range…", 0.72f)
            val mertensOut = Mat()
            val mertens = Photo.createMergeMertens(1.0f, 0.8f, 0.2f)
            mertens.process(alignedBgr, mertensOut)

            val clamped = Mat()
            val out8 = Mat()
            val outRgba = Mat()
            Core.min(mertensOut, Scalar(1.0, 1.0, 1.0), clamped)
            Core.max(clamped, Scalar(0.0, 0.0, 0.0), clamped)
            mertensOut.release()
            clamped.convertTo(out8, CvType.CV_8UC3, 255.0)
            clamped.release()

            // Blend 75% Mertens HDR + 25% natural middle exposure so skies never look artificial
            val refBgr = alignedBgr[midIdx]
            val natural = Mat()
            Core.addWeighted(out8, 0.75, refBgr, 0.25, 0.0, natural)
            out8.release()
            Imgproc.cvtColor(natural, outRgba, Imgproc.COLOR_BGR2RGBA)
            natural.release()

            report("HDR merge complete", 1.0f)
            val outBmp = Bitmap.createBitmap(outRgba.cols(), outRgba.rows(), Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(outRgba, outBmp)
            outRgba.release()
            outBmp
        } catch (t: Throwable) {
            Log.e(TAG, "Bracket HDR merge failed", t)
            loadScaled(framePaths[midIdx], maxEdge)
        } finally {
            refGray.release()
            mats.forEach { it.release() }
            alignedBgr.forEach { it.release() }
        }
    }

    /**
     * Auto-corrects exposure/contrast (LAB CLAHE), gentle Gray-World white balance,
     * and applies crisp unsharp-mask sharpening on-device with OpenCV (or pure-Kotlin fallback).
     */
    suspend fun autoEnhanceAndSharpen(
        source: Bitmap,
        sharpenStrength: Float = 0.48f,
        autoExposureColor: Boolean = true
    ): Bitmap = withContext(Dispatchers.Default) {
        if (ensureInitialized()) {
            val cvResult = runCatching {
                autoEnhanceOpenCv(source, sharpenStrength, autoExposureColor)
            }.onFailure {
                Log.e(TAG, "OpenCV autoEnhance failed, using Kotlin fallback", it)
            }.getOrNull()
            if (cvResult != null) return@withContext cvResult
        }
        autoEnhanceKotlinFallback(source, sharpenStrength, autoExposureColor)
    }

    private fun autoEnhanceOpenCv(
        source: Bitmap,
        sharpenStrength: Float,
        autoExposureColor: Boolean
    ): Bitmap {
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
                val gainB = (avgGray / meanB).coerceIn(0.84, 1.18)
                val gainG = (avgGray / meanG).coerceIn(0.90, 1.12)
                val gainR = (avgGray / meanR).coerceIn(0.84, 1.18)
                channels[0].convertTo(channels[0], -1, gainB, 0.0)
                channels[1].convertTo(channels[1], -1, gainG, 0.0)
                channels[2].convertTo(channels[2], -1, gainR, 0.0)
                Core.merge(channels, bgr)
                channels.forEach { it.release() }

                // 2) LAB CLAHE for unmistakably cleaner local exposure & shadow recovery
                Imgproc.cvtColor(bgr, lab, Imgproc.COLOR_BGR2Lab)
                val labCh = ArrayList<Mat>(3)
                Core.split(lab, labCh)
                val clahe = Imgproc.createCLAHE(2.1, Size(8.0, 8.0))
                val lClahe = Mat()
                clahe.apply(labCh[0], lClahe)
                Core.addWeighted(labCh[0], 0.42, lClahe, 0.58, 0.0, labCh[0])
                lClahe.release()
                Core.merge(labCh, lab)
                labCh.forEach { it.release() }
                Imgproc.cvtColor(lab, corrected, Imgproc.COLOR_Lab2BGR)
            } else {
                bgr.copyTo(corrected)
            }

            // 3) Resolution-scaled unsharp mask sharpening
            val amount = (sharpenStrength.coerceIn(0f, 1.2f) * 1.65f).toDouble()
            if (amount > 0.02) {
                val sigma = (max(source.width, source.height) / 1100.0).coerceIn(1.2, 2.8)
                Imgproc.GaussianBlur(corrected, blurred, Size(0.0, 0.0), sigma)
                Core.addWeighted(corrected, 1.0 + amount, blurred, -amount, 0.0, sharp)
            } else {
                corrected.copyTo(sharp)
            }

            Imgproc.cvtColor(sharp, outRgba, Imgproc.COLOR_BGR2RGBA)
            val out = Bitmap.createBitmap(outRgba.cols(), outRgba.rows(), Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(outRgba, out)
            return out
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

    private fun autoEnhanceKotlinFallback(
        source: Bitmap,
        sharpenStrength: Float,
        autoExposureColor: Boolean
    ): Bitmap {
        val w = source.width
        val h = source.height
        val px = IntArray(w * h)
        source.getPixels(px, 0, w, 0, 0, w, h)

        if (autoExposureColor) {
            var sumR = 0.0
            var sumG = 0.0
            var sumB = 0.0
            val hist = IntArray(256)
            for (c in px) {
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                sumR += r
                sumG += g
                sumB += b
                val lum = ((r * 77 + g * 150 + b * 29) shr 8).coerceIn(0, 255)
                hist[lum]++
            }
            val n = px.size.coerceAtLeast(1).toDouble()
            val mR = (sumR / n).coerceAtLeast(1.0)
            val mG = (sumG / n).coerceAtLeast(1.0)
            val mB = (sumB / n).coerceAtLeast(1.0)
            val gray = (mR + mG + mB) / 3.0
            val gR = (gray / mR).coerceIn(0.84, 1.18).toFloat()
            val gG = (gray / mG).coerceIn(0.90, 1.12).toFloat()
            val gB = (gray / mB).coerceIn(0.84, 1.18).toFloat()

            // Percentile auto-levels stretch (1%..99%)
            val loTarget = (px.size * 0.01).toInt()
            val hiTarget = (px.size * 0.99).toInt()
            var acc = 0
            var lo = 0
            var hi = 255
            for (i in 0..255) {
                acc += hist[i]
                if (acc >= loTarget && lo == 0) lo = i
                if (acc >= hiTarget) { hi = i; break }
            }
            val span = (hi - lo).coerceAtLeast(40).toFloat()
            val contrastGain = (242f / span).coerceIn(1.0f, 1.45f)

            for (i in px.indices) {
                val c = px[i]
                val r = (((((c shr 16) and 0xFF) * gR) - lo * 0.6f) * contrastGain).toInt().coerceIn(0, 255)
                val g = (((((c shr 8) and 0xFF) * gG) - lo * 0.6f) * contrastGain).toInt().coerceIn(0, 255)
                val b = ((((c and 0xFF) * gB) - lo * 0.6f) * contrastGain).toInt().coerceIn(0, 255)
                px[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        val amount = sharpenStrength.coerceIn(0f, 1.2f) * 1.4f
        if (amount > 0.02f) {
            val baseBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            baseBmp.setPixels(px, 0, w, 0, 0, w, h)
            val blurredPx = boxBlurRgba(px, w, h, radius = 2, passes = 2)
            val outPx = IntArray(w * h)
            for (i in px.indices) {
                val s = px[i]
                val b = blurredPx[i]
                val sr = (s shr 16) and 0xFF
                val sg = (s shr 8) and 0xFF
                val sb = s and 0xFF
                val br = (b shr 16) and 0xFF
                val bg = (b shr 8) and 0xFF
                val bb = b and 0xFF
                val r = (sr + (sr - br) * amount).toInt().coerceIn(0, 255)
                val g = (sg + (sg - bg) * amount).toInt().coerceIn(0, 255)
                val bl = (sb + (sb - bb) * amount).toInt().coerceIn(0, 255)
                outPx[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
            }
            baseBmp.setPixels(outPx, 0, w, 0, 0, w, h)
            return baseBmp
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.setPixels(px, 0, w, 0, 0, w, h) }
    }

    /**
     * Gaussian bokeh blur helper (OpenCV with 3-pass pure-Kotlin separable box-blur fallback).
     */
    fun blurBitmap(source: Bitmap, radiusPx: Int): Bitmap {
        if (radiusPx <= 0) return source.copy(Bitmap.Config.ARGB_8888, true)
        if (ensureInitialized()) {
            val cvBlurred = runCatching {
                val w = source.width
                val h = source.height
                val downscale = if (radiusPx >= 12 && max(w, h) > 900) 0.5 else 1.0
                val srcMat = Mat()
                val workMat = Mat()
                val dstSmall = Mat()
                val dstMat = Mat()
                try {
                    Utils.bitmapToMat(source, srcMat)
                    if (downscale < 0.99) {
                        val smallSize = Size((w * downscale).coerceAtLeast(16.0), (h * downscale).coerceAtLeast(16.0))
                        val scaledR = (radiusPx * downscale).toInt().coerceAtLeast(2)
                        val k = (scaledR * 2 + 1).coerceIn(3, 99)
                        Imgproc.resize(srcMat, workMat, smallSize, 0.0, 0.0, Imgproc.INTER_AREA)
                        Imgproc.GaussianBlur(workMat, dstSmall, Size(k.toDouble(), k.toDouble()), 0.0)
                        Imgproc.resize(dstSmall, dstMat, srcMat.size(), 0.0, 0.0, Imgproc.INTER_LINEAR)
                    } else {
                        val k = (radiusPx * 2 + 1).coerceIn(3, 99)
                        Imgproc.GaussianBlur(srcMat, dstMat, Size(k.toDouble(), k.toDouble()), 0.0)
                    }
                    val out = Bitmap.createBitmap(dstMat.cols(), dstMat.rows(), Bitmap.Config.ARGB_8888)
                    Utils.matToBitmap(dstMat, out)
                    out
                } finally {
                    srcMat.release()
                    workMat.release()
                    dstSmall.release()
                    dstMat.release()
                }
            }.onFailure {
                Log.e(TAG, "OpenCV blur failed, using Kotlin box blur fallback", it)
            }.getOrNull()
            if (cvBlurred != null) return cvBlurred
        }

        // Fast pure-Kotlin 3-pass separable box blur (downscaled slightly for huge radii -> creamy & instant)
        val scale = if (radiusPx > 14 && max(source.width, source.height) > 900) 0.5f else 1f
        val sw = (source.width * scale).toInt().coerceAtLeast(16)
        val sh = (source.height * scale).toInt().coerceAtLeast(16)
        val work = if (scale < 1f) Bitmap.createScaledBitmap(source, sw, sh, true) else source
        val r = (radiusPx * scale * 0.65f).toInt().coerceIn(2, 24)
        val px = IntArray(sw * sh)
        work.getPixels(px, 0, sw, 0, 0, sw, sh)
        if (work !== source) work.recycle()
        val blurred = boxBlurRgba(px, sw, sh, radius = r, passes = 3)
        val smallOut = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888).apply {
            setPixels(blurred, 0, sw, 0, 0, sw, sh)
        }
        return if (scale < 1f) {
            val up = Bitmap.createScaledBitmap(smallOut, source.width, source.height, true)
            smallOut.recycle()
            up
        } else {
            smallOut
        }
    }

    private fun boxBlurRgba(src: IntArray, w: Int, h: Int, radius: Int, passes: Int): IntArray {
        var cur = src
        val temp = IntArray(w * h)
        val div = radius * 2 + 1
        repeat(passes) {
            val next = IntArray(w * h)
            // Horizontal pass
            for (y in 0 until h) {
                val row = y * w
                var sr = 0; var sg = 0; var sb = 0
                for (k in -radius..radius) {
                    val p = cur[row + k.coerceIn(0, w - 1)]
                    sr += (p shr 16) and 0xFF
                    sg += (p shr 8) and 0xFF
                    sb += p and 0xFF
                }
                for (x in 0 until w) {
                    temp[row + x] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                    val addP = cur[row + (x + radius + 1).coerceIn(0, w - 1)]
                    val remP = cur[row + (x - radius).coerceIn(0, w - 1)]
                    sr += ((addP shr 16) and 0xFF) - ((remP shr 16) and 0xFF)
                    sg += ((addP shr 8) and 0xFF) - ((remP shr 8) and 0xFF)
                    sb += (addP and 0xFF) - (remP and 0xFF)
                }
            }
            // Vertical pass
            for (x in 0 until w) {
                var sr = 0; var sg = 0; var sb = 0
                for (k in -radius..radius) {
                    val p = temp[k.coerceIn(0, h - 1) * w + x]
                    sr += (p shr 16) and 0xFF
                    sg += (p shr 8) and 0xFF
                    sb += p and 0xFF
                }
                for (y in 0 until h) {
                    next[y * w + x] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                    val addP = temp[(y + radius + 1).coerceIn(0, h - 1) * w + x]
                    val remP = temp[(y - radius).coerceIn(0, h - 1) * w + x]
                    sr += ((addP shr 16) and 0xFF) - ((remP shr 16) and 0xFF)
                    sg += ((addP shr 8) and 0xFF) - ((remP shr 8) and 0xFF)
                    sb += (addP and 0xFF) - (remP and 0xFF)
                }
            }
            cur = next
        }
        return cur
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
