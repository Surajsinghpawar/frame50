package com.framedmoto.camera

import com.framedmoto.camera.data.SceneTag
import com.framedmoto.camera.data.ShotExifSpecs
import com.framedmoto.camera.editor.SceneEnhanceEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests all 13 scene classifications, multi-tag blending (e.g. Portrait + Night),
 * adaptive brightness/noise/color scaling, and low-confidence fallback.
 */
class SceneEnhanceEngineTest {

    private fun stats(
        brightness: Float = 0.50f,
        p05: Float = 0.12f,
        p95: Float = 0.88f,
        noise: Float = 0.12f,
        warmth: Float = 0.02f,
        sat: Float = 0.30f,
        topLuma: Float = 0.52f,
        centerLuma: Float = 0.50f,
        bottomLuma: Float = 0.48f,
        topWarmth: Float = 0.02f,
        edgeDensity: Float = 0.10f,
        brightRatio: Float = 0.10f
    ) = SceneEnhanceEngine.RawStats(
        brightness = brightness, p05 = p05, p95 = p95,
        dynamicRange = p95 - p05, noiseEstimate = noise,
        warmth = warmth, saturation = sat,
        topLuma = topLuma, centerLuma = centerLuma, bottomLuma = bottomLuma,
        topWarmth = topWarmth, edgeDensity = edgeDensity, brightRatio = brightRatio
    )

    @Test
    fun portraitSingleFace() {
        val res = SceneEnhanceEngine.classifyFromSignals(stats(), emptyList(), faceCount = 1, maxFaceRatio = 0.18f)
        assertTrue(res.tags.contains(SceneTag.PORTRAIT))
        assertFalse(res.isLowConfidence)
    }

    @Test
    fun groupMultipleFaces() {
        val res = SceneEnhanceEngine.classifyFromSignals(stats(), emptyList(), faceCount = 3, maxFaceRatio = 0.08f)
        assertTrue(res.tags.contains(SceneTag.GROUP))
    }

    @Test
    fun portraitPlusNightMultiTagBlend() {
        val dark = stats(brightness = 0.16f, noise = 0.58f)
        val res = SceneEnhanceEngine.classifyFromSignals(dark, emptyList(), faceCount = 1, maxFaceRatio = 0.16f)
        assertTrue("Expected PORTRAIT in ${res.tags}", res.tags.contains(SceneTag.PORTRAIT))
        assertTrue("Expected NIGHT in ${res.tags}", res.tags.contains(SceneTag.NIGHT))

        val params = SceneEnhanceEngine.computeAdaptiveParams(res, res.tags, strength = 0.8f)
        assertTrue("Exposure should lift dark portrait", params.exposure > 0.15f)
        assertTrue("Denoise should rise for noisy night shot", params.denoise > 0.35f)
        assertTrue("Sharpen should stay gentle to avoid amplifying grain", params.sharpen < 0.25f)
    }

    @Test
    fun foodWarmLabel() {
        val res = SceneEnhanceEngine.classifyFromSignals(
            stats(warmth = 0.22f, sat = 0.48f),
            listOf("Food" to 0.86f, "Dish" to 0.72f),
            faceCount = 0, maxFaceRatio = 0f
        )
        assertEquals(SceneTag.FOOD, res.tags.first())
        val p = SceneEnhanceEngine.computeAdaptiveParams(res, res.tags, 1.0f)
        assertTrue("Food should stay warm (no cool WB correction)", p.temperature > 0.05f)
    }

    @Test
    fun petsAndKids() {
        val res = SceneEnhanceEngine.classifyFromSignals(stats(), listOf("Dog" to 0.91f), 0, 0f)
        assertTrue(res.tags.contains(SceneTag.PETS_KIDS))
    }

    @Test
    fun landscapeSky() {
        val res = SceneEnhanceEngine.classifyFromSignals(stats(topLuma = 0.68f), listOf("Mountain" to 0.85f, "Sky" to 0.79f), 0, 0f)
        assertTrue(res.tags.contains(SceneTag.LANDSCAPE))
    }

    @Test
    fun sunsetPreservesWarmth() {
        val res = SceneEnhanceEngine.classifyFromSignals(
            stats(topLuma = 0.58f, bottomLuma = 0.25f, topWarmth = 0.36f, sat = 0.48f),
            listOf("Sunset" to 0.88f), 0, 0f
        )
        assertTrue(res.tags.contains(SceneTag.SUNSET))
        val p = SceneEnhanceEngine.computeAdaptiveParams(res, res.tags, 1.0f)
        assertTrue("Sunset must preserve warm tones", p.temperature > 0.08f)
    }

    @Test
    fun backlitSubjectRecovery() {
        val res = SceneEnhanceEngine.classifyFromSignals(
            stats(topLuma = 0.82f, centerLuma = 0.28f, p95 = 0.96f, p05 = 0.06f),
            emptyList(), faceCount = 1, maxFaceRatio = 0.14f
        )
        assertTrue("Expected BACKLIT in ${res.tags}", res.tags.contains(SceneTag.BACKLIT))
        val p = SceneEnhanceEngine.computeAdaptiveParams(res, res.tags, 1.0f)
        assertTrue("Backlit should lift shadows", p.shadows > 0.20f)
        assertTrue("Backlit should pull highlights", p.highlights < -0.15f)
    }

    @Test
    fun documentHighEdgeLowSat() {
        val res = SceneEnhanceEngine.classifyFromSignals(
            stats(sat = 0.05f, brightRatio = 0.72f, edgeDensity = 0.22f, brightness = 0.82f),
            listOf("Text" to 0.81f), 0, 0f
        )
        assertEquals(SceneTag.DOCUMENT, res.tags.first())
        val p = SceneEnhanceEngine.computeAdaptiveParams(res, res.tags, 1.0f)
        assertTrue(p.isDocumentClean)
        assertTrue("Document should reduce saturation", p.saturation < 0f)
    }

    @Test
    fun indoorLowLightVsNight() {
        val indoor = SceneEnhanceEngine.classifyFromSignals(
            stats(brightness = 0.31f),
            listOf("Room" to 0.65f), 0, 0f,
            specs = ShotExifSpecs(iso = 1600)
        )
        assertTrue("Expected INDOOR_LOW_LIGHT in ${indoor.tags}", indoor.tags.contains(SceneTag.INDOOR_LOW_LIGHT))
        assertFalse("Dim indoor shouldn't trigger full pitch-dark NIGHT", indoor.tags.contains(SceneTag.NIGHT))
    }

    @Test
    fun closeUpAndAction() {
        val macro = SceneEnhanceEngine.classifyFromSignals(stats(), listOf("Flower" to 0.88f), 0, 0f)
        assertTrue(macro.tags.contains(SceneTag.CLOSE_UP))

        val action = SceneEnhanceEngine.classifyFromSignals(stats(), listOf("Bicycle" to 0.80f), 0, 0f)
        assertTrue(action.tags.contains(SceneTag.ACTION))
    }

    @Test
    fun unknownLowConfidenceFallsBackToGeneral() {
        val res = SceneEnhanceEngine.classifyFromSignals(stats(brightness = 0.50f, sat = 0.22f, edgeDensity = 0.06f), emptyList(), 0, 0f)
        assertEquals(listOf(SceneTag.OTHER), res.tags)
        assertTrue(res.isLowConfidence)
        val p = SceneEnhanceEngine.computeAdaptiveParams(res, res.tags, 1.0f)
        assertTrue("Low confidence preset should be gentle", p.contrast < 0.12f && p.exposure < 0.08f)
    }

    @Test
    fun brightPhotoPreventsOverexposure() {
        val bright = stats(brightness = 0.86f, p95 = 0.99f)
        val res = SceneEnhanceEngine.classifyFromSignals(bright, listOf("Landscape" to 0.72f), 0, 0f)
        val p = SceneEnhanceEngine.computeAdaptiveParams(res, res.tags, 1.0f)
        assertTrue("Already bright photo must reduce exposure, got ${p.exposure}", p.exposure < 0f)
        assertTrue("Already bright photo must pull highlights, got ${p.highlights}", p.highlights < -0.2f)
    }

    @Test
    fun effectiveLensMappingPreventsRepeat05Suggestion() {
        assertEquals(
            com.framedmoto.camera.data.LensKind.ULTRAWIDE,
            com.framedmoto.camera.vision.CompositionScanner.effectiveLensKind(
                com.framedmoto.camera.data.LensKind.WIDE, 0.50f
            )
        )
        assertEquals(
            com.framedmoto.camera.data.LensKind.WIDE,
            com.framedmoto.camera.vision.CompositionScanner.effectiveLensKind(
                com.framedmoto.camera.data.LensKind.ULTRAWIDE, 1.00f
            )
        )
        assertEquals(
            com.framedmoto.camera.data.LensKind.TELEPHOTO,
            com.framedmoto.camera.vision.CompositionScanner.effectiveLensKind(
                com.framedmoto.camera.data.LensKind.WIDE, 3.00f
            )
        )
        assertEquals(
            com.framedmoto.camera.data.LensKind.SELFIE,
            com.framedmoto.camera.vision.CompositionScanner.effectiveLensKind(
                com.framedmoto.camera.data.LensKind.SELFIE, 1.50f
            )
        )
    }

    @Test
    fun offlineReadinessOptimalOnlyWhenCleanSharpLevelAndBalanced() {
        val box = com.framedmoto.camera.data.NormalizedBox(0.25f, 0.22f, 0.75f, 0.78f)
        val res = com.framedmoto.camera.vision.OfflineFrameAi.evaluateReadiness(
            targetBox = box,
            rollDeg = 0.8f,
            subjectSharpness = 0.62f,
            frameSharpness = 0.50f,
            meanLuma = 0.48f,
            clippedHighRatio = 0.03f,
            needsLensSwitch = false,
            edgeClipped = false,
            hasShakeRisk = false,
            iso = 200,
            hasFace = true
        )
        assertEquals(com.framedmoto.camera.data.FrameReadiness.OPTIMAL, res.readiness)
        assertTrue("Expected optimal score >= 82, got ${res.score}", res.score >= 82)
    }

    @Test
    fun offlineReadinessAdjustOnTiltOffCenterOrWrongLens() {
        val centerBox = com.framedmoto.camera.data.NormalizedBox(0.25f, 0.22f, 0.75f, 0.78f)
        val tilted = com.framedmoto.camera.vision.OfflineFrameAi.evaluateReadiness(
            targetBox = centerBox,
            rollDeg = 6.5f,
            subjectSharpness = 0.55f,
            frameSharpness = 0.45f,
            meanLuma = 0.48f,
            clippedHighRatio = 0.02f,
            needsLensSwitch = false,
            edgeClipped = false,
            hasShakeRisk = false,
            iso = 200,
            hasFace = false
        )
        assertEquals(com.framedmoto.camera.data.FrameReadiness.ADJUST, tilted.readiness)
        assertTrue(tilted.tipOverride?.contains("horizon") == true)

        val wrongLens = com.framedmoto.camera.vision.OfflineFrameAi.evaluateReadiness(
            targetBox = centerBox,
            rollDeg = 0.5f,
            subjectSharpness = 0.60f,
            frameSharpness = 0.45f,
            meanLuma = 0.50f,
            clippedHighRatio = 0.02f,
            needsLensSwitch = true,
            edgeClipped = false,
            hasShakeRisk = false,
            iso = 160,
            hasFace = false
        )
        assertEquals(com.framedmoto.camera.data.FrameReadiness.ADJUST, wrongLens.readiness)

        val offCenterBox = com.framedmoto.camera.data.NormalizedBox(0.55f, 0.20f, 0.94f, 0.76f)
        val offCenter = com.framedmoto.camera.vision.OfflineFrameAi.evaluateReadiness(
            targetBox = offCenterBox,
            rollDeg = 0.5f,
            subjectSharpness = 0.58f,
            frameSharpness = 0.45f,
            meanLuma = 0.50f,
            clippedHighRatio = 0.02f,
            needsLensSwitch = false,
            edgeClipped = false,
            hasShakeRisk = false,
            iso = 160,
            hasFace = false
        )
        assertEquals(com.framedmoto.camera.data.FrameReadiness.ADJUST, offCenter.readiness)
        assertTrue(offCenter.tipOverride?.contains("Pan") == true)
    }

    @Test
    fun offlineReadinessPoorOnSoftDarkShakeOrEdgeClipped() {
        val edgeBox = com.framedmoto.camera.data.NormalizedBox(0.01f, 0.20f, 0.60f, 0.80f)
        val softDark = com.framedmoto.camera.vision.OfflineFrameAi.evaluateReadiness(
            targetBox = edgeBox,
            rollDeg = 4.0f,
            subjectSharpness = 0.10f,
            frameSharpness = 0.30f,
            meanLuma = 0.10f,
            clippedHighRatio = 0.0f,
            needsLensSwitch = false,
            edgeClipped = true,
            hasShakeRisk = true,
            iso = 3200,
            hasFace = true
        )
        assertEquals(com.framedmoto.camera.data.FrameReadiness.POOR, softDark.readiness)
        assertTrue("Expected poor score < 52, got ${softDark.score}", softDark.score < 52)
        assertTrue(softDark.tipOverride?.contains("FOCUS") == true)
    }
}
