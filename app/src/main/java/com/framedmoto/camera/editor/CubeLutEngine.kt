package com.framedmoto.camera.editor

import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.floor

/**
 * Lightweight parser and trilinear 3D LUT applier for standard Adobe/DaVinci `.cube` files.
 * Enables importing real film stock LUTs (Kodak 2383, Fuji Eterna, Portra, etc.) offline in Film Lab.
 */
object CubeLutEngine {

    data class CubeLut(
        val title: String,
        val size: Int,
        val data: FloatArray, // size*size*size*3 RGB floats in [0..1]
        val domainMin: FloatArray = floatArrayOf(0f, 0f, 0f),
        val domainMax: FloatArray = floatArrayOf(1f, 1f, 1f)
    )

    fun parse(text: String, fallbackName: String = "Custom LUT"): Result<CubeLut> = runCatching {
        var title = fallbackName
        var size = 0
        val dMin = floatArrayOf(0f, 0f, 0f)
        val dMax = floatArrayOf(1f, 1f, 1f)
        val values = ArrayList<Float>(33 * 33 * 33 * 3)

        text.lineSequence().forEach { rawLine ->
            val line = rawLine.substringBefore('#').trim()
            if (line.isEmpty()) return@forEach
            val parts = line.split(Regex("\\s+"))
            when (parts[0].uppercase()) {
                "TITLE" -> title = line.substringAfter(' ').trim().trim('"').ifBlank { fallbackName }
                "LUT_3D_SIZE" -> size = parts.getOrNull(1)?.toIntOrNull()
                    ?: throw IllegalArgumentException("Invalid LUT_3D_SIZE")
                "DOMAIN_MIN" -> if (parts.size >= 4) {
                    dMin[0] = parts[1].toFloat(); dMin[1] = parts[2].toFloat(); dMin[2] = parts[3].toFloat()
                }
                "DOMAIN_MAX" -> if (parts.size >= 4) {
                    dMax[0] = parts[1].toFloat(); dMax[1] = parts[2].toFloat(); dMax[2] = parts[3].toFloat()
                }
                "LUT_1D_SIZE" -> throw IllegalArgumentException("1D .cube LUTs are not supported yet — use 3D .cube")
                else -> if (parts.size >= 3) {
                    val r = parts[0].toFloatOrNull()
                    val g = parts[1].toFloatOrNull()
                    val b = parts[2].toFloatOrNull()
                    if (r != null && g != null && b != null) {
                        values.add(r)
                        values.add(g)
                        values.add(b)
                    }
                }
            }
        }

        require(size in 2..65) { "Unsupported LUT size: $size (expected 2..65)" }
        val expected = size * size * size * 3
        require(values.size >= expected) { "Incomplete LUT data (${values.size / 3} entries, expected ${expected / 3})" }

        val arr = FloatArray(expected)
        for (i in 0 until expected) arr[i] = values[i]
        CubeLut(title = title, size = size, data = arr, domainMin = dMin, domainMax = dMax)
    }

    suspend fun apply(source: Bitmap, lut: CubeLut, strength: Float = 1f): Bitmap = withContext(Dispatchers.Default) {
        val mix = strength.coerceIn(0f, 1f)
        if (mix <= 0.005f) return@withContext source.copy(Bitmap.Config.ARGB_8888, false)

        val w = source.width
        val h = source.height
        val px = IntArray(w * h)
        source.getPixels(px, 0, w, 0, 0, w, h)

        val n = lut.size
        val nMinus1 = (n - 1).toFloat()
        val data = lut.data
        val invRangeR = 1f / (lut.domainMax[0] - lut.domainMin[0]).coerceAtLeast(1e-5f)
        val invRangeG = 1f / (lut.domainMax[1] - lut.domainMin[1]).coerceAtLeast(1e-5f)
        val invRangeB = 1f / (lut.domainMax[2] - lut.domainMin[2]).coerceAtLeast(1e-5f)
        val strideG = n * 3
        val strideB = n * n * 3

        for (i in px.indices) {
            val c = px[i]
            val r0 = ((c ushr 16) and 0xFF) / 255f
            val g0 = ((c ushr 8) and 0xFF) / 255f
            val b0 = (c and 0xFF) / 255f

            val fr = ((r0 - lut.domainMin[0]) * invRangeR).coerceIn(0f, 1f) * nMinus1
            val fg = ((g0 - lut.domainMin[1]) * invRangeG).coerceIn(0f, 1f) * nMinus1
            val fb = ((b0 - lut.domainMin[2]) * invRangeB).coerceIn(0f, 1f) * nMinus1

            val ri0 = floor(fr).toInt().coerceIn(0, n - 2)
            val gi0 = floor(fg).toInt().coerceIn(0, n - 2)
            val bi0 = floor(fb).toInt().coerceIn(0, n - 2)
            val dr = fr - ri0
            val dg = fg - gi0
            val db = fb - bi0

            val c000 = bi0 * strideB + gi0 * strideG + ri0 * 3
            val c100 = c000 + 3
            val c010 = c000 + strideG
            val c110 = c010 + 3
            val c001 = c000 + strideB
            val c101 = c001 + 3
            val c011 = c001 + strideG
            val c111 = c011 + 3

            val rr = trilerp(data, c000, c100, c010, c110, c001, c101, c011, c111, 0, dr, dg, db)
            val gg = trilerp(data, c000, c100, c010, c110, c001, c101, c011, c111, 1, dr, dg, db)
            val bb = trilerp(data, c000, c100, c010, c110, c001, c101, c011, c111, 2, dr, dg, db)

            val or = ((r0 + (rr - r0) * mix) * 255f).toInt().coerceIn(0, 255)
            val og = ((g0 + (gg - g0) * mix) * 255f).toInt().coerceIn(0, 255)
            val ob = ((b0 + (bb - b0) * mix) * 255f).toInt().coerceIn(0, 255)
            px[i] = (0xFF shl 24) or (or shl 16) or (og shl 8) or ob
        }

        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(px, 0, w, 0, 0, w, h)
        }
    }

    private fun trilerp(
        d: FloatArray,
        c000: Int, c100: Int, c010: Int, c110: Int,
        c001: Int, c101: Int, c011: Int, c111: Int,
        ch: Int,
        dr: Float, dg: Float, db: Float
    ): Float {
        val c00 = d[c000 + ch] + (d[c100 + ch] - d[c000 + ch]) * dr
        val c10 = d[c010 + ch] + (d[c110 + ch] - d[c010 + ch]) * dr
        val c01 = d[c001 + ch] + (d[c101 + ch] - d[c001 + ch]) * dr
        val c11 = d[c011 + ch] + (d[c111 + ch] - d[c011 + ch]) * dr
        val c0 = c00 + (c10 - c00) * dg
        val c1 = c01 + (c11 - c01) * dg
        return c0 + (c1 - c0) * db
    }
}
