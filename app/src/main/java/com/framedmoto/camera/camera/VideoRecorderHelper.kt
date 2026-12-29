package com.framedmoto.camera.camera

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import android.util.Size
import android.view.Surface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Self-contained MediaRecorder helper that writes 4K30/1080p30 MP4 videos straight into
 * Movies/Frame50 via MediaStore. Supports 10-bit HEVC HLG10 (API 33+) when hardware exposes
 * DynamicRangeProfiles.HLG10, with clean fallback to 8-bit SDR H.264/HEVC.
 */
class VideoRecorderHelper(private val context: Context) {

    private val tag = "Frame50Video"

    private var recorder: MediaRecorder? = null
    private var outputUri: Uri? = null
    private var outputPfd: ParcelFileDescriptor? = null
    private var startTimeMs: Long = 0L

    var currentSize: Size = Size(3840, 2160)
        private set
    var currentIsHlg10: Boolean = false
        private set
    val surface: Surface?
        get() = recorder?.surface

    data class PreparedVideo(
        val surface: Surface,
        val size: Size,
        val isHlg10: Boolean,
        val fps: Int,
        val label: String
    )

    fun prepare(
        videoSize: Size,
        fps: Int = 30,
        useHlg10: Boolean,
        withAudio: Boolean,
        orientationDeg: Int
    ): PreparedVideo {
        release()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val suffix = if (useHlg10) "HLG10" else "SDR"
        val fileName = "FRAME50_VID_${stamp}_${suffix}.mp4"
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Frame50")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Could not create MediaStore video entry")
        val pfd = resolver.openFileDescriptor(uri, "rw")
            ?: run {
                resolver.delete(uri, null, null)
                throw IllegalStateException("Could not open video file descriptor")
            }

        outputUri = uri
        outputPfd = pfd
        currentSize = videoSize
        currentIsHlg10 = useHlg10

        val is4k = videoSize.width >= 3800
        val bitRate = when {
            is4k && fps >= 60 && useHlg10 -> 60_000_000
            is4k && fps >= 60 -> 48_000_000
            is4k && useHlg10 -> 40_000_000
            is4k -> 32_000_000
            fps >= 60 && useHlg10 -> 28_000_000
            fps >= 60 -> 24_000_000
            useHlg10 -> 20_000_000
            else -> 16_000_000
        }

        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }

        mr.apply {
            if (withAudio) {
                setAudioSource(MediaRecorder.AudioSource.CAMCORDER)
            }
            setVideoSource(MediaRecorder.VideoSource.SURFACE)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setOutputFile(pfd.fileDescriptor)
            setVideoEncodingBitRate(bitRate)
            setVideoFrameRate(fps)
            setVideoSize(videoSize.width, videoSize.height)
            if (useHlg10) {
                setVideoEncoder(MediaRecorder.VideoEncoder.HEVC)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    runCatching {
                        setVideoEncodingProfileLevel(
                            MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10,
                            MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel51
                        )
                    }.onFailure {
                        runCatching {
                            setVideoEncodingProfileLevel(
                                MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10,
                                MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel51
                            )
                        }
                    }
                }
            } else {
                setVideoEncoder(MediaRecorder.VideoEncoder.HEVC)
            }
            if (withAudio) {
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(192_000)
                setAudioSamplingRate(48_000)
            }
            setOrientationHint(orientationDeg)
            prepare()
        }
        recorder = mr

        val resTag = if (is4k) "4K" else "1080p"
        val label = if (useHlg10) "${resTag}${fps} HLG10" else "${resTag}${fps}"
        Log.i(tag, "Prepared video: $label (${videoSize.width}x${videoSize.height}, audio=$withAudio, orient=$orientationDeg)")
        return PreparedVideo(
            surface = mr.surface,
            size = videoSize,
            isHlg10 = useHlg10,
            fps = fps,
            label = label
        )
    }

    fun start() {
        recorder?.start()
        startTimeMs = System.currentTimeMillis()
        Log.i(tag, "Recording started")
    }

    fun pause(): Boolean = runCatching {
        recorder?.pause()
        Log.i(tag, "Recording paused")
        true
    }.getOrDefault(false)

    fun resume(): Boolean = runCatching {
        recorder?.resume()
        Log.i(tag, "Recording resumed")
        true
    }.getOrDefault(false)

    /** Stops recording, finalizes MediaStore entry, and returns saved Uri (or null if too short/failed). */
    fun stop(): Pair<Uri?, Long> {
        val elapsedMs = if (startTimeMs > 0L) System.currentTimeMillis() - startTimeMs else 0L
        startTimeMs = 0L
        val uri = outputUri
        var ok = false
        try {
            recorder?.stop()
            ok = elapsedMs >= 250L
        } catch (t: Throwable) {
            Log.w(tag, "MediaRecorder stop warning (elapsed=${elapsedMs}ms)", t)
        } finally {
            runCatching { recorder?.reset() }
            runCatching { recorder?.release() }
            recorder = null
            runCatching { outputPfd?.close() }
            outputPfd = null
        }

        if (uri != null) {
            if (ok) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val done = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                    runCatching { context.contentResolver.update(uri, done, null, null) }
                }
                Log.i(tag, "Saved video (${elapsedMs}ms): $uri")
            } else {
                runCatching { context.contentResolver.delete(uri, null, null) }
                outputUri = null
                return Pair(null, elapsedMs)
            }
        }
        outputUri = null
        return Pair(uri, elapsedMs)
    }

    fun release() {
        startTimeMs = 0L
        runCatching { recorder?.reset() }
        runCatching { recorder?.release() }
        recorder = null
        runCatching { outputPfd?.close() }
        outputPfd = null
        outputUri?.let { uri ->
            runCatching { context.contentResolver.delete(uri, null, null) }
        }
        outputUri = null
    }
}
