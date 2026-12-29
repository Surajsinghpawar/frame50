package com.framedmoto.camera.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.framedmoto.camera.data.CapturedPhotoRecord
import com.framedmoto.camera.ui.theme.FrameColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun LibraryScreen(
    records: List<CapturedPhotoRecord>,
    onOpenRecord: (CapturedPhotoRecord) -> Unit,
    onImportClick: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FrameColors.Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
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
                    "${records.size} non-destructive originals",
                    color = FrameColors.Muted,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            IconButton(onClick = onImportClick) {
                Icon(
                    Icons.Rounded.AddPhotoAlternate,
                    contentDescription = "Import photo",
                    tint = FrameColors.Amber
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
                modifier = Modifier.fillMaxSize()
            ) {
                items(records, key = { it.id }) { record ->
                    LibraryTile(record = record, onClick = { onOpenRecord(record) })
                }
            }
        }
    }
}

@Composable
private fun LibraryTile(record: CapturedPhotoRecord, onClick: () -> Unit) {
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
            .border(1.dp, FrameColors.Border, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        thumb?.let { bmp ->
            Image(
                bitmap = bmp,
                contentDescription = record.specs.lensName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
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
            Text(
                record.recipe.lookId.uppercase().take(5),
                color = FrameColors.Cream,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace
            )
        }
        val badge = when {
            record.rawDngPath != null -> "DNG" to FrameColors.Mint
            record.specs.isNightVision -> "NIGHT" to FrameColors.Mint
            record.specs.isUltraHdr -> "UHDR" to FrameColors.Amber
            record.specs.captureTag.isNotEmpty() -> record.specs.captureTag.take(6) to FrameColors.Amber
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
