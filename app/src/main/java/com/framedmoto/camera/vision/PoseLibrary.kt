package com.framedmoto.camera.vision

import com.framedmoto.camera.data.LensKind

data class PosePoint(val x: Float, val y: Float)

data class PoseGuide(
    val id: String,
    val title: String,
    val category: String,
    val bestLens: LensKind,
    val tip: String,
    val joints: List<Pair<PosePoint, PosePoint>>,
    val headCenter: PosePoint,
    val headRadius: Float
)

/**
 * Built-in pose guide library tailored to Motorola Edge 50 Ultra's lenses:
 * - 21mm PDAF Selfie
 * - 72mm f/2.4 Periscope Portrait
 * - 23mm f/1.6 OV50H Street
 * - 12mm f/2.0 Ultra-Wide Hero
 */
object PoseLibrary {

    val poses: List<PoseGuide> = listOf(
        PoseGuide(
            id = "portrait_classic",
            title = "72mm Portrait",
            category = "Portrait",
            bestLens = LensKind.TELEPHOTO,
            tip = "Slight shoulder turn, chin down a touch",
            headCenter = PosePoint(0.50f, 0.25f),
            headRadius = 0.085f,
            joints = listOf(
                PosePoint(0.50f, 0.335f) to PosePoint(0.50f, 0.40f),
                PosePoint(0.32f, 0.43f) to PosePoint(0.68f, 0.41f),
                PosePoint(0.32f, 0.43f) to PosePoint(0.28f, 0.65f),
                PosePoint(0.68f, 0.41f) to PosePoint(0.73f, 0.63f),
                PosePoint(0.37f, 0.43f) to PosePoint(0.39f, 0.85f),
                PosePoint(0.63f, 0.41f) to PosePoint(0.61f, 0.85f)
            )
        ),
        PoseGuide(
            id = "over_shoulder",
            title = "Over Shoulder",
            category = "Portrait",
            bestLens = LensKind.TELEPHOTO,
            tip = "Turn back 45° and glance softly toward lens",
            headCenter = PosePoint(0.46f, 0.27f),
            headRadius = 0.08f,
            joints = listOf(
                PosePoint(0.46f, 0.35f) to PosePoint(0.48f, 0.42f),
                PosePoint(0.30f, 0.46f) to PosePoint(0.68f, 0.43f),
                PosePoint(0.68f, 0.43f) to PosePoint(0.76f, 0.66f),
                PosePoint(0.30f, 0.46f) to PosePoint(0.27f, 0.72f),
                PosePoint(0.36f, 0.45f) to PosePoint(0.39f, 0.86f),
                PosePoint(0.62f, 0.44f) to PosePoint(0.60f, 0.86f)
            )
        ),
        PoseGuide(
            id = "street_walk",
            title = "Street Stride",
            category = "Street",
            bestLens = LensKind.WIDE,
            tip = "Natural mid-step walk with relaxed arms",
            headCenter = PosePoint(0.48f, 0.20f),
            headRadius = 0.055f,
            joints = listOf(
                PosePoint(0.48f, 0.255f) to PosePoint(0.49f, 0.31f),
                PosePoint(0.40f, 0.33f) to PosePoint(0.58f, 0.32f),
                PosePoint(0.40f, 0.33f) to PosePoint(0.35f, 0.50f),
                PosePoint(0.58f, 0.32f) to PosePoint(0.62f, 0.48f),
                PosePoint(0.49f, 0.31f) to PosePoint(0.49f, 0.56f),
                PosePoint(0.49f, 0.56f) to PosePoint(0.40f, 0.83f),
                PosePoint(0.49f, 0.56f) to PosePoint(0.59f, 0.80f)
            )
        ),
        PoseGuide(
            id = "cafe_seated",
            title = "Seated Café",
            category = "Lifestyle",
            bestLens = LensKind.WIDE,
            tip = "Lean forearms on table, keep mug in foreground",
            headCenter = PosePoint(0.50f, 0.28f),
            headRadius = 0.075f,
            joints = listOf(
                PosePoint(0.50f, 0.355f) to PosePoint(0.50f, 0.42f),
                PosePoint(0.34f, 0.44f) to PosePoint(0.66f, 0.44f),
                PosePoint(0.34f, 0.44f) to PosePoint(0.36f, 0.62f),
                PosePoint(0.36f, 0.62f) to PosePoint(0.48f, 0.60f),
                PosePoint(0.66f, 0.44f) to PosePoint(0.64f, 0.62f),
                PosePoint(0.64f, 0.62f) to PosePoint(0.52f, 0.60f),
                PosePoint(0.22f, 0.64f) to PosePoint(0.78f, 0.64f)
            )
        ),
        PoseGuide(
            id = "selfie_angle",
            title = "Selfie Rule",
            category = "Selfie",
            bestLens = LensKind.SELFIE,
            tip = "Eyes near top-third line · 21mm PDAF tracks face",
            headCenter = PosePoint(0.50f, 0.34f),
            headRadius = 0.135f,
            joints = listOf(
                PosePoint(0.50f, 0.475f) to PosePoint(0.50f, 0.56f),
                PosePoint(0.22f, 0.64f) to PosePoint(0.78f, 0.60f),
                PosePoint(0.22f, 0.64f) to PosePoint(0.18f, 0.90f),
                PosePoint(0.78f, 0.60f) to PosePoint(0.84f, 0.90f)
            )
        ),
        PoseGuide(
            id = "low_angle_hero",
            title = "Low-Angle Hero",
            category = "Architecture",
            bestLens = LensKind.ULTRAWIDE,
            tip = "Drop phone to waist height on 12mm f/2.0",
            headCenter = PosePoint(0.50f, 0.23f),
            headRadius = 0.048f,
            joints = listOf(
                PosePoint(0.50f, 0.28f) to PosePoint(0.50f, 0.33f),
                PosePoint(0.41f, 0.34f) to PosePoint(0.59f, 0.34f),
                PosePoint(0.41f, 0.34f) to PosePoint(0.37f, 0.52f),
                PosePoint(0.59f, 0.34f) to PosePoint(0.63f, 0.52f),
                PosePoint(0.50f, 0.33f) to PosePoint(0.50f, 0.54f),
                PosePoint(0.50f, 0.54f) to PosePoint(0.39f, 0.88f),
                PosePoint(0.50f, 0.54f) to PosePoint(0.61f, 0.88f)
            )
        ),
        PoseGuide(
            id = "negative_space",
            title = "Thirds Minimal",
            category = "Artistic",
            bestLens = LensKind.WIDE,
            tip = "Keep subject small on right third; let sky breathe",
            headCenter = PosePoint(0.67f, 0.48f),
            headRadius = 0.042f,
            joints = listOf(
                PosePoint(0.67f, 0.52f) to PosePoint(0.67f, 0.56f),
                PosePoint(0.62f, 0.57f) to PosePoint(0.72f, 0.57f),
                PosePoint(0.67f, 0.56f) to PosePoint(0.67f, 0.72f),
                PosePoint(0.67f, 0.72f) to PosePoint(0.64f, 0.89f),
                PosePoint(0.67f, 0.72f) to PosePoint(0.70f, 0.89f)
            )
        )
    )
}
