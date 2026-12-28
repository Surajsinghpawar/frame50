package com.framedmoto.camera.vision

import android.graphics.Bitmap
import android.graphics.Color
import com.framedmoto.camera.data.NormalizedBox
import com.framedmoto.camera.data.TrackingState
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Lightweight real-time viewfinder patch tracker using downscaled luma SAD matching.
 * Keeps the scanned/user-drawn composition box locked onto the subject as the camera moves,
 * and signals alignment + horizon level so the shutter lights up when ready.
 */
class SubjectTracker {

    private val gridW = 48
    private val gridH = 64

    private var templateLuma: FloatArray? = null
    private var tplW = 0
    private var tplH = 0
    private var trackedBox: NormalizedBox? = null

    fun reset() {
        templateLuma = null
        trackedBox = null
        tplW = 0
        tplH = 0
    }

    fun lock(frame: Bitmap, targetBox: NormalizedBox) {
        val box = targetBox.clamped()
        val luma = toLumaGrid(frame)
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
            for (x in 0 until tplW) {
                tpl[y * tplW + x] = luma[(cy0 + y) * gridW + (cx0 + x)]
            }
        }
        templateLuma = tpl
        trackedBox = box
    }

    fun update(frame: Bitmap, isLevel: Boolean): TrackingState? {
        val tpl = templateLuma ?: return null
        val prev = trackedBox ?: return null
        val luma = toLumaGrid(frame)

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
                        diff += abs(luma[rowOff + x] - tpl[tOff + x])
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

        // Smooth box update when match confidence is solid
        val newBox = if (bestDiff < 0.24f) {
            val shiftX = (bestX - baseX).toFloat() / gridW
            val shiftY = (bestY - baseY).toFloat() / gridH
            val alpha = 0.35f
            NormalizedBox(
                left = prev.left + shiftX * alpha,
                top = prev.top + shiftY * alpha,
                right = prev.right + shiftX * alpha,
                bottom = prev.bottom + shiftY * alpha
            ).clamped()
        } else prev

        trackedBox = newBox

        val deltaX = newBox.centerX - 0.5f
        val deltaY = newBox.centerY - 0.5f
        val offset = hypot(deltaX.toDouble(), deltaY.toDouble()).toFloat()
        val posScore = (1f - offset * 2.8f).coerceIn(0f, 1f)
        val levelBonus = if (isLevel) 0.12f else 0f
        val score = (posScore * 0.88f + levelBonus).coerceIn(0f, 1f)
        val aligned = offset < 0.085f && isLevel

        val nudge = when {
            aligned -> "ALIGNED · SHOOT"
            !isLevel && offset < 0.10f -> "LEVEL HORIZON"
            abs(deltaX) > abs(deltaY) && deltaX > 0.07f -> "MOVE RIGHT →"
            abs(deltaX) > abs(deltaY) && deltaX < -0.07f -> "← MOVE LEFT"
            deltaY > 0.07f -> "TILT DOWN ↓"
            deltaY < -0.07f -> "↑ TILT UP"
            else -> "HOLD STEADY"
        }

        return TrackingState(
            activeBox = newBox,
            alignmentScore = score,
            isAligned = aligned,
            nudgeText = nudge,
            deltaX = deltaX,
            deltaY = deltaY,
            isLevel = isLevel
        )
    }

    private fun toLumaGrid(frame: Bitmap): FloatArray {
        val small = Bitmap.createScaledBitmap(frame, gridW, gridH, false)
        val px = IntArray(gridW * gridH)
        small.getPixels(px, 0, gridW, 0, 0, gridW, gridH)
        if (small != frame) small.recycle()
        val out = FloatArray(gridW * gridH)
        for (i in px.indices) {
            val c = px[i]
            out[i] = (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f
        }
        return out
    }
}
