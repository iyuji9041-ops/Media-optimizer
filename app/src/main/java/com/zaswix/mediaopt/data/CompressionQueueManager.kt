package com.zaswix.mediaopt.data

import android.content.Context
import android.net.Uri
import com.zaswix.mediaopt.domain.model.CompressionSettings
import com.zaswix.mediaopt.domain.model.JobStatus
import com.zaswix.mediaopt.domain.model.LifetimeStats
import com.zaswix.mediaopt.domain.model.MediaCompressionJob
import com.zaswix.mediaopt.domain.model.MediaKind
import com.zaswix.mediaopt.domain.model.SizeFormatter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Process-scoped singleton holding the compression queue, active jobs, and worker engine.
 * Keeping this state outside [androidx.lifecycle.ViewModel] ensures active batches survive
 * Activity/ViewModel recreation while [CompressionForegroundService] keeps the process alive.
 */
object CompressionQueueManager {

    private var initialized = false
    private lateinit var appContext: Context
    private lateinit var mediaStoreWriter: MediaStoreWriter
    private lateinit var metadataResolver: MediaPickerMetadataResolver
    private lateinit var imageCompressor: ImageCompressor
    private lateinit var videoCompressor: VideoCompressor
    private lateinit var compressionEngine: CompressionEngine
    private lateinit var settingsRepository: SettingsAndStatsRepository

    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _queueFlow = MutableStateFlow<List<MediaCompressionJob>>(emptyList())
    val queueFlow: StateFlow<List<MediaCompressionJob>> = _queueFlow.asStateFlow()

    private val _batchJobIds = MutableStateFlow<Set<String>>(emptySet())
    val batchJobIds: StateFlow<Set<String>> = _batchJobIds.asStateFlow()

    private val _isImportingFlow = MutableStateFlow(false)
    val isImportingFlow: StateFlow<Boolean> = _isImportingFlow.asStateFlow()

    private val _snackbarFlow = MutableStateFlow<String?>(null)
    val snackbarFlow: StateFlow<String?> = _snackbarFlow.asStateFlow()

    val settingsFlow: Flow<CompressionSettings>
        get() = settingsRepository.settingsFlow

    val lifetimeStatsFlow: Flow<LifetimeStats>
        get() = settingsRepository.lifetimeStatsFlow

    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        appContext = context.applicationContext
        mediaStoreWriter = MediaStoreWriter(appContext)
        metadataResolver = MediaPickerMetadataResolver(appContext)
        imageCompressor = ImageCompressor(appContext, mediaStoreWriter)
        videoCompressor = VideoCompressor(appContext, mediaStoreWriter)
        compressionEngine = CompressionEngine(imageCompressor, videoCompressor)
        settingsRepository = SettingsAndStatsRepository(appContext)
        initialized = true
    }

    fun consumeSnackbar() {
        _snackbarFlow.value = null
    }

    fun onMediaPicked(
        uris: List<Uri>,
        settings: CompressionSettings,
        forcedKind: MediaKind? = null,
        onItemsAdded: () -> Unit = {}
    ) {
        if (uris.isEmpty()) return

        engineScope.launch {
            _isImportingFlow.value = true
            try {
                val existingUris = _queueFlow.value.mapTo(HashSet()) { it.sourceUri }
                val resolvedJobs = mutableListOf<MediaCompressionJob>()
                var skippedDuplicates = 0

                for (uri in uris) {
                    if (existingUris.contains(uri)) {
                        skippedDuplicates++
                        continue
                    }
                    val job = metadataResolver.resolveJob(
                        uri = uri,
                        settings = settings,
                        forcedKind = forcedKind
                    )
                    if (job != null) {
                        resolvedJobs.add(job)
                        existingUris.add(uri)
                    }
                }

                if (resolvedJobs.isNotEmpty()) {
                    _queueFlow.update { current -> current + resolvedJobs }
                    onItemsAdded()
                    val message = buildString {
                        append("Added ${resolvedJobs.size} ")
                        append(if (resolvedJobs.size == 1) "file" else "files")
                        append(" to queue")
                        if (skippedDuplicates > 0) {
                            append(" ($skippedDuplicates duplicate skipped)")
                        }
                    }
                    _snackbarFlow.value = message
                } else if (skippedDuplicates > 0) {
                    _snackbarFlow.value = "Selected files are already in the queue"
                } else {
                    _snackbarFlow.value = "No supported image or video files found"
                }
            } finally {
                _isImportingFlow.value = false
            }
        }
    }

    fun startPendingQueue(settings: CompressionSettings) {
        val pendingJobs = _queueFlow.value.filter { it.status is JobStatus.Pending }
        if (pendingJobs.isEmpty()) {
            val retryable = _queueFlow.value.filter {
                it.status is JobStatus.Failed || it.status is JobStatus.Cancelled
            }
            if (retryable.isNotEmpty()) {
                enqueueSpecificJobs(retryable, settings)
            }
            return
        }
        enqueueSpecificJobs(pendingJobs, settings)
    }

    fun retryAllFailed(settings: CompressionSettings) {
        val retryable = _queueFlow.value.filter {
            it.status is JobStatus.Failed || it.status is JobStatus.Cancelled
        }
        if (retryable.isEmpty()) return
        enqueueSpecificJobs(retryable, settings)
    }

    fun retryJob(jobId: String, settings: CompressionSettings) {
        val target = _queueFlow.value.firstOrNull { it.id == jobId } ?: return
        if (target.isActive) return
        enqueueSpecificJobs(listOf(target), settings)
    }

    fun cancelJob(jobId: String) {
        compressionEngine.cancelJob(jobId)
        updateJobStatus(jobId, JobStatus.Cancelled)
    }

    fun cancelAll() {
        compressionEngine.cancelAll()
        _queueFlow.update { items ->
            items.map { item ->
                if (item.status is JobStatus.Running) {
                    item.copy(status = JobStatus.Cancelled)
                } else {
                    item
                }
            }
        }
        _batchJobIds.value = emptySet()
        _snackbarFlow.value = "Compression cancelled"
    }

    fun removeJob(jobId: String) {
        compressionEngine.cancelJob(jobId)
        _queueFlow.update { items -> items.filterNot { it.id == jobId } }
        _batchJobIds.update { it - jobId }
    }

    fun clearCompleted() {
        _queueFlow.update { items ->
            items.filterNot { it.status is JobStatus.Completed || it.status is JobStatus.Skipped }
        }
    }

    fun clearAllQueue() {
        compressionEngine.cancelAll()
        _queueFlow.value = emptyList()
        _batchJobIds.value = emptySet()
    }

    fun clearBatchTracking() {
        _batchJobIds.value = emptySet()
    }

    fun saveAndRecalculateSettings(updated: CompressionSettings) {
        engineScope.launch {
            settingsRepository.saveSettings(updated)
        }
        // Recalculate size estimates for pending/failed/cancelled items immediately.
        _queueFlow.update { items ->
            items.map { item ->
                if (item.status is JobStatus.Completed ||
                    item.status is JobStatus.Running ||
                    item.status is JobStatus.Skipped
                ) {
                    item
                } else {
                    item.copy(
                        estimatedCompressedBytes = SizeFormatter.estimateCompressedBytes(
                            kind = item.kind,
                            originalBytes = item.originalBytes,
                            width = item.width,
                            height = item.height,
                            durationMs = item.durationMs,
                            settings = updated,
                            sourceBitrateKbps = item.sourceBitrateKbps
                        )
                    )
                }
            }
        }
    }

    fun resetLifetimeStats() {
        engineScope.launch {
            settingsRepository.resetLifetimeStats()
            _snackbarFlow.value = "Lifetime savings counter reset"
        }
    }

    private fun enqueueSpecificJobs(
        jobs: List<MediaCompressionJob>,
        settings: CompressionSettings
    ) {
        if (jobs.isEmpty()) return
        val jobIds = jobs.mapTo(HashSet()) { it.id }

        // Mark jobs Running synchronously before starting the foreground service so the service's
        // first queue check does not see zero active jobs and shut down prematurely.
        _batchJobIds.update { current -> current + jobIds }
        _queueFlow.update { items ->
            items.map { item ->
                if (item.id in jobIds && item.status !is JobStatus.Running) {
                    item.copy(status = JobStatus.Running(0f, "Waiting for worker"))
                } else {
                    item
                }
            }
        }

        CompressionForegroundService.start(appContext)

        compressionEngine.enqueueJobs(
            scope = engineScope,
            jobs = jobs,
            settings = settings,
            onStatusUpdate = ::updateJobStatus,
            onJobCompletedStats = { original, compressed ->
                settingsRepository.recordOptimization(original, compressed)
            }
        )
    }

    private fun updateJobStatus(jobId: String, status: JobStatus) {
        _queueFlow.update { items ->
            items.map { item ->
                if (item.id == jobId) item.copy(status = status) else item
            }
        }
    }
}
