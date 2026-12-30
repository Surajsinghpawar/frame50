package com.framedmoto.camera.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.framedmoto.camera.data.AiGradeStyle
import com.framedmoto.camera.data.EditRecipe
import com.framedmoto.camera.data.SceneAnalysis
import com.framedmoto.camera.data.SceneTag
import com.framedmoto.camera.data.ShotExifSpecs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 100% Offline Professional AI Color Grading Engine (zero uploads, non-destructive EditRecipe).
 *
 * Combines:
 * 1) Reused ML Kit Scene + Face analysis (via SceneEnhanceEngine / OfflineFrameAi singletons)
 * 2) Skin-tone-protected gray-world Auto White Balance (neutralizes indoor casts without cooling skin)
 * 3) Three curated pro styles per photo:
 *    - CLEAN_PRO: balanced highlights/shadows, crisp S-curve, natural skin tones
 *    - CINEMATIC: cool teal shadows + warm amber highlights split-tone, soft lifted fade & subtle glow
 *    - FILM_EDITORIAL: dynamically matched analog film stock (P400 / N1600 / G200 / RELIC / MONO)
 * 4) Subject-Masked Local Grading ("AI Pop") reusing PortraitBlurEngine's cached Selfie Segmenter
 */
object AiProGradeEngine {

    data class AiGradeSuggestion(
        val style: AiGradeStyle,
        val headline: String,
        val matchedLookLabel: String,
        val recipe: EditRecipe
    )

    data class AutoWbAdjustment(
        val temperature: Float,
        val tint: Float
    )

    /**
     * Pure deterministic skin-tone-protected gray-world white balance correction.
     * Skips sunset/food scenes to preserve intentional warmth, and dampens correction
     * when faces are present so portraits keep flattering healthy skin tones.
     */
    fun computeAutoWb(
        stats: SceneEnhanceEngine.RawStats,
        tags: List<SceneTag>,
        hasFaces: Boolean
    ): AutoWbAdjustment {
        val preserveWarmth = tags.contains(SceneTag.SUNSET) || tags.contains(SceneTag.FOOD)
        if (preserveWarmth) {
            return AutoWbAdjustment(temperature = 0f, tint = 0f)
        }
        val rawWarmth = stats.warmth
        val deadzone = if (hasFaces) 0.08f else 0.05f
        if (abs(rawWarmth) <= deadzone) {
            return AutoWbAdjustment(temperature = 0f, tint = 0f)
        }
        // Soften correction when faces exist so skin stays natural and warm
        val faceDamp = if (hasFaces) 0.52f else 0.72f
        val temp = (-rawWarmth * faceDamp).coerceIn(-0.18f, 0.16f)
        // Mild magenta/green compensation when artificial indoor lights skew warm/yellow
        val tint = if (tags.contains(SceneTag.INDOOR_LOW_LIGHT) && rawWarmth > 0.12f) 0.04f else 0f
        return AutoWbAdjustment(temperature = temp, tint = tint)
    }

    /**
     * Pure deterministic 3-style pro color-grade generator (unit-testable on JVM).
     * Produces non-destructive EditRecipes preserving frameStyle, date stamp, aspect crop & seed.
     */
    fun generateGrades(
        analysis: SceneAnalysis,
        stats: SceneEnhanceEngine.RawStats,
        baseRecipe: EditRecipe,
        strength: Float = 0.80f
    ): List<AiGradeSuggestion> {
        val s = (strength.coerceIn(0f, 1f) * if (analysis.isLowConfidence) 0.70f else 1.0f)
        val tags = if (analysis.tags.isEmpty()) listOf(SceneTag.OTHER) else analysis.tags
        val primary = tags.first()
        val hasFaces = analysis.faceCount > 0 || tags.contains(SceneTag.PORTRAIT) || tags.contains(SceneTag.GROUP)
        val isDoc = tags.contains(SceneTag.DOCUMENT)
        val isNight = tags.contains(SceneTag.NIGHT)
        val isSunset = tags.contains(SceneTag.SUNSET)
        val isLowLight = tags.contains(SceneTag.INDOOR_LOW_LIGHT)
        val isFood = tags.contains(SceneTag.FOOD)
        val isLandscape = tags.contains(SceneTag.LANDSCAPE)
        val isBacklit = tags.contains(SceneTag.BACKLIT)

        val wb = computeAutoWb(stats, tags, hasFaces)
        val adapt = SceneEnhanceEngine.computeAdaptiveParams(analysis, tags, strength = 1.0f)

        // Adaptive subject-masked local pop (never on documents or wide flat landscapes)
        val basePop = when {
            isDoc -> 0f
            hasFaces -> 0.42f
            tags.contains(SceneTag.PETS_KIDS) -> 0.38f
            isFood || tags.contains(SceneTag.CLOSE_UP) -> 0.34f
            isNight || isLandscape -> 0.18f
            else -> 0.24f
        }

        // 1) CLEAN PRO — neutral editorial polish, highlight recovery, natural skin
        val cleanExp = adapt.exposure.coerceIn(-0.28f, 0.30f)
        val cleanContrast = (adapt.contrast * 0.75f + if (stats.dynamicRange < 0.45f) 0.14f else 0.04f).coerceIn(-0.08f, 0.30f)
        val cleanHi = (adapt.highlights - if (stats.p95 > 0.88f) 0.16f else 0f).coerceIn(-0.42f, 0.12f)
        val cleanSh = (adapt.shadows + if (isBacklit || stats.p05 < 0.08f) 0.16f else 0f).coerceIn(-0.08f, 0.46f)
        val cleanRecipe = baseRecipe.copy(
            lookId = "ai_clean",
            lookStrength = 1f,
            exposure = cleanExp * s,
            contrast = cleanContrast * s,
            highlights = cleanHi * s,
            shadows = cleanSh * s,
            whites = (if (stats.p95 < 0.78f && !isNight) 0.12f else 0f) * s,
            blacks = (if (stats.p05 > 0.12f && !isDoc) -0.10f else 0f) * s,
            fade = 0f,
            temperature = (wb.temperature + if (hasFaces && !isSunset) 0.03f else if (isFood) 0.08f else 0f) * s,
            tint = (wb.tint + if (hasFaces) 0.02f else 0f) * s,
            saturation = (adapt.saturation * 0.55f).coerceIn(-0.18f, 0.14f) * s,
            vibrance = (adapt.vibrance * 0.85f + if (isDoc) -0.12f else 0.05f).coerceIn(-0.18f, 0.28f) * s,
            shadowTint = 0f,
            highlightTint = (if (hasFaces) 0.04f else if (isSunset) 0.10f else 0f) * s,
            isMonochrome = false,
            hsl = com.framedmoto.camera.data.HslMixer(),
            shadowsGrade = com.framedmoto.camera.data.ColorWheelGrade(),
            midtonesGrade = com.framedmoto.camera.data.ColorWheelGrade(),
            highlightsGrade = com.framedmoto.camera.data.ColorWheelGrade(),
            gradingBalance = 0f,
            curves = com.framedmoto.camera.data.ToneCurves(),
            calibration = com.framedmoto.camera.data.CameraCalibration(),
            grain = 0f,
            halation = 0f,
            glow = 0f,
            lightLeak = 0f,
            scratches = 0f,
            vignette = (if (hasFaces || isFood) 0.12f else if (isDoc) 0f else 0.06f) * s,
            dust = 0f,
            motionBlur = 0f,
            subjectPop = (basePop * s).coerceIn(0f, 0.75f)
        )

        // 2) CINEMATIC — cool teal shadows / warm amber highlights, soft lifted fade, subtle halation/glow
        val cineTemp = when {
            isSunset -> 0.12f
            isNight || isLowLight -> -0.10f
            hasFaces -> wb.temperature * 0.7f + 0.04f
            else -> wb.temperature * 0.6f - 0.03f
        }
        val cineRecipe = baseRecipe.copy(
            lookId = "ai_cine",
            lookStrength = 1f,
            exposure = (cleanExp - if (isNight) 0.02f else 0.04f).coerceIn(-0.28f, 0.24f) * s,
            contrast = (cleanContrast + 0.14f).coerceIn(0.06f, 0.38f) * s,
            highlights = (cleanHi - 0.10f).coerceIn(-0.46f, 0.0f) * s,
            shadows = (cleanSh + 0.06f).coerceIn(0.0f, 0.44f) * s,
            whites = -0.06f * s,
            blacks = -0.10f * s,
            fade = (if (isDoc) 0f else 0.12f) * s,
            temperature = cineTemp * s,
            tint = (wb.tint + 0.03f) * s,
            saturation = (if (isDoc) -0.22f else -0.10f) * s,
            vibrance = (if (isDoc) 0f else 0.16f) * s,
            shadowTint = (if (isDoc) 0f else -0.20f) * s,
            highlightTint = (if (isDoc) 0f else if (isSunset) 0.22f else 0.16f) * s,
            isMonochrome = false,
            hsl = com.framedmoto.camera.data.HslMixer(),
            shadowsGrade = com.framedmoto.camera.data.ColorWheelGrade(),
            midtonesGrade = com.framedmoto.camera.data.ColorWheelGrade(),
            highlightsGrade = com.framedmoto.camera.data.ColorWheelGrade(),
            gradingBalance = 0f,
            curves = com.framedmoto.camera.data.ToneCurves(),
            calibration = com.framedmoto.camera.data.CameraCalibration(),
            grain = (if (isDoc) 0f else 0.14f) * s,
            halation = (if (isNight || isSunset || isBacklit) 0.26f else 0.08f) * s,
            glow = (if (isDoc) 0f else if (isNight || isSunset) 0.18f else 0.10f) * s,
            lightLeak = 0f,
            scratches = 0f,
            vignette = (if (isDoc) 0f else 0.24f) * s,
            dust = 0f,
            motionBlur = 0f,
            subjectPop = ((basePop + 0.08f) * s).coerceIn(0f, 0.85f).takeIf { !isDoc } ?: 0f
        )

        // 3) EDITORIAL FILM — pick the best analog film stock for the real scene
        val matchedStockId = when {
            isDoc -> "mono"
            isNight || isLowLight -> "n1600"
            isSunset || isFood -> "gold200"
            hasFaces -> "p400"
            isLandscape -> if (stats.saturation < 0.24f) "mono" else "relic"
            else -> if (stats.dynamicRange > 0.72f && stats.saturation < 0.22f) "mono" else "p400"
        }
        val stock = FilmPresets.byId(matchedStockId)
        val sr = stock.recipe
        val filmRecipe = baseRecipe.copy(
            lookId = stock.id,
            lookStrength = 1f,
            exposure = (sr.exposure * 0.65f + cleanExp * 0.55f).coerceIn(-0.30f, 0.32f) * s,
            contrast = (sr.contrast * 0.75f + cleanContrast * 0.35f).coerceIn(-0.15f, 0.44f) * s,
            highlights = (sr.highlights * 0.75f + cleanHi * 0.35f).coerceIn(-0.46f, 0.16f) * s,
            shadows = (sr.shadows * 0.70f + cleanSh * 0.40f).coerceIn(-0.12f, 0.48f) * s,
            whites = sr.whites * s,
            blacks = sr.blacks * s,
            fade = (sr.fade * 0.85f) * s,
            temperature = (sr.temperature * 0.72f + wb.temperature * 0.50f).coerceIn(-0.30f, 0.32f) * s,
            tint = (sr.tint * 0.75f + wb.tint * 0.50f).coerceIn(-0.18f, 0.18f) * s,
            saturation = sr.saturation * s,
            vibrance = sr.vibrance * s,
            shadowTint = sr.shadowTint * s,
            highlightTint = sr.highlightTint * s,
            isMonochrome = sr.isMonochrome && s >= 0.35f,
            hsl = com.framedmoto.camera.data.HslMixer(),
            shadowsGrade = com.framedmoto.camera.data.ColorWheelGrade(),
            midtonesGrade = com.framedmoto.camera.data.ColorWheelGrade(),
            highlightsGrade = com.framedmoto.camera.data.ColorWheelGrade(),
            gradingBalance = 0f,
            curves = com.framedmoto.camera.data.ToneCurves(),
            calibration = com.framedmoto.camera.data.CameraCalibration(),
            grain = (sr.grain * 0.75f) * s,
            halation = (sr.halation * 0.75f) * s,
            glow = (sr.glow * 0.75f) * s,
            lightLeak = (sr.lightLeak * 0.45f) * s,
            scratches = (sr.scratches * 0.45f) * s,
            vignette = (sr.vignette * 0.85f) * s,
            dust = (sr.dust * 0.35f) * s,
            motionBlur = 0f,
            subjectPop = (basePop * 0.8f * s).coerceIn(0f, 0.70f)
        )

        return listOf(
            AiGradeSuggestion(
                style = AiGradeStyle.CLEAN_PRO,
                headline = "Clean ${primary.label}",
                matchedLookLabel = if (hasFaces) "Skin WB" else "Natural",
                recipe = cleanRecipe
            ),
            AiGradeSuggestion(
                style = AiGradeStyle.CINEMATIC,
                headline = "Cinema ${primary.shortLabel}",
                matchedLookLabel = "Teal/Gold",
                recipe = cineRecipe
            ),
            AiGradeSuggestion(
                style = AiGradeStyle.FILM_EDITORIAL,
                headline = "Film ${stock.name}",
                matchedLookLabel = stock.name,
                recipe = filmRecipe
            )
        )
    }

    /**
     * Applies subject-masked local pop ("AI Pop") using PortraitBlurEngine's cached Selfie Segmenter:
     * subtly lifts exposure & vibrance on the subject while gently darkening & calming the background.
     * Can reuse a precomputed SubjectMask during interactive Film Lab slider scrubs!
     */
    internal suspend fun applySubjectPop(
        source: Bitmap,
        popStrength: Float,
        cachedMask: PortraitBlurEngine.SubjectMask? = null
    ): Bitmap = withContext(Dispatchers.Default) {
        val p = popStrength.coerceIn(0f, 1f)
        if (p < 0.02f) return@withContext source
        val mask = cachedMask ?: PortraitBlurEngine.computeSubjectMask(source) ?: return@withContext source

        val w = source.width
        val h = source.height
        val mw = mask.width
        val mh = mask.height
        val alpha = mask.alpha

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val px = IntArray(w * h)
        source.getPixels(px, 0, w, 0, 0, w, h)

        val fgGain = 1f + p * 0.14f
        val bgGain = 1f - p * 0.22f
        val fgSatBoost = 1f + p * 0.12f
        val bgSatDrop = 1f - p * 0.26f
        val scaleX = (mw - 1).coerceAtLeast(1).toFloat() / (w - 1).coerceAtLeast(1)
        val scaleY = (mh - 1).coerceAtLeast(1).toFloat() / (h - 1).coerceAtLeast(1)
        val inv255 = 1f / 255f

        for (y in 0 until h) {
            val myF = y * scaleY
            val y0 = myF.toInt().coerceIn(0, mh - 1)
            val y1 = min(y0 + 1, mh - 1)
            val fy = myF - y0
            val mRow0 = y0 * mw
            val mRow1 = y1 * mw
            val rowOff = y * w
            for (x in 0 until w) {
                val mxF = x * scaleX
                val x0 = mxF.toInt().coerceIn(0, mw - 1)
                val x1 = min(x0 + 1, mw - 1)
                val fx = mxF - x0

                val a00 = alpha[mRow0 + x0]
                val a10 = alpha[mRow0 + x1]
                val a01 = alpha[mRow1 + x0]
                val a11 = alpha[mRow1 + x1]
                val top = a00 + (a10 - a00) * fx
                val bot = a01 + (a11 - a01) * fx
                val m = (top + (bot - top) * fy).coerceIn(0f, 1f)

                val gain = bgGain + (fgGain - bgGain) * m
                val sat = bgSatDrop + (fgSatBoost - bgSatDrop) * m

                val idx = rowOff + x
                val c = px[idx]
                var r = ((c ushr 16) and 0xFF) * inv255 * gain
                var g = ((c ushr 8) and 0xFF) * inv255 * gain
                var b = (c and 0xFF) * inv255 * gain

                val luma = 0.299f * r + 0.587f * g + 0.114f * b
                r = luma + (r - luma) * sat
                g = luma + (g - luma) * sat
                b = luma + (b - luma) * sat

                val ir = (r.coerceIn(0f, 1f) * 255f).toInt()
                val ig = (g.coerceIn(0f, 1f) * 255f).toInt()
                val ib = (b.coerceIn(0f, 1f) * 255f).toInt()
                px[idx] = (0xFF shl 24) or (ir shl 16) or (ig shl 8) or ib
            }
        }
        out.setPixels(px, 0, w, 0, 0, w, h)
        out
    }

    /**
     * Optional non-destructive auto-grade run right after shutter capture (100% offline).
     * Decodes a tiny preview thumbnail so capture remains fast; original.jpg stays untouched.
     */
    suspend fun autoGradeForCapture(
        jpegBytes: ByteArray,
        specs: ShotExifSpecs,
        baseRecipe: EditRecipe,
        preferredStyle: AiGradeStyle
    ): EditRecipe = withContext(Dispatchers.Default) {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, opts)
        val maxDim = max(opts.outWidth, opts.outHeight).coerceAtLeast(1)
        var sample = 1
        while (maxDim / sample > 480) sample *= 2
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val thumb = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, decodeOpts)
            ?: return@withContext baseRecipe
        try {
            val stats = SceneEnhanceEngine.computeImageStats(thumb)
            val analysis = SceneEnhanceEngine.analyze(thumb, specs)
            val grades = generateGrades(analysis, stats, baseRecipe, strength = 0.78f)
            grades.firstOrNull { it.style == preferredStyle }?.recipe ?: baseRecipe
        } finally {
            if (!thumb.isRecycled) thumb.recycle()
        }
    }
}
