package com.framedmoto.camera.vision

import android.graphics.Bitmap
import com.framedmoto.camera.camera.Camera2Controller
import com.framedmoto.camera.data.NormalizedBox
import com.framedmoto.camera.data.TrackingState
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Lightweight real-time viewfinder patch tracker using downscaled luma SAD matching.
 * Supports zero-Bitmap NV21 Y-plane tracking with a reusable buffer (zero GC churn at ~8 Hz).
 */
class SubjectTracker {

    private val gridW = 48
    private val gridH = 64
    private val lumaBuf = FloatArray(gridW * gridH)

    private var templateLuma: FloatArray? = null
    private var tplW = 0
    private var tplH = 0
    private var trackedBox: NormalizedBox? = null
    private var consecutiveLostFrames = 0

    fun reset() {
        templateLuma = null
        trackedBox = null
        tplW = 0
        tplH = 0
        consecutiveLostFrames = 0
    }

    /** Zero-Bitmap lock directly from live YUV/NV21 Y-plane. */
    fun lockFromAnalysis(analysis: Camera2Controller.AnalysisFrame, targetBox: NormalizedBox) {
        fillLumaFromAnalysis(analysis)
        lockFromGrid(targetBox)
    }

    fun lock(frame: Bitmap, targetBox: NormalizedBox) {
        fillLumaFromBitmap(frame)
        lockFromGrid(targetBox)
    }

    /** Zero-Bitmap update directly from live YUV/NV21 Y-plane. */
    fun updateFromAnalysis(analysis: Camera2Controller.AnalysisFrame, isLevel: Boolean): TrackingState? {
        if (templateLuma == null || trackedBox == null) return null
        fillLumaFromAnalysis(analysis)
        return updateFromGrid(isLevel)
    }

    fun update(frame: Bitmap, isLevel: Boolean): TrackingState? {
        if (templateLuma == null || trackedBox == null) return null
        fillLumaFromBitmap(frame)
        return updateFromGrid(isLevel)
    }

    private fun lockFromGrid(targetBox: NormalizedBox) {
        val box = targetBox.clamped()
        val x0 = (box.left * gridW).toInt().coerceIn(0, gridW - 6)
        val y0 = (box.top * gridH).toInt().coerceIn(0, gridH - 6)
        val x1 = (box.right * gridW).toInt().coerceIn(x0 + 6, gridW)
        val y1 = (box.bottom * gridH).toInt().coerceIn(y0 + 6, gridH)

        // Sub-sample inner core (central 60% of box) so background motion doesn't drift lock
        val padX = ((x1 - x0) * 0.2f).toInt()
        val padY = ((y1 - y0) * 0.2f).toInt()
        val cx0 = (x0 + padX).coerceIn(0, gridW - 4)
        val cy0 = (y0 + padY).coerceIn(0, gridH - 4)
        val cx1 = (x1 - padX).coerceIn(cx0 + 4, gridW)
        val cy1 = (y1 - padY).coerceIn(cy0 + 4, gridH)

        tplW = cx1 - cx0
        tplH = cy1 - cy0
        val tpl = FloatArray(tplW * tplH)
        for (y in 0 until tplH) {
            val srcOff = (cy0 + y) * gridW + cx0
            val dstOff = y * tplW
            for (x in 0 until tplW) {
                tpl[dstOff + x] = lumaBuf[srcOff + x]
            }
        }
        templateLuma = tpl
        trackedBox = box
        consecutiveLostFrames = 0
    }

    private fun updateFromGrid(isLevel: Boolean): TrackingState? {
        val tpl = templateLuma ?: return null
        val prev = trackedBox ?: return null

        val curCx = (prev.centerX * gridW).toInt()
        val curCy = (prev.centerY * gridH).toInt()
        val baseX = (curCx - tplW / 2).coerceIn(0, gridW - tplW)
        val baseY = (curCy - tplH / 2).coerceIn(0, gridH - tplH)

        // Search small local window around previous position for speed and stability
        val radius = 6
        var bestX = baseX
        var bestY = baseY
        var bestDiff = Float.MAX_VALUE

        for (dy in -radius..radius step 2) {
            val sy = baseY + dy
            if (sy < 0 || sy + tplH > gridH) continue
            for (dx in -radius..radius step 2) {
                val sx = baseX + dx
                if (sx < 0 || sx + tplW > gridW) continue
                var diff = 0f
                var count = 0
                for (y in 0 until tplH step 2) {
                    val rowOff = (sy + y) * gridW + sx
                    val tOff = y * tplW
                    for (x in 0 until tplW step 2) {
                        diff += abs(lumaBuf[rowOff + x] - tpl[tOff + x])
                        count++
                    }
                }
                val meanDiff = if (count > 0) diff / count else Float.MAX_VALUE
                // Slight prior against sudden jitter jumps
                val distPenalty = (abs(dx) + abs(dy)) * 0.004f
                if (meanDiff + distPenalty < bestDiff) {
                    bestDiff = meanDiff + distPenalty
                    bestX = sx
                    bestY = sy
                }
            }
        }

        val matched = bestDiff < 0.24f
        val newBox = if (matched) {
            consecutiveLostFrames = 0
            val shiftX = (bestX - baseX).toFloat() / gridW
            val shiftY = (bestY - baseY).toFloat() / gridH
            val alpha = 0.35f
            NormalizedBox(
                left = prev.left + shiftX * alpha,
                top = prev.top + shiftY * alpha,
                right = prev.right + shiftX * alpha,
                bottom = prev.bottom + shiftY * alpha
            ).clamped()
        } else {
            consecutiveLostFrames++
            prev
        }

        trackedBox = newBox
        return computeAlignment(newBox, isLevel = isLevel, isLost = consecutiveLostFrames >= 4)
    }

    private fun fillLumaFromAnalysis(analysis: Camera2Controller.AnalysisFrame) {
        val w = analysis.width
        val h = analysis.height
        val ySize = w * h
        if (w <= 0 || h <= 0 || analysis.nv21.size < ySize) {
            lumaBuf.fill(0f)
            return
        }
        val wMax = (w - 1).coerceAtLeast(1)
        val hMax = (h - 1).coerceAtLeast(1)
        val outWDenom = (gridW - 1).coerceAtLeast(1).toFloat()
        val outHDenom = (gridH - 1).coerceAtLeast(1).toFloat()
        val rot = analysis.rotationDeg
        val front = analysis.isFront
        val nv21 = analysis.nv21
        val inv255 = 1f / 255f

        for (py in 0 until gridH) {
            val ny = py / outHDenom
            val rowOff = py * gridW
            for (px in 0 until gridW) {
                val nx = px / outWDenom
                val sxNorm = Camera2Controller.AnalysisFrame.mapUprightToSensorX(nx, ny, rot, front)
                val syNorm = Camera2Controller.AnalysisFrame.mapUprightToSensorY(nx, ny, rot, front)
                val sx = (sxNorm * wMax).toInt().coerceIn(0, wMax)
                val sy = (syNorm * hMax).toInt().coerceIn(0, hMax)
                lumaBuf[rowOff + px] = (nv21[sy * w + sx].toInt() and 0xFF) * inv255
            }
        }
    }

    private fun fillLumaFromBitmap(frame: Bitmap) {
        val small = Bitmap.createScaledBitmap(frame, gridW, gridH, false)
        val px = IntArray(gridW * gridH)
        small.getPixels(px, 0, gridW, 0, 0, gridW, gridH)
        if (small !== frame) small.recycle()
        val inv255 = 1f / 255f
        for (i in px.indices) {
            val c = px[i]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            lumaBuf[i] = (0.299f * r + 0.587f * g + 0.114f * b) * inv255
        }
    }

    companion object {
        /** Pure alignment & nudge calculation exposed for unit testing. */
        fun computeAlignment(box: NormalizedBox, isLevel: Boolean, isLost: Boolean = false): TrackingState {
            val deltaX = box.centerX - 0.5f
            val deltaY = box.centerY - 0.5f
            val offset = hypot(deltaX.toDouble(), deltaY.toDouble()).toFloat()
            val posScore = (1f - offset * 2.8f).coerceIn(0f, 1f)
            val levelBonus = if (isLevel) 0.12f else 0f
            val score = if (isLost) 0f else (posScore * 0.88f + levelBonus).coerceIn(0f, 1f)
            val aligned = !isLost && offset < 0.085f && isLevel

            val nudge = when {
                isLost -> "SUBJECT LOST — RE-SCAN"
                aligned -> "ALIGNED · SHOOT"
                !isLevel && offset < 0.10f -> "LEVEL HORIZON"
                abs(deltaX) > abs(deltaY) && deltaX > 0.07f -> "MOVE RIGHT →"
                abs(deltaX) > abs(deltaY) && deltaX < -0.07f -> "← MOVE LEFT"
                deltaY > 0.07f -> "TILT DOWN ↓"
                deltaY < -0.07f -> "↑ TILT UP"
                else -> "HOLD STEADY"
            }

            return TrackingState(
                activeBox = box,
                alignmentScore = score,
                isAligned = aligned,
                nudgeText = nudge,
                deltaX = deltaX,
                deltaY = deltaY,
                isLevel = isLevel
            )
        }
    }
}
