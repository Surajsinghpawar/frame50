package com.framedmoto.camera.editor

import com.framedmoto.camera.data.EditRecipe
import com.framedmoto.camera.data.FilmLook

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
}
