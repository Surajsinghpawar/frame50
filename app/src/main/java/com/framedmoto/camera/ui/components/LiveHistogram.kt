package com.framedmoto.camera.ui.components

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.framedmoto.camera.ui.theme.FrameColors
import kotlin.math.abs
import kotlin.math.max

data class HistogramData(
    val luma: FloatArray,
    val r: FloatArray,
    val g: FloatArray,
    val b: FloatArray,
    val highlightClipPct: Float,
    val shadowClipPct: Float
)

data class ProTelemetrySample(
    val histogram: HistogramData? = null,
    val peakingBitmap: Bitmap? = null
)

object ProAnalyzer {

    private const val BINS = 64

    fun computeHistogram(frame: Bitmap): HistogramData {
        val w = frame.width
        val h = frame.height
        val px = IntArray(w * h)
        frame.getPixels(px, 0, w, 0, 0, w, h)

        val lHist = IntArray(BINS)
        val rHist = IntArray(BINS)
        val gHist = IntArray(BINS)
        val bHist = IntArray(BINS)
        var hiClip = 0
        var loClip = 0

        for (c in px) {
            val rv = (c shr 16) and 0xFF
            val gv = (c shr 8) and 0xFF
            val bv = c and 0xFF
            val lum = ((rv * 77 + gv * 150 + bv * 29) shr 8).coerceIn(0, 255)
            lHist[lum shr 2]++
            rHist[rv shr 2]++
            gHist[gv shr 2]++
            bHist[bv shr 2]++
            if (lum >= 248) hiClip++
            if (lum <= 6) loClip++
        }

        val maxVal = max(
            1,
            max(
                lHist.maxOrNull() ?: 1,
                max(rHist.maxOrNull() ?: 1, max(gHist.maxOrNull() ?: 1, bHist.maxOrNull() ?: 1))
            )
        ).toFloat()

        val n = px.size.coerceAtLeast(1).toFloat()
        return HistogramData(
            luma = FloatArray(BINS) { (lHist[it] / maxVal).coerceIn(0f, 1f) },
            r = FloatArray(BINS) { (rHist[it] / maxVal).coerceIn(0f, 1f) },
            g = FloatArray(BINS) { (gHist[it] / maxVal).coerceIn(0f, 1f) },
            b = FloatArray(BINS) { (bHist[it] / maxVal).coerceIn(0f, 1f) },
            highlightClipPct = (hiClip / n) * 100f,
            shadowClipPct = (loClip / n) * 100f
        )
    }

    /**
     * Generates a transparent overlay highlighting crisp in-focus edges in glowing Mint
     * using fast integer Sobel gradients (ideal for 2.5cm UW Macro & 25cm Telemacro!).
     */
    fun computeFocusPeakingOverlay(frame: Bitmap, threshold: Int = 88): Bitmap {
        val w = frame.width
        val h = frame.height
        val src = IntArray(w * h)
        frame.getPixels(src, 0, w, 0, 0, w, h)

        val luma = IntArray(w * h) { i ->
            val c = src[i]
            val rv = (c shr 16) and 0xFF
            val gv = (c shr 8) and 0xFF
            val bv = c and 0xFF
            (rv * 77 + gv * 150 + bv * 29) shr 8
        }

        val out = IntArray(w * h)
        val mintHigh = Color.argb(235, 72, 255, 168)
        val mintMid = Color.argb(145, 72, 255, 168)

        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val i = row + x
                val gx = -luma[i - w - 1] + luma[i - w + 1] -
                    2 * luma[i - 1] + 2 * luma[i + 1] -
                    luma[i + w - 1] + luma[i + w + 1]
                val gy = -luma[i - w - 1] - 2 * luma[i - w] - luma[i - w + 1] +
                    luma[i + w - 1] + 2 * luma[i + w] + luma[i + w + 1]
                val mag = abs(gx) + abs(gy)
                if (mag > threshold * 2) {
                    out[i] = mintHigh
                } else if (mag > threshold) {
                    out[i] = mintMid
                }
            }
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(out, 0, w, 0, 0, w, h)
        }
    }
}

@Composable
fun LiveHistogramCard(
    data: HistogramData,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .width(126.dp)
            .background(FrameColors.OverlayDark, RoundedCornerShape(8.dp))
            .border(1.dp, FrameColors.Border, RoundedCornerShape(8.dp))
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
        ) {
            val w = size.width
            val h = size.height
            val n = data.luma.size
            if (n < 2) return@Canvas
            val dx = w / (n - 1)

            // Quarter zone reference lines
            drawLine(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.12f), Offset(w * 0.25f, 0f), Offset(w * 0.25f, h), 1f)
            drawLine(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.12f), Offset(w * 0.50f, 0f), Offset(w * 0.50f, h), 1f)
            drawLine(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.12f), Offset(w * 0.75f, 0f), Offset(w * 0.75f, h), 1f)

            fun drawChannel(arr: FloatArray, color: androidx.compose.ui.graphics.Color, fill: Boolean) {
                val p = Path()
                p.moveTo(0f, h)
                for (i in 0 until n) {
                    p.lineTo(i * dx, h - arr[i] * h)
                }
                if (fill) {
                    p.lineTo(w, h)
                    p.close()
                    drawPath(p, color = color.copy(alpha = 0.28f), style = Fill)
                } else {
                    drawPath(p, color = color.copy(alpha = 0.72f), style = Stroke(width = 1.6f))
                }
            }

            drawChannel(data.r, androidx.compose.ui.graphics.Color(0xFFFF6B6B), fill = false)
            drawChannel(data.g, androidx.compose.ui.graphics.Color(0xFF69DB7C), fill = false)
            drawChannel(data.b, androidx.compose.ui.graphics.Color(0xFF74C0FC), fill = false)
            drawChannel(data.luma, FrameColors.Cream, fill = true)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val clipWarn = data.highlightClipPct >= 3f
            Text(
                if (clipWarn) "CLIP ${data.highlightClipPct.toInt()}%" else "HIST",
                color = if (clipWarn) FrameColors.Amber else FrameColors.Muted,
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}
