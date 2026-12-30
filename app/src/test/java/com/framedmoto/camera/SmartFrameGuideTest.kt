package com.framedmoto.camera

import com.framedmoto.camera.data.CaptureMode
import com.framedmoto.camera.data.Edge50UltraProfile
import com.framedmoto.camera.data.LensKind
import com.framedmoto.camera.data.NormalizedBox
import com.framedmoto.camera.vision.SmartFrameGuideEngine
import com.framedmoto.camera.vision.SmartFrameGuideEngine.GuideActionType
import com.framedmoto.camera.vision.SmartFrameGuideEngine.HintSmoother
import com.framedmoto.camera.vision.SmartFrameGuideEngine.SmartGuideInput
import com.framedmoto.camera.vision.SmartFrameGuideEngine.SmartScenario
import com.framedmoto.camera.vision.UniversalObjectDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartFrameGuideTest {

    private fun baseInput(
        box: NormalizedBox = NormalizedBox(0.25f, 0.25f, 0.75f, 0.75f),
        labels: List<String> = emptyList(),
        faceCount: Int = 0,
        primaryFace: NormalizedBox? = null,
        eyeY: Float? = null,
        lens: LensKind = LensKind.WIDE,
        zoom: Float = 1.0f,
        mode: CaptureMode = CaptureMode.PHOTO,
        rollDeg: Float = 0f,
        pitchDeg: Float = 0f,
        meanLuma: Float = 0.48f,
        isBrightSky: Boolean = false,
        isBacklit: Boolean = false,
        isSunset: Boolean = false,
        isDocHeuristic: Boolean = false,
        isLowLight: Boolean = false,
        hasShakeRisk: Boolean = false,
        iso: Int = 100,
        sharpness: Float = 0.50f,
        liveFocusDist: Float = 1.0f,
        minFocusDist: Float = 10.0f,
        velX: Float = 0f,
        velY: Float = 0f,
        hasTap: Boolean = false,
        detectedByModel: Boolean = false,
        visibleCrop: NormalizedBox = NormalizedBox(0f, 0f, 1f, 1f)
    ) = SmartGuideInput(
        subjectBox = box,
        hasTappedPoint = hasTap,
        faceCount = faceCount,
        primaryFaceBox = primaryFace,
        eyeY = eyeY,
        detectedByObjectModel = detectedByModel,
        aiLabels = labels,
        fallbackLabel = "Subject",
        currentLens = lens,
        currentZoomRatio = zoom,
        captureMode = mode,
        rollDeg = rollDeg,
        pitchDeg = pitchDeg,
        meanLuma = meanLuma,
        isBrightSky = isBrightSky,
        isBacklit = isBacklit,
        isSunset = isSunset,
        isDocumentHeuristic = isDocHeuristic,
        isLowLight = isLowLight,
        hasShakeRisk = hasShakeRisk,
        iso = iso,
        subjectSharpness = sharpness,
        liveFocusDist = liveFocusDist,
        minFocusDist = minFocusDist,
        velX = velX,
        velY = velY,
        detectionConfidence = 0.85f,
        visibleCrop = visibleCrop
    )

    @Test
    fun flowerCloseupChecksSizeAndTooNearFocus() {
        val small = SmartFrameGuideEngine.evaluate(baseInput(box = NormalizedBox(0.35f, 0.35f, 0.65f, 0.65f), labels = listOf("Flower")))
        assertEquals(SmartScenario.FLOWER_CLOSEUP, small.scenario)
        assertEquals(GuideActionType.ZOOM_2X, small.actionType)
        assertFalse(small.isReady)

        val tooNear = SmartFrameGuideEngine.evaluate(
            baseInput(box = NormalizedBox(0.22f, 0.22f, 0.78f, 0.78f), labels = listOf("Flower"), liveFocusDist = 9.5f, minFocusDist = 10.0f)
        )
        assertEquals("Move back slightly", tooNear.shortHint)
        assertFalse(tooNear.isReady)

        val justRight = SmartFrameGuideEngine.evaluate(
            baseInput(box = NormalizedBox(0.20f, 0.20f, 0.80f, 0.78f), labels = listOf("Flower"))
        )
        assertTrue(justRight.isReady)
    }

    @Test
    fun distantBuildingShowsZoomToFitAndChecksRoofAndBase() {
        val far = SmartFrameGuideEngine.evaluate(baseInput(box = NormalizedBox(0.34f, 0.36f, 0.66f, 0.68f), labels = listOf("Building")))
        assertEquals(SmartScenario.DISTANT_BUILDING, far.scenario)
        assertEquals(GuideActionType.ZOOM_TO_FIT, far.actionType)
        assertEquals("Zoom to fit", far.actionLabel)

        val roofCut = SmartFrameGuideEngine.evaluate(baseInput(box = NormalizedBox(0.20f, 0.02f, 0.80f, 0.78f), labels = listOf("Tower")))
        assertFalse(roofCut.isReady)
        assertTrue(roofCut.shortHint.contains("roof", ignoreCase = true))

        val framed = SmartFrameGuideEngine.evaluate(baseInput(box = NormalizedBox(0.18f, 0.14f, 0.82f, 0.84f), labels = listOf("Building")))
        assertTrue(framed.isReady)
    }

    @Test
    fun portraitChecksEyesAndHandsFeetCut() {
        val cutBottom = SmartFrameGuideEngine.evaluate(
            baseInput(box = NormalizedBox(0.25f, 0.18f, 0.75f, 0.98f), faceCount = 1, primaryFace = NormalizedBox(0.40f, 0.22f, 0.60f, 0.42f), eyeY = 0.30f)
        )
        assertEquals(SmartScenario.PORTRAIT, cutBottom.scenario)
        assertTrue(cutBottom.shortHint.contains("feet", ignoreCase = true))
        assertFalse(cutBottom.isReady)

        val ready = SmartFrameGuideEngine.evaluate(
            baseInput(box = NormalizedBox(0.24f, 0.18f, 0.76f, 0.84f), faceCount = 1, primaryFace = NormalizedBox(0.40f, 0.24f, 0.60f, 0.44f), eyeY = 0.33f)
        )
        assertTrue(ready.isReady)
    }

    @Test
    fun groupPetFoodLandscapeSunsetDocMotionNightUnknown() {
        // Group tight margins
        val grp = SmartFrameGuideEngine.evaluate(baseInput(box = NormalizedBox(0.03f, 0.20f, 0.97f, 0.80f), faceCount = 3))
        assertEquals(SmartScenario.GROUP, grp.scenario)
        assertEquals("Step back", grp.shortHint)

        // Pet/child high angle
        val pet = SmartFrameGuideEngine.evaluate(baseInput(labels = listOf("Dog"), pitchDeg = -35f))
        assertEquals(SmartScenario.PET_CHILD, pet.scenario)
        assertEquals("Lower your phone", pet.shortHint)

        // Food upright -> shoot from above / 45°
        val food = SmartFrameGuideEngine.evaluate(baseInput(labels = listOf("Food"), pitchDeg = -10f))
        assertEquals(SmartScenario.FOOD, food.scenario)
        assertEquals("Shoot from above", food.shortHint)
        val foodFlat = SmartFrameGuideEngine.evaluate(baseInput(labels = listOf("Food"), pitchDeg = -80f))
        assertTrue(foodFlat.isReady)

        // Landscape tilt
        val land = SmartFrameGuideEngine.evaluate(baseInput(labels = listOf("Landscape"), rollDeg = 5.0f))
        assertEquals(SmartScenario.LANDSCAPE, land.scenario)
        assertEquals("Level horizon", land.shortHint)

        // Sunset & backlit
        val backlit = SmartFrameGuideEngine.evaluate(baseInput(isBacklit = true, mode = CaptureMode.PHOTO))
        assertEquals(SmartScenario.SUNSET_BACKLIT, backlit.scenario)
        assertEquals(GuideActionType.ENABLE_HDR, backlit.actionType)
        val sunset = SmartFrameGuideEngine.evaluate(baseInput(isSunset = true, mode = CaptureMode.ULTRA_HDR))
        assertEquals("Tap the sky", sunset.shortHint)

        // Document flat & corners
        val docTilted = SmartFrameGuideEngine.evaluate(baseInput(isDocHeuristic = true, pitchDeg = -25f))
        assertEquals(SmartScenario.DOCUMENT, docTilted.scenario)
        assertEquals("Hold phone flat", docTilted.shortHint)
        val docClipped = SmartFrameGuideEngine.evaluate(baseInput(box = NormalizedBox(0.02f, 0.20f, 0.80f, 0.80f), isDocHeuristic = true, pitchDeg = -82f))
        assertEquals("Show all 4 corners", docClipped.shortHint)

        // Moving subject lead space
        val moving = SmartFrameGuideEngine.evaluate(
            baseInput(box = NormalizedBox(0.55f, 0.30f, 0.88f, 0.70f), velX = 0.08f, detectedByModel = true)
        )
        assertEquals(SmartScenario.MOVING_SUBJECT, moving.scenario)
        assertEquals("Leave space ahead", moving.shortHint)

        // Night
        val night = SmartFrameGuideEngine.evaluate(baseInput(meanLuma = 0.12f, isLowLight = true, hasShakeRisk = true, iso = 3200))
        assertEquals(SmartScenario.NIGHT, night.scenario)
        assertEquals("Hold still", night.shortHint)
        assertFalse(night.isReady)

        // Unknown -> grid only (no frame, no hint)
        val unknown = SmartFrameGuideEngine.evaluate(baseInput(detectedByModel = false, labels = emptyList()))
        assertEquals(SmartScenario.UNKNOWN, unknown.scenario)
        assertFalse(unknown.showFrame)
        assertEquals("", unknown.shortHint)
    }

    @Test
    fun tappedPointTakesPriorityInObjectCandidatePicker() {
        val centerObj = UniversalObjectDetector.CandidateObject(NormalizedBox(0.30f, 0.30f, 0.70f, 0.70f), "Bottle", 0.9f)
        val tappedObj = UniversalObjectDetector.CandidateObject(NormalizedBox(0.08f, 0.10f, 0.26f, 0.36f), "Cup", 0.6f)
        val picked = UniversalObjectDetector.pickBestObjectCandidate(listOf(centerObj, tappedObj), preferredPoint = 0.15f to 0.22f)
        assertNotNull(picked)
        assertEquals("Cup", picked?.label)
    }

    @Test
    fun digitalZoomWarningTriggersPastOpticalRange() {
        assertFalse(Edge50UltraProfile.isBeyondOpticalZoom(1.0f, isFront = false))
        assertFalse(Edge50UltraProfile.isBeyondOpticalZoom(3.0f, isFront = false))
        assertTrue(Edge50UltraProfile.isBeyondOpticalZoom(4.2f, isFront = false))
        assertFalse(Edge50UltraProfile.isBeyondOpticalZoom(1.0f, isFront = true))
        assertTrue(Edge50UltraProfile.isBeyondOpticalZoom(1.8f, isFront = true))

        val out = SmartFrameGuideEngine.evaluate(baseInput(labels = listOf("Building"), zoom = 5.0f))
        assertEquals("Digital zoom · May lose detail", out.digitalZoomWarning)
        val optical = SmartFrameGuideEngine.evaluate(baseInput(labels = listOf("Building"), zoom = 3.0f))
        assertNull(optical.digitalZoomWarning)
    }

    @Test
    fun hintSmootherPreventsFlickerAndPulsesReadyOnce() {
        val smoother = HintSmoother()
        val adjust = SmartFrameGuideEngine.SmartGuideOutput(
            SmartScenario.FLOWER_CLOSEUP, true, NormalizedBox(0.2f, 0.2f, 0.8f, 0.8f), "Move closer", 0f, 0f, false
        )
        val flicker = adjust.copy(shortHint = "Tilt up")
        val ready = adjust.copy(shortHint = "Ready to shoot", isReady = true)

        val s1 = smoother.update(adjust, 1000L)
        assertEquals("Move closer", s1.hint)
        assertFalse(s1.justBecameReady)

        // Single-tick flicker should NOT flip the hint immediately
        val s2 = smoother.update(flicker, 1500L)
        assertEquals("Move closer", s2.hint)

        // Transition to READY requires 2 stable ticks, then fires justBecameReady EXACTLY ONCE
        val s3 = smoother.update(ready, 2600L)
        assertFalse(s3.justBecameReady)
        val s4 = smoother.update(ready, 3200L)
        assertTrue(s4.isReady)
        assertTrue(s4.justBecameReady)
        val s5 = smoother.update(ready, 3800L)
        assertTrue(s5.isReady)
        assertFalse(s5.justBecameReady)
    }

    @Test
    fun visibleCropDetectsClippingInsideSquareMatte() {
        // 1:1 matte inside a 0.71 portrait container sits around y=0.145..0.855
        val squareCrop = SmartFrameGuideEngine.computeVisibleCrop(targetAspectPortrait = 1.0f, viewAspect = 0.71f)
        assertTrue(squareCrop.top > 0.12f && squareCrop.bottom < 0.88f)

        // Building roof at y=0.16 is right at the top of the 1:1 matte -> must warn instead of Ready!
        val clippedInSquare = SmartFrameGuideEngine.evaluate(
            baseInput(
                box = NormalizedBox(0.22f, 0.16f, 0.78f, 0.72f),
                labels = listOf("Building"),
                visibleCrop = squareCrop
            )
        )
        assertFalse(clippedInSquare.isReady)
        assertTrue(clippedInSquare.shortHint.contains("roof", ignoreCase = true))
    }

    @Test
    fun handheldShakeSuppressesFalseMovingSubjectAndUntaggedBlobStaysQuiet() {
        val shakyPan = SmartFrameGuideEngine.evaluate(
            baseInput(
                box = NormalizedBox(0.55f, 0.30f, 0.88f, 0.70f),
                velX = 0.08f,
                hasShakeRisk = true,
                detectedByModel = true
            )
        )
        assertFalse(shakyPan.scenario == SmartScenario.MOVING_SUBJECT)

        val randomSharpWall = SmartFrameGuideEngine.evaluate(
            baseInput(
                box = NormalizedBox(0.22f, 0.22f, 0.78f, 0.78f),
                detectedByModel = true,
                labels = emptyList(),
                sharpness = 0.65f,
                hasTap = false
            )
        )
        assertEquals(SmartScenario.UNKNOWN, randomSharpWall.scenario)
        assertFalse(randomSharpWall.showFrame)
    }
}
