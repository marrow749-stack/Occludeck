package com.occludeck.data.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import com.occludeck.domain.model.SelectedImageInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max

data class ImageDimensions(
    val width: Int,
    val height: Int,
    val exifOrientation: Int
)

data class CopiedImageResult(
    val localImagePath: String,
    val width: Int,
    val height: Int
)

/**
 * Handles all gallery URI inspection, EXIF orientation handling, verbatim image copying,
 * and memory-safe bitmap decoding off the main thread.
 */
class ImageProcessor(private val context: Context) {

    suspend fun inspectGalleryUri(uri: Uri): SelectedImageInfo? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val fileName = resolveDisplayName(uri) ?: "medical_image"
        val mimeType = resolver.getType(uri)

        val exifOrientation = resolver.openInputStream(uri)?.use { stream ->
            runCatching {
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        } ?: return@withContext null

        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return@withContext null
        }

        val (orientedWidth, orientedHeight) = applyExifDimensionSwap(
            width = bounds.outWidth,
            height = bounds.outHeight,
            orientation = exifOrientation
        )

        SelectedImageInfo(
            uriString = uri.toString(),
            fileName = fileName,
            width = orientedWidth,
            height = orientedHeight,
            mimeType = mimeType
        )
    }

    /**
     * Copies the original image bytes verbatim to app-private storage so original resolution
     * and pixel fidelity are preserved without re-encoding or server uploads.
     */
    suspend fun copyOriginalImageToProjectDir(
        uri: Uri,
        projectDir: File,
        originalFileName: String
    ): CopiedImageResult = withContext(Dispatchers.IO) {
        if (!projectDir.exists()) {
            projectDir.mkdirs()
        }
        val extension = extractExtension(originalFileName, context.contentResolver.getType(uri))
        val targetFile = File(projectDir, "source_image.$extension")
        val tempFile = File(projectDir, "source_image.$extension.tmp")

        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(tempFile).use { output ->
                input.copyTo(output, bufferSize = 16 * 1024)
            }
        } ?: error("Unable to open selected image stream.")

        if (targetFile.exists()) {
            targetFile.delete()
        }
        if (!tempFile.renameTo(targetFile)) {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
        }

        val dims = readLocalImageDimensions(targetFile.absolutePath)
            ?: error("Unable to decode copied image dimensions.")

        CopiedImageResult(
            localImagePath = targetFile.absolutePath,
            width = dims.width,
            height = dims.height
        )
    }

    suspend fun loadDisplayBitmap(
        localImagePath: String,
        maxTextureEdgePx: Int = DEFAULT_MAX_TEXTURE_EDGE_PX
    ): Bitmap? = withContext(Dispatchers.IO) {
        decodeOrientedBitmap(localImagePath, maxTextureEdgePx)
    }

    suspend fun loadThumbnailBitmap(
        localImagePath: String,
        maxEdgePx: Int = 384
    ): Bitmap? = withContext(Dispatchers.IO) {
        decodeOrientedBitmap(localImagePath, maxEdgePx)
    }

    suspend fun loadThumbnailFromUri(
        uri: Uri,
        maxEdgePx: Int = 512
    ): Bitmap? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val orientation = resolver.openInputStream(uri)?.use { stream ->
            runCatching {
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        } ?: return@withContext null

        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxEdgePx)
        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOptions)
        } ?: return@withContext null

        val oriented = applyExifTransform(decoded, orientation)
        if (oriented !== decoded) {
            decoded.recycle()
        }
        oriented
    }

    fun readLocalImageDimensions(localImagePath: String): ImageDimensions? {
        val file = File(localImagePath)
        if (!file.exists()) return null

        val orientation = runCatching {
            ExifInterface(localImagePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(localImagePath, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null

        val (w, h) = applyExifDimensionSwap(options.outWidth, options.outHeight, orientation)
        return ImageDimensions(width = w, height = h, exifOrientation = orientation)
    }

    private fun decodeOrientedBitmap(localImagePath: String, maxEdgePx: Int): Bitmap? {
        val dims = readLocalImageDimensions(localImagePath) ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(localImagePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxEdgePx)
        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(localImagePath, decodeOptions) ?: return null
        val oriented = applyExifTransform(decoded, dims.exifOrientation)
        if (oriented !== decoded) {
            decoded.recycle()
        }
        return oriented
    }

    private fun calculateInSampleSize(rawWidth: Int, rawHeight: Int, maxEdgePx: Int): Int {
        var inSampleSize = 1
        val maxSide = max(rawWidth, rawHeight)
        while ((maxSide / inSampleSize) > maxEdgePx) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    private fun applyExifDimensionSwap(width: Int, height: Int, orientation: Int): Pair<Int, Int> {
        return when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_ROTATE_270,
            ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_TRANSVERSE -> height to width
            else -> width to height
        }
    }

    private fun applyExifTransform(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                matrix.setRotate(180f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun resolveDisplayName(uri: Uri): String? {
        val cursor = runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )
        }.getOrNull() ?: return uri.lastPathSegment

        cursor.use {
            if (it.moveToFirst()) {
                val index = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) {
                    val value = it.getString(index)
                    if (!value.isNullOrBlank()) return value
                }
            }
        }
        return uri.lastPathSegment
    }

    private fun extractExtension(fileName: String, mimeType: String?): String {
        val dotIndex = fileName.lastIndexOf('.')
        if (dotIndex in 1 until fileName.length - 1) {
            val ext = fileName.substring(dotIndex + 1).lowercase().filter { it.isLetterOrDigit() }
            if (ext.isNotEmpty() && ext.length <= 5) return ext
        }
        return when (mimeType?.lowercase()) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            else -> "jpg"
        }
    }

    companion object {
        const val DEFAULT_MAX_TEXTURE_EDGE_PX = 4096
    }
}
