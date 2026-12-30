package com.framedmoto.camera

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.framedmoto.camera.ui.components.ManualControlDial
import com.framedmoto.camera.ui.components.PosePickerSheet
import com.framedmoto.camera.ui.theme.Frame50Theme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented Compose UI smoke tests verifying edge-to-edge bottom action bars and
 * horizontal dial controls stay visible onscreen without clipping (catches Android 17
 * Dialog/inset regressions before deploying builds).
 */
@RunWith(AndroidJUnit4::class)
class UiOverlaySmokeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun posePickerSheetShowsHeaderAndBottomControlsOnscreen() {
        composeRule.setContent {
            Frame50Theme {
                PosePickerSheet(
                    activePose = null,
                    hasCustomPoseImage = false,
                    poseOpacity = 0.55f,
                    poseMirrored = false,
                    poseEdgeOutline = false,
                    onSelectPose = {},
                    onCopyCustomPoseClick = {},
                    onClearAllPose = {},
                    onOpacityChange = {},
                    onToggleMirror = {},
                    onToggleEdgeOutline = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.onNodeWithText("POSES · 212").assertIsDisplayed()
        composeRule.onNodeWithText("Opacity").assertIsDisplayed()
        composeRule.onNodeWithText("Flip").assertIsDisplayed()
    }

    @Test
    fun manualControlDialDisplaysAllParameterTabs() {
        composeRule.setContent {
            Frame50Theme {
                ManualControlDial(
                    activeLens = null,
                    isoManual = null,
                    shutterNsManual = null,
                    evSteps = 0,
                    liveIso = 400,
                    liveShutterNs = 8_000_000L,
                    onSetIso = {},
                    onSetShutter = {},
                    onSetEvSteps = {}
                )
            }
        }
        composeRule.onNodeWithText("AUTO").assertIsDisplayed()
        composeRule.onNodeWithText("ISO 400").assertIsDisplayed()
        composeRule.onNodeWithText("+0.0 EV").assertIsDisplayed()
    }
}
