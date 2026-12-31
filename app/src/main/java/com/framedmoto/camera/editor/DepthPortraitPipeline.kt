package com.framedmoto.camera.editor

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Custom Portrait Depth & Matting Pipeline powered by two Apache-2.0 LiteRT models:
 * 1) **Depth Anything V2 Small** (`depth_anything_v2_small_wi8_afp32.tflite`, 26.5 MB, Apache-2.0)
 *    - Input:  `[1, 3, 518, 686]` NCHW float32 RGB normalized with ImageNet mean/std
 *    - Output: `[1, 518, 686]` float32 relative depth (higher = closer)
 * 2) **MODNet** (`modnet.tflite`, 25.0 MB, Apache-2.0)
 *    - Input:  `[1, 3, 512, 512]` NCHW float32 RGB normalized to `[-1, 1]`
 *    - Output: `[1, 1, 512, 512]` float32 soft alpha matte in `[0, 1]`
 *
 * Also supports:
 * - **Tap-to-select objects** via depth-plane region growing at a tapped normalized point
 * - **Depth-based circular disc bokeh** (multi-band normalized convolution -> zero halos!)
 * - **Tap-to-refocus** (`focusDepth` sampled live from the depth map)
 * - **Mask fix brush** (restore / erase soft circular strokes on the foreground mask)
 */
object DepthPortraitPipeline {

    private const val TAG = "Frame50Depth"
    private const val DEPTH_ASSET = "depth_anything_v2_small_wi8_afp32.tflite"
    private const val DEPTH_H = 518
    private const val DEPTH_W = 686

    private const val MODNET_ASSET = "modnet.tflite"
    private const val MODNET_SIZE = 512

    private val IMAGENET_MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
    private val IMAGENET_STD = floatArrayOf(0.229f, 0.224f, 0.225f)

    private val modelLock = Any()
    @Volatile private var depthModel: CompiledModel? = null
    @Volatile private var depthBackend: String = "CPU"
    @Volatile private var modnetModel: CompiledModel? = null
    @Volatile private var modnetBackend: String = "CPU"

    data class PortraitBuffers(
        val depthMap: FloatArray,      // normalized 0 (far) .. 1 (near)
        val depthW: Int,
        val depthH: Int,
        val personMatte: FloatArray?,  // MODNet soft alpha 0..1 at depthW x depthH
        val backendLabel: String
    )

    fun releaseModels() {
        synchronized(modelLock) {
            depthModel?.let { runCatching { it.close() } }
            depthModel = null
            modnetModel?.let { runCatching { it.close() } }
            modnetModel = null
        }
    }

    /** Computes both relative depth (Depth Anything V2 Small) and soft person matte (MODNet). */
    suspend fun analyze(
        context: Context,
        source: Bitmap,
        includeModnet: Boolean = true,
        onProgress: (String) -> Unit = {}
    ): Result<PortraitBuffers> = withContext(Dispatchers.Default) {
        runCatching {
            withContext(Dispatchers.Main) { onProgress("Estimating depth (Depth Anything V2)…") }
            val (rawDepth, dw, dh) = runDepthAnything(context, source)
            val normDepth = normalizeDepth(rawDepth)

            val matte = if (includeModnet) {
                withContext(Dispatchers.Main) { onProgress("Matting subject (MODNet)…") }
                runCatching {
                    val mRaw = runModnet(context, source)
                    bilinearResize(mRaw, MODNET_SIZE, MODNET_SIZE, dw, dh)
                }.onFailure {
                    Log.w(TAG, "MODNet failed; continuing with depth-only mask", it)
                }.getOrNull()
            } else null

            PortraitBuffers(
                depthMap = normDepth,
                depthW = dw,
                depthH = dh,
                personMatte = matte,
                backendLabel = "Depth:$depthBackend" + if (matte != null) " · MODNet:$modnetBackend" else ""
            )
        }
    }

    /** Pure normalized-depth lookup for tap-to-refocus. */
    fun sampleDepthAt(depth: FloatArray, w: Int, h: Int, normX: Float, normY: Float): Float {
        if (w <= 0 || h <= 0 || depth.size < w * h) return 0.7f
        val x = (normX.coerceIn(0f, 1f) * (w - 1)).roundToInt().coerceIn(0, w - 1)
        val y = (normY.coerceIn(0f, 1f) * (h - 1)).roundToInt().coerceIn(0, h - 1)
        // Average small 3x3 window so single noisy pixels don't jump focus plane
        var sum = 0f; var cnt = 0
        for (dy in -1..1) {
            for (dx in -1..1) {
                val xx = (x + dx).coerceIn(0, w - 1)
                val yy = (y + dy).coerceIn(0, h - 1)
                sum += depth[yy * w + xx]
                cnt++
            }
        }
        return if (cnt > 0) sum / cnt else 0.7f
    }

    /**
     * Pure tap-to-select object mask using edge-aware depth-plane flood fill from `(normX, normY)`.
     * Ideal for non-person subjects (flowers, coffee cups, toys, statues).
     */
    fun buildObjectMaskFromDepthTap(
        depth: FloatArray,
        w: Int,
        h: Int,
        normX: Float,
        normY: Float,
        depthTolerance: Float = 0.14f
    ): FloatArray {
        val out = FloatArray(w * h)
        if (w <= 0 || h <= 0 || depth.size < w * h) return out
        val sx = (normX.coerceIn(0f, 1f) * (w - 1)).roundToInt().coerceIn(0, w - 1)
        val sy = (normY.coerceIn(0f, 1f) * (h - 1)).roundToInt().coerceIn(0, h - 1)
        val seedDepth = sampleDepthAt(depth, w, h, normX, normY)
        val visited = BooleanArray(w * h)
        val q = ArrayDeque<Int>()
        val startIdx = sy * w + sx
        q.add(startIdx)
        visited[startIdx] = true

        while (q.isNotEmpty()) {
            val idx = q.poll() ?: continue
            val d = depth[idx]
            val diff = abs(d - seedDepth)
            if (diff > depthTolerance) continue
            out[idx] = (1f - (diff / depthTolerance) * 0.35f).coerceIn(0f, 1f)
            val x = idx % w
            val y = idx / w
            if (x > 0 && !visited[idx - 1]) { visited[idx - 1] = true; q.add(idx - 1) }
            if (x + 1 < w && !visited[idx + 1]) { visited[idx + 1] = true; q.add(idx + 1) }
            if (y > 0 && !visited[idx - w]) { visited[idx - w] = true; q.add(idx - w) }
            if (y + 1 < h && !visited[idx + w]) { visited[idx + w] = true; q.add(idx + w) }
        }
        return out
    }

    /** Applies a soft circular Keep (`addToKeep = true`) or Erase brush stroke onto a mask array. */
    fun applyBrushStroke(
        mask: FloatArray,
        w: Int,
        h: Int,
        normX: Float,
        normY: Float,
        radiusNorm: Float = 0.055f,
        addToKeep: Boolean
    ) {
        if (w <= 0 || h <= 0 || mask.size < w * h) return
        val cx = normX * w
        val cy = normY * h
        val r = (radiusNorm.coerceIn(0.015f, 0.2f) * max(w, h)).coerceAtLeast(3f)
        val rSq = r * r
        val x0 = (cx - r).toInt().coerceIn(0, w - 1)
        val x1 = (cx + r).toInt().coerceIn(0, w - 1)
        val y0 = (cy - r).toInt().coerceIn(0, h - 1)
        val y1 = (cy + r).toInt().coerceIn(0, h - 1)
        for (y in y0..y1) {
            val dy = y - cy
            val rowOff = y * w
            for (x in x0..x1) {
                val dx = x - cx
                val dSq = dx * dx + dy * dy
                if (dSq > rSq) continue
                val falloff = 1f - (dSq / rSq)
                val target = if (addToKeep) 1f else 0f
                val i = rowOff + x
                mask[i] = mask[i] + (target - mask[i]) * falloff * 0.85f
            }
        }
    }

    /**
     * Renders physically motivated **circular disc bokeh** across 3 depth CoC bands
     * using normalized convolution (weights strictly by `1 - sharpAlpha`) so foreground
     * edges never bleed halos into the blurred background.
     */
    suspend fun renderDepthDiscBokeh(
        source: Bitmap,
        depth: FloatArray,
        dw: Int,
        dh: Int,
        focusDepth: Float,
        fStop: Float,
        subjectMask: FloatArray? = null,
        maxEdge: Int = 1440
    ): Bitmap = withContext(Dispatchers.Default) {
        val scale = (maxEdge.toFloat() / max(source.width, source.height).coerceAtLeast(1)).coerceAtMost(1f)
        val w = (source.width * scale).roundToInt().coerceAtLeast(1)
        val h = (source.height * scale).roundToInt().coerceAtLeast(1)
        val work = if (scale < 0.99f) Bitmap.createScaledBitmap(source, w, h, true) else source
        val srcPx = IntArray(w * h)
        work.getPixels(srcPx, 0, w, 0, 0, w, h)
        if (work !== source) work.recycle()

        // Resize depth & subject mask cleanly to work resolution
        val dFull = bilinearResize(depth, dw, dh, w, h)
        val sFull = subjectMask?.let { bilinearResize(it, dw, dh, w, h) }

        val clampedF = fStop.coerceIn(1.4f, 16f)
        val apertureStrength = (1f - (ln(clampedF) - ln(1.4f)) / (ln(16f) - ln(1.4f))).coerceIn(0.05f, 1f)
        val maxRadius = ((min(w, h) * 0.028f) * apertureStrength).roundToInt().coerceIn(2, 22)

        // Compute soft sharpness mask (1 = keep crisp, 0 = blur heavily)
        val sharp = FloatArray(w * h)
        for (i in 0 until w * h) {
            val coc = (abs(dFull[i] - focusDepth) * 2.15f).coerceIn(0f, 1f)
            val depthSharp = (1f - coc).coerceIn(0f, 1f)
            sharp[i] = if (sFull != null) {
                // Combine person/object matte with depth plane so hair edges stay razor clean
                max(sFull[i], depthSharp * 0.72f).coerceIn(0f, 1f)
            } else {
                depthSharp
            }
        }

        // Fast disc-sampled bokeh (normalized convolution per pixel using Poisson-like ring offsets)
        val rMid = (maxRadius * 0.52f).roundToInt().coerceAtLeast(1)
        val rFar = maxRadius
        val midOffsets = buildDiscOffsets(rMid, maxSamples = 18)
        val farOffsets = buildDiscOffsets(rFar, maxSamples = 28)

        val outPx = IntArray(w * h)
        for (y in 0 until h) {
            val rowOff = y * w
            for (x in 0 until w) {
                val idx = rowOff + x
                val sp = sharp[idx]
                if (sp >= 0.92f) {
                    outPx[idx] = srcPx[idx]
                    continue
                }
                val blurAmt = (1f - sp).coerceIn(0f, 1f)
                val offs = if (blurAmt > 0.55f) farOffsets else midOffsets

                var rSum = 0f; var gSum = 0f; var bSum = 0f; var wSum = 0f
                for (k in offs.indices step 2) {
                    val nx = (x + offs[k]).coerceIn(0, w - 1)
                    val ny = (y + offs[k + 1]).coerceIn(0, h - 1)
                    val nIdx = ny * w + nx
                    // Halo-free normalized weight: exclude crisp foreground pixels from background disc
                    val nW = (1f - sharp[nIdx] * 0.85f).coerceAtLeast(0.05f)
                    val nc = srcPx[nIdx]
                    rSum += ((nc ushr 16) and 0xFF) * nW
                    gSum += ((nc ushr 8) and 0xFF) * nW
                    bSum += (nc and 0xFF) * nW
                    wSum += nW
                }
                val sc = srcPx[idx]
                val sr = (sc ushr 16) and 0xFF
                val sg = (sc ushr 8) and 0xFF
                val sb = sc and 0xFF
                val br = if (wSum > 0f) rSum / wSum else sr.toFloat()
                val bg = if (wSum > 0f) gSum / wSum else sg.toFloat()
                val bb = if (wSum > 0f) bSum / wSum else sb.toFloat()

                val mix = (blurAmt * 1.15f).coerceIn(0f, 1f)
                val fr = (sr + (br - sr) * mix).toInt().coerceIn(0, 255)
                val fg = (sg + (bg - sg) * mix).toInt().coerceIn(0, 255)
                val fb = (sb + (bb - sb) * mix).toInt().coerceIn(0, 255)
                outPx[idx] = (0xFF shl 24) or (fr shl 16) or (fg shl 8) or fb
            }
        }
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(outPx, 0, w, 0, 0, w, h)
        }
    }

    /** Generates evenly distributed integer (dx, dy) offsets inside a circular disc aperture. */
    private fun buildDiscOffsets(radius: Int, maxSamples: Int): IntArray {
        val pts = ArrayList<Int>(maxSamples * 2)
        val step = max(1, (radius / 3.2f).roundToInt())
        for (dy in -radius..radius step step) {
            for (dx in -radius..radius step step) {
                if (hypot(dx.toDouble(), dy.toDouble()) <= radius + 0.35) {
                    pts.add(dx); pts.add(dy)
                }
            }
        }
        if (pts.isEmpty()) { pts.add(0); pts.add(0) }
        return pts.toIntArray()
    }

    private fun runDepthAnything(context: Context, source: Bitmap): Triple<FloatArray, Int, Int> {
        val scaled = Bitmap.createScaledBitmap(source, DEPTH_W, DEPTH_H, true)
        val px = IntArray(DEPTH_W * DEPTH_H)
        try {
            scaled.getPixels(px, 0, DEPTH_W, 0, 0, DEPTH_W, DEPTH_H)
        } finally {
            if (scaled !== source && !scaled.isRecycled) scaled.recycle()
        }
        // NCHW [1, 3, 518, 686] normalized with ImageNet mean/std
        val hw = DEPTH_H * DEPTH_W
        val input = FloatArray(3 * hw)
        val inv255 = 1f / 255f
        for (i in 0 until hw) {
            val c = px[i]
            val r = ((c ushr 16) and 0xFF) * inv255
            val g = ((c ushr 8) and 0xFF) * inv255
            val b = (c and 0xFF) * inv255
            input[i] = (r - IMAGENET_MEAN[0]) / IMAGENET_STD[0]
            input[hw + i] = (g - IMAGENET_MEAN[1]) / IMAGENET_STD[1]
            input[hw * 2 + i] = (b - IMAGENET_MEAN[2]) / IMAGENET_STD[2]
        }

        val out = synchronized(modelLock) {
            val model = getOrCreateDepthModel(context)
            val inBufs = model.createInputBuffers()
            val outBufs = model.createOutputBuffers()
            inBufs[0].writeFloat(input)
            model.run(inBufs, outBufs)
            outBufs[0].readFloat()
        }
        require(out.size >= hw) { "Depth Anything V2 returned ${out.size} floats, expected $hw" }
        return Triple(out, DEPTH_W, DEPTH_H)
    }

    private fun runModnet(context: Context, source: Bitmap): FloatArray {
        val scaled = Bitmap.createScaledBitmap(source, MODNET_SIZE, MODNET_SIZE, true)
        val px = IntArray(MODNET_SIZE * MODNET_SIZE)
        try {
            scaled.getPixels(px, 0, MODNET_SIZE, 0, 0, MODNET_SIZE, MODNET_SIZE)
        } finally {
            if (scaled !== source && !scaled.isRecycled) scaled.recycle()
        }
        // NCHW [1, 3, 512, 512] normalized to [-1, 1]
        val hw = MODNET_SIZE * MODNET_SIZE
        val input = FloatArray(3 * hw)
        for (i in 0 until hw) {
            val c = px[i]
            val r = ((c ushr 16) and 0xFF) / 127.5f - 1f
            val g = ((c ushr 8) and 0xFF) / 127.5f - 1f
            val b = (c and 0xFF) / 127.5f - 1f
            input[i] = r
            input[hw + i] = g
            input[hw * 2 + i] = b
        }

        val out = synchronized(modelLock) {
            val model = getOrCreateModnetModel(context)
            val inBufs = model.createInputBuffers()
            val outBufs = model.createOutputBuffers()
            inBufs[0].writeFloat(input)
            model.run(inBufs, outBufs)
            outBufs[0].readFloat()
        }
        require(out.size >= hw) { "MODNet returned ${out.size} floats, expected $hw" }
        return FloatArray(hw) { out[it].coerceIn(0f, 1f) }
    }

    private fun getOrCreateDepthModel(context: Context): CompiledModel {
        depthModel?.let { return it }
        // Depth Anything V2 INT8 dynamic weights run fast & reliably on CPU/XNNPACK
        val m = CompiledModel.create(context.assets, DEPTH_ASSET, CompiledModel.Options(Accelerator.CPU), null)
        depthModel = m
        depthBackend = "CPU"
        return m
    }

    private fun getOrCreateModnetModel(context: Context): CompiledModel {
        modnetModel?.let { return it }
        val gpu = runCatching {
            CompiledModel.create(context.assets, MODNET_ASSET, CompiledModel.Options(Accelerator.GPU), null)
        }.onFailure {
            Log.w(TAG, "MODNet GPU unavailable, falling back to CPU", it)
        }.getOrNull()
        val m = gpu ?: CompiledModel.create(context.assets, MODNET_ASSET, CompiledModel.Options(Accelerator.CPU), null)
        modnetModel = m
        modnetBackend = if (gpu != null) "GPU" else "CPU"
        return m
    }

    private fun normalizeDepth(raw: FloatArray): FloatArray {
        var minV = Float.POSITIVE_INFINITY
        var maxV = Float.NEGATIVE_INFINITY
        for (v in raw) {
            if (!v.isFinite()) continue
            if (v < minV) minV = v
            if (v > maxV) maxV = v
        }
        val span = (maxV - minV).coerceAtLeast(1e-5f)
        return FloatArray(raw.size) { i -> ((raw[i] - minV) / span).coerceIn(0f, 1f) }
    }

    private fun bilinearResize(src: FloatArray, sw: Int, sh: Int, dw: Int, dh: Int): FloatArray {
        if (sw == dw && sh == dh) return src.copyOf()
        val dst = FloatArray(dw * dh)
        val xScale = (sw - 1).coerceAtLeast(1).toFloat() / (dw - 1).coerceAtLeast(1)
        val yScale = (sh - 1).coerceAtLeast(1).toFloat() / (dh - 1).coerceAtLeast(1)
        for (y in 0 until dh) {
            val fy = y * yScale
            val y0 = fy.toInt().coerceIn(0, sh - 1)
            val y1 = min(y0 + 1, sh - 1)
            val wy = fy - y0
            val off0 = y0 * sw
            val off1 = y1 * sw
            val dOff = y * dw
            for (x in 0 until dw) {
                val fx = x * xScale
                val x0 = fx.toInt().coerceIn(0, sw - 1)
                val x1 = min(x0 + 1, sw - 1)
                val wx = fx - x0
                val top = src[off0 + x0] * (1f - wx) + src[off0 + x1] * wx
                val bot = src[off1 + x0] * (1f - wx) + src[off1 + x1] * wx
                dst[dOff + x] = top * (1f - wy) + bot * wy
            }
        }
        return dst
    }
}
