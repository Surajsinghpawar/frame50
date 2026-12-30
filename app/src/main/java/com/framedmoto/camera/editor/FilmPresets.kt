package com.framedmoto.camera.editor

import com.framedmoto.camera.data.ColorWheelGrade
import com.framedmoto.camera.data.EditRecipe
import com.framedmoto.camera.data.FilmLook
import com.framedmoto.camera.data.HslAdjustment
import com.framedmoto.camera.data.HslMixer

object FilmPresets {

    val all: List<FilmLook> = listOf(
        FilmLook(
            id = "natural",
            name = "Natural",
            subtitle = "Pantone Neutral",
            accentHex = 0xFFD9D3C7,
            recipe = EditRecipe(lookId = "natural")
        ),
        FilmLook(
            id = "honey",
            name = "HONEY",
            subtitle = "Golden Cream",
            accentHex = 0xFFEBC066,
            recipe = EditRecipe(
                lookId = "honey",
                exposure = 0.08f,
                contrast = 0.06f,
                highlights = -0.22f,
                shadows = 0.20f,
                whites = -0.05f,
                blacks = 0.06f,
                fade = 0.14f,
                temperature = 0.30f,
                tint = 0.04f,
                saturation = 0.06f,
                vibrance = 0.18f,
                hsl = HslMixer(
                    orange = HslAdjustment(hue = 0.04f, sat = 0.12f, lum = 0.08f),
                    yellow = HslAdjustment(hue = -0.10f, sat = 0.14f, lum = 0.06f),
                    green = HslAdjustment(hue = -0.22f, sat = -0.24f, lum = -0.04f),
                    blue = HslAdjustment(hue = -0.08f, sat = -0.18f, lum = 0.08f)
                ),
                highlightsGrade = ColorWheelGrade(hueDeg = 42f, sat = 0.24f, lum = 0.04f),
                shadowsGrade = ColorWheelGrade(hueDeg = 35f, sat = 0.08f, lum = 0.02f),
                grain = 0.18f,
                glow = 0.16f,
                vignette = 0.14f
            )
        ),
        FilmLook(
            id = "sienna",
            name = "SIENNA",
            subtitle = "Warm Editorial",
            accentHex = 0xFFC7704B,
            recipe = EditRecipe(
                lookId = "sienna",
                exposure = 0.04f,
                contrast = 0.18f,
                highlights = -0.24f,
                shadows = 0.16f,
                blacks = -0.06f,
                fade = 0.12f,
                temperature = 0.22f,
                tint = 0.08f,
                saturation = -0.08f,
                vibrance = 0.14f,
                hsl = HslMixer(
                    red = HslAdjustment(hue = 0.08f, sat = 0.10f, lum = -0.06f),
                    orange = HslAdjustment(hue = -0.06f, sat = 0.18f, lum = -0.02f),
                    yellow = HslAdjustment(hue = -0.26f, sat = -0.12f, lum = -0.08f),
                    green = HslAdjustment(hue = -0.45f, sat = -0.38f, lum = -0.14f),
                    blue = HslAdjustment(hue = -0.14f, sat = -0.26f, lum = -0.04f)
                ),
                shadowsGrade = ColorWheelGrade(hueDeg = 205f, sat = 0.14f, lum = -0.02f),
                highlightsGrade = ColorWheelGrade(hueDeg = 28f, sat = 0.28f, lum = 0.02f),
                grain = 0.26f,
                halation = 0.22f,
                glow = 0.10f,
                vignette = 0.22f
            )
        ),
        FilmLook(
            id = "archive",
            name = "ARCHIVE",
            subtitle = "Cool Matte Print",
            accentHex = 0xFF8C9DA4,
            recipe = EditRecipe(
                lookId = "archive",
                exposure = -0.02f,
                contrast = -0.08f,
                highlights = -0.28f,
                shadows = 0.28f,
                whites = -0.10f,
                blacks = 0.12f,
                fade = 0.34f,
                temperature = -0.10f,
                tint = -0.04f,
                saturation = -0.28f,
                vibrance = 0.06f,
                shadowsGrade = ColorWheelGrade(hueDeg = 192f, sat = 0.20f, lum = 0.05f),
                midtonesGrade = ColorWheelGrade(hueDeg = 46f, sat = 0.08f, lum = 0.0f),
                highlightsGrade = ColorWheelGrade(hueDeg = 48f, sat = 0.18f, lum = -0.02f),
                grain = 0.32f,
                dust = 0.24f,
                scratches = 0.16f,
                vignette = 0.22f
            )
        ),
        FilmLook(
            id = "clear",
            name = "CLEAR",
            subtitle = "Clean Daylight",
            accentHex = 0xFF9AC5D8,
            recipe = EditRecipe(
                lookId = "clear",
                exposure = 0.10f,
                contrast = 0.08f,
                highlights = -0.16f,
                shadows = 0.22f,
                whites = 0.08f,
                blacks = -0.04f,
                fade = 0.04f,
                temperature = -0.06f,
                tint = 0.02f,
                saturation = -0.04f,
                vibrance = 0.14f,
                hsl = HslMixer(
                    green = HslAdjustment(hue = 0.08f, sat = -0.16f, lum = 0.04f),
                    aqua = HslAdjustment(hue = 0.0f, sat = 0.14f, lum = 0.06f),
                    blue = HslAdjustment(hue = -0.06f, sat = 0.08f, lum = 0.06f)
                ),
                grain = 0.10f,
                vignette = 0.08f
            )
        ),
        FilmLook(
            id = "neon",
            name = "NEON",
            subtitle = "Twilight Glow",
            accentHex = 0xFFCF5CC6,
            recipe = EditRecipe(
                lookId = "neon",
                exposure = 0.04f,
                contrast = 0.28f,
                highlights = -0.12f,
                shadows = 0.16f,
                blacks = -0.14f,
                fade = 0.08f,
                temperature = -0.22f,
                tint = 0.18f,
                saturation = 0.14f,
                vibrance = 0.26f,
                hsl = HslMixer(
                    aqua = HslAdjustment(hue = -0.08f, sat = 0.30f, lum = 0.06f),
                    blue = HslAdjustment(hue = -0.12f, sat = 0.26f, lum = -0.04f),
                    purple = HslAdjustment(hue = 0.10f, sat = 0.28f, lum = 0.06f),
                    magenta = HslAdjustment(hue = 0.0f, sat = 0.32f, lum = 0.08f)
                ),
                shadowsGrade = ColorWheelGrade(hueDeg = 200f, sat = 0.28f, lum = -0.04f),
                highlightsGrade = ColorWheelGrade(hueDeg = 320f, sat = 0.26f, lum = 0.04f),
                grain = 0.32f,
                halation = 0.62f,
                glow = 0.28f,
                vignette = 0.28f
            )
        ),
        FilmLook(
            id = "p400",
            name = "P400",
            subtitle = "Warm Portrait",
            accentHex = 0xFFE5A46C,
            recipe = EditRecipe(
                lookId = "p400",
                exposure = 0.08f,
                contrast = -0.06f,
                highlights = -0.18f,
                shadows = 0.22f,
                fade = 0.14f,
                temperature = 0.18f,
                tint = 0.05f,
                saturation = -0.06f,
                vibrance = 0.14f,
                highlightTint = 0.16f,
                shadowTint = -0.04f,
                grain = 0.22f,
                halation = 0.12f,
                glow = 0.12f,
                vignette = 0.16f
            )
        ),
        FilmLook(
            id = "n1600",
            name = "N1600",
            subtitle = "Night Halation",
            accentHex = 0xFFE05E3A,
            recipe = EditRecipe(
                lookId = "n1600",
                exposure = 0.06f,
                contrast = 0.22f,
                highlights = -0.12f,
                shadows = 0.18f,
                blacks = -0.10f,
                fade = 0.10f,
                temperature = -0.18f,
                tint = 0.04f,
                saturation = -0.08f,
                shadowTint = -0.22f,
                highlightTint = 0.18f,
                grain = 0.42f,
                halation = 0.58f,
                glow = 0.24f,
                vignette = 0.28f
            )
        ),
        FilmLook(
            id = "relic",
            name = "RELIC",
            subtitle = "Faded Analog",
            accentHex = 0xFF7CA49B,
            recipe = EditRecipe(
                lookId = "relic",
                contrast = -0.10f,
                highlights = -0.22f,
                shadows = 0.26f,
                fade = 0.30f,
                temperature = 0.14f,
                tint = -0.06f,
                saturation = -0.24f,
                shadowTint = -0.20f,
                highlightTint = 0.22f,
                grain = 0.34f,
                lightLeak = 0.28f,
                scratches = 0.18f,
                vignette = 0.24f,
                dust = 0.25f
            )
        ),
        FilmLook(
            id = "mono",
            name = "MONO",
            subtitle = "Silver 400 B&W",
            accentHex = 0xFFAEAEB2,
            recipe = EditRecipe(
                lookId = "mono",
                contrast = 0.36f,
                highlights = -0.10f,
                shadows = 0.08f,
                blacks = -0.16f,
                whites = 0.14f,
                fade = 0.08f,
                isMonochrome = true,
                grain = 0.38f,
                halation = 0.10f,
                vignette = 0.26f
            )
        ),
        FilmLook(
            id = "gold200",
            name = "G200",
            subtitle = "Golden Daylight",
            accentHex = 0xFFF0BE4E,
            recipe = EditRecipe(
                lookId = "gold200",
                exposure = 0.05f,
                contrast = 0.10f,
                highlights = -0.15f,
                shadows = 0.12f,
                fade = 0.06f,
                temperature = 0.28f,
                tint = 0.03f,
                saturation = 0.12f,
                vibrance = 0.18f,
                highlightTint = 0.26f,
                grain = 0.20f,
                glow = 0.14f,
                vignette = 0.14f
            )
        ),
        FilmLook(
            id = "cine",
            name = "CINE",
            subtitle = "Teal & Tungsten",
            accentHex = 0xFF4CA8B8,
            recipe = EditRecipe(
                lookId = "cine",
                contrast = 0.24f,
                highlights = -0.20f,
                shadows = 0.12f,
                fade = 0.10f,
                temperature = -0.06f,
                shadowTint = -0.34f,
                highlightTint = 0.30f,
                saturation = 0.04f,
                vibrance = 0.12f,
                halation = 0.30f,
                grain = 0.22f,
                vignette = 0.30f
            )
        ),
        FilmLook(
            id = "velv",
            name = "VELV",
            subtitle = "Vivid Slide",
            accentHex = 0xFFC96B8C,
            recipe = EditRecipe(
                lookId = "velv",
                contrast = 0.20f,
                highlights = -0.08f,
                shadows = -0.06f,
                blacks = -0.10f,
                saturation = 0.28f,
                vibrance = 0.24f,
                temperature = 0.04f,
                tint = 0.08f,
                grain = 0.14f,
                vignette = 0.18f
            )
        )
    )

    fun byId(id: String): FilmLook = all.firstOrNull { it.id == id } ?: all.first()

    /**
     * Scales a film look preset smoothly from neutral (strength = 0) to full look (strength = 1),
     * preserving finishing metadata (frame style, date stamp, aspect crop, seed, subjectPop).
     */
    fun scaleRecipe(look: FilmLook, current: EditRecipe, strength: Float): EditRecipe {
        val s = strength.coerceIn(0f, 1f)
        val lr = look.recipe
        fun scaleAdj(a: HslAdjustment) = HslAdjustment(a.hue * s, a.sat * s, a.lum * s)
        fun scaleWheel(w: ColorWheelGrade) = ColorWheelGrade(w.hueDeg, w.sat * s, w.lum * s)
        return lr.copy(
            lookId = look.id,
            lookStrength = s,
            exposure = lr.exposure * s,
            contrast = lr.contrast * s,
            highlights = lr.highlights * s,
            shadows = lr.shadows * s,
            whites = lr.whites * s,
            blacks = lr.blacks * s,
            fade = lr.fade * s,
            temperature = lr.temperature * s,
            tint = lr.tint * s,
            saturation = lr.saturation * s,
            vibrance = lr.vibrance * s,
            shadowTint = lr.shadowTint * s,
            highlightTint = lr.highlightTint * s,
            isMonochrome = lr.isMonochrome && s >= 0.35f,
            hsl = HslMixer(
                red = scaleAdj(lr.hsl.red),
                orange = scaleAdj(lr.hsl.orange),
                yellow = scaleAdj(lr.hsl.yellow),
                green = scaleAdj(lr.hsl.green),
                aqua = scaleAdj(lr.hsl.aqua),
                blue = scaleAdj(lr.hsl.blue),
                purple = scaleAdj(lr.hsl.purple),
                magenta = scaleAdj(lr.hsl.magenta)
            ),
            shadowsGrade = scaleWheel(lr.shadowsGrade),
            midtonesGrade = scaleWheel(lr.midtonesGrade),
            highlightsGrade = scaleWheel(lr.highlightsGrade),
            gradingBalance = lr.gradingBalance * s,
            grain = lr.grain * s,
            halation = lr.halation * s,
            glow = lr.glow * s,
            lightLeak = lr.lightLeak * s,
            scratches = lr.scratches * s,
            vignette = lr.vignette * s,
            dust = lr.dust * s,
            motionBlur = lr.motionBlur * s,
            motionAngleDeg = lr.motionAngleDeg,
            subjectPop = current.subjectPop,
            frameStyle = current.frameStyle,
            showDateStamp = current.showDateStamp,
            dateStampStyle = current.dateStampStyle,
            aspectCrop = current.aspectCrop,
            seed = current.seed
        )
    }
}
