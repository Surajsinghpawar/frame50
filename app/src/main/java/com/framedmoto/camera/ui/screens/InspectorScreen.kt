package com.framedmoto.camera.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.framedmoto.camera.data.CameraCapabilityInfo
import com.framedmoto.camera.data.Edge50UltraProfile
import com.framedmoto.camera.ui.theme.FrameColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InspectorScreen(
    capabilities: List<CameraCapabilityInfo>,
    onRefresh: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current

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
                    "HARDWARE INSPECTOR",
                    color = FrameColors.Cream,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp
                )
                Text(
                    "Camera2 HAL · ${Build.DEVICE}",
                    color = FrameColors.Muted,
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(FrameColors.SurfaceHigh)
                    .border(1.dp, FrameColors.Border, CircleShape)
                    .clickable(onClick = onRefresh),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = FrameColors.Cream, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(FrameColors.SurfaceHigh)
                    .border(1.dp, FrameColors.Border, CircleShape)
                    .clickable {
                        val reportText = buildString {
                            appendLine("Frame50 Camera2 Report")
                            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
                            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                            appendLine("Cameras exposed: ${capabilities.size}")
                            capabilities.forEach { c ->
                                appendLine("\n[ID ${c.cameraId}] ${c.facing} · ${c.mappedLensLabel}")
                                appendLine("  Level: ${c.hardwareLevel} | Logical: ${c.isLogicalMultiCam} | Phys: ${c.physicalIds}")
                                appendLine("  Focal: ${c.focalLengthsMm} | Aperture: ${c.apertures} | Zoom: ${c.zoomRange}")
                                appendLine("  RAW/DNG: ${c.hasRawDng} (${c.maxRawSize}) | Max JPEG: ${c.maxJpegSize}")
                                appendLine("  Manual: ${c.hasManualSensor} | OIS: ${c.hasOis} | ISO: ${c.isoRange} | Shutter: ${c.shutterRange}")
                                if (!c.isPhysicalSubCam) {
                                    appendLine("  Extensions: ${if (c.extensions.isEmpty()) "None" else c.extensions.joinToString(", ")}")
                                    appendLine("  Ultra HDR (JPEG_R): ${c.ultraHdrJpegR} | ZSL: ${c.supportsZsl} | ISP HQ: ${c.highQualityIsp}")
                                }
                                if (c.notes.isNotBlank()) appendLine("  Notes: ${c.notes}")
                            }
                        }
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Frame50 Camera2 Report", reportText))
                        Toast.makeText(context, "Report copied to clipboard", Toast.LENGTH_SHORT).show()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy report", tint = FrameColors.Amber, modifier = Modifier.size(15.dp))
            }
            Spacer(Modifier.width(4.dp))
        }

        // Device summary pill strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .clip(CircleShape)
                .background(FrameColors.Surface)
                .border(1.dp, FrameColors.Border, CircleShape)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                Edge50UltraProfile.deviceBannerLabel(),
                color = FrameColors.Amber,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
            Text(
                "API ${Build.VERSION.SDK_INT} · ${capabilities.size} IDs",
                color = FrameColors.Mint,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold
            )
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(FrameColors.Surface, RoundedCornerShape(14.dp))
                        .border(1.dp, FrameColors.Border, RoundedCornerShape(14.dp))
                        .padding(14.dp)
                ) {
                    Text(
                        "TARGET HARDWARE PROFILE",
                        color = FrameColors.Amber,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                    Spacer(Modifier.height(6.dp))
                    SpecRow("SoC / Compute", Edge50UltraProfile.SOC_LABEL)
                    SpecRow("Display", Edge50UltraProfile.DISPLAY_LABEL)
                    SpecRow("Main 1×", "50MP OV50H · 23mm f/1.6 · OIS + Laser AF")
                    SpecRow("Tele 3×", "64MP Periscope · 72mm f/2.4 · OIS")
                    SpecRow("Ultra-Wide 0.5×", "50MP 122° · 12mm f/2.0 · Macro AF")
                    SpecRow("Selfie", "50MP · 21mm f/1.9 · PDAF")
                    SpecRow("Detected OS", "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                }
            }

            item {
                Text(
                    "RUNTIME EXPOSED CAMERA2 IDs (${capabilities.size})",
                    color = FrameColors.Muted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            items(capabilities) { cap ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = if (cap.isPhysicalSubCam) 16.dp else 0.dp)
                        .background(
                            if (cap.isPhysicalSubCam) FrameColors.SurfaceHigh else FrameColors.Surface,
                            RoundedCornerShape(14.dp)
                        )
                        .border(
                            1.dp,
                            if (cap.isPhysicalSubCam) FrameColors.Amber.copy(alpha = 0.45f) else FrameColors.Border,
                            RoundedCornerShape(14.dp)
                        )
                        .padding(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "ID ${cap.cameraId} · ${cap.facing}",
                            color = FrameColors.Cream,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            cap.hardwareLevel,
                            color = if (cap.hardwareLevel.startsWith("LEVEL_3") || cap.hardwareLevel.startsWith("FULL"))
                                FrameColors.Mint else FrameColors.Amber,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Text(
                        cap.mappedLensLabel,
                        color = FrameColors.Amber,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)
                    )
                    // Color-coded capability pills (Stitch design system)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.padding(bottom = 8.dp)
                    ) {
                        if (cap.hasRawDng) CapPill("RAW", FrameColors.Cream)
                        if (cap.hasOis) CapPill("OIS", FrameColors.Mint)
                        if (cap.hasManualSensor) CapPill("MANUAL", FrameColors.Amber)
                        if (cap.supportsZsl) CapPill("ZSL", FrameColors.Mint)
                        if (cap.ultraHdrJpegR.startsWith("YES")) CapPill("UHDR", FrameColors.Amber)
                    }
                    SpecRow("Focal / Aperture", "${cap.focalLengthsMm.joinToString { "${it}mm" }} · ${cap.apertures.joinToString { "f/$it" }}")
                    SpecRow("Zoom Range", cap.zoomRange)
                    SpecRow("RAW / DNG", if (cap.hasRawDng) "YES (${cap.maxRawSize})" else "Not exposed by HAL")
                    SpecRow("Max JPEG", cap.maxJpegSize)
                    SpecRow("Manual Sensor", if (cap.hasManualSensor) "YES (ISO/Shutter)" else "Limited")
                    SpecRow("OIS", if (cap.hasOis) "Available" else "Off/Unavailable")
                    SpecRow("ISO Range", cap.isoRange)
                    SpecRow("Shutter Range", cap.shutterRange)
                    SpecRow("EV Comp", cap.evRange)
                    if (!cap.isPhysicalSubCam) {
                        SpecRow(
                            "Extensions",
                            if (cap.extensions.isEmpty()) "None" else cap.extensions.joinToString(", ")
                        )
                        SpecRow("Ultra HDR (JPEG_R)", cap.ultraHdrJpegR)
                        SpecRow("ZSL / ISP HQ", "${if (cap.supportsZsl) "ZSL" else "No ZSL"} · ${cap.highQualityIsp}")
                    }
                    if (cap.isLogicalMultiCam && cap.physicalIds.isNotEmpty()) {
                        SpecRow("Physical Sub-IDs", cap.physicalIds.joinToString(", "))
                    }
                    if (cap.notes.isNotBlank()) {
                        Text(
                            cap.notes,
                            color = FrameColors.Muted,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun CapPill(label: String, tint: Color) {
    Text(
        label,
        color = tint,
        fontSize = 9.sp,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.14f))
            .border(0.8.dp, tint.copy(alpha = 0.55f), CircleShape)
            .padding(horizontal = 7.dp, vertical = 2.dp)
    )
}

@Composable
private fun SpecRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.5.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = FrameColors.Muted, fontSize = 12.sp)
        Text(
            value,
            color = FrameColors.Cream,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace
        )
    }
}
