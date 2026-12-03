package com.zaswix.mediaopt.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.zaswix.mediaopt.domain.model.CompressionPreset
import com.zaswix.mediaopt.domain.model.CompressionSettings
import com.zaswix.mediaopt.domain.model.ImageOutputFormat
import com.zaswix.mediaopt.domain.model.SizeFormatter
import com.zaswix.mediaopt.domain.model.VideoCodecOption
import com.zaswix.mediaopt.ui.components.MetadataTag
import com.zaswix.mediaopt.ui.components.RecessedSlot
import com.zaswix.mediaopt.ui.components.SectionHeaderRow
import com.zaswix.mediaopt.ui.components.TactileChoiceChip
import com.zaswix.mediaopt.ui.components.TactileSurfaceCard
import com.zaswix.mediaopt.ui.theme.LocalTactileTokens
import com.zaswix.mediaopt.ui.theme.MediaOptMonoStyles
import kotlin.math.roundToInt

private val IMAGE_DIMENSION_OPTIONS = listOf(
    0 to "Original",
    3840 to "3840px",
    2560 to "2560px",
    1920 to "1920px",
    1280 to "1280px",
    720 to "720px"
)

private val VIDEO_HEIGHT_OPTIONS = listOf(
    0 to "Original",
    1080 to "1080p",
    720 to "720p",
    480 to "480p"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsPresetsScreen(
    settings: CompressionSettings,
    onSelectPreset: (CompressionPreset) -> Unit,
    onImageQualityChange: (Int) -> Unit,
    onImageMaxDimChange: (Int) -> Unit,
    onImageFormatChange: (ImageOutputFormat) -> Unit,
    onPreserveExifChange: (Boolean) -> Unit,
    onStripGpsChange: (Boolean) -> Unit,
    onVideoMaxHeightChange: (Int) -> Unit,
    onVideoBitrateChange: (Int) -> Unit,
    onVideoCodecChange: (VideoCodecOption) -> Unit,
    onRemoveVideoAudioChange: (Boolean) -> Unit,
    onOutputFolderChange: (String) -> Unit,
    onDarkThemeChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "presets_header") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.section_presets),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Adjusting individual controls automatically switches to Custom.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item(key = "preset_cards") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CompressionPreset.entries.forEach { preset ->
                    PresetOptionCard(
                        preset = preset,
                        selected = settings.preset == preset,
                        onClick = { onSelectPreset(preset) }
                    )
                }
            }
        }

        // Image Pipeline Card
        item(key = "image_pipeline_card") {
            TactileSurfaceCard(cornerRadius = 20.dp) {
                SectionHeaderRow(
                    title = stringResource(R.string.section_image_engine),
                    trailingTag = "IMAGEDECODER + EXIF"
                )
                Spacer(modifier = Modifier.height(14.dp))

                // Quality Slider
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Compression Quality",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    MetadataTag(
                        text = "${settings.imageQuality}%",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                Slider(
                    value = settings.imageQuality.toFloat(),
                    onValueChange = { onImageQualityChange(it.roundToInt()) },
                    valueRange = 40f..98f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("image_quality_slider")
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Max Edge Resolution
                Text(
                    text = "Maximum Edge Resolution",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IMAGE_DIMENSION_OPTIONS.forEach { (dimValue, label) ->
                        TactileChoiceChip(
                            label = label,
                            selected = settings.imageMaxDimension == dimValue,
                            onClick = { onImageMaxDimChange(dimValue) },
                            testTag = "img_dim_$dimValue"
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Output Format
                Text(
                    text = "Output Format",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ImageOutputFormat.entries.forEach { fmt ->
                        TactileChoiceChip(
                            label = fmt.label,
                            selected = settings.imageFormat == fmt,
                            onClick = { onImageFormatChange(fmt) },
                            testTag = "img_format_${fmt.name.lowercase()}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(modifier = Modifier.height(10.dp))

                SettingToggleRow(
                    title = "Preserve EXIF Metadata",
                    subtitle = "Retains camera model, capture timestamp, and exposure tags while normalizing orientation",
                    checked = settings.preserveExif,
                    onCheckedChange = onPreserveExifChange,
                    testTag = "toggle_preserve_exif"
                )

                if (settings.preserveExif) {
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingToggleRow(
                        title = "Strip GPS Coordinates",
                        subtitle = "Removes latitude, longitude, and altitude tags while keeping camera EXIF",
                        checked = settings.stripGpsMetadata,
                        onCheckedChange = onStripGpsChange,
                        testTag = "toggle_strip_gps"
                    )
                }
            }
        }

        // Video Transformer Card
        item(key = "video_pipeline_card") {
            TactileSurfaceCard(cornerRadius = 20.dp) {
                SectionHeaderRow(
                    title = stringResource(R.string.section_video_engine),
                    trailingTag = "MEDIA3 TRANSFORMER"
                )
                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Maximum Resolution Height",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VIDEO_HEIGHT_OPTIONS.forEach { (heightVal, label) ->
                        TactileChoiceChip(
                            label = label,
                            selected = settings.videoMaxHeight == heightVal,
                            onClick = { onVideoMaxHeightChange(heightVal) },
                            testTag = "vid_height_$heightVal"
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Target Video Bitrate",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    MetadataTag(
                        text = SizeFormatter.formatBitrateKbps(settings.videoBitrateKbps),
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
                Slider(
                    value = settings.videoBitrateKbps.toFloat(),
                    onValueChange = { onVideoBitrateChange((it / 200f).roundToInt() * 200) },
                    valueRange = 800f..12000f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("video_bitrate_slider")
                )

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Hardware Video Codec",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VideoCodecOption.entries.forEach { codec ->
                        TactileChoiceChip(
                            label = codec.label,
                            selected = settings.videoCodec == codec,
                            onClick = { onVideoCodecChange(codec) },
                            testTag = "vid_codec_${codec.name.lowercase()}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(modifier = Modifier.height(10.dp))

                SettingToggleRow(
                    title = "Remove Audio Track",
                    subtitle = "Strips audio stream during Media3 export for silent clips",
                    checked = settings.removeVideoAudio,
                    onCheckedChange = onRemoveVideoAudioChange,
                    testTag = "toggle_remove_audio"
                )
            }
        }

        // Output & Appearance Card
        item(key = "output_storage_card") {
            TactileSurfaceCard(cornerRadius = 20.dp) {
                SectionHeaderRow(
                    title = stringResource(R.string.section_output_storage),
                    trailingTag = "MEDIASTORE"
                )
                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = settings.outputFolderName,
                    onValueChange = onOutputFolderChange,
                    label = { Text("Dedicated Output Subfolder") },
                    supportingText = {
                        Text(
                            text = "Saves to Pictures/${settings.outputFolderName} and Movies/${settings.outputFolderName}",
                            style = MediaOptMonoStyles.CompactTelemetry
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("output_folder_input")
                )

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(modifier = Modifier.height(10.dp))

                SettingToggleRow(
                    title = "Dark Studio Theme",
                    subtitle = "Matte obsidian default interface designed for long media batches",
                    checked = settings.darkTheme,
                    onCheckedChange = onDarkThemeChange,
                    testTag = "toggle_dark_theme"
                )

                Spacer(modifier = Modifier.height(12.dp))

                RecessedSlot(cornerRadius = 14.dp) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Strict Offline Guarantee: No network permission, zero telemetry SDKs, and zero background cloud uploads.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item(key = "presets_bottom_spacer") {
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun PresetOptionCard(
    preset: CompressionPreset,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val tokens = LocalTactileTokens.current
    val shape = RoundedCornerShape(18.dp)

    val bgColor = if (selected) {
        colorScheme.primaryContainer.copy(alpha = 0.45f)
    } else {
        colorScheme.surfaceContainerHigh
    }

    val borderStroke = if (selected) {
        BorderStroke(1.25.dp, colorScheme.primary.copy(alpha = 0.7f))
    } else {
        BorderStroke(1.dp, tokens.bevelHighlight.copy(alpha = 0.6f))
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("preset_${preset.name.lowercase()}")
            .clip(shape)
            .background(bgColor)
            .border(borderStroke, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = if (selected) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (selected) colorScheme.primary else colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = preset.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = colorScheme.onSurface
                )
                Text(
                    text = preset.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant
                )
                if (preset != CompressionPreset.CUSTOM) {
                    Text(
                        text = "IMG Q${preset.imageQuality} / ${preset.imageMaxDimension}px  |  VID ${preset.videoMaxHeight}p @ ${SizeFormatter.formatBitrateKbps(preset.videoBitrateKbps)} (${preset.videoCodec.shortLabel})",
                        style = MediaOptMonoStyles.CompactTelemetry,
                        color = colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
