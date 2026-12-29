package com.framedmoto.camera

import com.framedmoto.camera.editor.CubeLutEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CubeLutTest {

    @Test
    fun parsesValid2x2x2IdentityCubeLut() {
        val cube = """
            # Identity 2x2x2 LUT
            TITLE "Test Kodak 2383"
            LUT_3D_SIZE 2
            DOMAIN_MIN 0.0 0.0 0.0
            DOMAIN_MAX 1.0 1.0 1.0

            0.0 0.0 0.0
            1.0 0.0 0.0
            0.0 1.0 0.0
            1.0 1.0 0.0
            0.0 0.0 1.0
            1.0 0.0 1.0
            0.0 1.0 1.0
            1.0 1.0 1.0
        """.trimIndent()

        val result = CubeLutEngine.parse(cube)
        assertTrue(result.isSuccess)
        val lut = result.getOrThrow()
        assertEquals("Test Kodak 2383", lut.title)
        assertEquals(2, lut.size)
        assertEquals(24, lut.data.size)
    }

    @Test
    fun rejects1dCubeLut() {
        val result = CubeLutEngine.parse("LUT_1D_SIZE 256\n0 0 0\n1 1 1")
        assertTrue(result.isFailure)
    }

    @Test
    fun rejectsIncompleteCubeLut() {
        val result = CubeLutEngine.parse("LUT_3D_SIZE 2\n0 0 0\n1 0 0")
        assertTrue(result.isFailure)
    }
}
