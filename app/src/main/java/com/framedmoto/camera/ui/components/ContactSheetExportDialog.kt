package com.framedmoto.camera.ui.components

import androidx.activity.compose.BackHandler
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.framedmoto.camera.data.CapturedPhotoRecord
import com.framedmoto.camera.data.PhotoRepository
import com.framedmoto.camera.editor.ContactSheetLayout
import com.framedmoto.camera.editor.ContactSheetOptions
import com.framedmoto.camera.editor.ContactSheetRenderer
import com.framedmoto.camera.ui.theme.FrameColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Interactive darkroom proof-sheet composer:
 * - Live high-detail preview with 35mm sprocket rails, frame rebate numbers & grease-pencil circles
 * - Layout selector (2x2, 3x2, 3x3, 4x3)
 * - Roll title presets or custom label (`FRAME50 400`, `PORTRA 400`, etc.)
 * - Start frame # stepper (`▸ 01`, `▸ 12`, ...)
 * - Toggle favorite frames to circle with a hand-drawn red grease-pencil loop
 * - Save print-quality JPEG (2400px wide) to `Pictures/Frame50` or Share directly
 */
@Composable
fun ContactSheetExportDialog(
    records: List<CapturedPhotoRecord>,
    repository: PhotoRepository,
    onExportSheet: (List<CapturedPhotoRecord>, ContactSheetOptions, (Boolean) -> Unit) -> Unit,
    onShareSheet: (List<CapturedPhotoRecord>, ContactSheetOptions, (android.content.Intent?) -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var layout by remember(records.size) { mutableStateOf(ContactSheetLayout.bestForCount(records.size)) }
    val cappedRecords = remember(records, layout) { records.take(layout.capacity) }

    var filmTitle by remember { mutableStateOf("FRAME50 400") }
    var startNumber by remember { mutableIntStateOf(12) }
    var showSprockets by remember { mutableStateOf(true) }
    var showDateFooter by remember { mutableStateOf(true) }
    var darkBg by remember { mutableStateOf(true) }
    var markedIndices by remember(records) { mutableStateOf(if (records.size >= 4) setOf(3) else setOf(0)) }

    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isRendering by remember { mutableStateOf(false) }
    var isExporting by remember { mutableStateOf(false) }

    val options = remember(layout, filmTitle, startNumber, markedIndices, showSprockets, showDateFooter, darkBg) {
        ContactSheetOptions(
            layout = layout,
            filmTitle = filmTitle,
            startFrameNumber = startNumber,
            markedIndices = markedIndices,
            showSprockets = showSprockets,
            showDateFooter = showDateFooter,
            darkBackground = darkBg
        )
    }

    // Cache rendered tile bitmaps once so toggling circles, titles, sprockets, or dark/paper is instant!
    var cachedTiles by remember(cappedRecords) { mutableStateOf<List<Bitmap>>(emptyList()) }
    LaunchedEffect(cappedRecords) {
        isRendering = true
        val loaded = withContext(Dispatchers.IO) {
            repository.loadContactSheetTiles(cappedRecords, maxEdge = 460)
        }
        cachedTiles = loaded
    }

    LaunchedEffect(cachedTiles, options) {
        if (cachedTiles.isEmpty()) return@LaunchedEffect
        delay(25L)
        isRendering = true
        val specs = cappedRecords.map { it.specs }
        val bmp = withContext(Dispatchers.Default) {
            ContactSheetRenderer.render(cachedTiles, specs, options, isPreview = true)
        }
        previewBitmap = bmp
        isRendering = false
    }

    BackHandler(onBack = onDismiss)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(20f)
            .background(Color.Black.copy(alpha = 0.74f))
            .statusBarsPadding()
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.95f)
                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .background(FrameColors.Bg)
                .border(1.dp, FrameColors.Border, RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .clickable(enabled = false) {}
                .navigationBarsPadding()
        ) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            "CONTACT SHEET EXPORT",
                            color = FrameColors.Cream,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                        Text(
                            "${cappedRecords.size} frame(s) · 2400px print JPEG · tap # to circle",
                            color = FrameColors.Muted,
                            fontSize = 9.5.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = FrameColors.Cream)
                    }
                }

                // Live Proof Sheet Preview
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(FrameColors.Surface)
                        .border(1.dp, FrameColors.Border, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    previewBitmap?.let { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Contact sheet preview",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(6.dp)
                                .pointerInput(options, cappedRecords.size, bmp.width, bmp.height) {
                                    detectTapGestures { pt ->
                                        val bw = bmp.width.toFloat().coerceAtLeast(1f)
                                        val bh = bmp.height.toFloat().coerceAtLeast(1f)
                                        val cw = size.width.toFloat().coerceAtLeast(1f)
                                        val ch = size.height.toFloat().coerceAtLeast(1f)
                                        val scale = minOf(cw / bw, ch / bh)
                                        val dispW = bw * scale
                                        val dispH = bh * scale
                                        val offX = (cw - dispW) * 0.5f
                                        val offY = (ch - dispH) * 0.5f
                                        val nx = (pt.x - offX) / dispW
                                        val ny = (pt.y - offY) / dispH
                                        if (nx in 0f..1f && ny in 0f..1f) {
                                            val hit = ContactSheetRenderer.hitTestTileIndex(nx, ny, cappedRecords.size, options)
                                            if (hit != null) {
                                                markedIndices = if (hit in markedIndices) markedIndices - hit else markedIndices + hit
                                            }
                                        }
                                    }
                                }
                        )
                    } ?: CircularProgressIndicator(color = FrameColors.Amber)

                    if (isRendering && previewBitmap != null) {
                        CircularProgressIndicator(
                            color = FrameColors.Amber,
                            strokeWidth = 2.dp,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(10.dp)
                                .size(18.dp)
                        )
                    }
                }

                // Customization Panel
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(232.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Layout + Theme + Toggles row (scrollable for Story / 2-Up / 3-Up / 2x2 / 3x2 / 3x3 / 4x3)
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        items(ContactSheetLayout.entries.size) { i ->
                            val l = ContactSheetLayout.entries[i]
                            val active = l == layout
                            Text(
                                l.label,
                                color = if (active) FrameColors.Bg else FrameColors.Cream,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (active) FrameColors.Amber else FrameColors.SurfaceHigh)
                                    .clickable { layout = l }
                                    .padding(horizontal = 9.dp, vertical = 6.dp)
                            )
                        }
                        item { Spacer(Modifier.width(4.dp)) }
                        item { SheetToggleChip(if (darkBg) "DARK" else "PAPER", true) { darkBg = !darkBg } }
                        item { SheetToggleChip("HOLES", showSprockets) { showSprockets = !showSprockets } }
                        item { SheetToggleChip("DATE", showDateFooter) { showDateFooter = !showDateFooter } }
                    }

                    // Roll title input + Start frame stepper
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = filmTitle,
                            onValueChange = { filmTitle = it.take(22) },
                            label = { Text("Roll Label", fontSize = 10.sp) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = FrameColors.Amber,
                                unfocusedBorderColor = FrameColors.Border,
                                focusedTextColor = FrameColors.Cream,
                                unfocusedTextColor = FrameColors.Cream,
                                focusedLabelColor = FrameColors.Amber,
                                unfocusedLabelColor = FrameColors.Muted
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("START #", color = FrameColors.Muted, fontSize = 8.sp, fontFamily = FontFamily.Monospace)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(FrameColors.SurfaceHigh)
                                    .border(1.dp, FrameColors.Border, RoundedCornerShape(8.dp))
                            ) {
                                IconButton(
                                    onClick = { startNumber = (startNumber - 1).coerceAtLeast(1) },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(Icons.Rounded.Remove, contentDescription = "Decrease start number", tint = FrameColors.Cream, modifier = Modifier.size(15.dp))
                                }
                                Text(
                                    String.format("%02d", startNumber),
                                    color = FrameColors.Amber,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                                IconButton(
                                    onClick = { startNumber = (startNumber + 1).coerceAtMost(99) },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = "Increase start number", tint = FrameColors.Cream, modifier = Modifier.size(15.dp))
                                }
                            }
                        }
                    }

                    // Preset film stock names
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("FRAME50 400", "PORTRA 400", "NIGHT 1600", "MONO 400").forEach { preset ->
                            val sel = filmTitle.equals(preset, ignoreCase = true)
                            Text(
                                preset,
                                color = if (sel) FrameColors.Bg else FrameColors.Muted,
                                fontSize = 8.5.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (sel) FrameColors.Cream else FrameColors.SurfaceHigh)
                                    .clickable { filmTitle = preset }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Red Grease-Pencil Circle picker chips
                    Column {
                        Text(
                            "RED GREASE-PENCIL CIRCLE (${markedIndices.count { it < cappedRecords.size }} marked)",
                            color = Color(0xFFE84C42),
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            itemsIndexed(cappedRecords) { idx, _ ->
                                val circled = idx in markedIndices
                                Text(
                                    ContactSheetRenderer.formatFrameLabel(startNumber + idx),
                                    color = if (circled) Color.White else FrameColors.Cream,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (circled) Color(0xFFD93025) else FrameColors.SurfaceHigh)
                                        .border(
                                            1.2.dp,
                                            if (circled) Color(0xFFFF7A70) else FrameColors.Border,
                                            CircleShape
                                        )
                                        .clickable {
                                            markedIndices = if (circled) markedIndices - idx else markedIndices + idx
                                        }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }

                // Bottom Save / Share bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            isExporting = true
                            onShareSheet(cappedRecords, options) { intent ->
                                isExporting = false
                                if (intent != null) {
                                    runCatching {
                                        context.startActivity(
                                            android.content.Intent.createChooser(intent, "Share Contact Sheet")
                                        )
                                    }
                                } else {
                                    Toast.makeText(context, "Could not render contact sheet", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        enabled = !isExporting && cappedRecords.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = FrameColors.SurfaceHigh,
                            contentColor = FrameColors.Cream
                        ),
                        shape = CircleShape,
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .border(1.dp, FrameColors.Border, CircleShape)
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("SHARE", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    }
                    Button(
                        onClick = {
                            isExporting = true
                            onExportSheet(cappedRecords, options) { ok ->
                                isExporting = false
                                Toast.makeText(
                                    context,
                                    if (ok) "Saved Contact Sheet → Pictures/Frame50" else "Export failed",
                                    Toast.LENGTH_SHORT
                                ).show()
                                if (ok) onDismiss()
                            }
                        },
                        enabled = !isExporting && cappedRecords.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = FrameColors.Amber,
                            contentColor = FrameColors.Bg
                        ),
                        shape = CircleShape,
                        modifier = Modifier.weight(1.4f).height(46.dp)
                    ) {
                        if (isExporting) {
                            CircularProgressIndicator(color = FrameColors.Bg, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        } else {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (isExporting) "RENDERING…" else "SAVE SHEET",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }
}

@Composable
private fun SheetToggleChip(label: String, active: Boolean, onClick: () -> Unit) {
    Text(
        label,
        color = if (active) FrameColors.Mint else FrameColors.Muted,
        fontSize = 9.sp,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(if (active) FrameColors.Mint.copy(alpha = 0.14f) else FrameColors.SurfaceHigh)
            .border(0.8.dp, if (active) FrameColors.Mint.copy(alpha = 0.6f) else FrameColors.Border, RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 6.dp)
    )
}
