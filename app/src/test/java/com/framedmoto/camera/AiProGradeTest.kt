package com.framedmoto.camera

import com.framedmoto.camera.data.AiGradeStyle
import com.framedmoto.camera.data.AspectRatioMode
import com.framedmoto.camera.data.EditRecipe
import com.framedmoto.camera.data.FrameStyle
import com.framedmoto.camera.data.SceneAnalysis
import com.framedmoto.camera.data.SceneTag
import com.framedmoto.camera.editor.AiProGradeEngine
import com.framedmoto.camera.editor.SceneEnhanceEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class AiProGradeTest {

    private fun sampleStats(
        brightness: Float = 0.48f,
        warmth: Float = 0.04f,
        sat: Float = 0.34f,
        dr: Float = 0.60f,
        p05: Float = 0.10f,
        p95: Float = 0.85f
    ) = SceneEnhanceEngine.RawStats(
        brightness = brightness,
        p05 = p05,
        p95 = p95,
        dynamicRange = dr,
        noiseEstimate = 0.18f,
        warmth = warmth,
        saturation = sat,
        topLuma = brightness,
        centerLuma = brightness,
        bottomLuma = brightness,
        topWarmth = warmth,
        edgeDensity = 0.12f,
        brightRatio = 0.15f
    )

    @Test
    fun autoWbProtectsSunsetFoodAndDampensPortraitSkinShift() {
        val warm = sampleStats(warmth = 0.30f)
        val sunsetWb = AiProGradeEngine.computeAutoWb(warm, listOf(SceneTag.SUNSET), hasFaces = false)
        assertEquals(0f, sunsetWb.temperature, 1e-4f)

        val foodWb = AiProGradeEngine.computeAutoWb(warm, listOf(SceneTag.FOOD), hasFaces = false)
        assertEquals(0f, foodWb.temperature, 1e-4f)

        val faceWb = AiProGradeEngine.computeAutoWb(warm, listOf(SceneTag.PORTRAIT), hasFaces = true)
        val plainWb = AiProGradeEngine.computeAutoWb(warm, listOf(SceneTag.LANDSCAPE), hasFaces = false)
        assertTrue(faceWb.temperature < 0f)
        assertTrue("Portrait WB shift must be gentler to protect skin tones", abs(faceWb.temperature) < abs(plainWb.temperature))
    }

    @Test
    fun generatesThreeDistinctStylesPreservingFinishingMetadata() {
        val base = EditRecipe(frameStyle = FrameStyle.WHITE, showDateStamp = true, aspectCrop = AspectRatioMode.R4_5, seed = 777)
        val analysis = SceneAnalysis(tags = listOf(SceneTag.PORTRAIT), confidence = 0.9f, faceCount = 1, isLowConfidence = false)
        val grades = AiProGradeEngine.generateGrades(analysis, sampleStats(warmth = 0.12f), base, strength = 0.85f)

        assertEquals(3, grades.size)
        assertEquals(AiGradeStyle.CLEAN_PRO, grades[0].style)
        assertEquals(AiGradeStyle.CINEMATIC, grades[1].style)
        assertEquals(AiGradeStyle.FILM_EDITORIAL, grades[2].style)

        // All recipes preserve non-destructive framing/stamp/seed
        grades.forEach { g ->
            assertEquals(FrameStyle.WHITE, g.recipe.frameStyle)
            assertTrue(g.recipe.showDateStamp)
            assertEquals(AspectRatioMode.R4_5, g.recipe.aspectCrop)
            assertEquals(777, g.recipe.seed)
        }
        // Editorial matches P400 for portrait, Cinematic adds teal/amber split-tone & fade
        assertEquals("p400", grades[2].recipe.lookId)
        assertTrue(grades[1].recipe.shadowTint < 0f)
        assertTrue(grades[1].recipe.highlightTint > 0f)
        assertTrue(grades[1].recipe.fade > 0f)
        assertTrue(grades[0].recipe.subjectPop > 0.25f)
    }

    @Test
    fun documentDisablesSubjectPopAndCinematicSplitTone() {
        val analysis = SceneAnalysis(tags = listOf(SceneTag.DOCUMENT), confidence = 0.92f, isLowConfidence = false)
        val grades = AiProGradeEngine.generateGrades(analysis, sampleStats(sat = 0.08f), EditRecipe(), strength = 0.9f)
        assertEquals(0f, grades[0].recipe.subjectPop, 1e-4f)
        assertEquals(0f, grades[1].recipe.subjectPop, 1e-4f)
        assertEquals(0f, grades[1].recipe.shadowTint, 1e-4f)
        assertEquals("mono", grades[2].recipe.lookId)
    }

    @Test
    fun nightMatchesN1600AndZeroStrengthStaysNeutral() {
        val night = SceneAnalysis(tags = listOf(SceneTag.NIGHT), confidence = 0.88f, brightness = 0.16f, isLowConfidence = false)
        val nightGrades = AiProGradeEngine.generateGrades(night, sampleStats(brightness = 0.16f), EditRecipe(), strength = 0.85f)
        assertEquals("n1600", nightGrades[2].recipe.lookId)
        assertTrue(nightGrades[0].recipe.exposure > 0.1f)

        val zeroGrades = AiProGradeEngine.generateGrades(night, sampleStats(brightness = 0.16f), EditRecipe(), strength = 0f)
        zeroGrades.forEach { g ->
            assertEquals(0f, g.recipe.exposure, 1e-4f)
            assertEquals(0f, g.recipe.contrast, 1e-4f)
            assertEquals(0f, g.recipe.subjectPop, 1e-4f)
            assertEquals(0f, g.recipe.grain, 1e-4f)
        }
    }

    @Test
    fun sunsetMatchesGold200WithWarmHighlights() {
        val sunset = SceneAnalysis(tags = listOf(SceneTag.SUNSET), confidence = 0.9f, isLowConfidence = false)
        val grades = AiProGradeEngine.generateGrades(sunset, sampleStats(warmth = 0.28f), EditRecipe(), strength = 0.85f)
        assertEquals("gold200", grades[2].recipe.lookId)
        assertTrue(grades[1].recipe.highlightTint >= 0.15f)
    }
}
