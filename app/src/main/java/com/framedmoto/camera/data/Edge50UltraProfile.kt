package com.framedmoto.camera.data

import android.os.Build
import kotlin.math.abs

/**
 * Hardware optical profile for the Motorola Edge 50 Ultra (Snapdragon 8s Gen 3 / Adreno 735).
 * Runtime Camera2 probing maps actual CameraManager IDs to these optical profiles and
 * records exact HAL limits (e.g., whether unbinned 50MP/64MP or RAW_SENSOR is exposed).
 */
object Edge50UltraProfile {

    const val DEVICE_MODEL_HINT = "motorola edge 50 ultra"
    const val SOC_LABEL = "Snapdragon 8s Gen 3 · Adreno 735"
    const val DISPLAY_LABEL = "6.7\" 1220×2712 144Hz pOLED (Pantone Validated)"

    /** Typical 35mm crop-factor heuristic to classify Camera2 physical focal lengths. */
    fun classifyRearLensByFocal(physicalFocalMm: Float, horizontalFovDeg: Float?): LensKind {
        if (horizontalFovDeg != null) {
            return when {
                horizontalFovDeg >= 88f -> LensKind.ULTRAWIDE
                horizontalFovDeg <= 42f -> LensKind.TELEPHOTO
                else -> LensKind.WIDE
            }
        }
        return when {
            physicalFocalMm in 1.2f..3.6f -> LensKind.ULTRAWIDE
            physicalFocalMm >= 8.5f -> LensKind.TELEPHOTO
            else -> LensKind.WIDE
        }
    }

    /** Compute horizontal field-of-view in degrees from sensor width and focal length. */
    fun horizontalFovDegrees(sensorWidthMm: Float, focalMm: Float): Float {
        if (sensorWidthMm <= 0f || focalMm <= 0f) return 68f
        val rad = 2.0 * kotlin.math.atan((sensorWidthMm / (2.0 * focalMm)))
        return Math.toDegrees(rad).toFloat()
    }

    /** Friendly shutter label matching photography conventions (e.g. 1/250s, 0.5s, 2.0s). */
    fun formatShutter(exposureTimeNs: Long): String {
        if (exposureTimeNs <= 0L) return "Auto"
        val sec = exposureTimeNs / 1_000_000_000.0
        return if (sec >= 0.4) {
            if (sec >= 1.0 && abs(sec - sec.toInt()) < 0.05) {
                "${sec.toInt()}s"
            } else {
                String.format("%.1fs", sec)
            }
        } else {
            val denom = (1.0 / sec).toInt().coerceAtLeast(1)
            "1/${denom}s"
        }
    }

    const val OPTICAL_MAX_REAR_ZOOM = 3.0f

    /** True when zoom extends past true optical focal length and digital crop may lose detail. */
    fun isBeyondOpticalZoom(zoomRatio: Float, isFront: Boolean): Boolean =
        if (isFront) zoomRatio > 1.15f else zoomRatio > OPTICAL_MAX_REAR_ZOOM + 0.15f

    fun isEdge50UltraDevice(): Boolean {
        val model = (Build.MODEL ?: "").lowercase()
        val device = (Build.DEVICE ?: "").lowercase()
        val product = (Build.PRODUCT ?: "").lowercase()
        return model.contains("edge 50 ultra") ||
            model.contains("xt2401") ||
            device.contains("ctwo") ||
            product.contains("ctwo") ||
            device.contains("eqe") ||
            product.contains("eqe")
    }

    fun deviceBannerLabel(): String {
        return if (isEdge50UltraDevice()) {
            "Edge 50 Ultra (ctwo) · API ${Build.VERSION.SDK_INT}"
        } else {
            "Edge 50 Ultra Profile (${Build.MODEL ?: "Android"})"
        }
    }

    /** Full candidate shutter stops; filtered dynamically to active lens HAL exposureTimeRange. */
    val SHUTTER_STOPS_NS: List<Pair<String, Long>> = listOf(
        "Auto" to -1L,
        "1/60000" to 1_000_000_000L / 60000L,
        "1/24000" to 1_000_000_000L / 24000L,
        "1/15000" to 1_000_000_000L / 15000L,
        "1/8000" to 1_000_000_000L / 8000L,
        "1/4000" to 1_000_000_000L / 4000L,
        "1/2000" to 1_000_000_000L / 2000L,
        "1/1000" to 1_000_000_000L / 1000L,
        "1/500" to 1_000_000_000L / 500L,
        "1/250" to 1_000_000_000L / 250L,
        "1/125" to 1_000_000_000L / 125L,
        "1/60" to 1_000_000_000L / 60L,
        "1/30" to 1_000_000_000L / 30L,
        "1/15" to 1_000_000_000L / 15L,
        "1/8" to 1_000_000_000L / 8L,
        "1/4" to 1_000_000_000L / 4L,
        "1/3" to 1_000_000_000L / 3L,
        "1/2" to 1_000_000_000L / 2L,
        "1s" to 1_000_000_000L
    )

    val ISO_STOPS: List<Pair<String, Int>> = listOf(
        "Auto" to -1,
        "50" to 50,
        "100" to 100,
        "200" to 200,
        "400" to 400,
        "800" to 800,
        "1600" to 1600,
        "3200" to 3200,
        "6400" to 6400,
        "12800" to 12800,
        "25500" to 25500
    )

    fun isoStopsFor(lens: ResolvedLens?): List<Pair<String, Int>> {
        if (lens == null) return ISO_STOPS.filter { it.second == -1 || it.second in 100..6400 }
        val filtered = ISO_STOPS.filter { (_, iso) ->
            iso == -1 || iso in lens.isoMin..lens.isoMax
        }.toMutableList()
        // Include exact hardware ceiling (e.g. ISO 1594 on ctwo ID 5 periscope)
        if (lens.isoMax > 0 && filtered.none { it.second == lens.isoMax }) {
            filtered.add(lens.isoMax.toString() to lens.isoMax)
        }
        return filtered
    }

    fun shutterStopsFor(lens: ResolvedLens?): List<Pair<String, Long>> {
        if (lens == null) return SHUTTER_STOPS_NS.filter { it.second == -1L || it.second in (1_000_000_000L / 8000L)..(1_000_000_000L / 4L) }
        return SHUTTER_STOPS_NS.filter { (_, ns) ->
            ns == -1L || ns in lens.exposureMinNs..lens.exposureMaxNs
        }
    }

    /** Formats normalized manual focus slider (0=infinity, 1=minFocusDistance) into cm/m. */
    fun formatFocusDistance(normalized: Float?, minFocusDiopters: Float): String {
        if (normalized == null) return "AF"
        if (minFocusDiopters <= 0f || normalized <= 0.02f) return "∞"
        val diopters = normalized * minFocusDiopters
        val cm = 100f / diopters
        return when {
            cm < 10f -> String.format("%.1fcm", cm)
            cm < 100f -> "${cm.toInt()}cm"
            else -> String.format("%.1fm", cm / 100f)
        }
    }

    /** Approximate 35mm-equivalent focal length for a given logical zoom ratio. */
    fun equivalentFocalMm(zoomRatio: Float, isFront: Boolean): Int {
        if (isFront) return (21f * zoomRatio).toInt().coerceAtLeast(21)
        return when {
            zoomRatio <= 0.52f -> 12
            zoomRatio in 2.85f..3.15f -> 72
            else -> (23f * zoomRatio).toInt().coerceIn(12, 460)
        }
    }
}
