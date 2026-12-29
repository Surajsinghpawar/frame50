package com.framedmoto.camera.vision

import android.graphics.Bitmap
import android.util.Base64
import com.framedmoto.camera.data.AspectRatioMode
import com.framedmoto.camera.data.CaptureMode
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
 * 1) Universal multi-cue foreground object detector + ML Kit face/object boxes +
 *    distant-building 3x/6x zoom + smart framing/zoom guidance calibrated for
 *    Motorola Edge 50 Ultra (0.5x 12mm UW, 1x 23mm OV50H, 3x 72mm Periscope,
 *    Portrait 24/35/50/72/85/100mm, Front 21mm).
 * 2) Optional cloud Gemini Vision call (BYO API key in Settings) with automatic offline fallback.
 */
object CompositionScanner {

    fun effectiveLensKind(currentLens: LensKind, currentZoomRatio: Float): LensKind {
        if (currentLens.isFront) return LensKind.SELFIE
        return when {
            currentZoomRatio <= 0.68f -> LensKind.ULTRAWIDE
            currentZoomRatio >= 2.60f -> LensKind.TELEPHOTO
            else -> LensKind.WIDE
        }
    }

    suspend fun scan(
        frame: Bitmap,
        currentLens: LensKind,
        useCloudAi: Boolean,
        geminiApiKey: String,
        currentZoomRatio: Float = 1.0f,
        captureMode: CaptureMode = CaptureMode.PHOTO,
        minZoom: Float = 0.5f,
        maxZoom: Float = 10.0f
    ): ScanResult = withContext(Dispatchers.Default) {
        if (useCloudAi && geminiApiKey.isNotBlank()) {
            val cloud = runCatching {
                scanWithGemini(frame, effectiveLensKind(currentLens, currentZoomRatio), geminiApiKey.trim())
            }.getOrNull()
            if (cloud != null) return@withContext cloud
        }
        scanLiveAdvanced(frame, currentLens, currentZoomRatio, captureMode, minZoom, maxZoom)
            ?: scanOnDevice(frame, currentLens, currentZoomRatio, captureMode, minZoom, maxZoom)
    }

    /**
     * Full advanced offline frame scan used both live and on AI SCAN button press.
     * Uses shared singleton ML Kit face detection + UniversalObjectDetector.
     * Returns null when frame is uninitialized (all black).
     */
    suspend fun scanLiveAdvanced(
        frame: Bitmap,
        currentLens: LensKind,
        currentZoomRatio: Float = 1.0f,
        captureMode: CaptureMode = CaptureMode.PHOTO,
        minZoom: Float = 0.5f,
        maxZoom: Float = 10.0f
    ): ScanResult? = withContext(Dispatchers.Default) {
        val faceBoxes = OfflineFrameAi.detectFaceBoxesShared(frame)
        scanOnDeviceInternal(
            frame = frame,
            currentLens = currentLens,
            currentZoomRatio = currentZoomRatio,
            faceBoxes = faceBoxes,
            detectedObject = null,
            captureMode = captureMode,
            isPortraitMode = captureMode == CaptureMode.PORTRAIT,
            aiLabels = emptyList(),
            minZoom = minZoom,
            maxZoom = maxZoom
        )
    }

    internal fun scanLiveWithFaces(
        frame: Bitmap,
        currentLens: LensKind,
        currentZoomRatio: Float,
        faceBoxes: List<NormalizedBox>,
        isPortraitMode: Boolean = false,
        aiLabels: List<String> = emptyList(),
        detectedObject: UniversalObjectDetector.CandidateObject? = null,
        captureMode: CaptureMode = if (isPortraitMode) CaptureMode.PORTRAIT else CaptureMode.PHOTO,
        minZoom: Float = 0.5f,
        maxZoom: Float = 10.0f
    ): ScanResult? = scanOnDeviceInternal(
        frame = frame,
        currentLens = currentLens,
        currentZoomRatio = currentZoomRatio,
        faceBoxes = faceBoxes,
        detectedObject = detectedObject,
        captureMode = captureMode,
        isPortraitMode = isPortraitMode,
        aiLabels = aiLabels,
        minZoom = minZoom,
        maxZoom = maxZoom
    )

    /**
     * Synchronous fast on-device CV scan (universal object segmentation + scene physics + zoom advice).
     */
    fun scanOnDevice(
        frame: Bitmap,
        currentLens: LensKind,
        currentZoomRatio: Float = 1.0f,
        captureMode: CaptureMode = CaptureMode.PHOTO,
        minZoom: Float = 0.5f,
        maxZoom: Float = 10.0f
    ): ScanResult {
        return scanOnDeviceInternal(
            frame = frame,
            currentLens = currentLens,
            currentZoomRatio = currentZoomRatio,
            faceBoxes = emptyList(),
            detectedObject = null,
            captureMode = captureMode,
            isPortraitMode = captureMode == CaptureMode.PORTRAIT,
            aiLabels = emptyList(),
            minZoom = minZoom,
            maxZoom = maxZoom
        ) ?: ScanResult(
            targetBox = NormalizedBox(0.24f, 0.24f, 0.76f, 0.76f),
            recommendedLens = effectiveLensKind(currentLens, currentZoomRatio),
            recommendedZoomRatio = currentZoomRatio,
            recommendedEv = 0f,
            recommendedAspect = AspectRatioMode.R4_5,
            instruction = "Point camera at a subject to frame",
            subjectLabel = "Scanning…",
            confidence = 0.40f,
            source = ScanSource.ON_DEVICE,
            compositionRule = "Centered Hero",
            framingAction = "SCANNING"
        )
    }

    private val BUILDING_KEYWORDS = setOf(
        "building", "architecture", "tower", "skyscraper", "house", "home",
        "castle", "monument", "bridge", "temple", "church", "cathedral",
        "mosque", "lighthouse", "palace", "facade", "dome", "arch", "apartment", "landmark"
    )

    /**
     * Pure helper (unit-testable on JVM) that determines whether a distant building/landmark
     * should prompt zooming to 3× (72mm optical periscope) or 6× (144mm crop-zoom).
     */
    fun recommendDistantBuildingZoom(
        aiLabels: List<String>,
        bestBoxWidth: Float,
        bestBoxHeight: Float,
        bestScale: Float,
        currentLens: LensKind,
        currentZoomRatio: Float
    ): Pair<Float, String>? {
        if (currentLens.isFront) return null
        val isBuilding = aiLabels.any { lbl ->
            val low = lbl.lowercase()
            BUILDING_KEYWORDS.any { low.contains(it) }
        }
        if (!isBuilding) return null
        val effLens = effectiveLensKind(currentLens, currentZoomRatio)
        val isCompact = bestScale <= 0.56f || (bestBoxWidth < 0.62f && bestBoxHeight < 0.62f)
        if (!isCompact) return null
        return when {
            effLens == LensKind.ULTRAWIDE || (effLens == LensKind.WIDE && currentZoomRatio < 2.4f) ->
                3.0f to "Distant building · Try 3× (72mm f/2.4 OIS) to isolate it"
            effLens == LensKind.TELEPHOTO && currentZoomRatio < 4.8f && bestScale <= 0.44f ->
                6.0f to "Building still far · Try 6× (144mm) for tighter framing"
            else -> null
        }
    }

    private fun scanOnDeviceInternal(
        frame: Bitmap,
        currentLens: LensKind,
        currentZoomRatio: Float,
        faceBoxes: List<NormalizedBox>,
        detectedObject: UniversalObjectDetector.CandidateObject?,
        captureMode: CaptureMode,
        isPortraitMode: Boolean,
        aiLabels: List<String>,
        minZoom: Float,
        maxZoom: Float
    ): ScanResult? {
        val effLens = effectiveLensKind(currentLens, currentZoomRatio)

        // 1) Fast scene metrics (color, exposure, horizon/leading lines, symmetry)
        val gw = 48
        val gh = (48f * frame.height.coerceAtLeast(1) / frame.width.coerceAtLeast(1)).toInt().coerceIn(32, 72)
        val small = Bitmap.createScaledBitmap(frame, gw, gh, true)
        val pixels = IntArray(gw * gh)
        try {
            small.getPixels(pixels, 0, gw, 0, 0, gw, gh)
        } finally {
            if (small !== frame && !small.isRecycled) small.recycle()
        }

        val luma = FloatArray(gw * gh)
        var totalLuma = 0f
        var totalSat = 0f
        var topThirdLuma = 0f
        var topWarmth = 0f
        var centerLuma = 0f
        var centerWarmth = 0f
        var bottomThirdLuma = 0f
        var brightPixels = 0
        var centerCount = 0
        var topCount = 0
        var botCount = 0
        val inv255 = 1f / 255f
        val topLim = gh / 3
        val botLim = (gh * 2) / 3
        val cxMin = gw / 4
        val cxMax = (gw * 3) / 4
        val cyMin = gh / 4
        val cyMax = (gh * 3) / 4

        for (y in 0 until gh) {
            val rowOff = y * gw
            val inTop = y < topLim
            val inBot = y >= botLim
            val inCenterY = y in cyMin..cyMax
            for (x in 0 until gw) {
                val idx = rowOff + x
                val p = pixels[idx]
                val r = ((p ushr 16) and 0xFF) * inv255
                val g = ((p ushr 8) and 0xFF) * inv255
                val b = (p and 0xFF) * inv255
                val l = 0.299f * r + 0.587f * g + 0.114f * b
                luma[idx] = l
                totalLuma += l
                if (l > 0.78f) brightPixels++
                if (inTop) {
                    topThirdLuma += l
                    topWarmth += (r - b)
                    topCount++
                }
                if (inBot) {
                    bottomThirdLuma += l
                    botCount++
                }
                if (inCenterY && x in cxMin..cxMax) {
                    centerLuma += l
                    centerWarmth += (r - b)
                    centerCount++
                }
                val maxC = max(r, max(g, b))
                val minC = min(r, min(g, b))
                val s = if (maxC > 0f) (maxC - minC) / maxC else 0f
                totalSat += s
            }
        }

        val totalPx = (gw * gh).toFloat()
        val meanLuma = totalLuma / totalPx
        if (meanLuma < 0.012f && faceBoxes.isEmpty() && detectedObject == null) return null

        val meanSat = totalSat / totalPx
        val meanTop = topThirdLuma / topCount.coerceAtLeast(1)
        val meanTopWarmth = topWarmth / topCount.coerceAtLeast(1)
        val meanCenter = centerLuma / centerCount.coerceAtLeast(1)
        val meanCenterWarmth = centerWarmth / centerCount.coerceAtLeast(1)
        val meanBottom = bottomThirdLuma / botCount.coerceAtLeast(1)
        val brightRatio = brightPixels / totalPx

        var horizEnergy = 0f
        var vertEnergy = 0f
        var diagEnergy = 0f
        var strongEdges = 0
        for (y in 1 until gh - 1) {
            for (x in 1 until gw - 1) {
                val gx = -luma[(y - 1) * gw + (x - 1)] + luma[(y - 1) * gw + (x + 1)] -
                    2f * luma[y * gw + (x - 1)] + 2f * luma[y * gw + (x + 1)] -
                    luma[(y + 1) * gw + (x - 1)] + luma[(y + 1) * gw + (x + 1)]
                val gy = -luma[(y - 1) * gw + (x - 1)] - 2f * luma[(y - 1) * gw + x] - luma[(y - 1) * gw + (x + 1)] +
                    luma[(y + 1) * gw + (x - 1)] + 2f * luma[(y + 1) * gw + x] + luma[(y + 1) * gw + (x + 1)]
                val agx = abs(gx)
                val agy = abs(gy)
                val edge = sqrt(gx * gx + gy * gy).coerceAtMost(2.5f) / 2.5f
                if (edge > 0.24f) strongEdges++
                if (agx + agy > 0.22f) {
                    val ratio = min(agx, agy) / max(agx, agy).coerceAtLeast(0.001f)
                    when {
                        ratio > 0.45f -> diagEnergy += edge
                        agy > agx -> horizEnergy += edge
                        else -> vertEnergy += edge
                    }
                }
            }
        }
        val edgeDensity = strongEdges / ((gw - 2) * (gh - 2)).toFloat().coerceAtLeast(1f)
        val orientTotal = (horizEnergy + vertEnergy + diagEnergy).coerceAtLeast(0.01f)
        val diagFrac = diagEnergy / orientTotal
        val horizFrac = horizEnergy / orientTotal

        var symDiff = 0f
        for (y in 0 until gh step 2) {
            for (x in 0 until gw / 2) {
                symDiff += abs(luma[y * gw + x] - luma[y * gw + (gw - 1 - x)])
            }
        }
        val symScore = (1f - (symDiff / ((gh / 2) * (gw / 2)).toFloat().coerceAtLeast(1f)) * 2.4f).coerceIn(0f, 1f)

        // 2) Universal Hero Object Bounding Box (Face -> ML Kit Object -> Multi-Cue Lab Foreground)
        var detectedByModel = false
        val subjectBox: NormalizedBox
        val focusPeakX: Float
        val focusPeakY: Float
        val detectionConf: Float

        if (faceBoxes.isNotEmpty()) {
            detectedByModel = true
            val minL = faceBoxes.minOf { it.left }
            val minT = faceBoxes.minOf { it.top }
            val maxR = faceBoxes.maxOf { it.right }
            val maxB = faceBoxes.maxOf { it.bottom }
            val fw = maxR - minL
            val fh = maxB - minT
            val isCloseUp = faceBoxes.size == 1 && (fh >= 0.34f || fw >= 0.36f)
            val padX = if (isCloseUp) (fw * 0.22f).coerceIn(0.05f, 0.12f) else (fw * 0.42f).coerceIn(0.06f, 0.18f)
            val padTop = if (isCloseUp) (fh * 0.28f).coerceIn(0.05f, 0.12f) else (fh * 0.50f).coerceIn(0.06f, 0.15f)
            val padBot = if (isCloseUp) (fh * 0.52f).coerceIn(0.10f, 0.22f) else (fh * 1.15f).coerceIn(0.14f, 0.34f)
            subjectBox = NormalizedBox(minL - padX, minT - padTop, maxR + padX, maxB + padBot).clamped()
            val primary = faceBoxes.maxByOrNull { it.width * it.height }
            focusPeakX = primary?.centerX ?: subjectBox.centerX
            focusPeakY = primary?.let { it.top + it.height * 0.38f } ?: subjectBox.centerY
            detectionConf = 0.92f
        } else if (detectedObject != null) {
            detectedByModel = true
            subjectBox = detectedObject.box.clamped()
            focusPeakX = subjectBox.centerX
            focusPeakY = subjectBox.centerY
            detectionConf = detectedObject.confidence.coerceIn(0.60f, 0.95f)
        } else {
            val detW = 96
            val detH = (96f * frame.height.coerceAtLeast(1) / frame.width.coerceAtLeast(1)).toInt().coerceIn(54, 144)
            val detBmp = Bitmap.createScaledBitmap(frame, detW, detH, true)
            val detPx = IntArray(detW * detH)
            try {
                detBmp.getPixels(detPx, 0, detW, 0, 0, detW, detH)
            } finally {
                if (detBmp !== frame && !detBmp.isRecycled) detBmp.recycle()
            }

            val region = UniversalObjectDetector.detectFromArgb(detPx, detW, detH)
            if (region != null) {
                subjectBox = region.box
                focusPeakX = region.peakX
                focusPeakY = region.peakY
                detectionConf = region.confidence
            } else {
                subjectBox = NormalizedBox(0.24f, 0.24f, 0.76f, 0.76f)
                focusPeakX = 0.5f
                focusPeakY = 0.5f
                detectionConf = 0.55f
            }
        }

        // 3) Scene classification cues
        val brightSky = meanTop - meanBottom > 0.22f && meanTop > 0.60f
        val backlit = meanTop - meanCenter > 0.24f && meanTop > 0.62f && meanCenter < 0.48f
        val sunset = meanTopWarmth > 0.20f && meanTop in 0.28f..0.82f && meanSat > 0.28f && meanTop > meanBottom * 1.08f
        val document = meanSat < 0.13f && brightRatio > 0.42f && edgeDensity > 0.14f && faceBoxes.isEmpty()
        val warmFood = meanCenterWarmth > 0.16f && meanSat > 0.38f && meanCenter > 0.35f && faceBoxes.isEmpty() && !brightSky
        val lowLight = meanLuma < 0.26f

        val recommendedEv = when {
            backlit -> 0.5f
            brightSky -> -0.6f
            meanLuma > 0.74f -> -0.3f
            lowLight -> 0.3f
            else -> 0.0f
        }

        val effectiveMode = if (isPortraitMode) CaptureMode.PORTRAIT else captureMode
        val bestScale = max(subjectBox.width, subjectBox.height)
        val buildingZoom = if (faceBoxes.isEmpty() && !lowLight) {
            recommendDistantBuildingZoom(
                aiLabels = aiLabels,
                bestBoxWidth = subjectBox.width,
                bestBoxHeight = subjectBox.height,
                bestScale = bestScale,
                currentLens = effLens,
                currentZoomRatio = currentZoomRatio
            )
        } else null

        val fallbackLabel = when {
            effLens == LensKind.SELFIE -> if (faceBoxes.size >= 2) "Group Selfie" else "Portrait Selfie"
            faceBoxes.size >= 2 -> "Group (${faceBoxes.size})"
            faceBoxes.size == 1 -> when {
                backlit && faceBoxes[0].height >= 0.34f -> "Backlit Close-Up"
                backlit -> "Backlit Portrait"
                faceBoxes[0].height >= 0.34f -> "Close-Up Portrait"
                else -> "Portrait"
            }
            document -> "Document"
            sunset -> "Sunset"
            lowLight -> "Low-Light"
            buildingZoom != null -> "Distant Building"
            !detectedObject?.label.isNullOrBlank() -> detectedObject!!.label!!
            warmFood -> "Close-Up"
            brightSky -> "Horizon"
            diagFrac > 0.38f -> "Leading Lines"
            symScore > 0.76f -> "Symmetry"
            else -> "Subject"
        }

        // 4) Smart Framing & Zoom Recommendation (works for ALL objects, Portrait 24–100mm, & 3×/6× buildings!)
        val advice = UniversalObjectDetector.computeFramingAdvice(
            subjectBox = subjectBox,
            currentLens = effLens,
            currentZoomRatio = currentZoomRatio,
            captureMode = effectiveMode,
            hasFace = faceBoxes.isNotEmpty(),
            faceCount = faceBoxes.size,
            isLowLight = lowLight,
            isDocument = document,
            isBrightSky = brightSky,
            isSunset = sunset,
            diagFrac = diagFrac,
            horizFrac = horizFrac,
            symScore = symScore,
            subjectLabel = fallbackLabel,
            minZoom = minZoom,
            maxZoom = maxZoom
        )

        val finalLens: LensKind
        val finalZoom: Float
        val finalZoomHint: String?
        val finalAction: String
        val finalTip: String
        val finalIdealBox: NormalizedBox

        if (buildingZoom != null && effectiveMode != CaptureMode.PORTRAIT) {
            finalLens = LensKind.TELEPHOTO
            finalZoom = buildingZoom.first.coerceIn(minZoom, maxZoom)
            finalZoomHint = UniversalObjectDetector.formatZoomHint(finalZoom, effectiveMode, false)
            finalAction = "ZOOM IN → $finalZoomHint"
            finalTip = buildingZoom.second
            val scale = (currentZoomRatio / finalZoom).coerceIn(0.24f, 0.85f)
            val hw = (scale * 0.5f).coerceIn(0.14f, 0.44f)
            val hh = (scale * 0.5f).coerceIn(0.14f, 0.44f)
            val icx = subjectBox.centerX.coerceIn(hw + 0.02f, 0.98f - hw)
            val icy = subjectBox.centerY.coerceIn(hh + 0.02f, 0.98f - hh)
            finalIdealBox = NormalizedBox(icx - hw, icy - hh, icx + hw, icy + hh).clamped()
        } else {
            finalLens = advice.recommendedLens
            finalZoom = advice.recommendedZoomRatio
            finalZoomHint = advice.zoomHintLabel
            finalAction = advice.framingAction
            finalTip = if (backlit && faceBoxes.size == 1) {
                "Tap face to expose · +0.5 EV recommended"
            } else {
                advice.instruction
            }
            finalIdealBox = advice.idealBox
        }

        val recAspect = when {
            brightSky && finalLens == LensKind.ULTRAWIDE -> AspectRatioMode.R3_4
            else -> AspectRatioMode.R4_5
        }

        return ScanResult(
            targetBox = subjectBox,
            recommendedLens = finalLens,
            recommendedZoomRatio = finalZoom,
            recommendedEv = recommendedEv,
            recommendedAspect = recAspect,
            instruction = finalTip,
            subjectLabel = fallbackLabel,
            confidence = detectionConf,
            source = ScanSource.ON_DEVICE,
            compositionRule = advice.compositionRule,
            focusX = focusPeakX.coerceIn(0.05f, 0.95f),
            focusY = focusPeakY.coerceIn(0.05f, 0.95f),
            idealBox = finalIdealBox,
            panDeltaX = advice.panDeltaX,
            panDeltaY = advice.panDeltaY,
            zoomHintLabel = finalZoomHint,
            framingAction = finalAction,
            detectedByObjectModel = detectedByModel
        )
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
        try {
            scaled.compress(Bitmap.CompressFormat.JPEG, 76, baos)
        } finally {
            if (scaled !== frame && !scaled.isRecycled) scaled.recycle()
        }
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
              "zoom": 1.0,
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
        val respText = try {
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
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
        val defaultZoom = when (lens) {
            LensKind.ULTRAWIDE -> 0.5f
            LensKind.TELEPHOTO -> 3.0f
            else -> 1.0f
        }
        val zoom = j.optDouble("zoom", defaultZoom.toDouble()).toFloat().coerceIn(0.5f, 10.0f)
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
            compositionRule = j.optString("rule", "Rule of Thirds"),
            focusX = box.centerX,
            focusY = box.centerY,
            idealBox = box,
            zoomHintLabel = UniversalObjectDetector.formatZoomHint(zoom, CaptureMode.PHOTO, lens.isFront),
            detectedByObjectModel = true
        )
    }
}
