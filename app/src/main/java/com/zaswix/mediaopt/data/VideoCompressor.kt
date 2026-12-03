package com.zaswix.mediaopt.data

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.zaswix.mediaopt.domain.model.CompressionSettings
import com.zaswix.mediaopt.domain.model.MediaKind
import com.zaswix.mediaopt.domain.model.SizeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface VideoCompressionResult {
    data class Completed(
        val savedMedia: SavedMediaResult,
        val outputWidth: Int,
        val outputHeight: Int,
        val elapsedMs: Long
    ) : VideoCompressionResult

    data class Skipped(
        val reason: String
    ) : VideoCompressionResult
}

/**
 * Offline video compression engine backed by Jetpack Media3 [Transformer].
 *
 * Threading invariant:
 * Media3 requires every call to [Transformer.Builder.build], [Transformer.start],
 * [Transformer.getProgress], and [Transformer.cancel] to run on the same application
 * Looper thread. We pin Transformer lifecycle calls to [Dispatchers.Main.immediate]
 * (Looper.getMainLooper()), while hardware decoding/encoding executes asynchronously
 * inside Media3's internal worker threads, and final MediaStore I/O runs on [Dispatchers.IO].
 */
class VideoCompressor(
    context: Context,
    private val mediaStoreWriter: MediaStoreWriter
) {
    private val appContext = context.applicationContext

    @OptIn(UnstableApi::class)
    suspend fun compress(
        sourceUri: Uri,
        displayName: String,
        originalBytes: Long,
        sourceWidth: Int,
        sourceHeight: Int,
        sourceBitrateKbps: Int,
        settings: CompressionSettings,
        onProgress: (Float, String) -> Unit
    ): VideoCompressionResult {
        // Skip up front when source bitrate is already below the requested target bitrate.
        if (SizeFormatter.isSourceVideoAlreadyBelowTarget(settings.videoBitrateKbps, sourceBitrateKbps)) {
            return VideoCompressionResult.Skipped(
                reason = "Already optimized - output would be larger"
            )
        }

        val effectiveBitrateKbps = SizeFormatter.computeEffectiveVideoBitrateKbps(
            targetBitrateKbps = settings.videoBitrateKbps,
            sourceBitrateKbps = sourceBitrateKbps
        )

        val startTime = System.currentTimeMillis()
        val tempOutputFile = withContext(Dispatchers.IO) {
            File.createTempFile("mediaopt_vid_", ".mp4", appContext.cacheDir)
        }

        try {
            onProgress(0.02f, "Preparing video pipeline")
            coroutineContext.ensureActive()

            val exportResult = runTransformerOnMainLooper(
                sourceUri = sourceUri,
                sourceWidth = sourceWidth,
                sourceHeight = sourceHeight,
                outputPath = tempOutputFile.absolutePath,
                effectiveBitrateKbps = effectiveBitrateKbps,
                settings = settings,
                onProgress = onProgress
            )

            coroutineContext.ensureActive()

            // Discard output without publishing if transcoding did not reduce file size.
            val outputBytes = withContext(Dispatchers.IO) { tempOutputFile.length() }
            if (originalBytes > 0L && outputBytes >= originalBytes) {
                withContext(Dispatchers.IO) { tempOutputFile.delete() }
                return VideoCompressionResult.Skipped(
                    reason = "Already optimized - output would be larger"
                )
            }

            onProgress(0.96f, "Saving to MediaStore")

            val saved = mediaStoreWriter.publishFile(
                sourceTempFile = tempOutputFile,
                originalDisplayName = displayName,
                kind = MediaKind.VIDEO,
                mimeType = "video/mp4",
                extension = "mp4",
                folderName = settings.outputFolderName
            )

            val outW = exportResult.width.takeIf { it > 0 } ?: sourceWidth
            val outH = exportResult.height.takeIf { it > 0 } ?: sourceHeight

            onProgress(1f, "Completed")

            return VideoCompressionResult.Completed(
                savedMedia = saved,
                outputWidth = outW,
                outputHeight = outH,
                elapsedMs = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
            )
        } finally {
            withContext(Dispatchers.IO) {
                runCatching {
                    if (tempOutputFile.exists()) tempOutputFile.delete()
                }
            }
        }
    }

    @OptIn(UnstableApi::class)
    private suspend fun runTransformerOnMainLooper(
        sourceUri: Uri,
        sourceWidth: Int,
        sourceHeight: Int,
        outputPath: String,
        effectiveBitrateKbps: Int,
        settings: CompressionSettings,
        onProgress: (Float, String) -> Unit
    ): ExportResult = withContext(Dispatchers.Main.immediate) {
        suspendCancellableCoroutine { continuation ->
            val mainHandler = Handler(Looper.getMainLooper())
            val progressHolder = ProgressHolder()
            var isFinished = false

            val videoEffects = buildList<Effect> {
                val targetHeight = settings.videoMaxHeight
                // Only attach Presentation downscaling if the video exceeds the target height
                // so we never waste GPU/codec cycles upscaling smaller clips.
                val shorterEdge = minOf(
                    sourceWidth.takeIf { it > 0 } ?: Int.MAX_VALUE,
                    sourceHeight.takeIf { it > 0 } ?: Int.MAX_VALUE
                )
                if (targetHeight > 0 && shorterEdge > targetHeight) {
                    add(Presentation.createForShortSide(targetHeight))
                }
            }

            val mediaItem = MediaItem.fromUri(sourceUri)
            val editedMediaItem = EditedMediaItem.Builder(mediaItem)
                .setRemoveAudio(settings.removeVideoAudio)
                .setEffects(Effects(emptyList(), videoEffects))
                .build()

            val videoEncoderSettings = VideoEncoderSettings.Builder()
                .setBitrate(effectiveBitrateKbps.coerceIn(500, 20_000) * 1000)
                .build()

            val encoderFactory = DefaultEncoderFactory.Builder(appContext)
                .setEnableFallback(true)
                .setRequestedVideoEncoderSettings(videoEncoderSettings)
                .build()

            var progressRunnable: Runnable? = null

            val listener = object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    isFinished = true
                    progressRunnable?.let { mainHandler.removeCallbacks(it) }
                    if (continuation.isActive) {
                        continuation.resume(exportResult)
                    }
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    isFinished = true
                    progressRunnable?.let { mainHandler.removeCallbacks(it) }
                    if (continuation.isActive) {
                        val detail = exportException.localizedMessage
                            ?: "Video export error (${exportException.errorCodeName})"
                        continuation.resumeWithException(IllegalStateException(detail, exportException))
                    }
                }
            }

            val transformer = Transformer.Builder(appContext)
                .setLooper(Looper.getMainLooper())
                .setVideoMimeType(settings.videoCodec.mimeType)
                .setEncoderFactory(encoderFactory)
                .addListener(listener)
                .build()

            progressRunnable = object : Runnable {
                override fun run() {
                    if (isFinished || !continuation.isActive) return
                    val state = transformer.getProgress(progressHolder)
                    when (state) {
                        Transformer.PROGRESS_STATE_AVAILABLE -> {
                            val pct = progressHolder.progress.coerceIn(0, 100)
                            val normalized = (0.04f + (pct / 100f) * 0.90f).coerceIn(0.04f, 0.94f)
                            onProgress(normalized, "Transcoding $pct%")
                        }
                        Transformer.PROGRESS_STATE_WAITING_FOR_AVAILABILITY -> {
                            onProgress(0.04f, "Initializing codec")
                        }
                        else -> Unit
                    }
                    if (!isFinished && state != Transformer.PROGRESS_STATE_NOT_STARTED) {
                        mainHandler.postDelayed(this, PROGRESS_POLL_INTERVAL_MS)
                    }
                }
            }

            continuation.invokeOnCancellation {
                isFinished = true
                // Cancel strictly on Main Looper to release hardware MediaCodec buffers immediately.
                mainHandler.post {
                    progressRunnable?.let { mainHandler.removeCallbacks(it) }
                    runCatching { transformer.cancel() }
                }
            }

            try {
                transformer.start(editedMediaItem, outputPath)
                mainHandler.postDelayed(progressRunnable, PROGRESS_POLL_INTERVAL_MS)
            } catch (t: Throwable) {
                isFinished = true
                progressRunnable?.let { mainHandler.removeCallbacks(it) }
                if (continuation.isActive) {
                    continuation.resumeWithException(t)
                }
            }
        }
    }

    companion object {
        private const val PROGRESS_POLL_INTERVAL_MS = 220L
    }
}
