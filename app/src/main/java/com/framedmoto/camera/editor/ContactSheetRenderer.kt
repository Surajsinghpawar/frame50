package com.framedmoto.camera.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import com.framedmoto.camera.data.ShotExifSpecs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Random
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class ContactSheetLayout(val label: String, val cols: Int, val rows: Int, val isStory: Boolean = false) {
    DIPTYCH("2-Up", 2, 1),
    TRIPTYCH("3-Up", 3, 1),
    GRID_2X2("2×2", 2, 2),
    GRID_3X2("3×2", 2, 3),
    GRID_3X3("3×3", 3, 3),
    GRID_4X3("4×3", 3, 4),
    STORY_9_16("Story", 2, 2, isStory = true);

    val capacity: Int get() = cols * rows

    companion object {
        fun bestForCount(count: Int): ContactSheetLayout = when {
            count <= 2 -> DIPTYCH
            count == 3 -> TRIPTYCH
            count <= 4 -> GRID_2X2
            count <= 6 -> GRID_3X2
            count <= 9 -> GRID_3X3
            else -> GRID_4X3
        }
    }
}

data class ContactSheetOptions(
    val layout: ContactSheetLayout = ContactSheetLayout.GRID_3X3,
    val filmTitle: String = "FRAME50 400",
    val startFrameNumber: Int = 12,
    val markedIndices: Set<Int> = emptySet(),
    val showSprockets: Boolean = true,
    val showDateFooter: Boolean = true,
    val darkBackground: Boolean = true,
    val aspectTileRatio: Float = 0.80f // 4:5 portrait film frames
)

data class GridPlan(
    val cols: Int,
    val rows: Int,
    val visibleCount: Int,
    val firstFrameNumber: Int,
    val lastFrameNumber: Int
)

/**
 * Renders printable analog 35mm darkroom contact sheets with:
 * - Film roll header (e.g., `FRAME50 400`) & frame range
 * - Authentic top/bottom film-strip sprocket holes per row
 * - Edge rebate frame numbering (`▸ 12`, `▸ 13`...) + optical focal length marks
 * - Realistic hand-drawn red grease-pencil circles around selected favorite frames
 */
object ContactSheetRenderer {

    /** Pure layout calculation exposed for JVM unit testing. */
    fun computeGridPlan(itemCount: Int, options: ContactSheetOptions): GridPlan {
        val cols = options.layout.cols
        val rows = options.layout.rows
        val visible = itemCount.coerceIn(0, cols * rows)
        val start = options.startFrameNumber.coerceIn(1, 999)
        val end = if (visible > 0) start + visible - 1 else start
        return GridPlan(
            cols = cols,
            rows = rows,
            visibleCount = visible,
            firstFrameNumber = start,
            lastFrameNumber = end
        )
    }

    /** Formats a contact sheet frame rebate label (e.g., `▸ 12`). */
    fun formatFrameLabel(frameNumber: Int): String =
        String.format(Locale.US, "▸ %02d", frameNumber.coerceIn(1, 999))

    /**
     * Pure normalized hit-test helper matching the rendered preview geometry so tapping directly
     * on any photo frame in `ContactSheetExportDialog` toggles its red grease-pencil circle.
     */
    fun hitTestTileIndex(
        normX: Float,
        normY: Float,
        itemCount: Int,
        options: ContactSheetOptions
    ): Int? {
        val plan = computeGridPlan(itemCount, options)
        if (plan.visibleCount <= 0) return null
        val cols = plan.cols
        val rows = plan.rows
        val padX = 0.055f
        val rawHeaderH = 0.095f
        val footerH = if (options.showDateFooter) 0.068f else 0.032f
        val colGap = 0.026f
        val usableW = 1f - padX * 2f - colGap * (cols - 1)
        val cellW = (usableW / cols).coerceAtLeast(0.05f)
        val cellH = cellW / options.aspectTileRatio.coerceIn(0.60f, 1.35f)
        val sprocketH = if (options.showSprockets) 0.028f else 0.010f
        val rebateH = 0.034f
        val stripPadV = 0.012f
        val rowGap = 0.022f
        val stripH = stripPadV + sprocketH + cellH + rebateH + sprocketH + stripPadV
        val contentH = rawHeaderH + rows * stripH + (rows - 1) * rowGap + footerH
        val targetStoryH = if (options.layout.isStory) (16f / 9f) else contentH
        val topStoryOffset = ((targetStoryH - contentH).coerceAtLeast(0f)) * 0.5f
        val headerH = rawHeaderH + topStoryOffset
        val totalH = max(contentH, targetStoryH)
        if (totalH <= 0f) return null

        val yPx = normY * totalH
        for (r in 0 until rows) {
            val stripTop = headerH + r * (stripH + rowGap)
            val imgTop = stripTop + stripPadV + sprocketH
            val imgBot = imgTop + cellH
            if (yPx in imgTop..imgBot) {
                for (c in 0 until cols) {
                    val left = padX + c * (cellW + colGap)
                    val right = left + cellW
                    if (normX in left..right) {
                        val idx = r * cols + c
                        return if (idx < plan.visibleCount) idx else null
                    }
                }
            }
        }
        return null
    }

    fun render(
        tiles: List<Bitmap>,
        specs: List<ShotExifSpecs>,
        options: ContactSheetOptions,
        isPreview: Boolean = false
    ): Bitmap {
        val plan = computeGridPlan(tiles.size, options)
        val cols = plan.cols
        val rows = plan.rows

        val outW = if (isPreview) 1080 else 2400
        val padX = (outW * 0.055f).toInt()
        val rawHeaderH = (outW * 0.095f).toInt()
        val footerH = if (options.showDateFooter) (outW * 0.068f).toInt() else (outW * 0.032f).toInt()

        val colGap = (outW * 0.026f).toInt()
        val usableW = outW - padX * 2 - colGap * (cols - 1)
        val cellW = (usableW / cols).coerceAtLeast(64)
        val cellH = (cellW / options.aspectTileRatio.coerceIn(0.60f, 1.35f)).toInt()

        val sprocketBandH = if (options.showSprockets) (outW * 0.028f).toInt() else (outW * 0.010f).toInt()
        val rebateLabelH = (outW * 0.034f).toInt()
        val stripPadV = (outW * 0.012f).toInt()
        val rowGap = (outW * 0.022f).toInt()
        val stripH = stripPadV + sprocketBandH + cellH + rebateLabelH + sprocketBandH + stripPadV

        val contentH = rawHeaderH + rows * stripH + (rows - 1) * rowGap + footerH
        val targetStoryH = if (options.layout.isStory) (outW * 16f / 9f).toInt() else contentH
        val extraStoryPad = (targetStoryH - contentH).coerceAtLeast(0)
        val topStoryOffset = extraStoryPad / 2
        val headerH = rawHeaderH + topStoryOffset
        val outH = max(contentH, targetStoryH)
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        val bgColor = if (options.darkBackground) Color.rgb(14, 13, 13) else Color.rgb(242, 236, 224)
        val stripColor = if (options.darkBackground) Color.rgb(22, 20, 19) else Color.rgb(24, 22, 20)
        val holeColor = if (options.darkBackground) Color.rgb(234, 229, 218) else Color.rgb(242, 236, 224)
        val headerInk = if (options.darkBackground) Color.rgb(245, 241, 232) else Color.rgb(26, 24, 22)
        val amberInk = Color.rgb(232, 157, 60)
        val mutedInk = if (options.darkBackground) Color.rgb(154, 150, 140) else Color.rgb(104, 98, 90)
        val rebateInk = Color.rgb(232, 168, 76)
        val rebateMuted = Color.rgb(168, 160, 146)

        canvas.drawColor(bgColor)

        // Header: film roll title & frame range
        val titleSize = outW * 0.036f
        val subSize = outW * 0.017f
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = headerInk
            textSize = titleSize
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.LEFT
            letterSpacing = 0.08f
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = amberInk
            textSize = subSize
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
            letterSpacing = 0.06f
        }
        val headerBaseline = topStoryOffset + rawHeaderH * 0.62f
        val cleanTitle = options.filmTitle.trim().ifEmpty { "FRAME50 400" }.uppercase(Locale.US)
        canvas.drawText(cleanTitle, padX.toFloat(), headerBaseline, titlePaint)

        val rangeText = String.format(
            Locale.US,
            "FRAMES %02d–%02d · %s",
            plan.firstFrameNumber,
            plan.lastFrameNumber,
            options.layout.label
        )
        canvas.drawText(rangeText, (outW - padX).toFloat(), headerBaseline - titleSize * 0.14f, subPaint)

        // Subtle header rule
        val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (options.darkBackground) Color.rgb(54, 52, 48) else Color.rgb(198, 190, 176)
            strokeWidth = max(1f, outW * 0.0014f)
        }
        canvas.drawLine(padX.toFloat(), topStoryOffset + rawHeaderH * 0.80f, (outW - padX).toFloat(), topStoryOffset + rawHeaderH * 0.80f, rulePaint)

        val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = holeColor }
        val rebateNumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = rebateInk
            textSize = max(12f, outW * 0.0145f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.LEFT
        }
        val rebateSpecPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = rebateMuted
            textSize = max(10f, outW * 0.012f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textAlign = Paint.Align.RIGHT
        }
        val placeholderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(36, 34, 32)
        }
        val placeholderBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1f, outW * 0.0012f)
            color = Color.rgb(66, 62, 58)
        }

        // Draw film strip rows
        val cellRectsForMarkers = mutableListOf<Pair<Int, RectF>>()
        for (r in 0 until rows) {
            val stripTop = headerH + r * (stripH + rowGap)
            val stripRect = RectF(
                padX * 0.5f,
                stripTop.toFloat(),
                outW - padX * 0.5f,
                (stripTop + stripH).toFloat()
            )
            canvas.drawRoundRect(stripRect, outW * 0.006f, outW * 0.006f, Paint().apply { color = stripColor })

            // Authentic 35mm sprocket perforations across top & bottom edge of this film strip
            if (options.showSprockets) {
                val holeH = sprocketBandH * 0.62f
                val holeW = holeH * 0.72f
                val step = holeW * 2.05f
                val topY = stripTop + stripPadV + (sprocketBandH - holeH) * 0.5f
                val botY = stripTop + stripH - stripPadV - sprocketBandH + (sprocketBandH - holeH) * 0.5f
                var hx = stripRect.left + holeW * 0.9f
                val corner = holeW * 0.22f
                while (hx + holeW < stripRect.right - holeW * 0.6f) {
                    canvas.drawRoundRect(RectF(hx, topY, hx + holeW, topY + holeH), corner, corner, holePaint)
                    canvas.drawRoundRect(RectF(hx, botY, hx + holeW, botY + holeH), corner, corner, holePaint)
                    hx += step
                }
            }

            val imgTop = stripTop + stripPadV + sprocketBandH
            for (c in 0 until cols) {
                val idx = r * cols + c
                val left = padX + c * (cellW + colGap)
                val dst = RectF(left.toFloat(), imgTop.toFloat(), (left + cellW).toFloat(), (imgTop + cellH).toFloat())

                if (idx < tiles.size) {
                    drawCenterCropped(canvas, tiles[idx], dst, imgPaint)
                    // Subtle frame gate hairline
                    canvas.drawRect(dst, placeholderBorderPaint)

                    val frameNum = plan.firstFrameNumber + idx
                    val labelY = dst.bottom + rebateLabelH * 0.70f
                    canvas.drawText(formatFrameLabel(frameNum), dst.left + 2f, labelY, rebateNumPaint)
                    specs.getOrNull(idx)?.let { sp ->
                        canvas.drawText("${sp.focalEqMm}mm ${sp.aperture}", dst.right - 2f, labelY, rebateSpecPaint)
                    }
                    if (idx in options.markedIndices) {
                        cellRectsForMarkers += idx to dst
                    }
                } else {
                    // Empty unexposed rebate slot
                    canvas.drawRect(dst, placeholderPaint)
                    canvas.drawRect(dst, placeholderBorderPaint)
                }
            }
        }

        // Draw red grease-pencil circles ON TOP so strokes naturally cross the film rebate
        cellRectsForMarkers.forEach { (idx, rect) ->
            drawGreasePencilCircle(canvas, rect, seed = 700 + idx * 97, strokeBase = outW * 0.0068f)
        }

        // Footer
        if (options.showDateFooter) {
            val dateStr = SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date())
            val device = specs.firstOrNull()?.deviceLabel ?: "EDGE 50 ULTRA"
            val footPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = mutedInk
                textSize = max(12f, outW * 0.014f)
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
                textAlign = Paint.Align.CENTER
                letterSpacing = 0.06f
            }
            val footY = outH - footerH * 0.36f
            canvas.drawText("$device  ·  CONTACT SHEET  ·  $dateStr", outW * 0.5f, footY, footPaint)
        }

        return out
    }

    /**
     * Hand-drawn darkroom wax grease-pencil oval loop (slightly asymmetric double pass)
     * evoking an editor circling the hero frame on a printed proof sheet.
     */
    private fun drawGreasePencilCircle(
        canvas: Canvas,
        rect: RectF,
        seed: Int,
        strokeBase: Float
    ) {
        val rng = Random(seed.toLong())
        val cx = rect.centerX()
        val cy = rect.centerY()
        val rx = rect.width() * 0.545f
        val ry = rect.height() * 0.545f
        val tilt = (rng.nextFloat() - 0.5f) * 0.08f

        fun buildLoopPath(expand: Float, startRad: Float, sweepRad: Float): Path {
            val path = Path()
            val steps = 42
            for (i in 0..steps) {
                val t = i.toFloat() / steps
                val angle = startRad + sweepRad * t
                val wobble = 1f + sin(angle * 3f + seed * 0.1f) * 0.022f + (rng.nextFloat() - 0.5f) * 0.016f
                val lx = cos(angle) * rx * expand * wobble
                val ly = sin(angle) * ry * expand * wobble
                val px = cx + lx * cos(tilt) - ly * sin(tilt)
                val py = cy + lx * sin(tilt) + ly * cos(tilt)
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            return path
        }

        val outerWax = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(140, 218, 42, 34)
            style = Paint.Style.STROKE
            strokeWidth = strokeBase * 1.32f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val coreWax = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(235, 232, 46, 36)
            style = Paint.Style.STROKE
            strokeWidth = strokeBase * 0.85f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        val start = -0.35f + (rng.nextFloat() - 0.5f) * 0.3f
        val sweep = (Math.PI * 2.16).toFloat()
        val p1 = buildLoopPath(expand = 1.0f, startRad = start, sweepRad = sweep)
        val p2 = buildLoopPath(expand = 1.018f, startRad = start + 0.14f, sweepRad = sweep * 0.92f)
        canvas.drawPath(p1, outerWax)
        canvas.drawPath(p1, coreWax)
        canvas.drawPath(p2, outerWax)
    }

    private fun drawCenterCropped(canvas: Canvas, src: Bitmap, dst: RectF, paint: Paint) {
        val sw = src.width.toFloat()
        val sh = src.height.toFloat()
        val srcAspect = sw / sh.coerceAtLeast(1f)
        val dstAspect = dst.width() / dst.height().coerceAtLeast(1f)
        val srcRect = if (srcAspect > dstAspect) {
            val cropW = sh * dstAspect
            val left = ((sw - cropW) * 0.5f).toInt()
            Rect(left, 0, (left + cropW).toInt().coerceAtMost(src.width), src.height)
        } else {
            val cropH = sw / dstAspect
            val top = ((sh - cropH) * 0.5f).toInt()
            Rect(0, top, src.width, (top + cropH).toInt().coerceAtMost(src.height))
        }
        canvas.drawBitmap(src, srcRect, dst, paint)
    }
}
