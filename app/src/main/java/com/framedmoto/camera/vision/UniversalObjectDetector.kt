package com.framedmoto.camera.vision

import com.framedmoto.camera.data.CaptureMode
import com.framedmoto.camera.data.LensKind
import com.framedmoto.camera.data.NormalizedBox
import com.framedmoto.camera.data.PortraitFocalLength
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Pure-Kotlin universal object saliency detector and framing/zoom recommendation engine.
 *
 * Works across ALL object categories (achromatic/white/black/gray/colorful — mugs, laptops,
 * phones, bottles, food, flowers, pets, furniture, vehicles, buildings, etc.) without
 * relying on color saturation alone or pushing centered subjects into corners.
 */
object UniversalObjectDetector {

    data class DetectedRegion(
        val box: NormalizedBox,
        val peakX: Float,
        val peakY: Float,
        val confidence: Float,
        val isEdgeClipped: Boolean,
        val componentCount: Int
    )

    data class CandidateObject(
        val box: NormalizedBox,
        val label: String? = null,
        val confidence: Float = 0.6f
    )

    data class FramingAdvice(
        val idealBox: NormalizedBox,
        val recommendedLens: LensKind,
        val recommendedZoomRatio: Float,
        val zoomHintLabel: String?,
        val needsZoomChange: Boolean,
        val panDeltaX: Float,
        val panDeltaY: Float,
        val compositionRule: String,
        val framingAction: String,
        val instruction: String,
        val isWellFramed: Boolean
    )

    private data class BorderCluster(
        var sumL: Float,
        var sumA: Float,
        var sumB: Float,
        var count: Int
    )

    private data class Component(
        val score: Float,
        val minX: Int,
        val minY: Int,
        val maxX: Int,
        val maxY: Int,
        val areaFrac: Float,
        val peakX: Float,
        val peakY: Float,
        val meanFg: Float,
        val borderTouchFrac: Float
    )

    /**
     * Detects the hero foreground object in an ARGB pixel buffer using:
     * 1) CIE Lab color distance from dominant 4-border background clusters (rejects tiny edge specks)
     * 2) Global perceptual uniqueness (handles textured/multi-tone backgrounds)
     * 3) Border-clutter-adaptive Sobel structure (prevents busy foliage/carpet from stealing focus)
     * 4) Un-prioritized adaptive threshold + 4-connected component extraction (preserves true full bounds
     *    even for huge close-up objects, so zoom-out triggers accurately)
     * 5) Nearby satellite merge (keeps handles/petals/caps attached while ignoring corner distractors)
     */
    fun detectFromArgb(argb: IntArray, width: Int, height: Int): DetectedRegion? {
        if (width < 8 || height < 8 || argb.size < width * height) return null

        val gw = 64
        val gh = (64f * height / width.toFloat()).toInt().coerceIn(36, 96)
        val n = gw * gh

        val lArr = FloatArray(n)
        val aArr = FloatArray(n)
        val bArr = FloatArray(n)
        val luma = FloatArray(n)

        var sumL = 0f
        var sumA = 0f
        var sumB = 0f
        var sumLuma = 0f

        for (y in 0 until gh) {
            val sy0 = (y * height) / gh
            val sy1 = max(sy0 + 1, ((y + 1) * height) / gh).coerceAtMost(height)
            for (x in 0 until gw) {
                val sx0 = (x * width) / gw
                val sx1 = max(sx0 + 1, ((x + 1) * width) / gw).coerceAtMost(width)
                var rs = 0
                var gs = 0
                var bs = 0
                var cnt = 0
                // Sample up to 2x2 grid inside each cell for speed & anti-aliasing
                val stepY = max(1, (sy1 - sy0) / 2)
                val stepX = max(1, (sx1 - sx0) / 2)
                var sy = sy0
                while (sy < sy1) {
                    val rowOff = sy * width
                    var sx = sx0
                    while (sx < sx1) {
                        val c = argb[rowOff + sx]
                        rs += (c ushr 16) and 0xFF
                        gs += (c ushr 8) and 0xFF
                        bs += c and 0xFF
                        cnt++
                        sx += stepX
                    }
                    sy += stepY
                }
                val inv = 1f / (cnt.coerceAtLeast(1) * 255f)
                val r = rs * inv
                val g = gs * inv
                val b = bs * inv
                val idx = y * gw + x
                val lv = 0.299f * r + 0.587f * g + 0.114f * b
                luma[idx] = lv
                sumLuma += lv

                val rl = srgbToLinear(r)
                val gl = srgbToLinear(g)
                val bl = srgbToLinear(b)
                val xX = labF((0.4124f * rl + 0.3576f * gl + 0.1805f * bl) / 0.95047f)
                val yY = labF((0.2126f * rl + 0.7152f * gl + 0.0722f * bl) / 1.00000f)
                val zZ = labF((0.0193f * rl + 0.1192f * gl + 0.9505f * bl) / 1.08883f)
                val ll = 116f * yY - 16f
                val aa = 500f * (xX - yY)
                val bb = 200f * (yY - zZ)
                lArr[idx] = ll
                aArr[idx] = aa
                bArr[idx] = bb
                sumL += ll
                sumA += aa
                sumB += bb
            }
        }

        val meanLuma = sumLuma / n
        if (meanLuma < 0.012f) return null

        val meanL = sumL / n
        val meanA = sumA / n
        val meanB = sumB / n

        // 1) Dominant background clusters from outer 3-cell border ring
        val clusters = ArrayList<BorderCluster>(16)
        var borderTotal = 0
        for (y in 0 until gh) {
            for (x in 0 until gw) {
                if (x >= 3 && x < gw - 3 && y >= 3 && y < gh - 3) continue
                val idx = y * gw + x
                val lp = lArr[idx]
                val ap = aArr[idx]
                val bp = bArr[idx]
                borderTotal++
                var bestCi = -1
                var bestD = Float.MAX_VALUE
                for (ci in clusters.indices) {
                    val cl = clusters[ci]
                    val invC = 1f / cl.count
                    val dl = lp - cl.sumL * invC
                    val da = ap - cl.sumA * invC
                    val db = bp - cl.sumB * invC
                    val d = sqrt(dl * dl + da * da + db * db)
                    if (d < 20f && d < bestD) {
                        bestD = d
                        bestCi = ci
                    }
                }
                if (bestCi >= 0) {
                    clusters[bestCi].sumL += lp
                    clusters[bestCi].sumA += ap
                    clusters[bestCi].sumB += bp
                    clusters[bestCi].count++
                } else if (clusters.size < 16) {
                    clusters.add(BorderCluster(lp, ap, bp, 1))
                }
            }
        }

        val minClusterCount = max(4, (borderTotal * 0.06f).toInt())
        val domClusters = clusters
            .filter { it.count >= minClusterCount }
            .sortedByDescending { it.count }
            .take(5)
            .map { cl ->
                val invC = 1f / cl.count
                floatArrayOf(cl.sumL * invC, cl.sumA * invC, cl.sumB * invC)
            }
            .ifEmpty {
                listOf(floatArrayOf(meanL, meanA, meanB))
            }

        // 2) Per-pixel background distance, global uniqueness, and Sobel edge magnitude
        val bgDist = FloatArray(n)
        val uniq = FloatArray(n)
        val edge = FloatArray(n)
        var borderEdgeSum = 0f
        var borderEdgeCnt = 0

        for (y in 0 until gh) {
            val row = y * gw
            for (x in 0 until gw) {
                val idx = row + x
                val lp = lArr[idx]
                val ap = aArr[idx]
                val bp = bArr[idx]

                var minD = Float.MAX_VALUE
                for (cl in domClusters) {
                    val dl = lp - cl[0]
                    val da = ap - cl[1]
                    val db = bp - cl[2]
                    val d = sqrt(dl * dl + da * da + db * db)
                    if (d < minD) minD = d
                }
                bgDist[idx] = minD

                val ul = lp - meanL
                val ua = ap - meanA
                val ub = bp - meanB
                uniq[idx] = sqrt(ul * ul + ua * ua + ub * ub)

                if (x in 1 until gw - 1 && y in 1 until gh - 1) {
                    val gx = -luma[idx - gw - 1] + luma[idx - gw + 1] -
                        2f * luma[idx - 1] + 2f * luma[idx + 1] -
                        luma[idx + gw - 1] + luma[idx + gw + 1]
                    val gy = -luma[idx - gw - 1] - 2f * luma[idx - gw] - luma[idx - gw + 1] +
                        luma[idx + gw - 1] + 2f * luma[idx + gw] + luma[idx + gw + 1]
                    val e = (sqrt(gx * gx + gy * gy).coerceAtMost(2.0f)) * 0.5f
                    edge[idx] = e
                    if (x < 5 || x >= gw - 5 || y < 5 || y >= gh - 5) {
                        borderEdgeSum += e
                        borderEdgeCnt++
                    }
                }
            }
        }

        val sortedBg = bgDist.copyOf().also { it.sort() }
        val sortedUq = uniq.copyOf().also { it.sort() }
        val maxBg = max(24f, sortedBg[(n * 0.98f).toInt().coerceIn(0, n - 1)])
        val maxUq = max(18f, sortedUq[(n * 0.98f).toInt().coerceIn(0, n - 1)])

        // Damp edge contribution when border itself is heavily textured (foliage/grass/carpet)
        val borderClutter = borderEdgeSum / borderEdgeCnt.coerceAtLeast(1)
        val edgeWeight = (0.24f - borderClutter * 0.65f).coerceIn(0.08f, 0.24f)
        val bgWeight = 0.58f
        val uqWeight = 1f - bgWeight - edgeWeight

        val rawFg = FloatArray(n)
        for (i in 0 until n) {
            val bd = (bgDist[i] / maxBg).coerceIn(0f, 1f)
            val uq = (uniq[i] / maxUq).coerceIn(0f, 1f)
            rawFg[i] = bgWeight * bd + uqWeight * uq + edgeWeight * edge[i]
        }

        // 3) Separable 5-tap smoothing so petals/handles/limbs fuse into solid object regions
        val tmp = FloatArray(n)
        val fg = FloatArray(n)
        for (y in 0 until gh) {
            val row = y * gw
            for (x in 0 until gw) {
                var s = 0f
                var c = 0
                val xStart = max(0, x - 2)
                val xEnd = min(gw - 1, x + 2)
                for (xx in xStart..xEnd) {
                    s += rawFg[row + xx]
                    c++
                }
                tmp[row + x] = s / c
            }
        }
        for (y in 0 until gh) {
            val yStart = max(0, y - 2)
            val yEnd = min(gh - 1, y + 2)
            for (x in 0 until gw) {
                var s = 0f
                var c = 0
                for (yy in yStart..yEnd) {
                    s += tmp[yy * gw + x]
                    c++
                }
                fg[y * gw + x] = s / c
            }
        }

        val sortedFg = fg.copyOf().also { it.sort() }
        val p50 = sortedFg[n / 2]
        val p95 = sortedFg[(n * 0.95f).toInt().coerceIn(0, n - 1)]
        if (p95 - p50 < 0.08f) return null

        var fgSum = 0f
        for (v in fg) fgSum += v
        val fgMean = fgSum / n
        var varSum = 0f
        for (v in fg) {
            val d = v - fgMean
            varSum += d * d
        }
        val fgStd = sqrt(varSum / n)
        // Threshold on un-prioritized fg map so large close-up objects keep true outer bounds
        val thresh = max(fgMean + 0.62f * fgStd, p50 + 0.44f * (p95 - p50)).coerceIn(0.24f, 0.72f)

        // 4) 4-connected component extraction via preallocated BFS queue
        val visited = BooleanArray(n)
        val qx = IntArray(n)
        val qy = IntArray(n)
        val components = ArrayList<Component>()

        for (sy in 0 until gh) {
            for (sx in 0 until gw) {
                val si = sy * gw + sx
                if (visited[si] || fg[si] < thresh) continue

                var head = 0
                var tail = 0
                qx[tail] = sx
                qy[tail] = sy
                tail++
                visited[si] = true

                var minX = sx
                var maxX = sx
                var minY = sy
                var maxY = sy
                var area = 0
                var sumVal = 0f
                var borderTouch = 0
                var bestFocus = -1f
                var peakX = sx
                var peakY = sy

                while (head < tail) {
                    val cx = qx[head]
                    val cy = qy[head]
                    head++
                    val ci = cy * gw + cx
                    val fv = fg[ci]
                    area++
                    sumVal += fv

                    val focusProxy = fv * 0.6f + edge[ci] * 0.4f
                    if (focusProxy > bestFocus) {
                        bestFocus = focusProxy
                        peakX = cx
                        peakY = cy
                    }

                    if (cx <= 1 || cx >= gw - 2 || cy <= 1 || cy >= gh - 2) {
                        borderTouch++
                    }
                    if (cx < minX) minX = cx
                    if (cx > maxX) maxX = cx
                    if (cy < minY) minY = cy
                    if (cy > maxY) maxY = cy

                    // 4-neighbors
                    if (cx > 0) {
                        val ni = ci - 1
                        if (!visited[ni] && fg[ni] >= thresh) {
                            visited[ni] = true; qx[tail] = cx - 1; qy[tail] = cy; tail++
                        }
                    }
                    if (cx + 1 < gw) {
                        val ni = ci + 1
                        if (!visited[ni] && fg[ni] >= thresh) {
                            visited[ni] = true; qx[tail] = cx + 1; qy[tail] = cy; tail++
                        }
                    }
                    if (cy > 0) {
                        val ni = ci - gw
                        if (!visited[ni] && fg[ni] >= thresh) {
                            visited[ni] = true; qx[tail] = cx; qy[tail] = cy - 1; tail++
                        }
                    }
                    if (cy + 1 < gh) {
                        val ni = ci + gw
                        if (!visited[ni] && fg[ni] >= thresh) {
                            visited[ni] = true; qx[tail] = cx; qy[tail] = cy + 1; tail++
                        }
                    }
                }

                val areaFrac = area.toFloat() / n
                if (areaFrac < 0.012f) continue

                val meanFg = sumVal / area
                val ccx = (minX + maxX + 1) * 0.5f / gw
                val ccy = (minY + maxY + 1) * 0.5f / gh
                val centerAff = (1f - hypot(ccx - 0.5f, ccy - 0.5f) * 1.22f).coerceIn(0f, 1f)
                val bTouchFrac = borderTouch.toFloat() / area.coerceAtLeast(1)
                // Strongly penalize tiny edge-clipped distractors while keeping genuine full-frame hero subjects
                val edgePen = if (areaFrac < 0.25f) bTouchFrac * 0.52f else bTouchFrac * 0.10f
                val score = meanFg * areaFrac.toDouble().pow(0.38).toFloat() *
                    (0.42f + 0.58f * centerAff) * (1f - edgePen)

                components.add(
                    Component(
                        score = score,
                        minX = minX,
                        minY = minY,
                        maxX = maxX,
                        maxY = maxY,
                        areaFrac = areaFrac,
                        peakX = peakX.toFloat() / gw,
                        peakY = peakY.toFloat() / gh,
                        meanFg = meanFg,
                        borderTouchFrac = bTouchFrac
                    )
                )
            }
        }

        if (components.isEmpty()) return null
        val sorted = components.sortedByDescending { it.score }
        val winner = sorted.first()

        var uMinX = winner.minX.toFloat() / gw
        var uMinY = winner.minY.toFloat() / gh
        var uMaxX = (winner.maxX + 1).toFloat() / gw
        var uMaxY = (winner.maxY + 1).toFloat() / gh

        // 5) Merge tightly adjacent high-saliency fragments (e.g., separated petals / mug handle)
        for (i in 1 until sorted.size) {
            val cand = sorted[i]
            if (cand.score < winner.score * 0.35f) continue
            if (cand.borderTouchFrac > 0.25f && cand.areaFrac < 0.12f) continue
            val cMinX = cand.minX.toFloat() / gw
            val cMinY = cand.minY.toFloat() / gh
            val cMaxX = (cand.maxX + 1).toFloat() / gw
            val cMaxY = (cand.maxY + 1).toFloat() / gh
            val gapX = max(0f, max(cMinX - uMaxX, uMinX - cMaxX))
            val gapY = max(0f, max(cMinY - uMaxY, uMinY - cMaxY))
            if (gapX <= 0.08f && gapY <= 0.08f) {
                uMinX = min(uMinX, cMinX)
                uMinY = min(uMinY, cMinY)
                uMaxX = max(uMaxX, cMaxX)
                uMaxY = max(uMaxY, cMaxY)
            }
        }

        val rawW = (uMaxX - uMinX).coerceAtLeast(0.06f)
        val rawH = (uMaxY - uMinY).coerceAtLeast(0.06f)
        val isClipped = uMinX <= 0.03f || uMaxX >= 0.97f || uMinY <= 0.03f || uMaxY >= 0.97f
        val padX = (rawW * 0.07f).coerceIn(0.015f, 0.045f)
        val padY = (rawH * 0.07f).coerceIn(0.015f, 0.045f)
        val finalBox = NormalizedBox(
            left = (uMinX - padX).coerceIn(0.02f, 0.90f),
            top = (uMinY - padY).coerceIn(0.02f, 0.90f),
            right = (uMaxX + padX).coerceIn(0.10f, 0.98f),
            bottom = (uMaxY + padY).coerceIn(0.10f, 0.98f)
        ).clamped()

        val contrastStrength = ((p95 - p50) / 0.55f).coerceIn(0f, 1f)
        val conf = (0.48f + contrastStrength * 0.28f + winner.meanFg * 0.20f).coerceIn(0.45f, 0.92f)

        return DetectedRegion(
            box = finalBox,
            peakX = winner.peakX.coerceIn(0.08f, 0.92f),
            peakY = winner.peakY.coerceIn(0.08f, 0.92f),
            confidence = conf,
            isEdgeClipped = isClipped,
            componentCount = components.size
        )
    }

    /**
     * Picks the best hero object bounding box from ML Kit Object Detection candidates,
     * rejecting giant full-frame wall/background boxes and tiny edge specks.
     * Priority #1: if [preferredPoint] (user tap) is provided, pick the object containing
     * or closest to that tapped point first.
     */
    fun pickBestObjectCandidate(
        candidates: List<CandidateObject>,
        preferredPoint: Pair<Float, Float>? = null
    ): CandidateObject? {
        if (candidates.isEmpty()) return null
        val filtered = candidates.filter { c ->
            val area = c.box.width * c.box.height
            area in 0.018f..0.90f
        }.ifEmpty {
            // Fall back to keeping slightly oversized detections only if nothing cleaner exists
            candidates.filter { it.box.width * it.box.height >= 0.015f }
        }
        if (filtered.isEmpty()) return null

        if (preferredPoint != null) {
            val (tx, ty) = preferredPoint
            val containing = filtered.filter { tx in it.box.left..it.box.right && ty in it.box.top..it.box.bottom }
            if (containing.isNotEmpty()) {
                return containing.minByOrNull { it.box.width * it.box.height } // tightest box at tap!
            }
            val nearest = filtered.minByOrNull { hypot(it.box.centerX - tx, it.box.centerY - ty) }
            if (nearest != null && hypot(nearest.box.centerX - tx, nearest.box.centerY - ty) <= 0.22f) {
                return nearest
            }
        }

        return filtered.maxByOrNull { c ->
            val area = c.box.width * c.box.height
            val centerAff = (1f - hypot(c.box.centerX - 0.5f, c.box.centerY - 0.5f) * 1.25f).coerceIn(0f, 1f)
            val touchesFarCorner = (c.box.left <= 0.02f || c.box.right >= 0.98f) &&
                (c.box.top <= 0.02f || c.box.bottom >= 0.98f) && area < 0.20f
            val cornerPenalty = if (touchesFarCorner) 0.55f else 1.0f
            val labelBonus = if (!c.label.isNullOrBlank()) 1.10f else 1.0f
            val hugePenalty = if (area > 0.78f) 0.78f else 1.0f
            c.confidence.coerceIn(0.35f, 1f) *
                area.toDouble().pow(0.36).toFloat() *
                (0.45f + 0.55f * centerAff) *
                cornerPenalty * labelBonus * hugePenalty
        }
    }

    fun iou(a: NormalizedBox, b: NormalizedBox): Float {
        val ix0 = max(a.left, b.left)
        val iy0 = max(a.top, b.top)
        val ix1 = min(a.right, b.right)
        val iy1 = min(a.bottom, b.bottom)
        val iw = (ix1 - ix0).coerceAtLeast(0f)
        val ih = (iy1 - iy0).coerceAtLeast(0f)
        val inter = iw * ih
        if (inter <= 0f) return 0f
        val union = (a.width * a.height + b.width * b.height - inter).coerceAtLeast(1e-5f)
        return inter / union
    }

    /**
     * Single source of truth for whether a lens switch OR zoom adjustment chip should be shown/applied.
     */
    fun needsLensOrZoomSwitch(
        currentLens: LensKind,
        currentZoomRatio: Float,
        recommendedLens: LensKind,
        recommendedZoomRatio: Float
    ): Boolean {
        if (currentLens.isFront != recommendedLens.isFront) return true
        if (currentLens.isFront) return false
        val safeCur = currentZoomRatio.coerceAtLeast(0.4f)
        val relDiff = abs(recommendedZoomRatio - safeCur) / safeCur
        return relDiff >= 0.17f
    }

    fun formatZoomHint(zoomRatio: Float, captureMode: CaptureMode, isFront: Boolean): String {
        if (isFront) return String.format(Locale.US, "%.1f×", zoomRatio)
        if (captureMode == CaptureMode.PORTRAIT) {
            val nearest = nearestPortraitFocal(zoomRatio)
            if (abs(nearest.zoomRatio - zoomRatio) / nearest.zoomRatio < 0.12f) {
                return nearest.label
            }
        }
        return when {
            zoomRatio <= 0.58f -> "0.5× · 12mm"
            abs(zoomRatio - 1.0f) < 0.12f -> "1× · 23mm"
            abs(zoomRatio - 1.52f) < 0.14f -> "1.5× · 35mm"
            abs(zoomRatio - 2.0f) < 0.16f -> "2× · 46mm"
            abs(zoomRatio - 2.17f) < 0.14f -> "2.2× · 50mm"
            abs(zoomRatio - 3.0f) < 0.22f -> "3× · 72mm"
            abs(zoomRatio - 3.70f) < 0.25f -> "3.7× · 85mm"
            abs(zoomRatio - 4.35f) < 0.25f -> "4.4× · 100mm"
            abs(zoomRatio - 5.0f) < 0.35f -> "5× · 115mm"
            abs(zoomRatio - 6.0f) < 0.40f -> "6× · 144mm"
            else -> String.format(Locale.US, "%.1f× · %dmm", zoomRatio, (23f * zoomRatio).toInt())
        }
    }

    fun nearestPortraitFocal(zoomRatio: Float): PortraitFocalLength =
        PortraitFocalLength.entries.minByOrNull { abs(it.zoomRatio - zoomRatio) } ?: PortraitFocalLength.MM50

    /**
     * Computes exact framing guide (ideal ghost box, pan/tilt vector, zoom suggestion,
     * composition rule, and human-friendly coaching tip) for ANY detected object in ANY mode.
     */
    fun computeFramingAdvice(
        subjectBox: NormalizedBox,
        currentLens: LensKind,
        currentZoomRatio: Float,
        captureMode: CaptureMode,
        hasFace: Boolean,
        faceCount: Int,
        isLowLight: Boolean,
        isDocument: Boolean,
        isBrightSky: Boolean,
        isSunset: Boolean,
        diagFrac: Float,
        horizFrac: Float,
        symScore: Float,
        subjectLabel: String,
        minZoom: Float = 0.5f,
        maxZoom: Float = 10.0f
    ): FramingAdvice {
        val effLens = CompositionScanner.effectiveLensKind(currentLens, currentZoomRatio)
        val safeCurZoom = currentZoomRatio.coerceIn(minZoom.coerceAtLeast(0.5f), maxZoom.coerceAtLeast(1.0f))
        val fill = max(subjectBox.width, subjectBox.height)
        val area = subjectBox.width * subjectBox.height
        val isClipped = subjectBox.left <= 0.03f || subjectBox.right >= 0.97f ||
            subjectBox.top <= 0.03f || subjectBox.bottom >= 0.97f
        val niceSubject = subjectLabel.ifBlank { "Subject" }

        // 1) Decide recommended zoom ratio & lens (supports Portrait 24/35/50/85mm + Photo 0.5x–6x!)
        var recLens = effLens
        var recZoom = safeCurZoom
        var zoomReason: String? = null // "in" or "out" or "lowlight" or "group" or "uw"

        if (effLens == LensKind.SELFIE) {
            recLens = LensKind.SELFIE
            recZoom = 1.0f
        } else if (isLowLight && effLens != LensKind.WIDE) {
            recLens = LensKind.WIDE
            recZoom = 1.0f
            zoomReason = "lowlight"
        } else if (hasFace && faceCount >= 2 && safeCurZoom > 1.8f) {
            recLens = LensKind.WIDE
            recZoom = 1.0f
            zoomReason = "group"
        } else if (hasFace && faceCount == 1 && effLens == LensKind.ULTRAWIDE) {
            recLens = LensKind.WIDE
            recZoom = if (captureMode == CaptureMode.PORTRAIT) PortraitFocalLength.MM50.zoomRatio else 1.5f
            zoomReason = "in"
        } else if (isDocument && effLens == LensKind.ULTRAWIDE) {
            recLens = LensKind.WIDE
            recZoom = 1.0f
            zoomReason = "doc"
        } else if (isBrightSky && !hasFace && !isClipped && fill > 0.72f && effLens != LensKind.ULTRAWIDE && !isLowLight && captureMode != CaptureMode.PORTRAIT) {
            recLens = LensKind.ULTRAWIDE
            recZoom = 0.5f.coerceAtLeast(minZoom)
            zoomReason = "uw"
        } else if (!isSunset && !isBrightSky) {
            val tooTight = if (hasFace) {
                subjectBox.height > 0.76f || (isClipped && subjectBox.height > 0.62f)
            } else {
                fill > 0.79f || area > 0.58f || (isClipped && fill > 0.68f)
            }
            val tooSmall = if (hasFace) {
                subjectBox.height < 0.24f && area < 0.08f
            } else {
                fill < 0.34f && area < 0.11f
            }

            if (tooTight && safeCurZoom > minZoom + 0.12f) {
                val desired = safeCurZoom * (if (hasFace) 0.58f else 0.62f) / max(fill, 0.74f)
                val snapped = snapZoomDown(safeCurZoom, desired, captureMode, minZoom, isLowLight)
                if (snapped < safeCurZoom - 0.10f) {
                    recZoom = snapped
                    recLens = CompositionScanner.effectiveLensKind(LensKind.WIDE, snapped)
                    zoomReason = "out"
                }
            } else if (tooSmall && safeCurZoom < maxZoom - 0.15f) {
                val targetFill = if (hasFace) 0.44f else 0.56f
                val desired = safeCurZoom * (targetFill / max(fill, 0.14f))
                val cap = if (isLowLight) min(maxZoom, 2.2f) else min(maxZoom, 6.0f)
                val snapped = snapZoomUp(safeCurZoom, desired.coerceAtMost(cap), captureMode, cap, isLowLight)
                if (snapped > safeCurZoom + 0.12f) {
                    recZoom = snapped
                    recLens = CompositionScanner.effectiveLensKind(LensKind.WIDE, snapped)
                    zoomReason = "in"
                }
            }
        }

        val needsZoomChange = needsLensOrZoomSwitch(effLens, safeCurZoom, recLens, recZoom)
        val zoomHint = if (needsZoomChange) formatZoomHint(recZoom, captureMode, effLens.isFront) else null

        // 2) Choose natural framing anchor (don't blindly shove centered objects into corners!)
        val cx = subjectBox.centerX
        val cy = subjectBox.centerY
        val targetCenterX: Float
        val targetCenterY: Float
        val rule: String

        when {
            hasFace && faceCount >= 2 -> {
                targetCenterX = 0.5f
                targetCenterY = 0.44f
                rule = "Group Balance"
            }
            hasFace -> {
                targetCenterX = if (abs(cx - 0.5f) <= 0.14f) 0.5f else if (cx < 0.5f) 0.382f else 0.618f
                targetCenterY = 0.42f // keeps eye-line near upper third with comfortable headroom
                rule = "Eye-Line Thirds"
            }
            isDocument -> {
                targetCenterX = 0.5f
                targetCenterY = 0.5f
                rule = "Flat-Lay Center"
            }
            symScore > 0.76f && abs(cx - 0.5f) < 0.16f -> {
                targetCenterX = 0.5f
                targetCenterY = if (cy in 0.35f..0.60f) cy else 0.47f
                rule = "Symmetry"
            }
            abs(cx - 0.5f) <= 0.14f && abs(cy - 0.46f) <= 0.14f -> {
                targetCenterX = 0.5f
                targetCenterY = 0.46f
                rule = when {
                    diagFrac > 0.38f -> "Leading Lines"
                    horizFrac > 0.48f -> "Horizon Thirds"
                    fill >= 0.62f -> "Close-Up Hero"
                    else -> "Centered Hero"
                }
            }
            else -> {
                // Snap off-center subject to the NEAREST pleasing golden/thirds intersection
                val anchorsX = floatArrayOf(0.382f, 0.50f, 0.618f)
                val anchorsY = floatArrayOf(0.382f, 0.50f, 0.618f)
                var bestAx = 0.5f
                var bestAy = 0.5f
                var bestDist = Float.MAX_VALUE
                for (ay in anchorsY) {
                    for (ax in anchorsX) {
                        val d = hypot(cx - ax, cy - ay)
                        if (d < bestDist) {
                            bestDist = d
                            bestAx = ax
                            bestAy = ay
                        }
                    }
                }
                targetCenterX = bestAx
                targetCenterY = bestAy
                rule = when {
                    diagFrac > 0.38f -> "Leading Lines"
                    horizFrac > 0.48f -> "Horizon Thirds"
                    abs(bestAx - 0.5f) > 0.05f -> "Golden Ratio"
                    else -> "Centered Hero"
                }
            }
        }

        val rawDx = cx - targetCenterX
        val rawDy = cy - targetCenterY
        val deadzone = 0.085f
        val panDx = if (abs(rawDx) > deadzone) rawDx else 0f
        val panDy = if (abs(rawDy) > deadzone) rawDy else 0f

        // 3) Compute ideal ghost target rectangle to visually show HOW to frame on the viewfinder
        val idealBox: NormalizedBox = when {
            needsZoomChange && zoomReason == "in" -> {
                // Show exact zoom-crop preview centered on the subject so user sees what zoomed frame looks like
                val scale = (safeCurZoom / recZoom).coerceIn(0.30f, 0.85f)
                val hw = (scale * 0.5f).coerceIn(0.14f, 0.44f)
                val hh = (scale * 0.5f).coerceIn(0.14f, 0.44f)
                val icx = cx.coerceIn(hw + 0.02f, 0.98f - hw)
                val icy = cy.coerceIn(hh + 0.02f, 0.98f - hh)
                NormalizedBox(icx - hw, icy - hh, icx + hw, icy + hh).clamped()
            }
            needsZoomChange && zoomReason == "out" -> {
                // Show inner ideal target size where subject will comfortably sit once zoomed out
                val shrink = (recZoom / safeCurZoom).coerceIn(0.45f, 0.82f)
                val hw = (subjectBox.width * shrink * 0.5f).coerceIn(0.16f, 0.38f)
                val hh = (subjectBox.height * shrink * 0.5f).coerceIn(0.16f, 0.38f)
                NormalizedBox(0.5f - hw, 0.48f - hh, 0.5f + hw, 0.48f + hh).clamped()
            }
            else -> {
                val hw = (subjectBox.width * 0.5f).coerceIn(0.12f, 0.44f)
                val hh = (subjectBox.height * 0.5f).coerceIn(0.12f, 0.44f)
                NormalizedBox(
                    targetCenterX - hw,
                    targetCenterY - hh,
                    targetCenterX + hw,
                    targetCenterY + hh
                ).clamped()
            }
        }

        val isWellFramed = !needsZoomChange && panDx == 0f && panDy == 0f && !isClipped

        val action = when {
            zoomReason == "lowlight" && needsZoomChange -> "LOW LIGHT → 1×"
            zoomReason == "group" && needsZoomChange -> "FIT GROUP → $zoomHint"
            zoomReason == "uw" && needsZoomChange -> "WIDE → $zoomHint"
            zoomReason == "out" && needsZoomChange -> "ZOOM OUT → $zoomHint"
            zoomReason == "in" && needsZoomChange -> "ZOOM IN → $zoomHint"
            isClipped -> "STEP BACK"
            abs(panDx) >= abs(panDy) && panDx > 0f -> "PAN RIGHT →"
            abs(panDx) >= abs(panDy) && panDx < 0f -> "← PAN LEFT"
            panDy > 0f -> "TILT DOWN ↓"
            panDy < 0f -> "TILT UP ↑"
            else -> "FRAMED · READY"
        }

        val tip = when {
            zoomReason == "lowlight" && needsZoomChange ->
                "Low light · Switch to 1× OV50H (f/1.6 OIS) for cleaner shot"
            zoomReason == "group" && needsZoomChange ->
                "Switch to $zoomHint to fit everyone comfortably"
            zoomReason == "doc" && needsZoomChange ->
                "Switch to 1× to keep $niceSubject edges straight"
            zoomReason == "uw" && needsZoomChange ->
                "Try $zoomHint for dramatic wide horizon"
            zoomReason == "out" && needsZoomChange ->
                "$niceSubject too tight — zoom out to $zoomHint for breathing room"
            zoomReason == "in" && needsZoomChange ->
                "$niceSubject is small — zoom in to $zoomHint for tighter frame"
            isClipped ->
                "$niceSubject touches edge — step back slightly"
            abs(panDx) >= abs(panDy) && panDx > 0f ->
                "Move camera right to balance $niceSubject on $rule"
            abs(panDx) >= abs(panDy) && panDx < 0f ->
                "Move camera left to balance $niceSubject on $rule"
            panDy > 0f ->
                "Tilt slightly down for cleaner framing on $niceSubject"
            panDy < 0f ->
                "Tilt slightly up to give $niceSubject headroom"
            isSunset ->
                "Balanced $niceSubject · Meter bright sky (-0.6 EV)"
            isDocument ->
                "Keep phone parallel & level with page"
            else ->
                "Great framing on $niceSubject ($rule) · Hold steady"
        }

        return FramingAdvice(
            idealBox = idealBox,
            recommendedLens = recLens,
            recommendedZoomRatio = recZoom,
            zoomHintLabel = zoomHint,
            needsZoomChange = needsZoomChange,
            panDeltaX = panDx,
            panDeltaY = panDy,
            compositionRule = rule,
            framingAction = action,
            instruction = tip,
            isWellFramed = isWellFramed
        )
    }

    private fun snapZoomDown(
        currentZoom: Float,
        desiredZoom: Float,
        captureMode: CaptureMode,
        minZoom: Float,
        isLowLight: Boolean
    ): Float {
        val stops = if (captureMode == CaptureMode.PORTRAIT) {
            listOf(1.0f, 1.52f, 2.17f, 3.0f, 3.70f, 4.35f)
        } else if (isLowLight) {
            listOf(1.0f, 1.5f, 2.0f)
        } else {
            listOf(0.5f, 1.0f, 1.5f, 2.0f, 3.0f, 5.0f)
        }.filter { it >= minZoom - 0.01f && it < currentZoom * 0.86f }

        if (stops.isEmpty()) return currentZoom
        return stops.minByOrNull { abs(it - desiredZoom) } ?: stops.last()
    }

    private fun snapZoomUp(
        currentZoom: Float,
        desiredZoom: Float,
        captureMode: CaptureMode,
        maxZoom: Float,
        isLowLight: Boolean
    ): Float {
        val stops = if (captureMode == CaptureMode.PORTRAIT) {
            listOf(1.0f, 1.52f, 2.17f, 3.0f, 3.70f, 4.35f)
        } else if (isLowLight) {
            listOf(1.0f, 1.5f, 2.0f)
        } else {
            listOf(1.0f, 1.5f, 2.0f, 3.0f, 5.0f, 6.0f)
        }.filter { it <= maxZoom + 0.01f && it > currentZoom * 1.18f }

        if (stops.isEmpty()) return currentZoom
        return stops.minByOrNull { abs(it - desiredZoom) } ?: stops.first()
    }

    private fun srgbToLinear(c: Float): Float =
        if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).toDouble().pow(2.4).toFloat()

    private fun labF(t: Float): Float =
        if (t > 0.008856f) Math.cbrt(t.toDouble()).toFloat() else 7.787f * t + 16f / 116f
}
