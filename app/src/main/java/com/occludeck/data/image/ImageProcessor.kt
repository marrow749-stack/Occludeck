package com.occludeck.data.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.occludeck.domain.model.OcclusionMask
import com.occludeck.domain.model.SelectedImageInfo
import com.occludeck.geometry.Rect2D
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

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

data class InspectedGalleryImage(
    val info: SelectedImageInfo,
    val previewBitmap: Bitmap?
)

/**
 * Handles gallery URI inspection, EXIF orientation handling, verbatim image copying,
 * and memory-safe bitmap decoding off the main thread.
 *
 * Uses Android's ImageDecoder on API 28+ (supporting JPEG, PNG, WebP, HEIC/HEIF, AVIF,
 * and Photo Picker streams cleanly in a single pass) with a buffered temp-file BitmapFactory
 * fallback for API 26-27 or non-seekable provider streams.
 */
class ImageProcessor(private val context: Context) {

    suspend fun inspectGalleryUriWithPreview(
        uri: Uri,
        previewMaxEdgePx: Int = 512
    ): InspectedGalleryImage = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val fileName = resolveDisplayName(uri) ?: "medical_image"
        val mimeType = resolver.getType(uri)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val imageDecoderResult = runCatching {
                var originalWidth = 0
                var originalHeight = 0
                val source = ImageDecoder.createSource(resolver, uri)
                val preview = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    originalWidth = info.size.width
                    originalHeight = info.size.height
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    if (originalWidth > 0 && originalHeight > 0) {
                        val (targetW, targetH) = computeScaledSize(
                            originalWidth,
                            originalHeight,
                            previewMaxEdgePx
                        )
                        decoder.setTargetSize(targetW, targetH)
                    }
                }
                if (originalWidth <= 0 || originalHeight <= 0) {
                    preview.recycle()
                    error("Image reported invalid dimensions (${originalWidth}x${originalHeight}).")
                }
                InspectedGalleryImage(
                    info = SelectedImageInfo(
                        uriString = uri.toString(),
                        fileName = fileName,
                        width = originalWidth,
                        height = originalHeight,
                        mimeType = mimeType
                    ),
                    previewBitmap = preview
                )
            }
            if (imageDecoderResult.isSuccess) {
                return@withContext imageDecoderResult.getOrThrow()
            }
        }

        // Fallback: copy stream once into a temporary cache file so ExifInterface and
        // BitmapFactory operate on a reliable local seekable file.
        val tempFile = File.createTempFile("occludeck_inspect_", ".tmp", context.cacheDir)
        try {
            openUriStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output, bufferSize = 16 * 1024)
                }
            } ?: error("Unable to open selected image stream.")

            if (tempFile.length() == 0L) {
                error("Selected image file is empty.")
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val fileDecoderResult = runCatching {
                    var originalWidth = 0
                    var originalHeight = 0
                    val source = ImageDecoder.createSource(tempFile)
                    val preview = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                        originalWidth = info.size.width
                        originalHeight = info.size.height
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        if (originalWidth > 0 && originalHeight > 0) {
                            val (targetW, targetH) = computeScaledSize(
                                originalWidth,
                                originalHeight,
                                previewMaxEdgePx
                            )
                            decoder.setTargetSize(targetW, targetH)
                        }
                    }
                    if (originalWidth <= 0 || originalHeight <= 0) {
                        preview.recycle()
                        error("Image reported invalid dimensions.")
                    }
                    InspectedGalleryImage(
                        info = SelectedImageInfo(
                            uriString = uri.toString(),
                            fileName = fileName,
                            width = originalWidth,
                            height = originalHeight,
                            mimeType = mimeType
                        ),
                        previewBitmap = preview
                    )
                }
                if (fileDecoderResult.isSuccess) {
                    return@withContext fileDecoderResult.getOrThrow()
                }
            }

            val dims = readLocalImageDimensions(tempFile.absolutePath)
                ?: error("Unsupported or corrupted image format (${mimeType ?: "unknown"}).")
            val preview = decodeOrientedBitmap(tempFile.absolutePath, previewMaxEdgePx)

            InspectedGalleryImage(
                info = SelectedImageInfo(
                    uriString = uri.toString(),
                    fileName = fileName,
                    width = dims.width,
                    height = dims.height,
                    mimeType = mimeType
                ),
                previewBitmap = preview
            )
        } finally {
            tempFile.delete()
        }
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

        openUriStream(uri)?.use { input ->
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

    fun readLocalImageDimensions(localImagePath: String): ImageDimensions? {
        val file = File(localImagePath)
        if (!file.exists()) return null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val decodedDims = runCatching {
                var w = 0
                var h = 0
                val source = ImageDecoder.createSource(file)
                val tiny = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    w = info.size.width
                    h = info.size.height
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.setTargetSize(1, 1)
                }
                tiny.recycle()
                if (w > 0 && h > 0) {
                    ImageDimensions(
                        width = w,
                        height = h,
                        exifOrientation = ExifInterface.ORIENTATION_NORMAL
                    )
                } else {
                    null
                }
            }.getOrNull()
            if (decodedDims != null) return decodedDims
        }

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
        val file = File(localImagePath)
        if (!file.exists()) return null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val decoded = runCatching {
                val source = ImageDecoder.createSource(file)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val rawW = info.size.width
                    val rawH = info.size.height
                    if (rawW > 0 && rawH > 0) {
                        val (targetW, targetH) = computeScaledSize(rawW, rawH, maxEdgePx)
                        if (targetW != rawW || targetH != rawH) {
                            decoder.setTargetSize(targetW, targetH)
                        }
                    }
                }
            }.getOrNull()
            if (decoded != null) return decoded
        }

        val orientation = runCatching {
            ExifInterface(localImagePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(localImagePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxEdgePx)
        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(localImagePath, decodeOptions) ?: return null
        val oriented = applyExifTransform(decoded, orientation)
        if (oriented !== decoded) {
            decoded.recycle()
        }
        return oriented
    }

    private fun openUriStream(uri: Uri): InputStream? {
        val resolver = context.contentResolver
        return runCatching { resolver.openInputStream(uri) }.getOrNull()
            ?: runCatching { resolver.openAssetFileDescriptor(uri, "r")?.createInputStream() }.getOrNull()
            ?: runCatching { resolver.openTypedAssetFileDescriptor(uri, "image/*", null)?.createInputStream() }.getOrNull()
    }

    private fun computeScaledSize(rawWidth: Int, rawHeight: Int, maxEdgePx: Int): Pair<Int, Int> {
        val maxSide = max(rawWidth, rawHeight)
        if (maxSide <= maxEdgePx) return rawWidth to rawHeight
        val scale = maxEdgePx.toFloat() / maxSide.toFloat()
        return (rawWidth * scale).roundToInt().coerceAtLeast(1) to
            (rawHeight * scale).roundToInt().coerceAtLeast(1)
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
            "image/heic" -> "heic"
            "image/heif" -> "heif"
            "image/avif" -> "avif"
            else -> "jpg"
        }
    }

    /**
     * Runs on-device ML Kit OCR on the display bitmap and returns phrase-level label bounding
     * boxes scaled into original image pixel coordinates [0..originalWidth] x [0..originalHeight].
     */
    suspend fun detectTextLabelBounds(
        displayBitmap: Bitmap,
        originalWidth: Int,
        originalHeight: Int
    ): List<Rect2D> = withContext(Dispatchers.Default) {
        if (displayBitmap.width <= 0 || displayBitmap.height <= 0 || originalWidth <= 0 || originalHeight <= 0) {
            return@withContext emptyList()
        }

        val scaleX = originalWidth.toFloat() / displayBitmap.width.toFloat()
        val scaleY = originalHeight.toFloat() / displayBitmap.height.toFloat()

        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val inputImage = InputImage.fromBitmap(displayBitmap, 0)
            val visionText = suspendCancellableCoroutine { continuation ->
                recognizer.process(inputImage)
                    .addOnSuccessListener { result ->
                        if (continuation.isActive) continuation.resume(result)
                    }
                    .addOnFailureListener { error ->
                        if (continuation.isActive) continuation.resumeWithException(error)
                    }
            }

            val resultRects = mutableListOf<Rect2D>()
            for (block in visionText.textBlocks) {
                for (line in block.lines) {
                    val elements = line.elements
                    if (elements.isEmpty()) {
                        val box = line.boundingBox ?: continue
                        resultRects.add(scaleAndPadRect(box, scaleX, scaleY, originalWidth, originalHeight))
                        continue
                    }

                    // Split wide horizontal rows into separate phrase clusters whenever there is
                    // a gap wider than 1.2x line height so side-by-side labels stay independent.
                    val lineHeight = (line.boundingBox?.height() ?: 20).coerceAtLeast(8).toFloat()
                    val splitGapThreshold = lineHeight * 1.2f

                    var clusterLeft = Int.MAX_VALUE
                    var clusterTop = Int.MAX_VALUE
                    var clusterRight = Int.MIN_VALUE
                    var clusterBottom = Int.MIN_VALUE
                    var prevRight: Int? = null

                    for (element in elements) {
                        val box = element.boundingBox ?: continue
                        if (prevRight != null && (box.left - prevRight) > splitGapThreshold && clusterLeft < clusterRight) {
                            resultRects.add(
                                scaleAndPadRect(
                                    android.graphics.Rect(clusterLeft, clusterTop, clusterRight, clusterBottom),
                                    scaleX,
                                    scaleY,
                                    originalWidth,
                                    originalHeight
                                )
                            )
                            clusterLeft = Int.MAX_VALUE
                            clusterTop = Int.MAX_VALUE
                            clusterRight = Int.MIN_VALUE
                            clusterBottom = Int.MIN_VALUE
                        }
                        clusterLeft = min(clusterLeft, box.left)
                        clusterTop = min(clusterTop, box.top)
                        clusterRight = max(clusterRight, box.right)
                        clusterBottom = max(clusterBottom, box.bottom)
                        prevRight = box.right
                    }

                    if (clusterLeft < clusterRight && clusterTop < clusterBottom) {
                        resultRects.add(
                            scaleAndPadRect(
                                android.graphics.Rect(clusterLeft, clusterTop, clusterRight, clusterBottom),
                                scaleX,
                                scaleY,
                                originalWidth,
                                originalHeight
                            )
                        )
                    }
                }
            }
            resultRects
        } catch (_: Throwable) {
            emptyList()
        } finally {
            runCatching { recognizer.close() }
        }
    }

    private fun scaleAndPadRect(
        box: android.graphics.Rect,
        scaleX: Float,
        scaleY: Float,
        originalWidth: Int,
        originalHeight: Int
    ): Rect2D {
        val rawLeft = box.left * scaleX
        val rawTop = box.top * scaleY
        val rawRight = box.right * scaleX
        val rawBottom = box.bottom * scaleY
        val h = (rawBottom - rawTop).coerceAtLeast(1f)
        val padX = max(6f, h * 0.16f)
        val padY = max(4f, h * 0.14f)
        return Rect2D(
            left = (rawLeft - padX).coerceIn(0f, originalWidth.toFloat()),
            top = (rawTop - padY).coerceIn(0f, originalHeight.toFloat()),
            right = (rawRight + padX).coerceIn(0f, originalWidth.toFloat()),
            bottom = (rawBottom + padY).coerceIn(0f, originalHeight.toFloat())
        )
    }

    /**
     * Crops [sourceImagePath] to [cropRect] in original oriented pixel coordinates,
     * writing a lossless PNG to [projectDir] while preserving pixel resolution.
     */
    suspend fun cropLocalImage(
        sourceImagePath: String,
        cropRect: Rect2D,
        projectDir: File
    ): CopiedImageResult = withContext(Dispatchers.IO) {
        val dims = readLocalImageDimensions(sourceImagePath)
            ?: error("Unable to read image dimensions for crop.")

        val left = cropRect.left.roundToInt().coerceIn(0, max(0, dims.width - 1))
        val top = cropRect.top.roundToInt().coerceIn(0, max(0, dims.height - 1))
        val right = cropRect.right.roundToInt().coerceIn(left + 1, dims.width)
        val bottom = cropRect.bottom.roundToInt().coerceIn(top + 1, dims.height)
        val cropW = (right - left).coerceAtLeast(1)
        val cropH = (bottom - top).coerceAtLeast(1)

        val decoderCropped = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                val source = ImageDecoder.createSource(File(sourceImagePath))
                ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.crop = Rect(left, top, right, bottom)
                }
            }.getOrNull()
        } else {
            null
        }

        val croppedBitmap: Bitmap = decoderCropped ?: run {
            val full = decodeOrientedBitmap(sourceImagePath, DEFAULT_MAX_TEXTURE_EDGE_PX)
                ?: error("Unable to decode image for crop.")
            val scaleX = full.width.toFloat() / dims.width.toFloat()
            val scaleY = full.height.toFloat() / dims.height.toFloat()
            val sx = (left * scaleX).roundToInt().coerceIn(0, max(0, full.width - 1))
            val sy = (top * scaleY).roundToInt().coerceIn(0, max(0, full.height - 1))
            val sw = (cropW * scaleX).roundToInt().coerceIn(1, full.width - sx)
            val sh = (cropH * scaleY).roundToInt().coerceIn(1, full.height - sy)
            val result = Bitmap.createBitmap(full, sx, sy, sw, sh)
            if (result !== full) {
                full.recycle()
            }
            result
        }

        if (!projectDir.exists()) {
            projectDir.mkdirs()
        }
        val outFile = File(projectDir, "source_cropped_${System.currentTimeMillis()}.png")
        val tempFile = File(projectDir, "${outFile.name}.tmp")
        try {
            FileOutputStream(tempFile).use { out ->
                croppedBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            if (!tempFile.renameTo(outFile)) {
                tempFile.copyTo(outFile, overwrite = true)
                tempFile.delete()
            }
            CopiedImageResult(
                localImagePath = outFile.absolutePath,
                width = croppedBitmap.width,
                height = croppedBitmap.height
            )
        } finally {
            croppedBitmap.recycle()
        }
    }

    /**
     * Renders a Question/Answer PNG pair for [targetColor] into [outputDir] for AnkiDroid export.
     * All masks sharing [targetColor] are occluded together on the Question card and revealed
     * together on the Answer card; masks of other colors remain covered on both sides.
     */
    suspend fun renderOcclusionCardPair(
        sourceImagePath: String,
        originalWidth: Int,
        originalHeight: Int,
        masks: List<OcclusionMask>,
        targetColor: com.occludeck.domain.model.MaskColor,
        outputDir: File,
        filePrefix: String
    ): Pair<File, File> = withContext(Dispatchers.IO) {
        if (!outputDir.exists()) {
            outputDir.mkdirs()
        }
        val baseBitmap = decodeOrientedBitmap(sourceImagePath, ANKI_CARD_MAX_EDGE_PX)
            ?: error("Unable to decode source image for card rendering.")

        val scaleX = baseBitmap.width.toFloat() / originalWidth.toFloat()
        val scaleY = baseBitmap.height.toFloat() / originalHeight.toFloat()

        val questionBitmap = baseBitmap.copy(Bitmap.Config.ARGB_8888, true)
        val answerBitmap = baseBitmap.copy(Bitmap.Config.ARGB_8888, true)
        baseBitmap.recycle()

        try {
            val targetArgb = targetColor.argbHex.toInt()
            val activeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = targetArgb
            }
            val otherFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = Color.parseColor("#1E293B")
            }
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(2.5f, questionBitmap.width * 0.003f)
                color = Color.WHITE
            }
            val answerRevealOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(5f, answerBitmap.width * 0.006f)
                color = Color.WHITE
            }
            val answerRevealInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(3.5f, answerBitmap.width * 0.004f)
                color = targetArgb
            }
            val questionTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textAlign = Paint.Align.CENTER
                typeface = Typeface.DEFAULT_BOLD
            }

            val qCanvas = Canvas(questionBitmap)
            val aCanvas = Canvas(answerBitmap)

            for (mask in masks) {
                val l = mask.left * scaleX
                val t = mask.top * scaleY
                val r = mask.right * scaleX
                val b = mask.bottom * scaleY

                if (mask.color == targetColor) {
                    qCanvas.drawRect(l, t, r, b, activeFillPaint)
                    qCanvas.drawRect(l, t, r, b, borderPaint)

                    val boxMin = kotlin.math.min(r - l, b - t)
                    questionTextPaint.textSize = (boxMin * 0.55f).coerceIn(18f, 64f)
                    val cx = (l + r) / 2f
                    val cy = (t + b) / 2f - (questionTextPaint.descent() + questionTextPaint.ascent()) / 2f
                    qCanvas.drawText("?", cx, cy, questionTextPaint)

                    // Answer side leaves target mask area transparent and highlights it clearly
                    aCanvas.drawRect(l, t, r, b, answerRevealOuterPaint)
                    aCanvas.drawRect(l, t, r, b, answerRevealInnerPaint)
                } else {
                    qCanvas.drawRect(l, t, r, b, otherFillPaint)
                    qCanvas.drawRect(l, t, r, b, borderPaint)

                    aCanvas.drawRect(l, t, r, b, otherFillPaint)
                    aCanvas.drawRect(l, t, r, b, borderPaint)
                }
            }

            val qFile = File(outputDir, "${filePrefix}_q.png")
            val aFile = File(outputDir, "${filePrefix}_a.png")
            FileOutputStream(qFile).use { out ->
                questionBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            FileOutputStream(aFile).use { out ->
                answerBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            qFile to aFile
        } finally {
            questionBitmap.recycle()
            answerBitmap.recycle()
        }
    }

    companion object {
        const val DEFAULT_MAX_TEXTURE_EDGE_PX = 4096
        const val ANKI_CARD_MAX_EDGE_PX = 2048
    }
}
