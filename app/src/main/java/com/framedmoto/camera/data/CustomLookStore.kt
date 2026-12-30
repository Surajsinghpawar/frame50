package com.framedmoto.camera.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Local persistent storage for user-saved custom film look recipes ("My Looks").
 * Supports saving any tweaked Light + HSL + Grading + Curves + Calibration + Effects recipe
 * as a reusable preset right inside Film Lab's `LOOKS` strip, plus JSON export/import.
 */
class CustomLookStore(context: Context) {
    private val file: File = File(context.applicationContext.filesDir, "custom_looks.json")

    fun loadAll(): List<FilmLook> {
        val f = file
        if (!f.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).mapNotNull { i ->
                lookFromJson(arr.getJSONObject(i))
            }
        }.getOrDefault(emptyList())
    }

    fun saveCustomLook(name: String, recipe: EditRecipe, accentHex: Long = 0xFFE89D3C): List<FilmLook> {
        val cleanName = name.trim().take(18).ifEmpty { "My Look" }
        val id = "custom_${UUID.randomUUID().toString().take(8)}"
        val cleanRecipe = recipe.copy(
            lookId = id,
            lookStrength = 1f,
            frameStyle = FrameStyle.PLAIN,
            showDateStamp = false,
            aspectCrop = null
        )
        val look = FilmLook(
            id = id,
            name = cleanName.uppercase(),
            subtitle = "Custom Look",
            accentHex = accentHex,
            recipe = cleanRecipe
        )
        val next = listOf(look) + loadAll()
        writeAll(next)
        return next
    }

    fun deleteCustomLook(id: String): List<FilmLook> {
        val next = loadAll().filterNot { it.id == id }
        writeAll(next)
        return next
    }

    fun exportLookJson(look: FilmLook): String = lookToJson(look).toString(2)

    fun importLookJson(jsonText: String): FilmLook? = runCatching {
        val parsed = lookFromJson(JSONObject(jsonText)) ?: return null
        val fresh = parsed.copy(
            id = "custom_${UUID.randomUUID().toString().take(8)}",
            subtitle = "Imported Look"
        )
        val updated = listOf(fresh.copy(recipe = fresh.recipe.copy(lookId = fresh.id))) + loadAll()
        writeAll(updated)
        updated.first()
    }.getOrNull()

    private fun writeAll(looks: List<FilmLook>) {
        val arr = JSONArray()
        looks.forEach { arr.put(lookToJson(it)) }
        file.writeText(arr.toString(2))
    }

    private fun lookToJson(look: FilmLook): JSONObject {
        val r = look.recipe
        val recipeObj = JSONObject().apply {
            put("lookId", look.id)
            put("exposure", r.exposure)
            put("contrast", r.contrast)
            put("highlights", r.highlights)
            put("shadows", r.shadows)
            put("whites", r.whites)
            put("blacks", r.blacks)
            put("fade", r.fade)
            put("temperature", r.temperature)
            put("tint", r.tint)
            put("saturation", r.saturation)
            put("vibrance", r.vibrance)
            put("shadowTint", r.shadowTint)
            put("highlightTint", r.highlightTint)
            put("isMonochrome", r.isMonochrome)
            put("grain", r.grain)
            put("halation", r.halation)
            put("glow", r.glow)
            put("lightLeak", r.lightLeak)
            put("scratches", r.scratches)
            put("vignette", r.vignette)
            put("dust", r.dust)
            put("motionBlur", r.motionBlur)
            put("motionAngleDeg", r.motionAngleDeg)
            if (!r.hsl.isNeutral) {
                val hObj = JSONObject()
                HslChannel.entries.forEach { ch ->
                    val a = r.hsl[ch]
                    if (!a.isNeutral) hObj.put(ch.name, JSONArray().apply { put(a.hue); put(a.sat); put(a.lum) })
                }
                put("hsl", hObj)
            }
            if (!r.shadowsGrade.isNeutral) put("shadowsGrade", JSONArray().apply { put(r.shadowsGrade.hueDeg); put(r.shadowsGrade.sat); put(r.shadowsGrade.lum) })
            if (!r.midtonesGrade.isNeutral) put("midtonesGrade", JSONArray().apply { put(r.midtonesGrade.hueDeg); put(r.midtonesGrade.sat); put(r.midtonesGrade.lum) })
            if (!r.highlightsGrade.isNeutral) put("highlightsGrade", JSONArray().apply { put(r.highlightsGrade.hueDeg); put(r.highlightsGrade.sat); put(r.highlightsGrade.lum) })
            if (r.gradingBalance != 0f) put("gradingBalance", r.gradingBalance)
            if (!r.curves.isNeutral) {
                val cObj = JSONObject()
                CurveChannel.entries.forEach { ch ->
                    val pts = r.curves[ch]
                    if (!ToneCurves.isIdentityCurve(pts)) {
                        val arr = JSONArray()
                        pts.forEach { p -> arr.put(JSONArray().apply { put(p.x); put(p.y) }) }
                        cObj.put(ch.name, arr)
                    }
                }
                put("curves", cObj)
            }
            if (!r.calibration.isNeutral) {
                val c = r.calibration
                put("calibration", JSONObject().apply {
                    put("shadowsTint", c.shadowsTint)
                    put("redHue", c.redHue); put("redSat", c.redSat)
                    put("greenHue", c.greenHue); put("greenSat", c.greenSat)
                    put("blueHue", c.blueHue); put("blueSat", c.blueSat)
                })
            }
        }
        return JSONObject().apply {
            put("id", look.id)
            put("name", look.name)
            put("subtitle", look.subtitle)
            put("accentHex", look.accentHex)
            put("recipe", recipeObj)
        }
    }

    private fun lookFromJson(o: JSONObject): FilmLook? {
        val id = o.optString("id", "").takeIf { it.isNotBlank() } ?: return null
        val name = o.optString("name", "CUSTOM").takeIf { it.isNotBlank() } ?: "CUSTOM"
        val j = o.optJSONObject("recipe") ?: return null
        var hsl = HslMixer()
        j.optJSONObject("hsl")?.let { hslObj ->
            HslChannel.entries.forEach { ch ->
                hslObj.optJSONArray(ch.name)?.let { a ->
                    if (a.length() >= 3) {
                        hsl = hsl.withChannel(
                            ch,
                            HslAdjustment(a.optDouble(0).toFloat(), a.optDouble(1).toFloat(), a.optDouble(2).toFloat())
                        )
                    }
                }
            }
        }
        fun wheel(key: String): ColorWheelGrade {
            val a = j.optJSONArray(key) ?: return ColorWheelGrade()
            return if (a.length() >= 3) ColorWheelGrade(a.optDouble(0).toFloat(), a.optDouble(1).toFloat(), a.optDouble(2).toFloat())
            else ColorWheelGrade()
        }
        var curves = ToneCurves()
        j.optJSONObject("curves")?.let { curvesObj ->
            CurveChannel.entries.forEach { ch ->
                curvesObj.optJSONArray(ch.name)?.let { arr ->
                    val pts = (0 until arr.length()).mapNotNull { idx ->
                        val p = arr.optJSONArray(idx) ?: return@mapNotNull null
                        if (p.length() < 2) null
                        else CurvePoint(p.optDouble(0).toFloat().coerceIn(0f, 1f), p.optDouble(1).toFloat().coerceIn(0f, 1f))
                    }.sortedBy { it.x }
                    if (pts.size >= 2) curves = curves.withChannel(ch, pts)
                }
            }
        }
        val cal = j.optJSONObject("calibration")?.let { c ->
            CameraCalibration(
                shadowsTint = c.optDouble("shadowsTint", 0.0).toFloat(),
                redHue = c.optDouble("redHue", 0.0).toFloat(),
                redSat = c.optDouble("redSat", 0.0).toFloat(),
                greenHue = c.optDouble("greenHue", 0.0).toFloat(),
                greenSat = c.optDouble("greenSat", 0.0).toFloat(),
                blueHue = c.optDouble("blueHue", 0.0).toFloat(),
                blueSat = c.optDouble("blueSat", 0.0).toFloat()
            )
        } ?: CameraCalibration()
        return FilmLook(
            id = id,
            name = name,
            subtitle = o.optString("subtitle", "Custom Look"),
            accentHex = o.optLong("accentHex", 0xFFE89D3C),
            recipe = EditRecipe(
                lookId = id,
                exposure = j.optDouble("exposure", 0.0).toFloat(),
                contrast = j.optDouble("contrast", 0.0).toFloat(),
                highlights = j.optDouble("highlights", 0.0).toFloat(),
                shadows = j.optDouble("shadows", 0.0).toFloat(),
                whites = j.optDouble("whites", 0.0).toFloat(),
                blacks = j.optDouble("blacks", 0.0).toFloat(),
                fade = j.optDouble("fade", 0.0).toFloat(),
                temperature = j.optDouble("temperature", 0.0).toFloat(),
                tint = j.optDouble("tint", 0.0).toFloat(),
                saturation = j.optDouble("saturation", 0.0).toFloat(),
                vibrance = j.optDouble("vibrance", 0.0).toFloat(),
                shadowTint = j.optDouble("shadowTint", 0.0).toFloat(),
                highlightTint = j.optDouble("highlightTint", 0.0).toFloat(),
                isMonochrome = j.optBoolean("isMonochrome", false),
                hsl = hsl,
                shadowsGrade = wheel("shadowsGrade"),
                midtonesGrade = wheel("midtonesGrade"),
                highlightsGrade = wheel("highlightsGrade"),
                gradingBalance = j.optDouble("gradingBalance", 0.0).toFloat(),
                curves = curves,
                calibration = cal,
                grain = j.optDouble("grain", 0.0).toFloat(),
                halation = j.optDouble("halation", 0.0).toFloat(),
                glow = j.optDouble("glow", 0.0).toFloat(),
                lightLeak = j.optDouble("lightLeak", 0.0).toFloat(),
                scratches = j.optDouble("scratches", 0.0).toFloat(),
                vignette = j.optDouble("vignette", 0.0).toFloat(),
                dust = j.optDouble("dust", 0.0).toFloat(),
                motionBlur = j.optDouble("motionBlur", 0.0).toFloat(),
                motionAngleDeg = j.optDouble("motionAngleDeg", 0.0).toFloat()
            )
        )
    }
}
