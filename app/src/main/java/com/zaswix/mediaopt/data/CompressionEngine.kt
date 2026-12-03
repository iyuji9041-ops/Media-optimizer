package com.zaswix.mediaopt.data

import com.zaswix.mediaopt.domain.model.CompressionSettings
import com.zaswix.mediaopt.domain.model.JobStatus
import com.zaswix.mediaopt.domain.model.MediaCompressionJob
import com.zaswix.mediaopt.domain.model.MediaKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates offline batch image and video compression with strict resource ceilings:
 * - Images run in a bounded 2-worker pool on [Dispatchers.IO] to prevent OOM on low-RAM devices.
 * - Videos run strictly sequentially (1 permit) because hardware MediaCodec instances are scarce.
 *
 * All launched jobs are bound to the caller's lifecycle-safe [CoroutineScope] (typically
 * `viewModelScope`), surviving configuration changes and cancelling cleanly when cleared.
 */
class CompressionEngine(
    private val imageCompressor: ImageCompressor,
    private val videoCompressor: VideoCompressor
) {
    private val imagePoolSemaphore = Semaphore(permits = MAX_CONCURRENT_IMAGES)
    private val videoPoolSemaphore = Semaphore(permits = MAX_CONCURRENT_VIDEOS)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    fun enqueueJobs(
        scope: CoroutineScope,
        jobs: List<MediaCompressionJob>,
        settings: CompressionSettings,
        onStatusUpdate: (jobId: String, status: JobStatus) -> Unit,
        onJobCompletedStats: suspend (originalBytes: Long, compressedBytes: Long) -> Unit
    ) {
        jobs.forEach { item ->
            if (activeJobs.containsKey(item.id)) return@forEach

            val jobHandle = scope.launch(Dispatchers.Default) {
                try {
                    onStatusUpdate(item.id, JobStatus.Running(0f, "Waiting for worker"))
                    val completedStatus = when (item.kind) {
                        MediaKind.IMAGE -> imagePoolSemaphore.withPermit {
                            val result = imageCompressor.compress(
                                sourceUri = item.sourceUri,
                                displayName = item.displayName,
                                settings = settings,
                                onProgress = { progress, stage ->
                                    onStatusUpdate(item.id, JobStatus.Running(progress, stage))
                                }
                            )
                            JobStatus.Completed(
                                outputUri = result.savedMedia.uri,
                                outputDisplayPath = result.savedMedia.displayPath,
                                compressedBytes = result.savedMedia.writtenBytes,
                                outputWidth = result.outputWidth,
                                outputHeight = result.outputHeight,
                                elapsedMs = result.elapsedMs,
                                exifPreserved = result.exifPreserved
                            )
                        }

                        MediaKind.VIDEO -> videoPoolSemaphore.withPermit {
                            val result = videoCompressor.compress(
                                sourceUri = item.sourceUri,
                                displayName = item.displayName,
                                sourceWidth = item.width,
                                sourceHeight = item.height,
                                settings = settings,
                                onProgress = { progress, stage ->
                                    onStatusUpdate(item.id, JobStatus.Running(progress, stage))
                                }
                            )
                            JobStatus.Completed(
                                outputUri = result.savedMedia.uri,
                                outputDisplayPath = result.savedMedia.displayPath,
                                compressedBytes = result.savedMedia.writtenBytes,
                                outputWidth = result.outputWidth,
                                outputHeight = result.outputHeight,
                                elapsedMs = result.elapsedMs,
                                exifPreserved = false
                            )
                        }
                    }

                    onStatusUpdate(item.id, completedStatus)
                    onJobCompletedStats(item.originalBytes, completedStatus.compressedBytes)
                } catch (_: CancellationException) {
                    onStatusUpdate(item.id, JobStatus.Cancelled)
                } catch (t: Throwable) {
                    val message = t.localizedMessage?.takeIf { it.isNotBlank() }
                        ?: "Compression failed unexpectedly."
                    onStatusUpdate(item.id, JobStatus.Failed(message))
                } finally {
                    activeJobs.remove(item.id)
                }
            }

            activeJobs[item.id] = jobHandle
        }
    }

    fun cancelJob(jobId: String) {
        activeJobs.remove(jobId)?.cancel()
    }

    fun cancelAll() {
        val snapshot = activeJobs.values.toList()
        activeJobs.clear()
        snapshot.forEach { it.cancel() }
    }

    companion object {
        private const val MAX_CONCURRENT_IMAGES = 2
        private const val MAX_CONCURRENT_VIDEOS = 1
    }
}
