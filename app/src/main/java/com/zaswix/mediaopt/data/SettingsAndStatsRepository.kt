package com.zaswix.mediaopt.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.zaswix.mediaopt.domain.model.CompressionPreset
import com.zaswix.mediaopt.domain.model.CompressionSettings
import com.zaswix.mediaopt.domain.model.ImageOutputFormat
import com.zaswix.mediaopt.domain.model.LifetimeStats
import com.zaswix.mediaopt.domain.model.VideoCodecOption
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.mediaOptDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "mediaopt_offline_preferences"
)

/**
 * Local-only Jetpack DataStore repository for persisting user compression presets
 * and cumulative lifetime byte savings without any network or analytics dependency.
 */
class SettingsAndStatsRepository(
    context: Context
) {
    private val dataStore = context.applicationContext.mediaOptDataStore

    val settingsFlow: Flow<CompressionSettings> = dataStore.data.map { prefs ->
        val preset = prefs[Keys.PRESET]
            ?.let { runCatching { CompressionPreset.valueOf(it) }.getOrNull() }
            ?: CompressionPreset.BALANCED
        val imageFormat = prefs[Keys.IMAGE_FORMAT]
            ?.let { runCatching { ImageOutputFormat.valueOf(it) }.getOrNull() }
            ?: ImageOutputFormat.JPEG
        val videoCodec = prefs[Keys.VIDEO_CODEC]
            ?.let { runCatching { VideoCodecOption.valueOf(it) }.getOrNull() }
            ?: preset.videoCodec

        CompressionSettings(
            preset = preset,
            imageQuality = prefs[Keys.IMAGE_QUALITY] ?: preset.imageQuality,
            imageMaxDimension = prefs[Keys.IMAGE_MAX_DIM] ?: preset.imageMaxDimension,
            imageFormat = imageFormat,
            preserveExif = prefs[Keys.PRESERVE_EXIF] ?: true,
            stripGpsMetadata = prefs[Keys.STRIP_GPS] ?: false,
            videoMaxHeight = prefs[Keys.VIDEO_MAX_HEIGHT] ?: preset.videoMaxHeight,
            videoBitrateKbps = prefs[Keys.VIDEO_BITRATE_KBPS] ?: preset.videoBitrateKbps,
            videoCodec = videoCodec,
            removeVideoAudio = prefs[Keys.REMOVE_VIDEO_AUDIO] ?: false,
            outputFolderName = prefs[Keys.OUTPUT_FOLDER] ?: "MediaOpt",
            darkTheme = prefs[Keys.DARK_THEME] ?: true
        )
    }

    val lifetimeStatsFlow: Flow<LifetimeStats> = dataStore.data.map { prefs ->
        LifetimeStats(
            totalFilesOptimized = prefs[Keys.TOTAL_FILES] ?: 0,
            totalOriginalBytes = prefs[Keys.TOTAL_ORIGINAL_BYTES] ?: 0L,
            totalCompressedBytes = prefs[Keys.TOTAL_COMPRESSED_BYTES] ?: 0L
        )
    }

    suspend fun saveSettings(settings: CompressionSettings) {
        dataStore.edit { prefs ->
            prefs[Keys.PRESET] = settings.preset.name
            prefs[Keys.IMAGE_QUALITY] = settings.imageQuality
            prefs[Keys.IMAGE_MAX_DIM] = settings.imageMaxDimension
            prefs[Keys.IMAGE_FORMAT] = settings.imageFormat.name
            prefs[Keys.PRESERVE_EXIF] = settings.preserveExif
            prefs[Keys.STRIP_GPS] = settings.stripGpsMetadata
            prefs[Keys.VIDEO_MAX_HEIGHT] = settings.videoMaxHeight
            prefs[Keys.VIDEO_BITRATE_KBPS] = settings.videoBitrateKbps
            prefs[Keys.VIDEO_CODEC] = settings.videoCodec.name
            prefs[Keys.REMOVE_VIDEO_AUDIO] = settings.removeVideoAudio
            prefs[Keys.OUTPUT_FOLDER] = settings.outputFolderName.ifBlank { "MediaOpt" }
            prefs[Keys.DARK_THEME] = settings.darkTheme
        }
    }

    suspend fun recordOptimization(originalBytes: Long, compressedBytes: Long) {
        dataStore.edit { prefs ->
            prefs[Keys.TOTAL_FILES] = (prefs[Keys.TOTAL_FILES] ?: 0) + 1
            prefs[Keys.TOTAL_ORIGINAL_BYTES] =
                (prefs[Keys.TOTAL_ORIGINAL_BYTES] ?: 0L) + originalBytes.coerceAtLeast(0L)
            prefs[Keys.TOTAL_COMPRESSED_BYTES] =
                (prefs[Keys.TOTAL_COMPRESSED_BYTES] ?: 0L) + compressedBytes.coerceAtLeast(0L)
        }
    }

    suspend fun resetLifetimeStats() {
        dataStore.edit { prefs ->
            prefs[Keys.TOTAL_FILES] = 0
            prefs[Keys.TOTAL_ORIGINAL_BYTES] = 0L
            prefs[Keys.TOTAL_COMPRESSED_BYTES] = 0L
        }
    }

    private object Keys {
        val PRESET = stringPreferencesKey("preset")
        val IMAGE_QUALITY = intPreferencesKey("image_quality")
        val IMAGE_MAX_DIM = intPreferencesKey("image_max_dim")
        val IMAGE_FORMAT = stringPreferencesKey("image_format")
        val PRESERVE_EXIF = booleanPreferencesKey("preserve_exif")
        val STRIP_GPS = booleanPreferencesKey("strip_gps")
        val VIDEO_MAX_HEIGHT = intPreferencesKey("video_max_height")
        val VIDEO_BITRATE_KBPS = intPreferencesKey("video_bitrate_kbps")
        val VIDEO_CODEC = stringPreferencesKey("video_codec")
        val REMOVE_VIDEO_AUDIO = booleanPreferencesKey("remove_video_audio")
        val OUTPUT_FOLDER = stringPreferencesKey("output_folder")
        val DARK_THEME = booleanPreferencesKey("dark_theme")

        val TOTAL_FILES = intPreferencesKey("total_files")
        val TOTAL_ORIGINAL_BYTES = longPreferencesKey("total_original_bytes")
        val TOTAL_COMPRESSED_BYTES = longPreferencesKey("total_compressed_bytes")
    }
}
