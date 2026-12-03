package com.zaswix.mediaopt.domain.model

import android.net.Uri
import androidx.media3.common.MimeTypes
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class MediaKind(val shortLabel: String) {
    IMAGE("IMG"),
    VIDEO("VID")
}

enum class ImageOutputFormat(
    val label: String,
    val extension: String,
    val mimeType: String
) {
    JPEG("JPEG", "jpg", "image/jpeg"),
    WEBP("WebP", "webp", "image/webp")
}

enum class VideoCodecOption(
    val label: String,
    val shortLabel: String,
    val mimeType: String
) {
    H264("H.264 / AVC", "H.264", MimeTypes.VIDEO_H264),
    H265("H.265 / HEVC", "HEVC", MimeTypes.VIDEO_H265)
}

enum class CompressionPreset(
    val label: String,
    val subtitle: String,
    val imageQuality: Int,
    val imageMaxDimension: Int,
    val videoMaxHeight: Int,
    val videoBitrateKbps: Int,
    val videoCodec: VideoCodecOption
) {
    HIGH_QUALITY(
        label = "High Quality",
        subtitle = "Near-lossless visual fidelity for archival storage",
        imageQuality = 88,
        imageMaxDimension = 2560,
        videoMaxHeight = 1080,
        videoBitrateKbps = 6000,
        videoCodec = VideoCodecOption.H264
    ),
    BALANCED(
        label = "Balanced",
        subtitle = "Optimal clarity-to-size ratio for everyday sharing",
        imageQuality = 78,
        imageMaxDimension = 1920,
        videoMaxHeight = 720,
        videoBitrateKbps = 2800,
        videoCodec = VideoCodecOption.H264
    ),
    COMPACT(
        label = "Compact",
        subtitle = "Maximum byte reduction for tight storage limits",
        imageQuality = 64,
        imageMaxDimension = 1280,
        videoMaxHeight = 480,
        videoBitrateKbps = 1200,
        videoCodec = VideoCodecOption.H265
    ),
    CUSTOM(
        label = "Custom",
        subtitle = "Manual quality, resolution, and bitrate parameters",
        imageQuality = 78,
        imageMaxDimension = 1920,
        videoMaxHeight = 720,
        videoBitrateKbps = 2800,
        videoCodec = VideoCodecOption.H264
    )
}

data class CompressionSettings(
    val preset: CompressionPreset = CompressionPreset.BALANCED,
    val imageQuality: Int = CompressionPreset.BALANCED.imageQuality,
    val imageMaxDimension: Int = CompressionPreset.BALANCED.imageMaxDimension,
    val imageFormat: ImageOutputFormat = ImageOutputFormat.JPEG,
    val preserveExif: Boolean = true,
    val stripGpsMetadata: Boolean = false,
    val videoMaxHeight: Int = CompressionPreset.BALANCED.videoMaxHeight,
    val videoBitrateKbps: Int = CompressionPreset.BALANCED.videoBitrateKbps,
    val videoCodec: VideoCodecOption = CompressionPreset.BALANCED.videoCodec,
    val removeVideoAudio: Boolean = false,
    val outputFolderName: String = "MediaOpt",
    val darkTheme: Boolean = true
) {
    fun withPreset(newPreset: CompressionPreset): CompressionSettings {
        if (newPreset == CompressionPreset.CUSTOM) {
            return copy(preset = CompressionPreset.CUSTOM)
        }
        return copy(
            preset = newPreset,
            imageQuality = newPreset.imageQuality,
            imageMaxDimension = newPreset.imageMaxDimension,
            videoMaxHeight = newPreset.videoMaxHeight,
            videoBitrateKbps = newPreset.videoBitrateKbps,
            videoCodec = newPreset.videoCodec
        )
    }
}

sealed interface JobStatus {
    data object Pending : JobStatus

    data class Running(
        val progress: Float,
        val stageLabel: String
    ) : JobStatus

    data class Completed(
        val outputUri: Uri,
        val outputDisplayPath: String,
        val compressedBytes: Long,
        val outputWidth: Int,
        val outputHeight: Int,
        val elapsedMs: Long,
        val exifPreserved: Boolean
    ) : JobStatus

    data class Failed(
        val reason: String
    ) : JobStatus

    data class Skipped(
        val reason: String = "Already optimized - output would be larger"
    ) : JobStatus

    data object Cancelled : JobStatus
}

data class MediaCompressionJob(
    val id: String,
    val sourceUri: Uri,
    val displayName: String,
    val kind: MediaKind,
    val mimeType: String,
    val originalBytes: Long,
    val estimatedCompressedBytes: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long = 0L,
    val sourceBitrateKbps: Int = 0,
    val status: JobStatus = JobStatus.Pending
) {
    val isActive: Boolean
        get() = status is JobStatus.Running

    val isCompleted: Boolean
        get() = status is JobStatus.Completed

    val canStart: Boolean
        get() = status is JobStatus.Pending || status is JobStatus.Failed || status is JobStatus.Cancelled

    val targetOrActualBytes: Long
        get() = when (val s = status) {
            is JobStatus.Completed -> s.compressedBytes
            // Skipped files are not re-encoded, so their size stays unchanged.
            is JobStatus.Skipped -> originalBytes
            else -> estimatedCompressedBytes
        }

    val actualSavedBytes: Long
        get() = when (val s = status) {
            is JobStatus.Completed -> max(0L, originalBytes - s.compressedBytes)
            else -> 0L
        }

    val reductionPercent: Int
        get() {
            if (originalBytes <= 0L) return 0
            val target = targetOrActualBytes
            val ratio = (1.0 - (target.toDouble() / originalBytes.toDouble())) * 100.0
            return ratio.roundToInt().coerceIn(-99, 99)
        }
}

data class LifetimeStats(
    val totalFilesOptimized: Int = 0,
    val totalOriginalBytes: Long = 0L,
    val totalCompressedBytes: Long = 0L
) {
    val totalSavedBytes: Long
        get() = max(0L, totalOriginalBytes - totalCompressedBytes)

    val averageReductionPercent: Int
        get() {
            if (totalOriginalBytes <= 0L) return 0
            return ((totalSavedBytes.toDouble() / totalOriginalBytes.toDouble()) * 100.0)
                .roundToInt()
                .coerceIn(0, 99)
        }
}

data class BatchSummary(
    val totalCount: Int = 0,
    val pendingCount: Int = 0,
    val runningCount: Int = 0,
    val completedCount: Int = 0,
    val skippedCount: Int = 0,
    val failedCount: Int = 0,
    val cancelledCount: Int = 0,
    val totalOriginalBytes: Long = 0L,
    val totalEstimatedBytes: Long = 0L,
    val completedOriginalBytes: Long = 0L,
    val completedCompressedBytes: Long = 0L,
    val overallProgress: Float = 0f
) {
    val isProcessing: Boolean
        get() = runningCount > 0

    val hasRetryableItems: Boolean
        get() = failedCount > 0 || cancelledCount > 0

    val actualSavedBytes: Long
        get() = max(0L, completedOriginalBytes - completedCompressedBytes)

    val estimatedSavedBytes: Long
        get() = max(0L, totalOriginalBytes - totalEstimatedBytes)

    val actualReductionPercent: Int
        get() {
            if (completedOriginalBytes <= 0L) return 0
            return ((actualSavedBytes.toDouble() / completedOriginalBytes.toDouble()) * 100.0)
                .roundToInt()
                .coerceIn(0, 99)
        }
}

object SizeFormatter {

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    fun formatDuration(durationMs: Long): String {
        if (durationMs <= 0L) return "0:00"
        val totalSeconds = durationMs / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    fun formatBitrateKbps(kbps: Int): String {
        return if (kbps >= 1000) {
            String.format(Locale.US, "%.1f Mbps", kbps / 1000.0)
        } else {
            "$kbps kbps"
        }
    }

    /**
     * Caps the target bitrate to 70% of the source bitrate when known so transcoding
     * does not waste cycles or inflate already-efficient videos.
     */
    fun computeEffectiveVideoBitrateKbps(
        targetBitrateKbps: Int,
        sourceBitrateKbps: Int
    ): Int {
        return if (sourceBitrateKbps > 0) {
            min(targetBitrateKbps.toDouble(), sourceBitrateKbps * 0.7)
                .roundToInt()
                .coerceIn(500, 20_000)
        } else {
            targetBitrateKbps.coerceIn(500, 20_000)
        }
    }

    fun isSourceVideoAlreadyBelowTarget(
        targetBitrateKbps: Int,
        sourceBitrateKbps: Int
    ): Boolean {
        return sourceBitrateKbps > 0 && sourceBitrateKbps < targetBitrateKbps
    }

    /**
     * Estimates compressed output size deterministically from source dimensions, duration,
     * source bitrate, and the selected [CompressionSettings] without decoding full media payloads.
     */
    fun estimateCompressedBytes(
        kind: MediaKind,
        originalBytes: Long,
        width: Int,
        height: Int,
        durationMs: Long,
        settings: CompressionSettings,
        sourceBitrateKbps: Int = 0
    ): Long {
        if (originalBytes <= 0L) return 0L
        return when (kind) {
            MediaKind.IMAGE -> {
                val maxEdge = max(width, height).coerceAtLeast(1)
                val dimScale = if (settings.imageMaxDimension > 0 && maxEdge > settings.imageMaxDimension) {
                    val linear = settings.imageMaxDimension.toDouble() / maxEdge.toDouble()
                    (linear * linear).coerceIn(0.12, 1.0)
                } else {
                    1.0
                }
                val qualityFactor = ((settings.imageQuality.toDouble() / 100.0) * 0.72 + 0.08)
                    .coerceIn(0.18, 0.92)
                val formatMultiplier = if (settings.imageFormat == ImageOutputFormat.WEBP) 0.78 else 1.0
                val estimated = (originalBytes * dimScale * qualityFactor * formatMultiplier).roundToLong()
                val minFloor = min(originalBytes, max(12_000L, (originalBytes * 0.06).roundToLong()))
                estimated.coerceIn(minFloor, originalBytes)
            }

            MediaKind.VIDEO -> {
                // Videos already below the target bitrate are skipped up front, so keep original size.
                if (isSourceVideoAlreadyBelowTarget(settings.videoBitrateKbps, sourceBitrateKbps)) {
                    return originalBytes
                }

                val effectiveBitrateKbps = computeEffectiveVideoBitrateKbps(
                    targetBitrateKbps = settings.videoBitrateKbps,
                    sourceBitrateKbps = sourceBitrateKbps
                )
                val videoBps = effectiveBitrateKbps.toDouble() * 1000.0
                val audioBps = if (settings.removeVideoAudio) 0.0 else 128_000.0
                val codecEfficiency = if (settings.videoCodec == VideoCodecOption.H265) 0.86 else 1.0
                if (durationMs > 0L) {
                    val durationSec = durationMs / 1000.0
                    val estimatedByBitrate = ((videoBps + audioBps) * codecEfficiency / 8.0 * durationSec)
                        .roundToLong()
                    // Cap at originalBytes instead of 0.95*originalBytes so small clips never show fake savings.
                    val minFloor = min(originalBytes, max(50_000L, (originalBytes * 0.08).roundToLong()))
                    estimatedByBitrate.coerceIn(minFloor, originalBytes)
                } else {
                    val fallbackRatio = when (settings.preset) {
                        CompressionPreset.HIGH_QUALITY -> 0.58
                        CompressionPreset.BALANCED -> 0.38
                        CompressionPreset.COMPACT -> 0.22
                        CompressionPreset.CUSTOM -> 0.42
                    }
                    (originalBytes * fallbackRatio).roundToLong().coerceIn(1L, originalBytes)
                }
            }
        }
    }
}
