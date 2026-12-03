package com.zaswix.mediaopt.data

import com.zaswix.mediaopt.domain.model.CompressionSettings
import com.zaswix.mediaopt.domain.model.JobStatus
import com.zaswix.mediaopt.domain.model.MediaCompressionJob
import com.zaswix.mediaopt.domain.model.MediaKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates offline batch compression with strict memory and hardware-codec concurrency bounds:
 * - Images run with at most [MAX_CONCURRENT_IMAGES] parallel workers on Dispatchers.IO so
 *   low-RAM devices never decode unbounded bitmaps simultaneously.
 * - Videos run strictly sequentially ([MAX_CONCURRENT_VIDEOS] = 1) because hardware MediaCodec
 *   instances are limited system resources.
 */
class CompressionCoordinator(
    private val imageCompressor: ImageCompressor,
    private val videoCompressor: VideoCompressor
) {
    private val imageSemaphore = Semaphore(permits = MAX_CONCURRENT_IMAGES)
    private val videoSemaphore = Semaphore(permits = MAX_CONCURRENT_VIDEOS)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    fun enqueue(
        scope: CoroutineScope,
        job: MediaCompressionJob,
        settings: CompressionSettings,
        onStatusChanged: (jobId: String, status: JobStatus) -> Unit,
        onCompletedStats: suspend (originalBytes: Long, compressedBytes: Long) -> Unit
    ) {
        if (activeJobs[job.id]?.isActive == true) return

        val coroutineJob = scope.launch {
            val semaphore = when (job.kind) {
                MediaKind.IMAGE -> imageSemaphore
                MediaKind.VIDEO -> videoSemaphore
            }
            val queuedLabel = if (job.kind == MediaKind.VIDEO) {
                "Waiting for video encoder"
            } else {
                "Waiting for worker slot"
            }
            onStatusChanged(job.id, JobStatus.Running(progress = 0.01f, stageLabel = queuedLabel))

            try {
                semaphore.withPermit {
                    when (job.kind) {
                        MediaKind.IMAGE -> {
                            val result = imageCompressor.compress(
                                sourceUri = job.sourceUri,
                                displayName = job.displayName,
                                settings = settings,
                                onProgress = { progress, stage ->
                                    onStatusChanged(job.id, JobStatus.Running(progress, stage))
                                }
                            )
                            onStatusChanged(
                                job.id,
                                JobStatus.Completed(
                                    outputUri = result.savedMedia.uri,
                                    outputDisplayPath = result.savedMedia.displayPath,
                                    compressedBytes = result.savedMedia.writtenBytes,
                                    outputWidth = result.outputWidth,
                                    outputHeight = result.outputHeight,
                                    elapsedMs = result.elapsedMs,
                                    exifPreserved = result.exifPreserved
                                )
                            )
                            onCompletedStats(job.originalBytes, result.savedMedia.writtenBytes)
                        }

                        MediaKind.VIDEO -> {
                            val result = videoCompressor.compress(
                                sourceUri = job.sourceUri,
                                displayName = job.displayName,
                                sourceWidth = job.width,
                                sourceHeight = job.height,
                                settings = settings,
                                onProgress = { progress, stage ->
                                    onStatusChanged(job.id, JobStatus.Running(progress, stage))
                                }
                            )
                            onStatusChanged(
                                job.id,
                                JobStatus.Completed(
                                    outputUri = result.savedMedia.uri,
                                    outputDisplayPath = result.savedMedia.displayPath,
                                    compressedBytes = result.savedMedia.writtenBytes,
                                    outputWidth = result.outputWidth,
                                    outputHeight = result.outputHeight,
                                    elapsedMs = result.elapsedMs,
                                    exifPreserved = false
                                )
                            )
                            onCompletedStats(job.originalBytes, result.savedMedia.writtenBytes)
                        }
                    }
                }
            } catch (_: CancellationException) {
                onStatusChanged(job.id, JobStatus.Cancelled)
            } catch (t: Throwable) {
                val message = t.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "Compression failed unexpectedly."
                onStatusChanged(job.id, JobStatus.Failed(message))
            } finally {
                activeJobs.remove(job.id)
            }
        }

        activeJobs[job.id] = coroutineJob
    }

    fun cancel(jobId: String) {
        activeJobs.remove(jobId)?.cancel()
    }

    fun cancelAll() {
        val snapshot = activeJobs.keys.toList()
        for (id in snapshot) {
            activeJobs.remove(id)?.cancel()
        }
    }

    companion object {
        private const val MAX_CONCURRENT_IMAGES = 2
        private const val MAX_CONCURRENT_VIDEOS = 1
    }
}
