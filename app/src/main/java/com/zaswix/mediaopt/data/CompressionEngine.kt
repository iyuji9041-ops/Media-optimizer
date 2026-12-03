package com.zaswix.mediaopt.data

import com.zaswix.mediaopt.domain.model.CompressionSettings
import com.zaswix.mediaopt.domain.model.JobStatus
import com.zaswix.mediaopt.domain.model.MediaCompressionJob
import com.zaswix.mediaopt.domain.model.MediaKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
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
 * All launched jobs are bound to the caller's [CoroutineScope] (the singleton queue manager)
 * so active batches survive configuration changes while [CompressionForegroundService] runs.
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
            if (activeJobs[item.id]?.isActive == true) return@forEach

            // Use LAZY start so activeJobs[item.id] is populated before the coroutine can reach finally.
            val jobHandle = scope.launch(Dispatchers.Default, start = CoroutineStart.LAZY) {
                val currentJob = coroutineContext[Job]
                try {
                    onStatusUpdate(item.id, JobStatus.Running(0f, "Waiting for worker"))
                    val finalStatus: JobStatus = when (item.kind) {
                        MediaKind.IMAGE -> imagePoolSemaphore.withPermit {
                            when (
                                val result = imageCompressor.compress(
                                    sourceUri = item.sourceUri,
                                    displayName = item.displayName,
                                    originalBytes = item.originalBytes,
                                    settings = settings,
                                    onProgress = { progress, stage ->
                                        onStatusUpdate(item.id, JobStatus.Running(progress, stage))
                                    }
                                )
                            ) {
                                is ImageCompressionResult.Completed -> JobStatus.Completed(
                                    outputUri = result.savedMedia.uri,
                                    outputDisplayPath = result.savedMedia.displayPath,
                                    compressedBytes = result.savedMedia.writtenBytes,
                                    outputWidth = result.outputWidth,
                                    outputHeight = result.outputHeight,
                                    elapsedMs = result.elapsedMs,
                                    exifPreserved = result.exifPreserved
                                )

                                is ImageCompressionResult.Skipped -> JobStatus.Skipped(
                                    reason = result.reason
                                )
                            }
                        }

                        MediaKind.VIDEO -> videoPoolSemaphore.withPermit {
                            when (
                                val result = videoCompressor.compress(
                                    sourceUri = item.sourceUri,
                                    displayName = item.displayName,
                                    originalBytes = item.originalBytes,
                                    sourceWidth = item.width,
                                    sourceHeight = item.height,
                                    sourceBitrateKbps = item.sourceBitrateKbps,
                                    settings = settings,
                                    onProgress = { progress, stage ->
                                        onStatusUpdate(item.id, JobStatus.Running(progress, stage))
                                    }
                                )
                            ) {
                                is VideoCompressionResult.Completed -> JobStatus.Completed(
                                    outputUri = result.savedMedia.uri,
                                    outputDisplayPath = result.savedMedia.displayPath,
                                    compressedBytes = result.savedMedia.writtenBytes,
                                    outputWidth = result.outputWidth,
                                    outputHeight = result.outputHeight,
                                    elapsedMs = result.elapsedMs,
                                    exifPreserved = false
                                )

                                is VideoCompressionResult.Skipped -> JobStatus.Skipped(
                                    reason = result.reason
                                )
                            }
                        }
                    }

                    onStatusUpdate(item.id, finalStatus)
                    // Do not record Skipped jobs in lifetime savings stats.
                    if (finalStatus is JobStatus.Completed) {
                        onJobCompletedStats(item.originalBytes, finalStatus.compressedBytes)
                    }
                } catch (_: CancellationException) {
                    onStatusUpdate(item.id, JobStatus.Cancelled)
                } catch (t: Throwable) {
                    val message = t.localizedMessage?.takeIf { it.isNotBlank() }
                        ?: "Compression failed unexpectedly."
                    onStatusUpdate(item.id, JobStatus.Failed(message))
                } finally {
                    // Identity-checked remove prevents an older cancelled job from clearing a retried job's handle.
                    if (currentJob != null) {
                        activeJobs.remove(item.id, currentJob)
                    }
                }
            }

            activeJobs[item.id] = jobHandle
            jobHandle.start()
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
