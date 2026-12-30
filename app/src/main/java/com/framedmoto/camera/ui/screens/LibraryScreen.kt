package com.framedmoto.camera.ui.screens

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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.framedmoto.camera.data.AiGradeStyle
import com.framedmoto.camera.data.CapturedPhotoRecord
import com.framedmoto.camera.data.PhotoRepository
import com.framedmoto.camera.editor.ContactSheetOptions
import com.framedmoto.camera.ui.components.ContactSheetExportDialog
import com.framedmoto.camera.ui.theme.FrameColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    records: List<CapturedPhotoRecord>,
    repository: PhotoRepository,
    onOpenRecord: (CapturedPhotoRecord) -> Unit,
    onImportClick: () -> Unit,
    onBatchExport: (List<CapturedPhotoRecord>, (Int, Int) -> Unit, (Int) -> Unit) -> Unit = { _, _, done -> done(0) },
    onBatchDelete: (List<CapturedPhotoRecord>) -> Unit = {},
    onBatchShare: (List<CapturedPhotoRecord>, (android.content.Intent?) -> Unit) -> Unit = { _, done -> done(null) },
    copiedRecipeLabel: String? = null,
    onBatchAiGrade: (List<CapturedPhotoRecord>, AiGradeStyle, (Int, Int) -> Unit, (Int) -> Unit) -> Unit = { _, _, _, done -> done(0) },
    onBatchPasteRecipe: (List<CapturedPhotoRecord>, (Int, Int) -> Unit, (Int) -> Unit) -> Unit = { _, _, done -> done(0) },
    onExportContactSheet: (List<CapturedPhotoRecord>, ContactSheetOptions, (Boolean) -> Unit) -> Unit = { _, _, done -> done(false) },
    onShareContactSheet: (List<CapturedPhotoRecord>, ContactSheetOptions, (android.content.Intent?) -> Unit) -> Unit = { _, _, done -> done(null) },
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var selectMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var sheetTargetRecords by remember { mutableStateOf<List<CapturedPhotoRecord>?>(null) }
    var isWorking by remember { mutableStateOf(false) }
    var workDone by remember { mutableIntStateOf(0) }
    var workTotal by remember { mutableIntStateOf(0) }
    var workLabel by remember { mutableStateOf("") }

    // Keep selection valid if records list shrinks
    val activeIds = remember(records) { records.map { it.id }.toSet() }
    val validSelectedIds = remember(selectedIds, activeIds) { selectedIds.intersect(activeIds) }
    val selectedRecords = remember(records, validSelectedIds) { records.filter { it.id in validSelectedIds } }

    fun exitSelectMode() {
        selectMode = false
        selectedIds = emptySet()
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FrameColors.Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        if (selectMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(FrameColors.Surface)
                    .border(1.dp, FrameColors.Border, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(FrameColors.Amber)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "${validSelectedIds.size} SELECTED",
                    color = FrameColors.Cream,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.weight(1f)
                )
                val allSelected = records.isNotEmpty() && validSelectedIds.size == records.size
                Text(
                    if (allSelected) "NONE" else "ALL",
                    color = FrameColors.Cream,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(FrameColors.SurfaceHigh)
                        .border(1.dp, FrameColors.Border, CircleShape)
                        .clickable(enabled = !isWorking) {
                            selectedIds = if (allSelected) emptySet() else records.map { it.id }.toSet()
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(FrameColors.SurfaceHigh)
                        .border(1.dp, FrameColors.Border, CircleShape)
                        .clickable(enabled = !isWorking) { exitSelectMode() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Exit selection", tint = FrameColors.Cream, modifier = Modifier.size(17.dp))
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = FrameColors.Cream)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "CONTACT SHEET",
                        color = FrameColors.Cream,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp
                    )
                    Text(
                        "${records.size} non-destructive ${if (records.size == 1) "original" else "originals"} · hold to select",
                        color = FrameColors.Muted,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
                if (records.isNotEmpty()) {
                    IconButton(onClick = { sheetTargetRecords = records.take(9) }) {
                        Icon(
                            Icons.Rounded.GridView,
                            contentDescription = "Print contact sheet",
                            tint = FrameColors.Mint
                        )
                    }
                    IconButton(onClick = { selectMode = true }) {
                        Icon(
                            Icons.Rounded.Checklist,
                            contentDescription = "Select multiple",
                            tint = FrameColors.Cream
                        )
                    }
                }
                IconButton(onClick = onImportClick) {
                    Icon(
                        Icons.Rounded.AddPhotoAlternate,
                        contentDescription = "Import photo",
                        tint = FrameColors.Amber
                    )
                }
            }
        }

        if (isWorking) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(FrameColors.Surface)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(workLabel, color = FrameColors.Amber, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace)
                Spacer(Modifier.height(4.dp))
                val frac = if (workTotal > 0) (workDone.toFloat() / workTotal).coerceIn(0f, 1f) else 0f
                LinearProgressIndicator(
                    progress = { frac },
                    color = FrameColors.Amber,
                    trackColor = FrameColors.SurfaceHigh,
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                )
            }
        }

        if (records.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Rounded.CameraAlt,
                        contentDescription = null,
                        tint = FrameColors.Muted,
                        modifier = Modifier.height(48.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "No frames developed yet",
                        color = FrameColors.Cream,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Shoot with Frame50 or import any photo to apply film looks, halation, and EXIF Specs frames.",
                        color = FrameColors.Muted,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = onImportClick,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = FrameColors.Amber,
                            contentColor = FrameColors.Bg
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("IMPORT FROM GALLERY", fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) {
                items(records, key = { it.id }) { record ->
                    val isSelected = record.id in validSelectedIds
                    LibraryTile(
                        record = record,
                        selectMode = selectMode,
                        isSelected = isSelected,
                        onClick = {
                            if (selectMode) {
                                selectedIds = if (isSelected) selectedIds - record.id else selectedIds + record.id
                            } else {
                                onOpenRecord(record)
                            }
                        },
                        onLongClick = {
                            if (!selectMode) {
                                selectMode = true
                                selectedIds = setOf(record.id)
                            } else {
                                selectedIds = if (isSelected) selectedIds - record.id else selectedIds + record.id
                            }
                        }
                    )
                }
            }
        }

        if (selectMode) {
            val hasSelection = selectedRecords.isNotEmpty() && !isWorking
            // Compact offline Batch AI Pro Grade & Paste Recipe row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp)
                    .padding(top = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(FrameColors.Surface)
                    .border(1.dp, FrameColors.Border, RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    "AI GRADE",
                    color = FrameColors.Muted,
                    fontSize = 8.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
                AiGradeStyle.entries.forEach { st ->
                    Text(
                        st.shortLabel,
                        color = if (hasSelection) FrameColors.Mint else FrameColors.Muted.copy(alpha = 0.5f),
                        fontSize = 9.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (hasSelection) FrameColors.Mint.copy(alpha = 0.14f) else FrameColors.SurfaceHigh)
                            .border(0.8.dp, if (hasSelection) FrameColors.Mint.copy(alpha = 0.6f) else FrameColors.Border, CircleShape)
                            .clickable(enabled = hasSelection) {
                                isWorking = true
                                workDone = 0
                                workTotal = selectedRecords.size
                                workLabel = "AI ${st.shortLabel} 0/${selectedRecords.size}…"
                                onBatchAiGrade(
                                    selectedRecords,
                                    st,
                                    { done, total ->
                                        workDone = done
                                        workTotal = total
                                        workLabel = "AI ${st.shortLabel} $done/$total…"
                                    },
                                    {
                                        isWorking = false
                                        exitSelectMode()
                                    }
                                )
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    "SHEET",
                    color = if (hasSelection) FrameColors.Bg else FrameColors.Muted,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (hasSelection) FrameColors.Cream else FrameColors.SurfaceHigh)
                        .clickable(enabled = hasSelection) {
                            sheetTargetRecords = selectedRecords
                        }
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                )
                if (copiedRecipeLabel != null) {
                    Text(
                        "PASTE $copiedRecipeLabel",
                        color = if (hasSelection) FrameColors.Bg else FrameColors.Muted,
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (hasSelection) FrameColors.Amber else FrameColors.SurfaceHigh)
                            .clickable(enabled = hasSelection) {
                                isWorking = true
                                workDone = 0
                                workTotal = selectedRecords.size
                                workLabel = "Pasting $copiedRecipeLabel 0/${selectedRecords.size}…"
                                onBatchPasteRecipe(
                                    selectedRecords,
                                    { done, total ->
                                        workDone = done
                                        workTotal = total
                                        workLabel = "Pasting $copiedRecipeLabel $done/$total…"
                                    },
                                    {
                                        isWorking = false
                                        exitSelectMode()
                                    }
                                )
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(FrameColors.Surface)
                    .border(1.dp, FrameColors.Border, RoundedCornerShape(14.dp))
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        isWorking = true
                        workDone = 0
                        workTotal = selectedRecords.size
                        workLabel = "Exporting 0/${selectedRecords.size}…"
                        onBatchExport(
                            selectedRecords,
                            { done, total ->
                                workDone = done
                                workTotal = total
                                workLabel = "Exporting $done/$total…"
                            },
                            {
                                isWorking = false
                                exitSelectMode()
                            }
                        )
                    },
                    enabled = hasSelection,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = FrameColors.Amber,
                        contentColor = FrameColors.Bg,
                        disabledContainerColor = FrameColors.SurfaceHigh,
                        disabledContentColor = FrameColors.Muted
                    ),
                    shape = CircleShape,
                    modifier = Modifier.weight(1.2f).height(42.dp)
                ) {
                    Text("SAVE (${selectedRecords.size})", fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                }
                Button(
                    onClick = {
                        isWorking = true
                        workDone = 0
                        workTotal = 1
                        workLabel = "Preparing ${selectedRecords.size} photo(s)…"
                        onBatchShare(selectedRecords) { intent ->
                            isWorking = false
                            if (intent != null) {
                                runCatching {
                                    context.startActivity(android.content.Intent.createChooser(intent, "Share ${selectedRecords.size} photos"))
                                }
                            }
                        }
                    },
                    enabled = hasSelection,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = FrameColors.SurfaceHigh,
                        contentColor = FrameColors.Cream
                    ),
                    shape = CircleShape,
                    modifier = Modifier.weight(1f).height(42.dp).border(1.dp, FrameColors.Border, CircleShape)
                ) {
                    Text("SHARE", fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                }
                Button(
                    onClick = { showDeleteConfirm = true },
                    enabled = hasSelection,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = FrameColors.Danger,
                        contentColor = FrameColors.Bg
                    ),
                    shape = CircleShape,
                    modifier = Modifier.weight(1f).height(42.dp)
                ) {
                    Text("DELETE", fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = FrameColors.Surface,
            title = { Text("Delete ${selectedRecords.size} photo(s)?", color = FrameColors.Cream, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "This removes the selected originals and saved recipes from Frame50's Contact Sheet. Photos already saved to Pictures/Frame50 stay untouched.",
                    color = FrameColors.Muted,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    onBatchDelete(selectedRecords)
                    exitSelectMode()
                }) {
                    Text("DELETE", color = FrameColors.Danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("CANCEL", color = FrameColors.Cream)
                }
            }
        )
    }

    sheetTargetRecords?.let { target ->
        ContactSheetExportDialog(
            records = target,
            repository = repository,
            onExportSheet = { recs, opts, done ->
                onExportContactSheet(recs, opts) { ok ->
                    done(ok)
                    if (ok && selectMode) exitSelectMode()
                }
            },
            onShareSheet = onShareContactSheet,
            onDismiss = { sheetTargetRecords = null }
        )
    }
    }
}

@Composable
private fun ActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val c = if (enabled) tint else FrameColors.Muted.copy(alpha = 0.45f)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Icon(icon, contentDescription = label, tint = c, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(3.dp))
        Text(label, color = c, fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryTile(
    record: CapturedPhotoRecord,
    selectMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val thumb by produceState<ImageBitmap?>(initialValue = null, key1 = record.thumbPath, key2 = record.recipe) {
        value = withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(record.thumbPath)?.asImageBitmap() }.getOrNull()
        }
    }
    Box(
        modifier = Modifier
            .aspectRatio(0.8f)
            .clip(RoundedCornerShape(8.dp))
            .background(FrameColors.Surface)
            .border(
                width = if (isSelected) 2.5.dp else 1.dp,
                color = if (isSelected) FrameColors.Amber else FrameColors.Border,
                shape = RoundedCornerShape(8.dp)
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        thumb?.let { bmp ->
            Image(
                bitmap = bmp,
                contentDescription = record.specs.lensName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        if (selectMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(5.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) FrameColors.Amber else Color(0xC20D0D0F))
                    .border(1.8.dp, if (isSelected) FrameColors.Amber else FrameColors.Cream, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Icon(Icons.Rounded.Check, contentDescription = null, tint = FrameColors.Bg, modifier = Modifier.size(13.dp))
                }
            }
        }
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(FrameColors.OverlayDark)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "${record.specs.focalEqMm}mm",
                color = FrameColors.Amber,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
            val lookBadge = when (record.recipe.lookId) {
                "natural" -> "NAT"
                "gold200" -> "G200"
                "ai_clean" -> "PRO"
                "ai_cine" -> "CINE"
                else -> record.recipe.lookId.uppercase().take(5)
            }
            Text(
                lookBadge,
                color = FrameColors.Cream,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace
            )
        }
        val badge = when {
            record.rawDngPath != null -> "DNG" to FrameColors.Cream
            record.specs.isNightVision -> "NIGHT" to FrameColors.Amber
            record.specs.isUltraHdr -> "UHDR" to FrameColors.Mint
            record.specs.captureTag.startsWith("PORT") -> "PORT" to FrameColors.Mint
            record.specs.captureTag.isNotEmpty() -> record.specs.captureTag.substringBefore(" ").take(6) to FrameColors.Amber
            else -> null
        }
        badge?.let { (label, color) ->
            Text(
                label,
                color = FrameColors.Bg,
                fontSize = 7.5.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .background(color, RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            )
        }
    }
}
