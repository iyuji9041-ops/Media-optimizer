package com.zaswix.mediaopt.data

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import com.zaswix.mediaopt.domain.model.CompressionSettings
import com.zaswix.mediaopt.domain.model.MediaCompressionJob
import com.zaswix.mediaopt.domain.model.MediaKind
import com.zaswix.mediaopt.domain.model.SizeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Extracts lightweight media metadata (display name, file size, dimensions, duration)
 * using header-only reads so batch selection never allocates full bitmaps in RAM.
 */
class MediaPickerMetadataResolver(
    context: Context
) {
    private val appContext = context.applicationContext

    suspend fun resolveJob(
        uri: Uri,
        settings: CompressionSettings,
        forcedKind: MediaKind? = null
    ): MediaCompressionJob? = withContext(Dispatchers.IO) {
        val resolver = appContext.contentResolver
        val rawMime = resolver.getType(uri).orEmpty()

        val kind = forcedKind ?: when {
            rawMime.startsWith("video/", ignoreCase = true) -> MediaKind.VIDEO
            rawMime.startsWith("image/", ignoreCase = true) -> MediaKind.IMAGE
            else -> inferKindFromName(queryDisplayName(uri))
        } ?: return@withContext null

        val (displayName, queriedSize) = queryNameAndSize(uri, kind)
        val mimeType = rawMime.ifBlank {
            if (kind == MediaKind.VIDEO) "video/mp4" else "image/jpeg"
        }

        val resolvedSize = if (queriedSize > 0L) {
            queriedSize
        } else {
            runCatching {
                resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
            }.getOrDefault(0L).coerceAtLeast(0L)
        }

        var width = 0
        var height = 0
        var durationMs = 0L
        var sourceBitrateKbps = 0

        when (kind) {
            MediaKind.IMAGE -> {
                val (rawW, rawH) = decodeImageBoundsOnly(uri)
                val orientation = readExifOrientation(uri)
                val isRotated = orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
                    orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
                    orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
                    orientation == ExifInterface.ORIENTATION_TRANSVERSE
                width = if (isRotated) rawH else rawW
                height = if (isRotated) rawW else rawH
            }

            MediaKind.VIDEO -> {
                val meta = readVideoMetadata(uri)
                width = meta.width
                height = meta.height
                durationMs = meta.durationMs
                sourceBitrateKbps = meta.bitrateKbps
            }
        }

        val estimatedBytes = SizeFormatter.estimateCompressedBytes(
            kind = kind,
            originalBytes = resolvedSize,
            width = width,
            height = height,
            durationMs = durationMs,
            settings = settings,
            sourceBitrateKbps = sourceBitrateKbps
        )

        MediaCompressionJob(
            id = UUID.randomUUID().toString(),
            sourceUri = uri,
            displayName = displayName,
            kind = kind,
            mimeType = mimeType,
            originalBytes = resolvedSize,
            estimatedCompressedBytes = estimatedBytes,
            width = width,
            height = height,
            durationMs = durationMs,
            sourceBitrateKbps = sourceBitrateKbps
        )
    }

    private fun queryDisplayName(uri: Uri): String {
        return runCatching {
            appContext.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        }.getOrNull().orEmpty()
    }

    private fun queryNameAndSize(uri: Uri, kind: MediaKind): Pair<String, Long> {
        var name: String? = null
        var size = 0L
        runCatching {
            appContext.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        name = cursor.getString(nameIdx)
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        size = cursor.getLong(sizeIdx)
                    }
                }
            }
        }
        val fallbackName = uri.lastPathSegment
            ?.substringAfterLast('/')
            ?.takeIf { it.isNotBlank() }
            ?: if (kind == MediaKind.VIDEO) "video_${System.currentTimeMillis()}.mp4" else "image_${System.currentTimeMillis()}.jpg"
        return (name?.takeIf { it.isNotBlank() } ?: fallbackName) to size
    }

    /**
     * Header-only bounds decode (`inJustDecodeBounds = true`) allocates zero pixel memory.
     */
    private fun decodeImageBoundsOnly(uri: Uri): Pair<Int, Int> {
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            appContext.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            }
            opts.outWidth.coerceAtLeast(0) to opts.outHeight.coerceAtLeast(0)
        }.getOrDefault(0 to 0)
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

    private data class VideoMetadata(
        val width: Int = 0,
        val height: Int = 0,
        val durationMs: Long = 0L,
        val bitrateKbps: Int = 0
    )

    private fun readVideoMetadata(uri: Uri): VideoMetadata {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(appContext, uri)
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val bitrateBps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toLongOrNull() ?: 0L
            // Convert bps to kbps so we can detect already-small videos and cap target bitrate.
            val bitrateKbps = if (bitrateBps > 0L) (bitrateBps / 1000L).toInt().coerceAtLeast(1) else 0
            val swapped = rotation == 90 || rotation == 270
            VideoMetadata(
                width = if (swapped) rawH else rawW,
                height = if (swapped) rawW else rawH,
                durationMs = duration.coerceAtLeast(0L),
                bitrateKbps = bitrateKbps
            )
        } catch (_: Exception) {
            VideoMetadata()
        } finally {
            // Explicit release() is mandatory on API 26-28 where AutoCloseable is unavailable.
            runCatching { retriever.release() }
        }
    }

    private fun inferKindFromName(name: String): MediaKind? {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "jpg", "jpeg", "png", "webp", "heic", "heif", "bmp" -> MediaKind.IMAGE
            "mp4", "mov", "mkv", "webm", "3gp", "m4v" -> MediaKind.VIDEO
            else -> null
        }
    }
}
