package com.framedmoto.camera.cloud

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

enum class CloudEditMode(val title: String, val shortLabel: String, val hint: String) {
    REMOVE_OBJECT(
        title = "Object Removal",
        shortLabel = "Remove",
        hint = "e.g. Remove the person in the red shirt on the left"
    ),
    CHANGE_BACKGROUND(
        title = "Background Change",
        shortLabel = "Background",
        hint = "e.g. Replace background with warm golden-hour mountains"
    ),
    CUSTOM(
        title = "Custom Edit",
        shortLabel = "Custom",
        hint = "e.g. Make the lighting cinematic neon rain night"
    )
}

enum class CloudEditErrorKind {
    NOT_CONFIGURED,
    OFFLINE,
    QUOTA_OR_LIMIT,
    APP_CHECK_FAILED,
    SAFETY_OR_NO_IMAGE,
    NETWORK_OR_SERVER
}

class CloudEditException(
    val kind: CloudEditErrorKind,
    override val message: String,
    cause: Throwable? = null
) : Exception(message, cause)

/**
 * Optional Cloud AI image editor calling Gemini Nano Banana 3 strictly through
 * Firebase AI Logic + App Check. Zero API keys are embedded in the app.
 */
object CloudAiEditor {

    const val MODEL_NAME = "gemini-nano-banana-3"
    const val FALLBACK_MODEL_NAME = "gemini-2.5-flash-image"

    fun isFirebaseConfigured(context: Context): Boolean {
        return runCatching {
            FirebaseApp.getApps(context).isNotEmpty()
        }.getOrDefault(false)
    }

    fun hasInternetConnection(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    suspend fun editPhoto(
        context: Context,
        photo: Bitmap,
        mode: CloudEditMode,
        userInstruction: String,
        onProgress: (String) -> Unit = {}
    ): Result<Bitmap> = withContext(Dispatchers.IO) {
        val trimmed = userInstruction.trim()
        if (trimmed.isEmpty()) {
            return@withContext Result.failure(
                CloudEditException(CloudEditErrorKind.NETWORK_OR_SERVER, "Enter an edit instruction first.")
            )
        }
        if (!isFirebaseConfigured(context)) {
            return@withContext Result.failure(
                CloudEditException(
                    CloudEditErrorKind.NOT_CONFIGURED,
                    "Cloud AI isn't linked to a Firebase project yet. Add app/google-services.json, enable Firebase AI Logic + App Check (Blaze plan for Nano Banana), and rebuild."
                )
            )
        }
        if (!hasInternetConnection(context)) {
            return@withContext Result.failure(
                CloudEditException(
                    CloudEditErrorKind.OFFLINE,
                    "No internet connection. On-device Studio tools still work offline."
                )
            )
        }

        val fullPrompt = buildPrompt(mode, trimmed)
        onProgress("Preparing single photo for upload…")

        try {
            val promptContent = content {
                image(photo)
                text(fullPrompt)
            }
            val response = try {
                Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                    modelName = MODEL_NAME,
                    generationConfig = generationConfig {
                        responseModalities = listOf(ResponseModality.IMAGE)
                    }
                ).generateContent(promptContent)
            } catch (primaryErr: Throwable) {
                val msg = primaryErr.message?.lowercase().orEmpty()
                if (msg.contains("not found") || msg.contains("unsupported") || msg.contains("404")) {
                    onProgress("Trying $FALLBACK_MODEL_NAME…")
                    Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                        modelName = FALLBACK_MODEL_NAME,
                        generationConfig = generationConfig {
                            responseModalities = listOf(ResponseModality.IMAGE)
                        }
                    ).generateContent(promptContent)
                } else throw primaryErr
            }

            // Prefer typed ImagePart (Bitmap); fall back to InlineDataPart bytes if returned raw
            val imageParts = response.candidates.firstOrNull()?.content?.parts.orEmpty()
            val bitmapFromImagePart = imageParts.filterIsInstance<ImagePart>().firstOrNull()?.image
            if (bitmapFromImagePart != null) {
                return@withContext Result.success(bitmapFromImagePart)
            }

            val inlineBytes = response.inlineDataParts
                .firstOrNull { it.mimeType.startsWith("image/") }
                ?.inlineData
                ?: imageParts.filterIsInstance<InlineDataPart>()
                    .firstOrNull { it.mimeType.startsWith("image/") }
                    ?.inlineData

            if (inlineBytes != null && inlineBytes.isNotEmpty()) {
                val decoded = BitmapFactory.decodeByteArray(inlineBytes, 0, inlineBytes.size)
                if (decoded != null) {
                    return@withContext Result.success(decoded)
                }
            }

            val textFallback = response.text?.take(140)
            Result.failure(
                CloudEditException(
                    CloudEditErrorKind.SAFETY_OR_NO_IMAGE,
                    textFallback?.let { "No edited image returned: $it" }
                        ?: "Gemini didn't return an image for this prompt. Try rephrasing your edit."
                )
            )
        } catch (t: Throwable) {
            Result.failure(mapException(t))
        }
    }

    private fun buildPrompt(mode: CloudEditMode, instruction: String): String {
        return when (mode) {
            CloudEditMode.REMOVE_OBJECT ->
                "Edit this photograph to cleanly remove: $instruction. " +
                    "Reconstruct the occluded background naturally matching lighting, texture, and camera grain. " +
                    "Keep all other subjects, framing, and colors identical."
            CloudEditMode.CHANGE_BACKGROUND ->
                "Edit this photograph by replacing only the background with: $instruction. " +
                    "Keep the main subject(s), hair edges, clothing, perspective, and skin tones untouched, " +
                    "and subtly harmonize ambient rim lighting to match the new background."
            CloudEditMode.CUSTOM ->
                "Edit this photograph according to the following instruction while preserving natural photographic realism " +
                    "and the original aspect ratio: $instruction."
        }
    }

    private fun mapException(t: Throwable): CloudEditException {
        val msg = (t.message ?: t.javaClass.simpleName).lowercase()
        return when {
            t is UnknownHostException || t is SocketTimeoutException || t is IOException ->
                CloudEditException(
                    CloudEditErrorKind.OFFLINE,
                    "Network error or timeout while contacting Cloud AI. Check your connection and retry.",
                    t
                )
            msg.contains("quota") || msg.contains("resource_exhausted") || msg.contains("429") ||
                msg.contains("rate limit") || msg.contains("limit exceeded") ->
                CloudEditException(
                    CloudEditErrorKind.QUOTA_OR_LIMIT,
                    "Cloud AI usage limit reached. Wait a moment or check your Firebase Blaze quota.",
                    t
                )
            msg.contains("app check") || msg.contains("appcheck") || msg.contains("attestation") ||
                msg.contains("403") || msg.contains("unauthenticated") || msg.contains("permission_denied") ->
                CloudEditException(
                    CloudEditErrorKind.APP_CHECK_FAILED,
                    "Firebase App Check verification failed. Register your debug token or Play Integrity app in Firebase Console.",
                    t
                )
            msg.contains("safety") || msg.contains("blocked") || msg.contains("no_image") ->
                CloudEditException(
                    CloudEditErrorKind.SAFETY_OR_NO_IMAGE,
                    "This edit was blocked by safety filters. Try a different description.",
                    t
                )
            msg.contains("not found") || msg.contains("billing") || msg.contains("blaze") ->
                CloudEditException(
                    CloudEditErrorKind.NOT_CONFIGURED,
                    "Model unavailable — ensure Firebase AI Logic is enabled and the project is on the Blaze plan.",
                    t
                )
            else ->
                CloudEditException(
                    CloudEditErrorKind.NETWORK_OR_SERVER,
                    "Cloud AI edit failed: ${t.message ?: "Unexpected error"}",
                    t
                )
        }
    }
}
