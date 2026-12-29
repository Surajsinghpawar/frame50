package com.framedmoto.camera.editor

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import com.framedmoto.camera.data.SceneAnalysis
import com.framedmoto.camera.data.SceneEnhancementParams
import com.framedmoto.camera.data.SceneTag
import com.framedmoto.camera.data.ShotExifSpecs
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * On-device Auto Scene Detection & Adaptive Enhancement Engine.
 *
 * Uses bundled ML Kit Image Labeling (17.0.9, 400+ offline classes) + ML Kit Face Detection (16.1.7)
 * + real image signal statistics (brightness, high-frequency noise proxy, warmth cast, saturation,
 * dynamic range, backlight ratio, document edge density) to detect multi-tag scenes (e.g. Portrait + Night)
 * and compute adaptive, natural enhancement parameters scaled to the photo instead of fixed values.
 */
object SceneEnhanceEngine {

    private const val TAG = "Frame50Scene"

    data class RawStats(
        val brightness: Float,
        val p05: Float,
        val p95: Float,
        val dynamicRange: Float,
        val noiseEstimate: Float,
        val warmth: Float,
        val saturation: Float,
        val topLuma: Float,
        val centerLuma: Float,
        val bottomLuma: Float,
        val topWarmth: Float,
        val edgeDensity: Float,
        val brightRatio: Float
    )

    suspend fun analyze(
        bitmap: Bitmap,
        specs: ShotExifSpecs? = null
    ): SceneAnalysis = withContext(Dispatchers.Default) {
        val stats = computeImageStats(bitmap)
        val mlLabels = runCatching { detectMlLabels(bitmap) }.getOrDefault(emptyList())
        val faceInfo = runCatching { detectFaces(bitmap) }.getOrDefault(Pair(0, 0f))
        val faceCount = faceInfo.first
        val maxFaceRatio = faceInfo.second

        classifyFromSignals(
            stats = stats,
            mlLabels = mlLabels,
            faceCount = faceCount,
            maxFaceRatio = maxFaceRatio,
            specs = specs
        )
    }

    /**
     * Pure deterministic multi-tag scene classifier exposed so it can be unit-tested
     * across synthetic/real feature vectors for every supported scene category.
     */
    fun classifyFromSignals(
        stats: RawStats,
        mlLabels: List<Pair<String, Float>>,
        faceCount: Int,
        maxFaceRatio: Float,
        specs: ShotExifSpecs? = null
    ): SceneAnalysis {
        val scores = mutableMapOf<SceneTag, Float>()
        fun boost(tag: SceneTag, amount: Float) {
            scores[tag] = (scores[tag] ?: 0f) + amount
        }

        val lowerLabels = mlLabels.map { it.first.lowercase() to it.second }
        fun labelHit(vararg keywords: String): Float {
            var best = 0f
            for ((lbl, conf) in lowerLabels) {
                if (keywords.any { lbl.contains(it) }) {
                    best = max(best, conf)
                }
            }
            return best
        }

        // 1) Face-based scenes
        if (faceCount >= 2) {
            boost(SceneTag.GROUP, 0.78f + min(0.20f, faceCount * 0.04f))
        } else if (faceCount == 1) {
            boost(SceneTag.PORTRAIT, 0.74f + (maxFaceRatio * 0.6f).coerceAtMost(0.22f))
        }
        val personHit = labelHit("selfie", "portrait", "face", "person", "smile", "human")
        if (personHit > 0.55f && faceCount == 0) {
            boost(SceneTag.PORTRAIT, personHit * 0.68f)
        }
        val crowdHit = labelHit("crowd", "team", "family", "wedding", "party", "audience")
        if (crowdHit > 0.5f) {
            boost(SceneTag.GROUP, crowdHit * 0.75f)
        }

        // 2) Pets & Kids
        val petKidHit = labelHit(
            "dog", "cat", "puppy", "kitten", "pet", "animal", "bird", "mammal",
            "baby", "child", "kid", "toddler", "infant"
        )
        if (petKidHit > 0.48f) {
            boost(SceneTag.PETS_KIDS, petKidHit * 0.90f)
        }

        // 3) Food
        val foodHit = labelHit(
            "food", "dish", "meal", "cuisine", "dessert", "cake", "pizza", "burger",
            "fruit", "vegetable", "salad", "coffee", "tea", "drink", "beverage",
            "fast food", "bread", "baked", "breakfast", "lunch", "dinner", "tableware"
        )
        if (foodHit > 0.45f) {
            boost(SceneTag.FOOD, foodHit * 0.92f)
        } else if (stats.warmth > 0.16f && stats.saturation > 0.42f && stats.centerLuma > 0.35f && faceCount == 0 && stats.topLuma < 0.75f) {
            boost(SceneTag.FOOD, 0.38f)
        }

        // 4) Document / Text
        val docHit = labelHit("text", "document", "paper", "book", "receipt", "handwriting", "newspaper", "page", "letter", "poster", "menu", "whiteboard")
        if (docHit > 0.45f) {
            boost(SceneTag.DOCUMENT, docHit * 0.95f)
        }
        if (stats.saturation < 0.13f && stats.brightRatio > 0.45f && stats.edgeDensity > 0.14f && faceCount == 0) {
            boost(SceneTag.DOCUMENT, 0.78f)
        }

        // 5) Landscape
        val landHit = labelHit(
            "landscape", "mountain", "sky", "nature", "forest", "tree", "beach",
            "ocean", "sea", "lake", "river", "hill", "valley", "field", "horizon", "cloud", "outdoor", "meadow"
        )
        if (landHit > 0.48f) {
            boost(SceneTag.LANDSCAPE, landHit * 0.90f)
        }

        // 6) Sunset / Sunrise
        val sunsetHit = labelHit("sunset", "sunrise", "dusk", "dawn", "afterglow", "horizon")
        if (sunsetHit > 0.42f) {
            boost(SceneTag.SUNSET, sunsetHit * 0.95f)
        }
        if (stats.topWarmth > 0.22f && stats.topLuma in 0.28f..0.82f && stats.saturation > 0.30f && stats.topLuma > stats.bottomLuma * 1.1f) {
            boost(SceneTag.SUNSET, 0.66f)
        }

        // 7) Close-up / Macro
        val macroHit = labelHit("flower", "petal", "plant", "leaf", "insect", "butterfly", "bee", "drop", "close-up", "macro", "jewelry", "watch")
        if (macroHit > 0.48f) {
            boost(SceneTag.CLOSE_UP, macroHit * 0.88f)
        }
        if (specs?.lensName?.contains("UW") == true && stats.centerLuma > 0.25f && stats.edgeDensity > 0.12f && faceCount == 0 && stats.saturation > 0.36f) {
            boost(SceneTag.CLOSE_UP, 0.40f)
        }

        // 8) Action / Motion
        val actionHit = labelHit("sport", "running", "bicycle", "bike", "car", "vehicle", "motorcycle", "ball", "soccer", "football", "basketball", "tennis", "skate", "jumping", "dancing", "athlete")
        if (actionHit > 0.45f) {
            boost(SceneTag.ACTION, actionHit * 0.88f)
        }

        // 9) Night vs Indoor Low Light (pure luminance + ISO/mode signals)
        val isHighIso = (specs?.iso ?: 100) >= 1200
        val nightHit = labelHit("night", "darkness", "moon", "star", "neon", "midnight")
        val indoorHit = labelHit("room", "indoor", "furniture", "living room", "kitchen", "bedroom", "ceiling", "lamp", "office", "interior", "couch", "chair", "table")

        if (specs?.isNightVision == true || stats.brightness < 0.22f || nightHit > 0.48f) {
            boost(SceneTag.NIGHT, max(0.70f, nightHit))
        } else if (stats.brightness < 0.38f || (isHighIso && stats.brightness < 0.48f) || (indoorHit > 0.48f && stats.brightness < 0.48f)) {
            boost(SceneTag.INDOOR_LOW_LIGHT, max(0.62f, indoorHit * 0.75f))
        }

        // 10) Backlit (bright upper/background vs dark center subject)
        val backlightDelta = stats.topLuma - stats.centerLuma
        if ((backlightDelta > 0.24f && stats.topLuma > 0.62f && stats.centerLuma < 0.48f) ||
            (stats.p95 > 0.90f && stats.p05 < 0.12f && stats.centerLuma < 0.40f && faceCount > 0)
        ) {
            boost(SceneTag.BACKLIT, (0.60f + backlightDelta * 0.6f).coerceAtMost(0.92f))
        }

        // Rank & select up to 3 confident distinct tags (supports multi-tag e.g. Portrait + Night)
        val ranked = scores.entries
            .filter { it.value >= 0.46f }
            .sortedByDescending { it.value }
            .take(3)

        val isLowConf = ranked.isEmpty() || ranked.first().value < 0.52f
        val finalTags = if (ranked.isEmpty()) listOf(SceneTag.OTHER) else ranked.map { it.key }
        val topConf = (ranked.firstOrNull()?.value ?: 0.35f).coerceIn(0f, 0.98f)

        return SceneAnalysis(
            tags = finalTags,
            confidence = topConf,
            brightness = stats.brightness,
            noiseEstimate = stats.noiseEstimate,
            warmth = stats.warmth,
            saturation = stats.saturation,
            dynamicRange = stats.dynamicRange,
            isLowConfidence = isLowConf,
            mlLabels = mlLabels.sortedByDescending { it.second }.take(5).map { it.first },
            faceCount = faceCount
        )
    }

    /**
     * Computes adaptive enhancement parameters by blending up to 3 scene tags
     * and scaling every value dynamically to the image's actual brightness, noise, and color.
     */
    fun computeAdaptiveParams(
        analysis: SceneAnalysis,
        selectedTags: List<SceneTag> = analysis.tags,
        strength: Float = 0.72f
    ): SceneEnhancementParams {
        val tags = if (selectedTags.isEmpty()) listOf(SceneTag.OTHER) else selectedTags.take(3)
        val baseList = tags.map { baseProfileFor(it, analysis) }

        // Blend multiple tags gently (primary gets highest weight, clamped to prevent over-processing!)
        val weights = when (baseList.size) {
            1 -> listOf(1.0f)
            2 -> listOf(0.62f, 0.38f)
            else -> listOf(0.50f, 0.30f, 0.20f)
        }

        var exposure = 0f
        var contrast = 0f
        var highlights = 0f
        var shadows = 0f
        var temp = 0f
        var tint = 0f
        var sat = 0f
        var vib = 0f
        var sharpen = 0f
        var denoise = 0f
        var clarity = 0f
        var docClean = false

        baseList.forEachIndexed { idx, p ->
            val w = weights[idx]
            exposure += p.exposure * w
            contrast += p.contrast * w
            highlights += p.highlights * w
            shadows += p.shadows * w
            temp += p.temperature * w
            tint += p.tint * w
            sat += p.saturation * w
            vib += p.vibrance * w
            sharpen += p.sharpen * w
            denoise += p.denoise * w
            clarity += p.clarity * w
            if (p.isDocumentClean && idx == 0) docClean = true
        }

        // Scale to actual photo brightness (avoid blowing highlights or crushing blacks)
        if (analysis.brightness < 0.25f) {
            exposure += ((0.28f - analysis.brightness) * 0.95f).coerceAtMost(0.32f)
            shadows += 0.22f
        } else if (analysis.brightness > 0.74f) {
            exposure -= ((analysis.brightness - 0.70f) * 0.75f).coerceAtMost(0.24f)
            highlights -= 0.18f
        }

        // Scale denoise UP and sharpen DOWN on noisy images so grain isn't accentuated
        if (analysis.noiseEstimate > 0.35f) {
            val nFactor = ((analysis.noiseEstimate - 0.30f) / 0.70f).coerceIn(0f, 1f)
            denoise = (denoise + nFactor * 0.42f).coerceAtMost(0.82f)
            sharpen *= (1f - nFactor * 0.55f).coerceAtLeast(0.10f)
        }

        // Gently counteract unwanted extreme color cast (skip sunset & warm food scenes!)
        val preserveWarmth = tags.contains(SceneTag.SUNSET) || tags.contains(SceneTag.FOOD)
        if (!preserveWarmth && abs(analysis.warmth) > 0.14f) {
            temp += (-analysis.warmth * 0.28f).coerceIn(-0.18f, 0.18f)
        }

        // Low confidence -> gentle general scaling (never heavy-handed)
        val confScale = if (analysis.isLowConfidence) 0.55f else 1.0f
        val s = (strength.coerceIn(0f, 1f) * confScale)

        return SceneEnhancementParams(
            exposure = (exposure * s).coerceIn(-0.45f, 0.50f),
            contrast = (contrast * s).coerceIn(-0.20f, 0.45f),
            highlights = (highlights * s).coerceIn(-0.48f, 0.25f),
            shadows = (shadows * s).coerceIn(-0.15f, 0.52f),
            temperature = (temp * s).coerceIn(-0.28f, 0.28f),
            tint = (tint * s).coerceIn(-0.16f, 0.16f),
            saturation = (sat * s).coerceIn(-0.25f, 0.30f),
            vibrance = (vib * s).coerceIn(-0.10f, 0.36f),
            sharpen = (sharpen * s).coerceIn(0f, 0.65f),
            denoise = (denoise * s).coerceIn(0f, 0.80f),
            clarity = (clarity * s).coerceIn(-0.10f, 0.35f),
            isDocumentClean = docClean
        )
    }

    private fun baseProfileFor(tag: SceneTag, a: SceneAnalysis): SceneEnhancementParams {
        val satRoom = (0.65f - a.saturation).coerceIn(0f, 0.4f) // don't oversaturate vivid images!
        return when (tag) {
            SceneTag.PORTRAIT -> SceneEnhancementParams(
                exposure = 0.06f, contrast = 0.08f, highlights = -0.14f, shadows = 0.18f,
                temperature = 0.05f, saturation = 0.02f, vibrance = 0.10f * (satRoom / 0.4f).coerceIn(0.4f, 1f),
                sharpen = 0.18f, denoise = 0.20f, clarity = -0.04f
            )
            SceneTag.GROUP -> SceneEnhancementParams(
                exposure = 0.08f, contrast = 0.10f, highlights = -0.18f, shadows = 0.20f,
                temperature = 0.03f, vibrance = 0.09f, sharpen = 0.24f, denoise = 0.18f
            )
            SceneTag.PETS_KIDS -> SceneEnhancementParams(
                exposure = 0.07f, contrast = 0.10f, highlights = -0.12f, shadows = 0.16f,
                temperature = 0.04f, vibrance = 0.14f, sharpen = 0.30f, denoise = 0.14f
            )
            SceneTag.LANDSCAPE -> SceneEnhancementParams(
                exposure = 0.02f, contrast = 0.16f, highlights = -0.24f, shadows = 0.18f,
                vibrance = 0.22f * (satRoom / 0.4f).coerceIn(0.4f, 1f),
                saturation = 0.06f, sharpen = 0.34f, denoise = 0.08f, clarity = 0.20f
            )
            SceneTag.FOOD -> SceneEnhancementParams(
                exposure = 0.08f, contrast = 0.14f, highlights = -0.12f, shadows = 0.16f,
                temperature = 0.12f, saturation = 0.10f, vibrance = 0.20f,
                sharpen = 0.32f, denoise = 0.12f, clarity = 0.14f
            )
            SceneTag.NIGHT -> SceneEnhancementParams(
                exposure = 0.18f, contrast = 0.12f, highlights = -0.28f, shadows = 0.34f,
                vibrance = 0.08f, sharpen = 0.16f, denoise = 0.44f
            )
            SceneTag.INDOOR_LOW_LIGHT -> SceneEnhancementParams(
                exposure = 0.14f, contrast = 0.10f, highlights = -0.18f, shadows = 0.26f,
                temperature = -0.04f, vibrance = 0.10f, sharpen = 0.18f, denoise = 0.34f
            )
            SceneTag.SUNSET -> SceneEnhancementParams(
                exposure = 0.0f, contrast = 0.16f, highlights = -0.26f, shadows = 0.14f,
                temperature = 0.16f, tint = 0.05f, saturation = 0.10f, vibrance = 0.22f,
                sharpen = 0.22f, denoise = 0.10f
            )
            SceneTag.BACKLIT -> SceneEnhancementParams(
                exposure = 0.08f, contrast = 0.12f, highlights = -0.34f, shadows = 0.42f,
                vibrance = 0.10f, sharpen = 0.22f, denoise = 0.20f
            )
            SceneTag.DOCUMENT -> SceneEnhancementParams(
                exposure = 0.12f, contrast = 0.36f, highlights = 0.12f, shadows = -0.08f,
                saturation = -0.18f, sharpen = 0.48f, denoise = 0.18f, clarity = 0.28f,
                isDocumentClean = true
            )
            SceneTag.CLOSE_UP -> SceneEnhancementParams(
                exposure = 0.04f, contrast = 0.14f, highlights = -0.14f, shadows = 0.14f,
                vibrance = 0.18f, sharpen = 0.40f, denoise = 0.12f, clarity = 0.22f
            )
            SceneTag.ACTION -> SceneEnhancementParams(
                exposure = 0.04f, contrast = 0.16f, highlights = -0.14f, shadows = 0.14f,
                vibrance = 0.12f, sharpen = 0.38f, denoise = 0.10f, clarity = 0.16f
            )
            SceneTag.OTHER -> SceneEnhancementParams(
                exposure = 0.03f, contrast = 0.08f, highlights = -0.10f, shadows = 0.12f,
                vibrance = 0.08f, sharpen = 0.20f, denoise = 0.12f
            )
        }
    }

    /**
     * Applies the computed adaptive scene enhancement cleanly to a Bitmap
     * (OpenCV chroma denoise + CLAHE + unsharp mask, with full pure-Kotlin fallback).
     */
    suspend fun applyAdaptiveEnhance(
        source: Bitmap,
        params: SceneEnhancementParams
    ): Bitmap = withContext(Dispatchers.Default) {
        if (OpenCvMergeEngine.ensureInitialized()) {
            val cvBmp = runCatching { applyOpenCv(source, params) }
                .onFailure { Log.e(TAG, "OpenCV adaptive enhance failed, falling back to Kotlin", it) }
                .getOrNull()
            if (cvBmp != null) return@withContext cvBmp
        }
        applyKotlinFallback(source, params)
    }

    private fun applyOpenCv(source: Bitmap, p: SceneEnhancementParams): Bitmap {
        val rgba = Mat()
        val bgr = Mat()
        val ycc = Mat()
        val work = Mat()
        val outRgba = Mat()
        try {
            Utils.bitmapToMat(source, rgba)
            Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR)

            // 1) Adaptive chroma-only denoise (kills color blotches without smearing real detail)
            if (p.denoise > 0.06f) {
                Imgproc.cvtColor(bgr, ycc, Imgproc.COLOR_BGR2YCrCb)
                val ch = ArrayList<Mat>(3)
                Core.split(ycc, ch)
                val k = (3 + ((p.denoise * 6f).toInt() * 2)).coerceIn(3, 11)
                Imgproc.GaussianBlur(ch[1], ch[1], Size(k.toDouble(), k.toDouble()), 0.0)
                Imgproc.GaussianBlur(ch[2], ch[2], Size(k.toDouble(), k.toDouble()), 0.0)
                Core.merge(ch, ycc)
                ch.forEach { it.release() }
                Imgproc.cvtColor(ycc, work, Imgproc.COLOR_YCrCb2BGR)
            } else {
                bgr.copyTo(work)
            }

            // 2) Subtle CLAHE local dynamic range lift scaled by shadows/clarity/document mode
            val claheBlend = ((p.shadows.coerceAtLeast(0f) * 0.55f) + (p.clarity.coerceAtLeast(0f) * 0.45f) + if (p.isDocumentClean) 0.25f else 0f)
                .coerceIn(0f, 0.55f)
            if (claheBlend > 0.03f) {
                val lab = Mat()
                Imgproc.cvtColor(work, lab, Imgproc.COLOR_BGR2Lab)
                val ch = ArrayList<Mat>(3)
                Core.split(lab, ch)
                val clip = (1.2 + claheBlend * 2.2).coerceIn(1.2, 2.8)
                val clahe = Imgproc.createCLAHE(clip, Size(8.0, 8.0))
                val lClahe = Mat()
                clahe.apply(ch[0], lClahe)
                Core.addWeighted(ch[0], (1f - claheBlend).toDouble(), lClahe, claheBlend.toDouble(), 0.0, ch[0])
                lClahe.release()
                Core.merge(ch, lab)
                ch.forEach { it.release() }
                Imgproc.cvtColor(lab, work, Imgproc.COLOR_Lab2BGR)
                lab.release()
            }

            // 3) Tone curve (exposure, contrast, highlight rolloff, shadow lift) + temp/tint/sat/vibrance
            val h = work.rows()
            val w = work.cols()
            val buf = ByteArray(h * w * 3)
            work.get(0, 0, buf)

            val expGain = 2.0.pow(p.exposure.toDouble() * 1.4).toFloat()
            val contrastF = 1f + p.contrast * 0.55f
            val rTemp = (1f + p.temperature * 0.16f + p.tint * 0.06f).coerceIn(0.84f, 1.18f)
            val gTemp = (1f - p.tint * 0.09f).coerceIn(0.90f, 1.10f)
            val bTemp = (1f - p.temperature * 0.16f + p.tint * 0.05f).coerceIn(0.84f, 1.18f)

            var i = 0
            while (i < buf.size) {
                var b = ((buf[i].toInt() and 0xFF) / 255f) * expGain * bTemp
                var g = ((buf[i + 1].toInt() and 0xFF) / 255f) * expGain * gTemp
                var r = ((buf[i + 2].toInt() and 0xFF) / 255f) * expGain * rTemp

                val l = (0.299f * r + 0.587f * g + 0.114f * b).coerceIn(0f, 1f)
                val shadowW = (1f - l) * (1f - l)
                val highW = l * l
                val toneShift = p.shadows * shadowW * 0.20f + p.highlights * highW * 0.20f
                r = (r + toneShift - 0.5f) * contrastF + 0.5f
                g = (g + toneShift - 0.5f) * contrastF + 0.5f
                b = (b + toneShift - 0.5f) * contrastF + 0.5f

                // Vibrance boosts muted colors more than already-saturated skin/skies
                val lum = 0.299f * r + 0.587f * g + 0.114f * b
                val mx = max(r, max(g, b))
                val mn = min(r, min(g, b))
                val curSat = (mx - mn).coerceIn(0f, 1f)
                val satScale = (1f + p.saturation + p.vibrance * (1f - curSat)).coerceIn(0.6f, 1.55f)
                r = (lum + (r - lum) * satScale).coerceIn(0f, 1f)
                g = (lum + (g - lum) * satScale).coerceIn(0f, 1f)
                b = (lum + (b - lum) * satScale).coerceIn(0f, 1f)

                buf[i] = (b * 255f).toInt().coerceIn(0, 255).toByte()
                buf[i + 1] = (g * 255f).toInt().coerceIn(0, 255).toByte()
                buf[i + 2] = (r * 255f).toInt().coerceIn(0, 255).toByte()
                i += 3
            }
            work.put(0, 0, buf)

            // 4) Gentle detail sharpening
            val finalMat = if (p.sharpen > 0.04f) {
                val blur = Mat()
                val sharp = Mat()
                val amount = (p.sharpen * 1.15f).toDouble()
                Imgproc.GaussianBlur(work, blur, Size(0.0, 0.0), 1.3)
                Core.addWeighted(work, 1.0 + amount, blur, -amount, 0.0, sharp)
                blur.release()
                sharp
            } else work.clone()

            Imgproc.cvtColor(finalMat, outRgba, Imgproc.COLOR_BGR2RGBA)
            finalMat.release()
            val outBmp = Bitmap.createBitmap(outRgba.cols(), outRgba.rows(), Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(outRgba, outBmp)
            return outBmp
        } finally {
            rgba.release()
            bgr.release()
            ycc.release()
            work.release()
            outRgba.release()
        }
    }

    private fun applyKotlinFallback(source: Bitmap, p: SceneEnhancementParams): Bitmap {
        val w = source.width
        val h = source.height
        val px = IntArray(w * h)
        source.getPixels(px, 0, w, 0, 0, w, h)

        val expGain = 2.0.pow(p.exposure.toDouble() * 1.4).toFloat()
        val contrastF = 1f + p.contrast * 0.55f
        val rTemp = (1f + p.temperature * 0.16f + p.tint * 0.06f).coerceIn(0.84f, 1.18f)
        val gTemp = (1f - p.tint * 0.09f).coerceIn(0.90f, 1.10f)
        val bTemp = (1f - p.temperature * 0.16f + p.tint * 0.05f).coerceIn(0.84f, 1.18f)

        for (i in px.indices) {
            val c = px[i]
            var r = (((c shr 16) and 0xFF) / 255f) * expGain * rTemp
            var g = (((c shr 8) and 0xFF) / 255f) * expGain * gTemp
            var b = ((c and 0xFF) / 255f) * expGain * bTemp

            val l = (0.299f * r + 0.587f * g + 0.114f * b).coerceIn(0f, 1f)
            val toneShift = p.shadows * (1f - l) * (1f - l) * 0.20f + p.highlights * l * l * 0.20f
            r = (r + toneShift - 0.5f) * contrastF + 0.5f
            g = (g + toneShift - 0.5f) * contrastF + 0.5f
            b = (b + toneShift - 0.5f) * contrastF + 0.5f

            val lum = 0.299f * r + 0.587f * g + 0.114f * b
            val curSat = (max(r, max(g, b)) - min(r, min(g, b))).coerceIn(0f, 1f)
            val satScale = (1f + p.saturation + p.vibrance * (1f - curSat)).coerceIn(0.6f, 1.55f)
            val rr = ((lum + (r - lum) * satScale).coerceIn(0f, 1f) * 255f).toInt()
            val gg = ((lum + (g - lum) * satScale).coerceIn(0f, 1f) * 255f).toInt()
            val bb = ((lum + (b - lum) * satScale).coerceIn(0f, 1f) * 255f).toInt()
            px[i] = (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, w, 0, 0, w, h) }
    }

    fun computeImageStats(bitmap: Bitmap): RawStats {
        val gw = 64
        val gh = 64
        val small = Bitmap.createScaledBitmap(bitmap, gw, gh, true)
        val px = IntArray(gw * gh)
        small.getPixels(px, 0, gw, 0, 0, gw, gh)
        if (small !== bitmap) small.recycle()

        val luma = FloatArray(gw * gh)
        val hist = IntArray(256)
        var sumL = 0f; var sumSat = 0f; var sumR = 0f; var sumB = 0f
        var topL = 0f; var topCnt = 0; var topR = 0f; var topB = 0f
        var botL = 0f; var botCnt = 0
        var ctrL = 0f; var ctrCnt = 0
        var brightCnt = 0
        val hsv = FloatArray(3)

        for (y in 0 until gh) {
            for (x in 0 until gw) {
                val c = px[y * gw + x]
                val r = Color.red(c) / 255f
                val g = Color.green(c) / 255f
                val b = Color.blue(c) / 255f
                val l = 0.299f * r + 0.587f * g + 0.114f * b
                luma[y * gw + x] = l
                sumL += l
                sumR += r
                sumB += b
                if (l > 0.78f) brightCnt++
                hist[(l * 255f).toInt().coerceIn(0, 255)]++
                Color.colorToHSV(c, hsv)
                sumSat += hsv[1]
                if (y < gh / 3) { topL += l; topR += r; topB += b; topCnt++ }
                if (y >= (gh * 2) / 3) { botL += l; botCnt++ }
                if (x in gw / 4..(gw * 3) / 4 && y in gh / 4..(gh * 3) / 4) { ctrL += l; ctrCnt++ }
            }
        }
        val n = (gw * gh).toFloat()

        // Fast noise & edge-density estimate from pixel-to-pixel high-frequency residual
        var hfSum = 0f
        var strongEdges = 0
        var gradCount = 0
        for (y in 1 until gh - 1) {
            for (x in 1 until gw - 1) {
                val idx = y * gw + x
                val lap = abs(4f * luma[idx] - luma[idx - 1] - luma[idx + 1] - luma[idx - gw] - luma[idx + gw])
                hfSum += lap
                if (lap > 0.22f) strongEdges++
                gradCount++
            }
        }
        val meanLap = hfSum / gradCount.coerceAtLeast(1)
        val noiseProxy = (meanLap / 0.24f).coerceIn(0f, 1f)
        val edgeDensity = strongEdges.toFloat() / gradCount.coerceAtLeast(1)

        fun pct(q: Float): Float {
            val target = n * q
            var acc = 0
            for (i in 0..255) {
                acc += hist[i]
                if (acc >= target) return i / 255f
            }
            return 1f
        }
        val p05 = pct(0.05f)
        val p95 = pct(0.95f)
        return RawStats(
            brightness = sumL / n,
            p05 = p05,
            p95 = p95,
            dynamicRange = (p95 - p05).coerceIn(0f, 1f),
            noiseEstimate = noiseProxy,
            warmth = ((sumR - sumB) / n).coerceIn(-1f, 1f),
            saturation = (sumSat / n).coerceIn(0f, 1f),
            topLuma = topL / topCnt.coerceAtLeast(1),
            centerLuma = ctrL / ctrCnt.coerceAtLeast(1),
            bottomLuma = botL / botCnt.coerceAtLeast(1),
            topWarmth = ((topR - topB) / topCnt.coerceAtLeast(1)).coerceIn(-1f, 1f),
            edgeDensity = edgeDensity,
            brightRatio = brightCnt / n
        )
    }

    private suspend fun detectMlLabels(bitmap: Bitmap): List<Pair<String, Float>> =
        suspendCancellableCoroutine { cont ->
            val opts = ImageLabelerOptions.Builder().setConfidenceThreshold(0.42f).build()
            val labeler = ImageLabeling.getClient(opts)
            val input = InputImage.fromBitmap(bitmap, 0)
            labeler.process(input)
                .addOnSuccessListener { labels ->
                    runCatching { labeler.close() }
                    if (cont.isActive) cont.resume(labels.map { it.text to it.confidence })
                }
                .addOnFailureListener {
                    runCatching { labeler.close() }
                    if (cont.isActive) cont.resume(emptyList())
                }
        }

    private suspend fun detectFaces(bitmap: Bitmap): Pair<Int, Float> =
        suspendCancellableCoroutine { cont ->
            val opts = FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setMinFaceSize(0.08f)
                .build()
            val detector = FaceDetection.getClient(opts)
            val input = InputImage.fromBitmap(bitmap, 0)
            val imgArea = (bitmap.width * bitmap.height).coerceAtLeast(1).toFloat()
            detector.process(input)
                .addOnSuccessListener { faces ->
                    runCatching { detector.close() }
                    val maxRatio = faces.maxOfOrNull { f ->
                        (f.boundingBox.width() * f.boundingBox.height()).toFloat() / imgArea
                    } ?: 0f
                    if (cont.isActive) cont.resume(faces.size to maxRatio)
                }
                .addOnFailureListener {
                    runCatching { detector.close() }
                    if (cont.isActive) cont.resume(0 to 0f)
                }
        }
}
