package com.framedmoto.camera.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.framedmoto.camera.data.AspectRatioMode
import com.framedmoto.camera.data.CameraCalibration
import com.framedmoto.camera.data.ColorWheelGrade
import com.framedmoto.camera.data.CurveChannel
import com.framedmoto.camera.data.CurvePoint
import com.framedmoto.camera.data.EditRecipe
import com.framedmoto.camera.data.HslChannel
import com.framedmoto.camera.data.HslMixer
import com.framedmoto.camera.data.ShotExifSpecs
import com.framedmoto.camera.data.ToneCurves
import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Non-destructive Film Lab image processor.
 * Runs fast on Snapdragon 8s Gen 3 with optional preview downscaling for instant slider response.
 * Includes full Framed-parity pipeline:
 * - Light (exposure, contrast, highlights, shadows, whites, blacks, fade, temperature, tint)
 * - Color (saturation, vibrance, 8-band HSL mixer, 3-way color grading wheels, RGB/R/G/B curves, camera calibration, B&W)
 * - Analog effects (motion blur, halation, glow, grain, light leak, scratches, dust, vignette)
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
        var pixels = IntArray(w * h)
        working.getPixels(pixels, 0, w, 0, 0, w, h)

        // Optional directional shutter-drag motion blur applied BEFORE optical grain/halation/dust
        if (recipe.motionBlur > 0.01f) {
            pixels = applyDirectionalMotionBlur(
                src = pixels,
                w = w,
                h = h,
                amount = recipe.motionBlur,
                angleDeg = recipe.motionAngleDeg,
                taps = if (isPreview) 9 else 13
            )
            working.setPixels(pixels, 0, w, 0, 0, w, h)
        }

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

        // Precompute optional advanced color structures once per frame
        val useHsl = !recipe.hsl.isNeutral && !mono
        val hslHue = FloatArray(8)
        val hslSat = FloatArray(8)
        val hslLum = FloatArray(8)
        if (useHsl) {
            HslChannel.entries.forEachIndexed { i, ch ->
                val a = recipe.hsl[ch]
                hslHue[i] = a.hue * 32f
                hslSat[i] = a.sat
                hslLum[i] = a.lum
            }
        }

        val useGrading = recipe.hasColorGrading
        val shVec = wheelToRgbOffset(recipe.shadowsGrade)
        val midVec = wheelToRgbOffset(recipe.midtonesGrade)
        val hiVec = wheelToRgbOffset(recipe.highlightsGrade)
        val shLumOff = recipe.shadowsGrade.lum * 0.16f
        val midLumOff = recipe.midtonesGrade.lum * 0.16f
        val hiLumOff = recipe.highlightsGrade.lum * 0.16f
        val gradePivot = (0.5f - recipe.gradingBalance * 0.22f).coerceIn(0.24f, 0.76f)

        val useCurves = !recipe.curves.isNeutral
        val rgbLut = if (useCurves && !ToneCurves.isIdentityCurve(recipe.curves.rgb)) buildCurveLut(recipe.curves.rgb) else null
        val rLut = if (useCurves && !ToneCurves.isIdentityCurve(recipe.curves.red)) buildCurveLut(recipe.curves.red) else null
        val gLut = if (useCurves && !ToneCurves.isIdentityCurve(recipe.curves.green)) buildCurveLut(recipe.curves.green) else null
        val bLut = if (useCurves && !ToneCurves.isIdentityCurve(recipe.curves.blue)) buildCurveLut(recipe.curves.blue) else null

        val useCalib = !recipe.calibration.isNeutral
        val calibMat = if (useCalib) buildCalibrationMatrix(recipe.calibration) else null
        val calibShTint = recipe.calibration.shadowsTint * 0.12f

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
        val hslOut = if (useHsl) FloatArray(3) else FloatArray(0)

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

                // Camera Calibration (primary hue/sat matrix + shadows green/magenta tint)
                if (calibMat != null) {
                    val cr = calibMat[0] * r + calibMat[1] * g + calibMat[2] * b
                    val cg = calibMat[3] * r + calibMat[4] * g + calibMat[5] * b
                    val cb = calibMat[6] * r + calibMat[7] * g + calibMat[8] * b
                    r = cr
                    g = cg
                    b = cb
                }

                // Tonal masks (highlights / shadows / whites / blacks)
                val luma = (0.299f * r + 0.587f * g + 0.114f * b).coerceIn(0f, 1.5f)
                val shMask = (1f - luma).coerceIn(0f, 1f).let { it * it }
                val hiMask = luma.coerceIn(0f, 1f).let { it * it }
                val toneDelta = shadowShift * shMask + highlightShift * hiMask +
                    blackShift * (shMask * shMask) + whiteShift * (hiMask * hiMask)
                r += toneDelta
                g += toneDelta
                b += toneDelta

                if (calibShTint != 0f) {
                    r += calibShTint * shMask * 0.55f
                    g -= calibShTint * shMask * 0.70f
                    b += calibShTint * shMask * 0.35f
                }

                // Legacy split toning (cool teal shadows ↔ warm amber highlights)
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

                // 3-Way Color Grading Wheels (Shadows / Midtones / Highlights + Balance)
                if (useGrading) {
                    val lClamped = luma.coerceIn(0f, 1f)
                    val wShRaw = (1f - lClamped / gradePivot).coerceIn(0f, 1f)
                    val wSh = wShRaw * sqrt(wShRaw)
                    val wHiRaw = ((lClamped - gradePivot) / (1f - gradePivot)).coerceIn(0f, 1f)
                    val wHi = wHiRaw * sqrt(wHiRaw)
                    val mDist = (1f - abs(lClamped - gradePivot) / 0.48f).coerceIn(0f, 1f)
                    val wMid = mDist * mDist * (3f - 2f * mDist)
                    r += wSh * shVec[0] + wMid * midVec[0] + wHi * hiVec[0]
                    g += wSh * shVec[1] + wMid * midVec[1] + wHi * hiVec[1]
                    b += wSh * shVec[2] + wMid * midVec[2] + wHi * hiVec[2]
                    val lOff = wSh * shLumOff + wMid * midLumOff + wHi * hiLumOff
                    r += lOff
                    g += lOff
                    b += lOff
                }

                // Contrast around mid-grey pivot
                r = (r - 0.5f) * contrastFactor + 0.5f
                g = (g - 0.5f) * contrastFactor + 0.5f
                b = (b - 0.5f) * contrastFactor + 0.5f

                // 8-Channel HSL Mixer
                if (useHsl) {
                    applyHslMixerPixel(
                        r.coerceIn(0f, 1f),
                        g.coerceIn(0f, 1f),
                        b.coerceIn(0f, 1f),
                        hslHue,
                        hslSat,
                        hslLum,
                        hslOut
                    )
                    r = hslOut[0]
                    g = hslOut[1]
                    b = hslOut[2]
                }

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

                // Tone Curves (RGB master then individual R/G/B LUTs)
                if (useCurves) {
                    r = r.coerceIn(0f, 1f)
                    g = g.coerceIn(0f, 1f)
                    b = b.coerceIn(0f, 1f)
                    if (rgbLut != null) {
                        r = sampleLut(rgbLut, r)
                        g = sampleLut(rgbLut, g)
                        b = sampleLut(rgbLut, b)
                    }
                    if (rLut != null) r = sampleLut(rLut, r)
                    if (gLut != null) g = sampleLut(gLut, g)
                    if (bLut != null) b = sampleLut(bLut, b)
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

        // Optional film gate light leak overlay (position shifts subtly with recipe.seed)
        if (recipe.lightLeak > 0.01f) {
            val leakRng = Random(recipe.seed.toLong() + 131L)
            val fromRight = leakRng.nextBoolean()
            val x0 = if (fromRight) w.toFloat() else 0f
            val x1 = if (fromRight) w * (0.35f + leakRng.nextFloat() * 0.25f) else w * (0.45f + leakRng.nextFloat() * 0.25f)
            val y0 = leakRng.nextFloat() * h * 0.25f
            val y1 = h * (0.3f + leakRng.nextFloat() * 0.3f)
            val leakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
                shader = LinearGradient(
                    x0, y0, x1, y1,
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

        // Optional authentic analog film scratches (vertical/micro-angled emulsion lines)
        if (recipe.scratches > 0.01f) {
            val scrRng = Random(recipe.seed.toLong() + 4242L)
            val lineCount = (recipe.scratches * 14).toInt().coerceAtLeast(1)
            val brightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
            }
            val darkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
            }
            val baseStroke = (w / 1100f).coerceAtLeast(0.75f)
            repeat(lineCount) { i ->
                val isBright = i % 3 != 0
                val xStart = scrRng.nextFloat() * w
                val yStart = scrRng.nextFloat() * h * 0.35f
                val segLen = h * (0.28f + scrRng.nextFloat() * 0.72f)
                val drift = (scrRng.nextFloat() - 0.5f) * w * 0.018f
                val path = Path().apply {
                    moveTo(xStart, yStart)
                    var cy = yStart
                    var cx = xStart
                    val steps = 5
                    val dy = segLen / steps
                    for (s in 1..steps) {
                        cx += drift / steps + (scrRng.nextFloat() - 0.5f) * baseStroke * 1.4f
                        cy += dy
                        lineTo(cx, cy.coerceAtMost(h.toFloat()))
                    }
                }
                val paint = if (isBright) {
                    brightPaint.apply {
                        color = Color.argb((recipe.scratches * (45 + scrRng.nextInt(95))).toInt().coerceIn(0, 190), 248, 244, 234)
                        strokeWidth = baseStroke * (0.6f + scrRng.nextFloat() * 0.85f)
                    }
                } else {
                    darkPaint.apply {
                        color = Color.argb((recipe.scratches * (35 + scrRng.nextInt(65))).toInt().coerceIn(0, 140), 20, 18, 16)
                        strokeWidth = baseStroke * (0.7f + scrRng.nextFloat() * 0.8f)
                    }
                }
                canvas.drawPath(path, paint)
            }
        }

        // Subtle deterministic film dust specks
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

    /**
     * Pure Fritsch-Carlson monotonic cubic Hermite spline -> 256-entry LUT.
     * Prevents overshoot/ringing on aggressive S-curves and guarantees identity when points lie on y=x.
     */
    fun buildCurveLut(rawPoints: List<CurvePoint>): FloatArray {
        val lut = FloatArray(256)
        if (rawPoints.size < 2) {
            for (i in 0..255) lut[i] = i / 255f
            return lut
        }
        val pts = rawPoints
            .map { CurvePoint(it.x.coerceIn(0f, 1f), it.y.coerceIn(0f, 1f)) }
            .sortedBy { it.x }
            .toMutableList()

        // Ensure endpoints exist cleanly for interpolation across full [0, 1]
        if (pts.first().x > 0.001f) pts.add(0, CurvePoint(0f, pts.first().y))
        if (pts.last().x < 0.999f) pts.add(CurvePoint(1f, pts.last().y))

        // Remove duplicate x entries
        val clean = mutableListOf(pts[0])
        for (i in 1 until pts.size) {
            if (pts[i].x - clean.last().x > 0.002f) clean.add(pts[i])
            else clean[clean.lastIndex] = pts[i]
        }
        val n = clean.size
        if (n < 2) {
            for (i in 0..255) lut[i] = clean[0].y
            return lut
        }

        val dx = FloatArray(n - 1)
        val dy = FloatArray(n - 1)
        val slopes = FloatArray(n - 1)
        for (i in 0 until n - 1) {
            dx[i] = (clean[i + 1].x - clean[i].x).coerceAtLeast(1e-4f)
            dy[i] = clean[i + 1].y - clean[i].y
            slopes[i] = dy[i] / dx[i]
        }

        val tangents = FloatArray(n)
        tangents[0] = slopes[0]
        tangents[n - 1] = slopes[n - 2]
        for (i in 1 until n - 1) {
            tangents[i] = if (slopes[i - 1] * slopes[i] <= 0f) {
                0f
            } else {
                (slopes[i - 1] + slopes[i]) * 0.5f
            }
        }

        // Fritsch-Carlson monotonicity limiter
        for (i in 0 until n - 1) {
            val s = slopes[i]
            if (abs(s) < 1e-6f) {
                tangents[i] = 0f
                tangents[i + 1] = 0f
            } else {
                val a = tangents[i] / s
                val b = tangents[i + 1] / s
                val mag = a * a + b * b
                if (mag > 9f) {
                    val tau = 3f / sqrt(mag)
                    tangents[i] = tau * a * s
                    tangents[i + 1] = tau * b * s
                }
            }
        }

        var seg = 0
        for (i in 0..255) {
            val x = i / 255f
            while (seg < n - 2 && x > clean[seg + 1].x) seg++
            val h = dx[seg]
            val t = ((x - clean[seg].x) / h).coerceIn(0f, 1f)
            val t2 = t * t
            val t3 = t2 * t
            val h00 = 2f * t3 - 3f * t2 + 1f
            val h10 = t3 - 2f * t2 + t
            val h01 = -2f * t3 + 3f * t2
            val h11 = t3 - t2
            val y = h00 * clean[seg].y + h10 * h * tangents[seg] + h01 * clean[seg + 1].y + h11 * h * tangents[seg + 1]
            lut[i] = y.coerceIn(0f, 1f)
        }
        return lut
    }

    private fun sampleLut(lut: FloatArray, v: Float): Float {
        val pos = v.coerceIn(0f, 1f) * 255f
        val i0 = pos.toInt().coerceIn(0, 254)
        val frac = pos - i0
        return lut[i0] + (lut[i0 + 1] - lut[i0]) * frac
    }

    /** Zero-mean RGB tint vector for a 3-way color grading wheel. */
    fun wheelToRgbOffset(wheel: ColorWheelGrade): FloatArray {
        val sat = wheel.sat.coerceIn(0f, 1f)
        if (sat < 0.005f) return floatArrayOf(0f, 0f, 0f)
        val h = ((wheel.hueDeg % 360f) + 360f) % 360f
        val c = 1f
        val x = 1f - abs((h / 60f) % 2f - 1f)
        var r = 0f
        var g = 0f
        var b = 0f
        when {
            h < 60f -> { r = c; g = x }
            h < 120f -> { r = x; g = c }
            h < 180f -> { g = c; b = x }
            h < 240f -> { g = x; b = c }
            h < 300f -> { r = x; b = c }
            else -> { r = c; b = x }
        }
        val avg = (r + g + b) / 3f
        val scale = sat * 0.28f
        return floatArrayOf((r - avg) * scale, (g - avg) * scale, (b - avg) * scale)
    }

    /** Row-normalized 3x3 Camera Calibration primary hue/saturation matrix. */
    fun buildCalibrationMatrix(cal: CameraCalibration): FloatArray {
        val rs = cal.redHue * 0.18f
        val gs = cal.greenHue * 0.18f
        val bs = cal.blueHue * 0.18f

        var m00 = 1f + cal.redSat * 0.26f
        var m01 = max(0f, -gs) * 0.7f + max(0f, rs) * 0.35f
        var m02 = max(0f, bs) * 0.65f - cal.redSat * 0.13f

        var m10 = max(0f, rs) * 0.75f - cal.greenSat * 0.13f
        var m11 = 1f + cal.greenSat * 0.26f
        var m12 = max(0f, -bs) * 0.7f - cal.greenSat * 0.13f

        var m20 = max(0f, -rs) * 0.65f - cal.blueSat * 0.13f
        var m21 = max(0f, gs) * 0.75f - cal.blueSat * 0.13f
        var m22 = 1f + cal.blueSat * 0.26f

        // Normalize each row so neutral gray (v,v,v) stays exact gray (v,v,v)
        val rSum = (m00 + m01 + m02).coerceAtLeast(0.1f)
        val gSum = (m10 + m11 + m12).coerceAtLeast(0.1f)
        val bSum = (m20 + m21 + m22).coerceAtLeast(0.1f)
        m00 /= rSum; m01 /= rSum; m02 /= rSum
        m10 /= gSum; m11 /= gSum; m12 /= gSum
        m20 /= bSum; m21 /= bSum; m22 /= bSum
        return floatArrayOf(m00, m01, m02, m10, m11, m12, m20, m21, m22)
    }

    private val HSL_CENTERS = floatArrayOf(0f, 30f, 60f, 120f, 180f, 220f, 275f, 325f)
    private val HSL_HALF_WIDTHS = floatArrayOf(34f, 30f, 44f, 56f, 46f, 48f, 48f, 42f)

    /** Pure per-pixel 8-band HSL mixer with raised-cosine angular blending. */
    fun applyHslMixerPixel(
        rIn: Float,
        gIn: Float,
        bIn: Float,
        dHueDeg: FloatArray,
        dSat: FloatArray,
        dLum: FloatArray,
        outRgb: FloatArray
    ) {
        val maxC = max(rIn, max(gIn, bIn))
        val minC = min(rIn, min(gIn, bIn))
        val delta = maxC - minC
        var l = (maxC + minC) * 0.5f
        if (delta < 0.002f) {
            outRgb[0] = rIn; outRgb[1] = gIn; outRgb[2] = bIn
            return
        }
        var s = if (l < 0.5f) delta / (maxC + minC).coerceAtLeast(1e-5f) else delta / (2f - maxC - minC).coerceAtLeast(1e-5f)
        var h = when (maxC) {
            rIn -> 60f * (((gIn - bIn) / delta) % 6f)
            gIn -> 60f * ((bIn - rIn) / delta + 2f)
            else -> 60f * ((rIn - gIn) / delta + 4f)
        }
        if (h < 0f) h += 360f

        var dh = 0f
        var ds = 0f
        var dl = 0f
        for (i in 0..7) {
            if (dHueDeg[i] == 0f && dSat[i] == 0f && dLum[i] == 0f) continue
            var dist = abs(h - HSL_CENTERS[i])
            if (dist > 180f) dist = 360f - dist
            val hw = HSL_HALF_WIDTHS[i]
            if (dist < hw) {
                val u = 1f - dist / hw
                val w = u * u * (3f - 2f * u) // smoothstep falloff
                dh += dHueDeg[i] * w
                ds += dSat[i] * w
                dl += dLum[i] * w
            }
        }
        if (dh == 0f && ds == 0f && dl == 0f) {
            outRgb[0] = rIn; outRgb[1] = gIn; outRgb[2] = bIn
            return
        }
        val satFade = (s * 3.5f).coerceIn(0f, 1f)
        h = ((h + dh) % 360f + 360f) % 360f
        s = (s * (1f + ds * 0.90f)).coerceIn(0f, 1f)
        l = (l + dl * 0.28f * satFade * (1f - abs(l - 0.5f) * 1.6f).coerceIn(0.15f, 1f)).coerceIn(0f, 1f)

        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = l - c * 0.5f
        val r: Float
        val g: Float
        val b: Float
        when {
            h < 60f -> { r = c; g = x; b = 0f }
            h < 120f -> { r = x; g = c; b = 0f }
            h < 180f -> { r = 0f; g = c; b = x }
            h < 240f -> { r = 0f; g = x; b = c }
            h < 300f -> { r = x; g = 0f; b = c }
            else -> { r = c; g = 0f; b = x }
        }
        outRgb[0] = (r + m).coerceIn(0f, 1f)
        outRgb[1] = (g + m).coerceIn(0f, 1f)
        outRgb[2] = (b + m).coerceIn(0f, 1f)
    }

    private fun applyDirectionalMotionBlur(
        src: IntArray,
        w: Int,
        h: Int,
        amount: Float,
        angleDeg: Float,
        taps: Int
    ): IntArray {
        val radius = amount.coerceIn(0f, 1f) * max(w, h) * 0.022f
        if (radius < 0.7f) return src
        val rad = Math.toRadians(angleDeg.toDouble())
        val dxUnit = cos(rad).toFloat()
        val dyUnit = sin(rad).toFloat()
        val half = taps / 2
        val out = IntArray(w * h)
        val wMax = w - 1
        val hMax = h - 1
        val invTaps = 1f / taps

        for (y in 0 until h) {
            val rowOff = y * w
            for (x in 0 until w) {
                var sumR = 0f
                var sumG = 0f
                var sumB = 0f
                for (k in -half..half) {
                    val step = (k.toFloat() / half.coerceAtLeast(1)) * radius
                    val sx = (x + dxUnit * step).toInt().coerceIn(0, wMax)
                    val sy = (y + dyUnit * step).toInt().coerceIn(0, hMax)
                    val p = src[sy * w + sx]
                    sumR += (p ushr 16) and 0xFF
                    sumG += (p ushr 8) and 0xFF
                    sumB += p and 0xFF
                }
                val ir = (sumR * invTaps).toInt().coerceIn(0, 255)
                val ig = (sumG * invTaps).toInt().coerceIn(0, 255)
                val ib = (sumB * invTaps).toInt().coerceIn(0, 255)
                out[rowOff + x] = (0xFF shl 24) or (ir shl 16) or (ig shl 8) or ib
            }
        }
        return out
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
