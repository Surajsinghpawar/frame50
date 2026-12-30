package com.framedmoto.camera.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import com.framedmoto.camera.vision.PoseFigure
import com.framedmoto.camera.vision.PoseGuide
import com.framedmoto.camera.vision.PosePoint
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Renders sculpted, shaded 3D-style mannequin silhouettes with tapered limbs,
 * rounded shoulder/hip contours, subtle studio lighting gradients, oval heads,
 * and grounded floor shadows — for both the light Pose Picker cards and the
 * crisp translucent live camera viewfinder overlay.
 */
object PoseMannequinRenderer {

    fun DrawScope.drawPose(
        pose: PoseGuide,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        opacity: Float,
        mirrored: Boolean = false,
        forLightCard: Boolean = false,
        dashed: Boolean = false
    ) {
        fun px(p: PosePoint): Offset {
            val nx = if (mirrored) 1f - p.x else p.x
            return Offset(left + nx * width, top + p.y * height)
        }

        // Grounded soft floor contact shadow on light picker cards
        if (forLightCard) {
            val footYs = pose.figures.flatMap { listOfNotNull(it.footL?.y, it.footR?.y) }
            val footXs = pose.figures.flatMap { listOfNotNull(it.footL?.x, it.footR?.x) }
            if (footYs.isNotEmpty() && footXs.isNotEmpty()) {
                val maxY = footYs.max()
                val minX = footXs.min()
                val maxX = footXs.max()
                val cx = left + (if (mirrored) 1f - (minX + maxX) * 0.5f else (minX + maxX) * 0.5f) * width
                val cy = top + (maxY + 0.01f).coerceAtMost(0.95f) * height
                val sw = ((maxX - minX) * width + width * 0.22f).coerceAtLeast(width * 0.28f)
                val sh = (height * 0.036f).coerceAtLeast(6f)
                drawOval(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x36000000), Color.Transparent),
                        center = Offset(cx, cy),
                        radius = sw * 0.55f
                    ),
                    topLeft = Offset(cx - sw * 0.5f, cy - sh * 0.5f),
                    size = Size(sw, sh)
                )
            }
        }

        // Optional environment cues (table, wall, stairs, bench, rail)
        val propColor = if (forLightCard) Color(0xFFD2CEC5) else Color(0xFFF5F1E8).copy(alpha = (opacity * 0.42f).coerceIn(0.1f, 0.5f))
        val propStroke = if (forLightCard) max(2f, width * 0.014f) else 2.2f
        pose.props.forEach { (a, b) ->
            drawLine(
                color = propColor,
                start = px(a),
                end = px(b),
                strokeWidth = propStroke,
                cap = StrokeCap.Round,
                pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(8f, 8f)) else null
            )
        }

        val sorted = pose.figures.sortedBy { it.depthOrder }
        sorted.forEachIndexed { idx, fig ->
            val depthMul = if (sorted.size > 1 && fig.depthOrder == 0) 0.85f else 1f
            drawFigure(
                fig = fig,
                px = ::px,
                refW = width,
                refH = height,
                alpha = (opacity * depthMul).coerceIn(0.12f, 1f),
                forLightCard = forLightCard,
                dashed = dashed,
                isBack = sorted.size > 1 && idx == 0,
                mirrored = mirrored
            )
        }
    }

    private fun DrawScope.drawFigure(
        fig: PoseFigure,
        px: (PosePoint) -> Offset,
        refW: Float,
        refH: Float,
        alpha: Float,
        forLightCard: Boolean,
        dashed: Boolean,
        isBack: Boolean,
        mirrored: Boolean
    ) {
        val baseDark = if (isBack) Color(0xFF8C8982) else Color(0xFF56534D)
        val baseLight = if (isBack) Color(0xFFD2CFC8) else Color(0xFFAFA99E)
        val rimDark = if (isBack) Color(0xFF726F68) else Color(0xFF393631)

        val liveFill = Color(0xFFF5F1E8).copy(alpha = (alpha * 0.14f).coerceIn(0.05f, 0.24f))
        val liveOutline = Color(0xFFF5F1E8).copy(alpha = alpha)
        val dashEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(12f, 9f)) else null

        val headPt = px(fig.headCenter)
        val headR = fig.headRadius * refW
        val neckPt = px(fig.neck)
        val sL = px(fig.shoulderL)
        val sR = px(fig.shoulderR)
        val eL = px(fig.elbowL)
        val eR = px(fig.elbowR)
        val hdL = px(fig.handL)
        val hdR = px(fig.handR)
        val hL = fig.hipL?.let(px)
        val hR = fig.hipR?.let(px)
        val kL = fig.kneeL?.let(px)
        val kR = fig.kneeR?.let(px)
        val fL = fig.footL?.let(px)
        val fR = fig.footR?.let(px)

        val outlineW = if (forLightCard) (headR * 0.08f).coerceAtLeast(1.0f) else 3.2f
        val armTopR = (headR * 0.31f).coerceAtLeast(if (forLightCard) 2.2f else 3.8f)
        val armMidR = armTopR * 0.80f
        val wristR = armTopR * 0.62f
        val thighR = (headR * 0.44f).coerceAtLeast(if (forLightCard) 3.0f else 5.0f)
        val kneeR = thighR * 0.72f
        val ankleR = thighR * 0.48f

        fun shadedBrush(a: Offset, b: Offset): Brush = if (forLightCard) {
            Brush.linearGradient(
                colors = listOf(baseLight.copy(alpha = alpha), baseDark.copy(alpha = alpha)),
                start = Offset(min(a.x, b.x) - headR * 0.3f, min(a.y, b.y)),
                end = Offset(max(a.x, b.x) + headR * 0.3f, max(a.y, b.y))
            )
        } else {
            Brush.linearGradient(listOf(liveFill, liveFill), a, b)
        }
        val outlineCol = if (forLightCard) rimDark.copy(alpha = alpha * 0.85f) else liveOutline

        // 1) Legs behind pelvis & torso (tapered thigh + calf + rounded shoe)
        if (hL != null && kL != null && fL != null) {
            drawTaperedLimb(hL, kL, thighR, kneeR, shadedBrush(hL, kL), outlineCol, outlineW, dashEffect, forLightCard)
            drawTaperedLimb(kL, fL, kneeR * 0.96f, ankleR, shadedBrush(kL, fL), outlineCol, outlineW, dashEffect, forLightCard)
            drawFoot(fL, ankleR, shadedBrush(fL, fL), outlineCol, outlineW, forLightCard, isLeft = true)
        }
        if (hR != null && kR != null && fR != null) {
            drawTaperedLimb(hR, kR, thighR, kneeR, shadedBrush(hR, kR), outlineCol, outlineW, dashEffect, forLightCard)
            drawTaperedLimb(kR, fR, kneeR * 0.96f, ankleR, shadedBrush(kR, fR), outlineCol, outlineW, dashEffect, forLightCard)
            drawFoot(fR, ankleR, shadedBrush(fR, fR), outlineCol, outlineW, forLightCard, isLeft = false)
        }

        // 2) Sculpted organic torso & pelvis with rounded shoulders and waist curve
        val shMid = Offset((sL.x + sR.x) * 0.5f, (sL.y + sR.y) * 0.5f)
        val shSpan = hypot(sR.x - sL.x, sR.y - sL.y).coerceAtLeast(headR * 1.4f)
        val botL = hL ?: Offset(sL.x + (sR.x - sL.x) * (if (fig.isFemaleSilhouette) 0.14f else 0.08f), sL.y + refH * 0.23f)
        val botR = hR ?: Offset(sR.x - (sR.x - sL.x) * (if (fig.isFemaleSilhouette) 0.14f else 0.08f), sR.y + refH * 0.23f)
        val waistInset = shSpan * (if (fig.isFemaleSilhouette) 0.20f else 0.10f)
        val hipBulge = shSpan * (if (fig.isFemaleSilhouette) 0.07f else 0.0f)
        val dirX = (sR.x - sL.x) / shSpan
        val dirY = (sR.y - sL.y) / shSpan
        val waistY = sL.y + (botL.y - sL.y) * 0.52f
        val botMid = Offset((botL.x + botR.x) * 0.5f, (botL.y + botR.y) * 0.5f)

        val torsoPath = Path().apply {
            moveTo(sL.x, sL.y + headR * 0.18f)
            // Rounded top shoulder dome
            cubicTo(
                sL.x - dirX * headR * 0.15f, sL.y - headR * 0.26f,
                shMid.x - dirX * shSpan * 0.25f, shMid.y - headR * 0.30f,
                shMid.x, shMid.y - headR * 0.22f
            )
            cubicTo(
                shMid.x + dirX * shSpan * 0.25f, shMid.y - headR * 0.30f,
                sR.x + dirX * headR * 0.15f, sR.y - headR * 0.26f,
                sR.x, sR.y + headR * 0.18f
            )
            // Right waist curve into pelvis
            cubicTo(
                sR.x - dirX * waistInset, waistY,
                botR.x + dirX * hipBulge, botR.y - headR * 0.30f,
                botR.x, botR.y + headR * 0.10f
            )
            // Rounded pelvis bottom
            quadraticTo(
                botMid.x, botMid.y + headR * 0.34f,
                botL.x, botL.y + headR * 0.10f
            )
            // Left waist curve back up to shoulder
            cubicTo(
                botL.x - dirX * hipBulge, botL.y - headR * 0.30f,
                sL.x + dirX * waistInset, waistY,
                sL.x, sL.y + headR * 0.18f
            )
            close()
        }

        val torsoBrush = if (forLightCard) {
            Brush.linearGradient(
                colors = listOf(baseLight.copy(alpha = alpha), baseDark.copy(alpha = alpha)),
                start = Offset(min(sL.x, sR.x), min(sL.y, sR.y) - headR * 0.2f),
                end = Offset(max(botL.x, botR.x), max(botL.y, botR.y) + headR * 0.3f)
            )
        } else {
            Brush.linearGradient(listOf(liveFill, liveFill), shMid, botMid)
        }
        if (!forLightCard) {
            drawPath(
                torsoPath,
                Color.Black.copy(alpha = 0.26f),
                style = Stroke(width = outlineW + 3f, join = StrokeJoin.Round, cap = StrokeCap.Round)
            )
        }
        drawPath(torsoPath, torsoBrush)
        drawPath(
            torsoPath,
            outlineCol,
            style = Stroke(width = outlineW, join = StrokeJoin.Round, cap = StrokeCap.Round, pathEffect = dashEffect)
        )

        // Subtle anatomical shoulder-to-waist mannequin seam line on light cards
        if (forLightCard) {
            drawLine(
                color = Color.White.copy(alpha = 0.22f * alpha),
                start = Offset(shMid.x, shMid.y + headR * 0.15f),
                end = Offset(botMid.x, waistY + (botMid.y - waistY) * 0.35f),
                strokeWidth = (headR * 0.08f).coerceAtLeast(1f),
                cap = StrokeCap.Round
            )
        }

        // 3) Neck column
        drawTaperedLimb(shMid, neckPt, headR * 0.30f, headR * 0.26f, torsoBrush, outlineCol, outlineW * 0.85f, null, forLightCard)

        // 4) Tapered arms + rounded shoulder joints + subtle joint spheres + oval hands
        drawTaperedLimb(sL, eL, armTopR, armMidR, shadedBrush(sL, eL), outlineCol, outlineW, dashEffect, forLightCard)
        drawTaperedLimb(eL, hdL, armMidR * 0.94f, wristR, shadedBrush(eL, hdL), outlineCol, outlineW, dashEffect, forLightCard)
        drawTaperedLimb(sR, eR, armTopR, armMidR, shadedBrush(sR, eR), outlineCol, outlineW, dashEffect, forLightCard)
        drawTaperedLimb(eR, hdR, armMidR * 0.94f, wristR, shadedBrush(eR, hdR), outlineCol, outlineW, dashEffect, forLightCard)

        if (forLightCard) {
            val jColor = Color.White.copy(alpha = 0.24f * alpha)
            drawCircle(jColor, armTopR * 0.55f, sL)
            drawCircle(jColor, armTopR * 0.55f, sR)
            drawCircle(jColor, armMidR * 0.52f, eL)
            drawCircle(jColor, armMidR * 0.52f, eR)
            kL?.let { drawCircle(jColor, kneeR * 0.48f, it) }
            kR?.let { drawCircle(jColor, kneeR * 0.48f, it) }
        }

        val handR = wristR * 1.15f
        listOf(hdL, hdR).forEach { hp ->
            if (!forLightCard) drawCircle(Color.Black.copy(alpha = 0.26f), handR + 1.5f, hp)
            drawCircle(if (forLightCard) baseLight.copy(alpha = alpha) else liveFill, handR, hp)
            drawCircle(outlineCol, handR, hp, style = Stroke(outlineW * 0.85f))
        }

        // 5) Sculpted oval head with soft studio shading & subtle tilt indicator
        val tilt = if (mirrored) -fig.headTiltDeg else fig.headTiltDeg
        val ovalW = headR * 1.72f
        val ovalH = headR * 2.12f
        rotate(degrees = tilt, pivot = headPt) {
            val headBrush = if (forLightCard) {
                Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFEAE6DE).copy(alpha = alpha),
                        baseLight.copy(alpha = alpha),
                        baseDark.copy(alpha = alpha)
                    ),
                    center = Offset(headPt.x - ovalW * 0.18f, headPt.y - ovalH * 0.20f),
                    radius = headR * 1.65f
                )
            } else {
                Brush.radialGradient(listOf(liveFill, liveFill), headPt, headR)
            }
            if (!forLightCard) {
                drawOval(
                    Color.Black.copy(alpha = 0.26f),
                    topLeft = Offset(headPt.x - ovalW * 0.5f, headPt.y - ovalH * 0.5f),
                    size = Size(ovalW, ovalH),
                    style = Stroke(width = outlineW + 3f)
                )
            }
            drawOval(
                brush = headBrush,
                topLeft = Offset(headPt.x - ovalW * 0.5f, headPt.y - ovalH * 0.5f),
                size = Size(ovalW, ovalH)
            )
            drawOval(
                color = outlineCol,
                topLeft = Offset(headPt.x - ovalW * 0.5f, headPt.y - ovalH * 0.5f),
                size = Size(ovalW, ovalH),
                style = Stroke(width = outlineW, pathEffect = dashEffect)
            )
            // Subtle crown/hair contour distinguishing Her vs Him silhouettes on picker cards
            if (forLightCard) {
                val crownColor = if (isBack) Color(0xFF6B6862).copy(alpha = alpha * 0.45f) else Color(0xFF3E3B36).copy(alpha = alpha * 0.50f)
                val hairPath = if (fig.isFemaleSilhouette) {
                    Path().apply {
                        moveTo(headPt.x - ovalW * 0.48f, headPt.y + ovalH * 0.12f)
                        cubicTo(
                            headPt.x - ovalW * 0.58f, headPt.y - ovalH * 0.42f,
                            headPt.x + ovalW * 0.58f, headPt.y - ovalH * 0.42f,
                            headPt.x + ovalW * 0.48f, headPt.y + ovalH * 0.12f
                        )
                    }
                } else {
                    Path().apply {
                        moveTo(headPt.x - ovalW * 0.44f, headPt.y - ovalH * 0.16f)
                        quadraticTo(
                            headPt.x, headPt.y - ovalH * 0.62f,
                            headPt.x + ovalW * 0.44f, headPt.y - ovalH * 0.16f
                        )
                    }
                }
                drawPath(hairPath, crownColor, style = Stroke(width = (headR * 0.19f).coerceAtLeast(2f), cap = StrokeCap.Round))
            }
            // Subtle face center-line cross for natural pose orientation cue
            val cueAlpha = if (forLightCard) alpha * 0.22f else alpha * 0.48f
            drawLine(
                color = if (forLightCard) rimDark.copy(alpha = cueAlpha) else liveOutline.copy(alpha = cueAlpha),
                start = Offset(headPt.x, headPt.y - ovalH * 0.24f),
                end = Offset(headPt.x, headPt.y + ovalH * 0.28f),
                strokeWidth = (headR * 0.08f).coerceAtLeast(1f),
                cap = StrokeCap.Round
            )
            drawLine(
                color = if (forLightCard) rimDark.copy(alpha = cueAlpha) else liveOutline.copy(alpha = cueAlpha),
                start = Offset(headPt.x - ovalW * 0.24f, headPt.y - ovalH * 0.04f),
                end = Offset(headPt.x + ovalW * 0.24f, headPt.y - ovalH * 0.04f),
                strokeWidth = (headR * 0.08f).coerceAtLeast(1f),
                cap = StrokeCap.Round
            )
        }
    }

    /**
     * Draws a smooth tapered capsule segment (thick at origin joint `a`, slimmer at distal joint `b`)
     * with rounded semicircular caps so limbs look organic and sculpted instead of boxy tubes.
     */
    private fun DrawScope.drawTaperedLimb(
        a: Offset,
        b: Offset,
        rA: Float,
        rB: Float,
        brush: Brush,
        outlineColor: Color,
        outlineW: Float,
        dashEffect: PathEffect?,
        forLightCard: Boolean
    ) {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len = hypot(dx, dy)
        if (len < 1f) {
            drawCircle(brush, rA, a)
            return
        }
        val nx = -dy / len
        val ny = dx / len
        val angle = atan2(dy, dx)
        val bx = cos(angle)
        val by = sin(angle)

        val path = Path().apply {
            moveTo(a.x + nx * rA, a.y + ny * rA)
            lineTo(b.x + nx * rB, b.y + ny * rB)
            // Rounded distal end cap
            quadraticTo(
                b.x + bx * rB * 1.15f, b.y + by * rB * 1.15f,
                b.x - nx * rB, b.y - ny * rB
            )
            lineTo(a.x - nx * rA, a.y - ny * rA)
            // Rounded proximal joint cap
            quadraticTo(
                a.x - bx * rA * 1.08f, a.y - by * rA * 1.08f,
                a.x + nx * rA, a.y + ny * rA
            )
            close()
        }

        if (!forLightCard) {
            drawPath(
                path,
                Color.Black.copy(alpha = 0.26f),
                style = Stroke(width = outlineW + 2.8f, join = StrokeJoin.Round, cap = StrokeCap.Round)
            )
        }
        drawPath(path, brush)
        drawPath(
            path,
            outlineColor,
            style = Stroke(width = outlineW, join = StrokeJoin.Round, cap = StrokeCap.Round, pathEffect = dashEffect)
        )
    }

    private fun DrawScope.drawFoot(
        ankle: Offset,
        ankleR: Float,
        brush: Brush,
        outlineColor: Color,
        outlineW: Float,
        forLightCard: Boolean,
        isLeft: Boolean
    ) {
        val dir = if (isLeft) -1f else 1f
        val fw = ankleR * 2.5f
        val fh = ankleR * 1.15f
        val topLeft = Offset(ankle.x - fw * (if (isLeft) 0.62f else 0.38f), ankle.y - fh * 0.28f)
        if (!forLightCard) {
            drawOval(Color.Black.copy(alpha = 0.22f), topLeft, Size(fw, fh), style = Stroke(outlineW + 2f))
        }
        drawOval(brush, topLeft, Size(fw, fh))
        drawOval(outlineColor, topLeft, Size(fw, fh), style = Stroke(outlineW * 0.85f))
        // Suppress unused param lint naturally
        if (dir == 0f) return
    }
}
