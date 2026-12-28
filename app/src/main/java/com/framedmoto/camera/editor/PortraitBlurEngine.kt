package com.framedmoto.camera.editor

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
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

/**
 * On-device Portrait Blur using ML Kit Selfie Segmentation (16.0.0-beta6)
 * combined with Gaussian bokeh blur (OpenCV with pure-Kotlin fallback) and
 * smoothstep feathered edge blending.
 */
object PortraitBlurEngine {

    private const val TAG = "Frame50Portrait"

    suspend fun applyPortraitBlur(
        source: Bitmap,
        blurStrength: Float = 0.65f
    ): Result<Bitmap> = withContext(Dispatchers.Default) {
        val options = SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
            .build()
        val segmenter = Segmentation.getClient(options)

        try {
            val mask = runSegmentation(segmenter, source)
                ?: return@withContext Result.failure(IllegalStateException("Could not segment subject"))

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
            Log.d(TAG, "Mask ${mw}x${mh}, fgFraction=$fgFraction, blurStrength=$blurStrength")
            if (fgFraction < 0.015f) {
                return@withContext Result.failure(IllegalStateException("No portrait subject detected"))
            }

            val radius = (blurStrength.coerceIn(0.1f, 1f) * (max(w, h) * 0.028f)).toInt().coerceIn(7, 48)
            val blurredBg = OpenCvMergeEngine.blurBitmap(source, radius)

            val srcPx = IntArray(w * h)
            val bgPx = IntArray(w * h)
            val outPx = IntArray(w * h)
            source.getPixels(srcPx, 0, w, 0, 0, w, h)
            blurredBg.getPixels(bgPx, 0, w, 0, 0, w, h)
            blurredBg.recycle()

            // Bilinear mask sample + smoothstep edge feathering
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
                    val b = bgPx[idx]
                    val r = (Color.red(b) + (Color.red(s) - Color.red(b)) * alpha).toInt().coerceIn(0, 255)
                    val g = (Color.green(b) + (Color.green(s) - Color.green(b)) * alpha).toInt().coerceIn(0, 255)
                    val bl = (Color.blue(b) + (Color.blue(s) - Color.blue(b)) * alpha).toInt().coerceIn(0, 255)
                    outPx[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
                }
            }

            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            out.setPixels(outPx, 0, w, 0, 0, w, h)
            Result.success(out)
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            runCatching { segmenter.close() }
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
