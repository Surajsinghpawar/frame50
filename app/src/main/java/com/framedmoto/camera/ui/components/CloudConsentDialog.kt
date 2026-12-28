package com.framedmoto.camera.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.framedmoto.camera.cloud.CloudAiEditor
import com.framedmoto.camera.cloud.CloudEditMode
import com.framedmoto.camera.ui.theme.FrameColors

/**
 * Explicit per-upload consent dialog before sending a single selected photo to Gemini Cloud AI.
 */
@Composable
fun CloudConsentDialog(
    isFirebaseReady: Boolean,
    isOnline: Boolean,
    onDismiss: () -> Unit,
    onConfirmUpload: (mode: CloudEditMode, instruction: String) -> Unit
) {
    var mode by remember { mutableStateOf(CloudEditMode.REMOVE_OBJECT) }
    var prompt by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FrameColors.Surface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.CloudUpload, contentDescription = null, tint = FrameColors.Amber)
                Text(
                    "CLOUD AI EDIT",
                    color = FrameColors.Cream,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Only this single chosen photo and your prompt will be uploaded to Google Gemini via Firebase AI Logic + App Check. Your original stays safely on-device.",
                    color = FrameColors.Muted,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )

                if (!isFirebaseReady) {
                    Text(
                        "Setup needed: add app/google-services.json, enable Firebase AI Logic + App Check (Blaze plan for ${CloudAiEditor.MODEL_NAME}), and rebuild.",
                        color = FrameColors.Amber,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 15.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(FrameColors.Bg, RoundedCornerShape(8.dp))
                            .border(1.dp, FrameColors.Amber.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                            .padding(10.dp)
                    )
                } else if (!isOnline) {
                    Text(
                        "You appear to be offline. Connect to internet to use Cloud AI Edit.",
                        color = FrameColors.Amber,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }

                // Edit mode chips
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CloudEditMode.entries.forEach { item ->
                        val active = item == mode
                        Text(
                            item.shortLabel.uppercase(),
                            color = if (active) FrameColors.Bg else FrameColors.Cream,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) FrameColors.Amber else FrameColors.SurfaceHigh)
                                .clickable { mode = item }
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                            maxLines = 1
                        )
                    }
                }

                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text(mode.title, fontSize = 12.sp) },
                    placeholder = { Text(mode.hint, fontSize = 11.sp, color = FrameColors.Muted) },
                    minLines = 2,
                    maxLines = 4,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = FrameColors.Amber,
                        unfocusedBorderColor = FrameColors.Border,
                        focusedTextColor = FrameColors.Cream,
                        unfocusedTextColor = FrameColors.Cream,
                        focusedLabelColor = FrameColors.Amber,
                        unfocusedLabelColor = FrameColors.Muted
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(2.dp))
                Text(
                    "Model: ${CloudAiEditor.MODEL_NAME} · No API key stored in app",
                    color = FrameColors.Muted,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("CANCEL", color = FrameColors.Muted, fontWeight = FontWeight.Bold)
            }
        },
        confirmButton = {
            val canSubmit = prompt.trim().isNotEmpty() && isFirebaseReady && isOnline
            Button(
                onClick = { onConfirmUpload(mode, prompt.trim()) },
                enabled = canSubmit,
                colors = ButtonDefaults.buttonColors(
                    containerColor = FrameColors.Amber,
                    contentColor = FrameColors.Bg,
                    disabledContainerColor = FrameColors.SurfaceHigh,
                    disabledContentColor = FrameColors.Muted
                ),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("AGREE & UPLOAD", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    )
}
