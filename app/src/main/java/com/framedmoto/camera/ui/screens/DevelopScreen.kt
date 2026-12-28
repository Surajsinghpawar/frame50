package com.framedmoto.camera.ui.screens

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
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.framedmoto.camera.data.AspectRatioMode
import com.framedmoto.camera.data.CapturedPhotoRecord
import com.framedmoto.camera.data.EditRecipe
import com.framedmoto.camera.data.FrameStyle
import com.framedmoto.camera.data.PhotoRepository
import com.framedmoto.camera.editor.FilmLabEngine
import com.framedmoto.camera.editor.FilmPresets
import com.framedmoto.camera.ui.theme.FrameColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private enum class LabTab(val label: String) {
    LOOKS("Looks"),
    LIGHT("Light"),
    COLOR("Color"),
    EFFECTS("Effects"),
    FRAME("Frame")
}

@Composable
fun DevelopScreen(
    record: CapturedPhotoRecord,
    repository: PhotoRepository,
    onSaveRecipe: (EditRecipe) -> Unit,
    onExport: (EditRecipe, (Boolean) -> Unit) -> Unit,
    onOpenBurstPicker: () -> Unit = {},
    onDelete: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var recipe by remember(record.id) { mutableStateOf(record.recipe) }
    var activeTab by remember { mutableStateOf(LabTab.LOOKS) }
    var showOriginal by remember { mutableStateOf(false) }
    var isExporting by remember { mutableStateOf(false) }

    val originalVersion = java.io.File(record.originalPath).lastModified()
    var sourceBitmap by remember(record.id, originalVersion) { mutableStateOf<Bitmap?>(null) }
    var previewBitmap by remember(record.id, originalVersion) { mutableStateOf<Bitmap?>(null) }
    var isRendering by remember { mutableStateOf(false) }

    // Load original photo once per record / chosen burst frame
    LaunchedEffect(record.id, originalVersion) {
        sourceBitmap = withContext(Dispatchers.IO) {
            repository.loadScaledBitmap(record.originalPath, maxEdge = 1120)
        }
    }

    // Re-render non-destructively whenever recipe changes (tiny debounce for smooth drag)
    LaunchedEffect(sourceBitmap, recipe) {
        val src = sourceBitmap ?: return@LaunchedEffect
        delay(35L)
        isRendering = true
        val rendered = withContext(Dispatchers.Default) {
            FilmLabEngine.render(src, recipe, record.specs, isPreview = true)
        }
        previewBitmap = rendered
        isRendering = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FrameColors.Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = FrameColors.Cream)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "FILM LAB",
                    color = FrameColors.Cream,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp
                )
                Text(
                    record.specs.compactSpecLine,
                    color = FrameColors.Amber,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1
                )
            }
            if (record.burstFrames.size > 1) {
                Text(
                    "TOP ${record.burstFrames.size}",
                    color = FrameColors.Bg,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(FrameColors.Amber)
                        .clickable(onClick = onOpenBurstPicker)
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                )
            }
            IconButton(onClick = { onSaveRecipe(recipe) }) {
                Icon(Icons.Rounded.Check, contentDescription = "Save Recipe", tint = FrameColors.Mint)
            }
            IconButton(onClick = {
                scope.launch {
                    val intent = repository.createShareIntent(record, recipe)
                    if (intent != null) {
                        context.startActivity(android.content.Intent.createChooser(intent, "Share Frame50"))
                    }
                }
            }) {
                Icon(Icons.Rounded.Share, contentDescription = "Share", tint = FrameColors.Cream)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = FrameColors.Muted)
            }
        }

        // Photo Preview (hold to compare Original vs Developed)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            showOriginal = true
                            tryAwaitRelease()
                            showOriginal = false
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            val shown = if (showOriginal) sourceBitmap else (previewBitmap ?: sourceBitmap)
            if (shown != null) {
                Image(
                    bitmap = shown.asImageBitmap(),
                    contentDescription = "Developed photo",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(6.dp))
                )
            } else {
                CircularProgressIndicator(color = FrameColors.Amber)
            }

            if (isRendering) {
                CircularProgressIndicator(
                    color = FrameColors.Amber,
                    strokeWidth = 2.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .size(18.dp)
                )
            }

            Text(
                if (showOriginal) "ORIGINAL" else "HOLD TO COMPARE",
                color = FrameColors.Cream.copy(alpha = 0.8f),
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 0.8.sp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 6.dp)
                    .background(FrameColors.OverlayDark, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }

        // Export strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (record.rawDngPath != null) "RAW+JPEG · Non-Destructive" else "Non-Destructive Recipe",
                color = FrameColors.Muted,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )
            Row(
                modifier = Modifier
                    .background(FrameColors.Amber, RoundedCornerShape(20.dp))
                    .clickable(enabled = !isExporting) {
                        isExporting = true
                        onExport(recipe) { ok ->
                            isExporting = false
                            Toast.makeText(
                                context,
                                if (ok) "Saved to Pictures/Frame50" else "Export failed",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isExporting) {
                    CircularProgressIndicator(
                        color = FrameColors.Bg,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(14.dp)
                    )
                } else {
                    Icon(
                        Icons.Rounded.Download,
                        contentDescription = null,
                        tint = FrameColors.Bg,
                        modifier = Modifier.size(15.dp)
                    )
                }
                Spacer(Modifier.width(5.dp))
                Text(
                    if (isExporting) "SAVING..." else "EXPORT",
                    color = FrameColors.Bg,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
            }
        }

        // Editor Controls Panel
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(212.dp)
                .background(FrameColors.Surface)
                .border(1.dp, FrameColors.Border)
        ) {
            // Tab Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                LabTab.entries.forEach { tab ->
                    val selected = tab == activeTab
                    Text(
                        tab.label.uppercase(),
                        color = if (selected) FrameColors.Amber else FrameColors.Muted,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        letterSpacing = 0.8.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) FrameColors.SurfaceHigh else Color.Transparent)
                            .clickable { activeTab = tab }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            // Tab Body
            when (activeTab) {
                LabTab.LOOKS -> {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(FilmPresets.all) { look ->
                            val selected = recipe.lookId == look.id
                            Column(
                                modifier = Modifier
                                    .width(88.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) FrameColors.SurfaceHigh else FrameColors.Bg)
                                    .border(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = if (selected) FrameColors.Amber else FrameColors.Border,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable {
                                        recipe = look.recipe.copy(
                                            frameStyle = recipe.frameStyle,
                                            showDateStamp = recipe.showDateStamp,
                                            aspectCrop = recipe.aspectCrop,
                                            seed = recipe.seed
                                        )
                                    }
                                    .padding(10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .background(Color(look.accentHex), CircleShape)
                                )
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    look.name,
                                    color = FrameColors.Cream,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    look.subtitle,
                                    color = FrameColors.Muted,
                                    fontSize = 9.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                LabTab.LIGHT -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        LabSlider("Exposure", recipe.exposure, -1f..1f) { recipe = recipe.copy(exposure = it) }
                        LabSlider("Contrast", recipe.contrast, -1f..1f) { recipe = recipe.copy(contrast = it) }
                        LabSlider("Highlights", recipe.highlights, -1f..1f) { recipe = recipe.copy(highlights = it) }
                        LabSlider("Shadows", recipe.shadows, -1f..1f) { recipe = recipe.copy(shadows = it) }
                        LabSlider("Whites", recipe.whites, -1f..1f) { recipe = recipe.copy(whites = it) }
                        LabSlider("Blacks", recipe.blacks, -1f..1f) { recipe = recipe.copy(blacks = it) }
                        LabSlider("Fade", recipe.fade, 0f..1f) { recipe = recipe.copy(fade = it) }
                        LabSlider("Temperature", recipe.temperature, -1f..1f) { recipe = recipe.copy(temperature = it) }
                        LabSlider("Tint", recipe.tint, -1f..1f) { recipe = recipe.copy(tint = it) }
                    }
                }

                LabTab.COLOR -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        LabSlider("Saturation", recipe.saturation, -1f..1f) { recipe = recipe.copy(saturation = it) }
                        LabSlider("Vibrance", recipe.vibrance, -1f..1f) { recipe = recipe.copy(vibrance = it) }
                        LabSlider("Shadow Tone", recipe.shadowTint, -1f..1f) { recipe = recipe.copy(shadowTint = it) }
                        LabSlider("Highlight Tone", recipe.highlightTint, -1f..1f) { recipe = recipe.copy(highlightTint = it) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Black & White Silver Mix", color = FrameColors.Cream, fontSize = 12.sp)
                            Text(
                                if (recipe.isMonochrome) "ON" else "OFF",
                                color = if (recipe.isMonochrome) FrameColors.Bg else FrameColors.Cream,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .background(
                                        if (recipe.isMonochrome) FrameColors.Amber else FrameColors.SurfaceHigh,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .clickable { recipe = recipe.copy(isMonochrome = !recipe.isMonochrome) }
                                    .padding(horizontal = 14.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                LabTab.EFFECTS -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        LabSlider("Halation (Red Bloom)", recipe.halation, 0f..1f) { recipe = recipe.copy(halation = it) }
                        LabSlider("Film Grain", recipe.grain, 0f..1f) { recipe = recipe.copy(grain = it) }
                        LabSlider("Glow", recipe.glow, 0f..1f) { recipe = recipe.copy(glow = it) }
                        LabSlider("Light Leak", recipe.lightLeak, 0f..1f) { recipe = recipe.copy(lightLeak = it) }
                        LabSlider("Vignette", recipe.vignette, 0f..1f) { recipe = recipe.copy(vignette = it) }
                        LabSlider("Dust Specks", recipe.dust, 0f..1f) { recipe = recipe.copy(dust = it) }
                    }
                }

                LabTab.FRAME -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(FrameStyle.entries) { style ->
                                val active = recipe.frameStyle == style
                                Text(
                                    style.label.uppercase(),
                                    color = if (active) FrameColors.Bg else FrameColors.Cream,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (active) FrameColors.Amber else FrameColors.SurfaceHigh)
                                        .clickable { recipe = recipe.copy(frameStyle = style) }
                                        .padding(horizontal = 14.dp, vertical = 9.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (recipe.showDateStamp) FrameColors.Amber.copy(alpha = 0.2f) else FrameColors.SurfaceHigh)
                                    .border(
                                        1.dp,
                                        if (recipe.showDateStamp) FrameColors.Amber else FrameColors.Border,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .clickable { recipe = recipe.copy(showDateStamp = !recipe.showDateStamp) }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.CalendarToday,
                                    contentDescription = null,
                                    tint = if (recipe.showDateStamp) FrameColors.Amber else FrameColors.Muted,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "DATE STAMP",
                                    color = if (recipe.showDateStamp) FrameColors.Amber else FrameColors.Cream,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                AspectRatioMode.entries.forEach { mode ->
                                    val active = recipe.aspectCrop == mode
                                    Text(
                                        mode.label,
                                        color = if (active) FrameColors.Bg else FrameColors.Muted,
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .background(
                                                if (active) FrameColors.Cream else FrameColors.SurfaceHigh,
                                                RoundedCornerShape(6.dp)
                                            )
                                            .clickable {
                                                recipe = recipe.copy(aspectCrop = if (active) null else mode)
                                            }
                                            .padding(horizontal = 8.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }

                        Text(
                            "Specs frame prints: ${record.specs.deviceLabel} · ${record.specs.compactSpecLine}",
                            color = FrameColors.Muted,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LabSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            color = FrameColors.Cream,
            fontSize = 11.sp,
            modifier = Modifier.width(116.dp)
        )
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = FrameColors.Amber,
                activeTrackColor = FrameColors.Amber,
                inactiveTrackColor = FrameColors.SurfaceHigh
            ),
            modifier = Modifier.weight(1f)
        )
        Text(
            String.format(Locale.US, "%+.2f", value),
            color = FrameColors.Muted,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.width(42.dp)
        )
    }
}
