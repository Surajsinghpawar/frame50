package com.framedmoto.camera.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.framedmoto.camera.ui.components.PoseMannequinRenderer.drawPose
import com.framedmoto.camera.vision.PoseCategory
import com.framedmoto.camera.vision.PoseGuide
import com.framedmoto.camera.vision.PoseLibrary
import com.framedmoto.camera.vision.PoseSubCategory

/**
 * Framed-style light modal Pose Library sheet featuring:
 * - 212 poses across 4 categories (Her, Him, Couples, Friends)
 * - 5 sub-filter pills (All, Standing, Sitting, Walking, Close-ups)
 * - 3-column grid of stylized mannequin silhouettes
 * - First slot: "Copy a pose" dashed card to overlay ANY reference photo from Gallery
 */
@Composable
fun PosePickerSheet(
    activePose: PoseGuide?,
    hasCustomPoseImage: Boolean,
    poseOpacity: Float,
    poseMirrored: Boolean,
    poseEdgeOutline: Boolean,
    onSelectPose: (PoseGuide?) -> Unit,
    onCopyCustomPoseClick: () -> Unit,
    onClearAllPose: () -> Unit,
    onOpacityChange: (Float) -> Unit,
    onToggleMirror: () -> Unit,
    onToggleEdgeOutline: () -> Unit,
    onDismiss: () -> Unit
) {
    var selectedCategory by remember {
        mutableStateOf(activePose?.poseCategory ?: PoseCategory.HER)
    }
    var selectedSub by remember { mutableStateOf(PoseSubCategory.ALL) }

    val visiblePoses = remember(selectedCategory, selectedSub) {
        PoseLibrary.filtered(selectedCategory, selectedSub)
    }

    val sheetBg = Color(0xFFF7F5F0)
    val cardBg = Color(0xFFECEAE3)
    val ink = Color(0xFF171719)
    val muted = Color(0xFF6B6964)
    val border = Color(0xFFD9D5CC)

    BackHandler(onBack = onDismiss)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(20f)
            .background(Color.Black.copy(alpha = 0.62f))
            .statusBarsPadding()
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(sheetBg)
                .clickable(enabled = false) {}
                .navigationBarsPadding()
        ) {
                // Header: Clear | FRAME50 POSES (212) | X (truly centered!)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Text(
                        "Clear",
                        color = if (activePose != null || hasCustomPoseImage) ink else muted,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onClearAllPose() }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        Text(
                            "FRAME50",
                            color = muted,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 1.4.sp
                        )
                        Text(
                            "POSES · ${PoseLibrary.poses.size}",
                            color = ink,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.align(Alignment.CenterEnd).size(34.dp)
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close poses", tint = ink)
                    }
                }

                // 4 Category Segmented Tabs: Her | Him | Couples | Friends
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(cardBg)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    PoseCategory.entries.forEach { cat ->
                        val active = cat == selectedCategory
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (active) Color.White else Color.Transparent)
                                .clickable { selectedCategory = cat }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "${cat.label} (${PoseLibrary.countForCategory(cat)})",
                                color = if (active) ink else muted,
                                fontSize = 10.5.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }

                // 5 Sub-filter Pills: All | Standing | Sitting | Walking | Close-ups
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    items(PoseSubCategory.entries) { sub ->
                        val active = sub == selectedSub
                        Text(
                            sub.label,
                            color = if (active) Color.White else ink,
                            fontSize = 11.5.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (active) ink else cardBg)
                                .clickable { selectedSub = sub }
                                .padding(horizontal = 13.dp, vertical = 6.dp)
                        )
                    }
                }

                // 3-Column Pose Grid starting with "Copy a pose" card
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    // First slot: Copy a pose (pick custom reference image from gallery)
                    item(key = "copy_a_pose") {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable {
                                onCopyCustomPoseClick()
                            }
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(0.76f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (hasCustomPoseImage) Color(0xFFE89D3C).copy(alpha = 0.14f) else Color.White)
                                    .drawBehind {
                                        drawRoundRect(
                                            color = if (hasCustomPoseImage) Color(0xFFE89D3C) else Color(0xFFB5B0A5),
                                            style = Stroke(
                                                width = 3.2f,
                                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 9f))
                                            ),
                                            cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx())
                                        )
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        Icons.Rounded.AddPhotoAlternate,
                                        contentDescription = "Copy a pose",
                                        tint = if (hasCustomPoseImage) Color(0xFFC57D1E) else ink,
                                        modifier = Modifier.size(30.dp)
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        if (hasCustomPoseImage) "Change\nreference" else "Copy a\npose",
                                        color = ink,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = TextAlign.Center,
                                        lineHeight = 14.sp
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "From gallery",
                                color = muted,
                                fontSize = 10.sp,
                                maxLines = 1
                            )
                        }
                    }

                    items(visiblePoses, key = { it.id }) { pose ->
                        val selected = activePose?.id == pose.id && !hasCustomPoseImage
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable {
                                onSelectPose(if (selected) null else pose)
                                if (!selected) onDismiss()
                            }
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(0.76f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.White)
                                    .border(
                                        width = if (selected) 2.4.dp else 1.dp,
                                        color = if (selected) ink else border,
                                        shape = RoundedCornerShape(14.dp)
                                    )
                                    .padding(4.dp)
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    drawPose(
                                        pose = pose,
                                        left = 0f,
                                        top = 0f,
                                        width = size.width,
                                        height = size.height,
                                        opacity = 1f,
                                        mirrored = poseMirrored,
                                        forLightCard = true,
                                        dashed = false
                                    )
                                }
                                Text(
                                    "${pose.bestLens.focalEqMm}mm",
                                    color = muted,
                                    fontSize = 7.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(cardBg.copy(alpha = 0.85f))
                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                pose.title,
                                color = if (selected) ink else Color(0xFF33322E),
                                fontSize = 10.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                // Bottom Opacity / Flip / Contour Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(cardBg)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Opacity", color = muted, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
                    Slider(
                        value = poseOpacity,
                        onValueChange = onOpacityChange,
                        valueRange = 0.15f..0.90f,
                        colors = SliderDefaults.colors(
                            thumbColor = ink,
                            activeTrackColor = ink,
                            inactiveTrackColor = border
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (poseMirrored) ink else Color.White)
                            .border(1.dp, if (poseMirrored) ink else border, CircleShape)
                            .clickable(onClick = onToggleMirror)
                            .padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.Flip,
                            contentDescription = "Flip pose",
                            tint = if (poseMirrored) Color.White else ink,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(Modifier.width(3.dp))
                        Text("Flip", color = if (poseMirrored) Color.White else ink, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                    if (hasCustomPoseImage) {
                        Text(
                            if (poseEdgeOutline) "Outline" else "Photo",
                            color = if (poseEdgeOutline) Color.White else ink,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (poseEdgeOutline) ink else Color.White)
                                .border(1.dp, if (poseEdgeOutline) ink else border, CircleShape)
                                .clickable(onClick = onToggleEdgeOutline)
                                .padding(horizontal = 9.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
}
