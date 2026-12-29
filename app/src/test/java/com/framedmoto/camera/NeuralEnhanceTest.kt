package com.framedmoto.camera

import com.framedmoto.camera.editor.NeuralEnhanceEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NeuralEnhanceTest {

    @Test
    fun computeDeltaArrayComputesBoundedDifference() {
        val inp = floatArrayOf(0.1f, 0.5f, 0.9f)
        val out = floatArrayOf(0.4f, 0.5f, 0.8f)
        val delta = NeuralEnhanceEngine.computeDeltaArray(inp, out)
        assertEquals(3, delta.size)
        assertEquals(0.3f, delta[0], 1e-4f)
        assertEquals(0.0f, delta[1], 1e-4f)
        assertEquals(-0.1f, delta[2], 1e-4f)
    }

    @Test
    fun computeDeltaArrayClampsExtremeValues() {
        val inp = floatArrayOf(0.0f, 1.0f)
        val out = floatArrayOf(1.5f, -0.2f)
        val delta = NeuralEnhanceEngine.computeDeltaArray(inp, out)
        assertEquals(0.75f, delta[0], 1e-4f)
        assertEquals(-0.65f, delta[1], 1e-4f)
    }

    @Test
    fun zeroStrengthLeavesPixelUnchanged() {
        assertEquals(0.25f, NeuralEnhanceEngine.applyHighlightSafeDelta(0.25f, 0.25f, 0.45f, 0f), 1e-4f)
        assertEquals(0.90f, NeuralEnhanceEngine.applyHighlightSafeDelta(0.90f, 0.90f, 0.30f, 0f), 1e-4f)
    }

    @Test
    fun highlightRolloffProtectsBrightSkiesFromClipping() {
        val liftedShadow = NeuralEnhanceEngine.applyHighlightSafeDelta(0.15f, 0.15f, 0.30f, 1.0f)
        val liftedSky = NeuralEnhanceEngine.applyHighlightSafeDelta(0.88f, 0.88f, 0.30f, 1.0f)
        assertEquals(0.45f, liftedShadow, 1e-4f)
        assertTrue("Bright highlights should roll off gently instead of full +0.30 lift", liftedSky < 1.0f)
        assertTrue("Sky delta should be reduced relative to shadow delta", (liftedSky - 0.88f) < 0.20f)
    }
}
