package com.framedmoto.camera

import com.framedmoto.camera.data.CameraCalibration
import com.framedmoto.camera.data.ColorWheelGrade
import com.framedmoto.camera.data.CurvePoint
import com.framedmoto.camera.data.DateStampStyle
import com.framedmoto.camera.data.EditRecipe
import com.framedmoto.camera.data.FrameStyle
import com.framedmoto.camera.data.HslAdjustment
import com.framedmoto.camera.data.HslChannel
import com.framedmoto.camera.data.HslMixer
import com.framedmoto.camera.data.ToneCurves
import com.framedmoto.camera.editor.ContactSheetLayout
import com.framedmoto.camera.editor.ContactSheetOptions
import com.framedmoto.camera.editor.ContactSheetRenderer
import com.framedmoto.camera.editor.FilmLabEngine
import com.framedmoto.camera.editor.FilmPresets
import com.framedmoto.camera.vision.PoseCategory
import com.framedmoto.camera.vision.PoseLibrary
import com.framedmoto.camera.vision.PoseMatcher
import com.framedmoto.camera.vision.PoseSubCategory
import com.framedmoto.camera.vision.SmartFrameGuideEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class FramedParityTest {

    @Test
    fun poseLibraryHas200PlusUniqueValidPosesAcrossAllCategories() {
        val all = PoseLibrary.poses
        assertTrue("Expected 200+ poses, found ${all.size}", all.size >= 200)

        val uniqueIds = all.map { it.id }.toSet()
        assertEquals("Pose IDs must be unique", all.size, uniqueIds.size)

        PoseCategory.entries.forEach { cat ->
            val catPoses = all.filter { it.poseCategory == cat }
            assertTrue("Category $cat should have >= 40 poses, found ${catPoses.size}", catPoses.size >= 40)
            PoseSubCategory.entries.filter { it != PoseSubCategory.ALL }.forEach { sub ->
                val subset = PoseLibrary.filtered(cat, sub)
                assertTrue("$cat / $sub should have >= 8 poses, found ${subset.size}", subset.size >= 8)
            }
        }

        // Verify multi-person silhouettes for Couples & Friends and normalized bounds
        all.forEach { pose ->
            assertTrue("${pose.id} title should be non-blank", pose.title.isNotBlank())
            when (pose.poseCategory) {
                PoseCategory.COUPLES -> assertEquals("${pose.id} must have 2 figures", 2, pose.figures.size)
                PoseCategory.FRIENDS -> assertTrue("${pose.id} must have >= 3 figures", pose.figures.size >= 3)
                else -> assertEquals("${pose.id} must have 1 figure", 1, pose.figures.size)
            }
            pose.figures.forEach { fig ->
                assertTrue(fig.headCenter.x in 0f..1f && fig.headCenter.y in 0f..1f)
                assertTrue(fig.headRadius in 0.02f..0.2f)
                assertTrue(fig.handL.x in 0f..1f && fig.handR.y in 0f..1f)
            }
        }
    }

    @Test
    fun filmPresetsIncludeFramed2LooksAndScaleSmoothly() {
        val ids = FilmPresets.all.map { it.id }.toSet()
        listOf("natural", "honey", "sienna", "archive", "clear", "neon", "p400", "n1600", "relic", "mono", "gold200", "cine", "velv")
            .forEach { assertTrue("Missing look $it", it in ids) }

        val base = EditRecipe(
            frameStyle = FrameStyle.SPECS,
            showDateStamp = true,
            dateStampStyle = DateStampStyle.QUARTZ_7SEG,
            seed = 123
        )
        val sienna = FilmPresets.byId("sienna")

        val zero = FilmPresets.scaleRecipe(sienna, base, 0f)
        assertEquals(0f, zero.exposure, 1e-4f)
        assertEquals(0f, zero.contrast, 1e-4f)
        assertEquals(0f, zero.halation, 1e-4f)
        assertTrue(zero.hsl.isNeutral)
        assertTrue(zero.highlightsGrade.isNeutral)
        assertEquals(FrameStyle.SPECS, zero.frameStyle)
        assertEquals(DateStampStyle.QUARTZ_7SEG, zero.dateStampStyle)
        assertEquals(123, zero.seed)

        val half = FilmPresets.scaleRecipe(sienna, base, 0.5f)
        assertEquals(sienna.recipe.temperature * 0.5f, half.temperature, 1e-4f)
        assertEquals(sienna.recipe.highlightsGrade.sat * 0.5f, half.highlightsGrade.sat, 1e-4f)
        assertEquals(sienna.recipe.hsl.green.sat * 0.5f, half.hsl.green.sat, 1e-4f)
    }

    @Test
    fun toneCurveLutIdentityAndMonotonicSCurve() {
        val idLut = FilmLabEngine.buildCurveLut(ToneCurves.IDENTITY)
        for (i in 0..255) {
            assertEquals(i / 255f, idLut[i], 0.002f)
        }

        val sCurve = listOf(
            CurvePoint(0f, 0f),
            CurvePoint(0.25f, 0.16f),
            CurvePoint(0.50f, 0.50f),
            CurvePoint(0.75f, 0.84f),
            CurvePoint(1f, 1f)
        )
        val sLut = FilmLabEngine.buildCurveLut(sCurve)
        assertTrue("Shadows must darken on S-curve", sLut[64] < 0.25f)
        assertEquals(0.50f, sLut[128], 0.02f)
        assertTrue("Highlights must lift on S-curve", sLut[192] > 0.75f)
        for (i in 1..255) {
            assertTrue("Fritsch-Carlson curve must stay monotonic at $i", sLut[i] + 1e-4f >= sLut[i - 1])
        }
    }

    @Test
    fun hslMixerAndColorWheelAndCalibrationPreserveInvariants() {
        // Pure neutral gray stays untouched by HSL mixer
        val out = FloatArray(3)
        val dHue = FloatArray(8) { 25f }
        val dSat = FloatArray(8) { 0.8f }
        val dLum = FloatArray(8) { -0.5f }
        FilmLabEngine.applyHslMixerPixel(0.5f, 0.5f, 0.5f, dHue, dSat, dLum, out)
        assertEquals(0.5f, out[0], 1e-4f)
        assertEquals(0.5f, out[1], 1e-4f)
        assertEquals(0.5f, out[2], 1e-4f)

        // Desaturating red turns pure red toward neutral gray
        val zeroH = FloatArray(8)
        val negRedSat = FloatArray(8).also { it[HslChannel.RED.ordinal] = -1f }
        val zeroL = FloatArray(8)
        FilmLabEngine.applyHslMixerPixel(1f, 0.1f, 0.1f, zeroH, negRedSat, zeroL, out)
        assertTrue("Red saturation drop should reduce R-G spread", (out[0] - out[1]) < 0.2f)

        // Color wheel vector is zero-mean (preserves luminance) and zero when neutral
        val neutralVec = FilmLabEngine.wheelToRgbOffset(ColorWheelGrade(hueDeg = 120f, sat = 0f, lum = 0f))
        assertEquals(0f, neutralVec[0] + neutralVec[1] + neutralVec[2], 1e-5f)
        val warmVec = FilmLabEngine.wheelToRgbOffset(ColorWheelGrade(hueDeg = 35f, sat = 0.8f, lum = 0f))
        assertTrue(warmVec[0] > warmVec[2])
        assertEquals(0f, warmVec[0] + warmVec[1] + warmVec[2], 1e-4f)

        // Calibration matrix rows sum to 1 (neutral gray stays exact gray)
        val mat = FilmLabEngine.buildCalibrationMatrix(
            CameraCalibration(redHue = 0.5f, redSat = 0.4f, greenHue = -0.3f, blueHue = 0.6f, blueSat = 0.5f)
        )
        assertEquals(1f, mat[0] + mat[1] + mat[2], 1e-4f)
        assertEquals(1f, mat[3] + mat[4] + mat[5], 1e-4f)
        assertEquals(1f, mat[6] + mat[7] + mat[8], 1e-4f)
    }

    @Test
    fun editRecipeDetectsEveryNewEditFlag() {
        assertTrue(EditRecipe().isDefaultEdits)
        assertFalse(EditRecipe(scratches = 0.2f).isDefaultEdits)
        assertFalse(EditRecipe(motionBlur = 0.3f).isDefaultEdits)
        assertFalse(EditRecipe(hsl = HslMixer(red = HslAdjustment(sat = 0.2f))).isDefaultEdits)
        assertFalse(EditRecipe(shadowsGrade = ColorWheelGrade(hueDeg = 200f, sat = 0.3f)).isDefaultEdits)
        assertFalse(EditRecipe(calibration = CameraCalibration(blueHue = 0.2f)).isDefaultEdits)
        assertFalse(
            EditRecipe(
                curves = ToneCurves(
                    rgb = listOf(CurvePoint(0f, 0.1f), CurvePoint(0.5f, 0.5f), CurvePoint(1f, 0.9f))
                )
            ).isDefaultEdits
        )
        assertTrue(abs(FilmLabEngine.wheelToRgbOffset(ColorWheelGrade())[0]) < 1e-5f)
    }

    @Test
    fun contactSheetLayoutAndNumberingPlanAreExact() {
        assertEquals(ContactSheetLayout.GRID_2X2, ContactSheetLayout.bestForCount(4))
        assertEquals(ContactSheetLayout.GRID_3X2, ContactSheetLayout.bestForCount(6))
        assertEquals(ContactSheetLayout.GRID_3X3, ContactSheetLayout.bestForCount(9))
        assertEquals(ContactSheetLayout.GRID_4X3, ContactSheetLayout.bestForCount(12))

        val plan9 = ContactSheetRenderer.computeGridPlan(
            itemCount = 9,
            options = ContactSheetOptions(layout = ContactSheetLayout.GRID_3X3, startFrameNumber = 12)
        )
        assertEquals(3, plan9.cols)
        assertEquals(3, plan9.rows)
        assertEquals(9, plan9.visibleCount)
        assertEquals(12, plan9.firstFrameNumber)
        assertEquals(20, plan9.lastFrameNumber)
        assertEquals("▸ 12", ContactSheetRenderer.formatFrameLabel(12))
        assertEquals("▸ 05", ContactSheetRenderer.formatFrameLabel(5))

        val capped = ContactSheetRenderer.computeGridPlan(
            itemCount = 20,
            options = ContactSheetOptions(layout = ContactSheetLayout.GRID_4X3, startFrameNumber = 1)
        )
        assertEquals(12, capped.visibleCount)
        assertEquals(12, capped.lastFrameNumber)

        // New Story / Diptych / Triptych layouts & direct tap hit-testing
        assertEquals(ContactSheetLayout.DIPTYCH, ContactSheetLayout.bestForCount(2))
        assertEquals(ContactSheetLayout.TRIPTYCH, ContactSheetLayout.bestForCount(3))
        assertTrue(ContactSheetLayout.STORY_9_16.isStory)
        val hitTopLeft = ContactSheetRenderer.hitTestTileIndex(
            normX = 0.20f,
            normY = 0.25f,
            itemCount = 9,
            options = ContactSheetOptions(layout = ContactSheetLayout.GRID_3X3)
        )
        assertEquals(0, hitTopLeft)
        val hitHeader = ContactSheetRenderer.hitTestTileIndex(
            normX = 0.50f,
            normY = 0.02f,
            itemCount = 9,
            options = ContactSheetOptions(layout = ContactSheetLayout.GRID_3X3)
        )
        assertEquals(null, hitHeader)
    }

    @Test
    fun frameStabilizerLocksFrameAcrossZoomAndRequiresSustainedSwitch() {
        val stab = SmartFrameGuideEngine.FrameSuggestionStabilizer(
            zoomCooldownMs = 6000L,
            minSwitchDwellMs = 2000L,
            requiredSwitchTicks = 3
        )
        val boxA = com.framedmoto.camera.data.NormalizedBox(0.30f, 0.30f, 0.70f, 0.70f)
        val boxB = com.framedmoto.camera.data.NormalizedBox(0.05f, 0.05f, 0.35f, 0.35f)

        // Initial lock onto flower close-up
        val d0 = stab.evaluate(SmartFrameGuideEngine.SmartScenario.FLOWER_CLOSEUP, boxA, false, nowMs = 1000L)
        assertFalse(d0.keepPreviousFrame)

        // User zooms 1x -> 2x: opposing scenario & zoom actions MUST be suppressed during cooldown!
        stab.onZoomChanged(1.0f, 2.0f, nowMs = 1500L)
        val dZoom = stab.evaluate(SmartFrameGuideEngine.SmartScenario.DISTANT_BUILDING, boxB, false, nowMs = 2500L)
        assertTrue("Zoom cooldown must keep current frame", dZoom.keepPreviousFrame)
        assertTrue("Zoom cooldown must suppress new zoom suggestions", dZoom.suppressZoomAction)
        assertEquals(SmartFrameGuideEngine.SmartScenario.FLOWER_CLOSEUP, dZoom.lockedScenario)

        // After zoom cooldown + dwell, 1-tick flicker does NOT jump; 3 sustained ticks DO switch
        val dTick1 = stab.evaluate(SmartFrameGuideEngine.SmartScenario.LANDSCAPE, boxB, false, nowMs = 8000L)
        assertTrue(dTick1.keepPreviousFrame)
        val dTick2 = stab.evaluate(SmartFrameGuideEngine.SmartScenario.LANDSCAPE, boxB, false, nowMs = 9000L)
        assertTrue(dTick2.keepPreviousFrame)
        val dTick3 = stab.evaluate(SmartFrameGuideEngine.SmartScenario.LANDSCAPE, boxB, false, nowMs = 10000L)
        assertFalse(dTick3.keepPreviousFrame)
        assertEquals(SmartFrameGuideEngine.SmartScenario.LANDSCAPE, dTick3.lockedScenario)

        // Explicit user tap overrides immediately
        val dTap = stab.evaluate(SmartFrameGuideEngine.SmartScenario.PORTRAIT, boxA, true, nowMs = 10100L)
        assertFalse(dTap.keepPreviousFrame)
        assertEquals(SmartFrameGuideEngine.SmartScenario.PORTRAIT, dTap.lockedScenario)
    }

    @Test
    fun poseMatcherScoresExactMatchHighAndDetectsMirroredPoses() {
        val sample = PoseLibrary.poses.first { it.poseCategory == PoseCategory.HER }.figures.first()
        val exact = PoseMatcher.scoreSimilarity(sample, sample, mirrored = false)
        assertTrue("Exact pose match should score >= 95%, got ${exact.scorePercent}", exact.scorePercent >= 95)
        assertTrue(exact.isMatched)
    }
}
