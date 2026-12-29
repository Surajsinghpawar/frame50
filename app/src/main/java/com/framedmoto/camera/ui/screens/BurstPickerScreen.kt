package com.framedmoto.camera.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.framedmoto.camera.data.BurstSavedFrame
import com.framedmoto.camera.data.CapturedPhotoRecord
import com.framedmoto.camera.data.PhotoRepository
import com.framedmoto.camera.ui.theme.FrameColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BurstPickerScreen(
    record: CapturedPhotoRecord,
    repository: PhotoRepository,
    onSelectFrame: (BurstSavedFrame) -> Unit,
    onMergeTopFrames: ((String, Float) -> Unit, (Boolean, String?) -> Unit) -> Unit = { _, done -> done(false, null) },
    onSaveAllFrames: ((Int, Int) -> Unit, (Int) -> Unit) -> Unit = { _, done -> done(0) },
    onSaveSelectedFrames: (Set<Int>, (Int, Int) -> Unit, (Int) -> Unit) -> Unit = { _, _, done -> done(0) },
    onDeleteSelectedFrames: (Set<Int>) -> Unit = {},
    onBack: () -> Unit
) {
    val frames = record.burstFrames
    var selectedIdx by remember(record.id) { mutableIntStateOf(0) }
    val activeFrame = frames.getOrNull(selectedIdx) ?: frames.firstOrNull()
    var isMerging by remember { mutableStateOf(false) }
    var mergeLabel by remember { mutableStateOf("") }
    var mergeProgress by remember { mutableStateOf(0f) }
    var isExportingAll by remember { mutableStateOf(false) }
    var exportDone by remember { mutableIntStateOf(0) }
    var exportTotal by remember { mutableIntStateOf(0) }
    var exportNotice by remember { mutableStateOf<String?>(null) }
    var multiSelect by remember(record.id) { mutableStateOf(false) }
    var checkedIndices by remember(record.id, frames.size) { mutableStateOf(setOf<Int>()) }

    var previewBmp by remember(activeFrame?.filePath) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(activeFrame?.filePath) {
        val path = activeFrame?.filePath ?: return@LaunchedEffect
        previewBmp = withContext(Dispatchers.IO) {
            repository.loadScaledBitmap(path, maxEdge = 1280)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FrameColors.Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Header Card (Stitch design system)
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
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = FrameColors.Cream,
                    modifier = Modifier.size(19.dp)
                )
            }
            Column(modifier = Modifier.weight(1f).padding(start = 2.dp)) {
                Text(
                    "BEST FRAME PICKER",
                    color = FrameColors.Cream,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp
                )
                Text(
                    "Top ${frames.size} full-size · Sharpness & faces",
                    color = FrameColors.Muted,
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            if (frames.size >= 2) {
                IconButton(onClick = {
                    if (multiSelect) {
                        multiSelect = false
                        checkedIndices = emptySet()
                    } else {
                        multiSelect = true
                        checkedIndices = setOf(selectedIdx)
                    }
                }, modifier = Modifier.size(34.dp)) {
                    Icon(
                        if (multiSelect) Icons.Rounded.Close else Icons.Rounded.Checklist,
                        contentDescription = if (multiSelect) "Exit multi-select" else "Select multiple frames",
                        tint = if (multiSelect) FrameColors.Amber else FrameColors.Cream,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            Text(
                "SHOOT",
                color = FrameColors.Bg,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(FrameColors.Amber)
                    .clickable(onClick = onBack)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
            Spacer(Modifier.width(4.dp))
        }

        // Large Selected Frame Preview
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(12.dp))
                .border(1.dp, FrameColors.Border, RoundedCornerShape(12.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            val bmp = previewBmp
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Candidate frame ${selectedIdx + 1}",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                CircularProgressIndicator(color = FrameColors.Amber)
            }

            if (activeFrame != null) {
                val isBest = selectedIdx == 0
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .background(
                            if (isBest) FrameColors.Mint else FrameColors.OverlayDark,
                            RoundedCornerShape(8.dp)
                        )
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isBest) {
                        Icon(
                            Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = FrameColors.Bg,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        if (isBest) "BEST FRAME · ${activeFrame.score.totalScore.toInt()}"
                        else "#${selectedIdx + 1} · SCORE ${activeFrame.score.totalScore.toInt()}",
                        color = if (isBest) FrameColors.Bg else FrameColors.Cream,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }

                Text(
                    "${activeFrame.shutterLabel} · ISO ${activeFrame.iso}",
                    color = FrameColors.Cream,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .background(FrameColors.OverlayDark, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            if (isMerging) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .background(FrameColors.OverlayDark, RoundedCornerShape(14.dp))
                        .border(1.dp, FrameColors.Amber, RoundedCornerShape(14.dp))
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(mergeLabel, color = FrameColors.Cream, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { mergeProgress },
                        color = FrameColors.Amber,
                        trackColor = FrameColors.SurfaceHigh,
                        modifier = Modifier.width(180.dp).height(5.dp).clip(RoundedCornerShape(3.dp))
                    )
                }
            }
        }

        // Score Breakdown Panel
        if (activeFrame != null) {
            val s = activeFrame.score
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .background(FrameColors.Surface, RoundedCornerShape(12.dp))
                    .border(1.dp, FrameColors.Border, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    MetricChip("Sharp", "${(s.sharpnessScore * 100).toInt()}%", s.sharpnessScore)
                    MetricChip("Expose", "${(s.exposureScore * 100).toInt()}%", s.exposureScore)
                    MetricChip("Stable", "${(s.motionStabilityScore * 100).toInt()}%", s.motionStabilityScore)
                    if (s.faceCount > 0 && s.eyesOpenScore != null) {
                        MetricChip("Eyes", "${(s.eyesOpenScore * 100).toInt()}%", s.eyesOpenScore)
                    } else {
                        MetricChip("Faces", "0", 0.5f, muted = true)
                    }
                    if (s.faceCount > 0 && s.smileScore != null) {
                        MetricChip("Smile", "${(s.smileScore * 100).toInt()}%", s.smileScore)
                    }
                }
            }
        }

        // Top-5 Filmstrip Picker (hold or tap Checklist icon for multi-select)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            itemsIndexed(frames) { idx, frame ->
                val selected = idx == selectedIdx
                val checked = idx in checkedIndices
                val thumb by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(
                    initialValue = null,
                    key1 = frame.thumbPath
                ) {
                    value = withContext(Dispatchers.IO) {
                        runCatching { BitmapFactory.decodeFile(frame.thumbPath)?.asImageBitmap() }.getOrNull()
                    }
                }
                Box(
                    modifier = Modifier
                        .width(74.dp)
                        .aspectRatio(0.8f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(FrameColors.Surface)
                        .border(
                            width = if ((multiSelect && checked) || (!multiSelect && selected)) 2.5.dp else 1.dp,
                            color = when {
                                multiSelect && checked -> FrameColors.Amber
                                !multiSelect && selected && idx == 0 -> FrameColors.Mint
                                !multiSelect && selected -> FrameColors.Amber
                                else -> FrameColors.Border
                            },
                            shape = RoundedCornerShape(10.dp)
                        )
                        .combinedClickable(
                            onClick = {
                                if (multiSelect) {
                                    checkedIndices = if (checked) checkedIndices - idx else checkedIndices + idx
                                }
                                selectedIdx = idx
                            },
                            onLongClick = {
                                multiSelect = true
                                checkedIndices = if (checked) checkedIndices - idx else checkedIndices + idx
                                selectedIdx = idx
                            }
                        )
                ) {
                    val thumbLocal = thumb
                    if (thumbLocal != null) {
                        Image(
                            bitmap = thumbLocal,
                            contentDescription = "Frame ${idx + 1}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    if (multiSelect) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(4.dp)
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(if (checked) FrameColors.Amber else FrameColors.OverlayDark.copy(alpha = 0.7f))
                                .border(1.2.dp, if (checked) FrameColors.Amber else FrameColors.Cream, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            if (checked) {
                                Icon(Icons.Rounded.Check, contentDescription = null, tint = FrameColors.Bg, modifier = Modifier.size(11.dp))
                            }
                        }
                    }
                    Text(
                        if (idx == 0) "★ ${frame.score.totalScore.toInt()}" else "${frame.score.totalScore.toInt()}",
                        color = if (idx == 0) FrameColors.Bg else FrameColors.Cream,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(if (idx == 0) FrameColors.Mint else FrameColors.OverlayDark)
                            .padding(vertical = 2.dp, horizontal = 4.dp)
                    )
                }
            }
        }

        // Confirm + Merge HDR + Batch/Multi-Select Actions
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (multiSelect) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            if (checkedIndices.isNotEmpty() && checkedIndices.size < frames.size) {
                                onDeleteSelectedFrames(checkedIndices)
                                checkedIndices = emptySet()
                                multiSelect = false
                                selectedIdx = 0
                            }
                        },
                        enabled = !isExportingAll && checkedIndices.isNotEmpty() && checkedIndices.size < frames.size,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = FrameColors.SurfaceHigh,
                            contentColor = FrameColors.Danger
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .border(1.dp, FrameColors.Danger.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("DROP (${checkedIndices.size})", fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    }
                    Button(
                        onClick = {
                            isExportingAll = true
                            exportDone = 0
                            exportTotal = checkedIndices.size
                            exportNotice = null
                            val snap = checkedIndices
                            onSaveSelectedFrames(
                                snap,
                                { done, total -> exportDone = done; exportTotal = total },
                                { saved ->
                                    isExportingAll = false
                                    exportNotice = "Saved $saved/${snap.size} selected"
                                    multiSelect = false
                                    checkedIndices = emptySet()
                                }
                            )
                        },
                        enabled = !isExportingAll && checkedIndices.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = FrameColors.Mint,
                            contentColor = FrameColors.Bg
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1.4f).height(46.dp)
                    ) {
                        Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            if (isExportingAll) "SAVING $exportDone/$exportTotal…" else "SAVE SELECTED (${checkedIndices.size})",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            } else {
                if (frames.size >= 2) {
                    Button(
                        onClick = {
                            isExportingAll = true
                            exportDone = 0
                            exportTotal = frames.size
                            exportNotice = null
                            onSaveAllFrames(
                                { done, total ->
                                    exportDone = done
                                    exportTotal = total
                                },
                                { saved ->
                                    isExportingAll = false
                                    exportNotice = "Saved $saved/${frames.size} frames to Pictures/Frame50"
                                }
                            )
                        },
                        enabled = !isMerging && !isExportingAll,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = FrameColors.SurfaceHigh,
                            contentColor = FrameColors.Cream
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .border(1.dp, FrameColors.Border, RoundedCornerShape(12.dp))
                    ) {
                        Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            when {
                                isExportingAll -> "SAVING $exportDone/$exportTotal…"
                                exportNotice != null -> exportNotice!!.uppercase()
                                else -> "SAVE ALL TOP ${frames.size}"
                            },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 0.6.sp
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (frames.size >= 2) {
                        Button(
                            onClick = {
                                isMerging = true
                                mergeLabel = "Aligning frames…"
                                mergeProgress = 0.05f
                                onMergeTopFrames(
                                    { label, frac ->
                                        mergeLabel = label
                                        mergeProgress = frac
                                    },
                                    { _, _ -> isMerging = false }
                                )
                            },
                            enabled = !isMerging && !isExportingAll,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = FrameColors.SurfaceHigh,
                                contentColor = FrameColors.Amber
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .border(1.dp, FrameColors.Amber.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                        ) {
                            Text(
                                "MERGE HDR",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.6.sp
                            )
                        }
                    }
                    Button(
                        onClick = { activeFrame?.let(onSelectFrame) },
                        enabled = activeFrame != null && !isMerging && !isExportingAll,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (selectedIdx == 0) FrameColors.Mint else FrameColors.Amber,
                            contentColor = FrameColors.Bg
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1.4f)
                            .height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            if (selectedIdx == 0) "USE BEST" else "USE #${selectedIdx + 1}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricChip(label: String, value: String, score: Float, muted: Boolean = false) {
    val valueColor = when {
        muted -> FrameColors.Muted
        score >= 0.72f -> FrameColors.Mint
        score >= 0.45f -> FrameColors.Amber
        else -> FrameColors.Danger
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            color = valueColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
        Text(
            label.uppercase(),
            color = FrameColors.Muted,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace
        )
    }
}
