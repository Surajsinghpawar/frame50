package com.framedmoto.camera.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Offline on-device "AI Enhance" Super-Resolution powered by LiteRT 2.0.3 CompiledModel API
 * and Real-ESRGAN General x4v3 (SRVGGNetCompact, FP16, 3.4 MB, BSD-3-Clause).
 *
 * Model contract (verified from litert-community/real-esrgan-x4v3-litert):
 * - Input:  [1, 128, 128, 3] NHWC, RGB float in [0, 1]
 * - Output: [1, 3, 512, 512] NCHW, RGB float in [0, 1] (4x upscale)
 *
 * Runs GPU-first on Adreno 735 with automatic CPU fallback if GPU shader compilation fails.
 */
object SuperResEngine {

    private const val TAG = "Frame50SR"
    private const val MODEL_ASSET = "realesr_general_x4v3.tflite"
    private const val TILE_IN = 128
    private const val TILE_OUT = 512 // 4x scale
    private const val SCALE = 4

    suspend fun enhance(
        context: Context,
        source: Bitmap,
        onProgress: (label: String, fraction: Float) -> Unit = { _, _ -> }
    ): Result<Bitmap> = withContext(Dispatchers.Default) {
        var model: CompiledModel? = null
        try {
            onProgress("Loading LiteRT SR model…", 0.05f)
            // Try Adreno 735 GPU first, fall back cleanly to CPU
            model = runCatching {
                CompiledModel.create(
                    context.assets,
                    MODEL_ASSET,
                    CompiledModel.Options(Accelerator.GPU)
                )
            }.onFailure {
                Log.w(TAG, "GPU CompiledModel failed, falling back to CPU", it)
            }.getOrElse {
                CompiledModel.create(
                    context.assets,
                    MODEL_ASSET,
                    CompiledModel.Options(Accelerator.CPU)
                )
            }

            // Prepare clean working base (max 512px -> 2048px 4x output; keeps processing snappy & OOM-safe)
            val maxBaseEdge = 512
            val baseRatio = min(1f, maxBaseEdge.toFloat() / max(source.width, source.height))
            val baseW = max(TILE_IN, ((source.width * baseRatio).toInt() / 4) * 4)
            val baseH = max(TILE_IN, ((source.height * baseRatio).toInt() / 4) * 4)
            val baseBmp = Bitmap.createScaledBitmap(source, baseW, baseH, true)

            val outW = baseW * SCALE
            val outH = baseH * SCALE
            val outAccumR = FloatArray(outW * outH)
            val outAccumG = FloatArray(outW * outH)
            val outAccumB = FloatArray(outW * outH)
            val outWeight = FloatArray(outW * outH)

            val stride = 112 // 16px overlap eliminates tile border seams
            val cols = max(1, ceil((baseW - TILE_IN).coerceAtLeast(0).toDouble() / stride).toInt() + 1)
            val rows = max(1, ceil((baseH - TILE_IN).coerceAtLeast(0).toDouble() / stride).toInt() + 1)
            val totalTiles = cols * rows

            val inputBuffers = model.createInputBuffers()
            val outputBuffers = model.createOutputBuffers()
            val tilePixels = IntArray(TILE_IN * TILE_IN)
            val inputFloats = FloatArray(TILE_IN * TILE_IN * 3)
            val planeSize = TILE_OUT * TILE_OUT

            var done = 0
            for (r in 0 until rows) {
                val y0 = min(r * stride, (baseH - TILE_IN).coerceAtLeast(0))
                for (c in 0 until cols) {
                    val x0 = min(c * stride, (baseW - TILE_IN).coerceAtLeast(0))
                    onProgress("AI Enhance tile ${done + 1}/$totalTiles…", 0.1f + 0.82f * (done.toFloat() / totalTiles))

                    baseBmp.getPixels(tilePixels, 0, TILE_IN, x0, y0, TILE_IN, TILE_IN)
                    // Pack NHWC RGB [0, 1]
                    var pIdx = 0
                    for (i in tilePixels.indices) {
                        val px = tilePixels[i]
                        inputFloats[pIdx++] = Color.red(px) / 255f
                        inputFloats[pIdx++] = Color.green(px) / 255f
                        inputFloats[pIdx++] = Color.blue(px) / 255f
                    }

                    inputBuffers[0].writeFloat(inputFloats)
                    model.run(inputBuffers, outputBuffers)
                    val outFloats = outputBuffers[0].readFloat()

                    // Unpack NCHW [1, 3, 512, 512] with soft edge feathering
                    val dstX0 = x0 * SCALE
                    val dstY0 = y0 * SCALE
                    for (ty in 0 until TILE_OUT) {
                        val wy = min(1f, min(ty + 1, TILE_OUT - ty).toFloat() / 24f)
                        val rowBase = (dstY0 + ty) * outW + dstX0
                        val chRow = ty * TILE_OUT
                        for (tx in 0 until TILE_OUT) {
                            val wx = min(1f, min(tx + 1, TILE_OUT - tx).toFloat() / 24f)
                            val wgt = (wx * wy).coerceAtLeast(0.01f)
                            val oIdx = rowBase + tx
                            val chIdx = chRow + tx
                            outAccumR[oIdx] += outFloats[chIdx].coerceIn(0f, 1f) * wgt
                            outAccumG[oIdx] += outFloats[planeSize + chIdx].coerceIn(0f, 1f) * wgt
                            outAccumB[oIdx] += outFloats[planeSize * 2 + chIdx].coerceIn(0f, 1f) * wgt
                            outWeight[oIdx] += wgt
                        }
                    }
                    done++
                }
            }

            if (baseBmp !== source) baseBmp.recycle()

            onProgress("Blending super-resolved image…", 0.96f)
            val resultPixels = IntArray(outW * outH)
            for (i in resultPixels.indices) {
                val inv = 1f / outWeight[i].coerceAtLeast(0.001f)
                val rr = (outAccumR[i] * inv * 255f).toInt().coerceIn(0, 255)
                val gg = (outAccumG[i] * inv * 255f).toInt().coerceIn(0, 255)
                val bb = (outAccumB[i] * inv * 255f).toInt().coerceIn(0, 255)
                resultPixels[i] = (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
            }
            val outBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            outBmp.setPixels(resultPixels, 0, outW, 0, 0, outW, outH)
            Result.success(outBmp)
        } catch (t: Throwable) {
            Log.e(TAG, "LiteRT SuperRes failed", t)
            Result.failure(t)
        } finally {
            runCatching { model?.close() }
        }
    }
}
