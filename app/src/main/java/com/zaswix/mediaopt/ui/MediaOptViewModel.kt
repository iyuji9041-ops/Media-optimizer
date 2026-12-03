package com.zaswix.mediaopt.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.zaswix.mediaopt.data.CompressionQueueManager
import com.zaswix.mediaopt.domain.model.BatchSummary
import com.zaswix.mediaopt.domain.model.CompressionPreset
import com.zaswix.mediaopt.domain.model.CompressionSettings
import com.zaswix.mediaopt.domain.model.ImageOutputFormat
import com.zaswix.mediaopt.domain.model.JobStatus
import com.zaswix.mediaopt.domain.model.LifetimeStats
import com.zaswix.mediaopt.domain.model.MediaCompressionJob
import com.zaswix.mediaopt.domain.model.MediaKind
import com.zaswix.mediaopt.domain.model.VideoCodecOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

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
 * Thin UI-state adapter backed by [CompressionQueueManager]. Because the queue and active
 * coroutines live in the singleton manager while the foreground service runs, configuration
 * changes or ViewModel recreation never interrupt ongoing compression batches.
 */
class MediaOptViewModel(
    application: Application
) : AndroidViewModel(application) {

    init {
        CompressionQueueManager.init(application)
    }

    private val queueFlow = CompressionQueueManager.queueFlow
    private val activeTabFlow = MutableStateFlow(MediaOptTab.QUEUE)
    private val isImportingFlow = CompressionQueueManager.isImportingFlow
    private val snackbarFlow = CompressionQueueManager.snackbarFlow

    private val latestSettings = CompressionQueueManager.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = CompressionSettings()
    )

    private val latestLifetimeStats = CompressionQueueManager.lifetimeStatsFlow.stateIn(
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
        CompressionQueueManager.consumeSnackbar()
    }

    fun onMediaPicked(uris: List<Uri>, forcedKind: MediaKind? = null) {
        CompressionQueueManager.onMediaPicked(
            uris = uris,
            settings = latestSettings.value,
            forcedKind = forcedKind,
            onItemsAdded = { activeTabFlow.value = MediaOptTab.QUEUE }
        )
    }

    fun startPendingQueue() {
        CompressionQueueManager.startPendingQueue(latestSettings.value)
    }

    fun retryAllFailed() {
        CompressionQueueManager.retryAllFailed(latestSettings.value)
    }

    fun retryJob(jobId: String) {
        CompressionQueueManager.retryJob(jobId, latestSettings.value)
    }

    fun cancelJob(jobId: String) {
        CompressionQueueManager.cancelJob(jobId)
    }

    fun cancelAll() {
        CompressionQueueManager.cancelAll()
    }

    fun removeJob(jobId: String) {
        CompressionQueueManager.removeJob(jobId)
    }

    fun clearCompleted() {
        CompressionQueueManager.clearCompleted()
    }

    fun clearAllQueue() {
        CompressionQueueManager.clearAllQueue()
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
        CompressionQueueManager.resetLifetimeStats()
    }

    private fun updateSettings(transform: (CompressionSettings) -> CompressionSettings) {
        val updated = transform(latestSettings.value)
        CompressionQueueManager.saveAndRecalculateSettings(updated)
    }

    private fun computeBatchSummary(queue: List<MediaCompressionJob>): BatchSummary {
        if (queue.isEmpty()) return BatchSummary()

        var pending = 0
        var running = 0
        var completed = 0
        var skipped = 0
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
                is JobStatus.Skipped -> {
                    // Do not include skipped files in completed savings totals.
                    skipped++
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
            skippedCount = skipped,
            failedCount = failed,
            cancelledCount = cancelled,
            totalOriginalBytes = totalOriginal,
            totalEstimatedBytes = totalEstimated,
            completedOriginalBytes = completedOriginal,
            completedCompressedBytes = completedCompressed,
            overallProgress = overallProgress
        )
    }

    // Do not cancel active compression jobs in onCleared(); the foreground service and
    // CompressionQueueManager keep batches running across ViewModel recreation.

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
