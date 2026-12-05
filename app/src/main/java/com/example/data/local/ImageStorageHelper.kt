package com.example.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object ImageStorageHelper {
    private const val MAX_DIMENSION_PX = 1440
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

    suspend fun saveBitmapToVault(context: Context, bitmap: Bitmap): String =
        withContext(Dispatchers.IO) {
            val scansDir = File(context.filesDir, "scans").apply { mkdirs() }
            val outFile = File(scansDir, "scan_${System.currentTimeMillis()}.jpg")
            val scaled = scaleDownIfNeeded(bitmap, MAX_DIMENSION_PX)
            FileOutputStream(outFile).use { fos ->
                scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, fos)
            }
            outFile.absolutePath
        }

    fun deleteImageFile(path: String) {
        if (path.isBlank()) return
        runCatching {
            val file = File(path)
            if (file.exists()) file.delete()
        }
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
