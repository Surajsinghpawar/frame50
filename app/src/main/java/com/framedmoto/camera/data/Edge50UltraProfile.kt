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

    fun isEdge50UltraDevice(): Boolean {
        val model = (Build.MODEL ?: "").lowercase()
        val device = (Build.DEVICE ?: "").lowercase()
        val product = (Build.PRODUCT ?: "").lowercase()
        return model.contains("edge 50 ultra") ||
            model.contains("xt2401") ||
            device.contains("eqe") ||
            product.contains("eqe")
    }

    fun deviceBannerLabel(): String {
        return if (isEdge50UltraDevice()) {
            "Edge 50 Ultra Tuned"
        } else {
            "Edge 50 Ultra Profile (${Build.MODEL ?: "Android"})"
        }
    }

    /** Standard manual shutter stops clamped at runtime to device exposure range. */
    val SHUTTER_STOPS_NS: List<Pair<String, Long>> = listOf(
        "Auto" to -1L,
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
        "6400" to 6400
    )
}
