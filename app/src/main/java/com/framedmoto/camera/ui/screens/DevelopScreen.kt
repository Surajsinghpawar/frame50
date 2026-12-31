package com.framedmoto.camera.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.HdrPlus
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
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
import com.framedmoto.camera.data.DateStampStyle
import com.framedmoto.camera.data.EditRecipe
import com.framedmoto.camera.data.FilmLook
import com.framedmoto.camera.data.FrameStyle
import com.framedmoto.camera.data.PhotoRepository
import com.framedmoto.camera.data.PortraitLighting
import com.framedmoto.camera.data.SceneAnalysis
import com.framedmoto.camera.data.SceneTag
import com.framedmoto.camera.editor.AiProGradeEngine
import com.framedmoto.camera.editor.BlinkFixEngine
import com.framedmoto.camera.editor.CubeLutEngine
import com.framedmoto.camera.editor.DepthPortraitPipeline
import com.framedmoto.camera.editor.FilmLabEngine
import com.framedmoto.camera.editor.FilmPresets
import com.framedmoto.camera.editor.FilmShaderRenderer
import com.framedmoto.camera.editor.NeuralEnhanceEngine
import com.framedmoto.camera.editor.OpenCvMergeEngine
import com.framedmoto.camera.editor.PortraitBlurEngine
import com.framedmoto.camera.editor.SceneEnhanceEngine
import com.framedmoto.camera.editor.SuperResEngine
import com.framedmoto.camera.ui.components.BeforeAfterSlider
import com.framedmoto.camera.ui.components.CalibrationPanel
import com.framedmoto.camera.ui.components.CloudConsentDialog
import com.framedmoto.camera.ui.components.DepthPortraitSheet
import com.framedmoto.camera.ui.components.ColorGradingWheelsPanel
import com.framedmoto.camera.ui.components.HistogramData
import com.framedmoto.camera.ui.components.HslMixerPanel
import com.framedmoto.camera.ui.components.LiveHistogramCard
import com.framedmoto.camera.ui.components.ProAnalyzer
import com.framedmoto.camera.ui.components.ToneCurvesPanel
import com.framedmoto.camera.ui.theme.FrameColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.abs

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
    onCopyRecipe: (EditRecipe) -> Unit = {},
    customLooks: List<FilmLook> = emptyList(),
    onSaveCustomLook: (String, EditRecipe) -> Unit = { _, _ -> },
    onDeleteCustomLook: (String) -> Unit = {},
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
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showLabHistogram by remember { mutableStateOf(false) }
    var showLabPeaking by remember { mutableStateOf(false) }
    var labHistogram by remember { mutableStateOf<HistogramData?>(null) }
    var labPeaking by remember { mutableStateOf<Bitmap?>(null) }
    var activeCubeLut by remember { mutableStateOf<CubeLutEngine.CubeLut?>(null) }
    var cubeLutStrength by remember { mutableFloatStateOf(0.60f) }
    val activeLutStripBitmap = remember(activeCubeLut) {
        activeCubeLut?.let { CubeLutEngine.to2dStripBitmap(it) }
    }

    val lutPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull()
            }
            if (text == null) {
                Toast.makeText(context, "Could not read .cube file", Toast.LENGTH_SHORT).show()
                return@launch
            }
            CubeLutEngine.parse(text, uri.lastPathSegment?.substringAfterLast('/') ?: "Custom LUT")
                .onSuccess { lut ->
                    activeCubeLut = lut
                    Toast.makeText(context, "Loaded LUT: ${lut.title} (${lut.size}³)", Toast.LENGTH_SHORT).show()
                }
                .onFailure { err ->
                    Toast.makeText(context, "Invalid .cube LUT: ${err.message}", Toast.LENGTH_LONG).show()
                }
        }
    }

    var isProcessingStudio by remember { mutableStateOf(false) }
    var studioLabel by remember { mutableStateOf("") }
    var studioProgress by remember { mutableFloatStateOf(-1f) }
    var sharpenStrength by remember { mutableFloatStateOf(0.48f) }
    var autoExposureColor by remember { mutableStateOf(true) }
    var portraitBlurStrength by remember { mutableFloatStateOf(0.65f) }
    var portraitLighting by remember { mutableStateOf(PortraitLighting.NATURAL) }
    var neuralStrength by remember { mutableFloatStateOf(0.70f) }
    var showCloudConsentDialog by remember { mutableStateOf(false) }
    var showDepthPortraitSheet by remember { mutableStateOf(false) }

    var sceneAnalysis by remember(record.id) { mutableStateOf<SceneAnalysis?>(null) }
    var rawStats by remember(record.id) { mutableStateOf<SceneEnhanceEngine.RawStats?>(null) }
    var selectedSceneTags by remember(record.id) { mutableStateOf<List<SceneTag>>(emptyList()) }
    var sceneStrength by remember(record.id) { mutableFloatStateOf(if (autoSceneEnhanceEnabled) 0.60f else 0f) }
    var isAnalyzingScene by remember(record.id) { mutableStateOf(false) }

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
        if (nextTags == selectedSceneTags && abs(nextStrength - sceneStrength) < 0.005f) return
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

    val originalVersion = File(record.originalPath).lastModified()
    var aiSubjectMask by remember(record.id, originalVersion) { mutableStateOf<PortraitBlurEngine.SubjectMask?>(null) }
    var sourceBitmap by remember(record.id, originalVersion) { mutableStateOf<Bitmap?>(null) }
    var previewBitmap by remember(record.id, originalVersion) { mutableStateOf<Bitmap?>(null) }
    var isRendering by remember { mutableStateOf(false) }

    LaunchedEffect(record.id, originalVersion) {
        sourceBitmap = withContext(Dispatchers.IO) {
            repository.loadScaledBitmap(record.originalPath, maxEdge = 1120)
        }
    }

    LaunchedEffect(sourceBitmap) {
        val src = sourceBitmap ?: return@LaunchedEffect
        isAnalyzingScene = true
        val stats = withContext(Dispatchers.Default) { SceneEnhanceEngine.computeImageStats(src, record.specs.iso) }
        val analysis = SceneEnhanceEngine.analyze(src, record.specs)
        val mask = runCatching { PortraitBlurEngine.computeSubjectMask(src) }.getOrNull()
        rawStats = stats
        sceneAnalysis = analysis
        selectedSceneTags = analysis.tags
        aiSubjectMask = mask
        isAnalyzingScene = false
    }

    val useGpuLutPreview = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
        !splitCompareEnabled &&
        activeLutStripBitmap != null &&
        activeCubeLut != null &&
        !showLabHistogram &&
        !showLabPeaking &&
        recipe.aspectCrop == null &&
        recipe.isDefaultEdits &&
        (activeTab != LabTab.SCENE || sceneStrength <= 0.01f)
    val useGpuLivePreview = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
        !splitCompareEnabled &&
        activeTab != LabTab.SCENE &&
        activeCubeLut == null &&
        !showLabHistogram &&
        !showLabPeaking &&
        recipe.aspectCrop == null &&
        FilmShaderRenderer.canUseGpuPreview(recipe)

    LaunchedEffect(sourceBitmap, recipe, sceneAnalysis, aiSubjectMask, selectedSceneTags, sceneStrength, activeTab, activeCubeLut, cubeLutStrength, useGpuLivePreview, useGpuLutPreview) {
        val src = sourceBitmap ?: return@LaunchedEffect
        if (useGpuLivePreview || useGpuLutPreview) {
            // Instant 60 fps zero-copy AGSL GPU RenderEffect preview (film look OR 3D .cube LUT)!
            previewBitmap = src
            isRendering = false
            return@LaunchedEffect
        }
        delay(35L)
        isRendering = true
        val lut = activeCubeLut
        val lutMix = cubeLutStrength
        val mask = aiSubjectMask
        val rendered = withContext(Dispatchers.Default) {
            val base = if (activeTab == LabTab.SCENE && sceneAnalysis != null && sceneStrength > 0.01f) {
                val p = SceneEnhanceEngine.computeAdaptiveParams(sceneAnalysis!!, selectedSceneTags, sceneStrength)
                SceneEnhanceEngine.applyAdaptiveEnhance(src, p)
            } else {
                src
            }
            val popped = if (recipe.subjectPop >= 0.02f) {
                AiProGradeEngine.applySubjectPop(base, recipe.subjectPop, mask)
            } else base
            val filmOut = FilmLabEngine.render(popped, recipe, record.specs, isPreview = true)
            if (popped !== base && popped !== filmOut) popped.recycle()
            if (base !== src && filmOut !== base) base.recycle()
            if (lut != null && lutMix > 0.01f) {
                val lutOut = CubeLutEngine.apply(filmOut, lut, lutMix)
                if (filmOut !== src && filmOut !== lutOut) filmOut.recycle()
                lutOut
            } else filmOut
        }
        previewBitmap = rendered
        if (showLabHistogram || showLabPeaking) {
            val hNeed = showLabHistogram
            val pNeed = showLabPeaking
            val (hData, pBmp) = withContext(Dispatchers.Default) {
                val h = if (hNeed) ProAnalyzer.computeHistogram(rendered) else null
                val p = if (pNeed) ProAnalyzer.computeFocusPeakingOverlay(rendered) else null
                h to p
            }
            labHistogram = hData
            labPeaking = pBmp
        }
        isRendering = false
    }

    LaunchedEffect(showLabHistogram, showLabPeaking, previewBitmap) {
        val bmp = previewBitmap ?: return@LaunchedEffect
        if (!showLabHistogram) labHistogram = null
        if (!showLabPeaking) labPeaking = null
        if (showLabHistogram || showLabPeaking) {
            val hNeed = showLabHistogram
            val pNeed = showLabPeaking
            val (hData, pBmp) = withContext(Dispatchers.Default) {
                val h = if (hNeed) ProAnalyzer.computeHistogram(bmp) else null
                val p = if (pNeed) ProAnalyzer.computeFocusPeakingOverlay(bmp) else null
                h to p
            }
            labHistogram = hData
            labPeaking = pBmp
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FrameColors.Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        DevelopTopBar(
            record = record,
            onBack = onBack,
            onOpenBurstPicker = onOpenBurstPicker,
            onSaveRecipe = { onSaveRecipe(recipe) },
            onShare = {
                scope.launch {
                    val intent = repository.createShareIntent(record, recipe)
                    if (intent != null) {
                        context.startActivity(Intent.createChooser(intent, "Share Frame50"))
                    }
                }
            },
            onDelete = { showDeleteConfirm = true }
        )

        if (showDeleteConfirm) {
            AlertDialog(
                onDismissRequest = { showDeleteConfirm = false },
                containerColor = FrameColors.Surface,
                title = {
                    Text(
                        "Delete this photo?",
                        color = FrameColors.Cream,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Text(
                        "Removes this original and its saved recipe from Frame50's Contact Sheet. Already exported copies in Pictures/Frame50 stay safe.",
                        color = FrameColors.Muted,
                        fontSize = 13.sp
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        showDeleteConfirm = false
                        onDelete()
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

        DevelopPreviewArea(
            sourceBitmap = sourceBitmap,
            previewBitmap = previewBitmap,
            splitCompareEnabled = splitCompareEnabled,
            gpuRecipe = if (useGpuLivePreview) recipe else null,
            gpuLutStrip = if (useGpuLutPreview) activeLutStripBitmap else null,
            gpuLutSize = activeCubeLut?.size ?: 0,
            gpuLutStrength = cubeLutStrength,
            isRendering = isRendering,
            isProcessingStudio = isProcessingStudio,
            studioLabel = studioLabel,
            studioProgress = studioProgress,
            showHistogram = showLabHistogram,
            histogramData = labHistogram,
            showPeaking = showLabPeaking,
            peakingBitmap = labPeaking,
            onToggleHistogram = { showLabHistogram = !showLabHistogram },
            onTogglePeaking = { showLabPeaking = !showLabPeaking },
            onToggleSplit = { splitCompareEnabled = !splitCompareEnabled },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
        )

        val historyHint = when {
            recordHistoryLabel.isNotEmpty() -> recordHistoryLabel
            undoStack.isNotEmpty() -> "${undoStack.size}"
            record.rawDngPath != null -> "DNG"
            else -> ""
        }
        DevelopActionStrip(
            canUndo = (undoStack.isNotEmpty() || canUndoRecord) && !isProcessingStudio,
            canRedo = (redoStack.isNotEmpty() || canRedoRecord) && !isProcessingStudio,
            isProcessingStudio = isProcessingStudio,
            isExporting = isExporting,
            historyHint = historyHint,
            highlightHint = recordHistoryLabel.isNotEmpty(),
            onUndo = ::performUndo,
            onRedo = ::performRedo,
            onReset = ::performReset,
            onCopyLook = { onCopyRecipe(recipe) },
            onExport = {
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
        )

        val panelHeight by animateDpAsState(
            targetValue = when (activeTab) {
                LabTab.STUDIO -> 410.dp
                LabTab.SCENE -> 348.dp
                LabTab.COLOR -> 304.dp
                LabTab.LOOKS -> 248.dp
                LabTab.EFFECTS -> 248.dp
                LabTab.FRAME -> 238.dp
                else -> 228.dp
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
            LabTabBar(activeTab = activeTab, recipe = recipe, onSelect = { activeTab = it })

            when (activeTab) {
                LabTab.SCENE -> SceneTabPanel(
                    record = record,
                    sourceBitmap = sourceBitmap,
                    recipe = recipe,
                    sceneAnalysis = sceneAnalysis,
                    rawStats = rawStats,
                    hasSubjectMask = aiSubjectMask != null,
                    selectedSceneTags = selectedSceneTags,
                    sceneStrength = sceneStrength,
                    isAnalyzingScene = isAnalyzingScene,
                    isProcessingStudio = isProcessingStudio,
                    splitCompareEnabled = splitCompareEnabled,
                    repository = repository,
                    context = context,
                    scope = scope,
                    onToggleSplit = { splitCompareEnabled = !splitCompareEnabled },
                    onReset = ::performReset,
                    onApplySceneDiscrete = ::applySceneDiscrete,
                    onApplyProGrade = { gradeRecipe ->
                        // Copy AI grade directly into non-destructive recipe & zero double-stacking sceneStrength
                        undoStack = (undoStack + currentSnapshot()).takeLast(40)
                        redoStack = emptyList()
                        recipe = gradeRecipe
                        sceneStrength = 0f
                    },
                    activeCubeLut = activeCubeLut,
                    cubeLutStrength = cubeLutStrength,
                    onSelectBundledLut = { lut, strength ->
                        activeCubeLut = lut
                        cubeLutStrength = strength
                    },
                    onLutStrengthChange = { cubeLutStrength = it },
                    onUpdateProGradeLive = { gradeRecipe ->
                        if (dragStartSnapshot == null) dragStartSnapshot = currentSnapshot()
                        recipe = gradeRecipe
                        sceneStrength = 0f
                    },
                    onSubjectPopLive = { pop -> applySliderLive(recipe.copy(subjectPop = pop)) },
                    onSceneStrengthLive = ::applySceneStrengthLive,
                    onCommitSliderDrag = ::commitSliderDrag,
                    onStudioState = { busy, lbl, prog ->
                        isProcessingStudio = busy
                        studioLabel = lbl
                        studioProgress = prog
                    },
                    onDerivedRecordCreated = onDerivedRecordCreated
                )

                LabTab.LOOKS -> LooksTabPanel(
                    record = record,
                    sourceBitmap = sourceBitmap,
                    recipe = recipe,
                    customLooks = customLooks,
                    onSaveCustomLook = onSaveCustomLook,
                    onDeleteCustomLook = onDeleteCustomLook,
                    activeCubeLut = activeCubeLut,
                    cubeLutStrength = cubeLutStrength,
                    onSelectLook = ::applyRecipeDiscrete,
                    onLookStrengthLive = ::applySliderLive,
                    onCommitLookStrength = ::commitSliderDrag,
                    onImportCubeLut = { lutPickerLauncher.launch(arrayOf("*/*")) },
                    onLutStrengthChange = { cubeLutStrength = it },
                    onClearLut = { activeCubeLut = null },
                    onBakeLutCopy = {
                        val lut = activeCubeLut ?: return@LooksTabPanel
                        scope.launch {
                            isProcessingStudio = true
                            studioLabel = "Applying ${lut.title} LUT…"
                            studioProgress = -1f
                            var src: Bitmap? = null
                            var baked: Bitmap? = null
                            try {
                                src = withContext(Dispatchers.IO) { repository.loadScaledBitmap(record.originalPath, maxEdge = 2800) }
                                if (src != null) {
                                    baked = CubeLutEngine.apply(src, lut, cubeLutStrength)
                                    val newRec = repository.saveDerivedEditAsNewRecord(record, baked, "LUT")
                                    onDerivedRecordCreated(newRec, "Saved ${lut.title} LUT copy")
                                    activeCubeLut = null
                                }
                            } catch (t: Throwable) {
                                Toast.makeText(context, "LUT export failed: ${t.message}", Toast.LENGTH_SHORT).show()
                            } finally {
                                src?.recycle()
                                baked?.recycle()
                                isProcessingStudio = false
                            }
                        }
                    }
                )

                LabTab.LIGHT -> LightTabPanel(
                    recipe = recipe,
                    onLive = ::applySliderLive,
                    onCommit = ::commitSliderDrag
                )

                LabTab.COLOR -> ColorTabPanel(
                    recipe = recipe,
                    onLive = ::applySliderLive,
                    onCommit = ::commitSliderDrag,
                    onToggleMono = { applyRecipeDiscrete(recipe.copy(isMonochrome = !recipe.isMonochrome)) }
                )

                LabTab.EFFECTS -> EffectsTabPanel(
                    recipe = recipe,
                    onLive = ::applySliderLive,
                    onCommit = ::commitSliderDrag
                )

                LabTab.FRAME -> FrameTabPanel(
                    record = record,
                    recipe = recipe,
                    onChange = ::applyRecipeDiscrete
                )

                LabTab.STUDIO -> StudioTabPanel(
                    record = record,
                    repository = repository,
                    context = context,
                    scope = scope,
                    isProcessingStudio = isProcessingStudio,
                    sharpenStrength = sharpenStrength,
                    autoExposureColor = autoExposureColor,
                    portraitBlurStrength = portraitBlurStrength,
                    portraitLighting = portraitLighting,
                    neuralStrength = neuralStrength,
                    cloudAiEditEnabled = cloudAiEditEnabled,
                    onSharpenChange = { sharpenStrength = it },
                    onToggleAutoExposure = { autoExposureColor = !autoExposureColor },
                    onPortraitBlurChange = { portraitBlurStrength = it },
                    onSelectPortraitLighting = { portraitLighting = it },
                    onNeuralStrengthChange = { neuralStrength = it },
                    onMergeTopFrames = onMergeTopFrames,
                    onOpenSettings = onOpenSettings,
                    onRequestCloudConsent = { showCloudConsentDialog = true },
                    onOpenDepthStudio = { showDepthPortraitSheet = true },
                    onStudioState = { busy, lbl, prog ->
                        isProcessingStudio = busy
                        studioLabel = lbl
                        studioProgress = prog
                    },
                    onDerivedRecordCreated = onDerivedRecordCreated
                )
            }
        }
    }

    if (showDepthPortraitSheet && sourceBitmap != null) {
        DepthPortraitSheet(
            sourceBitmap = sourceBitmap!!,
            initialFStop = 2.0f,
            onDismiss = { showDepthPortraitSheet = false },
            onSave = { bmp, fVal ->
                showDepthPortraitSheet = false
                scope.launch {
                    isProcessingStudio = true
                    studioLabel = "Saving Depth Portrait…"
                    studioProgress = -1f
                    try {
                        val tag = "DEPTH-f${String.format(java.util.Locale.US, "%.1f", fVal)}"
                        val newRec = repository.saveDerivedEditAsNewRecord(record, bmp, tag)
                        onDerivedRecordCreated(newRec, "Saved Depth Portrait ($tag)")
                    } finally {
                        bmp.recycle()
                        isProcessingStudio = false
                    }
                }
            }
        )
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
                                Toast.makeText(context, err.message ?: "Cloud AI edit failed", Toast.LENGTH_LONG).show()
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
private fun DevelopTopBar(
    record: CapturedPhotoRecord,
    onBack: () -> Unit,
    onOpenBurstPicker: () -> Unit,
    onSaveRecipe: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(FrameColors.Surface)
                .border(1.dp, FrameColors.Border, RoundedCornerShape(12.dp))
                .padding(horizontal = 6.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = FrameColors.Cream, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(4.dp))
            Text(
                "FILM LAB",
                color = FrameColors.Cream,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp,
                modifier = Modifier.weight(1f)
            )
            if (record.burstFrames.size > 1) {
                Text(
                    "TOP ${record.burstFrames.size}",
                    color = FrameColors.Amber,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(FrameColors.Amber.copy(alpha = 0.16f))
                        .border(1.dp, FrameColors.Amber.copy(alpha = 0.55f), CircleShape)
                        .clickable(onClick = onOpenBurstPicker)
                        .padding(horizontal = 9.dp, vertical = 6.dp)
                )
                Spacer(Modifier.width(6.dp))
            }
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(FrameColors.Mint)
                    .clickable(onClick = onSaveRecipe),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Check, contentDescription = "Save Recipe", tint = FrameColors.Bg, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(FrameColors.SurfaceHigh)
                    .border(1.dp, FrameColors.Border, CircleShape)
                    .clickable(onClick = onShare),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Share, contentDescription = "Share", tint = FrameColors.Cream, modifier = Modifier.size(17.dp))
            }
            Spacer(Modifier.width(10.dp))
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(FrameColors.Danger.copy(alpha = 0.12f))
                    .border(1.dp, FrameColors.Danger.copy(alpha = 0.55f), CircleShape)
                    .clickable(onClick = onDelete),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = FrameColors.Danger, modifier = Modifier.size(18.dp))
            }
        }
        Text(
            record.specs.compactSpecLine,
            color = FrameColors.Muted,
            fontSize = 9.5.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            modifier = Modifier
                .fillMaxWidth()
                .clip(CircleShape)
                .background(FrameColors.Surface.copy(alpha = 0.85f))
                .border(0.7.dp, FrameColors.Border, CircleShape)
                .padding(horizontal = 10.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun DevelopPreviewArea(
    sourceBitmap: Bitmap?,
    previewBitmap: Bitmap?,
    splitCompareEnabled: Boolean,
    gpuRecipe: EditRecipe? = null,
    gpuLutStrip: Bitmap? = null,
    gpuLutSize: Int = 0,
    gpuLutStrength: Float = 0.60f,
    isRendering: Boolean,
    isProcessingStudio: Boolean,
    studioLabel: String,
    studioProgress: Float,
    showHistogram: Boolean = false,
    histogramData: HistogramData? = null,
    showPeaking: Boolean = false,
    peakingBitmap: Bitmap? = null,
    onToggleHistogram: () -> Unit = {},
    onTogglePeaking: () -> Unit = {},
    onToggleSplit: () -> Unit,
    modifier: Modifier = Modifier
) {
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    val origKey = sourceBitmap?.hashCode() ?: 0
    LaunchedEffect(origKey) {
        zoomScale = 1f; panX = 0f; panY = 0f
    }

    Box(modifier = modifier.clipToBounds(), contentAlignment = Alignment.Center) {
        val orig = sourceBitmap
        val edited = previewBitmap ?: sourceBitmap
        if (orig != null && edited != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (zoomScale > 1.2f) {
                                    zoomScale = 1f; panX = 0f; panY = 0f
                                } else {
                                    zoomScale = 2.5f
                                }
                            }
                        )
                    }
                    .pointerInput(splitCompareEnabled) {
                        awaitEachGesture {
                            do {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.count { it.pressed }
                                if (pressed >= 2) {
                                    val z = event.calculateZoom()
                                    val pan = event.calculatePan()
                                    val nextScale = (zoomScale * z).coerceIn(1f, 5f)
                                    zoomScale = nextScale
                                    if (nextScale > 1.02f) {
                                        val maxPanX = size.width * (nextScale - 1f) * 0.5f
                                        val maxPanY = size.height * (nextScale - 1f) * 0.5f
                                        panX = (panX + pan.x).coerceIn(-maxPanX, maxPanX)
                                        panY = (panY + pan.y).coerceIn(-maxPanY, maxPanY)
                                    } else {
                                        panX = 0f; panY = 0f
                                    }
                                    event.changes.forEach { it.consume() }
                                } else if (!splitCompareEnabled && pressed == 1 && zoomScale > 1.05f) {
                                    val pan = event.calculatePan()
                                    val maxPanX = size.width * (zoomScale - 1f) * 0.5f
                                    val maxPanY = size.height * (zoomScale - 1f) * 0.5f
                                    if (abs(pan.x) > 0.5f || abs(pan.y) > 0.5f) {
                                        panX = (panX + pan.x).coerceIn(-maxPanX, maxPanX)
                                        panY = (panY + pan.y).coerceIn(-maxPanY, maxPanY)
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }
                    .graphicsLayer {
                        scaleX = zoomScale
                        scaleY = zoomScale
                        translationX = panX
                        translationY = panY
                        renderEffect = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                            when {
                                gpuLutStrip != null && gpuLutSize >= 2 -> runCatching {
                                    FilmShaderRenderer.buildLutRenderEffect(gpuLutStrip, gpuLutSize, gpuLutStrength).asComposeRenderEffect()
                                }.getOrNull()
                                gpuRecipe != null -> runCatching {
                                    FilmShaderRenderer.buildRenderEffect(gpuRecipe, size.width, size.height).asComposeRenderEffect()
                                }.getOrNull()
                                else -> null
                            }
                        } else null
                    }
            ) {
                BeforeAfterSlider(
                    originalBitmap = orig,
                    editedBitmap = edited,
                    splitEnabled = splitCompareEnabled,
                    modifier = Modifier.fillMaxSize()
                )
                if (showPeaking) {
                    peakingBitmap?.let { peak ->
                        Image(
                            bitmap = peak.asImageBitmap(),
                            contentDescription = "Focus peaking",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        } else {
            CircularProgressIndicator(color = FrameColors.Amber)
        }

        if (zoomScale > 1.05f) {
            Text(
                String.format(Locale.US, "%.1f× · RESET", zoomScale),
                color = FrameColors.Bg,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(FrameColors.Amber)
                    .clickable { zoomScale = 1f; panX = 0f; panY = 0f }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "HIST",
                color = if (showHistogram) FrameColors.Bg else FrameColors.Cream,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (showHistogram) FrameColors.Amber else FrameColors.OverlayDark.copy(alpha = 0.82f))
                    .border(1.dp, if (showHistogram) FrameColors.Amber else FrameColors.Border, CircleShape)
                    .clickable(onClick = onToggleHistogram)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
            Text(
                "PEAK",
                color = if (showPeaking) FrameColors.Bg else FrameColors.Cream,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (showPeaking) FrameColors.Mint else FrameColors.OverlayDark.copy(alpha = 0.82f))
                    .border(1.dp, if (showPeaking) FrameColors.Mint else FrameColors.Border, CircleShape)
                    .clickable(onClick = onTogglePeaking)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }

        if (showHistogram && histogramData != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 8.dp, top = if (zoomScale > 1.05f) 38.dp else 8.dp)
            ) {
                LiveHistogramCard(data = histogramData)
            }
        }

        if (isRendering) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .background(FrameColors.OverlayDark, RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(color = FrameColors.Amber, strokeWidth = 2.dp, modifier = Modifier.size(12.dp))
                Spacer(Modifier.width(5.dp))
                Text("RENDERING", color = FrameColors.Amber, fontSize = 8.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp)
                .clip(CircleShape)
                .background(FrameColors.OverlayDark.copy(alpha = 0.90f))
                .border(1.dp, FrameColors.Border, CircleShape)
                .clickable(onClick = onToggleSplit)
                .padding(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "BEFORE",
                color = if (!splitCompareEnabled) FrameColors.Muted else FrameColors.Bg,
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (splitCompareEnabled) FrameColors.Amber else Color.Transparent)
                    .padding(horizontal = 9.dp, vertical = 3.dp)
            )
            Text(
                "AFTER",
                color = if (!splitCompareEnabled) FrameColors.Bg else FrameColors.Muted,
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (!splitCompareEnabled) FrameColors.Amber else Color.Transparent)
                    .padding(horizontal = 9.dp, vertical = 3.dp)
            )
        }

        if (isProcessingStudio) {
            Box(
                modifier = Modifier.fillMaxSize().background(FrameColors.Bg.copy(alpha = 0.72f)),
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
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp))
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
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp))
                        )
                        Spacer(Modifier.height(6.dp))
                        Text("ON-DEVICE · SAVES NEW FILE", color = FrameColors.Muted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }
}

@Composable
private fun DevelopActionStrip(
    canUndo: Boolean,
    canRedo: Boolean,
    isProcessingStudio: Boolean,
    isExporting: Boolean,
    historyHint: String,
    highlightHint: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onReset: () -> Unit,
    onCopyLook: () -> Unit,
    onExport: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (canUndo) FrameColors.SurfaceHigh else FrameColors.Bg)
                    .border(1.dp, if (canUndo) FrameColors.Amber.copy(alpha = 0.7f) else FrameColors.Border, RoundedCornerShape(10.dp))
                    .clickable(enabled = canUndo, onClick = onUndo)
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.Undo,
                    contentDescription = "Undo",
                    tint = if (canUndo) FrameColors.Amber else FrameColors.Muted.copy(alpha = 0.35f),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(3.dp))
                Text(
                    "UNDO",
                    color = if (canUndo) FrameColors.Cream else FrameColors.Muted.copy(alpha = 0.35f),
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (canRedo) FrameColors.SurfaceHigh else FrameColors.Bg)
                    .border(1.dp, if (canRedo) FrameColors.Mint.copy(alpha = 0.7f) else FrameColors.Border, RoundedCornerShape(10.dp))
                    .clickable(enabled = canRedo, onClick = onRedo)
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.Redo,
                    contentDescription = "Redo",
                    tint = if (canRedo) FrameColors.Mint else FrameColors.Muted.copy(alpha = 0.35f),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(3.dp))
                Text(
                    "REDO",
                    color = if (canRedo) FrameColors.Cream else FrameColors.Muted.copy(alpha = 0.35f),
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
            }
            IconButton(onClick = onReset, enabled = !isProcessingStudio, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Rounded.RestartAlt, contentDescription = "Reset edits", tint = FrameColors.Muted, modifier = Modifier.size(17.dp))
            }
            Text(
                "COPY",
                color = FrameColors.Mint,
                fontSize = 8.5.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(FrameColors.Mint.copy(alpha = 0.14f))
                    .border(0.8.dp, FrameColors.Mint.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                    .clickable(enabled = !isProcessingStudio, onClick = onCopyLook)
                    .padding(horizontal = 7.dp, vertical = 4.dp)
            )
            if (historyHint.isNotEmpty()) {
                Text(
                    historyHint,
                    color = if (highlightHint) FrameColors.Mint else FrameColors.Muted,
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
                .clickable(enabled = !isExporting, onClick = onExport)
                .padding(horizontal = 13.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isExporting) {
                CircularProgressIndicator(color = FrameColors.Bg, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
            } else {
                Icon(Icons.Rounded.Download, contentDescription = null, tint = FrameColors.Bg, modifier = Modifier.size(15.dp))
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
}

@Composable
private fun LabTabBar(activeTab: LabTab, recipe: EditRecipe, onSelect: (LabTab) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        LabTab.entries.forEach { tab ->
            val selected = tab == activeTab
            val hasEdits = when (tab) {
                LabTab.LOOKS -> recipe.lookId != "natural"
                LabTab.LIGHT -> recipe.hasLightEdits
                LabTab.COLOR -> recipe.hasColorEdits
                LabTab.EFFECTS -> recipe.hasEffectEdits
                LabTab.FRAME -> recipe.hasFrameEdits
                else -> false
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) FrameColors.SurfaceHigh else Color.Transparent)
                    .clickable { onSelect(tab) }
                    .padding(horizontal = 7.dp, vertical = 5.dp)
            ) {
                Text(
                    tab.label.uppercase(),
                    color = if (selected) FrameColors.Amber else FrameColors.Muted,
                    fontSize = 10.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    letterSpacing = 0.4.sp,
                    maxLines = 1
                )
                Spacer(Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .size(if (hasEdits) 4.dp else 0.dp)
                        .clip(CircleShape)
                        .background(if (hasEdits) FrameColors.Amber else Color.Transparent)
                )
            }
        }
    }
}

@Composable
private fun SceneTabPanel(
    record: CapturedPhotoRecord,
    sourceBitmap: Bitmap?,
    recipe: EditRecipe,
    sceneAnalysis: SceneAnalysis?,
    rawStats: SceneEnhanceEngine.RawStats?,
    hasSubjectMask: Boolean,
    selectedSceneTags: List<SceneTag>,
    sceneStrength: Float,
    isAnalyzingScene: Boolean,
    isProcessingStudio: Boolean,
    splitCompareEnabled: Boolean,
    repository: PhotoRepository,
    context: Context,
    scope: CoroutineScope,
    onToggleSplit: () -> Unit,
    onReset: () -> Unit,
    onApplySceneDiscrete: (List<SceneTag>, Float) -> Unit,
    onApplyProGrade: (EditRecipe) -> Unit,
    onUpdateProGradeLive: (EditRecipe) -> Unit,
    onSubjectPopLive: (Float) -> Unit,
    onSceneStrengthLive: (Float) -> Unit,
    onCommitSliderDrag: () -> Unit,
    onStudioState: (Boolean, String, Float) -> Unit,
    onDerivedRecordCreated: (CapturedPhotoRecord, String) -> Unit,
    activeCubeLut: CubeLutEngine.CubeLut? = null,
    cubeLutStrength: Float = 0.60f,
    onSelectBundledLut: (CubeLutEngine.CubeLut?, Float) -> Unit = { _, _ -> },
    onLutStrengthChange: (Float) -> Unit = {}
) {
    var aiGradeStrength by remember(record.id) { mutableFloatStateOf(0.85f) }
    val aiGrades = remember(sceneAnalysis, rawStats, selectedSceneTags, aiGradeStrength, recipe.frameStyle, recipe.showDateStamp, recipe.aspectCrop, recipe.seed) {
        val an = sceneAnalysis ?: return@remember emptyList()
        val st = rawStats ?: return@remember emptyList()
        val activeAnalysis = an.copy(tags = if (selectedSceneTags.isNotEmpty()) selectedSceneTags else an.tags)
        AiProGradeEngine.generateGrades(activeAnalysis, st, recipe, strength = aiGradeStrength)
    }
    var aiGradeThumbs by remember(record.id, sceneAnalysis, selectedSceneTags) { mutableStateOf<Map<String, Bitmap>>(emptyMap()) }
    LaunchedEffect(sourceBitmap, sceneAnalysis, rawStats, selectedSceneTags) {
        val src = sourceBitmap ?: return@LaunchedEffect
        val an = sceneAnalysis ?: return@LaunchedEffect
        val st = rawStats ?: return@LaunchedEffect
        val activeAnalysis = an.copy(tags = if (selectedSceneTags.isNotEmpty()) selectedSceneTags else an.tags)
        val previewGrades = AiProGradeEngine.generateGrades(activeAnalysis, st, recipe, strength = 0.85f)
        val generated = withContext(Dispatchers.Default) {
            val maxE = 210
            val scale = minOf(1f, maxE.toFloat() / maxOf(src.width, src.height))
            val mini = Bitmap.createScaledBitmap(
                src,
                (src.width * scale).toInt().coerceAtLeast(1),
                (src.height * scale).toInt().coerceAtLeast(1),
                true
            )
            try {
                val map = linkedMapOf<String, Bitmap>()
                val miniSpecs = record.specs
                previewGrades.forEach { g ->
                    val r = g.recipe.copy(frameStyle = FrameStyle.PLAIN, showDateStamp = false, aspectCrop = null)
                    map[g.style.name] = FilmLabEngine.render(mini, r, miniSpecs, isPreview = true)
                }
                map
            } finally {
                if (!mini.isRecycled) mini.recycle()
            }
        }
        val old = aiGradeThumbs
        aiGradeThumbs = generated
        old.values.distinct().forEach { if (!it.isRecycled && it !in generated.values) it.recycle() }
    }
    DisposableEffect(record.id, "aiGrades") {
        onDispose {
            aiGradeThumbs.values.distinct().forEach { if (!it.isRecycled) it.recycle() }
        }
    }
    val previewCandidates = remember(sceneAnalysis) {
        val core = listOf(
            SceneTag.PORTRAIT, SceneTag.LANDSCAPE, SceneTag.FOOD, SceneTag.NIGHT,
            SceneTag.SUNSET, SceneTag.BACKLIT, SceneTag.DOCUMENT, SceneTag.CLOSE_UP
        )
        if (sceneAnalysis != null && sceneAnalysis.tags.isNotEmpty()) {
            (sceneAnalysis.tags + core).distinct()
        } else core
    }
    var sceneThumbs by remember(record.id, sceneAnalysis) { mutableStateOf<Map<String, Bitmap>>(emptyMap()) }
    LaunchedEffect(sourceBitmap, sceneAnalysis) {
        val src = sourceBitmap ?: return@LaunchedEffect
        val an = sceneAnalysis ?: return@LaunchedEffect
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
    DisposableEffect(record.id) {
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
                    else if (sceneAnalysis?.isLowConfidence == true) "LOW CONFIDENCE · GENTLE AUTO"
                    else "DETECTED: ${selectedSceneTags.joinToString(" + ") { it.label.uppercase() }}",
                    color = if (sceneAnalysis?.isLowConfidence == true) FrameColors.Amber else FrameColors.Mint,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                sceneAnalysis?.let { a ->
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
                    .clickable(onClick = onReset)
                    .padding(horizontal = 9.dp, vertical = 5.dp)
            )
        }

        if (aiGrades.isNotEmpty()) {
            val activeGrade = aiGrades.firstOrNull { recipe.lookId == it.recipe.lookId && sceneStrength < 0.02f }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                aiGrades.forEach { grade ->
                    val active = activeGrade?.style == grade.style
                    val thumb = aiGradeThumbs[grade.style.name]
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) FrameColors.Amber.copy(alpha = 0.16f) else FrameColors.Bg)
                            .border(
                                if (active) 1.5.dp else 1.dp,
                                if (active) FrameColors.Amber else FrameColors.Border,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable { onApplyProGrade(grade.recipe) }
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .background(FrameColors.SurfaceHigh)
                        ) {
                            if (thumb != null && !thumb.isRecycled) {
                                Image(
                                    bitmap = thumb.asImageBitmap(),
                                    contentDescription = grade.headline,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Text(
                                grade.style.shortLabel,
                                color = if (active) FrameColors.Bg else FrameColors.Cream,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(4.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (active) FrameColors.Amber else FrameColors.OverlayDark.copy(alpha = 0.82f))
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                        Column(modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
                            Text(
                                grade.headline,
                                color = if (active) FrameColors.Amber else FrameColors.Cream,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                            Text(
                                grade.matchedLookLabel,
                                color = FrameColors.Muted,
                                fontSize = 7.5.sp,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
            if (activeGrade != null) {
                LabSlider(
                    label = "${activeGrade.style.shortLabel} Strength",
                    value = aiGradeStrength,
                    range = 0f..1.0f,
                    onFinished = onCommitSliderDrag
                ) { nextStrength ->
                    aiGradeStrength = nextStrength
                    val an = sceneAnalysis ?: return@LabSlider
                    val st = rawStats ?: return@LabSlider
                    val activeAnalysis = an.copy(tags = if (selectedSceneTags.isNotEmpty()) selectedSceneTags else an.tags)
                    val updated = AiProGradeEngine.generateGrades(activeAnalysis, st, recipe, strength = nextStrength)
                        .firstOrNull { it.style == activeGrade.style }?.recipe
                    if (updated != null) onUpdateProGradeLive(updated)
                }
            }
        }

        if (hasSubjectMask) {
            LabSlider("AI Subject Pop", recipe.subjectPop, 0f..0.85f, onFinished = onCommitSliderDrag, onChange = onSubjectPopLive)
        }

        if (sceneThumbs.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    ScenePreviewCard("Orig", sceneThumbs["ORIG"], sceneStrength < 0.02f, FrameColors.Cream) {
                        onApplySceneDiscrete(selectedSceneTags, 0f)
                    }
                }
                item {
                    val isAuto = sceneAnalysis != null && selectedSceneTags == sceneAnalysis.tags && sceneStrength >= 0.02f
                    ScenePreviewCard("Auto", sceneThumbs["AUTO"], isAuto, FrameColors.Amber) {
                        if (sceneAnalysis != null) {
                            onApplySceneDiscrete(sceneAnalysis.tags, if (sceneStrength < 0.05f) 0.72f else sceneStrength)
                        }
                    }
                }
                items(previewCandidates.take(8)) { tag ->
                    val isActive = selectedSceneTags.size == 1 && selectedSceneTags.first() == tag && sceneStrength >= 0.02f
                    ScenePreviewCard(tag.shortLabel, sceneThumbs[tag.name], isActive, FrameColors.Mint) {
                        onApplySceneDiscrete(listOf(tag), if (sceneStrength < 0.05f) 0.72f else sceneStrength)
                    }
                }
            }
        }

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
                            onApplySceneDiscrete(nextTags, if (sceneStrength < 0.05f) 0.72f else sceneStrength)
                        }
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
        }

        LabSlider("Enhance Strength", sceneStrength, 0f..1.0f, onFinished = onCommitSliderDrag, onChange = onSceneStrengthLive)

        // Bundled CC0 3D .cube LUTs per scene (2-3 primary + 3 alternatives, GPU-accelerated, default 60%)
        val lutPlan = remember(selectedSceneTags) { CubeLutEngine.sceneLutRecommendations(selectedSceneTags) }
        Text(
            "SCENE .CUBE LUTS (GPU · 60% DEFAULT)",
            color = FrameColors.Amber,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                val isOrig = activeCubeLut == null
                Text(
                    "Original",
                    color = if (isOrig) FrameColors.Bg else FrameColors.Cream,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isOrig) FrameColors.Cream else FrameColors.SurfaceHigh)
                        .clickable { onSelectBundledLut(null, 0.60f) }
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                )
            }
            items(lutPlan.primary) { entry ->
                val active = activeCubeLut?.title?.equals(entry.label, ignoreCase = true) == true ||
                    activeCubeLut?.title == entry.assetFile.removeSuffix(".cube")
                Text(
                    "★ ${entry.label}",
                    color = if (active) FrameColors.Bg else FrameColors.Amber,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (active) FrameColors.Amber else FrameColors.SurfaceHigh)
                        .border(0.7.dp, FrameColors.Amber.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                        .clickable {
                            CubeLutEngine.loadFromAssets(context, entry.assetFile).onSuccess { lut ->
                                onSelectBundledLut(lut, 0.60f)
                            }
                        }
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                )
            }
            items(lutPlan.alternatives) { entry ->
                val active = activeCubeLut?.title?.equals(entry.label, ignoreCase = true) == true
                Text(
                    entry.label,
                    color = if (active) FrameColors.Bg else FrameColors.Cream,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (active) FrameColors.Mint else FrameColors.SurfaceHigh)
                        .clickable {
                            CubeLutEngine.loadFromAssets(context, entry.assetFile).onSuccess { lut ->
                                onSelectBundledLut(lut, 0.60f)
                            }
                        }
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                )
            }
        }
        if (activeCubeLut != null) {
            LabSlider("${activeCubeLut.title} LUT", cubeLutStrength, 0f..1.0f, onFinished = {}, onChange = onLutStrengthChange)
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StudioActionButton(
                icon = Icons.Rounded.Compare,
                title = if (splitCompareEnabled) "SLIDER ON" else "BEFORE / AFTER",
                subtitle = "Drag split line",
                enabled = !isProcessingStudio,
                highlight = splitCompareEnabled,
                modifier = Modifier.weight(1f),
                onClick = onToggleSplit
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
                        onStudioState(true, "Saving Auto Scene Enhanced copy…", -1f)
                        var src: Bitmap? = null
                        var out: Bitmap? = null
                        try {
                            src = withContext(Dispatchers.IO) { repository.loadScaledBitmap(record.originalPath, maxEdge = 2800) }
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
                            onStudioState(false, "", -1f)
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun LooksTabPanel(
    record: CapturedPhotoRecord,
    sourceBitmap: Bitmap?,
    recipe: EditRecipe,
    customLooks: List<FilmLook> = emptyList(),
    onSaveCustomLook: (String, EditRecipe) -> Unit = { _, _ -> },
    onDeleteCustomLook: (String) -> Unit = {},
    activeCubeLut: CubeLutEngine.CubeLut?,
    cubeLutStrength: Float,
    onSelectLook: (EditRecipe) -> Unit,
    onLookStrengthLive: (EditRecipe) -> Unit,
    onCommitLookStrength: () -> Unit,
    onImportCubeLut: () -> Unit,
    onLutStrengthChange: (Float) -> Unit,
    onClearLut: () -> Unit,
    onBakeLutCopy: () -> Unit
) {
    val allLooks = remember(customLooks) { FilmPresets.all + customLooks }
    var lookThumbs by remember(record.id, customLooks.size) { mutableStateOf<Map<String, Bitmap>>(emptyMap()) }
    var showStrengthSlider by remember(record.id) { mutableStateOf(true) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var newLookName by remember { mutableStateOf("") }

    LaunchedEffect(sourceBitmap, allLooks) {
        val src = sourceBitmap ?: return@LaunchedEffect
        val generated = withContext(Dispatchers.Default) {
            val maxE = 148
            val scale = minOf(1f, maxE.toFloat() / maxOf(src.width, src.height))
            val mini = Bitmap.createScaledBitmap(
                src,
                (src.width * scale).toInt().coerceAtLeast(1),
                (src.height * scale).toInt().coerceAtLeast(1),
                true
            )
            try {
                val map = linkedMapOf<String, Bitmap>()
                allLooks.forEach { look ->
                    val r = look.recipe.copy(frameStyle = FrameStyle.PLAIN, showDateStamp = false, aspectCrop = null)
                    map[look.id] = FilmLabEngine.render(mini, r, record.specs, isPreview = true)
                }
                map
            } finally {
                if (!mini.isRecycled) mini.recycle()
            }
        }
        val old = lookThumbs
        lookThumbs = generated
        old.values.distinct().forEach { if (!it.isRecycled && it !in generated.values) it.recycle() }
    }
    DisposableEffect(record.id, "lookThumbs") {
        onDispose {
            lookThumbs.values.distinct().forEach { if (!it.isRecycled) it.recycle() }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = FrameColors.Surface,
            title = { Text("Save Custom Look", color = FrameColors.Cream, fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newLookName,
                    onValueChange = { newLookName = it.take(18) },
                    label = { Text("Look Name (e.g. Golden Street)", fontSize = 11.sp) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = FrameColors.Amber,
                        unfocusedBorderColor = FrameColors.Border,
                        focusedTextColor = FrameColors.Cream,
                        unfocusedTextColor = FrameColors.Cream
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val label = newLookName.trim().ifEmpty { "MY LOOK" }
                    onSaveCustomLook(label, recipe)
                    newLookName = ""
                    showSaveDialog = false
                }) {
                    Text("SAVE", color = FrameColors.Amber, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text("CANCEL", color = FrameColors.Muted)
                }
            }
        )
    }

    val activeLook = remember(recipe.lookId, allLooks) { allLooks.firstOrNull { it.id == recipe.lookId } }
    val showLookTune = showStrengthSlider && activeLook != null && activeLook.id != "natural"

    Column(modifier = Modifier.fillMaxSize()) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            item {
                Column(
                    modifier = Modifier
                        .width(74.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(FrameColors.Bg)
                        .border(1.dp, FrameColors.Mint.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                        .clickable { showSaveDialog = true }
                        .padding(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(68.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(FrameColors.Mint.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Save My Look", tint = FrameColors.Mint, modifier = Modifier.size(28.dp))
                    }
                    Spacer(Modifier.height(5.dp))
                    Text("SAVE", color = FrameColors.Mint, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    Text("My Look", color = FrameColors.Muted, fontSize = 8.sp, maxLines = 1)
                }
            }
            item {
                Column(
                    modifier = Modifier
                        .width(76.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (activeCubeLut != null) FrameColors.Amber.copy(alpha = 0.16f) else FrameColors.Bg)
                        .border(1.dp, if (activeCubeLut != null) FrameColors.Amber else FrameColors.Border, RoundedCornerShape(12.dp))
                        .clickable(onClick = onImportCubeLut)
                        .padding(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(68.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(FrameColors.SurfaceHigh),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = "Import .cube LUT", tint = FrameColors.Amber, modifier = Modifier.size(26.dp))
                    }
                    Spacer(Modifier.height(5.dp))
                    Text(".CUBE", color = FrameColors.Amber, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    Text(activeCubeLut?.title?.take(8) ?: "Import", color = FrameColors.Muted, fontSize = 8.sp, maxLines = 1)
                }
            }
            items(allLooks, key = { it.id }) { look ->
                val selected = recipe.lookId == look.id
                val isCustom = look.id.startsWith("custom_")
                val thumb = lookThumbs[look.id]
                Column(
                    modifier = Modifier
                        .width(78.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) FrameColors.SurfaceHigh else FrameColors.Bg)
                        .border(
                            if (selected) 2.dp else 1.dp,
                            if (selected) FrameColors.Amber else if (isCustom) FrameColors.Mint.copy(alpha = 0.5f) else FrameColors.Border,
                            RoundedCornerShape(12.dp)
                        )
                        .clickable {
                            if (selected && look.id != "natural") {
                                showStrengthSlider = !showStrengthSlider
                            } else {
                                showStrengthSlider = true
                                onSelectLook(FilmPresets.scaleRecipe(look, recipe, strength = 1f))
                            }
                        }
                        .padding(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(68.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(look.accentHex).copy(alpha = 0.25f)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (thumb != null && !thumb.isRecycled) {
                            Image(
                                bitmap = thumb.asImageBitmap(),
                                contentDescription = look.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Box(modifier = Modifier.size(28.dp).background(Color(look.accentHex), CircleShape))
                        }
                        if (selected && look.id != "natural") {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.32f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.Tune,
                                    contentDescription = "Tune preset strength",
                                    tint = FrameColors.Cream,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        if (isCustom && selected) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(3.dp)
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(FrameColors.Danger)
                                    .clickable { onDeleteCustomLook(look.id) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Delete custom look", tint = Color.White, modifier = Modifier.size(11.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        look.name,
                        color = if (selected) FrameColors.Amber else FrameColors.Cream,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(look.subtitle, color = FrameColors.Muted, fontSize = 7.5.sp, maxLines = 1)
                }
            }
        }
        if (showLookTune) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "${activeLook.name} ${(recipe.lookStrength * 100).toInt()}%",
                    color = FrameColors.Amber,
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.width(88.dp),
                    maxLines = 1
                )
                Slider(
                    value = recipe.lookStrength,
                    onValueChange = { nextStrength ->
                        onLookStrengthLive(FilmPresets.scaleRecipe(activeLook, recipe, nextStrength))
                    },
                    onValueChangeFinished = onCommitLookStrength,
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = FrameColors.Amber,
                        activeTrackColor = FrameColors.Amber,
                        inactiveTrackColor = FrameColors.SurfaceHigh
                    ),
                    modifier = Modifier.weight(1f)
                )
            }
        }
        if (activeCubeLut != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "${(cubeLutStrength * 100).toInt()}%",
                    color = FrameColors.Amber,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.width(34.dp)
                )
                Slider(
                    value = cubeLutStrength,
                    onValueChange = onLutStrengthChange,
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(thumbColor = FrameColors.Amber, activeTrackColor = FrameColors.Amber),
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "CLEAR",
                    color = FrameColors.Muted,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.clickable(onClick = onClearLut).padding(4.dp)
                )
                Text(
                    "SAVE",
                    color = FrameColors.Bg,
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(FrameColors.Mint)
                        .clickable(onClick = onBakeLutCopy)
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun LightTabPanel(
    recipe: EditRecipe,
    onLive: (EditRecipe) -> Unit,
    onCommit: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        LabSlider("Exposure", recipe.exposure, -1f..1f, onFinished = onCommit) { onLive(recipe.copy(exposure = it)) }
        LabSlider("Contrast", recipe.contrast, -1f..1f, onFinished = onCommit) { onLive(recipe.copy(contrast = it)) }
        LabSlider("Highlights", recipe.highlights, -1f..1f, onFinished = onCommit) { onLive(recipe.copy(highlights = it)) }
        LabSlider("Shadows", recipe.shadows, -1f..1f, onFinished = onCommit) { onLive(recipe.copy(shadows = it)) }
        LabSlider("Whites", recipe.whites, -1f..1f, onFinished = onCommit) { onLive(recipe.copy(whites = it)) }
        LabSlider("Blacks", recipe.blacks, -1f..1f, onFinished = onCommit) { onLive(recipe.copy(blacks = it)) }
        LabSlider("Fade", recipe.fade, 0f..1f, onFinished = onCommit) { onLive(recipe.copy(fade = it)) }
        LabSlider("Temperature", recipe.temperature, -1f..1f, onFinished = onCommit) { onLive(recipe.copy(temperature = it)) }
        LabSlider("Tint", recipe.tint, -1f..1f, onFinished = onCommit) { onLive(recipe.copy(tint = it)) }
    }
}

private enum class ColorSubTab(val label: String) {
    BASIC("Basic"),
    HSL("HSL"),
    GRADING("Grading"),
    CURVES("Curves"),
    CALIB("Calib")
}

@Composable
private fun ColorTabPanel(
    recipe: EditRecipe,
    onLive: (EditRecipe) -> Unit,
    onCommit: () -> Unit,
    onToggleMono: () -> Unit
) {
    var subTab by remember { mutableStateOf(ColorSubTab.BASIC) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ColorSubTab.entries.forEach { st ->
                val sel = st == subTab
                val hasEdit = when (st) {
                    ColorSubTab.BASIC -> recipe.saturation != 0f || recipe.vibrance != 0f || recipe.shadowTint != 0f || recipe.highlightTint != 0f || recipe.isMonochrome
                    ColorSubTab.HSL -> !recipe.hsl.isNeutral
                    ColorSubTab.GRADING -> recipe.hasColorGrading
                    ColorSubTab.CURVES -> !recipe.curves.isNeutral
                    ColorSubTab.CALIB -> !recipe.calibration.isNeutral
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (sel) FrameColors.Amber else FrameColors.SurfaceHigh)
                        .border(0.8.dp, if (sel) FrameColors.Amber else FrameColors.Border, CircleShape)
                        .clickable { subTab = st }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    if (hasEdit) {
                        Box(
                            modifier = Modifier
                                .size(4.5.dp)
                                .clip(CircleShape)
                                .background(if (sel) FrameColors.Bg else FrameColors.Mint)
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        st.label.uppercase(),
                        color = if (sel) FrameColors.Bg else FrameColors.Cream,
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        when (subTab) {
            ColorSubTab.BASIC -> Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                LabSlider("Saturation", recipe.saturation, -1f..1f, onFinished = onCommit) { onLive(recipe.copy(saturation = it)) }
                LabSlider("Vibrance", recipe.vibrance, -1f..1f, onFinished = onCommit) { onLive(recipe.copy(vibrance = it)) }
                LabSlider("Shadow Tone", recipe.shadowTint, -1f..1f, onFinished = onCommit) { onLive(recipe.copy(shadowTint = it)) }
                LabSlider("Highlight Tone", recipe.highlightTint, -1f..1f, onFinished = onCommit) { onLive(recipe.copy(highlightTint = it)) }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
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
                            .background(if (recipe.isMonochrome) FrameColors.Amber else FrameColors.SurfaceHigh, RoundedCornerShape(8.dp))
                            .clickable(onClick = onToggleMono)
                            .padding(horizontal = 14.dp, vertical = 5.dp)
                    )
                }
            }
            ColorSubTab.HSL -> Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                HslMixerPanel(
                    hsl = recipe.hsl,
                    onLive = { onLive(recipe.copy(hsl = it)) },
                    onCommit = onCommit
                )
            }
            ColorSubTab.GRADING -> Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                ColorGradingWheelsPanel(
                    recipe = recipe,
                    onLive = onLive,
                    onCommit = onCommit
                )
            }
            ColorSubTab.CURVES -> Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                ToneCurvesPanel(
                    curves = recipe.curves,
                    onLive = { onLive(recipe.copy(curves = it)) },
                    onCommit = onCommit
                )
            }
            ColorSubTab.CALIB -> Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                CalibrationPanel(
                    cal = recipe.calibration,
                    onLive = { onLive(recipe.copy(calibration = it)) },
                    onCommit = onCommit
                )
            }
        }
    }
}

@Composable
private fun EffectsTabPanel(
    recipe: EditRecipe,
    onLive: (EditRecipe) -> Unit,
    onCommit: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        LabSlider("Film Grain", recipe.grain, 0f..1f, onFinished = onCommit) { onLive(recipe.copy(grain = it)) }
        LabSlider("Halation", recipe.halation, 0f..1f, onFinished = onCommit) { onLive(recipe.copy(halation = it)) }
        LabSlider("Glow", recipe.glow, 0f..1f, onFinished = onCommit) { onLive(recipe.copy(glow = it)) }
        LabSlider("Light Leak", recipe.lightLeak, 0f..1f, onFinished = onCommit) { onLive(recipe.copy(lightLeak = it)) }
        LabSlider("Scratches", recipe.scratches, 0f..1f, onFinished = onCommit) { onLive(recipe.copy(scratches = it)) }
        LabSlider("Dust Specks", recipe.dust, 0f..1f, onFinished = onCommit) { onLive(recipe.copy(dust = it)) }
        LabSlider("Motion Blur", recipe.motionBlur, 0f..1f, onFinished = onCommit) { onLive(recipe.copy(motionBlur = it)) }
        if (recipe.motionBlur > 0.02f) {
            LabSlider(
                label = "Motion Angle",
                value = recipe.motionAngleDeg,
                range = 0f..180f,
                onFinished = onCommit,
                valueFormat = { "${it.toInt()}°" }
            ) {
                onLive(recipe.copy(motionAngleDeg = it))
            }
        }
        LabSlider("Vignette", recipe.vignette, 0f..1f, onFinished = onCommit) { onLive(recipe.copy(vignette = it)) }
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Pattern seed #${recipe.seed}",
                color = FrameColors.Muted,
                fontSize = 9.5.sp,
                fontFamily = FontFamily.Monospace
            )
            Text(
                "SHUFFLE PATTERN",
                color = FrameColors.Amber,
                fontSize = 9.5.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(FrameColors.Amber.copy(alpha = 0.14f))
                    .border(0.8.dp, FrameColors.Amber.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                    .clickable {
                        onLive(recipe.copy(seed = recipe.seed + 17))
                        onCommit()
                    }
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }
    }
}

@Composable
private fun FrameTabPanel(
    record: CapturedPhotoRecord,
    recipe: EditRecipe,
    onChange: (EditRecipe) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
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
                        .clickable { onChange(recipe.copy(frameStyle = style)) }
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
                    .border(1.dp, if (recipe.showDateStamp) FrameColors.Amber else FrameColors.Border, RoundedCornerShape(8.dp))
                    .clickable { onChange(recipe.copy(showDateStamp = !recipe.showDateStamp)) }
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
                            .background(if (active) FrameColors.Cream else FrameColors.SurfaceHigh, RoundedCornerShape(6.dp))
                            .clickable { onChange(recipe.copy(aspectCrop = if (active) null else mode)) }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }
        }

        if (recipe.showDateStamp) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                items(DateStampStyle.entries) { ds ->
                    val sel = recipe.dateStampStyle == ds
                    Text(
                        "${ds.label} · ${ds.preview}",
                        color = if (sel) FrameColors.Bg else FrameColors.Amber,
                        fontSize = 9.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (sel) FrameColors.Amber else FrameColors.SurfaceHigh)
                            .border(0.8.dp, FrameColors.Amber.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                            .clickable { onChange(recipe.copy(dateStampStyle = ds)) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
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

@Composable
private fun StudioTabPanel(
    record: CapturedPhotoRecord,
    repository: PhotoRepository,
    context: Context,
    scope: CoroutineScope,
    isProcessingStudio: Boolean,
    sharpenStrength: Float,
    autoExposureColor: Boolean,
    portraitBlurStrength: Float,
    portraitLighting: PortraitLighting,
    neuralStrength: Float,
    cloudAiEditEnabled: Boolean,
    onSharpenChange: (Float) -> Unit,
    onToggleAutoExposure: () -> Unit,
    onPortraitBlurChange: (Float) -> Unit,
    onSelectPortraitLighting: (PortraitLighting) -> Unit,
    onNeuralStrengthChange: (Float) -> Unit,
    onMergeTopFrames: ((String, Float) -> Unit, (Boolean, String?) -> Unit) -> Unit,
    onOpenSettings: () -> Unit,
    onRequestCloudConsent: () -> Unit,
    onOpenDepthStudio: () -> Unit = {},
    onStudioState: (Boolean, String, Float) -> Unit,
    onDerivedRecordCreated: (CapturedPhotoRecord, String) -> Unit,
    activeCubeLut: CubeLutEngine.CubeLut? = null,
    cubeLutStrength: Float = 0.60f,
    onSelectBundledLut: (CubeLutEngine.CubeLut?, Float) -> Unit = { _, _ -> },
    onLutStrengthChange: (Float) -> Unit = {}
) {
    val canMergeHdr = record.burstFrames.size >= 2
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StudioActionButton(
                icon = Icons.Rounded.HdrPlus,
                title = "MERGE HDR",
                subtitle = if (canMergeHdr) "Top ${record.burstFrames.size} frames" else "Burst only",
                enabled = canMergeHdr && !isProcessingStudio,
                highlight = canMergeHdr,
                modifier = Modifier.weight(1f),
                onClick = {
                    onStudioState(true, "Aligning burst frames…", 0.05f)
                    onMergeTopFrames(
                        { label, frac -> onStudioState(true, label, frac) },
                        { ok, msg ->
                            onStudioState(false, "", -1f)
                            Toast.makeText(context, msg ?: if (ok) "Saved merged HDR" else "Merge failed", Toast.LENGTH_SHORT).show()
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
                        onStudioState(true, "Enhancing exposure & sharpness…", -1f)
                        var src: Bitmap? = null
                        var out: Bitmap? = null
                        try {
                            src = withContext(Dispatchers.IO) { repository.loadScaledBitmap(record.originalPath, maxEdge = 2400) }
                            if (src == null) {
                                Toast.makeText(context, "Could not load original", Toast.LENGTH_SHORT).show()
                            } else {
                                out = OpenCvMergeEngine.autoEnhanceAndSharpen(src, sharpenStrength, autoExposureColor)
                                val newRec = repository.saveDerivedEditAsNewRecord(record, out, "AUTO")
                                onDerivedRecordCreated(newRec, "Saved Auto+Sharp as new file")
                            }
                        } catch (t: Throwable) {
                            Toast.makeText(context, "Enhance failed: ${t.message}", Toast.LENGTH_SHORT).show()
                        } finally {
                            src?.recycle()
                            out?.recycle()
                            onStudioState(false, "", -1f)
                        }
                    }
                }
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StudioActionButton(
                icon = Icons.Rounded.BlurOn,
                title = "DEPTH STUDIO",
                subtitle = "Depth V2 + MODNet",
                enabled = !isProcessingStudio,
                highlight = true,
                accent = true,
                modifier = Modifier.weight(1f),
                onClick = onOpenDepthStudio
            )
            StudioActionButton(
                icon = Icons.Rounded.AutoAwesome,
                title = "BLINK FIX",
                subtitle = if (canMergeHdr) "Repair burst eyes" else "Burst only",
                enabled = canMergeHdr && !isProcessingStudio,
                highlight = canMergeHdr,
                modifier = Modifier.weight(1f),
                onClick = {
                    scope.launch {
                        onStudioState(true, "Checking burst for closed eyes…", -1f)
                        try {
                            val targetBmp = withContext(Dispatchers.IO) {
                                repository.loadScaledBitmap(record.originalPath, maxEdge = 1600)
                            }
                            if (targetBmp == null) {
                                Toast.makeText(context, "Could not load original", Toast.LENGTH_SHORT).show()
                                return@launch
                            }
                            val donors = withContext(Dispatchers.IO) {
                                record.burstFrames.filter { it.filePath != record.originalPath }.take(4).mapNotNull {
                                    repository.loadScaledBitmap(it.filePath, maxEdge = 1600)
                                }
                            }
                            val res = BlinkFixEngine.fixClosedEyes(targetBmp, donors)
                            donors.forEach { if (!it.isRecycled) it.recycle() }
                            if (res.eyesFixedCount > 0) {
                                val newRec = repository.saveDerivedEditAsNewRecord(record, res.bitmap, "BLINKFIX")
                                onDerivedRecordCreated(newRec, res.statusMessage)
                            } else {
                                Toast.makeText(context, res.statusMessage, Toast.LENGTH_SHORT).show()
                            }
                            if (res.bitmap !== targetBmp && !res.bitmap.isRecycled) res.bitmap.recycle()
                            if (!targetBmp.isRecycled) targetBmp.recycle()
                        } catch (t: Throwable) {
                            Toast.makeText(context, "Blink fix failed: ${t.message}", Toast.LENGTH_SHORT).show()
                        } finally {
                            onStudioState(false, "", -1f)
                        }
                    }
                }
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StudioActionButton(
                icon = Icons.Rounded.BlurOn,
                title = "PORTRAIT BLUR",
                subtitle = "ML Kit bokeh",
                enabled = !isProcessingStudio,
                highlight = true,
                modifier = Modifier.weight(1f),
                onClick = {
                    scope.launch {
                        onStudioState(true, "Segmenting subject…", -1f)
                        var src: Bitmap? = null
                        var out: Bitmap? = null
                        try {
                            src = withContext(Dispatchers.IO) { repository.loadScaledBitmap(record.originalPath, maxEdge = 2000) }
                            if (src == null) {
                                Toast.makeText(context, "Could not load original", Toast.LENGTH_SHORT).show()
                            } else {
                                val result = PortraitBlurEngine.applyPortraitBlur(src, portraitBlurStrength, portraitLighting)
                                result.onSuccess { bmp ->
                                    out = bmp
                                    val newRec = repository.saveDerivedEditAsNewRecord(record, bmp, "BOKEH-${portraitLighting.shortLabel}")
                                    onDerivedRecordCreated(newRec, "Saved Portrait (${portraitLighting.label})")
                                }.onFailure { err ->
                                    Toast.makeText(context, err.message ?: "No portrait subject detected", Toast.LENGTH_SHORT).show()
                                }
                            }
                        } catch (t: Throwable) {
                            Toast.makeText(context, "Portrait blur failed: ${t.message}", Toast.LENGTH_SHORT).show()
                        } finally {
                            src?.recycle()
                            out?.recycle()
                            onStudioState(false, "", -1f)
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
                        onStudioState(true, "Starting LiteRT super-res…", 0.02f)
                        var src: Bitmap? = null
                        var out: Bitmap? = null
                        try {
                            src = withContext(Dispatchers.IO) { repository.loadScaledBitmap(record.originalPath, maxEdge = 1024) }
                            if (src == null) {
                                Toast.makeText(context, "Could not load original", Toast.LENGTH_SHORT).show()
                            } else {
                                val result = SuperResEngine.enhance(context, src) { label, frac ->
                                    onStudioState(true, label, frac)
                                }
                                result.onSuccess { (bmp, backend) ->
                                    out = bmp
                                    val newRec = repository.saveDerivedEditAsNewRecord(record, bmp, "SR4X")
                                    onDerivedRecordCreated(newRec, "Saved AI Enhance 4× ($backend)")
                                }.onFailure { err ->
                                    Toast.makeText(context, "AI Enhance failed: ${err.message}", Toast.LENGTH_LONG).show()
                                }
                            }
                        } catch (t: Throwable) {
                            Toast.makeText(context, "AI Enhance failed: ${t.message}", Toast.LENGTH_LONG).show()
                        } finally {
                            src?.recycle()
                            out?.recycle()
                            onStudioState(false, "", -1f)
                        }
                    }
                }
            )
        }

        StudioActionButton(
            icon = Icons.Rounded.AutoAwesome,
            title = "NEURAL TONE (ZERO-DCE)",
            subtitle = "Offline 0.2 MB LiteRT · GPU tone curve · saves copy",
            enabled = !isProcessingStudio,
            highlight = true,
            accent = true,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                scope.launch {
                    onStudioState(true, "Loading Zero-DCE LiteRT…", 0.05f)
                    var src: Bitmap? = null
                    var out: Bitmap? = null
                    try {
                        src = withContext(Dispatchers.IO) { repository.loadScaledBitmap(record.originalPath, maxEdge = 2800) }
                        if (src == null) {
                            Toast.makeText(context, "Could not load original", Toast.LENGTH_SHORT).show()
                        } else {
                            val result = NeuralEnhanceEngine.enhance(context, src, neuralStrength) { label, frac ->
                                onStudioState(true, label, frac)
                            }
                            result.onSuccess { (bmp, backend) ->
                                out = bmp
                                val newRec = repository.saveDerivedEditAsNewRecord(record, bmp, "NEURAL")
                                onDerivedRecordCreated(newRec, "Saved Neural Tone ($backend)")
                            }.onFailure { err ->
                                Toast.makeText(context, "Neural Tone failed: ${err.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    } catch (t: Throwable) {
                        Toast.makeText(context, "Neural Tone failed: ${t.message}", Toast.LENGTH_LONG).show()
                    } finally {
                        src?.recycle()
                        out?.recycle()
                        onStudioState(false, "", -1f)
                    }
                }
            }
        )
        LabSlider("Neural Strength", neuralStrength, 0.20f..1.0f, onChange = onNeuralStrengthChange)

        Text("Set tweaks below, then tap AUTO + SHARP or PORTRAIT BLUR to save a new copy:", color = FrameColors.Muted, fontSize = 9.sp, fontFamily = FontFamily.Monospace)

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 1.dp),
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
                    .clickable(onClick = onToggleAutoExposure)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }

        LabSlider("Sharpen Strength", sharpenStrength, 0f..1.0f, onChange = onSharpenChange)
        LabSlider("Portrait Blur", portraitBlurStrength, 0.1f..1.0f, onChange = onPortraitBlurChange)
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
                        .clickable { onSelectPortraitLighting(style) }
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
                    Toast.makeText(context, "Enable Cloud AI Edit in Settings first (optional)", Toast.LENGTH_SHORT).show()
                    onOpenSettings()
                } else {
                    onRequestCloudConsent()
                }
            }
        )

        Text("Offline on-device · Originals always preserved as separate files", color = FrameColors.Muted, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun LabSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onFinished: (() -> Unit)? = null,
    valueFormat: ((Float) -> String)? = null,
    onChange: (Float) -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = FrameColors.Cream, fontSize = 11.sp, modifier = Modifier.width(116.dp))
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
            valueFormat?.invoke(value) ?: String.format(Locale.US, "%+.2f", value),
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
            Text(title, color = fg, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp, maxLines = 1)
            Text(subtitle, color = subColor, fontSize = 9.sp, fontFamily = FontFamily.Monospace, maxLines = 1)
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
            .border(if (selected) 2.dp else 1.dp, if (selected) accent else FrameColors.Border, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(2.dp)
    ) {
        if (bitmap != null && !bitmap.isRecycled) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = label,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(6.dp))
            )
        } else {
            Box(modifier = Modifier.fillMaxWidth().height(52.dp).background(FrameColors.Bg, RoundedCornerShape(6.dp)))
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
