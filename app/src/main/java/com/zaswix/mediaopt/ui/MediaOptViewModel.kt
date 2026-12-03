package com.zaswix.mediaopt.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.zaswix.mediaopt.data.CompressionEngine
import com.zaswix.mediaopt.data.ImageCompressor
import com.zaswix.mediaopt.data.MediaPickerMetadataResolver
import com.zaswix.mediaopt.data.MediaStoreWriter
import com.zaswix.mediaopt.data.SettingsAndStatsRepository
import com.zaswix.mediaopt.data.VideoCompressor
import com.zaswix.mediaopt.domain.model.BatchSummary
import com.zaswix.mediaopt.domain.model.CompressionPreset
import com.zaswix.mediaopt.domain.model.CompressionSettings
import com.zaswix.mediaopt.domain.model.ImageOutputFormat
import com.zaswix.mediaopt.domain.model.JobStatus
import com.zaswix.mediaopt.domain.model.LifetimeStats
import com.zaswix.mediaopt.domain.model.MediaCompressionJob
import com.zaswix.mediaopt.domain.model.MediaKind
import com.zaswix.mediaopt.domain.model.SizeFormatter
import com.zaswix.mediaopt.domain.model.VideoCodecOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class MediaOptTab(val route: String) {
    QUEUE("queue"),
    PRESETS("presets"),
    SUMMARY("summary")
}

data class MediaOptUiState(
    val queue: List<MediaCompressionJob> = emptyList(),
    val settings: CompressionSettings = CompressionSettings(),
    val lifetimeStats: LifetimeStats = LifetimeStats(),
    val summary: BatchSummary = BatchSummary(),
    val activeTab: MediaOptTab = MediaOptTab.QUEUE,
    val isImporting: Boolean = false,
    val snackbarMessage: String? = null
)

/**
 * Lifecycle-safe ViewModel owning the compression queue, active Media3/ImageDecoder jobs,
 * and persistent offline settings. Surviving configuration changes keeps long-running
 * video transcodes and image batches uninterrupted.
 */
class MediaOptViewModel(
    application: Application
) : AndroidViewModel(application) {

    private val mediaStoreWriter = MediaStoreWriter(application)
    private val metadataResolver = MediaPickerMetadataResolver(application)
    private val imageCompressor = ImageCompressor(application, mediaStoreWriter)
    private val videoCompressor = VideoCompressor(application, mediaStoreWriter)
    private val compressionEngine = CompressionEngine(imageCompressor, videoCompressor)
    private val settingsRepository = SettingsAndStatsRepository(application)

    private val queueFlow = MutableStateFlow<List<MediaCompressionJob>>(emptyList())
    private val activeTabFlow = MutableStateFlow(MediaOptTab.QUEUE)
    private val isImportingFlow = MutableStateFlow(false)
    private val snackbarFlow = MutableStateFlow<String?>(null)

    private val latestSettings = settingsRepository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = CompressionSettings()
    )

    private val latestLifetimeStats = settingsRepository.lifetimeStatsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = LifetimeStats()
    )

    private data class AuxUiState(
        val activeTab: MediaOptTab,
        val isImporting: Boolean,
        val snackbarMessage: String?
    )

    val uiState: StateFlow<MediaOptUiState> = combine(
        queueFlow,
        latestSettings,
        latestLifetimeStats,
        combine(activeTabFlow, isImportingFlow, snackbarFlow) { tab, importing, message ->
            AuxUiState(tab, importing, message)
        }
    ) { queue, settings, lifetimeStats, aux ->
        MediaOptUiState(
            queue = queue,
            settings = settings,
            lifetimeStats = lifetimeStats,
            summary = computeBatchSummary(queue),
            activeTab = aux.activeTab,
            isImporting = aux.isImporting,
            snackbarMessage = aux.snackbarMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MediaOptUiState()
    )

    fun selectTab(tab: MediaOptTab) {
        activeTabFlow.value = tab
    }

    fun consumeSnackbar() {
        snackbarFlow.value = null
    }

    fun onMediaPicked(uris: List<Uri>, forcedKind: MediaKind? = null) {
        if (uris.isEmpty()) return

        viewModelScope.launch {
            isImportingFlow.value = true
            try {
                val settings = latestSettings.value
                val existingUris = queueFlow.value.mapTo(HashSet()) { it.sourceUri }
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
                    queueFlow.update { current -> current + resolvedJobs }
                    activeTabFlow.value = MediaOptTab.QUEUE
                    val message = buildString {
                        append("Added ${resolvedJobs.size} ")
                        append(if (resolvedJobs.size == 1) "file" else "files")
                        append(" to queue")
                        if (skippedDuplicates > 0) {
                            append(" ($skippedDuplicates duplicate skipped)")
                        }
                    }
                    snackbarFlow.value = message
                } else if (skippedDuplicates > 0) {
                    snackbarFlow.value = "Selected files are already in the queue"
                } else {
                    snackbarFlow.value = "No supported image or video files found"
                }
            } finally {
                isImportingFlow.value = false
            }
        }
    }

    fun startPendingQueue() {
        val pendingJobs = queueFlow.value.filter { it.status is JobStatus.Pending }
        if (pendingJobs.isEmpty()) {
            val retryable = queueFlow.value.filter {
                it.status is JobStatus.Failed || it.status is JobStatus.Cancelled
            }
            if (retryable.isNotEmpty()) {
                enqueueSpecificJobs(retryable)
            }
            return
        }
        enqueueSpecificJobs(pendingJobs)
    }

    fun retryAllFailed() {
        val retryable = queueFlow.value.filter {
            it.status is JobStatus.Failed || it.status is JobStatus.Cancelled
        }
        if (retryable.isEmpty()) return
        enqueueSpecificJobs(retryable)
    }

    fun retryJob(jobId: String) {
        val target = queueFlow.value.firstOrNull { it.id == jobId } ?: return
        if (target.isActive) return
        enqueueSpecificJobs(listOf(target))
    }

    fun cancelJob(jobId: String) {
        compressionEngine.cancelJob(jobId)
        updateJobStatus(jobId, JobStatus.Cancelled)
    }

    fun cancelAll() {
        compressionEngine.cancelAll()
        queueFlow.update { items ->
            items.map { item ->
                if (item.status is JobStatus.Running) {
                    item.copy(status = JobStatus.Cancelled)
                } else {
                    item
                }
            }
        }
        snackbarFlow.value = "Compression cancelled"
    }

    fun removeJob(jobId: String) {
        compressionEngine.cancelJob(jobId)
        queueFlow.update { items -> items.filterNot { it.id == jobId } }
    }

    fun clearCompleted() {
        queueFlow.update { items -> items.filterNot { it.status is JobStatus.Completed } }
    }

    fun clearAllQueue() {
        compressionEngine.cancelAll()
        queueFlow.value = emptyList()
    }

    // --- Settings Mutations ---

    fun selectPreset(preset: CompressionPreset) {
        updateSettings { it.withPreset(preset) }
    }

    fun updateImageQuality(quality: Int) {
        val clamped = quality.coerceIn(40, 98)
        updateSettings {
            it.copy(
                preset = CompressionPreset.CUSTOM,
                imageQuality = clamped
            )
        }
    }

    fun updateImageMaxDimension(maxDimension: Int) {
        updateSettings {
            it.copy(
                preset = CompressionPreset.CUSTOM,
                imageMaxDimension = maxDimension
            )
        }
    }

    fun updateImageFormat(format: ImageOutputFormat) {
        updateSettings { it.copy(imageFormat = format) }
    }

    fun updatePreserveExif(preserve: Boolean) {
        updateSettings {
            it.copy(
                preserveExif = preserve,
                stripGpsMetadata = if (!preserve) false else it.stripGpsMetadata
            )
        }
    }

    fun updateStripGpsMetadata(stripGps: Boolean) {
        updateSettings { it.copy(stripGpsMetadata = stripGps) }
    }

    fun updateVideoMaxHeight(maxHeight: Int) {
        updateSettings {
            it.copy(
                preset = CompressionPreset.CUSTOM,
                videoMaxHeight = maxHeight
            )
        }
    }

    fun updateVideoBitrateKbps(bitrateKbps: Int) {
        val clamped = bitrateKbps.coerceIn(800, 12_000)
        updateSettings {
            it.copy(
                preset = CompressionPreset.CUSTOM,
                videoBitrateKbps = clamped
            )
        }
    }

    fun updateVideoCodec(codec: VideoCodecOption) {
        updateSettings {
            it.copy(
                preset = CompressionPreset.CUSTOM,
                videoCodec = codec
            )
        }
    }

    fun updateRemoveVideoAudio(removeAudio: Boolean) {
        updateSettings { it.copy(removeVideoAudio = removeAudio) }
    }

    fun updateOutputFolderName(folderName: String) {
        val sanitized = folderName.replace(Regex("[^A-Za-z0-9 _-]"), "").take(28)
        updateSettings { it.copy(outputFolderName = sanitized.ifBlank { "MediaOpt" }) }
    }

    fun updateDarkTheme(darkTheme: Boolean) {
        updateSettings { it.copy(darkTheme = darkTheme) }
    }

    fun resetLifetimeStats() {
        viewModelScope.launch {
            settingsRepository.resetLifetimeStats()
            snackbarFlow.value = "Lifetime savings counter reset"
        }
    }

    private fun updateSettings(transform: (CompressionSettings) -> CompressionSettings) {
        val updated = transform(latestSettings.value)
        viewModelScope.launch {
            settingsRepository.saveSettings(updated)
        }
        // Recalculate size estimates for pending/failed/cancelled items immediately.
        queueFlow.update { items ->
            items.map { item ->
                if (item.status is JobStatus.Completed || item.status is JobStatus.Running) {
                    item
                } else {
                    item.copy(
                        estimatedCompressedBytes = SizeFormatter.estimateCompressedBytes(
                            kind = item.kind,
                            originalBytes = item.originalBytes,
                            width = item.width,
                            height = item.height,
                            durationMs = item.durationMs,
                            settings = updated
                        )
                    )
                }
            }
        }
    }

    private fun enqueueSpecificJobs(jobs: List<MediaCompressionJob>) {
        val settingsSnapshot = latestSettings.value
        compressionEngine.enqueueJobs(
            scope = viewModelScope,
            jobs = jobs,
            settings = settingsSnapshot,
            onStatusUpdate = ::updateJobStatus,
            onJobCompletedStats = { original, compressed ->
                settingsRepository.recordOptimization(original, compressed)
            }
        )
    }

    private fun updateJobStatus(jobId: String, status: JobStatus) {
        queueFlow.update { items ->
            items.map { item ->
                if (item.id == jobId) item.copy(status = status) else item
            }
        }
    }

    private fun computeBatchSummary(queue: List<MediaCompressionJob>): BatchSummary {
        if (queue.isEmpty()) return BatchSummary()

        var pending = 0
        var running = 0
        var completed = 0
        var failed = 0
        var cancelled = 0
        var totalOriginal = 0L
        var totalEstimated = 0L
        var completedOriginal = 0L
        var completedCompressed = 0L
        var progressAccumulator = 0f

        for (job in queue) {
            totalOriginal += job.originalBytes
            totalEstimated += job.targetOrActualBytes
            when (val status = job.status) {
                is JobStatus.Pending -> pending++
                is JobStatus.Running -> {
                    running++
                    progressAccumulator += status.progress.coerceIn(0f, 1f)
                }
                is JobStatus.Completed -> {
                    completed++
                    completedOriginal += job.originalBytes
                    completedCompressed += status.compressedBytes
                    progressAccumulator += 1f
                }
                is JobStatus.Failed -> failed++
                is JobStatus.Cancelled -> cancelled++
            }
        }

        val overallProgress = (progressAccumulator / queue.size.toFloat()).coerceIn(0f, 1f)

        return BatchSummary(
            totalCount = queue.size,
            pendingCount = pending,
            runningCount = running,
            completedCount = completed,
            failedCount = failed,
            cancelledCount = cancelled,
            totalOriginalBytes = totalOriginal,
            totalEstimatedBytes = totalEstimated,
            completedOriginalBytes = completedOriginal,
            completedCompressedBytes = completedCompressed,
            overallProgress = overallProgress
        )
    }

    override fun onCleared() {
        compressionEngine.cancelAll()
        super.onCleared()
    }

    class Factory(private val application: Application) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(MediaOptViewModel::class.java)) {
                return MediaOptViewModel(application) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}
