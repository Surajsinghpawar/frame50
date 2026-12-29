package com.framedmoto.camera

import com.framedmoto.camera.data.Edge50UltraProfile
import com.framedmoto.camera.data.LensKind
import com.framedmoto.camera.data.ResolvedLens
import com.framedmoto.camera.vision.QuickFrameScorer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BurstAndHardwareTest {

    @Test
    fun yPlaneScorerRewardsSharpTexturedFrameOverFlatFrame() {
        val w = 160
        val h = 120
        val flat = ByteArray(w * h) { 128.toByte() }
        val sharp = ByteArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            if (((x / 4) + (y / 4)) % 2 == 0) 60.toByte() else 200.toByte()
        }

        val flatScorer = QuickFrameScorer()
        val flatScore = flatScorer.scoreYPlane(flat, w, h)

        val sharpScorer = QuickFrameScorer()
        val sharpScore = sharpScorer.scoreYPlane(sharp, w, h)

        assertTrue(
            "Expected sharp checkerboard (${sharpScore.sharpnessScore}) > flat (${flatScore.sharpnessScore})",
            sharpScore.sharpnessScore > flatScore.sharpnessScore + 0.4f
        )
        assertTrue(
            "Expected sharp total (${sharpScore.totalScore}) > flat (${flatScore.totalScore})",
            sharpScore.totalScore > flatScore.totalScore + 20f
        )
    }

    @Test
    fun yPlaneScorerPenalizesClippedHighlights() {
        val w = 160
        val h = 120
        val mid = ByteArray(w * h) { 126.toByte() }
        val blown = ByteArray(w * h) { 255.toByte() }

        val s1 = QuickFrameScorer().scoreYPlane(mid, w, h)
        val s2 = QuickFrameScorer().scoreYPlane(blown, w, h)

        assertTrue(
            "Expected mid-key exposure (${s1.exposureScore}) > blown (${s2.exposureScore})",
            s1.exposureScore > s2.exposureScore + 0.7f
        )
    }

    @Test
    fun yPlaneScorerDetectsMotionBetweenFrames() {
        val w = 160
        val h = 120
        val frameA = ByteArray(w * h) { idx ->
            if ((idx % w) < w / 2) 40.toByte() else 210.toByte()
        }
        val frameBInverted = ByteArray(w * h) { idx ->
            if ((idx % w) < w / 2) 210.toByte() else 40.toByte()
        }

        val scorer = QuickFrameScorer()
        scorer.scoreYPlane(frameA, w, h)
        val steady = scorer.scoreYPlane(frameA, w, h)
        val moved = scorer.scoreYPlane(frameBInverted, w, h)

        assertTrue("Identical frame should have high motion stability (${steady.motionStabilityScore})", steady.motionStabilityScore > 0.95f)
        assertTrue("Large shift should drop motion stability (${moved.motionStabilityScore})", moved.motionStabilityScore < 0.25f)
    }

    @Test
    fun teleLensIsoStopsRespectOv64bHardwareCap() {
        val teleLens = ResolvedLens(
            kind = LensKind.TELEPHOTO,
            cameraId = "0",
            physicalCameraId = "5",
            isoMin = 100,
            isoMax = 1594
        )
        val stops = Edge50UltraProfile.isoStopsFor(teleLens)
            .map { it.second }
            .filter { it > 0 }
        assertTrue("All tele ISO stops should be <= 1594, got $stops", stops.all { it <= 1594 })

        val mainLens = ResolvedLens(
            kind = LensKind.WIDE,
            cameraId = "0",
            physicalCameraId = "2",
            isoMin = 100,
            isoMax = 25500
        )
        val mainStops = Edge50UltraProfile.isoStopsFor(mainLens)
            .map { it.second }
            .filter { it > 0 }
        assertTrue("Main OV50H should expose high ISO stops >= 6400, got $mainStops", mainStops.any { it >= 6400 })
    }

    @Test
    fun equivalentFocalLengthMatchesEdge50UltraOptics() {
        assertEquals(12, Edge50UltraProfile.equivalentFocalMm(0.5f, isFront = false))
        assertEquals(23, Edge50UltraProfile.equivalentFocalMm(1.0f, isFront = false))
        assertEquals(72, Edge50UltraProfile.equivalentFocalMm(3.0f, isFront = false))
        assertEquals(21, Edge50UltraProfile.equivalentFocalMm(1.0f, isFront = true))
    }
}
