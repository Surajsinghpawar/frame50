package com.framedmoto.camera.vision

import android.graphics.Bitmap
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
 * 1) Advanced offline multi-cue frame detector (ML Kit face/eye-line + Sobel saliency +
 *    leading-lines/symmetry/horizon analysis + scene classification + ctwo lens physics).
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
        currentZoomRatio: Float = 1.0f
    ): ScanResult = withContext(Dispatchers.Default) {
        if (useCloudAi && geminiApiKey.isNotBlank()) {
            val cloud = runCatching {
                scanWithGemini(frame, effectiveLensKind(currentLens, currentZoomRatio), geminiApiKey.trim())
            }.getOrNull()
            if (cloud != null) return@withContext cloud
        }
        scanLiveAdvanced(frame, currentLens, currentZoomRatio) ?: scanOnDevice(frame, currentLens, currentZoomRatio)
    }

    /**
     * Full advanced offline frame scan used both live (throttled) and on AI SCAN button press.
     * Combines fast ML Kit face detection (headroom + eye-line framing) with saliency,
     * leading lines, symmetry, and Motorola Edge 50 Ultra physical lens rules.
     * Returns null when frame is uninitialized (all black).
     */
    suspend fun scanLiveAdvanced(
        frame: Bitmap,
        currentLens: LensKind,
        currentZoomRatio: Float = 1.0f
    ): ScanResult? = withContext(Dispatchers.Default) {
        val faceBoxes = OfflineFrameAi.detectFaceBoxesShared(frame)
        scanOnDeviceInternal(
            frame = frame,
            currentLens = currentLens,
            currentZoomRatio = currentZoomRatio,
            faceBoxes = faceBoxes
        )
    }

    internal fun scanLiveWithFaces(
        frame: Bitmap,
        currentLens: LensKind,
        currentZoomRatio: Float,
        faceBoxes: List<NormalizedBox>,
        isPortraitMode: Boolean = false,
        aiLabels: List<String> = emptyList()
    ): ScanResult? = scanOnDeviceInternal(
        frame = frame,
        currentLens = currentLens,
        currentZoomRatio = currentZoomRatio,
        faceBoxes = faceBoxes,
        isPortraitMode = isPortraitMode,
        aiLabels = aiLabels
    )

    /**
     * Synchronous fast on-device CV scan (saliency + leading lines + symmetry + scene physics).
     */
    fun scanOnDevice(
        frame: Bitmap,
        currentLens: LensKind,
        currentZoomRatio: Float = 1.0f
    ): ScanResult {
        return scanOnDeviceInternal(frame, currentLens, currentZoomRatio, emptyList())
            ?: ScanResult(
                targetBox = NormalizedBox(0.18f, 0.20f, 0.82f, 0.78f),
                recommendedLens = effectiveLensKind(currentLens, currentZoomRatio),
                recommendedZoomRatio = currentZoomRatio,
                recommendedEv = 0f,
                recommendedAspect = AspectRatioMode.R4_5,
                instruction = "Point camera at a subject to frame",
                subjectLabel = "Scanning…",
                confidence = 0.40f,
                source = ScanSource.ON_DEVICE,
                compositionRule = "Rule of Thirds"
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
        isPortraitMode: Boolean = false,
        aiLabels: List<String> = emptyList()
    ): ScanResult? {
        val effLens = effectiveLensKind(currentLens, currentZoomRatio)
        val gw = 48
        val gh = 64
        val small = Bitmap.createScaledBitmap(frame, gw, gh, true)
        val pixels = IntArray(gw * gh)
        small.getPixels(pixels, 0, gw, 0, 0, gw, gh)
        if (small != frame) small.recycle()

        val luma = FloatArray(gw * gh)
        val sat = FloatArray(gw * gh)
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
                sat[idx] = s * (0.35f + 0.65f * maxC)
            }
        }

        val totalPx = (gw * gh).toFloat()
        val meanLuma = totalLuma / totalPx
        // Guard against uninitialized black TextureView frames on cold start
        if (meanLuma < 0.012f && faceBoxes.isEmpty()) return null

        val meanSat = totalSat / totalPx
        val meanTop = topThirdLuma / topCount.coerceAtLeast(1)
        val meanTopWarmth = topWarmth / topCount.coerceAtLeast(1)
        val meanCenter = centerLuma / centerCount.coerceAtLeast(1)
        val meanCenterWarmth = centerWarmth / centerCount.coerceAtLeast(1)
        val meanBottom = bottomThirdLuma / botCount.coerceAtLeast(1)
        val brightRatio = brightPixels / totalPx

        // Sobel gradient magnitude + orientation energy (vertical / horizontal / diagonal leading lines)
        val saliency = FloatArray(gw * gh)
        var totalEnergy = 0f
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
                val mag = sqrt(gx * gx + gy * gy)
                val edge = mag.coerceAtMost(2.5f) / 2.5f
                if (edge > 0.24f) strongEdges++
                if (agx + agy > 0.22f) {
                    val ratio = min(agx, agy) / max(agx, agy).coerceAtLeast(0.001f)
                    when {
                        ratio > 0.45f -> diagEnergy += edge
                        agy > agx -> horizEnergy += edge
                        else -> vertEnergy += edge
                    }
                }
                val contrast = abs(luma[y * gw + x] - meanLuma)
                val centerBias = 1f - 0.22f * (abs(x / gw.toFloat() - 0.5f) + abs(y / gh.toFloat() - 0.5f))
                val valS = (edge * 0.60f + sat[y * gw + x] * 0.25f + contrast * 0.15f) * centerBias
                saliency[y * gw + x] = valS
                totalEnergy += valS
            }
        }
        val edgeDensity = strongEdges / ((gw - 2) * (gh - 2)).toFloat()
        val orientTotal = (horizEnergy + vertEnergy + diagEnergy).coerceAtLeast(0.01f)
        val diagFrac = diagEnergy / orientTotal
        val horizFrac = horizEnergy / orientTotal

        // Left-right mirror symmetry score
        var symDiff = 0f
        for (y in 0 until gh step 2) {
            for (x in 0 until gw / 2) {
                symDiff += abs(luma[y * gw + x] - luma[y * gw + (gw - 1 - x)])
            }
        }
        val symScore = (1f - (symDiff / ((gh / 2) * (gw / 2)).toFloat()) * 2.4f).coerceIn(0f, 1f)

        // Integral image for fast candidate crop scoring
        val integral = FloatArray((gw + 1) * (gh + 1))
        for (y in 1..gh) {
            var rowSum = 0f
            for (x in 1..gw) {
                rowSum += saliency[(y - 1) * gw + (x - 1)]
                integral[y * (gw + 1) + x] = integral[(y - 1) * (gw + 1) + x] + rowSum
            }
        }
        fun boxSum(x0: Int, y0: Int, x1: Int, y1: Int): Float =
            integral[y1 * (gw + 1) + x1] - integral[y0 * (gw + 1) + x1] -
                integral[y1 * (gw + 1) + x0] + integral[y0 * (gw + 1) + x0]

        var bestScore = -1f
        var bestBox = NormalizedBox(0.18f, 0.20f, 0.82f, 0.78f)
        var bestScale = 0.56f
        var bestRule = "Rule of Thirds"

        if (faceBoxes.isNotEmpty()) {
            // Advanced face-aware portrait/group framing (tighter padding on close-ups so box stays clean)
            val minL = faceBoxes.minOf { it.left }
            val minT = faceBoxes.minOf { it.top }
            val maxR = faceBoxes.maxOf { it.right }
            val maxB = faceBoxes.maxOf { it.bottom }
            val fw = maxR - minL
            val fh = maxB - minT
            val isCloseUp = faceBoxes.size == 1 && (fh >= 0.34f || fw >= 0.36f)
            val padX = if (isCloseUp) (fw * 0.22f).coerceIn(0.05f, 0.12f) else (fw * 0.45f).coerceIn(0.08f, 0.20f)
            val padTop = if (isCloseUp) (fh * 0.28f).coerceIn(0.05f, 0.12f) else (fh * 0.55f).coerceIn(0.07f, 0.16f)
            val padBot = if (isCloseUp) (fh * 0.52f).coerceIn(0.10f, 0.22f) else (fh * 1.45f).coerceIn(0.18f, 0.42f)
            bestBox = NormalizedBox(minL - padX, minT - padTop, maxR + padX, maxB + padBot).clamped()
            bestScale = max(bestBox.width, bestBox.height)
            bestScore = 0.90f
            bestRule = when {
                faceBoxes.size >= 2 -> "Group Balance"
                isCloseUp -> "Close-Up Portrait"
                else -> "Eye-Line Thirds"
            }
        } else {
            val scales = floatArrayOf(0.40f, 0.56f, 0.74f)
            val aspectRatios = floatArrayOf(0.8f, 0.75f)
            val gridAspectFactor = (gw.toFloat() / gh.toFloat()) *
                (frame.height.toFloat() / frame.width.toFloat().coerceAtLeast(1f))
            val invGw = 1f / gw
            val invGh = 1f / gh
            val invTotalEnergy = if (totalEnergy > 0.001f) 1f / totalEnergy else 0f

            for (scale in scales) {
                val bw = (gw * scale).toInt().coerceIn(14, gw - 4)
                val halfBw = bw * 0.5f
                val maxX0 = gw - bw - 2
                for (ar in aspectRatios) {
                    val bh = (bw / ar * gridAspectFactor).toInt().coerceIn(16, gh - 4)
                    if (bh >= gh - 2) continue
                    val invArea = 1f / (bw * bh).toFloat()
                    val halfBh = bh * 0.5f
                    val maxY0 = gh - bh - 2
                    for (y0 in 2..maxY0 step 3) {
                        val cy = (y0 + halfBh) * invGh
                        val minThirdY = min(abs(cy - 0.333f), abs(cy - 0.667f))
                        val minGoldY = min(abs(cy - 0.382f), abs(cy - 0.618f))
                        val absCenterY = abs(cy - 0.5f)
                        for (x0 in 2..maxX0 step 3) {
                            val energy = boxSum(x0, y0, x0 + bw, y0 + bh)
                            val density = energy * invArea
                            val coverage = if (invTotalEnergy > 0f) energy * invTotalEnergy else 0.5f
                            val cx = (x0 + halfBw) * invGw
                            val distThird = min(abs(cx - 0.333f), abs(cx - 0.667f)) + minThirdY
                            val distGold = min(abs(cx - 0.382f), abs(cx - 0.618f)) + minGoldY
                            val absCenterX = abs(cx - 0.5f)
                            val distCenter = absCenterX + absCenterY
                            val thirdBonus = (1f - distThird * 1.4f).coerceIn(0f, 1f)
                            val goldBonus = (1f - distGold * 1.5f).coerceIn(0f, 1f)
                            val centerBonus = (1f - distCenter * 1.15f).coerceIn(0f, 1f)
                            val symBonus = if (symScore > 0.72f && absCenterX < 0.09f) 0.16f else 0f

                            val score = density * 0.46f + coverage * 0.28f +
                                max(max(thirdBonus, goldBonus), centerBonus * 0.88f) * 0.26f + symBonus
                            if (score > bestScore) {
                                bestScore = score
                                bestScale = scale
                                bestBox = NormalizedBox(
                                    left = x0 * invGw,
                                    top = y0 * invGh,
                                    right = (x0 + bw) * invGw,
                                    bottom = (y0 + bh) * invGh
                                ).clamped()
                                bestRule = when {
                                    diagFrac > 0.36f -> "Leading Lines"
                                    symScore > 0.76f && absCenterX < 0.10f -> "Symmetry"
                                    horizFrac > 0.46f -> "Horizon Thirds"
                                    goldBonus > thirdBonus -> "Golden Ratio"
                                    thirdBonus > centerBonus -> "Rule of Thirds"
                                    else -> "Centered Hero"
                                }
                            }
                        }
                    }
                }
            }
        }

        // Scene cues (calibrated for Edge 50 Ultra real sensors & NEVER re-suggesting the active lens!)
        val brightSky = meanTop - meanBottom > 0.22f && meanTop > 0.60f
        val backlit = (meanTop - meanCenter > 0.24f && meanTop > 0.62f && meanCenter < 0.48f)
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

        val (recLens, recZoom, subject, tip) = when {
            effLens == LensKind.SELFIE -> Quad(
                LensKind.SELFIE, 1.0f,
                if (faceBoxes.size >= 2) "Group Selfie" else "Portrait Selfie",
                buildTip(bestBox, "Hold slightly above eye level · 21mm PDAF")
            )
            faceBoxes.size >= 2 -> Quad(
                if (effLens == LensKind.TELEPHOTO) LensKind.WIDE else effLens,
                if (effLens == LensKind.TELEPHOTO) 1.0f else currentZoomRatio,
                "Group (${faceBoxes.size})",
                if (effLens == LensKind.TELEPHOTO) "Switch to 1× to fit everyone comfortably"
                else buildTip(bestBox, "Keep heads below top third · Level horizon")
            )
            faceBoxes.size == 1 -> {
                val fh = faceBoxes[0].height
                val eqMm = com.framedmoto.camera.data.Edge50UltraProfile.equivalentFocalMm(currentZoomRatio, effLens.isFront)
                when {
                    effLens == LensKind.ULTRAWIDE -> Quad(
                        LensKind.WIDE, if (isPortraitMode) 3.0f else 1.0f,
                        if (backlit) "Backlit Portrait" else "Portrait",
                        if (isPortraitMode) "Switch to 72mm (3×) for natural face proportions"
                        else "Use 1×/PORTRAIT for natural face proportions"
                    )
                    isPortraitMode && fh < 0.17f && currentZoomRatio < 2.65f -> Quad(
                        LensKind.TELEPHOTO, 3.0f,
                        if (backlit) "Backlit Portrait" else "Portrait",
                        "Subject small at ${eqMm}mm · try 72mm (3× OIS)"
                    )
                    isPortraitMode && fh > 0.52f && currentZoomRatio >= 2.60f -> Quad(
                        LensKind.WIDE, 1.52f,
                        if (backlit) "Backlit Close-Up" else "Close-Up Portrait",
                        "Very tight at ${eqMm}mm · step back or try 35/50mm"
                    )
                    else -> Quad(
                        effLens, currentZoomRatio,
                        when {
                            backlit -> "Backlit Portrait"
                            fh >= 0.34f -> "Close-Up Portrait"
                            else -> "Portrait"
                        },
                        if (backlit) "Tap face to expose · +0.5 EV recommended"
                        else if (fh >= 0.34f) "Good close-up at ${eqMm}mm · Keep eyes sharp"
                        else buildTip(bestBox, "Eyes near top third · ${eqMm}mm portrait")
                    )
                }
            }
            document -> Quad(
                if (effLens == LensKind.ULTRAWIDE) LensKind.WIDE else effLens,
                if (effLens == LensKind.ULTRAWIDE) 1.0f else currentZoomRatio,
                "Document",
                if (effLens == LensKind.ULTRAWIDE) "Use 1× to keep document edges straight"
                else "Keep phone parallel & level with page"
            )
            sunset -> Quad(
                effLens, currentZoomRatio,
                "Sunset",
                "Meter on bright sky (-0.6 EV) to hold rich clouds"
            )
            lowLight -> Quad(
                LensKind.WIDE, 1.0f,
                "Low-Light",
                when (effLens) {
                    LensKind.TELEPHOTO -> "Switch to 1× OV50H (f/1.6 · ISO 25500 vs 1594)"
                    LensKind.ULTRAWIDE -> "Switch to 1× OV50H (OIS + f/1.6) — UW has no OIS"
                    else -> "1× OV50H active · Try NIGHT mode for 6× stack"
                }
            )
            warmFood -> Quad(
                effLens, currentZoomRatio,
                "Food / Close-Up",
                "Tilt 45° or top-down flat lay · Good framing"
            )
            recommendDistantBuildingZoom(aiLabels, bestBox.width, bestBox.height, bestScale, currentLens, currentZoomRatio) != null -> {
                val (zTarget, bTip) = recommendDistantBuildingZoom(
                    aiLabels, bestBox.width, bestBox.height, bestScale, currentLens, currentZoomRatio
                )!!
                Quad(LensKind.TELEPHOTO, zTarget, "Distant Building", bTip)
            }
            bestScale <= 0.44f && effLens != LensKind.TELEPHOTO -> Quad(
                LensKind.TELEPHOTO, 3.0f,
                "Distant Subject",
                "Try 3× (72mm f/2.4 OIS) for tighter framing"
            )
            bestScale <= 0.44f && effLens == LensKind.TELEPHOTO && currentZoomRatio < 4.8f -> Quad(
                LensKind.TELEPHOTO, 6.0f,
                "Distant Subject",
                "Subject still small at 3× · Try 6× (144mm)"
            )
            brightSky && bestBox.width > 0.62f && effLens != LensKind.ULTRAWIDE -> Quad(
                LensKind.ULTRAWIDE, 0.5f,
                "Wide Horizon",
                "Try 0.5× (12mm · 107° FOV) for dramatic sky"
            )
            brightSky && effLens == LensKind.ULTRAWIDE -> Quad(
                LensKind.ULTRAWIDE, currentZoomRatio,
                "Wide Horizon",
                "0.5× active · Level horizon & lower EV for sky"
            )
            else -> Quad(
                effLens, currentZoomRatio,
                when {
                    diagFrac > 0.36f -> "Leading Lines"
                    symScore > 0.76f -> "Symmetric Scene"
                    bestRule == "Rule of Thirds" -> "Off-Center Subject"
                    else -> "Hero Subject"
                },
                buildTip(bestBox, "Aligned on $bestRule · Hold level & shoot")
            )
        }

        val recAspect = when {
            brightSky && recLens == LensKind.ULTRAWIDE -> AspectRatioMode.R3_4
            else -> AspectRatioMode.R4_5
        }

        val conf = if (faceBoxes.isNotEmpty()) 0.92f
        else (0.64f + bestScore.coerceIn(0f, 1f) * 0.28f).coerceIn(0.60f, 0.93f)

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
            abs(dx) > 0.16f && dx > 0 -> "Pan slightly right to balance subject"
            abs(dx) > 0.16f && dx < 0 -> "Pan slightly left to balance subject"
            abs(dy) > 0.15f && dy > 0 -> "Tilt slightly down for cleaner headroom"
            abs(dy) > 0.15f && dy < 0 -> "Tilt slightly up to balance foreground"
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
