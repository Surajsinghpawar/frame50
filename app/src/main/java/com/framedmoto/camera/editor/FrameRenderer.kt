package com.framedmoto.camera.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.framedmoto.camera.data.EditRecipe
import com.framedmoto.camera.data.FrameStyle
import com.framedmoto.camera.data.ShotExifSpecs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Renders optional retro LED date stamp and finishing frames:
 * Plain, Gallery White, Archival Paper, Darkroom Black, 35mm Negative Strip,
 * and Specs border displaying exact Motorola Edge 50 Ultra optics + EXIF data.
 */
object FrameRenderer {

    fun applyFrameAndStamp(
        image: Bitmap,
        recipe: EditRecipe,
        specs: ShotExifSpecs
    ): Bitmap {
        // Optional date stamp baked inside bottom-right of the photo itself
        if (recipe.showDateStamp) {
            drawDateStamp(image, specs.captureTimeMillis)
        }

        return when (recipe.frameStyle) {
            FrameStyle.PLAIN -> image
            FrameStyle.WHITE -> addGalleryFrame(
                image = image,
                bgColor = Color.rgb(252, 252, 250),
                sidePadRatio = 0.055f,
                bottomExtraRatio = 0.065f,
                drawHairline = false
            )
            FrameStyle.PAPER -> addGalleryFrame(
                image = image,
                bgColor = Color.rgb(241, 235, 222),
                sidePadRatio = 0.065f,
                bottomExtraRatio = 0.085f,
                drawHairline = true
            )
            FrameStyle.BLACK -> addGalleryFrame(
                image = image,
                bgColor = Color.rgb(16, 16, 18),
                sidePadRatio = 0.055f,
                bottomExtraRatio = 0.065f,
                drawHairline = false
            )
            FrameStyle.NEGATIVE -> addNegativeStripFrame(image, recipe, specs)
            FrameStyle.SPECS -> addSpecsFrame(image, recipe, specs)
        }
    }

    private fun drawDateStamp(bmp: Bitmap, timeMillis: Long) {
        val canvas = Canvas(bmp)
        val w = bmp.width.toFloat()
        val h = bmp.height.toFloat()
        val stamp = SimpleDateFormat("''yy MM dd", Locale.US).format(Date(timeMillis))
        val textSize = (w * 0.036f).coerceIn(18f, 110f)

        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(120, 255, 88, 22)
            this.textSize = textSize
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
            setShadowLayer(textSize * 0.25f, 0f, 0f, Color.rgb(255, 92, 16))
        }
        val mainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 166, 62)
            this.textSize = textSize
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        val x = w - w * 0.055f
        val y = h - h * 0.048f
        canvas.drawText(stamp, x, y, glowPaint)
        canvas.drawText(stamp, x, y, mainPaint)
    }

    private fun addGalleryFrame(
        image: Bitmap,
        bgColor: Int,
        sidePadRatio: Float,
        bottomExtraRatio: Float,
        drawHairline: Boolean
    ): Bitmap {
        val w = image.width
        val h = image.height
        val pad = (w * sidePadRatio).toInt().coerceAtLeast(16)
        val bottomPad = pad + (w * bottomExtraRatio).toInt()
        val out = Bitmap.createBitmap(w + pad * 2, h + pad + bottomPad, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(bgColor)
        canvas.drawBitmap(image, pad.toFloat(), pad.toFloat(), null)

        if (drawHairline) {
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = (w * 0.002f).coerceAtLeast(1f)
                color = Color.argb(45, 90, 78, 60)
            }
            canvas.drawRect(pad.toFloat(), pad.toFloat(), (pad + w).toFloat(), (pad + h).toFloat(), stroke)
        }
        image.recycle()
        return out
    }

    private fun addNegativeStripFrame(
        image: Bitmap,
        recipe: EditRecipe,
        specs: ShotExifSpecs
    ): Bitmap {
        val w = image.width
        val h = image.height
        val rail = (w * 0.095f).toInt().coerceAtLeast(36)
        val gap = (w * 0.025f).toInt().coerceAtLeast(10)
        val outW = w + rail * 2
        val outH = h + gap * 2
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.rgb(18, 16, 15))
        canvas.drawBitmap(image, rail.toFloat(), gap.toFloat(), null)

        // Draw sprocket holes on left & right film rails
        val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(245, 241, 232)
        }
        val holeW = rail * 0.42f
        val holeH = holeW * 1.45f
        val spacing = holeH * 1.9f
        var cy = gap + holeH * 0.7f
        while (cy + holeH < outH - gap) {
            val leftX = (rail - holeW) * 0.5f
            val rightX = outW - rail + (rail - holeW) * 0.5f
            val r = holeW * 0.18f
            canvas.drawRoundRect(RectF(leftX, cy, leftX + holeW, cy + holeH), r, r, holePaint)
            canvas.drawRoundRect(RectF(rightX, cy, rightX + holeW, cy + holeH), r, r, holePaint)
            cy += spacing
        }

        // Edge film rebate marking
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(232, 157, 60)
            textSize = (rail * 0.24f).coerceAtLeast(11f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.save()
        canvas.rotate(-90f, rail * 0.18f, outH * 0.5f)
        canvas.drawText(
            "FRAME50  ${recipe.lookId.uppercase()}  ${specs.focalEqMm}MM  ${specs.iso}",
            rail * 0.18f,
            outH * 0.5f,
            labelPaint
        )
        canvas.restore()

        image.recycle()
        return out
    }

    private fun addSpecsFrame(
        image: Bitmap,
        recipe: EditRecipe,
        specs: ShotExifSpecs
    ): Bitmap {
        val w = image.width
        val h = image.height
        val pad = (w * 0.055f).toInt().coerceAtLeast(24)
        val footerH = (w * 0.175f).toInt().coerceAtLeast(92)
        val out = Bitmap.createBitmap(w + pad * 2, h + pad + footerH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.rgb(249, 247, 242))
        canvas.drawBitmap(image, pad.toFloat(), pad.toFloat(), null)

        val centerY = pad + h + footerH * 0.44f
        val titleSize = (w * 0.032f).coerceIn(18f, 96f)
        val subSize = (w * 0.023f).coerceIn(13f, 68f)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(24, 24, 26)
            textSize = titleSize
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.LEFT
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(108, 106, 100)
            textSize = subSize
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textAlign = Paint.Align.LEFT
        }
        val rightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(24, 24, 26)
            textSize = subSize
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(218, 134, 34)
        }

        val leftX = pad.toFloat()
        val rightX = (pad + w).toFloat()

        // Left: Device + Lens name
        canvas.drawText(specs.deviceLabel, leftX, centerY, titlePaint)
        canvas.drawText(
            "${specs.lensName} · ${recipe.lookId.uppercase()}${if (specs.isRawCaptured) " · DNG" else ""}",
            leftX,
            centerY + subSize * 1.45f,
            subPaint
        )

        // Right: Exact optical EXIF telemetry
        canvas.drawText(
            "${specs.focalEqMm}mm  ${specs.aperture}  ${specs.shutterLabel}  ISO ${specs.iso}",
            rightX,
            centerY,
            rightPaint
        )
        val dateStr = SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date(specs.captureTimeMillis))
        val rightSubPaint = Paint(subPaint).apply { textAlign = Paint.Align.RIGHT }
        canvas.drawText("${specs.evLabel}  ·  $dateStr", rightX, centerY + subSize * 1.45f, rightSubPaint)

        // Subtle signature orange dot
        canvas.drawCircle(rightX - rightPaint.measureText("${specs.focalEqMm}mm  ${specs.aperture}  ${specs.shutterLabel}  ISO ${specs.iso}") - subSize * 0.7f, centerY - subSize * 0.35f, subSize * 0.24f, accentPaint)

        image.recycle()
        return out
    }
}
