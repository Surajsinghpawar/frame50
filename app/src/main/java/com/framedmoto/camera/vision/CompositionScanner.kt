package com.framedmoto.camera.vision

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import com.framedmoto.camera.data.AspectRatioMode
import com.framedmoto.camera.data.LensKind
import com.framedmoto.camera.data.NormalizedBox
import com.framedmoto.camera.data.ScanResult
import com.framedmoto.camera.data.ScanSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Hybrid composition scanner:
 * 1) Fast offline on-device saliency + edge energy + rule-of-thirds optimizer (default, free).
 * 2) Optional cloud Gemini Vision call (BYO API key in Settings) with automatic offline fallback.
 */
object CompositionScanner {

    suspend fun scan(
        frame: Bitmap,
        currentLens: LensKind,
        useCloudAi: Boolean,
        geminiApiKey: String
    ): ScanResult = withContext(Dispatchers.Default) {
        if (useCloudAi && geminiApiKey.isNotBlank()) {
            val cloud = runCatching {
                scanWithGemini(frame, currentLens, geminiApiKey.trim())
            }.getOrNull()
            if (cloud != null) return@withContext cloud
        }
        scanOnDevice(frame, currentLens)
    }

    /**
     * Computes combined visual saliency (edge density + local contrast + chroma pop)
     * across a 48x64 grid, locates the strongest subject cluster, and builds an
     * aesthetic bounding box tailored to the Edge 50 Ultra's optical lenses.
     */
    fun scanOnDevice(frame: Bitmap, currentLens: LensKind): ScanResult {
        val gw = 48
        val gh = 64
        val small = Bitmap.createScaledBitmap(frame, gw, gh, true)
        val pixels = IntArray(gw * gh)
        small.getPixels(pixels, 0, gw, 0, 0, gw, gh)
        if (small != frame) small.recycle()

        val luma = FloatArray(gw * gh)
        val sat = FloatArray(gw * gh)
        val hsv = FloatArray(3)
        var totalLuma = 0f
        var topThirdLuma = 0f
        var bottomThirdLuma = 0f

        for (y in 0 until gh) {
            for (x in 0 until gw) {
                val p = pixels[y * gw + x]
                val r = Color.red(p) / 255f
                val g = Color.green(p) / 255f
                val b = Color.blue(p) / 255f
                val l = 0.299f * r + 0.587f * g + 0.114f * b
                val idx = y * gw + x
                luma[idx] = l
                totalLuma += l
                if (y < gh / 3) topThirdLuma += l
                if (y >= (gh * 2) / 3) bottomThirdLuma += l

                Color.colorToHSV(p, hsv)
                sat[idx] = hsv[1] * (0.35f + 0.65f * hsv[2])
            }
        }

        val meanLuma = totalLuma / (gw * gh)
        val meanTop = topThirdLuma / (gw * (gh / 3))
        val meanBottom = bottomThirdLuma / (gw * (gh - (gh * 2) / 3))

        // Sobel gradient magnitude + saturation saliency map
        val saliency = FloatArray(gw * gh)
        var totalEnergy = 0f
        for (y in 1 until gh - 1) {
            for (x in 1 until gw - 1) {
                val gx = -luma[(y - 1) * gw + (x - 1)] + luma[(y - 1) * gw + (x + 1)] -
                    2f * luma[y * gw + (x - 1)] + 2f * luma[y * gw + (x + 1)] -
                    luma[(y + 1) * gw + (x - 1)] + luma[(y + 1) * gw + (x + 1)]
                val gy = -luma[(y - 1) * gw + (x - 1)] - 2f * luma[(y - 1) * gw + x] - luma[(y - 1) * gw + (x + 1)] +
                    luma[(y + 1) * gw + (x - 1)] + 2f * luma[(y + 1) * gw + x] + luma[(y + 1) * gw + (x + 1)]
                val edge = sqrt(gx * gx + gy * gy).coerceAtMost(2.5f) / 2.5f
                val contrast = abs(luma[y * gw + x] - meanLuma)
                val centerBias = 1f - 0.25f * (abs(x / gw.toFloat() - 0.5f) + abs(y / gh.toFloat() - 0.5f))
                val valS = (edge * 0.62f + sat[y * gw + x] * 0.24f + contrast * 0.14f) * centerBias
                saliency[y * gw + x] = valS
                totalEnergy += valS
            }
        }

        // Integral image for fast candidate crop scoring
        val integral = FloatArray((gw + 1) * (gh + 1))
        for (y in 1..gh) {
            var rowSum = 0f
            for (x in 1..gw) {
                rowSum += saliency[(y - 1) * gw + (x - 1)]
                integral[y * (gw + 1) + x] = integral[(y - 1) * (gw + 1) + x] + rowSum
            }
        }

        fun boxSum(x0: Int, y0: Int, x1: Int, y1: Int): Float {
            return integral[y1 * (gw + 1) + x1] -
                integral[y0 * (gw + 1) + x1] -
                integral[y1 * (gw + 1) + x0] +
                integral[y0 * (gw + 1) + x0]
        }

        // Evaluate candidate framing boxes (varied scales tuned to optical lens switches)
        val scales = listOf(0.42f, 0.56f, 0.72f)
        val aspectRatios = listOf(0.8f, 0.75f) // 4:5 and 3:4 portrait bias
        var bestScore = -1f
        var bestBox = NormalizedBox(0.18f, 0.20f, 0.82f, 0.78f)
        var bestScale = 0.56f
        var bestRule = "Rule of Thirds"

        val thirdsX = listOf(0.333f, 0.667f)
        val thirdsY = listOf(0.333f, 0.667f)

        for (scale in scales) {
            for (ar in aspectRatios) {
                val bw = (gw * scale).toInt().coerceIn(14, gw - 4)
                val bh = (bw / ar * (gw.toFloat() / gh.toFloat()) * (frame.height.toFloat() / frame.width.toFloat().coerceAtLeast(1f)))
                    .toInt()
                    .coerceIn(16, gh - 4)
                if (bh >= gh - 2) continue

                val step = 3
                for (y0 in 2..(gh - bh - 2) step step) {
                    for (x0 in 2..(gw - bw - 2) step step) {
                        val energy = boxSum(x0, y0, x0 + bw, y0 + bh)
                        val area = (bw * bh).toFloat()
                        val density = energy / area
                        val coverage = if (totalEnergy > 0.001f) (energy / totalEnergy) else 0.5f

                        // Reward placing box center close to rule-of-thirds intersections
                        val cx = (x0 + bw * 0.5f) / gw
                        val cy = (y0 + bh * 0.5f) / gh
                        val distThird = min(
                            min(abs(cx - thirdsX[0]), abs(cx - thirdsX[1])) + abs(cy - thirdsY[0]),
                            min(abs(cx - thirdsX[0]), abs(cx - thirdsX[1])) + abs(cy - thirdsY[1])
                        )
                        val distCenter = abs(cx - 0.5f) + abs(cy - 0.5f)
                        val thirdBonus = (1f - (distThird * 1.4f)).coerceIn(0f, 1f)
                        val centerBonus = (1f - (distCenter * 1.1f)).coerceIn(0f, 1f)

                        // Balance clean negative space around subject
                        val score = density * 0.50f + coverage * 0.28f + max(thirdBonus, centerBonus * 0.85f) * 0.22f
                        if (score > bestScore) {
                            bestScore = score
                            bestScale = scale
                            bestBox = NormalizedBox(
                                left = x0.toFloat() / gw,
                                top = y0.toFloat() / gh,
                                right = (x0 + bw).toFloat() / gw,
                                bottom = (y0 + bh).toFloat() / gh
                            ).clamped()
                            bestRule = if (thirdBonus > centerBonus) "Rule of Thirds" else "Centered Hero"
                        }
                    }
                }
            }
        }

        // Detect sky / backlighting to recommend Edge 50 Ultra EV bias
        val brightSky = meanTop - meanBottom > 0.24f && meanTop > 0.62f
        val lowLight = meanLuma < 0.26f
        val recommendedEv = when {
            brightSky -> -0.7f
            meanLuma > 0.70f -> -0.3f
            lowLight -> 0.3f
            else -> 0.0f
        }

        // Recommend actual optical focal length for Motorola Edge 50 Ultra (ctwo real HAL physics):
        // ID 2 (1x OV50H): f/1.6, OIS, ISO 100-25500, 12cm min focus
        // ID 3 (0.5x UW): f/2.0, 107° hFOV, NO OIS, ISO 100-6400, 2.5cm Super Macro
        // ID 5 (3x Peri): f/2.4, 27° hFOV, OIS, ISO 100-1594, 25cm Telemacro, 16MP native
        val (recLens, recZoom, subject, tip) = when {
            currentLens == LensKind.SELFIE -> {
                Quad(
                    LensKind.SELFIE,
                    1.0f,
                    "Portrait Frame",
                    buildTip(bestBox, "Hold slightly above eye level · 21mm PDAF locked")
                )
            }
            lowLight -> {
                Quad(
                    LensKind.WIDE,
                    1.0f,
                    "Low-Light Scene",
                    if (currentLens == LensKind.TELEPHOTO)
                        "Switch to 1× OV50H (f/1.6 · ISO 25500 vs 1594 on 3×)"
                    else if (currentLens == LensKind.ULTRAWIDE)
                        "Switch to 1× OV50H (OIS + f/1.6) — UW has no OIS"
                    else
                        "1× OV50H f/1.6 + OIS · Keep shutter ≥ 1/30s for crisp shadows"
                )
            }
            bestScale <= 0.45f && currentLens != LensKind.TELEPHOTO -> {
                Quad(
                    LensKind.TELEPHOTO,
                    3.0f,
                    "Distant Subject",
                    "Switch to 3× (27° hFOV · 72mm f/2.4 OIS) for compression"
                )
            }
            brightSky && bestBox.width > 0.62f -> {
                Quad(
                    LensKind.ULTRAWIDE,
                    0.5f,
                    "Wide Horizon",
                    "Try 0.5× (107° hFOV · 12mm f/2.0) · Lower EV for sky highlights"
                )
            }
            currentLens == LensKind.ULTRAWIDE && meanLuma < 0.36f -> {
                Quad(
                    LensKind.ULTRAWIDE,
                    0.5f,
                    "UW Dim Light",
                    "ID 3 has no OIS · Hold steady or tap Macro (2.5cm close-up)"
                )
            }
            else -> {
                Quad(
                    currentLens,
                    when (currentLens) {
                        LensKind.ULTRAWIDE -> 0.5f
                        LensKind.TELEPHOTO -> 3.0f
                        else -> 1.0f
                    },
                    if (bestRule == "Rule of Thirds") "Off-Center Subject" else "Hero Subject",
                    buildTip(bestBox, "Align subject inside brackets & level horizon")
                )
            }
        }

        val recAspect = when {
            brightSky && recLens == LensKind.ULTRAWIDE -> AspectRatioMode.R3_4
            recLens == LensKind.TELEPHOTO -> AspectRatioMode.R4_5
            else -> AspectRatioMode.R4_5
        }

        val conf = (0.62f + (bestScore.coerceIn(0f, 1f) * 0.32f)).coerceIn(0.60f, 0.94f)
        return ScanResult(
            targetBox = bestBox,
            recommendedLens = recLens,
            recommendedZoomRatio = recZoom,
            recommendedEv = recommendedEv,
            recommendedAspect = recAspect,
            instruction = tip,
            subjectLabel = subject,
            confidence = conf,
            source = ScanSource.ON_DEVICE,
            compositionRule = bestRule
        )
    }

    private fun buildTip(box: NormalizedBox, fallback: String): String {
        val dx = box.centerX - 0.5f
        val dy = box.centerY - 0.5f
        return when {
            abs(dx) > 0.14f && dx > 0 -> "Pan slightly right to seat subject on thirds"
            abs(dx) > 0.14f && dx < 0 -> "Pan slightly left to seat subject on thirds"
            abs(dy) > 0.14f && dy > 0 -> "Tilt slightly down for cleaner headroom"
            abs(dy) > 0.14f && dy < 0 -> "Tilt slightly up to balance foreground"
            else -> fallback
        }
    }

    private fun scanWithGemini(frame: Bitmap, currentLens: LensKind, apiKey: String): ScanResult? {
        val maxSide = 768
        val scale = min(1f, maxSide.toFloat() / max(frame.width, frame.height))
        val scaled = Bitmap.createScaledBitmap(
            frame,
            (frame.width * scale).toInt().coerceAtLeast(1),
            (frame.height * scale).toInt().coerceAtLeast(1),
            true
        )
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 76, baos)
        if (scaled != frame) scaled.recycle()
        val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)

        val prompt = """
            You are a professional photography director using a Motorola Edge 50 Ultra camera with lenses:
            - ULTRAWIDE (0.5x, 12mm eq., f/2.0, 122° macro)
            - WIDE (1x, 23mm eq., f/1.6, OV50H main)
            - TELEPHOTO (3x, 72mm eq., f/2.4, 64MP periscope)
            - SELFIE (1x, 21mm eq., f/1.9 PDAF)
            Current lens: ${currentLens.name}.
            Analyze this viewfinder frame and return ONLY raw JSON (no markdown) with keys:
            {
              "left": 0.18, "top": 0.22, "right": 0.80, "bottom": 0.78,
              "lens": "WIDE" | "ULTRAWIDE" | "TELEPHOTO" | "SELFIE",
              "ev": -0.3,
              "aspect": "R4_5" | "R3_4" | "R1_1" | "R9_16",
              "subject": "2-3 word label",
              "rule": "Rule of Thirds" | "Leading Lines" | "Framing" | "Centered Hero",
              "instruction": "concise 8-12 word coaching tip",
              "confidence": 0.88
            }
        """.trimIndent()

        val payload = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().apply {
                put("parts", JSONArray()
                    .put(JSONObject().put("text", prompt))
                    .put(JSONObject().put("inline_data", JSONObject().apply {
                        put("mime_type", "image/jpeg")
                        put("data", b64)
                    }))
                )
            }))
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.2)
                put("response_mime_type", "application/json")
            })
        }

        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent?key=$apiKey")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 6000
            readTimeout = 9000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
        }
        conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }

        if (conn.responseCode !in 200..299) return null
        val respText = conn.inputStream.bufferedReader().use { it.readText() }
        val root = JSONObject(respText)
        val text = root.getJSONArray("candidates")
            .getJSONObject(0)
            .getJSONObject("content")
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")
            .trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        val j = JSONObject(text)
        val box = NormalizedBox(
            j.optDouble("left", 0.18).toFloat(),
            j.optDouble("top", 0.20).toFloat(),
            j.optDouble("right", 0.82).toFloat(),
            j.optDouble("bottom", 0.80).toFloat()
        ).clamped()
        val lens = runCatching { LensKind.valueOf(j.optString("lens", currentLens.name)) }
            .getOrDefault(currentLens)
        val aspect = runCatching { AspectRatioMode.valueOf(j.optString("aspect", "R4_5")) }
            .getOrDefault(AspectRatioMode.R4_5)
        val zoom = when (lens) {
            LensKind.ULTRAWIDE -> 0.5f
            LensKind.TELEPHOTO -> 3.0f
            else -> 1.0f
        }
        return ScanResult(
            targetBox = box,
            recommendedLens = lens,
            recommendedZoomRatio = zoom,
            recommendedEv = j.optDouble("ev", 0.0).toFloat().coerceIn(-2f, 2f),
            recommendedAspect = aspect,
            instruction = j.optString("instruction", "Align subject with frame brackets"),
            subjectLabel = j.optString("subject", "Composition"),
            confidence = j.optDouble("confidence", 0.85).toFloat().coerceIn(0.4f, 0.99f),
            source = ScanSource.GEMINI_AI,
            compositionRule = j.optString("rule", "Rule of Thirds")
        )
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}
