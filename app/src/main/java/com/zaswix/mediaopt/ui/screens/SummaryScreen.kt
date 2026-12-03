package com.zaswix.mediaopt.ui.screens

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.zaswix.mediaopt.domain.model.JobStatus
import com.zaswix.mediaopt.domain.model.MediaCompressionJob
import com.zaswix.mediaopt.domain.model.MediaKind
import com.zaswix.mediaopt.domain.model.SizeFormatter
import com.zaswix.mediaopt.ui.MediaOptUiState
import com.zaswix.mediaopt.ui.components.MetadataTag
import com.zaswix.mediaopt.ui.components.RecessedSlot
import com.zaswix.mediaopt.ui.components.SectionHeaderRow
import com.zaswix.mediaopt.ui.components.TactileSurfaceCard
import com.zaswix.mediaopt.ui.theme.LocalTactileTokens
import com.zaswix.mediaopt.ui.theme.MediaOptMonoStyles

@Composable
fun SummaryScreen(
    uiState: MediaOptUiState,
    onOpenOutput: (Uri, String) -> Unit,
    onShareOutput: (Uri, String) -> Unit,
    onResetLifetimeStats: () -> Unit,
    modifier: Modifier = Modifier
) {
    val completedJobs = uiState.queue.filter { it.status is JobStatus.Completed }
    val summary = uiState.summary
    val stats = uiState.lifetimeStats

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "summary_title") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Compression Telemetry",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Byte-for-byte storage impact across session and lifetime exports.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Lifetime Stats Card
        item(key = "lifetime_card") {
            TactileSurfaceCard(elevated = true, cornerRadius = 22.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionHeaderRow(
                        title = "Lifetime On-Device Savings",
                        trailingTag = "${stats.totalFilesOptimized} FILES",
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatTile(
                        label = "Reclaimed",
                        value = SizeFormatter.formatBytes(stats.totalSavedBytes),
                        accent = true,
                        modifier = Modifier.weight(1f)
                    )
                    StatTile(
                        label = "Avg Ratio",
                        value = if (stats.averageReductionPercent > 0) "-${stats.averageReductionPercent}%" else "0%",
                        accent = false,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (stats.totalOriginalBytes > 0L) {
                    Spacer(modifier = Modifier.height(14.dp))
                    FootprintComparisonBar(
                        originalBytes = stats.totalOriginalBytes,
                        compressedBytes = stats.totalCompressedBytes
                    )
                }

                if (stats.totalFilesOptimized > 0) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = onResetLifetimeStats,
                            modifier = Modifier.testTag("reset_lifetime_stats_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.RestartAlt,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(stringResource(R.string.action_reset_stats))
                        }
                    }
                }
            }
        }

        if (completedJobs.isEmpty()) {
            item(key = "empty_session") {
                TactileSurfaceCard(cornerRadius = 20.dp, contentPadding = PaddingValues(22.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(
                            imageVector = Icons.Outlined.Assessment,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = stringResource(R.string.summary_empty_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.summary_empty_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            item(key = "session_breakdown") {
                val imageCount = completedJobs.count { it.kind == MediaKind.IMAGE }
                val videoCount = completedJobs.count { it.kind == MediaKind.VIDEO }

                TactileSurfaceCard(cornerRadius = 20.dp) {
                    SectionHeaderRow(
                        title = "Current Session Summary",
                        trailingTag = "${imageCount} IMG  |  ${videoCount} VID"
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        StatTile(
                            label = "Original",
                            value = SizeFormatter.formatBytes(summary.completedOriginalBytes),
                            accent = false,
                            modifier = Modifier.weight(1f)
                        )
                        StatTile(
                            label = "Compressed",
                            value = SizeFormatter.formatBytes(summary.completedCompressedBytes),
                            accent = false,
                            modifier = Modifier.weight(1f)
                        )
                        StatTile(
                            label = "Saved",
                            value = "-${summary.actualReductionPercent}%",
                            accent = true,
                            modifier = Modifier.weight(0.9f)
                        )
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    FootprintComparisonBar(
                        originalBytes = summary.completedOriginalBytes,
                        compressedBytes = summary.completedCompressedBytes
                    )
                }
            }

            item(key = "completed_list_header") {
                SectionHeaderRow(
                    title = "Saved Outputs",
                    trailingTag = "${completedJobs.size} READY"
                )
            }

            items(
                items = completedJobs,
                key = { "summary_${it.id}" }
            ) { job ->
                CompletedOutputRow(
                    job = job,
                    onOpen = onOpenOutput,
                    onShare = onShareOutput
                )
            }
        }

        item(key = "summary_bottom_spacer") {
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    accent: Boolean,
    modifier: Modifier = Modifier
) {
    RecessedSlot(
        modifier = modifier,
        cornerRadius = 14.dp,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MediaOptMonoStyles.CardMetric,
                color = if (accent) {
                    MaterialTheme.colorScheme.secondary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Custom Canvas dual-bar storage comparison chart contrasting original vs. compressed size.
 */
@Composable
private fun FootprintComparisonBar(
    originalBytes: Long,
    compressedBytes: Long
) {
    val ratio = if (originalBytes > 0L) {
        (compressedBytes.toFloat() / originalBytes.toFloat()).coerceIn(0.03f, 1f)
    } else {
        0f
    }
    val trackColor = LocalTactileTokens.current.recessedFill
    val originalBarColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.62f)
    val compressedBarColor = MaterialTheme.colorScheme.secondary

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Original: ${SizeFormatter.formatBytes(originalBytes)}",
                style = MediaOptMonoStyles.CompactTelemetry,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Compressed: ${SizeFormatter.formatBytes(compressedBytes)}",
                style = MediaOptMonoStyles.CompactTelemetry,
                color = MaterialTheme.colorScheme.secondary
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
        ) {
            val barH = 9.dp.toPx()
            val gap = 8.dp.toPx()
            val radius = CornerRadius(barH / 2f, barH / 2f)

            // Top bar: Original 100% baseline
            drawRoundRect(
                color = originalBarColor,
                topLeft = Offset.Zero,
                size = Size(size.width, barH),
                cornerRadius = radius
            )

            // Bottom bar: Recessed full track + Compressed proportion
            val secondY = barH + gap
            drawRoundRect(
                color = trackColor,
                topLeft = Offset(0f, secondY),
                size = Size(size.width, barH),
                cornerRadius = radius
            )
            drawRoundRect(
                color = compressedBarColor,
                topLeft = Offset(0f, secondY),
                size = Size(size.width * ratio, barH),
                cornerRadius = radius
            )
        }
    }
}

@Composable
private fun CompletedOutputRow(
    job: MediaCompressionJob,
    onOpen: (Uri, String) -> Unit,
    onShare: (Uri, String) -> Unit
) {
    val completed = job.status as? JobStatus.Completed ?: return

    TactileSurfaceCard(
        cornerRadius = 16.dp,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetadataTag(
                        text = job.kind.shortLabel,
                        containerColor = if (job.kind == MediaKind.VIDEO) {
                            MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                        contentColor = if (job.kind == MediaKind.VIDEO) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        }
                    )
                    Text(
                        text = job.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Text(
                    text = "${SizeFormatter.formatBytes(job.originalBytes)} -> ${SizeFormatter.formatBytes(completed.compressedBytes)}  (-${job.reductionPercent.coerceAtLeast(0)}%)",
                    style = MediaOptMonoStyles.CompactTelemetry,
                    color = MaterialTheme.colorScheme.secondary
                )

                Text(
                    text = completed.outputDisplayPath,
                    style = MediaOptMonoStyles.CompactTelemetry,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row {
                IconButton(
                    onClick = { onOpen(completed.outputUri, job.mimeType) },
                    modifier = Modifier.testTag("summary_open_${job.id}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.OpenInNew,
                        contentDescription = stringResource(R.string.cd_open_file),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(
                    onClick = { onShare(completed.outputUri, job.mimeType) },
                    modifier = Modifier.testTag("summary_share_${job.id}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = stringResource(R.string.cd_share_file),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
