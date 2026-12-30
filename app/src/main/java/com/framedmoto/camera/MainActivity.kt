package com.framedmoto.camera

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.framedmoto.camera.ui.AppScreen
import com.framedmoto.camera.ui.CameraViewModel
import com.framedmoto.camera.ui.screens.BurstPickerScreen
import com.framedmoto.camera.ui.screens.CameraScreen
import com.framedmoto.camera.ui.screens.DevelopScreen
import com.framedmoto.camera.ui.screens.InspectorScreen
import com.framedmoto.camera.ui.screens.LibraryScreen
import com.framedmoto.camera.ui.screens.SettingsScreen
import com.framedmoto.camera.ui.theme.Frame50Theme
import com.framedmoto.camera.ui.theme.FrameColors

class MainActivity : ComponentActivity() {

    private val viewModel: CameraViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        setContent {
            Frame50Theme {
                Frame50App(viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val hasCamera = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        viewModel.startSensors(hasCameraPermission = hasCamera)
    }

    override fun onPause() {
        super.onPause()
        viewModel.stopSensors()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) &&
            viewModel.state.value.screen == AppScreen.CAMERA &&
            event?.repeatCount == 0
        ) {
            viewModel.capturePhoto()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}

@Composable
private fun Frame50App(viewModel: CameraViewModel) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsState()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (granted) viewModel.refreshCapabilities()
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    val galleryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.importFromGallery(uri)
    }

    val posePhotoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.loadCustomPoseFromUri(uri)
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    DisposableEffect(Unit) {
        onDispose { }
    }

    when (state.screen) {
        AppScreen.CAMERA -> {
            if (!hasCameraPermission) {
                PermissionScreen(onGrant = { permissionLauncher.launch(Manifest.permission.CAMERA) })
            } else {
                CameraScreen(
                    state = state,
                    onTextureAttached = viewModel::attachTextureView,
                    onTextureSizeChanged = viewModel::onPreviewSizeChanged,
                    onTextureDestroyed = viewModel::onTextureDestroyed,
                    onSelectLens = viewModel::selectLens,
                    onSetZoomRatio = viewModel::setZoomRatio,
                    onToggleMacro = viewModel::toggleMacroMode,
                    onFlipCamera = viewModel::flipFrontRear,
                    onCycleAspect = viewModel::cycleAspectRatio,
                    onCycleGrid = viewModel::cycleGrid,
                    onCycleFlash = viewModel::cycleFlash,
                    onCycleTimer = viewModel::cycleTimer,
                    onToggleQualityMode = viewModel::toggleQualityMode,
                    onSelectPortraitFocal = viewModel::selectPortraitFocalLength,
                    onSetPortraitFStop = viewModel::setPortraitFStop,
                    onSelectPortraitLighting = viewModel::selectPortraitLighting,
                    onApplyAutoSuggestion = viewModel::applyAutoSuggestion,
                    onLockAutoSuggestion = viewModel::lockAutoSuggestion,
                    onToggleSmartGuide = viewModel::toggleSmartFrameGuide,
                    onSmartGuideAction = viewModel::handleSmartGuideAction,
                    onUndoCamera = viewModel::undoCameraAction,
                    onRedoCamera = viewModel::redoCameraAction,
                    onToggleAeAfLock = viewModel::toggleAeAfLock,
                    onToggleHistogram = viewModel::toggleHistogram,
                    onToggleFocusPeaking = viewModel::toggleFocusPeaking,
                    onSelectCaptureMode = { mode ->
                        if (mode == com.framedmoto.camera.data.CaptureMode.VIDEO) {
                            val hasAudio = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                                PackageManager.PERMISSION_GRANTED
                            if (!hasAudio) audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                        viewModel.selectCaptureMode(mode)
                    },
                    onSetVideoResolution = viewModel::setVideoResolution,
                    onSetVideoFps = viewModel::setVideoFps,
                    onToggleVideoHlg10 = viewModel::toggleVideoHlg10,
                    onTogglePauseVideo = viewModel::togglePauseVideo,
                    onCaptureVideoSnapshot = viewModel::captureVideoSnapshot,
                    onTapFocus = viewModel::triggerTapToFocus,
                    onPinchZoom = viewModel::onPinchZoom,
                    onScanClick = viewModel::triggerAiScan,
                    onFocusAiSubject = viewModel::focusOnAiSubject,
                    onClearScan = viewModel::clearScan,
                    onApplyLensSuggestion = viewModel::applyScanLensSuggestion,
                    onToggleDrawFrame = viewModel::toggleDrawFrameMode,
                    onManualFrameDrawn = viewModel::setManualFrame,
                    onSelectPose = viewModel::selectPose,
                    onPickCustomPose = {
                        posePhotoPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onClearAllPose = viewModel::clearAllPose,
                    onPoseOpacityChange = viewModel::setPoseOpacity,
                    onTogglePoseMirror = viewModel::togglePoseMirror,
                    onTogglePoseEdgeOutline = viewModel::togglePoseEdgeOutline,
                    onAdjustScanFrame = viewModel::adjustActiveFrame,
                    onToggleFramePreviewInset = viewModel::toggleFramePreviewInset,
                    onCycleLiveLook = viewModel::cycleLiveViewfinderLook,
                    onSetIso = viewModel::setIso,
                    onSetShutter = viewModel::setShutter,
                    onSetEvSteps = viewModel::setEvSteps,
                    onSetManualFocus = viewModel::setManualFocusNormalized,
                    onSetWhiteBalance = viewModel::setWhiteBalance,
                    onToggleRaw = viewModel::toggleRaw,
                    onToggleSingleBurst = viewModel::toggleSingleBurstMode,
                    onOpenRecentBurst = viewModel::openRecentBurstPicker,
                    onDismissRecentBurst = viewModel::dismissRecentBurstPill,
                    onCapture = viewModel::capturePhoto,
                    onOpenLibrary = { viewModel.navigateTo(AppScreen.LIBRARY) },
                    onOpenInspector = { viewModel.navigateTo(AppScreen.INSPECTOR) },
                    onOpenSettings = { viewModel.navigateTo(AppScreen.SETTINGS) }
                )
            }
        }

        AppScreen.BURST_PICKER -> {
            val rec = state.activeRecord
            if (rec != null && rec.burstFrames.isNotEmpty()) {
                BurstPickerScreen(
                    record = rec,
                    repository = viewModel.photoRepository,
                    onSelectFrame = { frame -> viewModel.selectBurstFrame(frame) },
                    onMergeTopFrames = { onProg, onDone -> viewModel.mergeTopBurstFrames(rec, onProg, onDone) },
                    onSaveAllFrames = { onProg, onDone -> viewModel.exportAllBurstFrames(rec, onProg, onDone) },
                    onSaveSelectedFrames = { idxs, onProg, onDone -> viewModel.exportSelectedBurstFrames(rec, idxs, onProg, onDone) },
                    onDeleteSelectedFrames = { idxs -> viewModel.deleteBurstFrames(rec, idxs) },
                    onBack = { viewModel.navigateTo(AppScreen.CAMERA) }
                )
            } else {
                LaunchedEffect(Unit) { viewModel.navigateTo(AppScreen.CAMERA) }
            }
        }

        AppScreen.DEVELOP -> {
            val rec = state.activeRecord
            if (rec != null) {
                DevelopScreen(
                    record = rec,
                    repository = viewModel.photoRepository,
                    cloudAiEditEnabled = state.settings.cloudAiEditEnabled,
                    autoSceneEnhanceEnabled = state.settings.autoSceneEnhanceEnabled,
                    canUndoRecord = state.canUndoRecord,
                    canRedoRecord = state.canRedoRecord,
                    recordHistoryLabel = state.recordHistoryLabel,
                    onUndoDerivedRecord = viewModel::undoDerivedRecord,
                    onRedoDerivedRecord = viewModel::redoDerivedRecord,
                    onSaveRecipe = { recipe -> viewModel.saveRecipe(rec, recipe) },
                    onCopyRecipe = viewModel::copyRecipe,
                    customLooks = state.customLooks,
                    onSaveCustomLook = viewModel::saveCustomLook,
                    onDeleteCustomLook = viewModel::deleteCustomLook,
                    onExport = { recipe, done -> viewModel.exportPhoto(rec, recipe, done) },
                    onOpenBurstPicker = viewModel::openBurstPicker,
                    onOpenSettings = { viewModel.navigateTo(AppScreen.SETTINGS) },
                    onMergeTopFrames = { onProg, onDone -> viewModel.mergeTopBurstFrames(rec, onProg, onDone) },
                    onDerivedRecordCreated = { newRec, msg -> viewModel.onDerivedRecordCreated(newRec, msg) },
                    onDelete = { viewModel.deletePhoto(rec) },
                    onBack = { viewModel.navigateTo(AppScreen.CAMERA) }
                )
            } else {
                LaunchedEffect(Unit) { viewModel.navigateTo(AppScreen.CAMERA) }
            }
        }

        AppScreen.LIBRARY -> {
            LibraryScreen(
                records = state.libraryRecords,
                repository = viewModel.photoRepository,
                onOpenRecord = viewModel::openInDevelop,
                onImportClick = {
                    galleryPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onBatchExport = viewModel::exportRecordsBatch,
                onBatchDelete = viewModel::deleteRecordsBatch,
                onBatchShare = viewModel::createMultiShareIntent,
                copiedRecipeLabel = state.copiedRecipe?.let { r ->
                    when (r.lookId) {
                        "ai_clean" -> "PRO"
                        "ai_cine" -> "CINE"
                        else -> r.lookId.uppercase().take(5)
                    }
                },
                onBatchAiGrade = viewModel::applyAiGradeBatch,
                onBatchPasteRecipe = viewModel::pasteRecipeBatch,
                onExportContactSheet = viewModel::exportContactSheet,
                onShareContactSheet = viewModel::createContactSheetShareIntent,
                onBack = { viewModel.navigateTo(AppScreen.CAMERA) }
            )
        }

        AppScreen.INSPECTOR -> {
            InspectorScreen(
                capabilities = state.capabilityReport,
                onRefresh = viewModel::refreshCapabilities,
                onBack = { viewModel.navigateTo(AppScreen.CAMERA) }
            )
        }

        AppScreen.SETTINGS -> {
            SettingsScreen(
                settings = state.settings,
                onSave = viewModel::updateSettings,
                onOpenInspector = { viewModel.navigateTo(AppScreen.INSPECTOR) },
                onBack = { viewModel.navigateTo(AppScreen.CAMERA) }
            )
        }
    }
}

@Composable
private fun PermissionScreen(onGrant: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(FrameColors.Bg)
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                "FRAME50",
                color = FrameColors.Amber,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 3.sp
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Motorola Edge 50 Ultra Edition",
                color = FrameColors.Muted,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace
            )
            Spacer(Modifier.height(20.dp))
            Text(
                "Grant camera access to unlock the 12mm ultra-wide, 23mm OV50H main, 72mm 3× periscope, live composition scan, and film lab.",
                color = FrameColors.Cream,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                lineHeight = 20.sp
            )
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = onGrant,
                colors = ButtonDefaults.buttonColors(
                    containerColor = FrameColors.Amber,
                    contentColor = FrameColors.Bg
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("ALLOW CAMERA", fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            }
        }
    }
}
