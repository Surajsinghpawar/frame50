package com.framedmoto.camera.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.framedmoto.camera.data.AiGradeStyle
import com.framedmoto.camera.data.AppSettings
import com.framedmoto.camera.data.AspectRatioMode
import com.framedmoto.camera.ui.theme.FrameColors

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onSave: (AppSettings) -> Unit,
    onOpenInspector: () -> Unit,
    onBack: () -> Unit
) {
    var apiKey by remember(settings) { mutableStateOf(settings.geminiApiKey) }
    var showApiKey by remember { mutableStateOf(false) }
    var useCloud by remember(settings) { mutableStateOf(settings.useCloudAiWhenAvailable) }
    var captureRaw by remember(settings) { mutableStateOf(settings.captureRawWhenSupported) }
    var defaultStamp by remember(settings) { mutableStateOf(settings.defaultDateStamp) }
    var autoDevelop by remember(settings) { mutableStateOf(settings.autoOpenDevelop) }
    var defaultAspect by remember(settings) { mutableStateOf(settings.defaultAspect) }
    var burstCount by remember(settings) { mutableStateOf(settings.burstFrameCount) }
    var cloudAiEditEnabled by remember(settings) { mutableStateOf(settings.cloudAiEditEnabled) }
    var qualityMode by remember(settings) { mutableStateOf(settings.qualityMode) }
    var bracketHdr by remember(settings) { mutableStateOf(settings.exposureBracketHdrEnabled) }
    var rawBurst by remember(settings) { mutableStateOf(settings.rawBurstMergeEnabled) }
    var mfSrZoom by remember(settings) { mutableStateOf(settings.multiFrameSuperResZoomEnabled) }
    var autoSceneEnhance by remember(settings) { mutableStateOf(settings.autoSceneEnhanceEnabled) }
    var shakeWarnings by remember(settings) { mutableStateOf(settings.shakeAndLowLightWarningsEnabled) }
    var autoOfflineSuggest by remember(settings) { mutableStateOf(settings.autoOfflineSceneSuggestEnabled) }
    var singleShotMode by remember(settings) { mutableStateOf(settings.singleShotMode) }
    var autoOpenBurstPicker by remember(settings) { mutableStateOf(settings.autoOpenBurstPicker) }
    var autoAiGrade by remember(settings) { mutableStateOf(settings.autoAiGradeOnCapture) }
    var autoAiGradeStyle by remember(settings) { mutableStateOf(settings.autoAiGradeStyle) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FrameColors.Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(FrameColors.Surface)
                .border(1.dp, FrameColors.Border, RoundedCornerShape(12.dp))
                .padding(horizontal = 6.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = FrameColors.Cream, modifier = Modifier.size(19.dp))
            }
            Column(modifier = Modifier.weight(1f).padding(start = 2.dp)) {
                Text(
                    "SETTINGS",
                    color = FrameColors.Cream,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp
                )
                Text(
                    "Edge 50 Ultra profile",
                    color = FrameColors.Muted,
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(FrameColors.SurfaceHigh)
                    .border(1.dp, FrameColors.Border, CircleShape)
                    .clickable(onClick = onOpenInspector)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Rounded.Memory, contentDescription = "Inspector", tint = FrameColors.Amber, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("HAL", color = FrameColors.Cream, fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.width(4.dp))
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Hybrid AI Composition Engine
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(FrameColors.Surface, RoundedCornerShape(14.dp))
                    .border(1.dp, FrameColors.Border, RoundedCornerShape(14.dp))
                    .padding(14.dp)
            ) {
                Text(
                    "AI COMPOSITION SCANNER",
                    color = FrameColors.Amber,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Offline On-Device CV runs free with zero latency. Optionally add your own Gemini API key for semantic AI scene coaching.",
                    color = FrameColors.Muted,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
                Spacer(Modifier.height(10.dp))
                ToggleRow(
                    title = "Enable Gemini Vision Cloud Scan",
                    subtitle = "Falls back to on-device CV when offline",
                    checked = useCloud,
                    onCheckedChange = { useCloud = it }
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("Gemini API Key (optional)", fontSize = 12.sp) },
                    singleLine = true,
                    visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showApiKey = !showApiKey }) {
                            Icon(
                                if (showApiKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (showApiKey) "Hide API key" else "Show API key",
                                tint = FrameColors.Muted
                            )
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = FrameColors.Amber,
                        unfocusedBorderColor = FrameColors.Border,
                        focusedTextColor = FrameColors.Cream,
                        unfocusedTextColor = FrameColors.Cream,
                        focusedLabelColor = FrameColors.Amber,
                        unfocusedLabelColor = FrameColors.Muted
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Capture Preferences
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(FrameColors.Surface, RoundedCornerShape(14.dp))
                    .border(1.dp, FrameColors.Border, RoundedCornerShape(14.dp))
                    .padding(14.dp)
            ) {
                Text(
                    "CAMERA & WORKFLOW",
                    color = FrameColors.Amber,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                Spacer(Modifier.height(8.dp))
                Text("Default Aspect Ratio", color = FrameColors.Cream, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AspectRatioMode.entries.forEach { mode ->
                        val active = mode == defaultAspect
                        Text(
                            mode.label,
                            color = if (active) FrameColors.Bg else FrameColors.Cream,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .background(
                                    if (active) FrameColors.Amber else FrameColors.SurfaceHigh,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable { defaultAspect = mode }
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("Burst Capture Frames (keeps top 5 full-size)", color = FrameColors.Cream, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppSettings.BURST_OPTIONS.forEach { count ->
                        val active = count == burstCount
                        Text(
                            "$count",
                            color = if (active) FrameColors.Bg else FrameColors.Cream,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .background(
                                    if (active) FrameColors.Amber else FrameColors.SurfaceHigh,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable { burstCount = count }
                                .padding(horizontal = 13.dp, vertical = 7.dp)
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                ToggleRow(
                    title = "Single-Shot Mode (instant)",
                    subtitle = "Shoot 1 fast frame per tap (also toggleable from the camera screen)",
                    checked = singleShotMode,
                    onCheckedChange = { singleShotMode = it }
                )
                ToggleRow(
                    title = "Auto-open Burst Picker after burst",
                    subtitle = "Off = keep shooting nonstop & tap PICK 5 pill when ready",
                    checked = autoOpenBurstPicker,
                    onCheckedChange = { autoOpenBurstPicker = it }
                )
                ToggleRow(
                    title = "Capture RAW (DNG) + JPEG",
                    subtitle = "Single-shot DNG sidecar when Camera2 exposes RAW_SENSOR",
                    checked = captureRaw,
                    onCheckedChange = { captureRaw = it }
                )
                ToggleRow(
                    title = "Auto-open Film Lab after shutter",
                    subtitle = "Off = stay in camera to shoot multiple photos rapidly",
                    checked = autoDevelop,
                    onCheckedChange = { autoDevelop = it }
                )
                ToggleRow(
                    title = "Default Retro Date Stamp",
                    subtitle = "Imprint amber film date ('26 12 28) on shots",
                    checked = defaultStamp,
                    onCheckedChange = { defaultStamp = it }
                )
            }

            // Quality Mode & Advanced Computational Quality Switches
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(FrameColors.Surface, RoundedCornerShape(14.dp))
                    .border(1.dp, FrameColors.Border, RoundedCornerShape(14.dp))
                    .padding(14.dp)
            ) {
                Text(
                    "QUALITY & ADVANCED FEATURES",
                    color = FrameColors.Amber,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                Spacer(Modifier.height(6.dp))
                Text("Capture Priority", color = FrameColors.Cream, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.framedmoto.camera.data.CaptureQualityMode.entries.forEach { qm ->
                        val active = qm == qualityMode
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .background(
                                    if (active) FrameColors.Amber else FrameColors.SurfaceHigh,
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable { qualityMode = qm }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                qm.label,
                                color = if (active) FrameColors.Bg else FrameColors.Cream,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                qm.subtitle,
                                color = if (active) FrameColors.Bg.copy(alpha = 0.8f) else FrameColors.Muted,
                                fontSize = 10.sp
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                ToggleRow(
                    title = "Live Offline Auto-Scene Suggest",
                    subtitle = "Auto-suggest lens & framing when camera opens (no internet)",
                    checked = autoOfflineSuggest,
                    onCheckedChange = { autoOfflineSuggest = it }
                )
                ToggleRow(
                    title = "1. Exposure Bracketing HDR Merge",
                    subtitle = "Shoots -2 / 0 / +2 EV locked frames & fuses dynamic range",
                    checked = bracketHdr,
                    onCheckedChange = { bracketHdr = it }
                )
                ToggleRow(
                    title = "2. RAW Capture & Fallback",
                    subtitle = "Saves DNG+JPEG on LEVEL_3 lenses, normal fallback otherwise",
                    checked = rawBurst,
                    onCheckedChange = { rawBurst = it }
                )
                ToggleRow(
                    title = "3. Multi-Frame Super-Res Zoom",
                    subtitle = "Aligns & merges 4 locked frames at ≥ 2.5× zoom",
                    checked = mfSrZoom,
                    onCheckedChange = { mfSrZoom = it }
                )
                ToggleRow(
                    title = "4. Auto Scene Enhance (ML Kit)",
                    subtitle = "Multi-tag scene detection & adaptive scaling in Film Lab",
                    checked = autoSceneEnhance,
                    onCheckedChange = { autoSceneEnhance = it }
                )
                ToggleRow(
                    title = "5. Shake & Low-Light Warnings",
                    subtitle = "Live HUD warnings for slow shutter & high ISO",
                    checked = shakeWarnings,
                    onCheckedChange = { shakeWarnings = it }
                )
                ToggleRow(
                    title = "6. Auto AI Pro Grade on Capture (Offline)",
                    subtitle = "Saves non-destructive pro color grade recipe · original stays untouched",
                    checked = autoAiGrade,
                    onCheckedChange = { autoAiGrade = it }
                )
                if (autoAiGrade) {
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AiGradeStyle.entries.forEach { st ->
                            val active = st == autoAiGradeStyle
                            Text(
                                st.shortLabel,
                                color = if (active) FrameColors.Bg else FrameColors.Cream,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (active) FrameColors.Mint else FrameColors.SurfaceHigh)
                                    .clickable { autoAiGradeStyle = st }
                                    .padding(horizontal = 13.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            // Optional Cloud AI Photo Editing (Firebase AI Logic + App Check)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(FrameColors.Surface, RoundedCornerShape(14.dp))
                    .border(1.dp, FrameColors.Border, RoundedCornerShape(14.dp))
                    .padding(14.dp)
            ) {
                Text(
                    "CLOUD AI EDIT (OPTIONAL)",
                    color = FrameColors.Amber,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Uses Gemini Nano Banana 3 through Firebase AI Logic + App Check (no API key stored in the app). Always asks consent before uploading a single photo.",
                    color = FrameColors.Muted,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
                Spacer(Modifier.height(8.dp))
                ToggleRow(
                    title = "Enable Cloud AI Edit in Studio",
                    subtitle = "Off by default · On-device Studio stays offline",
                    checked = cloudAiEditEnabled,
                    onCheckedChange = { cloudAiEditEnabled = it }
                )
            }

            // Hardware Inspector shortcut
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(FrameColors.Surface, RoundedCornerShape(14.dp))
                    .border(1.dp, FrameColors.Border, RoundedCornerShape(14.dp))
                    .clickable(onClick = onOpenInspector)
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Memory, contentDescription = null, tint = FrameColors.Amber)
                Column(modifier = Modifier.padding(start = 12.dp)) {
                    Text(
                        "Camera2 Hardware Inspector",
                        color = FrameColors.Cream,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Check exposed OV50H / 64MP 3× / 12mm UW / RAW limits",
                        color = FrameColors.Muted,
                        fontSize = 11.sp
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
        }

        // Sticky Save Settings Pill (Stitch design system)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Button(
                onClick = {
                    onSave(
                        settings.copy(
                            geminiApiKey = apiKey,
                            useCloudAiWhenAvailable = useCloud,
                            captureRawWhenSupported = captureRaw,
                            defaultDateStamp = defaultStamp,
                            autoOpenDevelop = autoDevelop,
                            defaultAspect = defaultAspect,
                            burstFrameCount = burstCount,
                            cloudAiEditEnabled = cloudAiEditEnabled,
                            qualityMode = qualityMode,
                            exposureBracketHdrEnabled = bracketHdr,
                            rawBurstMergeEnabled = rawBurst,
                            multiFrameSuperResZoomEnabled = mfSrZoom,
                            autoSceneEnhanceEnabled = autoSceneEnhance,
                            shakeAndLowLightWarningsEnabled = shakeWarnings,
                            autoOfflineSceneSuggestEnabled = autoOfflineSuggest,
                            singleShotMode = singleShotMode,
                            autoOpenBurstPicker = autoOpenBurstPicker,
                            autoAiGradeOnCapture = autoAiGrade,
                            autoAiGradeStyle = autoAiGradeStyle
                        )
                    )
                    onBack()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = FrameColors.Amber,
                    contentColor = FrameColors.Bg
                ),
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
            ) {
                Text("SAVE SETTINGS", fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, letterSpacing = 0.8.sp)
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = FrameColors.Cream, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = FrameColors.Muted, fontSize = 11.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = FrameColors.Bg,
                checkedTrackColor = FrameColors.Amber,
                uncheckedThumbColor = FrameColors.Muted,
                uncheckedTrackColor = FrameColors.SurfaceHigh
            )
        )
    }
}
