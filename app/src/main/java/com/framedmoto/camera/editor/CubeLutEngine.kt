package com.framedmoto.camera.editor

import android.content.Context
import android.graphics.Bitmap
import com.framedmoto.camera.data.SceneTag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.floor

/**
 * Lightweight parser, bundled scene preset catalog, GPU 2D-strip packer, and trilinear 3D LUT
 * applier for standard Adobe/DaVinci `.cube` files.
 */
object CubeLutEngine {

    data class BundledLutEntry(
        val assetFile: String,
        val label: String
    )

    data class SceneLutPlan(
        val primary: List<BundledLutEntry>,
        val alternatives: List<BundledLutEntry>
    )

    private val LUT_CLEAN = BundledLutEntry("clean_neutral.cube", "Clean")
    private val LUT_KODAK_WARM = BundledLutEntry("kodak_warm.cube", "Warm Port")
    private val LUT_SILK_SKIN = BundledLutEntry("silk_skin.cube", "Silk Skin")
    private val LUT_SOFT_PASTEL = BundledLutEntry("soft_pastel.cube", "Pastel")
    private val LUT_AMBER_GROUP = BundledLutEntry("amber_group.cube", "Gathering")
    private val LUT_LUSH_NATURE = BundledLutEntry("lush_nature.cube", "Lush")
    private val LUT_CRISP_ALPINE = BundledLutEntry("crisp_alpine.cube", "Alpine")
    private val LUT_GOLDEN_HOUR = BundledLutEntry("golden_hour.cube", "Golden")
    private val LUT_SUNSET_EMBER = BundledLutEntry("sunset_ember.cube", "Ember")
    private val LUT_SAVORY_FOOD = BundledLutEntry("savory_food.cube", "Savory")
    private val LUT_MOODY_CAFE = BundledLutEntry("moody_cafe.cube", "Cafe")
    private val LUT_NIGHT_TEAL = BundledLutEntry("night_teal.cube", "Night Teal")
    private val LUT_CLEAN_NIGHT = BundledLutEntry("clean_night.cube", "Clear Night")
    private val LUT_INDOOR_CLEAN = BundledLutEntry("indoor_clean.cube", "Indoor")
    private val LUT_DOC_CRISP = BundledLutEntry("doc_crisp.cube", "Doc Crisp")
    private val LUT_MACRO_VIVID = BundledLutEntry("macro_vivid.cube", "Macro")
    private val LUT_ACTION_PUNCH = BundledLutEntry("action_punch.cube", "Punch")
    private val LUT_BW_SILVER = BundledLutEntry("bw_silver.cube", "Silver BW")

    private val ALL_LUT_ENTRIES = listOf(
        LUT_CLEAN, LUT_KODAK_WARM, LUT_SILK_SKIN, LUT_SOFT_PASTEL, LUT_AMBER_GROUP,
        LUT_LUSH_NATURE, LUT_CRISP_ALPINE, LUT_GOLDEN_HOUR, LUT_SUNSET_EMBER, LUT_SAVORY_FOOD,
        LUT_MOODY_CAFE, LUT_NIGHT_TEAL, LUT_CLEAN_NIGHT, LUT_INDOOR_CLEAN, LUT_DOC_CRISP,
        LUT_MACRO_VIVID, LUT_ACTION_PUNCH, LUT_BW_SILVER
    )

    /** Returns 2-3 CC0 `.cube` LUTs tailored for the detected scene tags + 3 alternatives. */
    fun sceneLutRecommendations(tags: List<SceneTag>): SceneLutPlan {
        val top = tags.firstOrNull() ?: SceneTag.OTHER
        val primary = when (top) {
            SceneTag.PORTRAIT -> listOf(LUT_KODAK_WARM, LUT_SILK_SKIN, LUT_SOFT_PASTEL)
            SceneTag.GROUP -> listOf(LUT_AMBER_GROUP, LUT_KODAK_WARM, LUT_CLEAN)
            SceneTag.PETS_KIDS -> listOf(LUT_KODAK_WARM, LUT_SOFT_PASTEL, LUT_MACRO_VIVID)
            SceneTag.LANDSCAPE -> listOf(LUT_LUSH_NATURE, LUT_CRISP_ALPINE, LUT_GOLDEN_HOUR)
            SceneTag.FOOD -> listOf(LUT_SAVORY_FOOD, LUT_MOODY_CAFE, LUT_GOLDEN_HOUR)
            SceneTag.NIGHT -> listOf(LUT_NIGHT_TEAL, LUT_CLEAN_NIGHT, LUT_BW_SILVER)
            SceneTag.INDOOR_LOW_LIGHT -> listOf(LUT_INDOOR_CLEAN, LUT_MOODY_CAFE, LUT_CLEAN_NIGHT)
            SceneTag.SUNSET -> listOf(LUT_GOLDEN_HOUR, LUT_SUNSET_EMBER, LUT_MOODY_CAFE)
            SceneTag.BACKLIT -> listOf(LUT_GOLDEN_HOUR, LUT_SOFT_PASTEL, LUT_CLEAN)
            SceneTag.DOCUMENT -> listOf(LUT_DOC_CRISP, LUT_BW_SILVER, LUT_CLEAN)
            SceneTag.CLOSE_UP -> listOf(LUT_MACRO_VIVID, LUT_SILK_SKIN, LUT_GOLDEN_HOUR)
            SceneTag.ACTION -> listOf(LUT_ACTION_PUNCH, LUT_CRISP_ALPINE, LUT_BW_SILVER)
            SceneTag.OTHER -> listOf(LUT_CLEAN, LUT_GOLDEN_HOUR, LUT_BW_SILVER)
        }
        val alternatives = ALL_LUT_ENTRIES.filter { it !in primary }.take(3)
        return SceneLutPlan(primary = primary, alternatives = alternatives)
    }

    private val assetCache = mutableMapOf<String, CubeLut>()

    fun loadFromAssets(context: Context, assetFile: String): Result<CubeLut> = runCatching {
        synchronized(assetCache) {
            assetCache[assetFile]?.let { return@runCatching it }
        }
        val text = context.assets.open("luts/$assetFile").bufferedReader().use { it.readText() }
        val parsed = parse(text, assetFile.removeSuffix(".cube")).getOrThrow()
        synchronized(assetCache) { assetCache[assetFile] = parsed }
        parsed
    }

    /** Packs an N×N×N 3D LUT into a `(N*N) × N` ARGB_8888 2D horizontal strip for GPU AGSL shaders. */
    fun to2dStripBitmap(lut: CubeLut): Bitmap {
        val n = lut.size
        val w = n * n
        val h = n
        val px = IntArray(w * h)
        val data = lut.data
        val strideG = n * 3
        val strideB = n * n * 3
        for (b in 0 until n) {
            val baseX = b * n
            val offB = b * strideB
            for (g in 0 until n) {
                val offG = offB + g * strideG
                val rowOff = g * w + baseX
                for (r in 0 until n) {
                    val idx = offG + r * 3
                    val ri = (data[idx] * 255f).toInt().coerceIn(0, 255)
                    val gi = (data[idx + 1] * 255f).toInt().coerceIn(0, 255)
                    val bi = (data[idx + 2] * 255f).toInt().coerceIn(0, 255)
                    px[rowOff + r] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
                }
            }
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(px, 0, w, 0, 0, w, h)
        }
    }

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
