package com.framedmoto.camera.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.framedmoto.camera.data.AspectRatioMode
import com.framedmoto.camera.data.EditRecipe
import com.framedmoto.camera.data.ShotExifSpecs
import java.util.Random
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Non-destructive Film Lab image processor.
 * Runs fast on Snapdragon 8s Gen 3 with optional preview downscaling for instant slider response.
 */
object FilmLabEngine {

    fun render(
        source: Bitmap,
        recipe: EditRecipe,
        specs: ShotExifSpecs,
        isPreview: Boolean
    ): Bitmap {
        val cropped = applyAspectCrop(source, recipe.aspectCrop)
        val working = if (isPreview) {
            scaleDown(cropped, maxEdge = 1120)
        } else {
            cropped.copy(Bitmap.Config.ARGB_8888, true)
        }
        if (cropped != source && cropped != working) cropped.recycle()

        val w = working.width
        val h = working.height
        val pixels = IntArray(w * h)
        working.getPixels(pixels, 0, w, 0, 0, w, h)

        val expMult = 2.0.pow(recipe.exposure.toDouble() * 1.65).toFloat()
        val contrastFactor = (1f + recipe.contrast * 0.72f).coerceIn(0.35f, 1.95f)
        val tempShift = recipe.temperature * 0.16f
        val tintShift = recipe.tint * 0.12f
        val satMult = (1f + recipe.saturation * 0.85f).coerceIn(0f, 2.0f)
        val vibAmt = recipe.vibrance * 0.55f
        val fadeLift = recipe.fade * 0.18f
        val blackShift = recipe.blacks * 0.16f
        val whiteShift = recipe.whites * 0.16f
        val shadowShift = recipe.shadows * 0.28f
        val highlightShift = recipe.highlights * 0.28f
        val shTint = recipe.shadowTint * 0.14f
        val hiTint = recipe.highlightTint * 0.14f
        val mono = recipe.isMonochrome

        // Precompute optional halation / glow buffer at 1/4 resolution for buttery optical bloom
        val needsHalation = recipe.halation > 0.01f
        val needsGlow = recipe.glow > 0.01f
        var halR: FloatArray? = null
        var halG: FloatArray? = null
        var halB: FloatArray? = null
        var bw = 0
        var bh = 0
        if (needsHalation || needsGlow) {
            bw = max(16, w / 4)
            bh = max(16, h / 4)
            val small = Bitmap.createScaledBitmap(working, bw, bh, true)
            val sPx = IntArray(bw * bh)
            small.getPixels(sPx, 0, bw, 0, 0, bw, bh)
            small.recycle()

            val brR = FloatArray(bw * bh)
            val brG = FloatArray(bw * bh)
            val brB = FloatArray(bw * bh)
            val threshold = if (needsHalation) 0.70f else 0.76f
            val inv255Hal = 1f / 255f
            for (i in sPx.indices) {
                val c = sPx[i]
                val r = ((c ushr 16) and 0xFF) * inv255Hal
                val g = ((c ushr 8) and 0xFF) * inv255Hal
                val b = (c and 0xFF) * inv255Hal
                val lum = 0.299f * r + 0.587f * g + 0.114f * b
                if (lum > threshold) {
                    val strength = ((lum - threshold) / (1f - threshold)).coerceIn(0f, 1f)
                    val halBias = recipe.halation
                    val glowBias = recipe.glow
                    brR[i] = strength * (r * glowBias * 0.6f + halBias * 1.15f)
                    brG[i] = strength * (g * glowBias * 0.6f + halBias * 0.28f)
                    brB[i] = strength * (b * glowBias * 0.6f + halBias * 0.06f)
                }
            }
            // Separable 2-pass blur for smooth film halation
            val rad = if (isPreview) 4 else 6
            halR = boxBlur2D(brR, bw, bh, rad)
            halG = boxBlur2D(brG, bw, bh, rad)
            halB = boxBlur2D(brB, bw, bh, rad)
        }

        // Fast deterministic LCG noise for organic film grain
        var rng = recipe.seed * 747796405 + 2891336453.toInt()
        val grainAmt = recipe.grain * 0.20f
        val inv255 = 1f / 255f
        val halScaleX = if (bw > 0) bw.toFloat() / w else 0f
        val halScaleY = if (bh > 0) bh.toFloat() / h else 0f
        val hasHal = halR != null && halG != null && halB != null

        for (y in 0 until h) {
            val by = if (hasHal) (y * halScaleY).toInt().coerceIn(0, bh - 1) else 0
            val bRowOff = by * bw
            val rowOff = y * w
            for (x in 0 until w) {
                val idx = rowOff + x
                val c = pixels[idx]
                var r = ((c ushr 16) and 0xFF) * inv255
                var g = ((c ushr 8) and 0xFF) * inv255
                var b = (c and 0xFF) * inv255

                // Exposure
                r *= expMult
                g *= expMult
                b *= expMult

                // Temperature & Tint
                r += tempShift + tintShift * 0.5f
                g -= tintShift * 0.6f
                b -= tempShift - tintShift * 0.3f

                // Tonal masks (highlights / shadows / whites / blacks)
                val luma = (0.299f * r + 0.587f * g + 0.114f * b).coerceIn(0f, 1.5f)
                val shMask = (1f - luma).coerceIn(0f, 1f).let { it * it }
                val hiMask = luma.coerceIn(0f, 1f).let { it * it }
                val toneDelta = shadowShift * shMask + highlightShift * hiMask +
                    blackShift * (shMask * shMask) + whiteShift * (hiMask * hiMask)
                r += toneDelta
                g += toneDelta
                b += toneDelta

                // Split toning (cool teal shadows ↔ warm amber highlights)
                if (shTint != 0f) {
                    r += shTint * shMask * 0.9f
                    g += shTint * shMask * 0.15f
                    b -= shTint * shMask * 0.95f
                }
                if (hiTint != 0f) {
                    r += hiTint * hiMask * 0.95f
                    g += hiTint * hiMask * 0.35f
                    b -= hiTint * hiMask * 0.85f
                }

                // Contrast around mid-grey pivot
                r = (r - 0.5f) * contrastFactor + 0.5f
                g = (g - 0.5f) * contrastFactor + 0.5f
                b = (b - 0.5f) * contrastFactor + 0.5f

                // Saturation / Vibrance / Monochrome
                if (mono) {
                    val m = (0.34f * r + 0.52f * g + 0.14f * b)
                    r = m
                    g = m
                    b = m
                } else {
                    val maxC = max(r, max(g, b))
                    val minC = min(r, min(g, b))
                    val curSat = if (maxC > 0.001f) (maxC - minC) / maxC else 0f
                    val effSat = satMult + vibAmt * (1f - curSat)
                    val gray = 0.299f * r + 0.587f * g + 0.114f * b
                    r = gray + (r - gray) * effSat
                    g = gray + (g - gray) * effSat
                    b = gray + (b - gray) * effSat
                }

                // Matte Film Fade
                if (fadeLift > 0f) {
                    r = fadeLift + r * (1f - fadeLift * 1.15f)
                    g = fadeLift + g * (1f - fadeLift * 1.15f)
                    b = fadeLift + b * (1f - fadeLift * 1.15f)
                }

                // Add Optical Halation & Glow
                if (hasHal) {
                    val bx = (x * halScaleX).toInt().coerceIn(0, bw - 1)
                    val bIdx = bRowOff + bx
                    val hr = halR!![bIdx]
                    val hg = halG!![bIdx]
                    val hb = halB!![bIdx]
                    if (hr > 0.001f || hg > 0.001f || hb > 0.001f) {
                        r = 1f - (1f - r.coerceIn(0f, 1f)) * (1f - hr.coerceIn(0f, 0.9f))
                        g = 1f - (1f - g.coerceIn(0f, 1f)) * (1f - hg.coerceIn(0f, 0.9f))
                        b = 1f - (1f - b.coerceIn(0f, 1f)) * (1f - hb.coerceIn(0f, 0.9f))
                    }
                }

                // Luminance-weighted organic film grain
                if (grainAmt > 0.001f) {
                    rng = rng * 1664525 + 1013904223
                    val n = (((rng ushr 16) and 0xFF) / 127.5f - 1f)
                    val midWeight = 0.55f + 0.45f * (1f - abs(luma.coerceIn(0f, 1f) - 0.45f) * 2f).coerceIn(0f, 1f)
                    val gVal = n * grainAmt * midWeight
                    r += gVal
                    g += gVal
                    b += gVal
                }

                val ir = (r.coerceIn(0f, 1f) * 255f).toInt()
                val ig = (g.coerceIn(0f, 1f) * 255f).toInt()
                val ib = (b.coerceIn(0f, 1f) * 255f).toInt()
                pixels[idx] = (0xFF shl 24) or (ir shl 16) or (ig shl 8) or ib
            }
        }

        val mutable = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        mutable.setPixels(pixels, 0, w, 0, 0, w, h)
        if (working != mutable) working.recycle()

        val canvas = Canvas(mutable)

        // Optional film gate light leak overlay
        if (recipe.lightLeak > 0.01f) {
            val leakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
                shader = LinearGradient(
                    0f, 0f, w * 0.62f, h * 0.35f,
                    intArrayOf(
                        Color.argb((recipe.lightLeak * 185).toInt(), 255, 118, 40),
                        Color.argb((recipe.lightLeak * 105).toInt(), 240, 62, 74),
                        Color.TRANSPARENT
                    ),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), leakPaint)
        }

        // Optional lens vignette
        if (recipe.vignette > 0.01f) {
            val rad = max(w, h) * 0.72f
            val vigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    w * 0.5f, h * 0.5f, rad,
                    intArrayOf(
                        Color.TRANSPARENT,
                        Color.argb((recipe.vignette * 75).toInt(), 0, 0, 0),
                        Color.argb((recipe.vignette * 195).toInt(), 0, 0, 0)
                    ),
                    floatArrayOf(0.45f, 0.78f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), vigPaint)
        }

        // Subtle deterministic film dust & hairline micro-scratches
        if (recipe.dust > 0.01f) {
            val dustRng = Random(recipe.seed.toLong() + 999L)
            val speckCount = (recipe.dust * 38).toInt()
            val dustPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb((recipe.dust * 170).toInt(), 245, 240, 228)
            }
            repeat(speckCount) {
                val dx = dustRng.nextFloat() * w
                val dy = dustRng.nextFloat() * h
                val dr = (dustRng.nextFloat() * 1.6f + 0.4f) * (w / 1000f).coerceAtLeast(0.8f)
                canvas.drawCircle(dx, dy, dr, dustPaint)
            }
        }

        // Apply finishing frame border & retro date stamp
        return FrameRenderer.applyFrameAndStamp(mutable, recipe, specs)
    }

    private fun boxBlur2D(src: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
        val temp = FloatArray(w * h)
        val out = FloatArray(w * h)
        val inv = 1f / (radius * 2 + 1)

        // Horizontal pass
        for (y in 0 until h) {
            val row = y * w
            var sum = 0f
            for (k in -radius..radius) {
                sum += src[row + k.coerceIn(0, w - 1)]
            }
            for (x in 0 until w) {
                temp[row + x] = sum * inv
                val addIdx = (x + radius + 1).coerceIn(0, w - 1)
                val remIdx = (x - radius).coerceIn(0, w - 1)
                sum += src[row + addIdx] - src[row + remIdx]
            }
        }
        // Vertical pass
        for (x in 0 until w) {
            var sum = 0f
            for (k in -radius..radius) {
                sum += temp[k.coerceIn(0, h - 1) * w + x]
            }
            for (y in 0 until h) {
                out[y * w + x] = sum * inv
                val addIdx = (y + radius + 1).coerceIn(0, h - 1)
                val remIdx = (y - radius).coerceIn(0, h - 1)
                sum += temp[addIdx * w + x] - temp[remIdx * w + x]
            }
        }
        return out
    }

    private fun applyAspectCrop(src: Bitmap, crop: AspectRatioMode?): Bitmap {
        if (crop == null) return src
        val sw = src.width.toFloat()
        val sh = src.height.toFloat()
        val srcAspect = sw / sh
        val targetAspect = crop.portraitAspect

        if (abs(srcAspect - targetAspect) < 0.02f) return src
        val rect = if (srcAspect > targetAspect) {
            val nw = sh * targetAspect
            val left = (sw - nw) * 0.5f
            RectF(left, 0f, left + nw, sh)
        } else {
            val nh = sw / targetAspect
            val top = (sh - nh) * 0.5f
            RectF(0f, top, sw, top + nh)
        }
        val left = rect.left.toInt().coerceIn(0, (src.width - 1).coerceAtLeast(0))
        val top = rect.top.toInt().coerceIn(0, (src.height - 1).coerceAtLeast(0))
        val w = rect.width().toInt().coerceIn(1, (src.width - left).coerceAtLeast(1))
        val h = rect.height().toInt().coerceIn(1, (src.height - top).coerceAtLeast(1))
        return Bitmap.createBitmap(src, left, top, w, h)
    }

    private fun scaleDown(src: Bitmap, maxEdge: Int): Bitmap {
        val largest = max(src.width, src.height)
        if (largest <= maxEdge) return src.copy(Bitmap.Config.ARGB_8888, true)
        val scale = maxEdge.toFloat() / largest
        return Bitmap.createScaledBitmap(
            src,
            (src.width * scale).toInt().coerceAtLeast(1),
            (src.height * scale).toInt().coerceAtLeast(1),
            true
        )
    }
}
