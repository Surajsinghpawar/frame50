package com.framedmoto.camera.editor

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import com.framedmoto.camera.data.PortraitLighting
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.SegmentationMask
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.sqrt

/**
 * On-device Portrait Mode Engine using ML Kit Selfie Segmentation (16.0.0-beta6),
 * f-stop aperture bokeh blur (f/1.4 -> f/16), and stock-camera lighting styles:
 * Natural, Studio, Contour, Stage, and Stage Mono.
 */
object PortraitBlurEngine {

    private const val TAG = "Frame50Portrait"
    private const val TIMING_TAG = "Frame50Cam2"

    private val clientLock = Any()
    @Volatile private var cachedSegmenter: com.google.mlkit.vision.segmentation.Segmenter? = null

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

    fun releaseClient() {
        synchronized(clientLock) {
            cachedSegmenter?.let { runCatching { it.close() } }
            cachedSegmenter = null
        }
    }

    val F_STOPS = listOf(1.4f, 1.8f, 2.0f, 2.8f, 4.0f, 5.6f, 8.0f, 11f, 16f)

    fun fStopToBlurStrength(fStop: Float): Float {
        // Maps f/1.4 (strong creamy bokeh = 1.0) -> f/16 (nearly sharp = 0.08)
        val clamped = fStop.coerceIn(1.4f, 16f)
        val logRatio = (kotlin.math.ln(clamped) - kotlin.math.ln(1.4f)) / (kotlin.math.ln(16f) - kotlin.math.ln(1.4f))
        return (1.0f - logRatio * 0.92f).coerceIn(0.08f, 1.0f)
    }

    suspend fun applyPortraitBlur(
        source: Bitmap,
        blurStrength: Float = 0.65f,
        lighting: PortraitLighting = PortraitLighting.NATURAL
    ): Result<Bitmap> = withContext(Dispatchers.Default) {
        val tStart = System.nanoTime()
        val seg = segmenter()

        try {
            val tSeg = System.nanoTime()
            val mask = runSegmentation(seg, source)
                ?: return@withContext Result.failure(IllegalStateException("Could not segment subject"))
            val segMs = (System.nanoTime() - tSeg) / 1_000_000L

            val w = source.width
            val h = source.height
            val mw = mask.width
            val mh = mask.height
            val buf = mask.buffer
            buf.order(ByteOrder.nativeOrder())
            buf.rewind()
            val conf = FloatArray(mw * mh)
            for (i in conf.indices) {
                conf[i] = buf.float
            }

            // Verify there is actually a meaningful foreground subject
            val fgFraction = conf.count { it > 0.45f }.toFloat() / conf.size.coerceAtLeast(1)
            Log.d(TAG, "Mask ${mw}x${mh}, fgFraction=$fgFraction, blur=$blurStrength, lighting=${lighting.name}")
            if (fgFraction < 0.015f) {
                return@withContext Result.failure(IllegalStateException("No portrait subject detected"))
            }

            val needBgBlur = lighting != PortraitLighting.STAGE && lighting != PortraitLighting.STAGE_MONO
            val tBlur = System.nanoTime()
            val radius = (blurStrength.coerceIn(0.08f, 1f) * (max(w, h) * 0.030f)).toInt().coerceIn(5, 52)
            val blurredBg = if (needBgBlur) {
                OpenCvMergeEngine.blurBitmap(source, radius)
            } else null
            val blurMs = (System.nanoTime() - tBlur) / 1_000_000L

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

            // Bilinear mask sample + smoothstep edge feathering + lighting style
            for (y in 0 until h) {
                val my = (y.toFloat() / h * (mh - 1)).coerceIn(0f, (mh - 1).toFloat())
                val y0 = my.toInt()
                val y1 = (y0 + 1).coerceAtMost(mh - 1)
                val fy = my - y0

                for (x in 0 until w) {
                    val mx = (x.toFloat() / w * (mw - 1)).coerceIn(0f, (mw - 1).toFloat())
                    val x0 = mx.toInt()
                    val x1 = (x0 + 1).coerceAtMost(mw - 1)
                    val fx = mx - x0

                    val v00 = conf[y0 * mw + x0]
                    val v10 = conf[y0 * mw + x1]
                    val v01 = conf[y1 * mw + x0]
                    val v11 = conf[y1 * mw + x1]
                    val top = v00 + (v10 - v00) * fx
                    val bot = v01 + (v11 - v01) * fx
                    val rawAlpha = top + (bot - top) * fy

                    // Feather between 0.35..0.75 for natural hair/shoulder edges
                    val t = ((rawAlpha - 0.35f) / 0.40f).coerceIn(0f, 1f)
                    val alpha = t * t * (3f - 2f * t)

                    val idx = y * w + x
                    val s = srcPx[idx]
                    var sr = Color.red(s).toFloat()
                    var sg = Color.green(s).toFloat()
                    var sb = Color.blue(s).toFloat()

                    val br: Float
                    val bg: Float
                    val bb: Float

                    when (lighting) {
                        PortraitLighting.NATURAL -> {
                            val b = bgPx[idx]
                            br = Color.red(b).toFloat()
                            bg = Color.green(b).toFloat()
                            bb = Color.blue(b).toFloat()
                        }
                        PortraitLighting.STUDIO -> {
                            // Subtle bright clean subject fill + soft bokeh background
                            sr = (sr * 1.07f + 5f).coerceIn(0f, 255f)
                            sg = (sg * 1.06f + 4f).coerceIn(0f, 255f)
                            sb = (sb * 1.05f + 3f).coerceIn(0f, 255f)
                            val b = bgPx[idx]
                            br = Color.red(b).toFloat() * 0.96f
                            bg = Color.green(b).toFloat() * 0.96f
                            bb = Color.blue(b).toFloat() * 0.96f
                        }
                        PortraitLighting.CONTOUR -> {
                            // Directional sculpted contrast on subject + softly dimmed background
                            val dx = x - cx
                            val dy = y - cy
                            val radial = (sqrt(dx * dx + dy * dy) / maxDist).coerceIn(0f, 1f)
                            val sculpt = (1.08f - radial * 0.24f).coerceIn(0.80f, 1.10f)
                            sr = ((sr - 128f) * 1.14f + 128f) * sculpt
                            sg = ((sg - 128f) * 1.14f + 128f) * sculpt
                            sb = ((sb - 128f) * 1.14f + 128f) * sculpt
                            val b = bgPx[idx]
                            br = Color.red(b).toFloat() * 0.80f
                            bg = Color.green(b).toFloat() * 0.80f
                            bb = Color.blue(b).toFloat() * 0.80f
                        }
                        PortraitLighting.STAGE -> {
                            // Subject cleanly lit against dramatic deep stage black
                            sr = (sr * 1.06f).coerceIn(0f, 255f)
                            sg = (sg * 1.05f).coerceIn(0f, 255f)
                            sb = (sb * 1.04f).coerceIn(0f, 255f)
                            br = 6f; bg = 6f; bb = 8f
                        }
                        PortraitLighting.STAGE_MONO -> {
                            val lum = (0.299f * sr + 0.587f * sg + 0.114f * sb)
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
            Log.i(TIMING_TAG, "PORTRAIT timing: ${w}x${h} seg=${segMs}ms blur=${blurMs}ms blend=${blendMs}ms total=${totalMs}ms")
            Result.success(out)
        } catch (t: Throwable) {
            Result.failure(t)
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
