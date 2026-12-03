package com.zaswix.mediaopt.ui.screens

import android.content.Context
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import com.example.R
import com.zaswix.mediaopt.domain.model.JobStatus
import com.zaswix.mediaopt.domain.model.MediaCompressionJob
import com.zaswix.mediaopt.domain.model.MediaKind
import com.zaswix.mediaopt.domain.model.SizeFormatter
import com.zaswix.mediaopt.ui.MediaOptUiState
import com.zaswix.mediaopt.ui.components.MetadataTag
import com.zaswix.mediaopt.ui.components.RecessedSlot
import com.zaswix.mediaopt.ui.components.SavingsGaugeRing
import com.zaswix.mediaopt.ui.components.SectionHeaderRow
import com.zaswix.mediaopt.ui.components.TactileProgressTrack
import com.zaswix.mediaopt.ui.components.TactileSurfaceCard
import com.zaswix.mediaopt.ui.theme.LocalTactileTokens
import com.zaswix.mediaopt.ui.theme.MediaOptMonoStyles

@Composable
fun DashboardQueueScreen(
    uiState: MediaOptUiState,
    onPickPhotos: () -> Unit,
    onPickVideos: () -> Unit,
    onPickFiles: () -> Unit,
    onOpenPresets: () -> Unit,
    onStartCompression: () -> Unit,
    onCancelAll: () -> Unit,
    onRetryFailed: () -> Unit,
    onClearCompleted: () -> Unit,
    onClearAll: () -> Unit,
    onCancelJob: (String) -> Unit,
    onRetryJob: (String) -> Unit,
    onRemoveJob: (String) -> Unit,
    onOpenOutput: (Uri, String) -> Unit,
    onShareOutput: (Uri, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val mediaImageLoader = remember(context) { createOfflineThumbnailLoader(context) }

    Column(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "studio_header") {
                StudioHeroTelemetryCard(
                    uiState = uiState,
                    onOpenPresets = onOpenPresets
                )
            }

            item(key = "picker_bar") {
                MediaSourceActionRow(
                    isImporting = uiState.isImporting,
                    onPickPhotos = onPickPhotos,
                    onPickVideos = onPickVideos,
                    onPickFiles = onPickFiles
                )
            }

            if (uiState.queue.isEmpty()) {
                item(key = "empty_queue") {
                    QueueEmptyStateCard()
                }
            } else {
                item(key = "queue_header") {
                    QueueHeaderBar(
                        uiState = uiState,
                        onClearCompleted = onClearCompleted,
                        onClearAll = onClearAll
                    )
                }

                items(
                    items = uiState.queue,
                    key = { it.id }
                ) { job ->
                    MediaJobCard(
                        job = job,
                        imageLoader = mediaImageLoader,
                        onCancel = { onCancelJob(job.id) },
                        onRetry = { onRetryJob(job.id) },
                        onRemove = { onRemoveJob(job.id) },
                        onOpen = { uri, mime -> onOpenOutput(uri, mime) },
                        onShare = { uri, mime -> onShareOutput(uri, mime) }
                    )
                }

                item(key = "bottom_spacer") {
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }
        }

        AnimatedVisibility(
            visible = uiState.queue.isNotEmpty(),
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            QueueActionDock(
                uiState = uiState,
                onStartCompression = onStartCompression,
                onCancelAll = onCancelAll,
                onRetryFailed = onRetryFailed
            )
        }
    }
}

@Composable
private fun StudioHeroTelemetryCard(
    uiState: MediaOptUiState,
    onOpenPresets: () -> Unit
) {
    val summary = uiState.summary
    val stats = uiState.lifetimeStats
    val settings = uiState.settings

    val displayPercent = when {
        summary.completedCount > 0 -> summary.actualReductionPercent
        summary.totalCount > 0 && summary.totalOriginalBytes > 0L -> {
            ((summary.estimatedSavedBytes.toDouble() / summary.totalOriginalBytes.toDouble()) * 100.0)
                .toInt()
                .coerceIn(0, 99)
        }
        else -> stats.averageReductionPercent
    }

    val primarySavedBytes = when {
        summary.completedCount > 0 -> summary.actualSavedBytes
        summary.totalCount > 0 -> summary.estimatedSavedBytes
        else -> stats.totalSavedBytes
    }

    val primarySavedLabel = when {
        summary.completedCount > 0 -> "Reclaimed This Session"
        summary.totalCount > 0 -> "Estimated Batch Savings"
        else -> "Lifetime Storage Reclaimed"
    }

    TactileSurfaceCard(
        elevated = true,
        cornerRadius = 24.dp,
        contentPadding = PaddingValues(18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = stringResource(R.string.cd_offline_shield),
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = stringResource(R.string.offline_badge_label),
                                style = MediaOptMonoStyles.CompactTelemetry
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = primarySavedLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = SizeFormatter.formatBytes(primarySavedBytes),
                    style = MediaOptMonoStyles.HeroMetric,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Spacer(modifier = Modifier.width(12.dp))
            SavingsGaugeRing(reductionPercent = displayPercent)
        }

        Spacer(modifier = Modifier.height(14.dp))

        RecessedSlot(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("active_preset_bar")
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onOpenPresets),
            cornerRadius = 14.dp,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(17.dp)
                    )
                    Column {
                        Text(
                            text = "Profile: ${settings.preset.label}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val dimLabel = if (settings.imageMaxDimension == 0) "Orig" else "${settings.imageMaxDimension}px"
                        val vidLabel = if (settings.videoMaxHeight == 0) "Orig" else "${settings.videoMaxHeight}p"
                        Text(
                            text = "${settings.imageFormat.label} Q${settings.imageQuality} ($dimLabel)  |  ${settings.videoCodec.shortLabel} $vidLabel ${SizeFormatter.formatBitrateKbps(settings.videoBitrateKbps)}",
                            style = MediaOptMonoStyles.CompactTelemetry,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Rounded.ArrowForward,
                    contentDescription = "Open presets",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun MediaSourceActionRow(
    isImporting: Boolean,
    onPickPhotos: () -> Unit,
    onPickVideos: () -> Unit,
    onPickFiles: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PickerActionTile(
                title = stringResource(R.string.action_add_photos),
                subtitle = "Batch Photo Picker",
                icon = Icons.Outlined.AddPhotoAlternate,
                accentColor = MaterialTheme.colorScheme.primary,
                onClick = onPickPhotos,
                testTag = "add_photos_button",
                modifier = Modifier.weight(1f)
            )
            PickerActionTile(
                title = stringResource(R.string.action_add_videos),
                subtitle = "Media3 Transformer",
                icon = Icons.Outlined.VideoLibrary,
                accentColor = MaterialTheme.colorScheme.tertiary,
                onClick = onPickVideos,
                testTag = "add_videos_button",
                modifier = Modifier.weight(1f)
            )
        }

        OutlinedButton(
            onClick = onPickFiles,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .testTag("browse_files_button"),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = MaterialTheme.colorScheme.onSurface
            )
        ) {
            if (isImporting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Inspecting Media Metadata...")
            } else {
                Icon(
                    imageVector = Icons.Outlined.FolderOpen,
                    contentDescription = stringResource(R.string.cd_browse_files),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.action_add_files))
            }
        }
    }
}

@Composable
private fun PickerActionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val tokens = LocalTactileTokens.current
    val shape = RoundedCornerShape(18.dp)

    Box(
        modifier = modifier
            .testTag(testTag)
            .minimumInteractiveComponentSize()
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                        MaterialTheme.colorScheme.surfaceContainer
                    )
                )
            )
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        tokens.bevelHighlight,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    )
                ),
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accentColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accentColor,
                    modifier = Modifier.size(21.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun QueueEmptyStateCard() {
    TactileSurfaceCard(
        cornerRadius = 22.dp,
        contentPadding = PaddingValues(22.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Compress,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(26.dp)
                )
            }

            Text(
                text = stringResource(R.string.queue_empty_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )

            Text(
                text = stringResource(R.string.queue_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetadataTag(
                    text = "BOUNDED RAM",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
                MetadataTag(
                    text = "EXIF SAFE",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
                MetadataTag(
                    text = "MEDIA3",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun QueueHeaderBar(
    uiState: MediaOptUiState,
    onClearCompleted: () -> Unit,
    onClearAll: () -> Unit
) {
    val summary = uiState.summary
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        SectionHeaderRow(
            title = "Active Queue",
            trailingTag = "${summary.completedCount}/${summary.totalCount} DONE",
            modifier = Modifier.weight(1f)
        )

        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (summary.completedCount > 0 || summary.skippedCount > 0) {
                TextButton(
                    onClick = onClearCompleted,
                    modifier = Modifier.testTag("clear_completed_button")
                ) {
                    Text(stringResource(R.string.action_clear_done))
                }
            }
            if (!summary.isProcessing) {
                TextButton(
                    onClick = onClearAll,
                    modifier = Modifier.testTag("clear_all_button")
                ) {
                    Text(
                        text = stringResource(R.string.action_clear_all),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun MediaJobCard(
    job: MediaCompressionJob,
    imageLoader: ImageLoader,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
    onOpen: (Uri, String) -> Unit,
    onShare: (Uri, String) -> Unit
) {
    val context = LocalContext.current
    val status = job.status

    val kindBg = if (job.kind == MediaKind.VIDEO) {
        MaterialTheme.colorScheme.tertiaryContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val kindFg = if (job.kind == MediaKind.VIDEO) {
        MaterialTheme.colorScheme.onTertiaryContainer
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }

    TactileSurfaceCard(
        cornerRadius = 18.dp,
        highlightedBorder = status is JobStatus.Running,
        contentPadding = PaddingValues(14.dp),
        modifier = Modifier.testTag("job_card_${job.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Bounded-size async thumbnail (160x160 decode target to keep UI memory minimal)
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(LocalTactileTokens.current.recessedFill)
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(job.sourceUri)
                        .size(160, 160)
                        .crossfade(true)
                        .build(),
                    imageLoader = imageLoader,
                    contentDescription = stringResource(R.string.cd_media_thumbnail),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(kindBg.copy(alpha = 0.92f))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = job.kind.shortLabel,
                        style = MediaOptMonoStyles.CompactTelemetry,
                        color = kindFg
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = job.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    if (status is JobStatus.Running) {
                        IconButton(
                            onClick = onCancel,
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("cancel_job_${job.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = stringResource(R.string.cd_cancel_job),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else {
                        IconButton(
                            onClick = onRemove,
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("remove_job_${job.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = stringResource(R.string.cd_remove_job),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // Technical metadata line
                val metaParts = buildList {
                    if (job.width > 0 && job.height > 0) {
                        val completedDim = (status as? JobStatus.Completed)?.let {
                            if (it.outputWidth > 0 && it.outputHeight > 0) "${it.outputWidth}x${it.outputHeight}" else null
                        }
                        add(completedDim ?: "${job.width}x${job.height}")
                    }
                    if (job.kind == MediaKind.VIDEO && job.durationMs > 0L) {
                        add(SizeFormatter.formatDuration(job.durationMs))
                    }
                    if (status is JobStatus.Completed && status.exifPreserved) {
                        add("EXIF Kept")
                    }
                }
                if (metaParts.isNotEmpty()) {
                    Text(
                        text = metaParts.joinToString("  |  "),
                        style = MediaOptMonoStyles.CompactTelemetry,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Before -> Estimated/Actual Size Telemetry Row
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    Text(
                        text = SizeFormatter.formatBytes(job.originalBytes),
                        style = MediaOptMonoStyles.CardMetric,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "->",
                        style = MediaOptMonoStyles.CompactTelemetry,
                        color = MaterialTheme.colorScheme.outline
                    )
                    val targetPrefix = if (status is JobStatus.Completed || status is JobStatus.Skipped) "" else "~"
                    Text(
                        text = "$targetPrefix${SizeFormatter.formatBytes(job.targetOrActualBytes)}",
                        style = MediaOptMonoStyles.CardMetric,
                        color = when (status) {
                            is JobStatus.Completed -> MaterialTheme.colorScheme.secondary
                            is JobStatus.Skipped -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                    )

                    val reduction = job.reductionPercent
                    if (reduction > 0) {
                        MetadataTag(
                            text = "-$reduction%",
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }
        }

        // Status / Progress Footer
        when (status) {
            is JobStatus.Pending -> Unit

            is JobStatus.Running -> {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = status.stageLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "${(status.progress * 100).toInt().coerceIn(0, 100)}%",
                        style = MediaOptMonoStyles.CompactTelemetry,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                TactileProgressTrack(
                    progress = status.progress,
                    barColor = if (job.kind == MediaKind.VIDEO) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                )
            }

            is JobStatus.Completed -> {
                Spacer(modifier = Modifier.height(10.dp))
                RecessedSlot(
                    cornerRadius = 12.dp,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = status.outputDisplayPath,
                                style = MediaOptMonoStyles.CompactTelemetry,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            IconButton(
                                onClick = { onOpen(status.outputUri, job.mimeType) },
                                modifier = Modifier
                                    .size(36.dp)
                                    .testTag("open_job_${job.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.OpenInNew,
                                    contentDescription = stringResource(R.string.cd_open_file),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                            IconButton(
                                onClick = { onShare(status.outputUri, job.mimeType) },
                                modifier = Modifier
                                    .size(36.dp)
                                    .testTag("share_job_${job.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Share,
                                    contentDescription = stringResource(R.string.cd_share_file),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }
                }
            }

            is JobStatus.Failed -> {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = status.reason,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    FilledTonalButton(
                        onClick = onRetry,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("retry_job_${job.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.cd_retry_job),
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.action_retry_item))
                    }
                }
            }

            is JobStatus.Skipped -> {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Start,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MetadataTag(
                        text = stringResource(R.string.status_skipped),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("skipped_chip_${job.id}")
                    )
                }
            }

            is JobStatus.Cancelled -> {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.status_cancelled),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FilledTonalButton(
                        onClick = onRetry,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("retry_cancelled_job_${job.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.cd_retry_job),
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.action_retry_item))
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueActionDock(
    uiState: MediaOptUiState,
    onStartCompression: () -> Unit,
    onCancelAll: () -> Unit,
    onRetryFailed: () -> Unit
) {
    val summary = uiState.summary
    val tokens = LocalTactileTokens.current

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 4.dp,
        border = BorderStroke(1.dp, tokens.bevelHighlight.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (summary.isProcessing) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Optimizing ${summary.runningCount} active  (${summary.completedCount}/${summary.totalCount})",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${(summary.overallProgress * 100).toInt()}%",
                        style = MediaOptMonoStyles.CompactTelemetry,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                TactileProgressTrack(progress = summary.overallProgress)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (summary.isProcessing) {
                    OutlinedButton(
                        onClick = onCancelAll,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("cancel_all_button"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.StopCircle,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.action_cancel_all))
                    }
                } else {
                    val actionableCount = summary.pendingCount
                    if (actionableCount > 0) {
                        Button(
                            onClick = onStartCompression,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 50.dp)
                                .testTag("start_compression_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Compress,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (actionableCount == 1) {
                                    stringResource(R.string.action_compress_single)
                                } else {
                                    stringResource(R.string.action_compress_items, actionableCount)
                                }
                            )
                        }
                    }

                    if (summary.hasRetryableItems) {
                        FilledTonalButton(
                            onClick = onRetryFailed,
                            modifier = Modifier
                                .weight(if (actionableCount > 0) 0.55f else 1f)
                                .defaultMinSize(minHeight = 50.dp)
                                .testTag("retry_failed_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.action_retry_failed))
                        }
                    }
                }
            }
        }
    }
}

private fun createOfflineThumbnailLoader(context: Context): ImageLoader {
    return ImageLoader.Builder(context.applicationContext)
        .components {
            add(VideoFrameDecoder.Factory())
        }
        .respectCacheHeaders(false)
        .build()
}
