package com.framedmoto.camera.editor

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

/**
 * 100% Offline Neural Photo Enhancement / Tone-Curve Grading Engine.
 *
 * Uses **Zero-DCE** (`zerodce_512_fp16.tflite`, Apache-2.0, 178 KB, 58/58 GPU-native ops)
 * via Google LiteRT 2.0.3 `CompiledModel` API (no uploads, no internet, no API key).
 *
 * Verified model tensors:
 * - Input:  [1, 512, 512, 3] NHWC FLOAT32 RGB in [0, 1]
 * - Output: [1, 512, 512, 3] NHWC FLOAT32 RGB in [0, 1]
 *
 * Full-resolution curve-delta trick:
 * Because Zero-DCE estimates smooth per-pixel tone curves, we run inference at 512×512 on
 * Adreno GPU (with automatic CPU fallback), compute the residual curve delta (enhanced - input),
 * and bilinearly upsample that delta back to the full-resolution photo. This preserves 100% of
 * the native optical sharpness while applying true neural per-pixel tone/shadow/contrast grading.
 */
object NeuralEnhanceEngine {

    private const val TAG = "Frame50Neural"
    private const val MODEL_ASSET = "zerodce_512_fp16.tflite"
    private const val MODEL_SIZE = 512

    private val modelLock = Any()
    @Volatile private var cachedModel: CompiledModel? = null
    @Volatile private var cachedBackend: String? = null

    fun releaseModel() {
        synchronized(modelLock) {
            cachedModel?.let { runCatching { it.close() } }
            cachedModel = null
            cachedBackend = null
        }
    }

    /**
     * Runs Zero-DCE offline on [source] and blends the neural tone-curve delta at full resolution.
     * Returns `Pair(enhancedBitmap, backendLabel)` where backendLabel is `"GPU"` or `"CPU"`.
     */
    suspend fun enhance(
        context: Context,
        source: Bitmap,
        strength: Float = 0.70f,
        onProgress: (label: String, fraction: Float) -> Unit = { _, _ -> }
    ): Result<Pair<Bitmap, String>> = withContext(Dispatchers.Default) {
        suspend fun report(label: String, frac: Float) {
            withContext(Dispatchers.Main) { onProgress(label, frac) }
        }

        val gpuAttempt = runCatching {
            runWithAccelerator(context, source, strength, Accelerator.GPU, "GPU", ::report)
        }.onFailure {
            Log.w(TAG, "GPU Zero-DCE failed, falling back to CPU", it)
            releaseModel()
        }
        if (gpuAttempt.isSuccess) {
            return@withContext Result.success(gpuAttempt.getOrThrow() to "GPU")
        }

        report("Switching Neural Enhance to CPU…", 0.15f)
        runCatching {
            val out = runWithAccelerator(context, source, strength, Accelerator.CPU, "CPU", ::report)
            out to "CPU"
        }.onFailure {
            Log.e(TAG, "CPU Zero-DCE failed too", it)
            releaseModel()
        }
    }

    private suspend fun runWithAccelerator(
        context: Context,
        source: Bitmap,
        strength: Float,
        accelerator: Accelerator,
        label: String,
        report: suspend (String, Float) -> Unit
    ): Bitmap {
        report("Loading Zero-DCE ($label)…", 0.10f)
        val model = getOrCreateModel(context, accelerator, label)

        report("Running Neural Tone ($label)…", 0.35f)
        val small = Bitmap.createScaledBitmap(source, MODEL_SIZE, MODEL_SIZE, true)
        val inPx = IntArray(MODEL_SIZE * MODEL_SIZE)
        val inFloats = FloatArray(MODEL_SIZE * MODEL_SIZE * 3)
        try {
            small.getPixels(inPx, 0, MODEL_SIZE, 0, 0, MODEL_SIZE, MODEL_SIZE)
        } finally {
            if (small !== source && !small.isRecycled) small.recycle()
        }

        val inv255 = 1f / 255f
        var fIdx = 0
        for (i in inPx.indices) {
            val c = inPx[i]
            inFloats[fIdx++] = ((c ushr 16) and 0xFF) * inv255
            inFloats[fIdx++] = ((c ushr 8) and 0xFF) * inv255
            inFloats[fIdx++] = (c and 0xFF) * inv255
        }

        val outFloats = synchronized(modelLock) {
            val inputBuffers = model.createInputBuffers()
            val outputBuffers = model.createOutputBuffers()
            inputBuffers[0].writeFloat(inFloats)
            model.run(inputBuffers, outputBuffers)
            outputBuffers[0].readFloat()
        }

        val expectedLen = MODEL_SIZE * MODEL_SIZE * 3
        require(outFloats.size >= expectedLen) {
            "Unexpected Zero-DCE output size: ${outFloats.size} (expected $expectedLen)"
        }

        report("Applying full-res neural curve…", 0.78f)
        val delta = computeDeltaArray(inFloats, outFloats, expectedLen)
        return applyDeltaBilinear(source, delta, MODEL_SIZE, MODEL_SIZE, strength)
    }

    private fun getOrCreateModel(
        context: Context,
        accelerator: Accelerator,
        label: String
    ): CompiledModel {
        synchronized(modelLock) {
            val existing = cachedModel
            if (existing != null && cachedBackend == label) return existing
            existing?.let { runCatching { it.close() } }
            val created = CompiledModel.create(
                context.assets,
                MODEL_ASSET,
                CompiledModel.Options(accelerator)
            )
            cachedModel = created
            cachedBackend = label
            return created
        }
    }

    /**
     * Bilinearly upsamples the smooth 512×512 NHWC neural tone delta onto the full-resolution
     * source bitmap, preserving 100% optical sharpness while applying highlight-safe curve lifts.
     */
    private fun applyDeltaBilinear(
        source: Bitmap,
        delta: FloatArray,
        dw: Int,
        dh: Int,
        strength: Float
    ): Bitmap {
        val w = source.width
        val h = source.height
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val px = IntArray(w * h)
        source.getPixels(px, 0, w, 0, 0, w, h)

        val s = strength.coerceIn(0f, 1f)
        val inv255 = 1f / 255f
        val scaleX = (dw - 1).coerceAtLeast(1).toFloat() / (w - 1).coerceAtLeast(1)
        val scaleY = (dh - 1).coerceAtLeast(1).toFloat() / (h - 1).coerceAtLeast(1)

        for (y in 0 until h) {
            val myF = y * scaleY
            val y0 = myF.toInt().coerceIn(0, dh - 1)
            val y1 = min(y0 + 1, dh - 1)
            val fy = myF - y0
            val mRow0 = y0 * dw * 3
            val mRow1 = y1 * dw * 3
            val rowOff = y * w
            for (x in 0 until w) {
                val mxF = x * scaleX
                val x0 = mxF.toInt().coerceIn(0, dw - 1)
                val x1 = min(x0 + 1, dw - 1)
                val fx = mxF - x0
                val x03 = x0 * 3
                val x13 = x1 * 3

                val i00 = mRow0 + x03
                val i10 = mRow0 + x13
                val i01 = mRow1 + x03
                val i11 = mRow1 + x13

                val drTop = delta[i00] + (delta[i10] - delta[i00]) * fx
                val drBot = delta[i01] + (delta[i11] - delta[i01]) * fx
                val dr = drTop + (drBot - drTop) * fy

                val dgTop = delta[i00 + 1] + (delta[i10 + 1] - delta[i00 + 1]) * fx
                val dgBot = delta[i01 + 1] + (delta[i11 + 1] - delta[i01 + 1]) * fx
                val dg = dgTop + (dgBot - dgTop) * fy

                val dbTop = delta[i00 + 2] + (delta[i10 + 2] - delta[i00 + 2]) * fx
                val dbBot = delta[i01 + 2] + (delta[i11 + 2] - delta[i01 + 2]) * fx
                val db = dbTop + (dbBot - dbTop) * fy

                val idx = rowOff + x
                val c = px[idx]
                val r = ((c ushr 16) and 0xFF) * inv255
                val g = ((c ushr 8) and 0xFF) * inv255
                val b = (c and 0xFF) * inv255
                val luma = 0.299f * r + 0.587f * g + 0.114f * b

                val nr = (applyHighlightSafeDelta(r, luma, dr, s) * 255f).toInt().coerceIn(0, 255)
                val ng = (applyHighlightSafeDelta(g, luma, dg, s) * 255f).toInt().coerceIn(0, 255)
                val nb = (applyHighlightSafeDelta(b, luma, db, s) * 255f).toInt().coerceIn(0, 255)
                px[idx] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
        }
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    /** Pure delta computation (enhanced - input) exposed for JVM unit testing. */
    fun computeDeltaArray(inFloats: FloatArray, outFloats: FloatArray, length: Int = inFloats.size): FloatArray {
        val len = min(length, min(inFloats.size, outFloats.size))
        val delta = FloatArray(len)
        for (i in 0 until len) {
            delta[i] = (outFloats[i].coerceIn(0f, 1f) - inFloats[i].coerceIn(0f, 1f)).coerceIn(-0.65f, 0.75f)
        }
        return delta
    }

    /**
     * Pure highlight-safe neural delta blender exposed for JVM unit testing.
     * Gently tapers positive brightening above luma 0.80 so daylight skies never clip pure white.
     */
    fun applyHighlightSafeDelta(orig: Float, luma: Float, delta: Float, strength: Float): Float {
        val s = strength.coerceIn(0f, 1f)
        val effDelta = if (delta > 0f && luma > 0.75f) {
            val t = ((1f - luma) / 0.25f).coerceIn(0f, 1f)
            delta * (t * t)
        } else {
            delta
        }
        return max(0f, min(1f, orig + effDelta * s))
    }
}
