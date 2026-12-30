package com.framedmoto.camera.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.framedmoto.camera.camera.Camera2Controller
import com.framedmoto.camera.editor.AiProGradeEngine
import com.framedmoto.camera.editor.FilmLabEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class PhotoRepository(private val context: Context) {

    private val capturesDir: File
        get() = File(context.filesDir, "captures").apply { mkdirs() }

    private val exportsCacheDir: File
        get() = File(context.cacheDir, "exports").apply { mkdirs() }

    suspend fun saveCapture(
        jpegBytes: ByteArray,
        specs: ShotExifSpecs,
        initialRecipe: EditRecipe,
        rawDngBytes: ByteArray? = null,
        rotationCorrectionDeg: Int = 0
    ): CapturedPhotoRecord = withContext(Dispatchers.IO) {
        val id = "f50_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
        val dir = File(capturesDir, id).apply { mkdirs() }
        val originalFile = File(dir, "original.jpg")

        // Write JPEG; for Ultra HDR (JPEG_R) skip Bitmap re-encode so the 10-bit gainmap stays intact!
        originalFile.writeBytes(jpegBytes)
        if (!specs.isUltraHdr) {
            val exifOrientation = readExifRotation(originalFile.absolutePath)
            val totalRotation = (exifOrientation + rotationCorrectionDeg) % 360
            if (totalRotation != 0) {
                val decoded = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
                if (decoded != null) {
                    val matrix = Matrix().apply { postRotate(totalRotation.toFloat()) }
                    val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
                    FileOutputStream(originalFile).use { out ->
                        rotated.compress(Bitmap.CompressFormat.JPEG, 96, out)
                    }
                    if (rotated != decoded) decoded.recycle()
                    rotated.recycle()
                }
            }
        }

        val rawFile: File? = if (rawDngBytes != null && rawDngBytes.isNotEmpty()) {
            File(dir, "original.dng").also { it.writeBytes(rawDngBytes) }
        } else null

        val thumbFile = File(dir, "thumb.jpg")
        createThumbnail(originalFile, thumbFile, maxEdge = 480)

        val record = CapturedPhotoRecord(
            id = id,
            originalPath = originalFile.absolutePath,
            rawDngPath = rawFile?.absolutePath,
            thumbPath = thumbFile.absolutePath,
            recipe = initialRecipe,
            specs = specs,
            createdAt = System.currentTimeMillis()
        )
        writeJsonFiles(dir, record)
        record
    }

    suspend fun importFromUri(uri: Uri, defaultRecipe: EditRecipe): CapturedPhotoRecord? =
        withContext(Dispatchers.IO) {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return@withContext null
            val tmpFile = File.createTempFile("import_", ".jpg", context.cacheDir)
            try {
                tmpFile.writeBytes(bytes)
                val exif = runCatching { ExifInterface(tmpFile.absolutePath) }.getOrNull()
                val focal35 = exif?.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, 0) ?: 0
                val fNumber = exif?.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0) ?: 0.0
                val iso = exif?.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0) ?: 0
                val exposure = exif?.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0) ?: 0.0
                val model = exif?.getAttribute(ExifInterface.TAG_MODEL)?.take(18)?.uppercase() ?: "IMPORTED"
                val shutterStr = if (exposure > 0) {
                    Edge50UltraProfile.formatShutter((exposure * 1_000_000_000.0).toLong())
                } else "Auto"
                val specs = ShotExifSpecs(
                    deviceLabel = model,
                    lensName = "GALLERY",
                    focalEqMm = if (focal35 > 0) focal35 else 23,
                    aperture = if (fNumber > 0) String.format(Locale.US, "f/%.1f", fNumber) else "f/1.6",
                    shutterLabel = shutterStr,
                    iso = if (iso > 0) iso else 100,
                    evLabel = "EV 0.0",
                    captureTimeMillis = System.currentTimeMillis(),
                    isImported = true
                )
                saveCapture(bytes, specs, defaultRecipe)
            } finally {
                tmpFile.delete()
            }
        }

    suspend fun updateRecipe(record: CapturedPhotoRecord, newRecipe: EditRecipe): CapturedPhotoRecord =
        withContext(Dispatchers.IO) {
            val updated = record.copy(recipe = newRecipe)
            val dir = File(capturesDir, record.id)
            if (dir.exists()) {
                writeJsonFiles(dir, updated)
                // Re-render lightweight thumbnail reflecting the saved film look
                val src = loadScaledBitmap(record.originalPath, maxEdge = 480)
                if (src != null) {
                    val popped = AiProGradeEngine.applySubjectPop(src, newRecipe.subjectPop)
                    val edited = FilmLabEngine.render(popped, newRecipe, record.specs, isPreview = true)
                    FileOutputStream(File(record.thumbPath)).use { out ->
                        edited.compress(Bitmap.CompressFormat.JPEG, 86, out)
                    }
                    if (popped !== src) popped.recycle()
                    if (edited != src) src.recycle()
                    edited.recycle()
                }
            }
            updated
        }

    suspend fun loadAll(): List<CapturedPhotoRecord> = withContext(Dispatchers.IO) {
        val dirs = capturesDir.listFiles()?.filter { it.isDirectory } ?: return@withContext emptyList()
        dirs.mapNotNull { dir -> readRecord(dir) }.sortedByDescending { it.createdAt }
    }

    suspend fun deleteRecord(record: CapturedPhotoRecord) = withContext(Dispatchers.IO) {
        File(capturesDir, record.id).deleteRecursively()
    }

    suspend fun exportBurstFramesToGallery(
        record: CapturedPhotoRecord,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Int = withContext(Dispatchers.IO) {
        val frames = record.burstFrames
        if (frames.isEmpty()) return@withContext 0
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val resolver = context.contentResolver
        var saved = 0
        frames.forEachIndexed { idx, frame ->
            val srcFile = File(frame.filePath)
            if (!srcFile.exists()) {
                onProgress(idx + 1, frames.size)
                return@forEachIndexed
            }
            val rank = idx + 1
            val filename = "FRAME50_${stamp}_BURST_${rank}_S${frame.score.totalScore.toInt()}.jpg"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Frame50")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val uri = runCatching { resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) }.getOrNull()
            if (uri != null) {
                val ok = runCatching {
                    resolver.openOutputStream(uri)?.use { out ->
                        srcFile.inputStream().use { inp -> inp.copyTo(out) }
                    }
                    true
                }.getOrDefault(false)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    runCatching { resolver.update(uri, values, null, null) }
                }
                if (ok) saved++
            }
            onProgress(idx + 1, frames.size)
        }
        saved
    }

    suspend fun exportToGallery(record: CapturedPhotoRecord, recipe: EditRecipe): Uri? =
        withContext(Dispatchers.IO) {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val isUnmodified = recipe.isDefaultEdits

            val copyRawUltraHdr = record.specs.isUltraHdr && isUnmodified
            val suffix = if (copyRawUltraHdr) "UHDR" else recipe.lookId.uppercase()
            val filename = "FRAME50_${stamp}_${suffix}.jpg"

            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Frame50")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }

            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                if (copyRawUltraHdr) {
                    val orig = File(record.originalPath)
                    if (orig.exists()) {
                        resolver.openOutputStream(uri)?.use { out ->
                            orig.inputStream().use { inp -> inp.copyTo(out) }
                        }
                    }
                } else {
                    val src = loadScaledBitmap(record.originalPath, maxEdge = 3200) ?: run {
                        resolver.delete(uri, null, null)
                        return@withContext null
                    }
                    val popped = AiProGradeEngine.applySubjectPop(src, recipe.subjectPop)
                    val rendered = FilmLabEngine.render(popped, recipe, record.specs, isPreview = false)
                    if (popped !== src && popped !== rendered) popped.recycle()
                    if (rendered != src) src.recycle()

                    // Preserve Ultra HDR 10-bit gainmap on edited exports when framing stays uncropped and aspect matches (API 34+)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                        record.specs.isUltraHdr &&
                        recipe.frameStyle == FrameStyle.PLAIN &&
                        recipe.aspectCrop == null
                    ) {
                        runCatching {
                            val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                            val gmSrc = BitmapFactory.decodeFile(record.originalPath, opts)
                            val gm = gmSrc?.gainmap
                            if (gm != null) {
                                val gc = gm.gainmapContents
                                val gmAspect = gc.width.toFloat() / gc.height.coerceAtLeast(1)
                                val outAspect = rendered.width.toFloat() / rendered.height.coerceAtLeast(1)
                                if (kotlin.math.abs(gmAspect - outAspect) < 0.05f) {
                                    rendered.gainmap = gm
                                }
                            }
                            gmSrc?.recycle()
                        }
                    }

                    resolver.openOutputStream(uri)?.use { out ->
                        rendered.compress(Bitmap.CompressFormat.JPEG, 97, out)
                    }
                    rendered.recycle()
                    // Preserve original EXIF metadata (make, model, exposure, ISO, focal length, date, GPS if present)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        runCatching {
                            resolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                                val tmpCopy = File(exportsCacheDir, "exif_tmp_${System.currentTimeMillis()}.jpg")
                                try {
                                    resolver.openInputStream(uri)?.use { inp -> tmpCopy.writeBytes(inp.readBytes()) }
                                    if (tmpCopy.exists() && tmpCopy.length() > 0L) {
                                        copyExifTags(File(record.originalPath), tmpCopy)
                                        java.io.FileOutputStream(pfd.fileDescriptor).use { fout ->
                                            tmpCopy.inputStream().use { inp -> inp.copyTo(fout) }
                                        }
                                    }
                                } finally {
                                    tmpCopy.delete()
                                }
                            }
                        }
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }
            }

            // Also copy DNG sidecar if present
            if (record.rawDngPath != null) {
                val dngFile = File(record.rawDngPath)
                if (dngFile.exists()) {
                    val dngValues = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, "FRAME50_${stamp}.dng")
                        put(MediaStore.Images.Media.MIME_TYPE, "image/x-adobe-dng")
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Frame50")
                            put(MediaStore.Images.Media.IS_PENDING, 1)
                        }
                    }
                    val dngUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, dngValues)
                    if (dngUri != null) {
                        resolver.openOutputStream(dngUri)?.use { out ->
                            dngFile.inputStream().use { it.copyTo(out) }
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            dngValues.clear()
                            dngValues.put(MediaStore.Images.Media.IS_PENDING, 0)
                            resolver.update(dngUri, dngValues, null, null)
                        }
                    }
                }
            }
            uri
        }

    suspend fun createShareIntent(record: CapturedPhotoRecord, recipe: EditRecipe): Intent? =
        withContext(Dispatchers.IO) {
            val src = loadScaledBitmap(record.originalPath, maxEdge = 2048) ?: return@withContext null
            val popped = AiProGradeEngine.applySubjectPop(src, recipe.subjectPop)
            val rendered = FilmLabEngine.render(popped, recipe, record.specs, isPreview = false)
            if (popped !== src && popped !== rendered) popped.recycle()
            if (rendered != src) src.recycle()

            val outFile = File(exportsCacheDir, "share_${record.id}.jpg")
            FileOutputStream(outFile).use { out ->
                rendered.compress(Bitmap.CompressFormat.JPEG, 94, out)
            }
            rendered.recycle()
            copyExifTags(File(record.originalPath), outFile)

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile
            )
            Intent(Intent.ACTION_SEND).apply {
                type = "image/jpeg"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }

    suspend fun createMultiShareIntent(records: List<CapturedPhotoRecord>): Intent? =
        withContext(Dispatchers.IO) {
            if (records.isEmpty()) return@withContext null
            val uris = ArrayList<Uri>(records.size)
            records.forEach { rec ->
                val src = loadScaledBitmap(rec.originalPath, maxEdge = 2048) ?: return@forEach
                val popped = AiProGradeEngine.applySubjectPop(src, rec.recipe.subjectPop)
                val rendered = FilmLabEngine.render(popped, rec.recipe, rec.specs, isPreview = false)
                if (popped !== src && popped !== rendered) popped.recycle()
                if (rendered != src) src.recycle()
                val outFile = File(exportsCacheDir, "share_${rec.id}.jpg")
                FileOutputStream(outFile).use { out ->
                    rendered.compress(Bitmap.CompressFormat.JPEG, 92, out)
                }
                rendered.recycle()
                copyExifTags(File(rec.originalPath), outFile)
                uris.add(FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile))
            }
            if (uris.isEmpty()) return@withContext null
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "image/jpeg"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }

    suspend fun loadContactSheetTiles(
        records: List<CapturedPhotoRecord>,
        maxEdge: Int = 860
    ): List<Bitmap> = withContext(Dispatchers.IO) {
        records.mapNotNull { rec ->
            val src = loadScaledBitmap(rec.originalPath, maxEdge = maxEdge) ?: return@mapNotNull null
            val popped = AiProGradeEngine.applySubjectPop(src, rec.recipe.subjectPop)
            // Keep each tile's film look & crop, but drop nested outer borders so the film strip holds cleanly
            val tileRecipe = rec.recipe.copy(frameStyle = FrameStyle.PLAIN)
            val rendered = FilmLabEngine.render(popped, tileRecipe, rec.specs, isPreview = true)
            if (popped !== src && popped !== rendered) popped.recycle()
            if (rendered !== src) src.recycle()
            rendered
        }
    }

    suspend fun exportContactSheetToGallery(
        records: List<CapturedPhotoRecord>,
        options: com.framedmoto.camera.editor.ContactSheetOptions
    ): Uri? = withContext(Dispatchers.IO) {
        val subset = records.take(options.layout.capacity)
        if (subset.isEmpty()) return@withContext null
        val tiles = loadContactSheetTiles(subset, maxEdge = 920)
        if (tiles.isEmpty()) return@withContext null
        val sheet = try {
            com.framedmoto.camera.editor.ContactSheetRenderer.render(
                tiles = tiles,
                specs = subset.map { it.specs },
                options = options,
                isPreview = false
            )
        } finally {
            tiles.forEach { if (!it.isRecycled) it.recycle() }
        }

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val filename = "FRAME50_SHEET_${stamp}.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Frame50")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri != null) {
            runCatching {
                resolver.openOutputStream(uri)?.use { out ->
                    sheet.compress(Bitmap.CompressFormat.JPEG, 96, out)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                runCatching { resolver.update(uri, values, null, null) }
            }
        }
        sheet.recycle()
        uri
    }

    suspend fun createContactSheetShareIntent(
        records: List<CapturedPhotoRecord>,
        options: com.framedmoto.camera.editor.ContactSheetOptions
    ): Intent? = withContext(Dispatchers.IO) {
        val subset = records.take(options.layout.capacity)
        if (subset.isEmpty()) return@withContext null
        val tiles = loadContactSheetTiles(subset, maxEdge = 860)
        if (tiles.isEmpty()) return@withContext null
        val sheet = try {
            com.framedmoto.camera.editor.ContactSheetRenderer.render(
                tiles = tiles,
                specs = subset.map { it.specs },
                options = options,
                isPreview = false
            )
        } finally {
            tiles.forEach { if (!it.isRecycled) it.recycle() }
        }
        val outFile = File(exportsCacheDir, "contact_sheet_${System.currentTimeMillis()}.jpg")
        FileOutputStream(outFile).use { out ->
            sheet.compress(Bitmap.CompressFormat.JPEG, 94, out)
        }
        sheet.recycle()
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            outFile
        )
        Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    suspend fun deleteBurstFrames(
        record: CapturedPhotoRecord,
        removeIndices: Set<Int>
    ): CapturedPhotoRecord = withContext(Dispatchers.IO) {
        if (removeIndices.isEmpty()) return@withContext record
        val remaining = record.burstFrames.filterIndexed { idx, _ -> idx !in removeIndices }
        if (remaining.isEmpty()) return@withContext record
        record.burstFrames.forEachIndexed { idx, f ->
            if (idx in removeIndices) {
                runCatching { File(f.filePath).delete() }
                runCatching { File(f.thumbPath).delete() }
            }
        }
        val reindexed = remaining.mapIndexed { newIdx, f -> f.copy(index = newIdx) }
        val dir = File(capturesDir, record.id)
        val updated = record.copy(burstFrames = reindexed)
        writeBurstFramesJson(dir, reindexed)
        writeJsonFiles(dir, updated)
        updated
    }

    suspend fun exportSelectedBurstFrames(
        record: CapturedPhotoRecord,
        indices: Set<Int>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Int = withContext(Dispatchers.IO) {
        val subset = record.burstFrames.filterIndexed { idx, _ -> idx in indices }
        if (subset.isEmpty()) return@withContext 0
        exportBurstFramesToGallery(record.copy(burstFrames = subset), onProgress)
    }

    fun loadScaledBitmap(path: String, maxEdge: Int): Bitmap? {
        val file = File(path)
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        val largest = maxOf(bounds.outWidth, bounds.outHeight)
        while (largest / sample > maxEdge * 1.4f) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(path, opts) ?: return null
        val exifRot = readExifRotation(path)
        val raw = if (exifRot != 0) {
            val matrix = Matrix().apply { postRotate(exifRot.toFloat()) }
            val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            if (rotated !== decoded) decoded.recycle()
            rotated
        } else {
            decoded
        }
        val maxSide = maxOf(raw.width, raw.height)
        if (maxSide <= maxEdge) return raw
        val scale = maxEdge.toFloat() / maxSide
        val w = (raw.width * scale).toInt().coerceAtLeast(1)
        val h = (raw.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(raw, w, h, true)
        if (scaled != raw) raw.recycle()
        return scaled
    }

    private fun createThumbnail(source: File, target: File, maxEdge: Int) {
        val bmp = loadScaledBitmap(source.absolutePath, maxEdge) ?: return
        FileOutputStream(target).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
        }
        bmp.recycle()
    }

    private fun readExifRotation(path: String): Int {
        return runCatching {
            when (ExifInterface(path).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        }.getOrDefault(0)
    }

    private fun writeJsonFiles(dir: File, record: CapturedPhotoRecord) {
        val r = record.recipe
        val recipeJson = JSONObject().apply {
            put("lookId", r.lookId)
            put("lookStrength", r.lookStrength)
            put("exposure", r.exposure)
            put("contrast", r.contrast)
            put("highlights", r.highlights)
            put("shadows", r.shadows)
            put("whites", r.whites)
            put("blacks", r.blacks)
            put("fade", r.fade)
            put("temperature", r.temperature)
            put("tint", r.tint)
            put("saturation", r.saturation)
            put("vibrance", r.vibrance)
            put("shadowTint", r.shadowTint)
            put("highlightTint", r.highlightTint)
            put("isMonochrome", r.isMonochrome)
            if (!r.hsl.isNeutral) {
                val hslObj = JSONObject()
                HslChannel.entries.forEach { ch ->
                    val a = r.hsl[ch]
                    if (!a.isNeutral) {
                        hslObj.put(ch.name, JSONArray().apply { put(a.hue); put(a.sat); put(a.lum) })
                    }
                }
                put("hsl", hslObj)
            }
            if (!r.shadowsGrade.isNeutral) {
                put("shadowsGrade", JSONArray().apply { put(r.shadowsGrade.hueDeg); put(r.shadowsGrade.sat); put(r.shadowsGrade.lum) })
            }
            if (!r.midtonesGrade.isNeutral) {
                put("midtonesGrade", JSONArray().apply { put(r.midtonesGrade.hueDeg); put(r.midtonesGrade.sat); put(r.midtonesGrade.lum) })
            }
            if (!r.highlightsGrade.isNeutral) {
                put("highlightsGrade", JSONArray().apply { put(r.highlightsGrade.hueDeg); put(r.highlightsGrade.sat); put(r.highlightsGrade.lum) })
            }
            if (r.gradingBalance != 0f) put("gradingBalance", r.gradingBalance)
            if (!r.curves.isNeutral) {
                val curvesObj = JSONObject()
                CurveChannel.entries.forEach { ch ->
                    val pts = r.curves[ch]
                    if (!ToneCurves.isIdentityCurve(pts)) {
                        val arr = JSONArray()
                        pts.forEach { p -> arr.put(JSONArray().apply { put(p.x); put(p.y) }) }
                        curvesObj.put(ch.name, arr)
                    }
                }
                put("curves", curvesObj)
            }
            if (!r.calibration.isNeutral) {
                val c = r.calibration
                put("calibration", JSONObject().apply {
                    put("shadowsTint", c.shadowsTint)
                    put("redHue", c.redHue); put("redSat", c.redSat)
                    put("greenHue", c.greenHue); put("greenSat", c.greenSat)
                    put("blueHue", c.blueHue); put("blueSat", c.blueSat)
                })
            }
            put("grain", r.grain)
            put("halation", r.halation)
            put("glow", r.glow)
            put("lightLeak", r.lightLeak)
            put("scratches", r.scratches)
            put("vignette", r.vignette)
            put("dust", r.dust)
            put("motionBlur", r.motionBlur)
            put("motionAngleDeg", r.motionAngleDeg)
            put("subjectPop", r.subjectPop)
            put("frameStyle", r.frameStyle.name)
            put("showDateStamp", r.showDateStamp)
            put("dateStampStyle", r.dateStampStyle.name)
            put("aspectCrop", r.aspectCrop?.name ?: "")
            put("seed", r.seed)
        }
        File(dir, "recipe.json").writeText(recipeJson.toString(2))

        val s = record.specs
        val metaJson = JSONObject().apply {
            put("id", record.id)
            put("createdAt", record.createdAt)
            put("hasRaw", record.rawDngPath != null)
            put("deviceLabel", s.deviceLabel)
            put("lensName", s.lensName)
            put("focalEqMm", s.focalEqMm)
            put("aperture", s.aperture)
            put("shutterLabel", s.shutterLabel)
            put("iso", s.iso)
            put("evLabel", s.evLabel)
            put("captureTimeMillis", s.captureTimeMillis)
            put("isRawCaptured", s.isRawCaptured)
            put("isImported", s.isImported)
            put("isUltraHdr", s.isUltraHdr)
            put("isNightVision", s.isNightVision)
            put("qualityMode", s.qualityMode)
            put("captureTag", s.captureTag)
            put("detectedScenes", JSONArray(s.detectedScenes))
        }
        File(dir, "metadata.json").writeText(metaJson.toString(2))
    }

    private suspend fun readRecord(dir: File): CapturedPhotoRecord? = runCatching {
        val original = File(dir, "original.jpg")
        val thumb = File(dir, "thumb.jpg")
        val metaFile = File(dir, "metadata.json")
        if (!original.exists() || !metaFile.exists()) return null

        val m = JSONObject(metaFile.readText())
        val scenesArr = m.optJSONArray("detectedScenes")
        val parsedScenes = if (scenesArr != null) {
            (0 until scenesArr.length()).mapNotNull { idx -> scenesArr.optString(idx).takeIf { it.isNotBlank() } }
        } else emptyList()
        val specs = ShotExifSpecs(
            deviceLabel = m.optString("deviceLabel", "EDGE 50 ULTRA"),
            lensName = m.optString("lensName", "OV50H"),
            focalEqMm = m.optInt("focalEqMm", 23),
            aperture = m.optString("aperture", "f/1.6"),
            shutterLabel = m.optString("shutterLabel", "1/125s"),
            iso = m.optInt("iso", 100),
            evLabel = m.optString("evLabel", "EV 0.0"),
            captureTimeMillis = m.optLong("captureTimeMillis", m.optLong("createdAt")),
            isRawCaptured = m.optBoolean("isRawCaptured", false),
            isImported = m.optBoolean("isImported", false),
            isUltraHdr = m.optBoolean("isUltraHdr", false),
            isNightVision = m.optBoolean("isNightVision", false),
            qualityMode = m.optString("qualityMode", ""),
            captureTag = m.optString("captureTag", ""),
            detectedScenes = parsedScenes
        )

        val recipeFile = File(dir, "recipe.json")
        val recipe = if (recipeFile.exists()) {
            val j = JSONObject(recipeFile.readText())
            var hsl = HslMixer()
            j.optJSONObject("hsl")?.let { hslObj ->
                HslChannel.entries.forEach { ch ->
                    hslObj.optJSONArray(ch.name)?.let { a ->
                        if (a.length() >= 3) {
                            hsl = hsl.withChannel(
                                ch,
                                HslAdjustment(
                                    hue = a.optDouble(0, 0.0).toFloat(),
                                    sat = a.optDouble(1, 0.0).toFloat(),
                                    lum = a.optDouble(2, 0.0).toFloat()
                                )
                            )
                        }
                    }
                }
            }
            fun parseWheel(key: String): ColorWheelGrade {
                val a = j.optJSONArray(key) ?: return ColorWheelGrade()
                if (a.length() < 3) return ColorWheelGrade()
                return ColorWheelGrade(
                    hueDeg = a.optDouble(0, 0.0).toFloat(),
                    sat = a.optDouble(1, 0.0).toFloat(),
                    lum = a.optDouble(2, 0.0).toFloat()
                )
            }
            var curves = ToneCurves()
            j.optJSONObject("curves")?.let { curvesObj ->
                CurveChannel.entries.forEach { ch ->
                    curvesObj.optJSONArray(ch.name)?.let { arr ->
                        val pts = (0 until arr.length()).mapNotNull { idx ->
                            val pair = arr.optJSONArray(idx) ?: return@mapNotNull null
                            if (pair.length() < 2) null
                            else CurvePoint(
                                pair.optDouble(0, 0.0).toFloat().coerceIn(0f, 1f),
                                pair.optDouble(1, 0.0).toFloat().coerceIn(0f, 1f)
                            )
                        }.sortedBy { it.x }
                        if (pts.size >= 2) curves = curves.withChannel(ch, pts)
                    }
                }
            }
            val calibration = j.optJSONObject("calibration")?.let { c ->
                CameraCalibration(
                    shadowsTint = c.optDouble("shadowsTint", 0.0).toFloat(),
                    redHue = c.optDouble("redHue", 0.0).toFloat(),
                    redSat = c.optDouble("redSat", 0.0).toFloat(),
                    greenHue = c.optDouble("greenHue", 0.0).toFloat(),
                    greenSat = c.optDouble("greenSat", 0.0).toFloat(),
                    blueHue = c.optDouble("blueHue", 0.0).toFloat(),
                    blueSat = c.optDouble("blueSat", 0.0).toFloat()
                )
            } ?: CameraCalibration()
            EditRecipe(
                lookId = j.optString("lookId", "natural"),
                lookStrength = j.optDouble("lookStrength", 1.0).toFloat().coerceIn(0f, 1f),
                exposure = j.optDouble("exposure", 0.0).toFloat(),
                contrast = j.optDouble("contrast", 0.0).toFloat(),
                highlights = j.optDouble("highlights", 0.0).toFloat(),
                shadows = j.optDouble("shadows", 0.0).toFloat(),
                whites = j.optDouble("whites", 0.0).toFloat(),
                blacks = j.optDouble("blacks", 0.0).toFloat(),
                fade = j.optDouble("fade", 0.0).toFloat(),
                temperature = j.optDouble("temperature", 0.0).toFloat(),
                tint = j.optDouble("tint", 0.0).toFloat(),
                saturation = j.optDouble("saturation", 0.0).toFloat(),
                vibrance = j.optDouble("vibrance", 0.0).toFloat(),
                shadowTint = j.optDouble("shadowTint", 0.0).toFloat(),
                highlightTint = j.optDouble("highlightTint", 0.0).toFloat(),
                isMonochrome = j.optBoolean("isMonochrome", false),
                hsl = hsl,
                shadowsGrade = parseWheel("shadowsGrade"),
                midtonesGrade = parseWheel("midtonesGrade"),
                highlightsGrade = parseWheel("highlightsGrade"),
                gradingBalance = j.optDouble("gradingBalance", 0.0).toFloat(),
                curves = curves,
                calibration = calibration,
                grain = j.optDouble("grain", 0.0).toFloat(),
                halation = j.optDouble("halation", 0.0).toFloat(),
                glow = j.optDouble("glow", 0.0).toFloat(),
                lightLeak = j.optDouble("lightLeak", 0.0).toFloat(),
                scratches = j.optDouble("scratches", 0.0).toFloat(),
                vignette = j.optDouble("vignette", 0.0).toFloat(),
                dust = j.optDouble("dust", 0.0).toFloat(),
                motionBlur = j.optDouble("motionBlur", 0.0).toFloat(),
                motionAngleDeg = j.optDouble("motionAngleDeg", 0.0).toFloat(),
                subjectPop = j.optDouble("subjectPop", 0.0).toFloat(),
                frameStyle = runCatching {
                    FrameStyle.valueOf(j.optString("frameStyle", FrameStyle.PLAIN.name))
                }.getOrDefault(FrameStyle.PLAIN),
                showDateStamp = j.optBoolean("showDateStamp", false),
                dateStampStyle = runCatching {
                    DateStampStyle.valueOf(j.optString("dateStampStyle", DateStampStyle.CLASSIC_YMD.name))
                }.getOrDefault(DateStampStyle.CLASSIC_YMD),
                aspectCrop = j.optString("aspectCrop", "").takeIf { it.isNotEmpty() }?.let {
                    runCatching { AspectRatioMode.valueOf(it) }.getOrNull()
                },
                seed = j.optInt("seed", 42)
            )
        } else EditRecipe()

        val rawDng = File(dir, "original.dng").takeIf { it.exists() }?.absolutePath
        // Auto-repair pre-existing UHDR thumbnails created before EXIF orientation decode was added
        if (specs.isUltraHdr && thumb.exists()) {
            val origRot = readExifRotation(original.absolutePath)
            if (origRot == 90 || origRot == 270) {
                val origB = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(original.absolutePath, origB)
                val thumbB = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(thumb.absolutePath, thumbB)
                val origIsLand = origB.outWidth > origB.outHeight
                val thumbIsLand = thumbB.outWidth > thumbB.outHeight
                // When EXIF rotates 90/270, upright thumbnail orientation must be opposite raw storage orientation
                if (origIsLand == thumbIsLand && origB.outWidth > 0 && thumbB.outWidth > 0) {
                    val src = loadScaledBitmap(original.absolutePath, maxEdge = 480)
                    if (src != null) {
                        val popped = AiProGradeEngine.applySubjectPop(src, recipe.subjectPop)
                        val edited = FilmLabEngine.render(popped, recipe, specs, isPreview = true)
                        FileOutputStream(thumb).use { out ->
                            edited.compress(Bitmap.CompressFormat.JPEG, 86, out)
                        }
                        if (popped !== src && popped !== edited) popped.recycle()
                        if (edited !== src) src.recycle()
                        edited.recycle()
                    }
                }
            }
        }
        CapturedPhotoRecord(
            id = m.optString("id", dir.name),
            originalPath = original.absolutePath,
            rawDngPath = rawDng,
            thumbPath = if (thumb.exists()) thumb.absolutePath else original.absolutePath,
            recipe = recipe,
            specs = specs,
            createdAt = m.optLong("createdAt", System.currentTimeMillis()),
            burstFrames = readBurstFrames(dir)
        )
    }.getOrNull()

    suspend fun saveBurstCapture(
        burstResult: Camera2Controller.BurstResult,
        initialRecipe: EditRecipe
    ): CapturedPhotoRecord = withContext(Dispatchers.IO) {
        val id = "f50_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
        val dir = File(capturesDir, id).apply { mkdirs() }
        val burstDir = File(dir, "burst").apply { mkdirs() }

        // Process all kept burst frames in parallel (rename + single-decode EXIF bake & thumb)
        val savedFrames = coroutineScope {
            burstResult.topCandidates.mapIndexed { idx, cand ->
                async(Dispatchers.IO) {
                    val target = File(burstDir, "frame_$idx.jpg")
                    val thumb = File(burstDir, "thumb_$idx.jpg")
                    if (!cand.tempFile.renameTo(target)) {
                        cand.tempFile.copyTo(target, overwrite = true)
                        cand.tempFile.delete()
                    }
                    bakeExifRotationAndThumbnail(target, thumb, maxThumbEdge = 360)
                    BurstSavedFrame(
                        index = idx,
                        filePath = target.absolutePath,
                        thumbPath = thumb.absolutePath,
                        score = cand.score,
                        iso = cand.iso,
                        shutterLabel = cand.shutterLabel
                    )
                }
            }.awaitAll()
        }
        // Remove empty temp burst folder
        burstResult.topCandidates.firstOrNull()?.tempFile?.parentFile?.deleteRecursively()

        // Winner (#0, highest score) becomes original.jpg (kept permanently untouched)
        val originalFile = File(dir, "original.jpg")
        val thumbFile = File(dir, "thumb.jpg")
        val bestFile = File(savedFrames.first().filePath)
        coroutineScope {
            val copyJob = async(Dispatchers.IO) { bestFile.copyTo(originalFile, overwrite = true) }
            val thumbJob = async(Dispatchers.IO) { createThumbnail(bestFile, thumbFile, maxEdge = 480) }
            copyJob.await()
            thumbJob.await()
        }

        val record = CapturedPhotoRecord(
            id = id,
            originalPath = originalFile.absolutePath,
            rawDngPath = null,
            thumbPath = thumbFile.absolutePath,
            recipe = initialRecipe,
            specs = burstResult.specs,
            createdAt = System.currentTimeMillis(),
            burstFrames = savedFrames
        )
        writeJsonFiles(dir, record)
        writeBurstFramesJson(dir, savedFrames)
        record
    }

    suspend fun updateBurstRanking(
        record: CapturedPhotoRecord,
        rankedFrames: List<BurstSavedFrame>
    ): CapturedPhotoRecord = withContext(Dispatchers.IO) {
        if (rankedFrames.isEmpty()) return@withContext record
        val dir = File(capturesDir, record.id)
        val prevBestPath = record.burstFrames.firstOrNull()?.filePath
        val best = rankedFrames.first()
        // Only rewrite original.jpg & thumb.jpg if ML Kit face ranking promoted a different winner
        if (best.filePath != prevBestPath) {
            val originalFile = File(dir, "original.jpg")
            File(best.filePath).copyTo(originalFile, overwrite = true)
            createThumbnail(originalFile, File(dir, "thumb.jpg"), maxEdge = 480)
        }
        val updatedSpecs = record.specs.copy(iso = best.iso, shutterLabel = best.shutterLabel)
        val updated = record.copy(
            specs = updatedSpecs,
            burstFrames = rankedFrames
        )
        writeJsonFiles(dir, updated)
        writeBurstFramesJson(dir, rankedFrames)
        updated
    }

    suspend fun selectBurstFrame(
        record: CapturedPhotoRecord,
        chosenFrame: BurstSavedFrame
    ): CapturedPhotoRecord = withContext(Dispatchers.IO) {
        val dir = File(capturesDir, record.id)
        val originalFile = File(dir, "original.jpg")
        File(chosenFrame.filePath).copyTo(originalFile, overwrite = true)
        val thumbFile = File(dir, "thumb.jpg")
        createThumbnail(originalFile, thumbFile, maxEdge = 480)
        val updatedSpecs = record.specs.copy(
            iso = chosenFrame.iso,
            shutterLabel = chosenFrame.shutterLabel
        )
        val updated = record.copy(specs = updatedSpecs)
        writeJsonFiles(dir, updated)
        updated
    }

    /**
     * Always preserves the original capture untouched by saving every computational edit
     * (Merge HDR/Denoise, Auto+Sharpen, Portrait Blur, LiteRT AI Enhance) as a new record/file.
     */
    suspend fun saveDerivedEditAsNewRecord(
        sourceRecord: CapturedPhotoRecord,
        editedBitmap: Bitmap,
        tagLabel: String,
        keepRecipe: Boolean = false
    ): CapturedPhotoRecord = withContext(Dispatchers.IO) {
        val id = "f50_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
        val dir = File(capturesDir, id).apply { mkdirs() }
        val originalFile = File(dir, "original.jpg")
        FileOutputStream(originalFile).use { out ->
            editedBitmap.compress(Bitmap.CompressFormat.JPEG, 97, out)
        }
        copyExifTags(File(sourceRecord.originalPath), originalFile)
        val thumbFile = File(dir, "thumb.jpg")
        createThumbnail(originalFile, thumbFile, maxEdge = 480)

        val cleanBaseName = sourceRecord.specs.lensName.substringBefore(" · ")
        val updatedSpecs = sourceRecord.specs.copy(
            lensName = "$cleanBaseName · $tagLabel",
            captureTimeMillis = System.currentTimeMillis(),
            isRawCaptured = false,
            captureTag = tagLabel
        )
        val recipe = if (keepRecipe) sourceRecord.recipe else EditRecipe(
            aspectCrop = sourceRecord.recipe.aspectCrop,
            seed = sourceRecord.recipe.seed
        )
        val newRecord = CapturedPhotoRecord(
            id = id,
            originalPath = originalFile.absolutePath,
            rawDngPath = null,
            thumbPath = thumbFile.absolutePath,
            recipe = recipe,
            specs = updatedSpecs,
            createdAt = System.currentTimeMillis(),
            burstFrames = emptyList()
        )
        writeJsonFiles(dir, newRecord)
        newRecord
    }

    private fun copyExifTags(src: File, dst: File) {
        if (!src.exists() || !dst.exists()) return
        runCatching {
            val from = ExifInterface(src.absolutePath)
            val to = ExifInterface(dst.absolutePath)
            val tags = arrayOf(
                ExifInterface.TAG_MAKE,
                ExifInterface.TAG_MODEL,
                ExifInterface.TAG_DATETIME,
                ExifInterface.TAG_DATETIME_ORIGINAL,
                ExifInterface.TAG_DATETIME_DIGITIZED,
                ExifInterface.TAG_EXPOSURE_TIME,
                ExifInterface.TAG_F_NUMBER,
                ExifInterface.TAG_APERTURE_VALUE,
                ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
                ExifInterface.TAG_FOCAL_LENGTH,
                ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
                ExifInterface.TAG_WHITE_BALANCE,
                ExifInterface.TAG_FLASH,
                ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
                ExifInterface.TAG_METERING_MODE,
                ExifInterface.TAG_COLOR_SPACE,
                ExifInterface.TAG_GPS_LATITUDE,
                ExifInterface.TAG_GPS_LATITUDE_REF,
                ExifInterface.TAG_GPS_LONGITUDE,
                ExifInterface.TAG_GPS_LONGITUDE_REF,
                ExifInterface.TAG_GPS_ALTITUDE,
                ExifInterface.TAG_GPS_ALTITUDE_REF
            )
            var changed = false
            for (tag in tags) {
                val v = from.getAttribute(tag)
                if (!v.isNullOrEmpty()) {
                    to.setAttribute(tag, v)
                    changed = true
                }
            }
            if (changed) {
                to.setAttribute(ExifInterface.TAG_SOFTWARE, "Frame50 2.0")
                to.saveAttributes()
            }
        }
    }

    /**
     * Bakes EXIF rotation into JPEG pixels (only when EXIF orientation != 0) AND generates the
     * thumbnail from the same in-memory rotated bitmap to avoid decoding the full JPEG twice.
     */
    private fun bakeExifRotationAndThumbnail(file: File, thumbFile: File, maxThumbEdge: Int) {
        val rot = readExifRotation(file.absolutePath)
        if (rot == 0) {
            createThumbnail(file, thumbFile, maxEdge = maxThumbEdge)
            return
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath)
        if (decoded == null) {
            createThumbnail(file, thumbFile, maxEdge = maxThumbEdge)
            return
        }
        val matrix = Matrix().apply { postRotate(rot.toFloat()) }
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (rotated !== decoded) decoded.recycle()
        try {
            FileOutputStream(file).use { out ->
                rotated.compress(Bitmap.CompressFormat.JPEG, 95, out)
            }
            val maxSide = maxOf(rotated.width, rotated.height)
            val thumbBmp = if (maxSide > maxThumbEdge) {
                val scale = maxThumbEdge.toFloat() / maxSide
                Bitmap.createScaledBitmap(
                    rotated,
                    (rotated.width * scale).toInt().coerceAtLeast(1),
                    (rotated.height * scale).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                rotated
            }
            try {
                FileOutputStream(thumbFile).use { out ->
                    thumbBmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
                }
            } finally {
                if (thumbBmp !== rotated) thumbBmp.recycle()
            }
        } finally {
            rotated.recycle()
        }
    }

    private fun writeBurstFramesJson(dir: File, frames: List<BurstSavedFrame>) {
        if (frames.isEmpty()) return
        val arr = JSONArray()
        frames.forEach { f ->
            arr.put(
                JSONObject().apply {
                    put("index", f.index)
                    put("filePath", f.filePath)
                    put("thumbPath", f.thumbPath)
                    put("iso", f.iso)
                    put("shutterLabel", f.shutterLabel)
                    put("totalScore", f.score.totalScore)
                    put("sharpnessScore", f.score.sharpnessScore)
                    put("exposureScore", f.score.exposureScore)
                    put("motionStabilityScore", f.score.motionStabilityScore)
                    put("faceCount", f.score.faceCount)
                    f.score.eyesOpenScore?.let { put("eyesOpenScore", it) }
                    f.score.smileScore?.let { put("smileScore", it) }
                }
            )
        }
        File(dir, "burst_meta.json").writeText(arr.toString(2))
    }

    private fun readBurstFrames(dir: File): List<BurstSavedFrame> {
        val file = File(dir, "burst_meta.json")
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).mapNotNull { i ->
                val j = arr.getJSONObject(i)
                val fp = j.optString("filePath", "")
                if (fp.isEmpty() || !File(fp).exists()) return@mapNotNull null
                val tp = j.optString("thumbPath", fp)
                BurstSavedFrame(
                    index = j.optInt("index", i),
                    filePath = fp,
                    thumbPath = if (File(tp).exists()) tp else fp,
                    iso = j.optInt("iso", 100),
                    shutterLabel = j.optString("shutterLabel", "1/125s"),
                    score = BurstFrameScore(
                        totalScore = j.optDouble("totalScore", 0.0).toFloat(),
                        sharpnessScore = j.optDouble("sharpnessScore", 0.0).toFloat(),
                        exposureScore = j.optDouble("exposureScore", 0.0).toFloat(),
                        motionStabilityScore = j.optDouble("motionStabilityScore", 1.0).toFloat(),
                        eyesOpenScore = if (j.has("eyesOpenScore")) j.optDouble("eyesOpenScore").toFloat() else null,
                        smileScore = if (j.has("smileScore")) j.optDouble("smileScore").toFloat() else null,
                        faceCount = j.optInt("faceCount", 0)
                    )
                )
            }
        }.getOrDefault(emptyList())
    }
}
