package com.example.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.collection.LruCache
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Image Performance & Optimization Utilities:
 * - In-memory LRU cache to prevent redundant bitmap decodes during scroll.
 * - Out-of-memory safe bitmap decoding with optimal inSampleSize calculation.
 * - EXIF orientation correction.
 * - JPEG compression and thumbnail generation for fast UI rendering.
 */
object ImageOptimizationUtils {

    // 16 MB LRU cache for decoded bitmaps
    private val memoryCache: LruCache<String, Bitmap> = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return value.byteCount
        }
    }

    /**
     * Retrieves a cached bitmap or decodes it efficiently from Uri with size constraints.
     */
    suspend fun loadOptimizedBitmap(
        context: Context,
        uri: Uri,
        maxDimension: Int = 1200
    ): Bitmap = withContext(Dispatchers.IO) {
        val cacheKey = "${uri}_$maxDimension"
        memoryCache.get(cacheKey)?.let { return@withContext it }

        val resolver = context.contentResolver

        // 1. Decode bounds only to determine inSampleSize
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, options)
        }

        val originalWidth = options.outWidth
        val originalHeight = options.outHeight
        if (originalWidth <= 0 || originalHeight <= 0) {
            error("Impossible de lire les dimensions de l'image")
        }

        var sampleSize = 1
        while (max(originalWidth, originalHeight) / sampleSize > maxDimension * 2) {
            sampleSize *= 2
        }

        // 2. Decode sampled bitmap
        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565 // 50% memory savings compared to ARGB_8888
        }
        val sampledBitmap = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOptions)
        } ?: error("Impossible de décoder l'image")

        // 3. EXIF orientation correction
        val rotationDegrees = try {
            resolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        } catch (_: Exception) {
            0f
        }

        // 4. Scale down to exact maxDimension if still larger
        val maxSampled = max(sampledBitmap.width, sampledBitmap.height)
        val scaleFactor = if (maxSampled > maxDimension) maxDimension.toFloat() / maxSampled else 1.0f

        val finalBitmap = if (scaleFactor < 1.0f || rotationDegrees != 0f) {
            val matrix = Matrix().apply {
                if (scaleFactor < 1.0f) postScale(scaleFactor, scaleFactor)
                if (rotationDegrees != 0f) postRotate(rotationDegrees)
            }
            Bitmap.createBitmap(sampledBitmap, 0, 0, sampledBitmap.width, sampledBitmap.height, matrix, true).also {
                if (it != sampledBitmap) sampledBitmap.recycle()
            }
        } else {
            sampledBitmap
        }

        memoryCache.put(cacheKey, finalBitmap)
        finalBitmap
    }

    /**
     * Generates a square or aspect-preserved thumbnail suitable for cards and list previews.
     */
    fun createThumbnail(source: Bitmap, targetDimension: Int = 240): Bitmap {
        val maxDim = max(source.width, source.height)
        if (maxDim <= targetDimension) return source
        val scale = targetDimension.toFloat() / maxDim
        val matrix = Matrix().apply { postScale(scale, scale) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    /**
     * Compresses bitmap to JPEG byte array with configurable quality (default 80%).
     */
    fun compressToJpegBytes(bitmap: Bitmap, quality: Int = 80): ByteArray {
        val stream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(10, 100), stream)
        return stream.toByteArray()
    }

    /**
     * Saves compressed bitmap directly to a permanent target file.
     */
    suspend fun saveCompressedImageFile(
        bitmap: Bitmap,
        targetFile: File,
        quality: Int = 82
    ): File = withContext(Dispatchers.IO) {
        targetFile.parentFile?.mkdirs()
        FileOutputStream(targetFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        }
        targetFile
    }

    fun clearCache() {
        memoryCache.evictAll()
    }
}
