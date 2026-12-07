package com.example.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.model.BoundingBox
import com.example.model.DetectedObject
import com.example.model.ObjectCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object ImageStorageHelper {
    private const val MAX_DIMENSION_PX = 1440
    private const val LIVE_FRAME_MAX_PX = 768
    private const val JPEG_QUALITY = 86

    suspend fun loadScaledBitmapFromUri(context: Context, uri: Uri): Bitmap? =
        withContext(Dispatchers.IO) {
            runCatching {
                val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, boundsOptions)
                }

                val sampleSize = calculateInSampleSize(
                    boundsOptions.outWidth,
                    boundsOptions.outHeight,
                    MAX_DIMENSION_PX,
                    MAX_DIMENSION_PX
                )

                val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                val rawBitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOptions)
                } ?: return@withContext null

                val rotation = context.contentResolver.openInputStream(uri)?.use { stream ->
                    readExifRotation(ExifInterface(stream))
                } ?: 0

                val rotated = rotateIfNeeded(rawBitmap, rotation)
                scaleDownIfNeeded(rotated, MAX_DIMENSION_PX)
            }.getOrNull()
        }

    suspend fun loadScaledBitmapFromFile(path: String): Bitmap? =
        withContext(Dispatchers.IO) {
            runCatching {
                val file = File(path)
                if (!file.exists()) return@withContext null
                val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, boundsOptions)

                val sampleSize = calculateInSampleSize(
                    boundsOptions.outWidth,
                    boundsOptions.outHeight,
                    MAX_DIMENSION_PX,
                    MAX_DIMENSION_PX
                )

                val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                val rawBitmap = BitmapFactory.decodeFile(file.absolutePath, decodeOptions)
                    ?: return@withContext null
                val rotation = runCatching {
                    readExifRotation(ExifInterface(file.absolutePath))
                }.getOrDefault(0)
                val rotated = rotateIfNeeded(rawBitmap, rotation)
                scaleDownIfNeeded(rotated, MAX_DIMENSION_PX)
            }.getOrNull()
        }

    fun scaleForLiveInference(bitmap: Bitmap): Bitmap =
        scaleDownIfNeeded(bitmap, LIVE_FRAME_MAX_PX)

    fun cropNormalizedRegion(
        bitmap: Bitmap,
        box: BoundingBox,
        paddingFraction: Float = 0.08f
    ): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val padX = box.width * paddingFraction
        val padY = box.height * paddingFraction
        val left = ((box.left - padX).coerceIn(0f, 0.95f) * w).toInt()
        val top = ((box.top - padY).coerceIn(0f, 0.95f) * h).toInt()
        val right = ((box.right + padX).coerceIn(0.05f, 1f) * w).toInt().coerceAtLeast(left + 16)
        val bottom = ((box.bottom + padY).coerceIn(0.05f, 1f) * h).toInt().coerceAtLeast(top + 16)
        return Bitmap.createBitmap(
            bitmap,
            left.coerceIn(0, w - 1),
            top.coerceIn(0, h - 1),
            (right - left).coerceIn(1, w - left.coerceIn(0, w - 1)),
            (bottom - top).coerceIn(1, h - top.coerceIn(0, h - 1))
        )
    }

    fun renderAnnotatedEvidenceBitmap(
        original: Bitmap,
        objects: List<DetectedObject>
    ): Bitmap {
        val copy = original.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(copy)
        val w = copy.width.toFloat()
        val h = copy.height.toFloat()

        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (minOf(w, h) * 0.006f).coerceAtLeast(4f)
        }
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = (minOf(w, h) * 0.03f).coerceIn(24f, 44f)
            isFakeBoldText = true
        }

        objects.forEach { obj ->
            val color = categoryColorInt(obj.category)
            boxPaint.color = color
            bgPaint.color = Color.argb(215, Color.red(color), Color.green(color), Color.blue(color))

            val rect = RectF(
                obj.box.left * w,
                obj.box.top * h,
                obj.box.right * w,
                obj.box.bottom * h
            )
            canvas.drawRoundRect(rect, 12f, 12f, boxPaint)

            val labelText = "${obj.label} ${(obj.confidence * 100).toInt()}% [${obj.trackingId}]"
            val textWidth = textPaint.measureText(labelText)
            val pad = 12f
            val labelTop = (rect.top - textPaint.textSize - pad * 1.5f).coerceAtLeast(4f)
            val labelRect = RectF(
                rect.left.coerceAtLeast(4f),
                labelTop,
                (rect.left + textWidth + pad * 2f).coerceAtMost(w - 4f),
                labelTop + textPaint.textSize + pad
            )
            canvas.drawRoundRect(labelRect, 8f, 8f, bgPaint)
            canvas.drawText(labelText, labelRect.left + pad, labelRect.bottom - pad * 0.45f, textPaint)
        }
        return copy
    }

    suspend fun saveBitmapToVault(context: Context, bitmap: Bitmap): String =
        saveBitmapToFolder(context, bitmap, "scans", "scan")

    suspend fun saveBitmapToEvidence(
        context: Context,
        bitmap: Bitmap,
        prefix: String
    ): String = saveBitmapToFolder(context, bitmap, "evidence", prefix)

    private suspend fun saveBitmapToFolder(
        context: Context,
        bitmap: Bitmap,
        folder: String,
        prefix: String
    ): String = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, folder).apply { mkdirs() }
        val outFile = File(dir, "${prefix}_${System.currentTimeMillis()}.jpg")
        val scaled = scaleDownIfNeeded(bitmap, MAX_DIMENSION_PX)
        FileOutputStream(outFile).use { fos ->
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, fos)
        }
        outFile.absolutePath
    }

    fun createVideoFile(context: Context): File {
        val dir = File(context.filesDir, "videos").apply { mkdirs() }
        return File(dir, "video_${System.currentTimeMillis()}.mp4")
    }

    suspend fun copyUploadedFileToLocal(
        context: Context,
        uri: Uri,
        extension: String
    ): String? = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.filesDir, "evidence").apply { mkdirs() }
            val outFile = File(dir, "upload_${System.currentTimeMillis()}.$extension")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output)
                }
            }
            outFile.absolutePath
        }.getOrNull()
    }

    suspend fun extractVideoFrames(
        context: Context,
        uri: Uri,
        maxFrames: Int = 4
    ): List<Bitmap> = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        val frames = mutableListOf<Bitmap>()
        try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 4000L
            val step = (durationMs / (maxFrames + 1)).coerceAtLeast(500L)
            for (i in 1..maxFrames) {
                val timeUs = (i * step).coerceAtMost(durationMs) * 1000L
                val frame = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (frame != null) {
                    frames.add(scaleDownIfNeeded(frame, LIVE_FRAME_MAX_PX))
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { retriever.release() }
        }
        frames
    }

    suspend fun extractVideoThumbnail(
        context: Context,
        videoPath: String
    ): String? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(videoPath)
            val frame = retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return@withContext null
            saveBitmapToFolder(context, frame, "evidence", "vthumb")
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    suspend fun readDocumentTextPreview(
        context: Context,
        uri: Uri,
        maxChars: Int = 12_000
    ): String? = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                val text = reader.readText()
                if (text.length > maxChars) text.take(maxChars) else text
            }
        }.getOrNull()
    }

    fun createShareableUri(context: Context, filePath: String): Uri? = runCatching {
        val file = File(filePath)
        if (!file.exists()) return null
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }.getOrNull()

    fun writeReportShareFile(context: Context, title: String, content: String): Uri? = runCatching {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val safeName = title.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(32)
        val outFile = File(dir, "${safeName}_${System.currentTimeMillis()}.txt")
        outFile.writeText(content)
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
    }.getOrNull()

    fun deleteImageFile(path: String) {
        if (path.isBlank()) return
        runCatching {
            val file = File(path)
            if (file.exists()) file.delete()
        }
    }

    private fun categoryColorInt(category: ObjectCategory): Int = when (category) {
        ObjectCategory.PERSON, ObjectCategory.FACE -> Color.rgb(56, 189, 248) // Cyan
        ObjectCategory.CAR, ObjectCategory.BICYCLE, ObjectCategory.MOTORCYCLE,
        ObjectCategory.BUS, ObjectCategory.TRUCK, ObjectCategory.VEHICLE -> Color.rgb(251, 191, 36) // Amber
        ObjectCategory.TREE, ObjectCategory.FLOWER, ObjectCategory.GRASS,
        ObjectCategory.BUSH, ObjectCategory.PLANT -> Color.rgb(52, 211, 153) // Emerald
        ObjectCategory.UNKNOWN -> Color.rgb(248, 113, 113) // Coral Red
        else -> Color.rgb(167, 139, 250) // Violet
    }

    private fun calculateInSampleSize(
        width: Int,
        height: Int,
        reqWidth: Int,
        reqHeight: Int
    ): Int {
        var inSampleSize = 1
        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while ((halfHeight / inSampleSize) >= reqHeight &&
                (halfWidth / inSampleSize) >= reqWidth
            ) {
                inSampleSize *= 2
            }
        }
        return inSampleSize.coerceAtLeast(1)
    }

    private fun readExifRotation(exif: ExifInterface): Int =
        when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }

    private fun rotateIfNeeded(bitmap: Bitmap, degrees: Int): Bitmap {
        if (degrees == 0) return bitmap
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated != bitmap) bitmap.recycle()
        return rotated
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxDim && h <= maxDim) return bitmap
        val ratio = minOf(maxDim.toFloat() / w, maxDim.toFloat() / h)
        val newW = (w * ratio).toInt().coerceAtLeast(1)
        val newH = (h * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
    }
}
