package com.framedmoto.camera

import com.framedmoto.camera.data.CaptureMode
import com.framedmoto.camera.data.LensKind
import com.framedmoto.camera.data.NormalizedBox
import com.framedmoto.camera.vision.UniversalObjectDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class UniversalObjectDetectorTest {

    private fun rgb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    private fun makeCanvas(w: Int, h: Int, bg: Int): IntArray = IntArray(w * h) { bg }

    private fun fillRect(px: IntArray, w: Int, h: Int, x0: Int, y0: Int, x1: Int, y1: Int, color: Int) {
        for (y in y0.coerceAtLeast(0) until y1.coerceAtMost(h)) {
            for (x in x0.coerceAtLeast(0) until x1.coerceAtMost(w)) {
                px[y * w + x] = color
            }
        }
    }

    @Test
    fun detectsAchromaticWhiteMugOnDarkDesk() {
        val w = 160
        val h = 200
        val px = makeCanvas(w, h, rgb(40, 38, 36))
        // White mug body + handle (zero saturation!)
        fillRect(px, w, h, 55, 70, 105, 132, rgb(242, 242, 240))
        fillRect(px, w, h, 103, 85, 118, 118, rgb(242, 242, 240))

        val det = UniversalObjectDetector.detectFromArgb(px, w, h)
        assertNotNull("Expected white mug detection", det)
        det!!
        assertTrue("Center X should sit near mug (~0.52), got ${det.box.centerX}", abs(det.box.centerX - 0.52f) < 0.08f)
        assertTrue("Center Y should sit near mug (~0.50), got ${det.box.centerY}", abs(det.box.centerY - 0.50f) < 0.08f)
        assertFalse("Centered mug should not be edge clipped", det.isEdgeClipped)
    }

    @Test
    fun detectsBlackPhoneAndIgnoresCornerSpeck() {
        val w = 160
        val h = 200
        val px = makeCanvas(w, h, rgb(238, 238, 240))
        // Centered black phone
        fillRect(px, w, h, 60, 56, 100, 140, rgb(18, 18, 22))
        // Tiny dark distractor stuck in upper-right corner
        fillRect(px, w, h, 145, 0, 160, 20, rgb(10, 10, 12))

        val det = UniversalObjectDetector.detectFromArgb(px, w, h)
        assertNotNull("Expected black phone detection", det)
        det!!
        assertTrue("Must lock onto centered phone, not upper-right speck (cx=${det.box.centerX})", abs(det.box.centerX - 0.50f) < 0.08f)
        assertTrue("Must stay vertically centered (cy=${det.box.centerY})", abs(det.box.centerY - 0.49f) < 0.08f)
    }

    @Test
    fun detectsCenteredHeroAndIgnoresUpperRightBudDistractor() {
        val w = 160
        val h = 200
        val px = makeCanvas(w, h, rgb(38, 56, 40)) // dark green foliage bg
        // Hero pink object dead center
        fillRect(px, w, h, 46, 56, 114, 124, rgb(218, 118, 182))
        // Small pink petal sticking in from upper-right edge
        fillRect(px, w, h, 144, 12, 160, 38, rgb(225, 110, 185))

        val det = UniversalObjectDetector.detectFromArgb(px, w, h)
        assertNotNull(det)
        det!!
        assertTrue("Hero X must stay near 0.50, got ${det.box.centerX}", abs(det.box.centerX - 0.50f) < 0.08f)
        assertTrue("Hero Y must stay near 0.45, got ${det.box.centerY}", abs(det.box.centerY - 0.45f) < 0.08f)
    }

    @Test
    fun detectsHugeCloseUpAndPreservesClippedBounds() {
        val w = 160
        val h = 200
        val px = makeCanvas(w, h, rgb(42, 48, 42))
        // Object filling nearly the entire frame (e.g. 85mm too close!)
        fillRect(px, w, h, 4, 8, 156, 192, rgb(210, 125, 175))

        val det = UniversalObjectDetector.detectFromArgb(px, w, h)
        assertNotNull(det)
        det!!
        assertTrue("Huge object width should be > 0.78, got ${det.box.width}", det.box.width > 0.78f)
        assertTrue("Huge object height should be > 0.78, got ${det.box.height}", det.box.height > 0.78f)
        assertTrue("Huge object should trigger edge clipping", det.isEdgeClipped)
    }

    @Test
    fun portrait85mmZoomOutSuggestionWhenObjectTooTight() {
        val tightBox = NormalizedBox(0.03f, 0.06f, 0.96f, 0.92f)
        val advice = UniversalObjectDetector.computeFramingAdvice(
            subjectBox = tightBox,
            currentLens = LensKind.TELEPHOTO,
            currentZoomRatio = 3.70f,
            captureMode = CaptureMode.PORTRAIT,
            hasFace = false,
            faceCount = 0,
            isLowLight = false,
            isDocument = false,
            isBrightSky = false,
            isSunset = false,
            diagFrac = 0.1f,
            horizFrac = 0.2f,
            symScore = 0.5f,
            subjectLabel = "Coffee mug",
            minZoom = 0.5f,
            maxZoom = 10.0f
        )
        assertTrue("Should recommend zoom change from 85mm", advice.needsZoomChange)
        assertTrue("Recommended zoom should be < 3.70x, got ${advice.recommendedZoomRatio}", advice.recommendedZoomRatio < 3.0f)
        assertTrue("Action should indicate ZOOM OUT, got ${advice.framingAction}", advice.framingAction.contains("ZOOM OUT"))
        assertTrue("Tip should mention object name, got ${advice.instruction}", advice.instruction.contains("Coffee mug"))
        assertTrue("Zoom hint should show wider portrait mm label, got ${advice.zoomHintLabel}", advice.zoomHintLabel in setOf("72mm", "50mm", "35mm", "24mm"))
    }

    @Test
    fun photo1xZoomInSuggestionWhenObjectIsSmall() {
        val smallBox = NormalizedBox(0.38f, 0.36f, 0.62f, 0.60f)
        val advice = UniversalObjectDetector.computeFramingAdvice(
            subjectBox = smallBox,
            currentLens = LensKind.WIDE,
            currentZoomRatio = 1.0f,
            captureMode = CaptureMode.PHOTO,
            hasFace = false,
            faceCount = 0,
            isLowLight = false,
            isDocument = false,
            isBrightSky = false,
            isSunset = false,
            diagFrac = 0.1f,
            horizFrac = 0.2f,
            symScore = 0.4f,
            subjectLabel = "Watch",
            minZoom = 0.5f,
            maxZoom = 10.0f
        )
        assertTrue("Should recommend zoom in for small object", advice.needsZoomChange)
        assertTrue("Recommended zoom should be >= 1.5x, got ${advice.recommendedZoomRatio}", advice.recommendedZoomRatio >= 1.5f)
        assertTrue("Action should say ZOOM IN, got ${advice.framingAction}", advice.framingAction.contains("ZOOM IN"))
        assertTrue("Ideal box should be tighter zoom crop preview", advice.idealBox.width < 0.80f)
    }

    @Test
    fun offCenterObjectGetsNearestAnchorAndDirectionalGuidance() {
        val rightBox = NormalizedBox(0.62f, 0.28f, 0.96f, 0.64f) // cx = 0.79
        val advice = UniversalObjectDetector.computeFramingAdvice(
            subjectBox = rightBox,
            currentLens = LensKind.WIDE,
            currentZoomRatio = 1.0f,
            captureMode = CaptureMode.PHOTO,
            hasFace = false,
            faceCount = 0,
            isLowLight = false,
            isDocument = false,
            isBrightSky = false,
            isSunset = false,
            diagFrac = 0.1f,
            horizFrac = 0.2f,
            symScore = 0.3f,
            subjectLabel = "Cup",
            minZoom = 0.5f,
            maxZoom = 10.0f
        )
        assertTrue("Should guide camera right to center off-right object, got dx=${advice.panDeltaX}", advice.panDeltaX > 0.08f)
        assertTrue("Action should guide PAN RIGHT, got ${advice.framingAction}", advice.framingAction.contains("PAN RIGHT"))
        assertTrue("Ideal box should shift left toward golden ratio/center", advice.idealBox.centerX < rightBox.centerX)
    }

    @Test
    fun needsLensOrZoomSwitchDetectsSameLensZoomChanges() {
        assertTrue(
            "1x -> 2x on same WIDE lens MUST count as zoom switch",
            UniversalObjectDetector.needsLensOrZoomSwitch(LensKind.WIDE, 1.0f, LensKind.WIDE, 2.0f)
        )
        assertTrue(
            "85mm (3.7x) -> 50mm (2.17x) MUST count as zoom switch",
            UniversalObjectDetector.needsLensOrZoomSwitch(LensKind.TELEPHOTO, 3.70f, LensKind.WIDE, 2.17f)
        )
        assertFalse(
            "Tiny 5% zoom delta should NOT trigger chip",
            UniversalObjectDetector.needsLensOrZoomSwitch(LensKind.WIDE, 1.0f, LensKind.WIDE, 1.05f)
        )
    }

    @Test
    fun pickBestObjectCandidateRejectsGiantWallAndCornerSpeck() {
        val wall = UniversalObjectDetector.CandidateObject(
            NormalizedBox(0.01f, 0.01f, 0.99f, 0.99f), label = "Place", confidence = 0.85f
        )
        val speck = UniversalObjectDetector.CandidateObject(
            NormalizedBox(0.88f, 0.01f, 0.99f, 0.12f), label = "Unknown", confidence = 0.75f
        )
        val heroMug = UniversalObjectDetector.CandidateObject(
            NormalizedBox(0.28f, 0.28f, 0.72f, 0.70f), label = "Home good", confidence = 0.72f
        )
        val picked = UniversalObjectDetector.pickBestObjectCandidate(listOf(wall, speck, heroMug))
        assertEquals(heroMug.box, picked?.box)
    }
}
