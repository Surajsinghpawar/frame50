package com.framedmoto.camera.data

import android.content.Context

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("framed_moto_prefs", Context.MODE_PRIVATE)

    fun load(): AppSettings {
        val aspectName = prefs.getString("default_aspect", AspectRatioMode.R4_5.name)
        val aspect = runCatching { AspectRatioMode.valueOf(aspectName ?: "") }
            .getOrDefault(AspectRatioMode.R4_5)
        val rawBurst = prefs.getInt("burst_frame_count", 15)
        val validBurst = if (rawBurst in AppSettings.BURST_OPTIONS) rawBurst else 15
        return AppSettings(
            geminiApiKey = prefs.getString("gemini_api_key", "") ?: "",
            useCloudAiWhenAvailable = prefs.getBoolean("use_cloud_ai", false),
            defaultAspect = aspect,
            captureRawWhenSupported = prefs.getBoolean("capture_raw", false),
            defaultDateStamp = prefs.getBoolean("default_date_stamp", false),
            autoOpenDevelop = prefs.getBoolean("auto_open_develop", true),
            hapticsEnabled = prefs.getBoolean("haptics", true),
            burstFrameCount = validBurst,
            cloudAiEditEnabled = prefs.getBoolean("cloud_ai_edit_enabled", false)
        )
    }

    fun save(settings: AppSettings) {
        prefs.edit()
            .putString("gemini_api_key", settings.geminiApiKey.trim())
            .putBoolean("use_cloud_ai", settings.useCloudAiWhenAvailable)
            .putString("default_aspect", settings.defaultAspect.name)
            .putBoolean("capture_raw", settings.captureRawWhenSupported)
            .putBoolean("default_date_stamp", settings.defaultDateStamp)
            .putBoolean("auto_open_develop", settings.autoOpenDevelop)
            .putBoolean("haptics", settings.hapticsEnabled)
            .putInt("burst_frame_count", settings.burstFrameCount)
            .putBoolean("cloud_ai_edit_enabled", settings.cloudAiEditEnabled)
            .apply()
    }
}
