package com.framedmoto.camera.data

import android.content.Context

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("framed_moto_prefs", Context.MODE_PRIVATE)

    fun load(): AppSettings {
        val aspectName = prefs.getString("default_aspect", AspectRatioMode.R4_5.name)
        val aspect = runCatching { AspectRatioMode.valueOf(aspectName ?: "") }
            .getOrDefault(AspectRatioMode.R4_5)
        val qName = prefs.getString("quality_mode", CaptureQualityMode.QUALITY.name)
        val quality = runCatching { CaptureQualityMode.valueOf(qName ?: "") }
            .getOrDefault(CaptureQualityMode.QUALITY)
        val rawBurst = prefs.getInt("burst_frame_count", 15)
        val validBurst = if (rawBurst in AppSettings.BURST_OPTIONS) rawBurst else 15
        val rawBurstRaw = prefs.getInt("raw_burst_frame_count", 8)
        val validRawBurst = if (rawBurstRaw in AppSettings.RAW_BURST_OPTIONS) rawBurstRaw else 8
        val gradeStyleName = prefs.getString("auto_ai_grade_style", AiGradeStyle.CLEAN_PRO.name)
        val gradeStyle = runCatching { AiGradeStyle.valueOf(gradeStyleName ?: "") }
            .getOrDefault(AiGradeStyle.CLEAN_PRO)
        return AppSettings(
            geminiApiKey = prefs.getString("gemini_api_key", "") ?: "",
            useCloudAiWhenAvailable = prefs.getBoolean("use_cloud_ai", false),
            defaultAspect = aspect,
            captureRawWhenSupported = prefs.getBoolean("capture_raw", false),
            defaultDateStamp = prefs.getBoolean("default_date_stamp", false),
            autoOpenDevelop = prefs.getBoolean("auto_open_develop", false),
            hapticsEnabled = prefs.getBoolean("haptics", true),
            burstFrameCount = validBurst,
            rawBurstFrameCount = validRawBurst,
            cloudAiEditEnabled = prefs.getBoolean("cloud_ai_edit_enabled", false),
            qualityMode = quality,
            exposureBracketHdrEnabled = prefs.getBoolean("adv_bracket_hdr", false),
            rawBurstMergeEnabled = prefs.getBoolean("adv_raw_burst", false),
            multiFrameSuperResZoomEnabled = prefs.getBoolean("adv_mf_sr_zoom", false),
            autoSceneEnhanceEnabled = prefs.getBoolean("adv_scene_enhance", true),
            shakeAndLowLightWarningsEnabled = prefs.getBoolean("adv_warnings", true),
            blinkFixEnabled = prefs.getBoolean("adv_blink_fix", false),
            autoOfflineSceneSuggestEnabled = prefs.getBoolean("auto_offline_suggest", true),
            singleShotMode = prefs.getBoolean("single_shot_mode", false),
            autoOpenBurstPicker = prefs.getBoolean("auto_open_burst_picker", false),
            autoAiGradeOnCapture = prefs.getBoolean("auto_ai_grade_on_capture", false),
            autoAiGradeStyle = gradeStyle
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
            .putInt("raw_burst_frame_count", settings.rawBurstFrameCount)
            .putBoolean("cloud_ai_edit_enabled", settings.cloudAiEditEnabled)
            .putString("quality_mode", settings.qualityMode.name)
            .putBoolean("adv_bracket_hdr", settings.exposureBracketHdrEnabled)
            .putBoolean("adv_raw_burst", settings.rawBurstMergeEnabled)
            .putBoolean("adv_mf_sr_zoom", settings.multiFrameSuperResZoomEnabled)
            .putBoolean("adv_scene_enhance", settings.autoSceneEnhanceEnabled)
            .putBoolean("adv_warnings", settings.shakeAndLowLightWarningsEnabled)
            .putBoolean("adv_blink_fix", settings.blinkFixEnabled)
            .putBoolean("auto_offline_suggest", settings.autoOfflineSceneSuggestEnabled)
            .putBoolean("single_shot_mode", settings.singleShotMode)
            .putBoolean("auto_open_burst_picker", settings.autoOpenBurstPicker)
            .putBoolean("auto_ai_grade_on_capture", settings.autoAiGradeOnCapture)
            .putString("auto_ai_grade_style", settings.autoAiGradeStyle.name)
            .apply()
    }
}
