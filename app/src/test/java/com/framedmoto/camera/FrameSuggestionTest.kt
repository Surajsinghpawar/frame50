package com.framedmoto.camera

import com.framedmoto.camera.camera.Camera2Controller.AnalysisFrame
import com.framedmoto.camera.data.FrameReadiness
import com.framedmoto.camera.data.LensKind
import com.framedmoto.camera.data.NormalizedBox
import com.framedmoto.camera.editor.SceneEnhanceEngine
import com.framedmoto.camera.vision.CompositionScanner
import com.framedmoto.camera.vision.OfflineFrameAi
import com.framedmoto.camera.vision.SubjectTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameSuggestionTest {

    @Test
    fun frontCamera270MirrorsHorizontallyWithoutFlippingVertically() {
        // Rear 270: upright top-left (0,0) -> sensor (1,0); upright top-right (1,0) -> sensor (1,1)
        assertEquals(1f, AnalysisFrame.mapUprightToSensorX(0f, 0f, 270, false), 1e-4f)
        assertEquals(0f, AnalysisFrame.mapUprightToSensorY(0f, 0f, 270, false), 1e-4f)
        assertEquals(1f, AnalysisFrame.mapUprightToSensorX(1f, 0f, 270, false), 1e-4f)
        assertEquals(1f, AnalysisFrame.mapUprightToSensorY(1f, 0f, 270, false), 1e-4f)

        // Front 270 (selfie mirror): screen top-left (0,0) must map to rear's top-right (1,1), NOT bottom-left (0,0)!
        assertEquals(1f, AnalysisFrame.mapUprightToSensorX(0f, 0f, 270, true), 1e-4f)
        assertEquals(1f, AnalysisFrame.mapUprightToSensorY(0f, 0f, 270, true), 1e-4f)
        // Screen bottom-left (0,1) must map to rear's bottom-right (0,1), keeping head at top & feet at bottom.
        assertEquals(0f, AnalysisFrame.mapUprightToSensorX(0f, 1f, 270, true), 1e-4f)
        assertEquals(1f, AnalysisFrame.mapUprightToSensorY(0f, 1f, 270, true), 1e-4f)
    }

    @Test
    fun frontCamera90MirrorsHorizontallyWithoutFlippingVertically() {
        // Rear 90: upright top-left (0,0) -> sensor (0,1); upright top-right (1,0) -> sensor (0,0)
        assertEquals(0f, AnalysisFrame.mapUprightToSensorX(0f, 0f, 90, false), 1e-4f)
        assertEquals(1f, AnalysisFrame.mapUprightToSensorY(0f, 0f, 90, false), 1e-4f)

        // Front 90: screen top-left (0,0) maps to rear's top-right (0,0); screen top-right (1,0) -> (0,1)
        assertEquals(0f, AnalysisFrame.mapUprightToSensorX(0f, 0f, 90, true), 1e-4f)
        assertEquals(0f, AnalysisFrame.mapUprightToSensorY(0f, 0f, 90, true), 1e-4f)
        assertEquals(0f, AnalysisFrame.mapUprightToSensorX(1f, 0f, 90, true), 1e-4f)
        assertEquals(1f, AnalysisFrame.mapUprightToSensorY(1f, 0f, 90, true), 1e-4f)
    }

    @Test
    fun estimateMeanLumaHandlesDarkMidBrightAndEmpty() {
        val w = 16
        val h = 16
        val ySize = w * h
        val dark = AnalysisFrame(ByteArray(ySize + ySize / 2) { 5 }, w, h, 90, false)
        val mid = AnalysisFrame(ByteArray(ySize + ySize / 2) { 128.toByte() }, w, h, 90, false)
        val bright = AnalysisFrame(ByteArray(ySize + ySize / 2) { 255.toByte() }, w, h, 90, false)
        val empty = AnalysisFrame(ByteArray(0), 0, 0, 90, false)

        assertTrue(dark.estimateMeanLuma() < 0.045f)
        assertEquals(128f / 255f, mid.estimateMeanLuma(), 0.02f)
        assertEquals(1f, bright.estimateMeanLuma(), 0.01f)
        assertEquals(0f, empty.estimateMeanLuma(), 1e-4f)
    }

    @Test
    fun evaluateReadinessScoresOptimalWhenAllConditionsGreat() {
        val res = OfflineFrameAi.evaluateReadiness(
            targetBox = NormalizedBox(0.25f, 0.25f, 0.75f, 0.75f),
            rollDeg = 0.5f,
            subjectSharpness = 0.65f,
            frameSharpness = 0.50f,
            meanLuma = 0.48f,
            clippedHighRatio = 0.02f,
            needsLensSwitch = false,
            edgeClipped = false,
            hasShakeRisk = false,
            iso = 100,
            hasFace = true
        )
        assertEquals(FrameReadiness.OPTIMAL, res.readiness)
        assertEquals(100, res.score)
        assertEquals(null, res.tipOverride)
    }

    @Test
    fun evaluateReadinessPreventsOptimalWhenLensSwitchNeeded() {
        val res = OfflineFrameAi.evaluateReadiness(
            targetBox = NormalizedBox(0.25f, 0.25f, 0.75f, 0.75f),
            rollDeg = 0.2f,
            subjectSharpness = 0.6f,
            frameSharpness = 0.4f,
            meanLuma = 0.5f,
            clippedHighRatio = 0.01f,
            needsLensSwitch = true,
            edgeClipped = false,
            hasShakeRisk = false,
            iso = 100,
            hasFace = true
        )
        assertEquals(FrameReadiness.ADJUST, res.readiness)
        assertEquals(86, res.score)
    }

    @Test
    fun evaluateReadinessFlagsDarkTiltedSoftAndOffCenterFrames() {
        val soft = OfflineFrameAi.evaluateReadiness(
            targetBox = NormalizedBox(0.25f, 0.25f, 0.75f, 0.75f),
            rollDeg = 0f, subjectSharpness = 0.10f, frameSharpness = 0.20f,
            meanLuma = 0.45f, clippedHighRatio = 0f, needsLensSwitch = false,
            edgeClipped = false, hasShakeRisk = false, iso = 100, hasFace = true
        )
        assertEquals("Face soft — tap FOCUS", soft.tipOverride)

        val dark = OfflineFrameAi.evaluateReadiness(
            targetBox = NormalizedBox(0.25f, 0.25f, 0.75f, 0.75f),
            rollDeg = 0f, subjectSharpness = 0.5f, frameSharpness = 0.4f,
            meanLuma = 0.10f, clippedHighRatio = 0f, needsLensSwitch = false,
            edgeClipped = false, hasShakeRisk = false, iso = 3200, hasFace = false
        )
        assertEquals("Too dark — switch to NIGHT", dark.tipOverride)

        val right = OfflineFrameAi.evaluateReadiness(
            targetBox = NormalizedBox(0.60f, 0.25f, 0.96f, 0.75f),
            rollDeg = 0f, subjectSharpness = 0.5f, frameSharpness = 0.4f,
            meanLuma = 0.5f, clippedHighRatio = 0f, needsLensSwitch = false,
            edgeClipped = false, hasShakeRisk = false, iso = 100, hasFace = false
        )
        assertEquals("→ Pan right to center", right.tipOverride)

        val poor = OfflineFrameAi.evaluateReadiness(
            targetBox = NormalizedBox(0.65f, 0.25f, 0.99f, 0.75f),
            rollDeg = 8.0f, subjectSharpness = 0.12f, frameSharpness = 0.30f,
            meanLuma = 0.11f, clippedHighRatio = 0f, needsLensSwitch = true,
            edgeClipped = true, hasShakeRisk = true, iso = 6400, hasFace = false
        )
        assertEquals(FrameReadiness.POOR, poor.readiness)
    }

    @Test
    fun subjectTrackerComputeAlignmentReportsDirectionAndLostState() {
        val centered = SubjectTracker.computeAlignment(NormalizedBox(0.3f, 0.3f, 0.7f, 0.7f), isLevel = true)
        assertTrue(centered.isAligned)
        assertEquals("ALIGNED · SHOOT", centered.nudgeText)

        val tilted = SubjectTracker.computeAlignment(NormalizedBox(0.3f, 0.3f, 0.7f, 0.7f), isLevel = false)
        assertFalse(tilted.isAligned)
        assertEquals("LEVEL HORIZON", tilted.nudgeText)

        val panRight = SubjectTracker.computeAlignment(NormalizedBox(0.55f, 0.3f, 0.95f, 0.7f), isLevel = true)
        assertEquals("MOVE RIGHT →", panRight.nudgeText)

        val tiltUp = SubjectTracker.computeAlignment(NormalizedBox(0.3f, 0.05f, 0.7f, 0.45f), isLevel = true)
        assertEquals("↑ TILT UP", tiltUp.nudgeText)

        val lost = SubjectTracker.computeAlignment(NormalizedBox(0.3f, 0.3f, 0.7f, 0.7f), isLevel = true, isLost = true)
        assertFalse(lost.isAligned)
        assertEquals(0f, lost.alignmentScore, 1e-4f)
        assertEquals("SUBJECT LOST — RE-SCAN", lost.nudgeText)
    }

    @Test
    fun effectiveLensKindMatchesOpticalThresholds() {
        assertEquals(LensKind.SELFIE, CompositionScanner.effectiveLensKind(LensKind.SELFIE, 2.0f))
        assertEquals(LensKind.ULTRAWIDE, CompositionScanner.effectiveLensKind(LensKind.WIDE, 0.5f))
        assertEquals(LensKind.WIDE, CompositionScanner.effectiveLensKind(LensKind.WIDE, 1.0f))
        assertEquals(LensKind.WIDE, CompositionScanner.effectiveLensKind(LensKind.WIDE, 2.0f))
        assertEquals(LensKind.TELEPHOTO, CompositionScanner.effectiveLensKind(LensKind.WIDE, 3.0f))
    }

    @Test
    fun distantBuildingRecommends3xThen6xZoom() {
        val wideAt1x = CompositionScanner.recommendDistantBuildingZoom(
            aiLabels = listOf("Building", "Sky"),
            bestBoxWidth = 0.42f, bestBoxHeight = 0.44f, bestScale = 0.40f,
            currentLens = LensKind.WIDE, currentZoomRatio = 1.0f
        )
        assertEquals(3.0f, wideAt1x?.first ?: -1f, 1e-4f)

        val uwTower = CompositionScanner.recommendDistantBuildingZoom(
            aiLabels = listOf("Tower"),
            bestBoxWidth = 0.50f, bestBoxHeight = 0.52f, bestScale = 0.56f,
            currentLens = LensKind.ULTRAWIDE, currentZoomRatio = 0.5f
        )
        assertEquals(3.0f, uwTower?.first ?: -1f, 1e-4f)

        val teleStillFar = CompositionScanner.recommendDistantBuildingZoom(
            aiLabels = listOf("Skyscraper", "Architecture"),
            bestBoxWidth = 0.38f, bestBoxHeight = 0.42f, bestScale = 0.40f,
            currentLens = LensKind.TELEPHOTO, currentZoomRatio = 3.0f
        )
        assertEquals(6.0f, teleStillFar?.first ?: -1f, 1e-4f)

        // Already filling the frame -> do NOT tell user to zoom in!
        val closeBuilding = CompositionScanner.recommendDistantBuildingZoom(
            aiLabels = listOf("Building"),
            bestBoxWidth = 0.78f, bestBoxHeight = 0.80f, bestScale = 0.74f,
            currentLens = LensKind.WIDE, currentZoomRatio = 1.0f
        )
        assertEquals(null, closeBuilding)

        // Selfie & non-building labels -> null
        assertEquals(null, CompositionScanner.recommendDistantBuildingZoom(listOf("Building"), 0.4f, 0.4f, 0.4f, LensKind.SELFIE, 1.0f))
        assertEquals(null, CompositionScanner.recommendDistantBuildingZoom(listOf("Food"), 0.4f, 0.4f, 0.4f, LensKind.WIDE, 1.0f))
    }

    @Test
    fun isoAwareNoiseCapsDaylightFoliageAndRaisesNightNoise() {
        val daylightHighTex = SceneEnhanceEngine.estimateIsoAwareNoise(flatPatchLap = 0.22f, iso = 220)
        assertTrue("ISO 220 daylight should stay <= 24%, got $daylightHighTex", daylightHighTex <= 0.24f)

        val nightNoisy = SceneEnhanceEngine.estimateIsoAwareNoise(flatPatchLap = 0.14f, iso = 3200)
        assertTrue("ISO 3200 night shot should report high noise, got $nightNoisy", nightNoisy >= 0.70f)

        val cleanDaylight = SceneEnhanceEngine.estimateIsoAwareNoise(flatPatchLap = 0.01f, iso = 100)
        assertTrue("ISO 100 clean scene should be near zero noise, got $cleanDaylight", cleanDaylight < 0.08f)
    }
}
