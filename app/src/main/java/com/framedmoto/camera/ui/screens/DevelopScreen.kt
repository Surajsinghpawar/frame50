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
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.HdrPlus
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.framedmoto.camera.cloud.CloudAiEditor
import com.framedmoto.camera.data.AspectRatioMode
import com.framedmoto.camera.data.CapturedPhotoRecord
import com.framedmoto.camera.data.EditRecipe
import com.framedmoto.camera.data.FrameStyle
import com.framedmoto.camera.data.PhotoRepository
import com.framedmoto.camera.data.PortraitLighting
import com.framedmoto.camera.data.SceneAnalysis
import com.framedmoto.camera.data.SceneTag
import com.framedmoto.camera.editor.FilmLabEngine
import com.framedmoto.camera.editor.FilmPresets
import com.framedmoto.camera.editor.OpenCvMergeEngine
import com.framedmoto.camera.editor.PortraitBlurEngine
import com.framedmoto.camera.editor.SceneEnhanceEngine
import com.framedmoto.camera.editor.SuperResEngine
import com.framedmoto.camera.ui.components.BeforeAfterSlider
import com.framedmoto.camera.ui.components.CloudConsentDialog
import com.framedmoto.camera.ui.theme.FrameColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private enum class LabTab(val label: String) {
    SCENE("Scene"),
    LOOKS("Looks"),
    LIGHT("Light"),
    COLOR("Color"),
    EFFECTS("Effects"),
    FRAME("Frame"),
    STUDIO("Studio")
}

private data class LabSnapshot(
    val recipe: EditRecipe,
    val sceneTags: List<SceneTag>,
    val sceneStrength: Float
)

@Composable
fun DevelopScreen(
    record: CapturedPhotoRecord,
    repository: PhotoRepository,
    cloudAiEditEnabled: Boolean = false,
    autoSceneEnhanceEnabled: Boolean = true,
    canUndoRecord: Boolean = false,
    canRedoRecord: Boolean = false,
    recordHistoryLabel: String = "",
    onUndoDerivedRecord: () -> Unit = {},
    onRedoDerivedRecord: () -> Unit = {},
    onSaveRecipe: (EditRecipe) -> Unit,
    onExport: (EditRecipe, (Boolean) -> Unit) -> Unit,
    onOpenBurstPicker: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onMergeTopFrames: ((String, Float) -> Unit, (Boolean, String?) -> Unit) -> Unit = { _, done -> done(false, null) },
    onDerivedRecordCreated: (CapturedPhotoRecord, String) -> Unit = { _, _ -> },
    onDelete: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var recipe by remember(record.id) { mutableStateOf(record.recipe) }
    var activeTab by remember { mutableStateOf(if (autoSceneEnhanceEnabled) LabTab.SCENE else LabTab.LOOKS) }
    var splitCompareEnabled by remember { mutableStateOf(false) }
    var isExporting by remember { mutableStateOf(false) }

    // On-device Studio & optional Cloud AI processing state
    var isProcessingStudio by remember { mutableStateOf(false) }
    var studioLabel by remember { mutableStateOf("") }
    var studioProgress by remember { mutableFloatStateOf(-1f) } // < 0 means indeterminate
    var sharpenStrength by remember { mutableFloatStateOf(0.48f) }
    var autoExposureColor by remember { mutableStateOf(true) }
    var portraitBlurStrength by remember { mutableFloatStateOf(0.65f) }
    var portraitLighting by remember { mutableStateOf(PortraitLighting.NATURAL) }
    var showCloudConsentDialog by remember { mutableStateOf(false) }

    // Auto Scene Enhance state (ML Kit + multi-tag adaptive blending)
    var sceneAnalysis by remember(record.id) { mutableStateOf<SceneAnalysis?>(null) }
    var selectedSceneTags by remember(record.id) { mutableStateOf<List<SceneTag>>(emptyList()) }
    var sceneStrength by remember(record.id) { mutableFloatStateOf(if (autoSceneEnhanceEnabled) 0.72f else 0f) }
    var isAnalyzingScene by remember(record.id) { mutableStateOf(false) }

    // Unified Undo/Redo history covering Looks, Light, Color, Effects, Frame, Scene tags & Scene strength!
    var undoStack by remember(record.id) { mutableStateOf<List<LabSnapshot>>(emptyList()) }
    var redoStack by remember(record.id) { mutableStateOf<List<LabSnapshot>>(emptyList()) }
    var dragStartSnapshot by remember(record.id) { mutableStateOf<LabSnapshot?>(null) }

    fun currentSnapshot(): LabSnapshot = LabSnapshot(recipe, selectedSceneTags, sceneStrength)

    fun pushUndoSnapshot(prev: LabSnapshot) {
        if (prev == currentSnapshot()) return
        undoStack = (undoStack + prev).takeLast(40)
        redoStack = emptyList()
    }

    fun applyRecipeDiscrete(next: EditRecipe) {
        if (next == recipe) return
        undoStack = (undoStack + currentSnapshot()).takeLast(40)
        redoStack = emptyList()
        recipe = next
    }

    fun applySceneDiscrete(nextTags: List<SceneTag>, nextStrength: Float) {
        if (nextTags == selectedSceneTags && kotlin.math.abs(nextStrength - sceneStrength) < 0.005f) return
        undoStack = (undoStack + currentSnapshot()).takeLast(40)
        redoStack = emptyList()
        selectedSceneTags = nextTags
        sceneStrength = nextStrength
    }

    fun applySliderLive(next: EditRecipe) {
        if (dragStartSnapshot == null) dragStartSnapshot = currentSnapshot()
        recipe = next
    }

    fun applySceneStrengthLive(nextStrength: Float) {
        if (dragStartSnapshot == null) dragStartSnapshot = currentSnapshot()
        sceneStrength = nextStrength
    }

    fun commitSliderDrag() {
        val start = dragStartSnapshot
        dragStartSnapshot = null
        if (start != null) pushUndoSnapshot(start)
    }

    fun performUndo() {
        val prev = undoStack.lastOrNull()
        if (prev != null) {
            undoStack = undoStack.dropLast(1)
            redoStack = (redoStack + currentSnapshot()).takeLast(40)
            recipe = prev.recipe
            selectedSceneTags = prev.sceneTags
            sceneStrength = prev.sceneStrength
        } else if (canUndoRecord) {
            // Seamlessly jump back to previous photo version after any derived edit (Scene/Auto/Bokeh/SR/HDR/CloudAI)!
            onUndoDerivedRecord()
        }
    }

    fun performRedo() {
        val next = redoStack.lastOrNull()
        if (next != null) {
            redoStack = redoStack.dropLast(1)
            undoStack = (undoStack + currentSnapshot()).takeLast(40)
            recipe = next.recipe
            selectedSceneTags = next.sceneTags
            sceneStrength = next.sceneStrength
        } else if (canRedoRecord) {
            onRedoDerivedRecord()
        }
    }

    fun performReset() {
        val natural = FilmPresets.byId("natural").recipe.copy(
            aspectCrop = record.recipe.aspectCrop,
            seed = record.recipe.seed
        )
        undoStack = (undoStack + currentSnapshot()).takeLast(40)
        redoStack = emptyList()
        recipe = natural
        sceneStrength = 0f
    }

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

    // Automatically detect scene tags on-device (offline ML Kit Image Labeling + Face + Signal stats)
    LaunchedEffect(sourceBitmap) {
        val src = sourceBitmap ?: return@LaunchedEffect
        isAnalyzingScene = true
        val analysis = SceneEnhanceEngine.analyze(src, record.specs)
        sceneAnalysis = analysis
        selectedSceneTags = analysis.tags
        isAnalyzingScene = false
    }

    // Re-render non-destructively whenever recipe, scene tags, or scene strength change
    LaunchedEffect(sourceBitmap, recipe, sceneAnalysis, selectedSceneTags, sceneStrength, activeTab) {
        val src = sourceBitmap ?: return@LaunchedEffect
        delay(35L)
        isRendering = true
        val rendered = withContext(Dispatchers.Default) {
            val base = if (activeTab == LabTab.SCENE && sceneAnalysis != null && sceneStrength > 0.01f) {
                val p = SceneEnhanceEngine.computeAdaptiveParams(sceneAnalysis!!, selectedSceneTags, sceneStrength)
                SceneEnhanceEngine.applyAdaptiveEnhance(src, p)
            } else {
                src
            }
            val filmOut = FilmLabEngine.render(base, recipe, record.specs, isPreview = true)
            if (base !== src && filmOut !== base) base.recycle()
            filmOut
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

        // Photo Preview (interactive draggable Before/After slider)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            val orig = sourceBitmap
            val edited = previewBitmap ?: sourceBitmap
            if (orig != null && edited != null) {
                BeforeAfterSlider(
                    originalBitmap = orig,
                    editedBitmap = edited,
                    splitEnabled = splitCompareEnabled,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                CircularProgressIndicator(color = FrameColors.Amber)
            }

            if (isRendering) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .background(FrameColors.OverlayDark, RoundedCornerShape(10.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        color = FrameColors.Amber,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        "RENDERING",
                        color = FrameColors.Amber,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            // Toggle pill for draggable Before/After split slider
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 6.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (splitCompareEnabled) FrameColors.Amber else FrameColors.OverlayDark)
                    .border(
                        1.dp,
                        if (splitCompareEnabled) FrameColors.Amber else FrameColors.Border,
                        RoundedCornerShape(14.dp)
                    )
                    .clickable { splitCompareEnabled = !splitCompareEnabled }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.Compare,
                    contentDescription = "Compare before and after",
                    tint = if (splitCompareEnabled) FrameColors.Bg else FrameColors.Cream,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    if (splitCompareEnabled) "SLIDER ON · DRAG" else "BEFORE / AFTER",
                    color = if (splitCompareEnabled) FrameColors.Bg else FrameColors.Cream,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 0.6.sp
                )
            }

            if (isProcessingStudio) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(FrameColors.Bg.copy(alpha = 0.72f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier
                            .padding(horizontal = 28.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(FrameColors.Surface)
                            .border(1.dp, FrameColors.Border, RoundedCornerShape(14.dp))
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            studioLabel.ifBlank { "Processing offline…" },
                            color = FrameColors.Cream,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace
                        )
                        Spacer(Modifier.height(12.dp))
                        if (studioProgress >= 0f) {
                            LinearProgressIndicator(
                                progress = { studioProgress.coerceIn(0f, 1f) },
                                color = FrameColors.Amber,
                                trackColor = FrameColors.SurfaceHigh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "${(studioProgress.coerceIn(0f, 1f) * 100).toInt()}% · ON-DEVICE",
                                color = FrameColors.Muted,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        } else {
                            LinearProgressIndicator(
                                color = FrameColors.Amber,
                                trackColor = FrameColors.SurfaceHigh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "ON-DEVICE · SAVES NEW FILE",
                                color = FrameColors.Muted,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        }

        // Unified Undo / Redo / Reset + Export strip (tracks local edits, Scene edits & saved derived versions!)
        val canUndoAny = (undoStack.isNotEmpty() || canUndoRecord) && !isProcessingStudio
        val canRedoAny = (redoStack.isNotEmpty() || canRedoRecord) && !isProcessingStudio
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (canUndoAny) FrameColors.SurfaceHigh else FrameColors.Bg)
                        .border(
                            1.dp,
                            if (canUndoAny) FrameColors.Amber.copy(alpha = 0.7f) else FrameColors.Border,
                            RoundedCornerShape(10.dp)
                        )
                        .clickable(enabled = canUndoAny) { performUndo() }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.Undo,
                        contentDescription = "Undo",
                        tint = if (canUndoAny) FrameColors.Amber else FrameColors.Muted.copy(alpha = 0.35f),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        "UNDO",
                        color = if (canUndoAny) FrameColors.Cream else FrameColors.Muted.copy(alpha = 0.35f),
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (canRedoAny) FrameColors.SurfaceHigh else FrameColors.Bg)
                        .border(
                            1.dp,
                            if (canRedoAny) FrameColors.Mint.copy(alpha = 0.7f) else FrameColors.Border,
                            RoundedCornerShape(10.dp)
                        )
                        .clickable(enabled = canRedoAny) { performRedo() }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.Redo,
                        contentDescription = "Redo",
                        tint = if (canRedoAny) FrameColors.Mint else FrameColors.Muted.copy(alpha = 0.35f),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        "REDO",
                        color = if (canRedoAny) FrameColors.Cream else FrameColors.Muted.copy(alpha = 0.35f),
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
                IconButton(
                    onClick = { performReset() },
                    enabled = !isProcessingStudio,
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        Icons.Rounded.RestartAlt,
                        contentDescription = "Reset edits",
                        tint = FrameColors.Muted,
                        modifier = Modifier.size(17.dp)
                    )
                }
                val historyHint = when {
                    recordHistoryLabel.isNotEmpty() -> recordHistoryLabel
                    undoStack.isNotEmpty() -> "${undoStack.size}"
                    record.rawDngPath != null -> "DNG"
                    else -> ""
                }
                if (historyHint.isNotEmpty()) {
                    Text(
                        historyHint,
                        color = if (recordHistoryLabel.isNotEmpty()) FrameColors.Mint else FrameColors.Muted,
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(FrameColors.Amber)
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
                    .padding(horizontal = 13.dp, vertical = 7.dp),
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
                Spacer(Modifier.width(4.dp))
                Text(
                    if (isExporting) "SAVING..." else "EXPORT",
                    color = FrameColors.Bg,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.7.sp
                )
            }
        }

        // Editor Controls Panel (expands smoothly for SCENE previews & STUDIO tweaks)
        val panelHeight by androidx.compose.animation.core.animateDpAsState(
            targetValue = when (activeTab) {
                LabTab.STUDIO -> 340.dp
                LabTab.SCENE -> 288.dp
                else -> 220.dp
            },
            label = "labPanelHeight"
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(panelHeight)
                .background(FrameColors.Surface)
                .border(1.dp, FrameColors.Border)
        ) {
            // Tab Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                LabTab.entries.forEach { tab ->
                    val selected = tab == activeTab
                    Text(
                        tab.label.uppercase(),
                        color = if (selected) FrameColors.Amber else FrameColors.Muted,
                        fontSize = 10.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        letterSpacing = 0.4.sp,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) FrameColors.SurfaceHigh else Color.Transparent)
                            .clickable { activeTab = tab }
                            .padding(horizontal = 7.dp, vertical = 6.dp)
                    )
                }
            }

            // Tab Body
            when (activeTab) {
                LabTab.SCENE -> {
                    val analysis = sceneAnalysis
                    val previewCandidates = remember(analysis) {
                        val core = listOf(
                            SceneTag.PORTRAIT,
                            SceneTag.LANDSCAPE,
                            SceneTag.FOOD,
                            SceneTag.NIGHT,
                            SceneTag.SUNSET,
                            SceneTag.BACKLIT,
                            SceneTag.DOCUMENT,
                            SceneTag.CLOSE_UP
                        )
                        if (analysis != null && analysis.tags.isNotEmpty()) {
                            (analysis.tags + core).distinct()
                        } else core
                    }
                    var sceneThumbs by remember(record.id, analysis) {
                        mutableStateOf<Map<String, Bitmap>>(emptyMap())
                    }
                    LaunchedEffect(sourceBitmap, analysis) {
                        val src = sourceBitmap ?: return@LaunchedEffect
                        val an = analysis ?: return@LaunchedEffect
                        val generated = withContext(Dispatchers.Default) {
                            val maxE = 180
                            val scale = minOf(1f, maxE.toFloat() / maxOf(src.width, src.height))
                            val mini = Bitmap.createScaledBitmap(
                                src,
                                (src.width * scale).toInt().coerceAtLeast(1),
                                (src.height * scale).toInt().coerceAtLeast(1),
                                true
                            )
                            val map = linkedMapOf<String, Bitmap>()
                            map["ORIG"] = mini
                            val autoParams = SceneEnhanceEngine.computeAdaptiveParams(an, an.tags, 0.78f)
                            map["AUTO"] = SceneEnhanceEngine.applyAdaptiveEnhance(mini, autoParams)
                            for (t in previewCandidates.take(8)) {
                                val p = SceneEnhanceEngine.computeAdaptiveParams(an, listOf(t), 0.78f)
                                map[t.name] = SceneEnhanceEngine.applyAdaptiveEnhance(mini, p)
                            }
                            map
                        }
                        val old = sceneThumbs
                        sceneThumbs = generated
                        old.values.distinct().forEach { if (!it.isRecycled && it !in generated.values) it.recycle() }
                    }
                    androidx.compose.runtime.DisposableEffect(record.id) {
                        onDispose {
                            sceneThumbs.values.distinct().forEach { if (!it.isRecycled) it.recycle() }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    if (isAnalyzingScene) "ANALYZING SCENE…"
                                    else if (analysis?.isLowConfidence == true) "LOW CONFIDENCE · GENTLE AUTO"
                                    else "DETECTED: ${selectedSceneTags.joinToString(" + ") { it.label.uppercase() }}",
                                    color = if (analysis?.isLowConfidence == true) FrameColors.Amber else FrameColors.Mint,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                                analysis?.let { a ->
                                    Text(
                                        "Conf ${(a.confidence * 100).toInt()}% · Luma ${(a.brightness * 100).toInt()}% · Noise ${(a.noiseEstimate * 100).toInt()}% · Warm ${String.format(Locale.US, "%+.2f", a.warmth)}",
                                        color = FrameColors.Muted,
                                        fontSize = 9.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                            Text(
                                "ORIGINAL",
                                color = if (sceneStrength < 0.02f) FrameColors.Bg else FrameColors.Cream,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (sceneStrength < 0.02f) FrameColors.Cream else FrameColors.SurfaceHigh)
                                    .clickable {
                                        performReset()
                                    }
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                            )
                        }

                        // Visual Scene Preview Strip (see each look before applying!)
                        if (sceneThumbs.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                item {
                                    val isOrig = sceneStrength < 0.02f
                                    ScenePreviewCard(
                                        label = "Orig",
                                        bitmap = sceneThumbs["ORIG"],
                                        selected = isOrig,
                                        accent = FrameColors.Cream
                                    ) {
                                        applySceneDiscrete(selectedSceneTags, 0f)
                                    }
                                }
                                item {
                                    val isAuto = analysis != null && selectedSceneTags == analysis.tags && sceneStrength >= 0.02f
                                    ScenePreviewCard(
                                        label = "Auto",
                                        bitmap = sceneThumbs["AUTO"],
                                        selected = isAuto,
                                        accent = FrameColors.Amber
                                    ) {
                                        if (analysis != null) {
                                            val nextStr = if (sceneStrength < 0.05f) 0.72f else sceneStrength
                                            applySceneDiscrete(analysis.tags, nextStr)
                                        }
                                    }
                                }
                                items(previewCandidates.take(8)) { tag ->
                                    val isActive = selectedSceneTags.size == 1 && selectedSceneTags.first() == tag && sceneStrength >= 0.02f
                                    ScenePreviewCard(
                                        label = tag.shortLabel,
                                        bitmap = sceneThumbs[tag.name],
                                        selected = isActive,
                                        accent = FrameColors.Mint
                                    ) {
                                        val nextStr = if (sceneStrength < 0.05f) 0.72f else sceneStrength
                                        applySceneDiscrete(listOf(tag), nextStr)
                                    }
                                }
                            }
                        }

                        // Multi-tag blend chips (tap up to 3 scenes to blend, e.g. Portrait + Night)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(SceneTag.entries) { tag ->
                                val selected = selectedSceneTags.contains(tag)
                                Text(
                                    tag.label,
                                    color = if (selected) FrameColors.Bg else FrameColors.Cream,
                                    fontSize = 9.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (selected) FrameColors.Mint else FrameColors.SurfaceHigh)
                                        .clickable {
                                            val nextTags = if (selected) {
                                                val next = selectedSceneTags - tag
                                                if (next.isEmpty()) listOf(SceneTag.OTHER) else next
                                            } else {
                                                val cleaned = selectedSceneTags.filter { it != SceneTag.OTHER }
                                                if (tag == SceneTag.OTHER) listOf(SceneTag.OTHER)
                                                else (cleaned + tag).takeLast(3)
                                            }
                                            val nextStr = if (sceneStrength < 0.05f) 0.72f else sceneStrength
                                            applySceneDiscrete(nextTags, nextStr)
                                        }
                                        .padding(horizontal = 9.dp, vertical = 4.dp)
                                )
                            }
                        }

                        LabSlider(
                            label = "Enhance Strength",
                            value = sceneStrength,
                            range = 0f..1.0f,
                            onFinished = { commitSliderDrag() }
                        ) { applySceneStrengthLive(it) }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StudioActionButton(
                                icon = Icons.Rounded.Compare,
                                title = if (splitCompareEnabled) "SLIDER ON" else "BEFORE / AFTER",
                                subtitle = "Drag split line",
                                enabled = !isProcessingStudio,
                                highlight = splitCompareEnabled,
                                modifier = Modifier.weight(1f),
                                onClick = { splitCompareEnabled = !splitCompareEnabled }
                            )
                            StudioActionButton(
                                icon = Icons.Rounded.AutoAwesome,
                                title = "SAVE ENHANCED",
                                subtitle = "New copy · keeps orig",
                                enabled = !isProcessingStudio && sceneAnalysis != null && sceneStrength > 0.02f,
                                highlight = true,
                                accent = true,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    val an = sceneAnalysis ?: return@StudioActionButton
                                    scope.launch {
                                        isProcessingStudio = true
                                        studioLabel = "Saving Auto Scene Enhanced copy…"
                                        studioProgress = -1f
                                        var src: Bitmap? = null
                                        var out: Bitmap? = null
                                        try {
                                            src = withContext(Dispatchers.IO) {
                                                repository.loadScaledBitmap(record.originalPath, maxEdge = 2800)
                                            }
                                            if (src != null) {
                                                val params = SceneEnhanceEngine.computeAdaptiveParams(an, selectedSceneTags, sceneStrength)
                                                out = SceneEnhanceEngine.applyAdaptiveEnhance(src, params)
                                                val tagLabel = selectedSceneTags.joinToString("+") { it.shortLabel }
                                                val newRec = repository.saveDerivedEditAsNewRecord(record, out, tagLabel)
                                                onDerivedRecordCreated(newRec, "Saved $tagLabel enhanced copy")
                                            }
                                        } catch (t: Throwable) {
                                            Toast.makeText(context, "Scene enhance failed: ${t.message}", Toast.LENGTH_SHORT).show()
                                        } finally {
                                            src?.recycle()
                                            out?.recycle()
                                            isProcessingStudio = false
                                            studioProgress = -1f
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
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
                                        applyRecipeDiscrete(
                                            look.recipe.copy(
                                                frameStyle = recipe.frameStyle,
                                                showDateStamp = recipe.showDateStamp,
                                                aspectCrop = recipe.aspectCrop,
                                                seed = recipe.seed
                                            )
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
                        LabSlider("Exposure", recipe.exposure, -1f..1f, onFinished = ::commitSliderDrag) { applySliderLive(recipe.copy(exposure = it)) }
                        LabSlider("Contrast", recipe.contrast, -1f..1f, onFinished = ::commitSliderDrag) { applySliderLive(recipe.copy(contrast = it)) }
                        LabSlider("Highlights", recipe.highlights, -1f..1f, onFinished = ::commitSliderDrag) { applySliderLive(recipe.copy(highlights = it)) }
                        LabSlider("Shadows", recipe.shadows, -1f..1f, onFinished = ::commitSliderDrag) { applySliderLive(recipe.copy(shadows = it)) }
                        LabSlider("Whites", recipe.whites, -1f..1f, onFinished = ::commitSliderDrag) { applySliderLive(recipe.copy(whites = it)) }
                        LabSlider("Blacks", recipe.blacks, -1f..1f, onFinished = ::commitSliderDrag) { applySliderLive(recipe.copy(blacks = it)) }
                        LabSlider("Fade", recipe.fade, 0f..1f, onFinished = ::commitSliderDrag) { applySliderLive(recipe.copy(fade = it)) }
                        LabSlider("Temperature", recipe.temperature, -1f..1f, onFinished = ::commitSliderDrag) { applySliderLive(recipe.copy(temperature = it)) }
                        LabSlider("Tint", recipe.tint, -1f..1f, onFinished = ::commitSliderDrag) { applySliderLive(recipe.copy(tint = it)) }
                    }
                }

                LabTab.COLOR -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        LabSlider("Saturation", recipe.saturation, -1f..1f, onFinished = ::commitSliderDrag) { applySliderLive(recipe.copy(saturation = it)) }
                        LabSlider("Vibrance", recipe.vibrance, -1f..1f, onFinished = ::commitSliderDrag) { applySliderLive(recipe.copy(vibrance = it)) }
                        LabSlider("Shadow Tone", recipe.shadowTint, -1f..1f, onFinished = ::commitSliderDrag) { applySliderLive(recipe.copy(shadowTint = it)) }
                        LabSlider("Highlight Tone", recipe.highlightTint, -1f..1f, onFinished = ::commitSliderDrag) { applySliderLive(recipe.copy(highlightTint = it)) }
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
                                    .clickable { applyRecipeDiscrete(recipe.copy(isMonochrome = !recipe.isMonochrome)) }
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
                        LabSlider("Halation (Red Bloom)", recipe.halation, 0f..1f, onFinished = ::commitSliderDrag) { applySliderLive(recipe.copy(halation = it)) }
                        LabSlider("Film Grain", recipe.grain, 0f..1f, onFinished = ::commitSliderDrag) { applySliderLive(recipe.copy(grain = it)) }
                        LabSlider("Glow", recipe.glow, 0f..1f, onFinished = ::commitSliderDrag) { applySliderLive(recipe.copy(glow = it)) }
                        LabSlider("Light Leak", recipe.lightLeak, 0f..1f, onFinished = ::commitSliderDrag) { applySliderLive(recipe.copy(lightLeak = it)) }
                        LabSlider("Vignette", recipe.vignette, 0f..1f, onFinished = ::commitSliderDrag) { applySliderLive(recipe.copy(vignette = it)) }
                        LabSlider("Dust Specks", recipe.dust, 0f..1f, onFinished = ::commitSliderDrag) { applySliderLive(recipe.copy(dust = it)) }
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
                                        .clickable { applyRecipeDiscrete(recipe.copy(frameStyle = style)) }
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
                                    .clickable { applyRecipeDiscrete(recipe.copy(showDateStamp = !recipe.showDateStamp)) }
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
                                                applyRecipeDiscrete(recipe.copy(aspectCrop = if (active) null else mode))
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

                LabTab.STUDIO -> {
                    val canMergeHdr = record.burstFrames.size >= 2
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StudioActionButton(
                                icon = Icons.Rounded.HdrPlus,
                                title = "MERGE HDR",
                                subtitle = if (canMergeHdr) "Top ${record.burstFrames.size} frames" else "Burst only",
                                enabled = canMergeHdr && !isProcessingStudio,
                                highlight = canMergeHdr,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    isProcessingStudio = true
                                    studioLabel = "Aligning burst frames…"
                                    studioProgress = 0.05f
                                    onMergeTopFrames(
                                        { label, frac ->
                                            studioLabel = label
                                            studioProgress = frac
                                        },
                                        { ok, msg ->
                                            isProcessingStudio = false
                                            studioProgress = -1f
                                            Toast.makeText(
                                                context,
                                                msg ?: if (ok) "Saved merged HDR" else "Merge failed",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    )
                                }
                            )

                            StudioActionButton(
                                icon = Icons.Rounded.Tune,
                                title = "AUTO + SHARP",
                                subtitle = if (autoExposureColor) "WB·CLAHE·USM" else "Sharpen only",
                                enabled = !isProcessingStudio,
                                highlight = true,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    scope.launch {
                                        isProcessingStudio = true
                                        studioLabel = "Enhancing exposure & sharpness…"
                                        studioProgress = -1f
                                        var src: Bitmap? = null
                                        var out: Bitmap? = null
                                        try {
                                            src = withContext(Dispatchers.IO) {
                                                repository.loadScaledBitmap(record.originalPath, maxEdge = 2400)
                                            }
                                            if (src == null) {
                                                Toast.makeText(context, "Could not load original", Toast.LENGTH_SHORT).show()
                                            } else {
                                                out = OpenCvMergeEngine.autoEnhanceAndSharpen(
                                                    source = src,
                                                    sharpenStrength = sharpenStrength,
                                                    autoExposureColor = autoExposureColor
                                                )
                                                val newRec = repository.saveDerivedEditAsNewRecord(record, out, "AUTO")
                                                onDerivedRecordCreated(newRec, "Saved Auto+Sharp as new file")
                                            }
                                        } catch (t: Throwable) {
                                            Toast.makeText(context, "Enhance failed: ${t.message}", Toast.LENGTH_SHORT).show()
                                        } finally {
                                            src?.recycle()
                                            out?.recycle()
                                            isProcessingStudio = false
                                            studioProgress = -1f
                                        }
                                    }
                                }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StudioActionButton(
                                icon = Icons.Rounded.BlurOn,
                                title = "PORTRAIT BLUR",
                                subtitle = "ML Kit bokeh",
                                enabled = !isProcessingStudio,
                                highlight = true,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    scope.launch {
                                        isProcessingStudio = true
                                        studioLabel = "Segmenting subject…"
                                        studioProgress = -1f
                                        var src: Bitmap? = null
                                        var out: Bitmap? = null
                                        try {
                                            src = withContext(Dispatchers.IO) {
                                                repository.loadScaledBitmap(record.originalPath, maxEdge = 2000)
                                            }
                                            if (src == null) {
                                                Toast.makeText(context, "Could not load original", Toast.LENGTH_SHORT).show()
                                            } else {
                                                val result = PortraitBlurEngine.applyPortraitBlur(
                                                    source = src,
                                                    blurStrength = portraitBlurStrength,
                                                    lighting = portraitLighting
                                                )
                                                result.onSuccess { bmp ->
                                                    out = bmp
                                                    val newRec = repository.saveDerivedEditAsNewRecord(record, bmp, "BOKEH-${portraitLighting.shortLabel}")
                                                    onDerivedRecordCreated(newRec, "Saved Portrait (${portraitLighting.label})")
                                                }.onFailure { err ->
                                                    Toast.makeText(
                                                        context,
                                                        err.message ?: "No portrait subject detected",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                            }
                                        } catch (t: Throwable) {
                                            Toast.makeText(context, "Portrait blur failed: ${t.message}", Toast.LENGTH_SHORT).show()
                                        } finally {
                                            src?.recycle()
                                            out?.recycle()
                                            isProcessingStudio = false
                                            studioProgress = -1f
                                        }
                                    }
                                }
                            )

                            StudioActionButton(
                                icon = Icons.Rounded.AutoAwesome,
                                title = "AI ENHANCE",
                                subtitle = "LiteRT 4× SR",
                                enabled = !isProcessingStudio,
                                highlight = true,
                                accent = true,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    scope.launch {
                                        isProcessingStudio = true
                                        studioLabel = "Starting LiteRT super-res…"
                                        studioProgress = 0.02f
                                        var src: Bitmap? = null
                                        var out: Bitmap? = null
                                        try {
                                            src = withContext(Dispatchers.IO) {
                                                repository.loadScaledBitmap(record.originalPath, maxEdge = 1024)
                                            }
                                            if (src == null) {
                                                Toast.makeText(context, "Could not load original", Toast.LENGTH_SHORT).show()
                                            } else {
                                                val result = SuperResEngine.enhance(
                                                    context = context,
                                                    source = src
                                                ) { label, frac ->
                                                    studioLabel = label
                                                    studioProgress = frac
                                                }
                                                result.onSuccess { (bmp, backend) ->
                                                    out = bmp
                                                    val newRec = repository.saveDerivedEditAsNewRecord(record, bmp, "SR4X")
                                                    onDerivedRecordCreated(newRec, "Saved AI Enhance 4× ($backend)")
                                                }.onFailure { err ->
                                                    Toast.makeText(
                                                        context,
                                                        "AI Enhance failed: ${err.message}",
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                }
                                            }
                                        } catch (t: Throwable) {
                                            Toast.makeText(context, "AI Enhance failed: ${t.message}", Toast.LENGTH_LONG).show()
                                        } finally {
                                            src?.recycle()
                                            out?.recycle()
                                            isProcessingStudio = false
                                            studioProgress = -1f
                                        }
                                    }
                                }
                            )
                        }

                        Text(
                            "Set tweaks below, then tap AUTO + SHARP or PORTRAIT BLUR to save a new copy:",
                            color = FrameColors.Muted,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 1.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Auto WB & Exposure (CLAHE)", color = FrameColors.Cream, fontSize = 11.sp)
                            Text(
                                if (autoExposureColor) "ON" else "OFF",
                                color = if (autoExposureColor) FrameColors.Bg else FrameColors.Cream,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (autoExposureColor) FrameColors.Amber else FrameColors.SurfaceHigh)
                                    .clickable { autoExposureColor = !autoExposureColor }
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }

                        LabSlider("Sharpen Strength", sharpenStrength, 0f..1.0f) { sharpenStrength = it }
                        LabSlider("Portrait Blur", portraitBlurStrength, 0.1f..1.0f) { portraitBlurStrength = it }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(PortraitLighting.entries) { style ->
                                val selected = portraitLighting == style
                                Text(
                                    style.label,
                                    color = if (selected) FrameColors.Bg else FrameColors.Cream,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (selected) FrameColors.Mint else FrameColors.SurfaceHigh)
                                        .clickable { portraitLighting = style }
                                        .padding(horizontal = 9.dp, vertical = 4.dp)
                                )
                            }
                        }

                        StudioActionButton(
                            icon = Icons.Rounded.CloudUpload,
                            title = "CLOUD AI EDIT",
                            subtitle = if (cloudAiEditEnabled) "Gemini · asks consent first" else "Off by default · tap for Settings",
                            enabled = !isProcessingStudio,
                            highlight = cloudAiEditEnabled,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                if (!cloudAiEditEnabled) {
                                    Toast.makeText(
                                        context,
                                        "Enable Cloud AI Edit in Settings first (optional)",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    onOpenSettings()
                                } else {
                                    showCloudConsentDialog = true
                                }
                            }
                        )

                        Text(
                            "Offline on-device · Originals always preserved as separate files",
                            color = FrameColors.Muted,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }
    }

    if (showCloudConsentDialog) {
        CloudConsentDialog(
            isFirebaseReady = CloudAiEditor.isFirebaseConfigured(context),
            isOnline = CloudAiEditor.hasInternetConnection(context),
            onDismiss = { showCloudConsentDialog = false },
            onConfirmUpload = { mode, instruction ->
                showCloudConsentDialog = false
                scope.launch {
                    isProcessingStudio = true
                    studioLabel = "Uploading single photo…"
                    studioProgress = -1f
                    var src: Bitmap? = null
                    var out: Bitmap? = null
                    try {
                        src = withContext(Dispatchers.IO) {
                            repository.loadScaledBitmap(record.originalPath, maxEdge = 1536)
                        }
                        if (src == null) {
                            Toast.makeText(context, "Could not load original photo", Toast.LENGTH_SHORT).show()
                        } else {
                            val result = CloudAiEditor.editPhoto(
                                context = context,
                                photo = src,
                                mode = mode,
                                userInstruction = instruction,
                                onProgress = { label -> studioLabel = label }
                            )
                            result.onSuccess { bmp ->
                                out = bmp
                                val newRec = repository.saveDerivedEditAsNewRecord(record, bmp, "CLOUDAI")
                                onDerivedRecordCreated(newRec, "Saved Cloud AI Edit as new file")
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    err.message ?: "Cloud AI edit failed",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    } catch (t: Throwable) {
                        Toast.makeText(context, "Cloud AI failed: ${t.message}", Toast.LENGTH_LONG).show()
                    } finally {
                        src?.recycle()
                        out?.recycle()
                        isProcessingStudio = false
                        studioProgress = -1f
                    }
                }
            }
        )
    }
}

@Composable
private fun LabSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onFinished: (() -> Unit)? = null,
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
            onValueChangeFinished = onFinished,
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

@Composable
private fun StudioActionButton(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean,
    highlight: Boolean,
    accent: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val bg = when {
        !enabled -> FrameColors.Bg
        accent -> FrameColors.Amber
        highlight -> FrameColors.SurfaceHigh
        else -> FrameColors.Bg
    }
    val fg = when {
        !enabled -> FrameColors.Muted
        accent -> FrameColors.Bg
        else -> FrameColors.Cream
    }
    val subColor = when {
        !enabled -> FrameColors.Muted.copy(alpha = 0.6f)
        accent -> FrameColors.Bg.copy(alpha = 0.8f)
        else -> FrameColors.Muted
    }
    val borderColor = when {
        !enabled -> FrameColors.Border
        accent -> FrameColors.Amber
        else -> FrameColors.Amber.copy(alpha = 0.45f)
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon,
            contentDescription = title,
            tint = if (accent && enabled) FrameColors.Bg else if (enabled) FrameColors.Amber else FrameColors.Muted,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(8.dp))
        Column {
            Text(
                title,
                color = fg,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp,
                maxLines = 1
            )
            Text(
                subtitle,
                color = subColor,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ScenePreviewCard(
    label: String,
    bitmap: Bitmap?,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(56.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) accent.copy(alpha = 0.16f) else FrameColors.SurfaceHigh)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) accent else FrameColors.Border,
                shape = RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onClick)
            .padding(2.dp)
    ) {
        if (bitmap != null && !bitmap.isRecycled) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = label,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(6.dp))
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .background(FrameColors.Bg, RoundedCornerShape(6.dp))
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            label,
            color = if (selected) accent else FrameColors.Cream,
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1
        )
    }
}
