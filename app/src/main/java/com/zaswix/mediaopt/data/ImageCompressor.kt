package com.zaswix.mediaopt.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import com.zaswix.mediaopt.domain.model.CompressionSettings
import com.zaswix.mediaopt.domain.model.ImageOutputFormat
import com.zaswix.mediaopt.domain.model.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.roundToInt

sealed interface ImageCompressionResult {
    data class Completed(
        val savedMedia: SavedMediaResult,
        val outputWidth: Int,
        val outputHeight: Int,
        val exifPreserved: Boolean,
        val elapsedMs: Long
    ) : ImageCompressionResult

    data class Skipped(
        val reason: String
    ) : ImageCompressionResult
}

/**
 * Offline, memory-bounded image compressor using:
 * 1) Header-only bounds probing (`inJustDecodeBounds = true`) to calculate power-of-two `inSampleSize`
 *    and target dimensions before allocating any pixel buffer.
 * 2) `ImageDecoder` on API 28+ with `ALLOCATOR_SOFTWARE` and `setTargetSize` (preventing Hardware
 *    Bitmap compression crashes and capping peak RAM on low-memory devices), with a bounded
 *    `BitmapFactory` + explicit EXIF orientation matrix path for API 26-27.
 * 3) Explicit `Bitmap.recycle()` immediately after encoding, followed by selective EXIF metadata
 *    preservation and atomic publication through [MediaStoreWriter].
 */
class ImageCompressor(
    context: Context,
    private val mediaStoreWriter: MediaStoreWriter
) {
    private val appContext = context.applicationContext

    suspend fun compress(
        sourceUri: Uri,
        displayName: String,
        originalBytes: Long,
        settings: CompressionSettings,
        onProgress: (Float, String) -> Unit
    ): ImageCompressionResult = withContext(Dispatchers.IO) {
        val startTime = System.currentTimeMillis()
        val tempFile = File.createTempFile("mediaopt_img_", ".${settings.imageFormat.extension}", appContext.cacheDir)

        try {
            onProgress(0.10f, "Inspecting bounds")
            coroutineContext.ensureActive()

            val sourceBounds = decodeBounds(sourceUri)
            val orientation = readExifOrientation(sourceUri)
            val rotated90or270 = isSwappedOrientation(orientation)

            val displaySrcW = if (rotated90or270) sourceBounds.second else sourceBounds.first
            val displaySrcH = if (rotated90or270) sourceBounds.first else sourceBounds.second

            val maxEdgeLimit = resolveSafeMaxDimension(settings.imageMaxDimension)
            val (targetW, targetH) = computeTargetDimensions(displaySrcW, displaySrcH, maxEdgeLimit)

            onProgress(0.30f, "Decoding image")
            coroutineContext.ensureActive()

            val decodedBitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                decodeWithImageDecoder(sourceUri, targetW, targetH)
            } else {
                decodeWithBitmapFactory(
                    sourceUri = sourceUri,
                    rawWidth = sourceBounds.first,
                    rawHeight = sourceBounds.second,
                    targetDisplayWidth = targetW,
                    targetDisplayHeight = targetH,
                    exifOrientation = orientation
                )
            }

            val finalWidth = decodedBitmap.width
            val finalHeight = decodedBitmap.height

            onProgress(0.62f, "Encoding ${settings.imageFormat.label}")
            coroutineContext.ensureActive()

            try {
                val compressFormat = resolveCompressFormat(settings.imageFormat)
                val quality = settings.imageQuality.coerceIn(40, 98)
                tempFile.outputStream().buffered().use { out ->
                    val ok = decodedBitmap.compress(compressFormat, quality, out)
                    if (!ok) {
                        throw IOException("Bitmap encoder rejected format ${settings.imageFormat.label}.")
                    }
                }
            } finally {
                // Free pixel buffer immediately before EXIF copy and MediaStore streaming.
                if (!decodedBitmap.isRecycled) {
                    decodedBitmap.recycle()
                }
            }

            coroutineContext.ensureActive()
            var exifCopied = false
            if (settings.preserveExif && supportsExifOutput(settings.imageFormat)) {
                onProgress(0.80f, "Preserving EXIF")
                exifCopied = copyExifMetadata(
                    sourceUri = sourceUri,
                    destinationFile = tempFile,
                    stripGps = settings.stripGpsMetadata,
                    outputWidth = finalWidth,
                    outputHeight = finalHeight
                )
            }

            // Skip publishing if re-encoding made the image equal or larger than the original.
            val outputBytes = tempFile.length()
            if (originalBytes > 0L && outputBytes >= originalBytes) {
                tempFile.delete()
                return@withContext ImageCompressionResult.Skipped(
                    reason = "Already optimized - output would be larger"
                )
            }

            onProgress(0.90f, "Saving to MediaStore")
            coroutineContext.ensureActive()

            val saved = mediaStoreWriter.publishFile(
                sourceTempFile = tempFile,
                originalDisplayName = displayName,
                kind = MediaKind.IMAGE,
                mimeType = settings.imageFormat.mimeType,
                extension = settings.imageFormat.extension,
                folderName = settings.outputFolderName
            )

            onProgress(1f, "Completed")

            ImageCompressionResult.Completed(
                savedMedia = saved,
                outputWidth = finalWidth,
                outputHeight = finalHeight,
                exifPreserved = exifCopied,
                elapsedMs = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
            )
        } finally {
            runCatching {
                if (tempFile.exists()) tempFile.delete()
            }
        }
    }

    private fun decodeBounds(uri: Uri): Pair<Int, Int> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        appContext.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, options)
        } ?: throw IOException("Cannot open image stream for bounds inspection.")

        if (options.outWidth <= 0 || options.outHeight <= 0) {
            throw IOException("Unsupported or corrupted image format.")
        }
        return options.outWidth to options.outHeight
    }

    private fun decodeWithImageDecoder(
        uri: Uri,
        targetWidth: Int,
        targetHeight: Int
    ): Bitmap {
        val source = ImageDecoder.createSource(appContext.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            // Software allocator is required because Bitmap.compress cannot read HARDWARE bitmaps.
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.memorySizePolicy = ImageDecoder.MEMORY_POLICY_LOW_RAM
            decoder.isMutableRequired = false

            val srcW = info.size.width.coerceAtLeast(1)
            val srcH = info.size.height.coerceAtLeast(1)
            val (boundedW, boundedH) = computeTargetDimensions(
                srcWidth = srcW,
                srcHeight = srcH,
                maxEdge = max(targetWidth, targetHeight)
            )
            if (boundedW < srcW || boundedH < srcH) {
                decoder.setTargetSize(boundedW, boundedH)
            }
        }
    }

    private fun decodeWithBitmapFactory(
        sourceUri: Uri,
        rawWidth: Int,
        rawHeight: Int,
        targetDisplayWidth: Int,
        targetDisplayHeight: Int,
        exifOrientation: Int
    ): Bitmap {
        val sampleSize = computeInSampleSize(
            rawWidth = rawWidth,
            rawHeight = rawHeight,
            reqWidth = if (isSwappedOrientation(exifOrientation)) targetDisplayHeight else targetDisplayWidth,
            reqHeight = if (isSwappedOrientation(exifOrientation)) targetDisplayWidth else targetDisplayHeight
        )

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inJustDecodeBounds = false
        }

        val sampled = appContext.contentResolver.openInputStream(sourceUri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, options)
        } ?: throw IOException("Failed to decode image pixels.")

        val oriented = applyExifOrientation(sampled, exifOrientation)
        if (oriented !== sampled && !sampled.isRecycled) {
            sampled.recycle()
        }

        val needsExactScale = oriented.width > targetDisplayWidth || oriented.height > targetDisplayHeight
        if (!needsExactScale) {
            return oriented
        }

        val scaled = Bitmap.createScaledBitmap(oriented, targetDisplayWidth, targetDisplayHeight, true)
        if (scaled !== oriented && !oriented.isRecycled) {
            oriented.recycle()
        }
        return scaled
    }

    private fun readExifOrientation(uri: Uri): Int {
        return runCatching {
            appContext.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun copyExifMetadata(
        sourceUri: Uri,
        destinationFile: File,
        stripGps: Boolean,
        outputWidth: Int,
        outputHeight: Int
    ): Boolean {
        return runCatching {
            val sourceExif = appContext.contentResolver.openInputStream(sourceUri)?.use { stream ->
                ExifInterface(stream)
            } ?: return false

            val destExif = ExifInterface(destinationFile.absolutePath)

            for (tag in PRESERVED_CAMERA_TAGS) {
                sourceExif.getAttribute(tag)?.let { value ->
                    destExif.setAttribute(tag, value)
                }
            }

            if (!stripGps) {
                for (tag in PRESERVED_GPS_TAGS) {
                    sourceExif.getAttribute(tag)?.let { value ->
                        destExif.setAttribute(tag, value)
                    }
                }
            }

            // Pixels were already oriented during ImageDecoder / Matrix rotation; explicitly
            // write ORIENTATION_NORMAL so downstream viewers never rotate the image twice.
            destExif.setAttribute(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL.toString()
            )
            destExif.setAttribute(ExifInterface.TAG_IMAGE_WIDTH, outputWidth.toString())
            destExif.setAttribute(ExifInterface.TAG_IMAGE_LENGTH, outputHeight.toString())
            destExif.saveAttributes()
            true
        }.getOrDefault(false)
    }

    private fun supportsExifOutput(format: ImageOutputFormat): Boolean {
        return format == ImageOutputFormat.JPEG ||
            (format == ImageOutputFormat.WEBP && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
    }

    @Suppress("DEPRECATION")
    private fun resolveCompressFormat(format: ImageOutputFormat): Bitmap.CompressFormat {
        return when (format) {
            ImageOutputFormat.JPEG -> Bitmap.CompressFormat.JPEG
            ImageOutputFormat.WEBP -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    Bitmap.CompressFormat.WEBP
                }
            }
        }
    }

    companion object {
        // Hard upper ceiling to prevent OOM on ultra-high-megapixel stills even in Original mode.
        private const val SAFETY_MAX_EDGE_PX = 4096

        fun resolveSafeMaxDimension(requestedMaxEdge: Int): Int {
            return if (requestedMaxEdge <= 0) {
                SAFETY_MAX_EDGE_PX
            } else {
                requestedMaxEdge.coerceAtMost(SAFETY_MAX_EDGE_PX)
            }
        }

        fun computeTargetDimensions(
            srcWidth: Int,
            srcHeight: Int,
            maxEdge: Int
        ): Pair<Int, Int> {
            val safeW = srcWidth.coerceAtLeast(1)
            val safeH = srcHeight.coerceAtLeast(1)
            val currentMax = max(safeW, safeH)
            if (maxEdge <= 0 || currentMax <= maxEdge) {
                return safeW to safeH
            }
            val scale = maxEdge.toDouble() / currentMax.toDouble()
            val outW = (safeW * scale).roundToInt().coerceAtLeast(1)
            val outH = (safeH * scale).roundToInt().coerceAtLeast(1)
            return outW to outH
        }

        fun computeInSampleSize(
            rawWidth: Int,
            rawHeight: Int,
            reqWidth: Int,
            reqHeight: Int
        ): Int {
            var inSampleSize = 1
            if (rawHeight > reqHeight || rawWidth > reqWidth) {
                val halfHeight = rawHeight / 2
                val halfWidth = rawWidth / 2
                while ((halfHeight / inSampleSize) >= reqHeight &&
                    (halfWidth / inSampleSize) >= reqWidth
                ) {
                    inSampleSize *= 2
                }
            }
            return inSampleSize.coerceAtLeast(1)
        }

        private fun isSwappedOrientation(orientation: Int): Boolean {
            return orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
                orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
                orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
                orientation == ExifInterface.ORIENTATION_TRANSVERSE
        }

        private val PRESERVED_CAMERA_TAGS = listOf(
            ExifInterface.TAG_APERTURE_VALUE,
            ExifInterface.TAG_ARTIST,
            ExifInterface.TAG_COLOR_SPACE,
            ExifInterface.TAG_COPYRIGHT,
            ExifInterface.TAG_DATETIME,
            ExifInterface.TAG_DATETIME_DIGITIZED,
            ExifInterface.TAG_DATETIME_ORIGINAL,
            ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
            ExifInterface.TAG_EXPOSURE_MODE,
            ExifInterface.TAG_EXPOSURE_PROGRAM,
            ExifInterface.TAG_EXPOSURE_TIME,
            ExifInterface.TAG_F_NUMBER,
            ExifInterface.TAG_FLASH,
            ExifInterface.TAG_FOCAL_LENGTH,
            ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
            ExifInterface.TAG_ISO_SPEED_RATINGS,
            ExifInterface.TAG_LENS_MAKE,
            ExifInterface.TAG_LENS_MODEL,
            ExifInterface.TAG_MAKE,
            ExifInterface.TAG_METERING_MODE,
            ExifInterface.TAG_MODEL,
            ExifInterface.TAG_OFFSET_TIME,
            ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
            ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
            ExifInterface.TAG_SCENE_CAPTURE_TYPE,
            ExifInterface.TAG_SHUTTER_SPEED_VALUE,
            ExifInterface.TAG_SUBSEC_TIME,
            ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
            ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
            ExifInterface.TAG_USER_COMMENT,
            ExifInterface.TAG_WHITE_BALANCE
        )

        private val PRESERVED_GPS_TAGS = listOf(
            ExifInterface.TAG_GPS_ALTITUDE,
            ExifInterface.TAG_GPS_ALTITUDE_REF,
            ExifInterface.TAG_GPS_DATESTAMP,
            ExifInterface.TAG_GPS_LATITUDE,
            ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE,
            ExifInterface.TAG_GPS_LONGITUDE_REF,
            ExifInterface.TAG_GPS_PROCESSING_METHOD,
            ExifInterface.TAG_GPS_TIMESTAMP
        )
    }
}
