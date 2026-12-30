package com.framedmoto.camera.vision

import com.framedmoto.camera.data.LensKind
import kotlin.math.cos
import kotlin.math.sin

data class PosePoint(val x: Float, val y: Float)

enum class PoseCategory(val label: String) {
    HER("Her"),
    HIM("Him"),
    COUPLES("Couples"),
    FRIENDS("Friends")
}

enum class PoseSubCategory(val label: String) {
    ALL("All"),
    STANDING("Standing"),
    SITTING("Sitting"),
    WALKING("Walking"),
    CLOSE_UP("Close-ups")
}

/**
 * Anatomical mannequin figure used to render sleek shaded silhouettes in both
 * the 3-column Pose Picker sheet and the live camera viewfinder overlay.
 */
data class PoseFigure(
    val headCenter: PosePoint,
    val headRadius: Float,
    val headTiltDeg: Float = 0f,
    val neck: PosePoint,
    val shoulderL: PosePoint,
    val shoulderR: PosePoint,
    val elbowL: PosePoint,
    val elbowR: PosePoint,
    val handL: PosePoint,
    val handR: PosePoint,
    val hipL: PosePoint? = null,
    val hipR: PosePoint? = null,
    val kneeL: PosePoint? = null,
    val kneeR: PosePoint? = null,
    val footL: PosePoint? = null,
    val footR: PosePoint? = null,
    val isFemaleSilhouette: Boolean = true,
    val depthOrder: Int = 0
)

data class PoseGuide(
    val id: String,
    val title: String,
    val category: String,
    val poseCategory: PoseCategory,
    val subCategory: PoseSubCategory,
    val bestLens: LensKind,
    val tip: String,
    val figures: List<PoseFigure>,
    val props: List<Pair<PosePoint, PosePoint>> = emptyList(),
    // Legacy compatibility helpers (derived from primary figure)
    val joints: List<Pair<PosePoint, PosePoint>> = emptyList(),
    val headCenter: PosePoint = figures.first().headCenter,
    val headRadius: Float = figures.first().headRadius
)

/**
 * 212 curated poses tailored to the Framed-style Pose Guide & Motorola Edge 50 Ultra optics:
 * - Her (56 poses: Standing, Sitting, Walking, Close-ups)
 * - Him (52 poses: Standing, Sitting, Walking, Close-ups)
 * - Couples (54 poses: dual-silhouette Standing, Sitting, Walking, Close-ups)
 * - Friends (50 poses: 2-4 silhouette Standing, Sitting, Walking, Close-ups)
 */
object PoseLibrary {

    private enum class ArmPose {
        RELAXED,
        CROSSED,
        HAND_ON_HIP_L,
        HAND_ON_HIP_R,
        BOTH_HIPS,
        POCKETS,
        HAIR_TOUCH_R,
        HAIR_TOUCH_L,
        CHIN_REST_R,
        FACE_FRAME,
        OVER_HEAD_R,
        BOTH_ARMS_UP,
        WAVE_R,
        REACH_FORWARD,
        HOLD_CUP,
        ADJUST_JACKET,
        COLLAR_TOUCH,
        PEACE_R,
        SHOULDER_BAG,
        TWIRL_OUT,
        HUG_SELF,
        HUG_PARTNER_R,
        HUG_PARTNER_L,
        BACK_HUG,
        TABLE_LEAN,
        KNEE_REST,
        SWING_WIDE,
        HAND_TO_PARTNER_R,
        HAND_TO_PARTNER_L,
        SHOULDER_WRAP_R,
        SHOULDER_WRAP_L
    }

    private enum class LegPose {
        STRAIGHT,
        CONTRAPPOSTO_L,
        CONTRAPPOSTO_R,
        WIDE_STANCE,
        CROSSED_ANKLE,
        STEP_FORWARD,
        STRIDE_R,
        STRIDE_L,
        RUN_SKIP,
        TWIRL_KICK,
        SEATED_EVEN,
        SEATED_CROSSED,
        SEATED_ONE_UP,
        SEATED_SIDE,
        STAIRS_STEP,
        PERCHED_HIGH,
        NONE
    }

    private fun clampPt(x: Float, y: Float): PosePoint =
        PosePoint(x.coerceIn(0.04f, 0.96f), y.coerceIn(0.04f, 0.96f))

    private fun rot(cx: Float, cy: Float, dx: Float, dy: Float, deg: Float): PosePoint {
        val r = Math.toRadians(deg.toDouble())
        val c = cos(r).toFloat()
        val s = sin(r).toFloat()
        return clampPt(cx + dx * c - dy * s, cy + dx * s + dy * c)
    }

    private fun makeFigure(
        cx: Float,
        headY: Float,
        scale: Float,
        female: Boolean,
        armPose: ArmPose,
        legPose: LegPose,
        torsoLeanDeg: Float = 0f,
        headTiltDeg: Float = 0f,
        shoulderTiltDeg: Float = 0f,
        widthFactor: Float = 1f,
        depth: Int = 0
    ): PoseFigure {
        val hr = (if (legPose == LegPose.NONE) 0.115f else 0.056f) * scale
        val head = clampPt(cx + torsoLeanDeg * 0.0018f * scale, headY)
        val neckLen = hr * 1.15f
        val neck = clampPt(head.x + torsoLeanDeg * 0.0015f * scale, head.y + neckLen)

        val shoulderW = (if (female) 0.088f else 0.108f) * scale * widthFactor
        val torsoH = (if (legPose == LegPose.NONE) 0.30f else 0.21f) * scale
        val hipW = (if (female) 0.072f else 0.068f) * scale * widthFactor

        val shCenterY = neck.y + hr * 0.42f
        val sL = rot(neck.x, shCenterY, -shoulderW, 0f, shoulderTiltDeg + torsoLeanDeg * 0.35f)
        val sR = rot(neck.x, shCenterY, shoulderW, 0f, shoulderTiltDeg + torsoLeanDeg * 0.35f)

        val hipCenterX = neck.x - torsoLeanDeg * 0.002f * scale
        val hipCenterY = shCenterY + torsoH
        val hL = if (legPose == LegPose.NONE) null else clampPt(hipCenterX - hipW, hipCenterY)
        val hR = if (legPose == LegPose.NONE) null else clampPt(hipCenterX + hipW, hipCenterY)

        val armLen = (if (legPose == LegPose.NONE) 0.24f else 0.14f) * scale
        val (eL, hdL, eR, hdR) = computeArms(armPose, sL, sR, head, hr, armLen, torsoH, scale, hL, hR)

        val (kL, fL, kR, fR) = if (hL == null || hR == null) {
            arrayOf<PosePoint?>(null, null, null, null)
        } else {
            computeLegs(legPose, hL, hR, scale)
        }

        return PoseFigure(
            headCenter = head,
            headRadius = hr.coerceIn(0.028f, 0.16f),
            headTiltDeg = headTiltDeg,
            neck = neck,
            shoulderL = sL,
            shoulderR = sR,
            elbowL = eL,
            elbowR = eR,
            handL = hdL,
            handR = hdR,
            hipL = hL,
            hipR = hR,
            kneeL = kL,
            kneeR = kR,
            footL = fL,
            footR = fR,
            isFemaleSilhouette = female,
            depthOrder = depth
        )
    }

    private fun computeArms(
        pose: ArmPose,
        sL: PosePoint,
        sR: PosePoint,
        head: PosePoint,
        hr: Float,
        armLen: Float,
        torsoH: Float,
        scale: Float,
        hL: PosePoint?,
        hR: PosePoint?
    ): Array<PosePoint> {
        val midY = sL.y + torsoH * 0.55f
        val hipY = (hL?.y ?: (sL.y + torsoH))
        val waistLX = sL.x + 0.015f * scale
        val waistRX = sR.x - 0.015f * scale
        return when (pose) {
            ArmPose.RELAXED -> arrayOf(
                clampPt(sL.x - 0.022f * scale, sL.y + armLen * 0.85f),
                clampPt(sL.x - 0.030f * scale, hipY + 0.05f * scale),
                clampPt(sR.x + 0.022f * scale, sR.y + armLen * 0.85f),
                clampPt(sR.x + 0.030f * scale, hipY + 0.05f * scale)
            )
            ArmPose.CROSSED -> arrayOf(
                clampPt(sL.x - 0.02f * scale, midY),
                clampPt(sR.x - 0.01f * scale, midY - 0.01f * scale),
                clampPt(sR.x + 0.02f * scale, midY + 0.01f * scale),
                clampPt(sL.x + 0.01f * scale, midY)
            )
            ArmPose.HAND_ON_HIP_L -> arrayOf(
                clampPt(sL.x - 0.068f * scale, sL.y + torsoH * 0.48f),
                clampPt(waistLX, hipY - 0.02f * scale),
                clampPt(sR.x + 0.022f * scale, sR.y + armLen * 0.8f),
                clampPt(sR.x + 0.026f * scale, hipY + 0.04f * scale)
            )
            ArmPose.HAND_ON_HIP_R -> arrayOf(
                clampPt(sL.x - 0.022f * scale, sL.y + armLen * 0.8f),
                clampPt(sL.x - 0.026f * scale, hipY + 0.04f * scale),
                clampPt(sR.x + 0.068f * scale, sR.y + torsoH * 0.48f),
                clampPt(waistRX, hipY - 0.02f * scale)
            )
            ArmPose.BOTH_HIPS -> arrayOf(
                clampPt(sL.x - 0.066f * scale, sL.y + torsoH * 0.50f),
                clampPt(waistLX, hipY - 0.02f * scale),
                clampPt(sR.x + 0.066f * scale, sR.y + torsoH * 0.50f),
                clampPt(waistRX, hipY - 0.02f * scale)
            )
            ArmPose.POCKETS -> arrayOf(
                clampPt(sL.x - 0.040f * scale, sL.y + torsoH * 0.62f),
                clampPt(waistLX + 0.015f * scale, hipY + 0.02f * scale),
                clampPt(sR.x + 0.040f * scale, sR.y + torsoH * 0.62f),
                clampPt(waistRX - 0.015f * scale, hipY + 0.02f * scale)
            )
            ArmPose.HAIR_TOUCH_R -> arrayOf(
                clampPt(sL.x - 0.02f * scale, sL.y + armLen * 0.85f),
                clampPt(sL.x - 0.02f * scale, hipY + 0.03f * scale),
                clampPt(sR.x + 0.065f * scale, head.y + hr * 0.45f),
                clampPt(head.x + hr * 0.82f, head.y - hr * 0.25f)
            )
            ArmPose.HAIR_TOUCH_L -> arrayOf(
                clampPt(sL.x - 0.065f * scale, head.y + hr * 0.45f),
                clampPt(head.x - hr * 0.82f, head.y - hr * 0.25f),
                clampPt(sR.x + 0.02f * scale, sR.y + armLen * 0.85f),
                clampPt(sR.x + 0.02f * scale, hipY + 0.03f * scale)
            )
            ArmPose.CHIN_REST_R -> arrayOf(
                clampPt(sL.x - 0.02f * scale, sL.y + armLen * 0.72f),
                clampPt(sL.x + 0.05f * scale, midY + 0.04f * scale),
                clampPt(sR.x + 0.032f * scale, midY + 0.02f * scale),
                clampPt(head.x + hr * 0.45f, head.y + hr * 0.78f)
            )
            ArmPose.FACE_FRAME -> arrayOf(
                clampPt(sL.x - 0.052f * scale, sL.y + torsoH * 0.25f),
                clampPt(head.x - hr * 0.90f, head.y + hr * 0.30f),
                clampPt(sR.x + 0.052f * scale, sR.y + torsoH * 0.25f),
                clampPt(head.x + hr * 0.90f, head.y + hr * 0.30f)
            )
            ArmPose.OVER_HEAD_R -> arrayOf(
                clampPt(sL.x - 0.045f * scale, sL.y + torsoH * 0.55f),
                clampPt(waistLX, hipY),
                clampPt(sR.x + 0.068f * scale, head.y - hr * 0.30f),
                clampPt(head.x + hr * 0.20f, head.y - hr * 1.15f)
            )
            ArmPose.BOTH_ARMS_UP -> arrayOf(
                clampPt(sL.x - 0.06f * scale, head.y - hr * 0.1f),
                clampPt(sL.x - 0.03f * scale, head.y - hr * 1.35f),
                clampPt(sR.x + 0.06f * scale, head.y - hr * 0.1f),
                clampPt(sR.x + 0.03f * scale, head.y - hr * 1.35f)
            )
            ArmPose.WAVE_R -> arrayOf(
                clampPt(sL.x - 0.025f * scale, sL.y + armLen * 0.8f),
                clampPt(sL.x - 0.025f * scale, hipY + 0.03f * scale),
                clampPt(sR.x + 0.085f * scale, sR.y - 0.01f * scale),
                clampPt(sR.x + 0.115f * scale, head.y - hr * 0.45f)
            )
            ArmPose.REACH_FORWARD -> arrayOf(
                clampPt(sL.x - 0.025f * scale, sL.y + armLen * 0.7f),
                clampPt(sL.x - 0.04f * scale, hipY + 0.03f * scale),
                clampPt(sR.x + 0.08f * scale, sR.y + 0.02f * scale),
                clampPt(sR.x + 0.145f * scale, sR.y - 0.03f * scale)
            )
            ArmPose.HOLD_CUP -> arrayOf(
                clampPt(sL.x - 0.02f * scale, midY + 0.02f * scale),
                clampPt(head.x - 0.01f * scale, sL.y + torsoH * 0.35f),
                clampPt(sR.x + 0.02f * scale, midY + 0.02f * scale),
                clampPt(head.x + 0.02f * scale, sR.y + torsoH * 0.32f)
            )
            ArmPose.ADJUST_JACKET -> arrayOf(
                clampPt(sL.x - 0.052f * scale, sL.y + torsoH * 0.42f),
                clampPt(sL.x + 0.032f * scale, sL.y + torsoH * 0.25f),
                clampPt(sR.x + 0.052f * scale, sR.y + torsoH * 0.42f),
                clampPt(sR.x - 0.032f * scale, sR.y + torsoH * 0.25f)
            )
            ArmPose.COLLAR_TOUCH -> arrayOf(
                clampPt(sL.x - 0.04f * scale, sL.y + torsoH * 0.35f),
                clampPt(head.x - hr * 0.45f, sL.y + 0.01f * scale),
                clampPt(sR.x + 0.02f * scale, sR.y + armLen * 0.85f),
                clampPt(sR.x + 0.025f * scale, hipY + 0.04f * scale)
            )
            ArmPose.PEACE_R -> arrayOf(
                clampPt(sL.x - 0.02f * scale, sL.y + armLen * 0.85f),
                clampPt(sL.x - 0.01f * scale, hipY + 0.02f * scale),
                clampPt(sR.x + 0.068f * scale, sR.y + torsoH * 0.16f),
                clampPt(head.x + hr * 1.15f, head.y + hr * 0.15f)
            )
            ArmPose.SHOULDER_BAG -> arrayOf(
                clampPt(sL.x - 0.052f * scale, sL.y + torsoH * 0.42f),
                clampPt(sL.x + 0.008f * scale, sL.y + torsoH * 0.16f),
                clampPt(sR.x + 0.03f * scale, sR.y + armLen * 0.8f),
                clampPt(sR.x + 0.045f * scale, hipY + 0.03f * scale)
            )
            ArmPose.TWIRL_OUT -> arrayOf(
                clampPt(sL.x - 0.085f * scale, sL.y + 0.03f * scale),
                clampPt(sL.x - 0.145f * scale, sL.y - 0.02f * scale),
                clampPt(sR.x + 0.085f * scale, sR.y + 0.05f * scale),
                clampPt(sR.x + 0.145f * scale, sR.y + 0.01f * scale)
            )
            ArmPose.HUG_SELF -> arrayOf(
                clampPt(sL.x - 0.03f * scale, midY),
                clampPt(sR.x - 0.02f * scale, sR.y + torsoH * 0.22f),
                clampPt(sR.x + 0.03f * scale, midY),
                clampPt(sL.x + 0.02f * scale, sL.y + torsoH * 0.22f)
            )
            ArmPose.HUG_PARTNER_R -> arrayOf(
                clampPt(sL.x - 0.02f * scale, sL.y + armLen * 0.8f),
                clampPt(sL.x - 0.01f * scale, hipY + 0.02f * scale),
                clampPt(sR.x + 0.07f * scale, midY),
                clampPt(sR.x + 0.15f * scale, midY - 0.01f * scale)
            )
            ArmPose.HUG_PARTNER_L -> arrayOf(
                clampPt(sL.x - 0.07f * scale, midY),
                clampPt(sL.x - 0.15f * scale, midY - 0.01f * scale),
                clampPt(sR.x + 0.02f * scale, sR.y + armLen * 0.8f),
                clampPt(sR.x + 0.01f * scale, hipY + 0.02f * scale)
            )
            ArmPose.BACK_HUG -> arrayOf(
                clampPt(sL.x - 0.01f * scale, midY + 0.01f * scale),
                clampPt(head.x + 0.04f * scale, midY + 0.02f * scale),
                clampPt(sR.x + 0.01f * scale, midY + 0.01f * scale),
                clampPt(head.x - 0.04f * scale, midY + 0.02f * scale)
            )
            ArmPose.TABLE_LEAN -> arrayOf(
                clampPt(sL.x - 0.012f * scale, hipY - 0.01f * scale),
                clampPt(head.x - 0.025f * scale, hipY - 0.03f * scale),
                clampPt(sR.x + 0.012f * scale, hipY - 0.01f * scale),
                clampPt(head.x + 0.025f * scale, hipY - 0.03f * scale)
            )
            ArmPose.KNEE_REST -> arrayOf(
                clampPt(sL.x - 0.03f * scale, hipY - 0.01f * scale),
                clampPt(sL.x - 0.01f * scale, hipY + 0.06f * scale),
                clampPt(sR.x + 0.03f * scale, hipY - 0.01f * scale),
                clampPt(sR.x + 0.01f * scale, hipY + 0.06f * scale)
            )
            ArmPose.SWING_WIDE -> arrayOf(
                clampPt(sL.x - 0.06f * scale, sL.y + torsoH * 0.45f),
                clampPt(sL.x - 0.11f * scale, hipY + 0.02f * scale),
                clampPt(sR.x + 0.06f * scale, sR.y + torsoH * 0.40f),
                clampPt(sR.x + 0.11f * scale, sR.y + torsoH * 0.65f)
            )
            ArmPose.HAND_TO_PARTNER_R -> arrayOf(
                clampPt(sL.x - 0.02f * scale, sL.y + armLen * 0.8f),
                clampPt(sL.x - 0.03f * scale, hipY + 0.04f * scale),
                clampPt(sR.x + 0.055f * scale, midY + 0.04f * scale),
                clampPt(sR.x + 0.11f * scale, hipY + 0.03f * scale)
            )
            ArmPose.HAND_TO_PARTNER_L -> arrayOf(
                clampPt(sL.x - 0.055f * scale, midY + 0.04f * scale),
                clampPt(sL.x - 0.11f * scale, hipY + 0.03f * scale),
                clampPt(sR.x + 0.02f * scale, sR.y + armLen * 0.8f),
                clampPt(sR.x + 0.03f * scale, hipY + 0.04f * scale)
            )
            ArmPose.SHOULDER_WRAP_R -> arrayOf(
                clampPt(sL.x - 0.02f * scale, sL.y + armLen * 0.8f),
                clampPt(sL.x - 0.02f * scale, hipY + 0.03f * scale),
                clampPt(sR.x + 0.08f * scale, sR.y + 0.01f * scale),
                clampPt(sR.x + 0.17f * scale, sR.y + 0.03f * scale)
            )
            ArmPose.SHOULDER_WRAP_L -> arrayOf(
                clampPt(sL.x - 0.08f * scale, sL.y + 0.01f * scale),
                clampPt(sL.x - 0.17f * scale, sL.y + 0.03f * scale),
                clampPt(sR.x + 0.02f * scale, sR.y + armLen * 0.8f),
                clampPt(sR.x + 0.02f * scale, hipY + 0.03f * scale)
            )
        }
    }

    private fun computeLegs(
        pose: LegPose,
        hL: PosePoint,
        hR: PosePoint,
        scale: Float
    ): Array<PosePoint?> {
        val leg1 = 0.19f * scale
        val leg2 = 0.20f * scale
        val yK = hL.y + leg1
        val yF = yK + leg2
        return when (pose) {
            LegPose.STRAIGHT -> arrayOf(
                clampPt(hL.x - 0.004f * scale, yK), clampPt(hL.x - 0.008f * scale, yF),
                clampPt(hR.x + 0.004f * scale, yK), clampPt(hR.x + 0.008f * scale, yF)
            )
            LegPose.CONTRAPPOSTO_L -> arrayOf(
                clampPt(hL.x - 0.025f * scale, yK - 0.01f * scale), clampPt(hL.x + 0.005f * scale, yF),
                clampPt(hR.x + 0.002f * scale, yK), clampPt(hR.x + 0.010f * scale, yF)
            )
            LegPose.CONTRAPPOSTO_R -> arrayOf(
                clampPt(hL.x - 0.002f * scale, yK), clampPt(hL.x - 0.010f * scale, yF),
                clampPt(hR.x + 0.025f * scale, yK - 0.01f * scale), clampPt(hR.x - 0.005f * scale, yF)
            )
            LegPose.WIDE_STANCE -> arrayOf(
                clampPt(hL.x - 0.035f * scale, yK), clampPt(hL.x - 0.068f * scale, yF),
                clampPt(hR.x + 0.035f * scale, yK), clampPt(hR.x + 0.068f * scale, yF)
            )
            LegPose.CROSSED_ANKLE -> arrayOf(
                clampPt(hL.x + 0.008f * scale, yK), clampPt(hR.x - 0.004f * scale, yF - 0.005f * scale),
                clampPt(hR.x - 0.012f * scale, yK), clampPt(hL.x + 0.008f * scale, yF)
            )
            LegPose.STEP_FORWARD -> arrayOf(
                clampPt(hL.x - 0.018f * scale, yK - 0.01f * scale), clampPt(hL.x - 0.035f * scale, yF - 0.02f * scale),
                clampPt(hR.x + 0.018f * scale, yK + 0.005f * scale), clampPt(hR.x + 0.045f * scale, yF)
            )
            LegPose.STRIDE_R -> arrayOf(
                clampPt(hL.x - 0.042f * scale, yK), clampPt(hL.x - 0.088f * scale, yF - 0.015f * scale),
                clampPt(hR.x + 0.042f * scale, yK - 0.015f * scale), clampPt(hR.x + 0.082f * scale, yF)
            )
            LegPose.STRIDE_L -> arrayOf(
                clampPt(hL.x - 0.042f * scale, yK - 0.015f * scale), clampPt(hL.x - 0.082f * scale, yF),
                clampPt(hR.x + 0.042f * scale, yK), clampPt(hR.x + 0.088f * scale, yF - 0.015f * scale)
            )
            LegPose.RUN_SKIP -> arrayOf(
                clampPt(hL.x - 0.048f * scale, yK - 0.03f * scale), clampPt(hL.x - 0.095f * scale, yK + 0.08f * scale),
                clampPt(hR.x + 0.042f * scale, yK - 0.02f * scale), clampPt(hR.x + 0.068f * scale, yF)
            )
            LegPose.TWIRL_KICK -> arrayOf(
                clampPt(hL.x - 0.005f * scale, yK), clampPt(hL.x - 0.010f * scale, yF),
                clampPt(hR.x + 0.065f * scale, yK - 0.04f * scale), clampPt(hR.x + 0.12f * scale, yK + 0.08f * scale)
            )
            LegPose.SEATED_EVEN -> arrayOf(
                clampPt(hL.x - 0.018f * scale, hL.y + 0.06f * scale), clampPt(hL.x - 0.022f * scale, hL.y + 0.24f * scale),
                clampPt(hR.x + 0.018f * scale, hR.y + 0.06f * scale), clampPt(hR.x + 0.022f * scale, hR.y + 0.24f * scale)
            )
            LegPose.SEATED_CROSSED -> arrayOf(
                clampPt(hL.x + 0.012f * scale, hL.y + 0.055f * scale), clampPt(hL.x - 0.005f * scale, hL.y + 0.24f * scale),
                clampPt(hR.x - 0.018f * scale, hR.y + 0.035f * scale), clampPt(hL.x + 0.042f * scale, hR.y + 0.19f * scale)
            )
            LegPose.SEATED_ONE_UP -> arrayOf(
                clampPt(hL.x - 0.028f * scale, hL.y - 0.04f * scale), clampPt(hL.x - 0.015f * scale, hL.y + 0.15f * scale),
                clampPt(hR.x + 0.032f * scale, hR.y + 0.05f * scale), clampPt(hR.x + 0.052f * scale, hR.y + 0.22f * scale)
            )
            LegPose.SEATED_SIDE -> arrayOf(
                clampPt(hL.x + 0.05f * scale, hL.y + 0.04f * scale), clampPt(hL.x + 0.095f * scale, hL.y + 0.20f * scale),
                clampPt(hR.x + 0.04f * scale, hR.y + 0.05f * scale), clampPt(hR.x + 0.075f * scale, hR.y + 0.21f * scale)
            )
            LegPose.STAIRS_STEP -> arrayOf(
                clampPt(hL.x - 0.025f * scale, hL.y + 0.11f * scale), clampPt(hL.x - 0.022f * scale, hL.y + 0.27f * scale),
                clampPt(hR.x + 0.025f * scale, hR.y + 0.19f * scale), clampPt(hR.x + 0.03f * scale, hR.y + 0.36f * scale)
            )
            LegPose.PERCHED_HIGH -> arrayOf(
                clampPt(hL.x - 0.018f * scale, hL.y + 0.04f * scale), clampPt(hL.x - 0.048f * scale, hL.y + 0.24f * scale),
                clampPt(hR.x + 0.022f * scale, hR.y + 0.04f * scale), clampPt(hR.x + 0.055f * scale, hR.y + 0.21f * scale)
            )
            LegPose.NONE -> arrayOf(null, null, null, null)
        }
    }

    private fun figureToLegacyJoints(f: PoseFigure): List<Pair<PosePoint, PosePoint>> {
        val list = mutableListOf(
            f.neck to PosePoint((f.shoulderL.x + f.shoulderR.x) * 0.5f, (f.shoulderL.y + f.shoulderR.y) * 0.5f),
            f.shoulderL to f.shoulderR,
            f.shoulderL to f.elbowL,
            f.elbowL to f.handL,
            f.shoulderR to f.elbowR,
            f.elbowR to f.handR
        )
        if (f.hipL != null && f.hipR != null) {
            list += f.shoulderL to f.hipL
            list += f.shoulderR to f.hipR
            list += f.hipL to f.hipR
        }
        if (f.hipL != null && f.kneeL != null && f.footL != null) {
            list += f.hipL to f.kneeL
            list += f.kneeL to f.footL
        }
        if (f.hipR != null && f.kneeR != null && f.footR != null) {
            list += f.hipR to f.kneeR
            list += f.kneeR to f.footR
        }
        return list
    }

    private fun makePose(
        id: String,
        title: String,
        cat: PoseCategory,
        sub: PoseSubCategory,
        lens: LensKind,
        tip: String,
        figures: List<PoseFigure>,
        props: List<Pair<PosePoint, PosePoint>> = emptyList()
    ): PoseGuide = PoseGuide(
        id = id,
        title = title,
        category = cat.label,
        poseCategory = cat,
        subCategory = sub,
        bestLens = lens,
        tip = tip,
        figures = figures,
        props = props,
        joints = figureToLegacyJoints(figures.first()),
        headCenter = figures.first().headCenter,
        headRadius = figures.first().headRadius
    )

    private data class SoloSpec(
        val title: String,
        val lens: LensKind,
        val tip: String,
        val arm: ArmPose,
        val leg: LegPose,
        val lean: Float = 0f,
        val headTilt: Float = 0f,
        val shTilt: Float = 0f,
        val x: Float = 0.50f,
        val headY: Float = 0.21f,
        val scale: Float = 1.0f,
        val prop: Pair<PosePoint, PosePoint>? = null
    )

    private val tableProp = PosePoint(0.16f, 0.65f) to PosePoint(0.84f, 0.65f)
    private val benchProp = PosePoint(0.16f, 0.56f) to PosePoint(0.84f, 0.56f)
    private val wallProp = PosePoint(0.24f, 0.14f) to PosePoint(0.24f, 0.88f)
    private val stairProp = PosePoint(0.16f, 0.72f) to PosePoint(0.84f, 0.60f)
    private val railProp = PosePoint(0.12f, 0.50f) to PosePoint(0.88f, 0.50f)

    private fun buildSoloList(cat: PoseCategory, female: Boolean): List<PoseGuide> {
        val standing = if (female) listOf(
            SoloSpec("Classic S-Curve", LensKind.TELEPHOTO, "Shift weight to back hip, soften front knee", ArmPose.HAND_ON_HIP_R, LegPose.CONTRAPPOSTO_L, lean = -4f, headTilt = 6f, shTilt = -5f),
            SoloSpec("Over Shoulder", LensKind.TELEPHOTO, "Turn torso away 45° and glance softly back", ArmPose.HAIR_TOUCH_R, LegPose.CONTRAPPOSTO_R, lean = 5f, headTilt = -8f, shTilt = 6f, x = 0.46f),
            SoloSpec("Crossed Arms", LensKind.TELEPHOTO, "Relaxed shoulders, chin slightly down", ArmPose.CROSSED, LegPose.CROSSED_ANKLE, headTilt = -4f),
            SoloSpec("Hair Sweep", LensKind.TELEPHOTO, "Brush hair back mid-motion with soft smile", ArmPose.HAIR_TOUCH_L, LegPose.CONTRAPPOSTO_L, lean = -5f, headTilt = 7f, shTilt = -4f),
            SoloSpec("Wall Lean", LensKind.WIDE, "Rest shoulder lightly on wall, cross ankles", ArmPose.POCKETS, LegPose.CROSSED_ANKLE, lean = -9f, headTilt = 5f, x = 0.40f, prop = wallProp),
            SoloSpec("Both Hips Power", LensKind.ULTRAWIDE, "Drop camera to waist height for tall lines", ArmPose.BOTH_HIPS, LegPose.WIDE_STANCE, shTilt = 2f, headY = 0.22f),
            SoloSpec("Sun Shield", LensKind.WIDE, "Lift wrist gently over eyes in golden light", ArmPose.OVER_HEAD_R, LegPose.CONTRAPPOSTO_R, lean = 4f, headTilt = -6f),
            SoloSpec("Twirl Moment", LensKind.WIDE, "Spin lightly so skirt or hair catches motion", ArmPose.TWIRL_OUT, LegPose.TWIRL_KICK, lean = -6f, headTilt = 8f, shTilt = -7f),
            SoloSpec("Shoulder Bag", LensKind.WIDE, "Hold bag strap gently, look off-frame", ArmPose.SHOULDER_BAG, LegPose.STEP_FORWARD, headTilt = -5f, x = 0.54f),
            SoloSpec("Pocket Casual", LensKind.WIDE, "Thumbs in pockets, slight sway in shoulders", ArmPose.POCKETS, LegPose.CONTRAPPOSTO_R, lean = 3f, shTilt = 4f),
            SoloSpec("Collar Grace", LensKind.TELEPHOTO, "Touch collarbone lightly with head tilted", ArmPose.COLLAR_TOUCH, LegPose.CONTRAPPOSTO_L, headTilt = 8f, shTilt = -3f),
            SoloSpec("Arms Wide Joy", LensKind.ULTRAWIDE, "Embrace big sky or scenic view behind you", ArmPose.BOTH_ARMS_UP, LegPose.WIDE_STANCE, headTilt = -4f, headY = 0.26f, scale = 0.92f),
            SoloSpec("Back View Scenic", LensKind.ULTRAWIDE, "Face the horizon and tilt chin to sky", ArmPose.RELAXED, LegPose.STRAIGHT, x = 0.50f, headY = 0.26f, scale = 0.90f),
            SoloSpec("Thirds Minimal", LensKind.WIDE, "Place figure on right third; let space breathe", ArmPose.RELAXED, LegPose.CONTRAPPOSTO_L, x = 0.68f, headY = 0.28f, scale = 0.85f),
            SoloSpec("Jacket Drape", LensKind.TELEPHOTO, "Hold lapels loosely for editorial confidence", ArmPose.ADJUST_JACKET, LegPose.CROSSED_ANKLE, lean = -3f, headTilt = 4f),
            SoloSpec("Balcony Rail", LensKind.WIDE, "Lean lightly against railing, gaze down street", ArmPose.TABLE_LEAN, LegPose.CROSSED_ANKLE, lean = 4f, headTilt = -6f, prop = railProp)
        ) else listOf(
            SoloSpec("Pocket Lean", LensKind.WIDE, "Hands in pockets, shoulders relaxed back", ArmPose.POCKETS, LegPose.CONTRAPPOSTO_L, lean = -4f, headTilt = 3f),
            SoloSpec("Jacket Adjust", LensKind.TELEPHOTO, "Pinch lapel or cuff while looking off-lens", ArmPose.ADJUST_JACKET, LegPose.WIDE_STANCE, headTilt = -5f),
            SoloSpec("Power Crossed", LensKind.TELEPHOTO, "Cross arms low without tensing shoulders", ArmPose.CROSSED, LegPose.WIDE_STANCE, shTilt = -2f),
            SoloSpec("Wall Shoulder", LensKind.WIDE, "Lean side into wall, one foot planted flat", ArmPose.POCKETS, LegPose.STEP_FORWARD, lean = -10f, x = 0.39f, prop = wallProp),
            SoloSpec("Low-Angle Hero", LensKind.ULTRAWIDE, "Low 12mm angle makes silhouette commanding", ArmPose.RELAXED, LegPose.WIDE_STANCE, headTilt = -3f, headY = 0.23f, scale = 0.98f),
            SoloSpec("One Hip Relaxed", LensKind.WIDE, "Hook thumb on belt loop, slight chest turn", ArmPose.HAND_ON_HIP_L, LegPose.CONTRAPPOSTO_R, shTilt = 4f),
            SoloSpec("Collar Fix", LensKind.TELEPHOTO, "Adjust collar mid-thought, gaze past camera", ArmPose.COLLAR_TOUCH, LegPose.STRAIGHT, headTilt = 6f),
            SoloSpec("Hair Run", LensKind.TELEPHOTO, "Loose hand sweeping hair while looking side", ArmPose.HAIR_TOUCH_R, LegPose.CONTRAPPOSTO_L, headTilt = -6f),
            SoloSpec("Railing Watch", LensKind.WIDE, "Forearms on rail, relaxed city profile", ArmPose.TABLE_LEAN, LegPose.STEP_FORWARD, lean = 5f, prop = railProp),
            SoloSpec("Editorial Thirds", LensKind.WIDE, "Offset subject on left third against architecture", ArmPose.POCKETS, LegPose.STRAIGHT, x = 0.32f, headY = 0.27f, scale = 0.86f),
            SoloSpec("Back Horizon", LensKind.ULTRAWIDE, "Face away toward view with hands pocketed", ArmPose.POCKETS, LegPose.WIDE_STANCE, headY = 0.25f, scale = 0.92f),
            SoloSpec("Candid Laugh", LensKind.TELEPHOTO, "Broad shoulders open, look down then laugh", ArmPose.HAND_ON_HIP_R, LegPose.CONTRAPPOSTO_L, lean = 4f, headTilt = 9f),
            SoloSpec("Coffee Stop", LensKind.WIDE, "Hold takeaway cup near chest, relaxed posture", ArmPose.HOLD_CUP, LegPose.CONTRAPPOSTO_R, headTilt = -4f),
            SoloSpec("Step Pose", LensKind.WIDE, "One foot up on curb or ledge, elbow on knee", ArmPose.KNEE_REST, LegPose.STAIRS_STEP, lean = 5f, prop = stairProp),
            SoloSpec("Watch Check", LensKind.TELEPHOTO, "Check wrist casually while eyes stay soft", ArmPose.CROSSED, LegPose.CONTRAPPOSTO_L, headTilt = 7f, x = 0.52f),
            SoloSpec("Clean Minimal", LensKind.TELEPHOTO, "Straight neutral stance, soft 72mm compression", ArmPose.RELAXED, LegPose.STRAIGHT, shTilt = -2f)
        )

        val sitting = if (female) listOf(
            SoloSpec("Café Forearms", LensKind.WIDE, "Rest forearms on table with coffee centered", ArmPose.TABLE_LEAN, LegPose.SEATED_EVEN, headY = 0.27f, prop = tableProp),
            SoloSpec("Crossed Grace", LensKind.TELEPHOTO, "Sit near edge of chair for elongated legs", ArmPose.KNEE_REST, LegPose.SEATED_CROSSED, lean = -3f, headTilt = 6f, headY = 0.28f, prop = benchProp),
            SoloSpec("Chin Muse", LensKind.TELEPHOTO, "Soft hand under chin, elbow grounded", ArmPose.CHIN_REST_R, LegPose.SEATED_CROSSED, headTilt = -7f, headY = 0.27f, prop = tableProp),
            SoloSpec("Steps Casual", LensKind.WIDE, "Angle knees slightly to side on stairs", ArmPose.HAND_ON_HIP_L, LegPose.STAIRS_STEP, lean = 4f, headY = 0.28f, prop = stairProp),
            SoloSpec("One Knee Hug", LensKind.WIDE, "Pull one knee up playfully, keep back tall", ArmPose.HUG_SELF, LegPose.SEATED_ONE_UP, headTilt = 6f, headY = 0.30f, prop = benchProp),
            SoloSpec("Side Bench", LensKind.WIDE, "Tuck legs to right side, lean slightly back", ArmPose.RELAXED, LegPose.SEATED_SIDE, lean = -6f, headTilt = 5f, headY = 0.29f, prop = benchProp),
            SoloSpec("Coffee Hold", LensKind.TELEPHOTO, "Cup close to chin, gentle cozy smile", ArmPose.HOLD_CUP, LegPose.SEATED_EVEN, headTilt = 5f, headY = 0.28f, prop = tableProp),
            SoloSpec("Barstool Perch", LensKind.WIDE, "Sit tall on stool, staggered heels", ArmPose.HAIR_TOUCH_R, LegPose.PERCHED_HIGH, lean = -4f, headY = 0.26f, prop = benchProp),
            SoloSpec("Bench Hair Toss", LensKind.TELEPHOTO, "Sweep hair to one side with angled eyes", ArmPose.HAIR_TOUCH_L, LegPose.SEATED_CROSSED, headTilt = 8f, headY = 0.29f, prop = benchProp),
            SoloSpec("Peace Seated", LensKind.WIDE, "Playful candid frame seated at corner table", ArmPose.PEACE_R, LegPose.SEATED_EVEN, headTilt = -6f, headY = 0.29f, prop = tableProp),
            SoloSpec("Over Chair Back", LensKind.TELEPHOTO, "Lean gently toward lens across café chair", ArmPose.TABLE_LEAN, LegPose.SEATED_SIDE, lean = 6f, headTilt = 4f, headY = 0.27f, prop = tableProp),
            SoloSpec("Floor Crossed", LensKind.WIDE, "Low seat near rug or curb, soft posture", ArmPose.KNEE_REST, LegPose.SEATED_ONE_UP, lean = 3f, headTilt = -5f, headY = 0.31f),
            SoloSpec("Window Gaze", LensKind.TELEPHOTO, "Turn face toward window light, hands calm", ArmPose.COLLAR_TOUCH, LegPose.SEATED_SIDE, headTilt = 9f, x = 0.44f, headY = 0.28f, prop = benchProp),
            SoloSpec("Lounge Recline", LensKind.WIDE, "Relax shoulders back, ankles softly crossed", ArmPose.BOTH_HIPS, LegPose.SEATED_CROSSED, lean = -5f, headY = 0.29f, prop = benchProp)
        ) else listOf(
            SoloSpec("Elbow Lean", LensKind.WIDE, "Lean forward with elbows resting on knees", ArmPose.TABLE_LEAN, LegPose.SEATED_EVEN, lean = 6f, headY = 0.28f, prop = benchProp),
            SoloSpec("Stair Relax", LensKind.WIDE, "Wide relaxed stance across two steps", ArmPose.KNEE_REST, LegPose.STAIRS_STEP, lean = 4f, headY = 0.29f, prop = stairProp),
            SoloSpec("Espresso Table", LensKind.TELEPHOTO, "Hold cup calmly with soft eye contact", ArmPose.HOLD_CUP, LegPose.SEATED_EVEN, headY = 0.27f, prop = tableProp),
            SoloSpec("Thinker Chin", LensKind.TELEPHOTO, "Rest cheek lightly on fingers, gaze away", ArmPose.CHIN_REST_R, LegPose.SEATED_EVEN, headTilt = -6f, headY = 0.27f, prop = tableProp),
            SoloSpec("Stool Edge", LensKind.WIDE, "One foot higher on bar rail for natural angle", ArmPose.POCKETS, LegPose.PERCHED_HIGH, lean = -3f, headY = 0.26f, prop = benchProp),
            SoloSpec("Bench Sideways", LensKind.WIDE, "Arm stretched casually along bench backrest", ArmPose.REACH_FORWARD, LegPose.SEATED_SIDE, lean = -5f, headY = 0.29f, prop = benchProp),
            SoloSpec("Ankle Over Knee", LensKind.TELEPHOTO, "Classic relaxed drape, open shoulders", ArmPose.KNEE_REST, LegPose.SEATED_CROSSED, headTilt = 4f, headY = 0.28f, prop = benchProp),
            SoloSpec("Step One Up", LensKind.WIDE, "One knee bent up, forearm draped across", ArmPose.HAND_ON_HIP_L, LegPose.SEATED_ONE_UP, headY = 0.30f, prop = stairProp),
            SoloSpec("Window Think", LensKind.TELEPHOTO, "Face turned toward side light at café table", ArmPose.CROSSED, LegPose.SEATED_EVEN, headTilt = 8f, x = 0.45f, headY = 0.28f, prop = tableProp),
            SoloSpec("Curb Hang", LensKind.WIDE, "Shoot slightly low on street curb", ArmPose.TABLE_LEAN, LegPose.SEATED_EVEN, lean = 5f, headY = 0.31f),
            SoloSpec("Jacket Seated", LensKind.TELEPHOTO, "Straight posture adjusting sleeve cuff", ArmPose.ADJUST_JACKET, LegPose.SEATED_CROSSED, headY = 0.28f, prop = benchProp),
            SoloSpec("Chair Spin", LensKind.WIDE, "Sit backwards resting forearms on chair", ArmPose.TABLE_LEAN, LegPose.SEATED_ONE_UP, headTilt = -5f, headY = 0.27f, prop = railProp)
        )

        val walking = listOf(
            SoloSpec("Street Stride", LensKind.WIDE, "Natural mid-step walk with relaxed arms", ArmPose.RELAXED, LegPose.STRIDE_R, headTilt = 3f, x = 0.48f),
            SoloSpec("Crosswalk Glide", LensKind.WIDE, "Look across intersection while stepping", ArmPose.SHOULDER_BAG, LegPose.STRIDE_L, headTilt = -7f, x = 0.52f),
            SoloSpec("Walk Away Glance", LensKind.TELEPHOTO, "Step forward then peek back over shoulder", ArmPose.HAIR_TOUCH_R, LegPose.STRIDE_R, headTilt = -10f, lean = 3f),
            SoloSpec("Coffee Stroll", LensKind.WIDE, "Casual step while holding warm drink", ArmPose.HOLD_CUP, LegPose.STRIDE_L, headTilt = 4f),
            SoloSpec("Toward Camera", LensKind.TELEPHOTO, "Walk straight on with confident even rhythm", ArmPose.POCKETS, LegPose.STEP_FORWARD, shTilt = 2f),
            SoloSpec("Playful Skip", LensKind.WIDE, "Bounce lightly off back foot for energy", ArmPose.SWING_WIDE, LegPose.RUN_SKIP, lean = -5f, headTilt = 8f),
            SoloSpec("Coat Flow", LensKind.TELEPHOTO, "Slightly wider stride lets jacket flare", ArmPose.ADJUST_JACKET, LegPose.STRIDE_R, lean = 4f),
            SoloSpec("Diagonal Alley", LensKind.WIDE, "Enter from right third with open space ahead", ArmPose.POCKETS, LegPose.STRIDE_L, x = 0.60f, scale = 0.94f, headY = 0.24f),
            SoloSpec("Wave Mid-Walk", LensKind.WIDE, "Candid wave as you pass the frame", ArmPose.WAVE_R, LegPose.STRIDE_R, headTilt = 6f),
            SoloSpec("Lead Away", LensKind.WIDE, "Reach lightly forward walking toward horizon", ArmPose.REACH_FORWARD, LegPose.STRIDE_R, x = 0.44f, lean = 5f),
            SoloSpec("Wide Street Beat", LensKind.ULTRAWIDE, "Capture architecture around your full stride", ArmPose.SWING_WIDE, LegPose.STRIDE_L, headY = 0.28f, scale = 0.84f),
            SoloSpec("Golden Saunter", LensKind.TELEPHOTO, "Slow down near sunset for crisp rim light", ArmPose.HAIR_TOUCH_L, LegPose.STEP_FORWARD, headTilt = 5f)
        )

        val closeUps = if (female) listOf(
            SoloSpec("Selfie Top-Third", LensKind.SELFIE, "Eyes near top-third line · soft chin tilt", ArmPose.RELAXED, LegPose.NONE, headTilt = 6f, headY = 0.34f),
            SoloSpec("Chin Tuck Soft", LensKind.TELEPHOTO, "Finger tip softly under chin, 72mm bokeh", ArmPose.CHIN_REST_R, LegPose.NONE, headTilt = -7f, headY = 0.33f),
            SoloSpec("Hair Tuck", LensKind.TELEPHOTO, "Tuck loose strand behind ear", ArmPose.HAIR_TOUCH_R, LegPose.NONE, headTilt = 8f, headY = 0.33f),
            SoloSpec("Hands Frame", LensKind.SELFIE, "Cup cheeks playfully without hiding jawline", ArmPose.FACE_FRAME, LegPose.NONE, headTilt = 4f, headY = 0.34f),
            SoloSpec("Peace Close", LensKind.SELFIE, "Casual V-sign tilted past temple", ArmPose.PEACE_R, LegPose.NONE, headTilt = -8f, headY = 0.34f),
            SoloSpec("Over Shoulder Close", LensKind.TELEPHOTO, "Shoulder foreground creates depth & curve", ArmPose.COLLAR_TOUCH, LegPose.NONE, headTilt = 10f, shTilt = -8f, headY = 0.32f),
            SoloSpec("Golden Rim", LensKind.TELEPHOTO, "Angle cheek toward sunset for warm glow", ArmPose.HAIR_TOUCH_L, LegPose.NONE, headTilt = -9f, headY = 0.33f),
            SoloSpec("Soft Wave", LensKind.SELFIE, "Friendly close hello with relaxed eyes", ArmPose.WAVE_R, LegPose.NONE, headTilt = 5f, headY = 0.35f),
            SoloSpec("Coffee Sip", LensKind.TELEPHOTO, "Rim of cup near lower lip, eyes up", ArmPose.HOLD_CUP, LegPose.NONE, headTilt = 4f, headY = 0.32f),
            SoloSpec("Overhead Dream", LensKind.SELFIE, "Raise phone slightly higher for clean jaw", ArmPose.OVER_HEAD_R, LegPose.NONE, headTilt = 7f, headY = 0.37f),
            SoloSpec("Collar Detail", LensKind.TELEPHOTO, "Gentle touch at collarbone, serene gaze", ArmPose.COLLAR_TOUCH, LegPose.NONE, headTilt = -6f, headY = 0.33f),
            SoloSpec("Coat Hug Close", LensKind.TELEPHOTO, "Wrap arms gently around scarf or collar", ArmPose.HUG_SELF, LegPose.NONE, headTilt = 7f, headY = 0.34f),
            SoloSpec("Clean Headshot", LensKind.TELEPHOTO, "Shoulders angled 20°, eyes locked crisp", ArmPose.RELAXED, LegPose.NONE, shTilt = -3f, headY = 0.31f),
            SoloSpec("Mirror Glance", LensKind.SELFIE, "Subtle side-eye tilt with soft expression", ArmPose.HAIR_TOUCH_R, LegPose.NONE, headTilt = -10f, headY = 0.35f)
        ) else listOf(
            SoloSpec("Clean Selfie", LensKind.SELFIE, "Hold lens slightly above eye line · relax brow", ArmPose.RELAXED, LegPose.NONE, headTilt = -3f, headY = 0.34f),
            SoloSpec("Jaw Profile", LensKind.TELEPHOTO, "Turn chin 35° to catch clean rim shadow", ArmPose.COLLAR_TOUCH, LegPose.NONE, headTilt = 5f, headY = 0.32f),
            SoloSpec("Thoughtful Chin", LensKind.TELEPHOTO, "Light hand near jawline, calm eye line", ArmPose.CHIN_REST_R, LegPose.NONE, headTilt = -5f, headY = 0.33f),
            SoloSpec("Collar Pop", LensKind.TELEPHOTO, "Fingers touching jacket lapel for texture", ArmPose.ADJUST_JACKET, LegPose.NONE, headTilt = 4f, headY = 0.33f),
            SoloSpec("Hair Brush", LensKind.SELFIE, "Run hand casually through top of hair", ArmPose.HAIR_TOUCH_R, LegPose.NONE, headTilt = -6f, headY = 0.34f),
            SoloSpec("Headshot Pro", LensKind.TELEPHOTO, "Classic 72mm f/2.4 compression headshot", ArmPose.RELAXED, LegPose.NONE, shTilt = 2f, headY = 0.31f),
            SoloSpec("Casual Wave", LensKind.SELFIE, "Easy relaxed smile with raised greeting", ArmPose.WAVE_R, LegPose.NONE, headTilt = 4f, headY = 0.35f),
            SoloSpec("Warm Brew", LensKind.TELEPHOTO, "Hold coffee close while looking off-lens", ArmPose.HOLD_CUP, LegPose.NONE, headTilt = -4f, headY = 0.33f),
            SoloSpec("Low Confident", LensKind.WIDE, "Drop camera slightly below chin for presence", ArmPose.CROSSED, LegPose.NONE, headTilt = -3f, headY = 0.30f),
            SoloSpec("Side Laugh", LensKind.TELEPHOTO, "Natural candid chuckle toward side light", ArmPose.HAIR_TOUCH_L, LegPose.NONE, headTilt = 9f, headY = 0.33f),
            SoloSpec("Peace Minimal", LensKind.SELFIE, "Simple candid selfie tilted slightly left", ArmPose.PEACE_R, LegPose.NONE, headTilt = 6f, headY = 0.34f),
            SoloSpec("Over Shoulder Close", LensKind.TELEPHOTO, "Angled back shoulder, strong eye contact", ArmPose.POCKETS, LegPose.NONE, shTilt = -7f, headTilt = 8f, headY = 0.33f)
        )

        val prefix = cat.name.lowercase()
        val out = mutableListOf<PoseGuide>()
        fun addBatch(specs: List<SoloSpec>, sub: PoseSubCategory) {
            specs.forEachIndexed { idx, sp ->
                val fig = makeFigure(
                    cx = sp.x,
                    headY = sp.headY,
                    scale = sp.scale,
                    female = female,
                    armPose = sp.arm,
                    legPose = sp.leg,
                    torsoLeanDeg = sp.lean,
                    headTiltDeg = sp.headTilt,
                    shoulderTiltDeg = sp.shTilt
                )
                out += makePose(
                    id = "${prefix}_${sub.name.lowercase()}_$idx",
                    title = sp.title,
                    cat = cat,
                    sub = sub,
                    lens = sp.lens,
                    tip = sp.tip,
                    figures = listOf(fig),
                    props = listOfNotNull(sp.prop)
                )
            }
        }
        addBatch(standing, PoseSubCategory.STANDING)
        addBatch(sitting, PoseSubCategory.SITTING)
        addBatch(walking, PoseSubCategory.WALKING)
        addBatch(closeUps, PoseSubCategory.CLOSE_UP)
        return out
    }

    private fun buildCouplesList(): List<PoseGuide> {
        data class CoupleSpec(
            val title: String,
            val sub: PoseSubCategory,
            val lens: LensKind,
            val tip: String,
            val x1: Float = 0.38f, val y1: Float = 0.22f, val s1: Float = 0.94f,
            val x2: Float = 0.62f, val y2: Float = 0.25f, val s2: Float = 0.89f,
            val arm1: ArmPose = ArmPose.HUG_PARTNER_R, val leg1: LegPose = LegPose.STRAIGHT,
            val arm2: ArmPose = ArmPose.HUG_PARTNER_L, val leg2: LegPose = LegPose.CONTRAPPOSTO_L,
            val lean1: Float = 2f, val lean2: Float = -3f,
            val ht1: Float = 5f, val ht2: Float = -5f,
            val prop: Pair<PosePoint, PosePoint>? = null
        )

        val specs = listOf(
            // Standing (16)
            CoupleSpec("Cheek kiss", PoseSubCategory.STANDING, LensKind.TELEPHOTO, "Close heads together, sweet gentle kiss on cheek", x1 = 0.42f, y1 = 0.22f, x2 = 0.56f, y2 = 0.24f, arm1 = ArmPose.HUG_PARTNER_R, arm2 = ArmPose.COLLAR_TOUCH, lean1 = 7f, lean2 = -4f, ht1 = 12f, ht2 = -4f),
            CoupleSpec("Back hug", PoseSubCategory.STANDING, LensKind.TELEPHOTO, "Wrap arms around waist from behind, cheek near temple", x1 = 0.46f, y1 = 0.21f, s1 = 0.95f, x2 = 0.53f, y2 = 0.26f, s2 = 0.88f, arm1 = ArmPose.BACK_HUG, arm2 = ArmPose.HUG_SELF, lean1 = 2f, lean2 = -2f, ht1 = 6f, ht2 = -6f),
            CoupleSpec("Forehead touch", PoseSubCategory.STANDING, LensKind.TELEPHOTO, "Eyes closed, bridge of noses almost meeting", x1 = 0.41f, y1 = 0.23f, x2 = 0.59f, y2 = 0.24f, arm1 = ArmPose.HUG_PARTNER_R, arm2 = ArmPose.HUG_PARTNER_L, lean1 = 9f, lean2 = -9f, ht1 = 10f, ht2 = -10f),
            CoupleSpec("The twirl", PoseSubCategory.STANDING, LensKind.WIDE, "Lead raises hand while partner spins out gracefully", x1 = 0.34f, y1 = 0.21f, x2 = 0.68f, y2 = 0.24f, arm1 = ArmPose.REACH_FORWARD, arm2 = ArmPose.TWIRL_OUT, leg1 = LegPose.WIDE_STANCE, leg2 = LegPose.TWIRL_KICK, lean1 = -2f, lean2 = 8f),
            CoupleSpec("Piggyback", PoseSubCategory.STANDING, LensKind.WIDE, "Wide laughing joy; keep knees slightly bent", x1 = 0.50f, y1 = 0.26f, s1 = 0.92f, x2 = 0.50f, y2 = 0.14f, s2 = 0.80f, arm1 = ArmPose.BOTH_HIPS, leg1 = LegPose.WIDE_STANCE, arm2 = ArmPose.BOTH_ARMS_UP, leg2 = LegPose.SEATED_CROSSED, lean1 = 5f, lean2 = 2f),
            CoupleSpec("Front spin", PoseSubCategory.STANDING, LensKind.WIDE, "Hold hands wide and step apart laughing", x1 = 0.32f, y1 = 0.22f, x2 = 0.68f, y2 = 0.23f, arm1 = ArmPose.HAND_TO_PARTNER_R, arm2 = ArmPose.HAND_TO_PARTNER_L, leg1 = LegPose.STEP_FORWARD, leg2 = LegPose.CONTRAPPOSTO_R, lean1 = -5f, lean2 = 6f),
            CoupleSpec("Classic Embrace", PoseSubCategory.STANDING, LensKind.TELEPHOTO, "Soft waist hold, both faces angled to light", x1 = 0.43f, y1 = 0.22f, x2 = 0.57f, y2 = 0.24f, arm1 = ArmPose.HUG_PARTNER_R, arm2 = ArmPose.HUG_PARTNER_L, lean1 = 3f, lean2 = -3f),
            CoupleSpec("Shoulder Lean", PoseSubCategory.STANDING, LensKind.WIDE, "Rest chin lightly on partner's shoulder", x1 = 0.40f, y1 = 0.21f, x2 = 0.58f, y2 = 0.26f, arm1 = ArmPose.POCKETS, arm2 = ArmPose.HUG_PARTNER_L, lean2 = -8f, ht2 = -9f),
            CoupleSpec("Nose Boop", PoseSubCategory.STANDING, LensKind.TELEPHOTO, "Playful forehead tilt right before laughing", x1 = 0.41f, y1 = 0.23f, x2 = 0.58f, y2 = 0.24f, arm1 = ArmPose.FACE_FRAME, arm2 = ArmPose.HAIR_TOUCH_L, lean1 = 6f, lean2 = -6f, ht1 = 10f, ht2 = -8f),
            CoupleSpec("Wall Together", PoseSubCategory.STANDING, LensKind.WIDE, "Side-by-side leaning into textured brick wall", x1 = 0.36f, y1 = 0.22f, x2 = 0.60f, y2 = 0.24f, arm1 = ArmPose.POCKETS, arm2 = ArmPose.SHOULDER_WRAP_L, leg1 = LegPose.CROSSED_ANKLE, leg2 = LegPose.CONTRAPPOSTO_L, lean1 = -8f, lean2 = -6f, prop = wallProp),
            CoupleSpec("Dip Kiss", PoseSubCategory.STANDING, LensKind.WIDE, "Support partner waist securely for dramatic dip", x1 = 0.39f, y1 = 0.23f, x2 = 0.64f, y2 = 0.31f, arm1 = ArmPose.REACH_FORWARD, arm2 = ArmPose.OVER_HEAD_R, leg1 = LegPose.WIDE_STANCE, leg2 = LegPose.TWIRL_KICK, lean1 = 10f, lean2 = -18f),
            CoupleSpec("Arms Locked", PoseSubCategory.STANDING, LensKind.TELEPHOTO, "Look straight into camera with soft relaxed stance", x1 = 0.40f, y1 = 0.22f, x2 = 0.60f, y2 = 0.25f, arm1 = ArmPose.POCKETS, arm2 = ArmPose.HUG_PARTNER_L, leg1 = LegPose.STRAIGHT, leg2 = LegPose.CROSSED_ANKLE),
            CoupleSpec("Horizon Pair", PoseSubCategory.STANDING, LensKind.ULTRAWIDE, "Stand back-to-camera overlooking sunset view", x1 = 0.42f, y1 = 0.26f, s1 = 0.86f, x2 = 0.58f, y2 = 0.28f, s2 = 0.82f, arm1 = ArmPose.SHOULDER_WRAP_R, arm2 = ArmPose.HUG_PARTNER_L, lean1 = 2f, lean2 = -2f),
            CoupleSpec("Whisper Laugh", PoseSubCategory.STANDING, LensKind.TELEPHOTO, "Whisper something funny to catch genuine smile", x1 = 0.42f, y1 = 0.22f, x2 = 0.56f, y2 = 0.25f, arm1 = ArmPose.HUG_PARTNER_R, arm2 = ArmPose.PEACE_R, lean1 = 8f, lean2 = 2f, ht1 = 14f, ht2 = -5f),
            CoupleSpec("Railing Sunset", PoseSubCategory.STANDING, LensKind.WIDE, "Both lean forearms on railing close together", x1 = 0.40f, y1 = 0.24f, x2 = 0.60f, y2 = 0.26f, arm1 = ArmPose.TABLE_LEAN, arm2 = ArmPose.TABLE_LEAN, leg1 = LegPose.CROSSED_ANKLE, leg2 = LegPose.STRAIGHT, prop = railProp),
            CoupleSpec("Tall Frame Pair", PoseSubCategory.STANDING, LensKind.ULTRAWIDE, "Step back on 12mm to include arches & sky", x1 = 0.42f, y1 = 0.30f, s1 = 0.80f, x2 = 0.58f, y2 = 0.32f, s2 = 0.78f, arm1 = ArmPose.HAND_TO_PARTNER_R, arm2 = ArmPose.HAND_TO_PARTNER_L, leg1 = LegPose.WIDE_STANCE, leg2 = LegPose.CONTRAPPOSTO_L),

            // Sitting (12)
            CoupleSpec("Café Date", PoseSubCategory.SITTING, LensKind.WIDE, "Lean across table with coffees between you", x1 = 0.34f, y1 = 0.27f, x2 = 0.66f, y2 = 0.29f, arm1 = ArmPose.TABLE_LEAN, leg1 = LegPose.SEATED_EVEN, arm2 = ArmPose.HOLD_CUP, leg2 = LegPose.SEATED_EVEN, lean1 = 6f, lean2 = -5f, prop = tableProp),
            CoupleSpec("Bench Cuddle", PoseSubCategory.SITTING, LensKind.TELEPHOTO, "Close hips, wrap arm along shoulders", x1 = 0.42f, y1 = 0.27f, x2 = 0.58f, y2 = 0.30f, arm1 = ArmPose.SHOULDER_WRAP_R, leg1 = LegPose.SEATED_EVEN, arm2 = ArmPose.KNEE_REST, leg2 = LegPose.SEATED_CROSSED, lean2 = -7f, prop = benchProp),
            CoupleSpec("Stairs Side", PoseSubCategory.SITTING, LensKind.WIDE, "Sit diagonally on steps, knees relaxed", x1 = 0.38f, y1 = 0.27f, x2 = 0.62f, y2 = 0.32f, arm1 = ArmPose.KNEE_REST, leg1 = LegPose.STAIRS_STEP, arm2 = ArmPose.CHIN_REST_R, leg2 = LegPose.SEATED_ONE_UP, prop = stairProp),
            CoupleSpec("Back Rest Lean", PoseSubCategory.SITTING, LensKind.TELEPHOTO, "Partner rests head softly on chest/shoulder", x1 = 0.41f, y1 = 0.26f, x2 = 0.57f, y2 = 0.31f, arm1 = ArmPose.HUG_PARTNER_R, leg1 = LegPose.SEATED_EVEN, arm2 = ArmPose.HUG_SELF, leg2 = LegPose.SEATED_SIDE, lean2 = -10f, prop = benchProp),
            CoupleSpec("Toast Drinks", PoseSubCategory.SITTING, LensKind.WIDE, "Raise glasses gently toward center line", x1 = 0.35f, y1 = 0.28f, x2 = 0.65f, y2 = 0.29f, arm1 = ArmPose.HOLD_CUP, leg1 = LegPose.SEATED_EVEN, arm2 = ArmPose.HOLD_CUP, leg2 = LegPose.SEATED_CROSSED, prop = tableProp),
            CoupleSpec("Bar Stools Pair", PoseSubCategory.SITTING, LensKind.WIDE, "Sit turned slightly inward on tall stools", x1 = 0.37f, y1 = 0.25f, x2 = 0.63f, y2 = 0.27f, arm1 = ArmPose.HAND_TO_PARTNER_R, leg1 = LegPose.PERCHED_HIGH, arm2 = ArmPose.HAND_TO_PARTNER_L, leg2 = LegPose.PERCHED_HIGH, prop = benchProp),
            CoupleSpec("Bench Kiss", PoseSubCategory.SITTING, LensKind.TELEPHOTO, "Gentle lean-in kiss framed against park trees", x1 = 0.42f, y1 = 0.27f, x2 = 0.58f, y2 = 0.29f, arm1 = ArmPose.HUG_PARTNER_R, leg1 = LegPose.SEATED_SIDE, arm2 = ArmPose.HUG_PARTNER_L, leg2 = LegPose.SEATED_SIDE, lean1 = 9f, lean2 = -9f, prop = benchProp),
            CoupleSpec("Picnic Cozy", PoseSubCategory.SITTING, LensKind.WIDE, "Drop camera low near blanket level", x1 = 0.38f, y1 = 0.31f, x2 = 0.62f, y2 = 0.33f, arm1 = ArmPose.HUG_PARTNER_R, leg1 = LegPose.SEATED_ONE_UP, arm2 = ArmPose.HAIR_TOUCH_R, leg2 = LegPose.SEATED_SIDE, lean2 = -6f),
            CoupleSpec("Look Out Together", PoseSubCategory.SITTING, LensKind.ULTRAWIDE, "Seated away from camera facing sea or city", x1 = 0.42f, y1 = 0.30f, s1 = 0.88f, x2 = 0.58f, y2 = 0.32f, s2 = 0.84f, arm1 = ArmPose.SHOULDER_WRAP_R, leg1 = LegPose.SEATED_EVEN, arm2 = ArmPose.KNEE_REST, leg2 = LegPose.SEATED_EVEN, prop = benchProp),
            CoupleSpec("Table Hand Hold", PoseSubCategory.SITTING, LensKind.TELEPHOTO, "Hands linked across wooden café tabletop", x1 = 0.36f, y1 = 0.27f, x2 = 0.64f, y2 = 0.29f, arm1 = ArmPose.TABLE_LEAN, leg1 = LegPose.SEATED_EVEN, arm2 = ArmPose.TABLE_LEAN, leg2 = LegPose.SEATED_CROSSED, prop = tableProp),
            CoupleSpec("Curb Candid", PoseSubCategory.SITTING, LensKind.WIDE, "Laugh together on golden hour sidewalk curb", x1 = 0.40f, y1 = 0.30f, x2 = 0.60f, y2 = 0.32f, arm1 = ArmPose.POCKETS, leg1 = LegPose.STAIRS_STEP, arm2 = ArmPose.PEACE_R, leg2 = LegPose.SEATED_EVEN),
            CoupleSpec("Chair Lounge", PoseSubCategory.SITTING, LensKind.WIDE, "One sits while partner leans on armrest", x1 = 0.38f, y1 = 0.28f, x2 = 0.62f, y2 = 0.22f, arm1 = ArmPose.KNEE_REST, leg1 = LegPose.SEATED_CROSSED, arm2 = ArmPose.HAND_ON_HIP_R, leg2 = LegPose.CONTRAPPOSTO_L, prop = benchProp),

            // Walking (14)
            CoupleSpec("Follow me", PoseSubCategory.WALKING, LensKind.WIDE, "Lead partner reaches back hand pulling toward lens", x1 = 0.36f, y1 = 0.24f, s1 = 0.90f, x2 = 0.64f, y2 = 0.20f, s2 = 0.98f, arm1 = ArmPose.REACH_FORWARD, leg1 = LegPose.STRIDE_R, arm2 = ArmPose.HAND_TO_PARTNER_L, leg2 = LegPose.STRIDE_L, lean1 = 7f, lean2 = -4f),
            CoupleSpec("Hand-in-hand walk", PoseSubCategory.WALKING, LensKind.WIDE, "Easy relaxed steps swinging linked hands", x1 = 0.38f, y1 = 0.21f, x2 = 0.62f, y2 = 0.23f, arm1 = ArmPose.HAND_TO_PARTNER_R, leg1 = LegPose.STRIDE_R, arm2 = ArmPose.HAND_TO_PARTNER_L, leg2 = LegPose.STRIDE_L),
            CoupleSpec("Walk & Look", PoseSubCategory.WALKING, LensKind.TELEPHOTO, "Walk straight on while exchanging glances", x1 = 0.39f, y1 = 0.21f, x2 = 0.61f, y2 = 0.24f, arm1 = ArmPose.HAND_TO_PARTNER_R, leg1 = LegPose.STEP_FORWARD, arm2 = ArmPose.HAND_TO_PARTNER_L, leg2 = LegPose.STEP_FORWARD, ht1 = 10f, ht2 = -10f),
            CoupleSpec("Skip Together", PoseSubCategory.WALKING, LensKind.WIDE, "Fun playful bounce toward open frame", x1 = 0.36f, y1 = 0.21f, x2 = 0.64f, y2 = 0.23f, arm1 = ArmPose.SWING_WIDE, leg1 = LegPose.RUN_SKIP, arm2 = ArmPose.SWING_WIDE, leg2 = LegPose.RUN_SKIP, lean1 = -4f, lean2 = 5f),
            CoupleSpec("Street Away", PoseSubCategory.WALKING, LensKind.WIDE, "Walk away down alley arm-in-arm", x1 = 0.42f, y1 = 0.25f, s1 = 0.86f, x2 = 0.58f, y2 = 0.27f, s2 = 0.82f, arm1 = ArmPose.HUG_PARTNER_R, leg1 = LegPose.STRIDE_R, arm2 = ArmPose.HUG_PARTNER_L, leg2 = LegPose.STRIDE_L),
            CoupleSpec("Crosswalk Stride", PoseSubCategory.WALKING, LensKind.WIDE, "Timed mid-stride crossing street lines", x1 = 0.37f, y1 = 0.21f, x2 = 0.63f, y2 = 0.23f, arm1 = ArmPose.SHOULDER_WRAP_R, leg1 = LegPose.STRIDE_R, arm2 = ArmPose.HUG_PARTNER_L, leg2 = LegPose.STRIDE_R),
            CoupleSpec("Side Glance Stroll", PoseSubCategory.WALKING, LensKind.TELEPHOTO, "One looks forward, partner turns smiling", x1 = 0.38f, y1 = 0.21f, x2 = 0.62f, y2 = 0.24f, arm1 = ArmPose.POCKETS, leg1 = LegPose.STRIDE_L, arm2 = ArmPose.SHOULDER_BAG, leg2 = LegPose.STRIDE_R, ht2 = -9f),
            CoupleSpec("Run Away Laugh", PoseSubCategory.WALKING, LensKind.WIDE, "Burst mode shines for energetic sprint away", x1 = 0.36f, y1 = 0.24f, s1 = 0.86f, x2 = 0.64f, y2 = 0.25f, s2 = 0.84f, arm1 = ArmPose.HAND_TO_PARTNER_R, leg1 = LegPose.RUN_SKIP, arm2 = ArmPose.HAND_TO_PARTNER_L, leg2 = LegPose.RUN_SKIP, lean1 = 8f, lean2 = 8f),
            CoupleSpec("Swing Step", PoseSubCategory.WALKING, LensKind.WIDE, "Kick inner feet playfully on count of three", x1 = 0.36f, y1 = 0.22f, x2 = 0.64f, y2 = 0.24f, arm1 = ArmPose.HAND_TO_PARTNER_R, leg1 = LegPose.TWIRL_KICK, arm2 = ArmPose.HAND_TO_PARTNER_L, leg2 = LegPose.TWIRL_KICK),
            CoupleSpec("Coffee Walk", PoseSubCategory.WALKING, LensKind.WIDE, "Sunday morning stroll with drinks in hand", x1 = 0.37f, y1 = 0.21f, x2 = 0.63f, y2 = 0.23f, arm1 = ArmPose.HOLD_CUP, leg1 = LegPose.STRIDE_R, arm2 = ArmPose.HOLD_CUP, leg2 = LegPose.STRIDE_L),
            CoupleSpec("Over Shoulder Walk", PoseSubCategory.WALKING, LensKind.TELEPHOTO, "Keep walking away then turn heads at once", x1 = 0.40f, y1 = 0.22f, x2 = 0.60f, y2 = 0.24f, arm1 = ArmPose.HAND_TO_PARTNER_R, leg1 = LegPose.STEP_FORWARD, arm2 = ArmPose.HAND_TO_PARTNER_L, leg2 = LegPose.STEP_FORWARD, ht1 = -10f, ht2 = 10f),
            CoupleSpec("Wide Beach Walk", PoseSubCategory.WALKING, LensKind.ULTRAWIDE, "Give wide horizon space around both figures", x1 = 0.38f, y1 = 0.30f, s1 = 0.78f, x2 = 0.62f, y2 = 0.32f, s2 = 0.75f, arm1 = ArmPose.HAND_TO_PARTNER_R, leg1 = LegPose.STRIDE_R, arm2 = ArmPose.HAND_TO_PARTNER_L, leg2 = LegPose.STRIDE_L),
            CoupleSpec("Coat Stroll", PoseSubCategory.WALKING, LensKind.TELEPHOTO, "Linked arms walking crisp downtown street", x1 = 0.40f, y1 = 0.21f, x2 = 0.60f, y2 = 0.23f, arm1 = ArmPose.HUG_PARTNER_R, leg1 = LegPose.STRIDE_L, arm2 = ArmPose.ADJUST_JACKET, leg2 = LegPose.STRIDE_R),
            CoupleSpec("Step Curb Sync", PoseSubCategory.WALKING, LensKind.WIDE, "Step off curb together for dynamic diagonals", x1 = 0.38f, y1 = 0.20f, x2 = 0.62f, y2 = 0.24f, arm1 = ArmPose.HAND_TO_PARTNER_R, leg1 = LegPose.STAIRS_STEP, arm2 = ArmPose.HAND_TO_PARTNER_L, leg2 = LegPose.STRIDE_R, prop = stairProp),

            // Close-ups (12)
            CoupleSpec("Selfie Cheek", PoseSubCategory.CLOSE_UP, LensKind.SELFIE, "Bring temples close together near top third", x1 = 0.39f, y1 = 0.32f, s1 = 0.94f, x2 = 0.61f, y2 = 0.35f, s2 = 0.90f, arm1 = ArmPose.RELAXED, leg1 = LegPose.NONE, arm2 = ArmPose.PEACE_R, leg2 = LegPose.NONE, ht1 = 7f, ht2 = -7f),
            CoupleSpec("Forehead Close", PoseSubCategory.CLOSE_UP, LensKind.TELEPHOTO, "Soft tight 72mm close-up, eyes gently closed", x1 = 0.39f, y1 = 0.32f, s1 = 0.96f, x2 = 0.61f, y2 = 0.34f, s2 = 0.94f, arm1 = ArmPose.FACE_FRAME, leg1 = LegPose.NONE, arm2 = ArmPose.HUG_PARTNER_L, leg2 = LegPose.NONE, lean1 = 8f, lean2 = -8f, ht1 = 10f, ht2 = -10f),
            CoupleSpec("Kiss on Temple", PoseSubCategory.CLOSE_UP, LensKind.TELEPHOTO, "One eyes closed smiling, warm side rim light", x1 = 0.40f, y1 = 0.31f, s1 = 0.96f, x2 = 0.59f, y2 = 0.36f, s2 = 0.90f, arm1 = ArmPose.HUG_PARTNER_R, leg1 = LegPose.NONE, arm2 = ArmPose.COLLAR_TOUCH, leg2 = LegPose.NONE, lean1 = 9f, ht1 = 12f),
            CoupleSpec("Laughing Close", PoseSubCategory.CLOSE_UP, LensKind.SELFIE, "Turn cheeks inward laughing spontaneously", x1 = 0.39f, y1 = 0.33f, s1 = 0.92f, x2 = 0.61f, y2 = 0.35f, s2 = 0.90f, arm1 = ArmPose.HAIR_TOUCH_L, leg1 = LegPose.NONE, arm2 = ArmPose.CHIN_REST_R, leg2 = LegPose.NONE, ht1 = -10f, ht2 = 10f),
            CoupleSpec("Chin on Shoulder", PoseSubCategory.CLOSE_UP, LensKind.TELEPHOTO, "Stack vertical depth for cinematic portrait", x1 = 0.46f, y1 = 0.28f, s1 = 0.92f, x2 = 0.54f, y2 = 0.38f, s2 = 0.90f, arm1 = ArmPose.BACK_HUG, leg1 = LegPose.NONE, arm2 = ArmPose.HUG_SELF, leg2 = LegPose.NONE),
            CoupleSpec("Silly Selfie", PoseSubCategory.CLOSE_UP, LensKind.SELFIE, "Playful peace sign & cheeky head tilt", x1 = 0.38f, y1 = 0.33f, s1 = 0.92f, x2 = 0.62f, y2 = 0.36f, s2 = 0.88f, arm1 = ArmPose.PEACE_R, leg1 = LegPose.NONE, arm2 = ArmPose.WAVE_R, leg2 = LegPose.NONE, ht1 = -8f, ht2 = 9f),
            CoupleSpec("Close Gaze", PoseSubCategory.CLOSE_UP, LensKind.TELEPHOTO, "Both look softly into each other's eyes", x1 = 0.38f, y1 = 0.33f, s1 = 0.95f, x2 = 0.62f, y2 = 0.34f, s2 = 0.93f, arm1 = ArmPose.COLLAR_TOUCH, leg1 = LegPose.NONE, arm2 = ArmPose.COLLAR_TOUCH, leg2 = LegPose.NONE, ht1 = 12f, ht2 = -12f),
            CoupleSpec("Hand Frame Pair", PoseSubCategory.CLOSE_UP, LensKind.SELFIE, "Rest chins near hands, symmetric cute vibe", x1 = 0.38f, y1 = 0.34f, s1 = 0.90f, x2 = 0.62f, y2 = 0.35f, s2 = 0.88f, arm1 = ArmPose.CHIN_REST_R, leg1 = LegPose.NONE, arm2 = ArmPose.FACE_FRAME, leg2 = LegPose.NONE),
            CoupleSpec("Golden Rim Pair", PoseSubCategory.CLOSE_UP, LensKind.TELEPHOTO, "Position setting sun slightly behind shoulders", x1 = 0.40f, y1 = 0.33f, s1 = 0.94f, x2 = 0.60f, y2 = 0.35f, s2 = 0.90f, arm1 = ArmPose.HUG_PARTNER_R, leg1 = LegPose.NONE, arm2 = ArmPose.HAIR_TOUCH_R, leg2 = LegPose.NONE),
            CoupleSpec("Coffee Toast Close", PoseSubCategory.CLOSE_UP, LensKind.TELEPHOTO, "Clink warm cups slightly below chin", x1 = 0.37f, y1 = 0.33f, s1 = 0.90f, x2 = 0.63f, y2 = 0.35f, s2 = 0.88f, arm1 = ArmPose.HOLD_CUP, leg1 = LegPose.NONE, arm2 = ArmPose.HOLD_CUP, leg2 = LegPose.NONE),
            CoupleSpec("Mirror Reflection", PoseSubCategory.CLOSE_UP, LensKind.SELFIE, "Keep phones low, soft eye line reflection", x1 = 0.40f, y1 = 0.34f, s1 = 0.90f, x2 = 0.60f, y2 = 0.36f, s2 = 0.88f, arm1 = ArmPose.SHOULDER_WRAP_R, leg1 = LegPose.NONE, arm2 = ArmPose.HAIR_TOUCH_R, leg2 = LegPose.NONE),
            CoupleSpec("Quiet Profile", PoseSubCategory.CLOSE_UP, LensKind.TELEPHOTO, "One face turned away in soft bokeh depth", x1 = 0.41f, y1 = 0.32f, s1 = 0.95f, x2 = 0.60f, y2 = 0.36f, s2 = 0.90f, arm1 = ArmPose.HUG_PARTNER_R, leg1 = LegPose.NONE, arm2 = ArmPose.COLLAR_TOUCH, leg2 = LegPose.NONE, ht2 = -12f)
        )

        return specs.mapIndexed { idx, sp ->
            val f1 = makeFigure(
                cx = sp.x1, headY = sp.y1, scale = sp.s1, female = false,
                armPose = sp.arm1, legPose = sp.leg1, torsoLeanDeg = sp.lean1, headTiltDeg = sp.ht1, depth = 0
            )
            val f2 = makeFigure(
                cx = sp.x2, headY = sp.y2, scale = sp.s2, female = true,
                armPose = sp.arm2, legPose = sp.leg2, torsoLeanDeg = sp.lean2, headTiltDeg = sp.ht2, depth = 1
            )
            makePose(
                id = "couples_${sp.sub.name.lowercase()}_$idx",
                title = sp.title,
                cat = PoseCategory.COUPLES,
                sub = sp.sub,
                lens = sp.lens,
                tip = sp.tip,
                figures = listOf(f1, f2),
                props = listOfNotNull(sp.prop)
            )
        }
    }

    private fun buildFriendsList(): List<PoseGuide> {
        val out = mutableListOf<PoseGuide>()

        // Helper for 3 or 4 friend lineup variations
        fun trio(
            idx: Int, title: String, sub: PoseSubCategory, lens: LensKind, tip: String,
            arms: Triple<ArmPose, ArmPose, ArmPose>,
            legs: Triple<LegPose, LegPose, LegPose>,
            yOffsets: Triple<Float, Float, Float> = Triple(0.24f, 0.21f, 0.24f),
            scale: Float = 0.86f,
            prop: Pair<PosePoint, PosePoint>? = null
        ) {
            val f1 = makeFigure(0.26f, yOffsets.first, scale, true, arms.first, legs.first, torsoLeanDeg = 4f, headTiltDeg = 4f, depth = 0)
            val f2 = makeFigure(0.50f, yOffsets.second, scale * 1.04f, false, arms.second, legs.second, depth = 1)
            val f3 = makeFigure(0.74f, yOffsets.third, scale, true, arms.third, legs.third, torsoLeanDeg = -4f, headTiltDeg = -4f, depth = 0)
            out += makePose("friends_${sub.name.lowercase()}_t$idx", title, PoseCategory.FRIENDS, sub, lens, tip, listOf(f1, f2, f3), listOfNotNull(prop))
        }

        fun quad(
            idx: Int, title: String, sub: PoseSubCategory, lens: LensKind, tip: String,
            armL: ArmPose, armM1: ArmPose, armM2: ArmPose, armR: ArmPose,
            leg: LegPose,
            yBase: Float = 0.26f,
            scale: Float = 0.78f,
            prop: Pair<PosePoint, PosePoint>? = null
        ) {
            val figs = listOf(
                makeFigure(0.18f, yBase + 0.01f, scale, true, armL, leg, torsoLeanDeg = 4f, depth = 0),
                makeFigure(0.39f, yBase - 0.01f, scale * 1.02f, false, armM1, leg, depth = 1),
                makeFigure(0.61f, yBase, scale, true, armM2, leg, depth = 1),
                makeFigure(0.82f, yBase + 0.02f, scale, false, armR, leg, torsoLeanDeg = -4f, depth = 0)
            )
            out += makePose("friends_${sub.name.lowercase()}_q$idx", title, PoseCategory.FRIENDS, sub, lens, tip, figs, listOfNotNull(prop))
        }

        // Standing (16)
        trio(0, "Trio Huddle", PoseSubCategory.STANDING, LensKind.WIDE, "Pull shoulders tight so there are zero gaps", Triple(ArmPose.HUG_PARTNER_R, ArmPose.SHOULDER_WRAP_L, ArmPose.HUG_PARTNER_L), Triple(LegPose.CONTRAPPOSTO_R, LegPose.STRAIGHT, LegPose.CONTRAPPOSTO_L))
        trio(1, "V-Formation", PoseSubCategory.STANDING, LensKind.WIDE, "Center friend steps forward slightly for depth", Triple(ArmPose.HAND_ON_HIP_L, ArmPose.BOTH_HIPS, ArmPose.HAND_ON_HIP_R), Triple(LegPose.CROSSED_ANKLE, LegPose.WIDE_STANCE, LegPose.CROSSED_ANKLE))
        trio(2, "Squad Arms Up", PoseSubCategory.STANDING, LensKind.ULTRAWIDE, "Drop to low angle on 12mm for festival energy", Triple(ArmPose.BOTH_ARMS_UP, ArmPose.BOTH_ARMS_UP, ArmPose.BOTH_ARMS_UP), Triple(LegPose.WIDE_STANCE, LegPose.RUN_SKIP, LegPose.WIDE_STANCE), yOffsets = Triple(0.28f, 0.25f, 0.28f), scale = 0.80f)
        trio(3, "Editorial Trio", PoseSubCategory.STANDING, LensKind.TELEPHOTO, "Mix looking left, center, and slightly away", Triple(ArmPose.CROSSED, ArmPose.POCKETS, ArmPose.ADJUST_JACKET), Triple(LegPose.STRAIGHT, LegPose.CONTRAPPOSTO_L, LegPose.CONTRAPPOSTO_R))
        trio(4, "Wall Crew", PoseSubCategory.STANDING, LensKind.WIDE, "Spread slightly down alley wall for leading lines", Triple(ArmPose.POCKETS, ArmPose.CROSSED, ArmPose.HAND_ON_HIP_R), Triple(LegPose.CROSSED_ANKLE, LegPose.STEP_FORWARD, LegPose.CROSSED_ANKLE), prop = wallProp)
        trio(5, "Jump Shot", PoseSubCategory.STANDING, LensKind.ULTRAWIDE, "Use Burst mode and shoot from knees!", Triple(ArmPose.WAVE_R, ArmPose.BOTH_ARMS_UP, ArmPose.TWIRL_OUT), Triple(LegPose.RUN_SKIP, LegPose.TWIRL_KICK, LegPose.RUN_SKIP), yOffsets = Triple(0.22f, 0.18f, 0.22f), scale = 0.82f)
        trio(6, "Railing Lineup", PoseSubCategory.STANDING, LensKind.WIDE, "Elbows lined up on overlook rail", Triple(ArmPose.TABLE_LEAN, ArmPose.TABLE_LEAN, ArmPose.TABLE_LEAN), Triple(LegPose.CROSSED_ANKLE, LegPose.STRAIGHT, LegPose.CONTRAPPOSTO_L), prop = railProp)
        trio(7, "Back View Crew", PoseSubCategory.STANDING, LensKind.ULTRAWIDE, "Face sunset together with shoulders wrapped", Triple(ArmPose.SHOULDER_WRAP_R, ArmPose.SHOULDER_WRAP_R, ArmPose.HUG_PARTNER_L), Triple(LegPose.WIDE_STANCE, LegPose.STRAIGHT, LegPose.WIDE_STANCE), scale = 0.82f)
        trio(8, "Laughing Trio", PoseSubCategory.STANDING, LensKind.TELEPHOTO, "Middle friend tells a quick joke on 3", Triple(ArmPose.HAIR_TOUCH_L, ArmPose.WAVE_R, ArmPose.PEACE_R), Triple(LegPose.CONTRAPPOSTO_L, LegPose.WIDE_STANCE, LegPose.CONTRAPPOSTO_R))
        trio(9, "Power Stance", PoseSubCategory.STANDING, LensKind.WIDE, "Confident album-cover stance at staggered heights", Triple(ArmPose.BOTH_HIPS, ArmPose.CROSSED, ArmPose.POCKETS), Triple(LegPose.WIDE_STANCE, LegPose.WIDE_STANCE, LegPose.WIDE_STANCE))
        quad(0, "Fab Four Line", PoseSubCategory.STANDING, LensKind.ULTRAWIDE, "Keep outer friends angled slightly inward", ArmPose.HAND_ON_HIP_L, ArmPose.SHOULDER_WRAP_R, ArmPose.HUG_PARTNER_L, ArmPose.POCKETS, LegPose.STRAIGHT)
        quad(1, "Four Cheers", PoseSubCategory.STANDING, LensKind.ULTRAWIDE, "Raise drinks/hands inward for energetic shot", ArmPose.WAVE_R, ArmPose.HOLD_CUP, ArmPose.HOLD_CUP, ArmPose.WAVE_R, LegPose.WIDE_STANCE)
        quad(2, "Squad Arms Linked", PoseSubCategory.STANDING, LensKind.ULTRAWIDE, "Pull close shoulder-to-shoulder for tight framing", ArmPose.HUG_PARTNER_R, ArmPose.SHOULDER_WRAP_R, ArmPose.SHOULDER_WRAP_L, ArmPose.HUG_PARTNER_L, LegPose.CONTRAPPOSTO_L)
        quad(3, "Classic Four", PoseSubCategory.STANDING, LensKind.WIDE, "Stagger feet naturally so pose feels candid", ArmPose.POCKETS, ArmPose.CROSSED, ArmPose.HAND_ON_HIP_R, ArmPose.RELAXED, LegPose.CROSSED_ANKLE)
        quad(4, "Four Jump", PoseSubCategory.STANDING, LensKind.ULTRAWIDE, "Shoot with Burst ×15 so everyone peaks mid-air", ArmPose.BOTH_ARMS_UP, ArmPose.WAVE_R, ArmPose.TWIRL_OUT, ArmPose.BOTH_ARMS_UP, LegPose.RUN_SKIP, yBase = 0.22f)
        quad(5, "Horizon Squad", PoseSubCategory.STANDING, LensKind.ULTRAWIDE, "Line up back-to-camera overlooking scenic ridge", ArmPose.SHOULDER_WRAP_R, ArmPose.RELAXED, ArmPose.RELAXED, ArmPose.HUG_PARTNER_L, LegPose.WIDE_STANCE, yBase = 0.30f, scale = 0.74f)

        // Sitting (12)
        trio(10, "Café Trio", PoseSubCategory.SITTING, LensKind.WIDE, "Crowd close behind cups for warm energy", Triple(ArmPose.HOLD_CUP, ArmPose.TABLE_LEAN, ArmPose.HOLD_CUP), Triple(LegPose.SEATED_EVEN, LegPose.SEATED_EVEN, LegPose.SEATED_EVEN), yOffsets = Triple(0.29f, 0.27f, 0.29f), prop = tableProp)
        trio(11, "Bench Buddies", PoseSubCategory.SITTING, LensKind.WIDE, "Lean inward slightly to stay inside 4:5 crop", Triple(ArmPose.KNEE_REST, ArmPose.SHOULDER_WRAP_R, ArmPose.HAIR_TOUCH_R), Triple(LegPose.SEATED_CROSSED, LegPose.SEATED_EVEN, LegPose.SEATED_SIDE), yOffsets = Triple(0.29f, 0.28f, 0.30f), prop = benchProp)
        trio(12, "Stair Crew", PoseSubCategory.SITTING, LensKind.WIDE, "Use stair diagonal heights so every face pops", Triple(ArmPose.CHIN_REST_R, ArmPose.KNEE_REST, ArmPose.PEACE_R), Triple(LegPose.STAIRS_STEP, LegPose.SEATED_EVEN, LegPose.SEATED_ONE_UP), yOffsets = Triple(0.24f, 0.29f, 0.34f), prop = stairProp)
        trio(13, "Toast Night", PoseSubCategory.SITTING, LensKind.WIDE, "Hold drinks high near center third", Triple(ArmPose.HOLD_CUP, ArmPose.HOLD_CUP, ArmPose.HOLD_CUP), Triple(LegPose.SEATED_EVEN, LegPose.SEATED_CROSSED, LegPose.SEATED_EVEN), yOffsets = Triple(0.28f, 0.27f, 0.28f), prop = tableProp)
        trio(14, "Stool Hang", PoseSubCategory.SITTING, LensKind.WIDE, "Stagger knees slightly toward lens", Triple(ArmPose.POCKETS, ArmPose.WAVE_R, ArmPose.HAND_ON_HIP_R), Triple(LegPose.PERCHED_HIGH, LegPose.PERCHED_HIGH, LegPose.PERCHED_HIGH), yOffsets = Triple(0.27f, 0.25f, 0.27f), prop = benchProp)
        trio(15, "Picnic Circle", PoseSubCategory.SITTING, LensKind.WIDE, "Angle knees inward around food spread", Triple(ArmPose.TABLE_LEAN, ArmPose.HOLD_CUP, ArmPose.KNEE_REST), Triple(LegPose.SEATED_ONE_UP, LegPose.SEATED_SIDE, LegPose.SEATED_CROSSED), yOffsets = Triple(0.32f, 0.30f, 0.32f))
        trio(16, "Curb Chill", PoseSubCategory.SITTING, LensKind.WIDE, "Low waist-high shot for authentic street feel", Triple(ArmPose.TABLE_LEAN, ArmPose.CROSSED, ArmPose.TABLE_LEAN), Triple(LegPose.SEATED_EVEN, LegPose.STAIRS_STEP, LegPose.SEATED_EVEN), yOffsets = Triple(0.31f, 0.30f, 0.31f))
        trio(17, "Booth Laugh", PoseSubCategory.SITTING, LensKind.WIDE, "Rest elbows along tabletop and look right", Triple(ArmPose.CHIN_REST_R, ArmPose.HAIR_TOUCH_R, ArmPose.HOLD_CUP), Triple(LegPose.SEATED_EVEN, LegPose.SEATED_EVEN, LegPose.SEATED_EVEN), yOffsets = Triple(0.29f, 0.28f, 0.29f), prop = tableProp)
        quad(6, "Four on Steps", PoseSubCategory.SITTING, LensKind.ULTRAWIDE, "Pair two high and two lower for triangle balance", ArmPose.KNEE_REST, ArmPose.PEACE_R, ArmPose.CHIN_REST_R, ArmPose.TABLE_LEAN, LegPose.STAIRS_STEP, yBase = 0.30f, prop = stairProp)
        quad(7, "Table Feast", PoseSubCategory.SITTING, LensKind.ULTRAWIDE, "Shoot slightly overhead to show everyone & dishes", ArmPose.HOLD_CUP, ArmPose.TABLE_LEAN, ArmPose.HOLD_CUP, ArmPose.WAVE_R, LegPose.SEATED_EVEN, yBase = 0.30f, prop = tableProp)
        quad(8, "Bench Four", PoseSubCategory.SITTING, LensKind.ULTRAWIDE, "Tight shoulders on park bench at sunset", ArmPose.HUG_PARTNER_R, ArmPose.SHOULDER_WRAP_R, ArmPose.SHOULDER_WRAP_L, ArmPose.HUG_PARTNER_L, LegPose.SEATED_EVEN, yBase = 0.31f, prop = benchProp)
        quad(9, "Rooftop Crew", PoseSubCategory.SITTING, LensKind.ULTRAWIDE, "Sit back-to-camera overlooking evening skyline", ArmPose.RELAXED, ArmPose.SHOULDER_WRAP_R, ArmPose.RELAXED, ArmPose.KNEE_REST, LegPose.PERCHED_HIGH, yBase = 0.31f, prop = railProp)

        // Walking (12)
        trio(18, "Abbey Stride", PoseSubCategory.WALKING, LensKind.WIDE, "Match step rhythm across crosswalk lines", Triple(ArmPose.RELAXED, ArmPose.POCKETS, ArmPose.SHOULDER_BAG), Triple(LegPose.STRIDE_R, LegPose.STRIDE_R, LegPose.STRIDE_R))
        trio(19, "Linked Walk", PoseSubCategory.WALKING, LensKind.WIDE, "Swing hands gently stepping straight toward lens", Triple(ArmPose.HAND_TO_PARTNER_R, ArmPose.SWING_WIDE, ArmPose.HAND_TO_PARTNER_L), Triple(LegPose.STRIDE_R, LegPose.STEP_FORWARD, LegPose.STRIDE_L))
        trio(20, "Look Back Trio", PoseSubCategory.WALKING, LensKind.WIDE, "Walk ahead then turn heads back smiling", Triple(ArmPose.HAIR_TOUCH_L, ArmPose.SHOULDER_WRAP_R, ArmPose.HAIR_TOUCH_R), Triple(LegPose.STRIDE_L, LegPose.STRIDE_R, LegPose.STRIDE_L))
        trio(21, "Street Skip", PoseSubCategory.WALKING, LensKind.WIDE, "Playful skip energy — use fast shutter!", Triple(ArmPose.WAVE_R, ArmPose.BOTH_ARMS_UP, ArmPose.PEACE_R), Triple(LegPose.RUN_SKIP, LegPose.RUN_SKIP, LegPose.RUN_SKIP))
        trio(22, "Alley Stroll", PoseSubCategory.WALKING, LensKind.TELEPHOTO, "Compress narrow street background at 72mm", Triple(ArmPose.HOLD_CUP, ArmPose.POCKETS, ArmPose.ADJUST_JACKET), Triple(LegPose.STEP_FORWARD, LegPose.STRIDE_L, LegPose.STEP_FORWARD))
        trio(23, "Wide March", PoseSubCategory.WALKING, LensKind.ULTRAWIDE, "Give open negative space around crew", Triple(ArmPose.SWING_WIDE, ArmPose.SWING_WIDE, ArmPose.SWING_WIDE), Triple(LegPose.STRIDE_R, LegPose.STRIDE_L, LegPose.STRIDE_R), scale = 0.78f, yOffsets = Triple(0.30f, 0.28f, 0.30f))
        trio(24, "Coffee Crew Walk", PoseSubCategory.WALKING, LensKind.WIDE, "Candid morning walk with drinks lifted", Triple(ArmPose.HOLD_CUP, ArmPose.HOLD_CUP, ArmPose.HOLD_CUP), Triple(LegPose.STRIDE_R, LegPose.STEP_FORWARD, LegPose.STRIDE_L))
        trio(25, "Away Sunset", PoseSubCategory.WALKING, LensKind.ULTRAWIDE, "Walk together toward fading horizon light", Triple(ArmPose.SHOULDER_WRAP_R, ArmPose.SHOULDER_WRAP_R, ArmPose.HUG_PARTNER_L), Triple(LegPose.STRIDE_L, LegPose.STRIDE_R, LegPose.STRIDE_L), scale = 0.80f, yOffsets = Triple(0.30f, 0.28f, 0.30f))
        quad(10, "Four Crosswalk", PoseSubCategory.WALKING, LensKind.ULTRAWIDE, "Stagger spacing evenly across zebra lines", ArmPose.RELAXED, ArmPose.POCKETS, ArmPose.HOLD_CUP, ArmPose.SHOULDER_BAG, LegPose.STRIDE_R, yBase = 0.26f)
        quad(11, "Four Run", PoseSubCategory.WALKING, LensKind.ULTRAWIDE, "Sprint lightly toward lens laughing!", ArmPose.WAVE_R, ArmPose.SWING_WIDE, ArmPose.BOTH_ARMS_UP, ArmPose.WAVE_R, LegPose.RUN_SKIP, yBase = 0.25f)
        quad(12, "Linked Four Walk", PoseSubCategory.WALKING, LensKind.ULTRAWIDE, "Hands swung wide across full street", ArmPose.HAND_TO_PARTNER_R, ArmPose.SWING_WIDE, ArmPose.SWING_WIDE, ArmPose.HAND_TO_PARTNER_L, LegPose.STRIDE_L, yBase = 0.27f)
        quad(13, "Evening Stroll", PoseSubCategory.WALKING, LensKind.WIDE, "Relaxed candid glide down neon sidewalk", ArmPose.POCKETS, ArmPose.SHOULDER_WRAP_R, ArmPose.HUG_PARTNER_L, ArmPose.POCKETS, LegPose.STEP_FORWARD, yBase = 0.26f)

        // Close-ups (10)
        trio(26, "Group Selfie", PoseSubCategory.CLOSE_UP, LensKind.SELFIE, "Front 21mm fits all 3 faces comfortably", Triple(ArmPose.PEACE_R, ArmPose.RELAXED, ArmPose.WAVE_R), Triple(LegPose.NONE, LegPose.NONE, LegPose.NONE), yOffsets = Triple(0.37f, 0.31f, 0.37f), scale = 0.82f)
        trio(27, "Cheek Stack", PoseSubCategory.CLOSE_UP, LensKind.SELFIE, "Lean cheeks inward to form tight triangle", Triple(ArmPose.FACE_FRAME, ArmPose.CHIN_REST_R, ArmPose.HAIR_TOUCH_R), Triple(LegPose.NONE, LegPose.NONE, LegPose.NONE), yOffsets = Triple(0.38f, 0.30f, 0.38f), scale = 0.82f)
        trio(28, "Three Peace", PoseSubCategory.CLOSE_UP, LensKind.SELFIE, "Playful hands around lower cheeks", Triple(ArmPose.PEACE_R, ArmPose.PEACE_R, ArmPose.PEACE_R), Triple(LegPose.NONE, LegPose.NONE, LegPose.NONE), yOffsets = Triple(0.36f, 0.32f, 0.36f), scale = 0.80f)
        trio(29, "Laugh Cluster", PoseSubCategory.CLOSE_UP, LensKind.TELEPHOTO, "Close portrait cluster with big smiles", Triple(ArmPose.HUG_PARTNER_R, ArmPose.COLLAR_TOUCH, ArmPose.HUG_PARTNER_L), Triple(LegPose.NONE, LegPose.NONE, LegPose.NONE), yOffsets = Triple(0.36f, 0.32f, 0.36f), scale = 0.82f)
        trio(30, "Drinks Close", PoseSubCategory.CLOSE_UP, LensKind.TELEPHOTO, "Clink glasses at chin height together", Triple(ArmPose.HOLD_CUP, ArmPose.HOLD_CUP, ArmPose.HOLD_CUP), Triple(LegPose.NONE, LegPose.NONE, LegPose.NONE), yOffsets = Triple(0.36f, 0.33f, 0.36f), scale = 0.82f)
        trio(31, "Over Shoulder Trio", PoseSubCategory.CLOSE_UP, LensKind.TELEPHOTO, "All glance back toward lens on count of 3", Triple(ArmPose.COLLAR_TOUCH, ArmPose.HAIR_TOUCH_R, ArmPose.COLLAR_TOUCH), Triple(LegPose.NONE, LegPose.NONE, LegPose.NONE), yOffsets = Triple(0.36f, 0.31f, 0.36f), scale = 0.82f)
        quad(14, "Four Selfie Tight", PoseSubCategory.CLOSE_UP, LensKind.SELFIE, "Outer two tilt slightly higher for cozy crop", ArmPose.PEACE_R, ArmPose.RELAXED, ArmPose.RELAXED, ArmPose.WAVE_R, LegPose.NONE, yBase = 0.35f, scale = 0.72f)
        quad(15, "Four Faces Frame", PoseSubCategory.CLOSE_UP, LensKind.SELFIE, "Everyone ducks softly inside 4:5 edges", ArmPose.FACE_FRAME, ArmPose.CHIN_REST_R, ArmPose.HAIR_TOUCH_R, ArmPose.PEACE_R, LegPose.NONE, yBase = 0.35f, scale = 0.70f)
        quad(16, "Golden Hour Four", PoseSubCategory.CLOSE_UP, LensKind.WIDE, "Catch warm backlight across all 4 faces", ArmPose.HUG_PARTNER_R, ArmPose.SHOULDER_WRAP_R, ArmPose.SHOULDER_WRAP_L, ArmPose.HUG_PARTNER_L, LegPose.NONE, yBase = 0.35f, scale = 0.70f)
        quad(17, "Booth Selfie", PoseSubCategory.CLOSE_UP, LensKind.SELFIE, "Cozy corner huddle after dinner", ArmPose.HOLD_CUP, ArmPose.PEACE_R, ArmPose.HOLD_CUP, ArmPose.WAVE_R, LegPose.NONE, yBase = 0.36f, scale = 0.70f)

        return out
    }

    val poses: List<PoseGuide> by lazy {
        buildSoloList(PoseCategory.HER, female = true) +
            buildSoloList(PoseCategory.HIM, female = false) +
            buildCouplesList() +
            buildFriendsList()
    }

    fun filtered(category: PoseCategory, subCategory: PoseSubCategory): List<PoseGuide> =
        poses.filter { it.poseCategory == category && (subCategory == PoseSubCategory.ALL || it.subCategory == subCategory) }

    fun countForCategory(category: PoseCategory): Int = poses.count { it.poseCategory == category }
}
