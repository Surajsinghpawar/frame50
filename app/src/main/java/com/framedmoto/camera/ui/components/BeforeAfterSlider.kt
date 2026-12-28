package com.framedmoto.camera.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.framedmoto.camera.ui.theme.FrameColors
import kotlin.math.roundToInt

/**
 * Interactive draggable before/after split comparison viewer.
 * Drag horizontally (or tap anywhere) to reveal Original vs Developed side-by-side.
 */
@Composable
fun BeforeAfterSlider(
    originalBitmap: Bitmap,
    editedBitmap: Bitmap,
    splitEnabled: Boolean,
    modifier: Modifier = Modifier,
    initialFraction: Float = 0.5f
) {
    var splitFraction by remember(originalBitmap) { mutableFloatStateOf(initialFraction.coerceIn(0.05f, 0.95f)) }
    val density = LocalDensity.current

    if (!splitEnabled) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Image(
                bitmap = editedBitmap.asImageBitmap(),
                contentDescription = "Edited photo",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(6.dp))
            )
        }
        return
    }

    BoxWithConstraints(
        modifier = modifier
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    if (size.width > 0) {
                        splitFraction = (offset.x / size.width.toFloat()).coerceIn(0.03f, 0.97f)
                    }
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    if (size.width > 0) {
                        splitFraction = (change.position.x / size.width.toFloat()).coerceIn(0.03f, 0.97f)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val boxWpx = with(density) { maxWidth.toPx() }
        val boxHpx = with(density) { maxHeight.toPx() }
        val handleSizeDp = 30.dp
        val handleRadiusPx = with(density) { (handleSizeDp / 2).toPx() }
        val dividerXpx = (boxWpx * splitFraction).coerceIn(0f, boxWpx)

        // Base layer: AFTER (edited)
        Image(
            bitmap = editedBitmap.asImageBitmap(),
            contentDescription = "After edit",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(6.dp))
        )

        // Clipped left layer: BEFORE (original)
        Image(
            bitmap = originalBitmap.asImageBitmap(),
            contentDescription = "Before edit",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(6.dp))
                .drawWithContent {
                    clipRect(left = 0f, top = 0f, right = size.width * splitFraction, bottom = size.height) {
                        this@drawWithContent.drawContent()
                    }
                }
        )

        // Vertical hairline divider
        Canvas(modifier = Modifier.fillMaxSize()) {
            val x = size.width * splitFraction
            drawLine(
                color = FrameColors.Amber.copy(alpha = 0.95f),
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = 3f
            )
            // Subtle shadow line for contrast on bright skies
            drawLine(
                color = Color.Black.copy(alpha = 0.35f),
                start = Offset(x + 2.5f, 0f),
                end = Offset(x + 2.5f, size.height),
                strokeWidth = 1.5f
            )
        }

        // Draggable handle centered on the divider
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset {
                    IntOffset(
                        x = (dividerXpx - handleRadiusPx).roundToInt(),
                        y = (boxHpx * 0.5f - handleRadiusPx).roundToInt()
                    )
                }
                .size(handleSizeDp)
                .clip(CircleShape)
                .background(FrameColors.Bg.copy(alpha = 0.9f))
                .border(1.5.dp, FrameColors.Amber, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.Code,
                contentDescription = "Drag to compare before and after",
                tint = FrameColors.Amber,
                modifier = Modifier.size(16.dp)
            )
        }

        // BEFORE / AFTER badges
        Text(
            "BEFORE",
            color = FrameColors.Cream,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp)
                .background(FrameColors.OverlayDark, RoundedCornerShape(5.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp)
        )
        Text(
            "AFTER",
            color = FrameColors.Bg,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .background(FrameColors.Amber, RoundedCornerShape(5.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}
