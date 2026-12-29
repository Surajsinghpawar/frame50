package com.framedmoto.camera.editor

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.util.Log
import com.framedmoto.camera.data.PortraitLighting
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.SegmentationMask
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.sqrt

/**
 * On-device Portrait Mode Engine using ML Kit Selfie Segmentation (16.0.0-beta6)
 * with OpenCV Joint Guided Filter edge snapping + normalized-convolution background blur
 * (eliminates bright/dark halos around hair, ears, and white shirts).
 */
object PortraitBlurEngine {

    private const val TAG = "Frame50Portrait"
    private const val TIMING_TAG = "Frame50Cam2"

    private val clientLock = Any()
    @Volatile private var cachedSegmenter: com.google.mlkit.vision.segmentation.Segmenter? = null
    @Volatile private var cachedFaceDetector: FaceDetector? = null

    private fun segmenter(): com.google.mlkit.vision.segmentation.Segmenter {
        cachedSegmenter?.let { return it }
        synchronized(clientLock) {
            cachedSegmenter?.let { return it }
            val options = SelfieSegmenterOptions.Builder()
                .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
                .build()
            return Segmentation.getClient(options).also { cachedSegmenter = it }
        }
    }

    private fun faceDetector(): FaceDetector {
        cachedFaceDetector?.let { return it }
        synchronized(clientLock) {
            cachedFaceDetector?.let { return it }
            val options = FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                .setMinFaceSize(0.08f)
                .build()
            return FaceDetection.getClient(options).also { cachedFaceDetector = it }
        }
    }

    fun releaseClient() {
        synchronized(clientLock) {
            cachedSegmenter?.let { runCatching { it.close() } }
            cachedSegmenter = null
            cachedFaceDetector?.let { runCatching { it.close() } }
            cachedFaceDetector = null
        }
    }

    val F_STOPS = listOf(1.4f, 1.8f, 2.0f, 2.8f, 4.0f, 5.6f, 8.0f, 11f, 16f)

    fun fStopToBlurStrength(fStop: Float): Float {
        // Maps f/1.4 (strong creamy bokeh = 1.0) -> f/16 (nearly sharp = 0.08)
        val clamped = fStop.coerceIn(1.4f, 16f)
        val logRatio = (kotlin.math.ln(clamped) - kotlin.math.ln(1.4f)) / (kotlin.math.ln(16f) - kotlin.math.ln(1.4f))
        return (1.0f - logRatio * 0.92f).coerceIn(0.08f, 1.0f)
    }

    /** Nearest photographic f-stop index for even slider spacing. */
    fun fStopToStopIndex(fStop: Float): Int {
        var bestIdx = 0
        var bestDist = Float.MAX_VALUE
        F_STOPS.forEachIndexed { idx, v ->
            val d = kotlin.math.abs(v - fStop)
            if (d < bestDist) {
                bestDist = d
                bestIdx = idx
            }
        }
        return bestIdx
    }

    /** Normalized foreground probability mask (0..1 background→subject) for local AI grading. */
    internal data class SubjectMask(
        val width: Int,
        val height: Int,
        val alpha: FloatArray,
        val foregroundFraction: Float
    )

    /**
     * Computes a face-protected foreground subject mask reusing the cached Selfie Segmenter
     * across 0°/90°/270° orientations. Returns null if no clear subject is detected.
     */
    internal suspend fun computeSubjectMask(source: Bitmap): SubjectMask? = withContext(Dispatchers.Default) {
        val seg = segmenter()
        val w = source.width
        val h = source.height
        val (faceRotDeg, protectedFaces) = detectFacesAnyOrientation(source)
        val rotatedSrc = if (faceRotDeg != 0) {
            val m = Matrix().apply { postRotate(faceRotDeg.toFloat()) }
            Bitmap.createBitmap(source, 0, 0, w, h, m, true)
        } else source
        val mask = try {
            runSegmentation(seg, rotatedSrc)
        } finally {
            if (rotatedSrc !== source && !rotatedSrc.isRecycled) rotatedSrc.recycle()
        } ?: return@withContext null

        val rawMw = mask.width
        val rawMh = mask.height
        val buf = mask.buffer
        buf.order(ByteOrder.nativeOrder())
        buf.rewind()
        val rawConf = FloatArray(rawMw * rawMh)
        for (i in rawConf.indices) rawConf[i] = buf.float

        val mw: Int
        val mh: Int
        val conf: FloatArray
        when (faceRotDeg) {
            90 -> {
                mw = rawMh; mh = rawMw
                conf = FloatArray(mw * mh)
                for (ry in 0 until rawMh) {
                    for (rx in 0 until rawMw) {
                        conf[(rawMw - 1 - rx) * mw + ry] = rawConf[ry * rawMw + rx]
                    }
                }
            }
            270 -> {
                mw = rawMh; mh = rawMw
                conf = FloatArray(mw * mh)
                for (ry in 0 until rawMh) {
                    for (rx in 0 until rawMw) {
                        conf[rx * mw + (rawMh - 1 - ry)] = rawConf[ry * rawMw + rx]
                    }
                }
            }
            else -> {
                mw = rawMw; mh = rawMh; conf = rawConf
            }
        }

        val fgFrac = conf.count { it > 0.45f }.toFloat() / conf.size.coerceAtLeast(1)
        // Require a real foreground subject that isn't covering the entire image (so local pop actually pops)
        if (fgFrac < 0.03f || (fgFrac > 0.92f && protectedFaces.isEmpty())) return@withContext null

        if (protectedFaces.isNotEmpty()) {
            val sx = mw.toFloat() / w
            val sy = mh.toFloat() / h
            for (r in protectedFaces) {
                val cxF = (r.left + r.right) * 0.5f * sx
                val cyF = (r.top + r.bottom) * 0.5f * sy
                val rxF = ((r.width() * 0.68f) * sx).coerceAtLeast(1f)
                val ryF = ((r.height() * 0.80f) * sy).coerceAtLeast(1f)
                val x0 = (cxF - rxF).toInt().coerceIn(0, mw - 1)
                val x1 = (cxF + rxF).toInt().coerceIn(0, mw - 1)
                val y0 = (cyF - ryF).toInt().coerceIn(0, mh - 1)
                val y1 = (cyF + ryF).toInt().coerceIn(0, mh - 1)
                for (py in y0..y1) {
                    val dy = (py - cyF) / ryF
                    val rowOff = py * mw
                    for (px in x0..x1) {
                        val dx = (px - cxF) / rxF
                        val d = dx * dx + dy * dy
                        if (d <= 1.0f) {
                            val boost = if (d <= 0.62f) 1.0f else ((1.0f - d) / 0.38f).coerceIn(0f, 1f)
                            val idx = rowOff + px
                            if (boost > conf[idx]) conf[idx] = boost
                        }
                    }
                }
            }
        }
        SubjectMask(width = mw, height = mh, alpha = conf, foregroundFraction = fgFrac)
    }

    suspend fun applyPortraitBlur(
        source: Bitmap,
        blurStrength: Float = 0.65f,
        lighting: PortraitLighting = PortraitLighting.NATURAL
    ): Result<Bitmap> = withContext(Dispatchers.Default) {
        val tStart = System.nanoTime()
        val seg = segmenter()

        try {
            val w = source.width
            val h = source.height
            val tSeg = System.nanoTime()

            // Detect faces across 0°, 90°, 270° so lying/sideways babies & portraits are segmented upright
            val (faceRotDeg, protectedFaces) = detectFacesAnyOrientation(source)
            val rotatedSrc = if (faceRotDeg != 0) {
                val m = Matrix().apply { postRotate(faceRotDeg.toFloat()) }
                Bitmap.createBitmap(source, 0, 0, w, h, m, true)
            } else source

            val mask = try {
                runSegmentation(seg, rotatedSrc)
            } finally {
                if (rotatedSrc !== source && !rotatedSrc.isRecycled) rotatedSrc.recycle()
            } ?: return@withContext Result.failure(IllegalStateException("Could not segment subject"))
            val segMs = (System.nanoTime() - tSeg) / 1_000_000L

            val rawMw = mask.width
            val rawMh = mask.height
            val buf = mask.buffer
            buf.order(ByteOrder.nativeOrder())
            buf.rewind()
            val rawConf = FloatArray(rawMw * rawMh)
            for (i in rawConf.indices) {
                rawConf[i] = buf.float
            }

            // Un-rotate segmentation confidence mask back into source coordinates if rotatedSrc was used
            val mw: Int
            val mh: Int
            val conf: FloatArray
            when (faceRotDeg) {
                90 -> {
                    mw = rawMh; mh = rawMw
                    conf = FloatArray(mw * mh)
                    for (ry in 0 until rawMh) {
                        for (rx in 0 until rawMw) {
                            val sx = ry
                            val sy = rawMw - 1 - rx
                            conf[sy * mw + sx] = rawConf[ry * rawMw + rx]
                        }
                    }
                }
                270 -> {
                    mw = rawMh; mh = rawMw
                    conf = FloatArray(mw * mh)
                    for (ry in 0 until rawMh) {
                        for (rx in 0 until rawMw) {
                            val sx = rawMh - 1 - ry
                            val sy = rx
                            conf[sy * mw + sx] = rawConf[ry * rawMw + rx]
                        }
                    }
                }
                else -> {
                    mw = rawMw; mh = rawMh; conf = rawConf
                }
            }

            // Verify there is actually a meaningful foreground subject
            val fgFraction = conf.count { it > 0.45f }.toFloat() / conf.size.coerceAtLeast(1)
            Log.d(TAG, "Mask ${mw}x${mh} rot=${faceRotDeg}° faces=${protectedFaces.size}, fgFraction=$fgFraction, blur=$blurStrength, lighting=${lighting.name}")
            if (fgFraction < 0.015f && protectedFaces.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("No portrait subject detected"))
            }

            // Protect detected face/head ovals (forehead + hair + chin) so a face is NEVER accidentally blurred
            if (protectedFaces.isNotEmpty()) {
                val sx = mw.toFloat() / w
                val sy = mh.toFloat() / h
                for (r in protectedFaces) {
                    val cxF = (r.left + r.right) * 0.5f * sx
                    val cyF = (r.top + r.bottom) * 0.5f * sy
                    val rxF = ((r.width() * 0.68f) * sx).coerceAtLeast(1f)
                    val ryF = ((r.height() * 0.80f) * sy).coerceAtLeast(1f)
                    val x0 = (cxF - rxF).toInt().coerceIn(0, mw - 1)
                    val x1 = (cxF + rxF).toInt().coerceIn(0, mw - 1)
                    val y0 = (cyF - ryF).toInt().coerceIn(0, mh - 1)
                    val y1 = (cyF + ryF).toInt().coerceIn(0, mh - 1)
                    for (py in y0..y1) {
                        val dy = (py - cyF) / ryF
                        val rowOff = py * mw
                        for (px in x0..x1) {
                            val dx = (px - cxF) / rxF
                            val d = dx * dx + dy * dy
                            if (d <= 1.0f) {
                                val boost = if (d <= 0.62f) 1.0f else ((1.0f - d) / 0.38f).coerceIn(0f, 1f)
                                val idx = rowOff + px
                                if (boost > conf[idx]) conf[idx] = boost
                            }
                        }
                    }
                }
            }

            val needBgBlur = lighting != PortraitLighting.STAGE && lighting != PortraitLighting.STAGE_MONO
            val radius = (blurStrength.coerceIn(0.08f, 1f) * (max(w, h) * 0.030f)).toInt().coerceIn(5, 52)

            // OpenCV path: Guided Filter edge snapping + halo-free normalized-convolution background blur
            val tRefine = System.nanoTime()
            var refinedAlphaSmall: FloatArray? = null
            var refinedW = 0
            var refinedH = 0
            var haloFreeBg: Bitmap? = null
            var blurMs = 0L

            if (OpenCvMergeEngine.ensureInitialized()) {
                val scale = (960f / max(w, h)).coerceAtMost(0.5f).coerceAtLeast(0.25f)
                refinedW = (w * scale).toInt().coerceAtLeast(16)
                refinedH = (h * scale).toInt().coerceAtLeast(16)

                val srcRgba = Mat()
                val srcSmall = Mat()
                val grayU8 = Mat()
                val guideF = Mat()
                val rawMaskMat = Mat(mh, mw, CvType.CV_32FC1)
                val upMask = Mat()
                val guided = Mat()
                try {
                    Utils.bitmapToMat(source, srcRgba)
                    Imgproc.resize(srcRgba, srcSmall, Size(refinedW.toDouble(), refinedH.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
                    Imgproc.cvtColor(srcSmall, grayU8, Imgproc.COLOR_RGBA2GRAY)
                    grayU8.convertTo(guideF, CvType.CV_32FC1, 1.0 / 255.0)

                    rawMaskMat.put(0, 0, conf)
                    Imgproc.resize(rawMaskMat, upMask, Size(refinedW.toDouble(), refinedH.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR)

                    // Slight erode strips ML Kit's outer background padding before edge-aware Guided Filter
                    val erodeK = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(3.0, 3.0))
                    val tightMask = Mat()
                    Imgproc.erode(upMask, tightMask, erodeK)
                    erodeK.release()

                    // Drop isolated sharp background islands (pillows, sleeves, wall decor) via connected components
                    val binMask = Mat()
                    val labels = Mat()
                    val stats = Mat()
                    val centroids = Mat()
                    try {
                        Imgproc.threshold(tightMask, binMask, 0.42, 255.0, Imgproc.THRESH_BINARY)
                        binMask.convertTo(binMask, CvType.CV_8UC1)
                        val numLabels = Imgproc.connectedComponentsWithStats(binMask, labels, stats, centroids)
                        if (numLabels > 2) {
                            var largestArea = 0.0
                            for (i in 1 until numLabels) {
                                val area = stats.get(i, Imgproc.CC_STAT_AREA)?.firstOrNull() ?: 0.0
                                if (area > largestArea) largestArea = area
                            }
                            val minKeepArea = largestArea * 0.12
                            val keepArr = IntArray(refinedW * refinedH)
                            labels.get(0, 0, keepArr)
                            val maskData = FloatArray(refinedW * refinedH)
                            tightMask.get(0, 0, maskData)
                            val keepLut = BooleanArray(numLabels)
                            for (i in 1 until numLabels) {
                                val area = stats.get(i, Imgproc.CC_STAT_AREA)?.firstOrNull() ?: 0.0
                                keepLut[i] = area >= minKeepArea
                            }
                            for (p in keepArr.indices) {
                                val lbl = keepArr[p]
                                if (lbl > 0 && !keepLut[lbl]) maskData[p] = 0f
                            }
                            tightMask.put(0, 0, maskData)
                        }
                    } catch (_: Throwable) {
                    } finally {
                        binMask.release(); labels.release(); stats.release(); centroids.release()
                    }

                    // Crisp Joint Guided Filter (He et al.) snaps mask tightly to hair strands, ears, & shirt edges
                    guidedFilter(guideF, tightMask, guided, radius = 5, eps = 0.0018)
                    tightMask.release()
                    Core.min(guided, Scalar(1.0), guided)
                    Core.max(guided, Scalar(0.0), guided)

                    val refined = FloatArray(refinedW * refinedH)
                    guided.get(0, 0, refined)
                    refinedAlphaSmall = refined

                    if (needBgBlur) {
                        val tBlur = System.nanoTime()
                        // Tight dilation keeps subject edges from bleeding bright halos into blurred background
                        val fgMaskDil = Mat()
                        val bgWeight = Mat()
                        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(7.0, 7.0))
                        Imgproc.threshold(guided, fgMaskDil, 0.25, 1.0, Imgproc.THRESH_BINARY)
                        Imgproc.dilate(fgMaskDil, fgMaskDil, kernel)
                        kernel.release()
                        val ones1 = Mat(refinedH, refinedW, CvType.CV_32FC1, Scalar(1.0))
                        Core.subtract(ones1, fgMaskDil, bgWeight)
                        ones1.release()
                        fgMaskDil.release()

                        val srcRgbF = Mat()
                        val srcSmallRgb = Mat()
                        Imgproc.cvtColor(srcSmall, srcSmallRgb, Imgproc.COLOR_RGBA2RGB)
                        srcSmallRgb.convertTo(srcRgbF, CvType.CV_32FC3, 1.0 / 255.0)
                        srcSmallRgb.release()

                        val bgW3 = Mat()
                        Core.merge(listOf(bgWeight, bgWeight, bgWeight), bgW3)
                        val weightedBg = Mat()
                        Core.multiply(srcRgbF, bgW3, weightedBg)

                        val kSmall = ((radius * scale * 2.1f).toInt().coerceAtLeast(3)) or 1
                        val sigmaSmall = (radius * scale).coerceAtLeast(1.2f).toDouble()
                        val blurWeighted = Mat()
                        val blurWt = Mat()
                        Imgproc.GaussianBlur(weightedBg, blurWeighted, Size(kSmall.toDouble(), kSmall.toDouble()), sigmaSmall)
                        Imgproc.GaussianBlur(bgWeight, blurWt, Size(kSmall.toDouble(), kSmall.toDouble()), sigmaSmall)

                        // Normalized division: pure background color right up to the hair boundary!
                        val safeWt = Mat()
                        Core.max(blurWt, Scalar(0.03), safeWt)
                        val safeWt3 = Mat()
                        Core.merge(listOf(safeWt, safeWt, safeWt), safeWt3)
                        val cleanBgF = Mat()
                        Core.divide(blurWeighted, safeWt3, cleanBgF)

                        // Soft fallback toward normal blurred RGB only deep inside silhouette where bgWt≈0
                        val fullBlur = Mat()
                        Imgproc.GaussianBlur(srcRgbF, fullBlur, Size(kSmall.toDouble(), kSmall.toDouble()), sigmaSmall)
                        val fallbackMask = Mat()
                        Core.min(blurWt, Scalar(0.25), fallbackMask)
                        Core.multiply(fallbackMask, Scalar(4.0), fallbackMask)
                        val fb3 = Mat()
                        Core.merge(listOf(fallbackMask, fallbackMask, fallbackMask), fb3)
                        val invFb3 = Mat()
                        // IMPORTANT: Mat.ones(CV_32FC3) sets ONLY channel 0 (Red)! Use Scalar(1,1,1)!
                        val ones3 = Mat(refinedH, refinedW, CvType.CV_32FC3, Scalar(1.0, 1.0, 1.0))
                        Core.subtract(ones3, fb3, invFb3)
                        ones3.release()
                        val partA = Mat()
                        val partB = Mat()
                        val finalBgF = Mat()
                        Core.multiply(cleanBgF, fb3, partA)
                        Core.multiply(fullBlur, invFb3, partB)
                        Core.add(partA, partB, finalBgF)

                        val finalBg8 = Mat()
                        val finalBgRgba = Mat()
                        finalBgF.convertTo(finalBg8, CvType.CV_8UC3, 255.0)
                        Imgproc.cvtColor(finalBg8, finalBgRgba, Imgproc.COLOR_RGB2RGBA)
                        val upBg = Mat()
                        Imgproc.resize(finalBgRgba, upBg, Size(w.toDouble(), h.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR)
                        haloFreeBg = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                            Utils.matToBitmap(upBg, it)
                        }

                        // Cleanup OpenCV blur mats
                        bgWeight.release(); srcRgbF.release(); bgW3.release(); weightedBg.release()
                        blurWeighted.release(); blurWt.release(); safeWt.release(); safeWt3.release()
                        cleanBgF.release(); fullBlur.release(); fallbackMask.release(); fb3.release()
                        invFb3.release(); partA.release(); partB.release(); finalBgF.release()
                        finalBg8.release(); finalBgRgba.release(); upBg.release()
                        blurMs = (System.nanoTime() - tBlur) / 1_000_000L
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "Guided filter refinement fallback", t)
                    refinedAlphaSmall = null
                    haloFreeBg?.recycle()
                    haloFreeBg = null
                } finally {
                    srcRgba.release(); srcSmall.release(); grayU8.release(); guideF.release()
                    rawMaskMat.release(); upMask.release(); guided.release()
                }
            }
            val refineMs = ((System.nanoTime() - tRefine) / 1_000_000L - blurMs).coerceAtLeast(0L)

            val blurredBg = if (needBgBlur) {
                haloFreeBg ?: run {
                    val tB = System.nanoTime()
                    OpenCvMergeEngine.blurBitmap(source, radius).also {
                        blurMs = (System.nanoTime() - tB) / 1_000_000L
                    }
                }
            } else null

            val maskArr = refinedAlphaSmall ?: conf
            val effMw = if (refinedAlphaSmall != null) refinedW else mw
            val effMh = if (refinedAlphaSmall != null) refinedH else mh

            val tBlend = System.nanoTime()
            val srcPx = IntArray(w * h)
            val bgPx = if (blurredBg != null) IntArray(w * h) else IntArray(0)
            val outPx = IntArray(w * h)
            source.getPixels(srcPx, 0, w, 0, 0, w, h)
            if (blurredBg != null) {
                blurredBg.getPixels(bgPx, 0, w, 0, 0, w, h)
                blurredBg.recycle()
            }

            val cx = w * 0.5f
            val cy = h * 0.44f
            val maxDist = sqrt(cx * cx + cy * cy).coerceAtLeast(1f)
            val invMaxDist = 1f / maxDist
            val yScale = (effMh - 1).toFloat() / h
            val xScale = (effMw - 1).toFloat() / w

            for (y in 0 until h) {
                val my = (y * yScale).coerceIn(0f, (effMh - 1).toFloat())
                val y0 = my.toInt()
                val y1 = if (y0 + 1 < effMh) y0 + 1 else effMh - 1
                val fy = my - y0
                val row0 = y0 * effMw
                val row1 = y1 * effMw
                val outRow = y * w
                val dy = y - cy
                val dySq = dy * dy

                for (x in 0 until w) {
                    val mx = (x * xScale).coerceIn(0f, (effMw - 1).toFloat())
                    val x0 = mx.toInt()
                    val x1 = if (x0 + 1 < effMw) x0 + 1 else effMw - 1
                    val fx = mx - x0

                    val v00 = maskArr[row0 + x0]
                    val v10 = maskArr[row0 + x1]
                    val v01 = maskArr[row1 + x0]
                    val v11 = maskArr[row1 + x1]
                    val top = v00 + (v10 - v00) * fx
                    val bot = v01 + (v11 - v01) * fx
                    val rawAlpha = top + (bot - top) * fy

                    // Smooth optical transition preserves fine hair strands without glowing halo
                    var t = (rawAlpha - 0.46f) * 3.33f
                    if (t < 0f) t = 0f else if (t > 1f) t = 1f
                    val alpha = t * t * (3f - 2f * t)

                    val idx = outRow + x
                    val s = srcPx[idx]
                    var sr = ((s ushr 16) and 0xFF).toFloat()
                    var sg = ((s ushr 8) and 0xFF).toFloat()
                    var sb = (s and 0xFF).toFloat()

                    val br: Float
                    val bg: Float
                    val bb: Float

                    when (lighting) {
                        PortraitLighting.NATURAL -> {
                            val b = bgPx[idx]
                            br = ((b ushr 16) and 0xFF).toFloat()
                            bg = ((b ushr 8) and 0xFF).toFloat()
                            bb = (b and 0xFF).toFloat()
                        }
                        PortraitLighting.STUDIO -> {
                            sr = (sr * 1.07f + 5f).coerceIn(0f, 255f)
                            sg = (sg * 1.06f + 4f).coerceIn(0f, 255f)
                            sb = (sb * 1.05f + 3f).coerceIn(0f, 255f)
                            val b = bgPx[idx]
                            br = ((b ushr 16) and 0xFF) * 0.96f
                            bg = ((b ushr 8) and 0xFF) * 0.96f
                            bb = (b and 0xFF) * 0.96f
                        }
                        PortraitLighting.CONTOUR -> {
                            val dx = x - cx
                            val radial = (sqrt(dx * dx + dySq) * invMaxDist).coerceIn(0f, 1f)
                            val sculpt = (1.08f - radial * 0.24f).coerceIn(0.80f, 1.10f)
                            sr = ((sr - 128f) * 1.14f + 128f) * sculpt
                            sg = ((sg - 128f) * 1.14f + 128f) * sculpt
                            sb = ((sb - 128f) * 1.14f + 128f) * sculpt
                            val b = bgPx[idx]
                            br = ((b ushr 16) and 0xFF) * 0.80f
                            bg = ((b ushr 8) and 0xFF) * 0.80f
                            bb = (b and 0xFF) * 0.80f
                        }
                        PortraitLighting.STAGE -> {
                            sr *= 1.06f
                            sg *= 1.05f
                            sb *= 1.04f
                            br = 6f; bg = 6f; bb = 8f
                        }
                        PortraitLighting.STAGE_MONO -> {
                            val lum = 0.299f * sr + 0.587f * sg + 0.114f * sb
                            val mono = (((lum - 128f) * 1.24f) + 132f).coerceIn(0f, 255f)
                            sr = mono; sg = mono; sb = mono
                            br = 4f; bg = 4f; bb = 5f
                        }
                    }

                    val r = (br + (sr - br) * alpha).toInt().coerceIn(0, 255)
                    val g = (bg + (sg - bg) * alpha).toInt().coerceIn(0, 255)
                    val bl = (bb + (sb - bb) * alpha).toInt().coerceIn(0, 255)
                    outPx[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
                }
            }

            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            out.setPixels(outPx, 0, w, 0, 0, w, h)
            val blendMs = (System.nanoTime() - tBlend) / 1_000_000L
            val totalMs = (System.nanoTime() - tStart) / 1_000_000L
            Log.i(TIMING_TAG, "PORTRAIT timing: ${w}x${h} seg=${segMs}ms refine=${refineMs}ms blur=${blurMs}ms blend=${blendMs}ms total=${totalMs}ms")
            Result.success(out)
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    /** Fast box-filter Joint Guided Filter (He et al.) aligning soft mask [p] to luminance edges [I]. */
    private fun guidedFilter(guideI: Mat, srcP: Mat, dst: Mat, radius: Int, eps: Double) {
        val k = Size((radius * 2 + 1).toDouble(), (radius * 2 + 1).toDouble())
        val meanI = Mat(); val meanP = Mat(); val corrI = Mat(); val corrIP = Mat()
        val ii = Mat(); val ip = Mat()
        val varI = Mat(); val covIP = Mat()
        val a = Mat(); val b = Mat()
        val meanA = Mat(); val meanB = Mat()
        try {
            Core.multiply(guideI, guideI, ii)
            Core.multiply(guideI, srcP, ip)
            Imgproc.blur(guideI, meanI, k)
            Imgproc.blur(srcP, meanP, k)
            Imgproc.blur(ii, corrI, k)
            Imgproc.blur(ip, corrIP, k)

            val meanISq = Mat()
            Core.multiply(meanI, meanI, meanISq)
            Core.subtract(corrI, meanISq, varI)
            meanISq.release()

            val meanIMeanP = Mat()
            Core.multiply(meanI, meanP, meanIMeanP)
            Core.subtract(corrIP, meanIMeanP, covIP)
            meanIMeanP.release()

            Core.add(varI, Scalar(eps), varI)
            Core.divide(covIP, varI, a)

            val aMeanI = Mat()
            Core.multiply(a, meanI, aMeanI)
            Core.subtract(meanP, aMeanI, b)
            aMeanI.release()

            Imgproc.blur(a, meanA, k)
            Imgproc.blur(b, meanB, k)

            val meanAI = Mat()
            Core.multiply(meanA, guideI, meanAI)
            Core.add(meanAI, meanB, dst)
            meanAI.release()
        } finally {
            meanI.release(); meanP.release(); corrI.release(); corrIP.release()
            ii.release(); ip.release(); varI.release(); covIP.release()
            a.release(); b.release(); meanA.release(); meanB.release()
        }
    }

    private suspend fun detectFacesAnyOrientation(bmp: Bitmap): Pair<Int, List<Rect>> {
        val det = faceDetector()
        val origW = bmp.width
        val origH = bmp.height
        val maxSide = max(origW, origH)
        val scale = (960f / maxSide).coerceAtMost(1f)
        val probe = if (scale < 0.98f) {
            Bitmap.createScaledBitmap(bmp, (origW * scale).toInt().coerceAtLeast(32), (origH * scale).toInt().coerceAtLeast(32), true)
        } else bmp
        val inv = 1f / scale
        val pw = probe.width
        val ph = probe.height

        fun upscale(r: Rect): Rect = Rect(
            (r.left * inv).toInt().coerceIn(0, origW),
            (r.top * inv).toInt().coerceIn(0, origH),
            (r.right * inv).toInt().coerceIn(0, origW),
            (r.bottom * inv).toInt().coerceIn(0, origH)
        )

        try {
            val faces0 = runFaceDetect(det, probe, 0)
            if (faces0.isNotEmpty()) return 0 to faces0.map(::upscale)
            val faces90 = runFaceDetect(det, probe, 90)
            if (faces90.isNotEmpty()) {
                val mapped = faces90.map { r -> upscale(Rect(r.top, ph - r.right, r.bottom, ph - r.left)) }
                return 90 to mapped
            }
            val faces270 = runFaceDetect(det, probe, 270)
            if (faces270.isNotEmpty()) {
                val mapped = faces270.map { r -> upscale(Rect(pw - r.bottom, r.left, pw - r.top, r.right)) }
                return 270 to mapped
            }
            return 0 to emptyList()
        } finally {
            if (probe !== bmp && !probe.isRecycled) probe.recycle()
        }
    }

    private suspend fun runFaceDetect(det: FaceDetector, bmp: Bitmap, rotDeg: Int): List<Rect> =
        suspendCancellableCoroutine { cont ->
            val input = InputImage.fromBitmap(bmp, rotDeg)
            det.process(input)
                .addOnSuccessListener { list ->
                    if (cont.isActive) cont.resume(list.map { it.boundingBox })
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(emptyList())
                }
        }

    private suspend fun runSegmentation(
        segmenter: com.google.mlkit.vision.segmentation.Segmenter,
        bmp: Bitmap
    ): SegmentationMask? = suspendCancellableCoroutine { cont ->
        val input = InputImage.fromBitmap(bmp, 0)
        segmenter.process(input)
            .addOnSuccessListener { mask ->
                if (cont.isActive) cont.resume(mask)
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume(null)
            }
    }
}
