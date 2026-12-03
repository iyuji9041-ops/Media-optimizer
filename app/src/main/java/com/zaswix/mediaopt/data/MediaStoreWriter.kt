package com.zaswix.mediaopt.data

import android.content.ClipData
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.zaswix.mediaopt.domain.model.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

data class SavedMediaResult(
    val uri: Uri,
    val displayPath: String,
    val writtenBytes: Long
)

/**
 * Publishes finalized compressed media atomically into a dedicated MediaStore folder
 * (`Pictures/<folder>` or `Movies/<folder>`) on API 29+, and falls back cleanly to
 * app-scoped external media storage on API 26-28 so zero broad storage permissions are required.
 */
class MediaStoreWriter(
    context: Context
) {
    private val appContext = context.applicationContext

    suspend fun publishFile(
        sourceTempFile: File,
        originalDisplayName: String,
        kind: MediaKind,
        mimeType: String,
        extension: String,
        folderName: String
    ): SavedMediaResult = withContext(Dispatchers.IO) {
        if (!sourceTempFile.exists() || sourceTempFile.length() <= 0L) {
            throw IOException("Compressed output file is missing or empty.")
        }

        val safeFolder = sanitizeFolderName(folderName)
        val baseName = sanitizeBaseName(originalDisplayName)
        val finalFileName = "${baseName}_opt_${System.currentTimeMillis() % 100_000}.$extension"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            publishToScopedMediaStore(
                sourceTempFile = sourceTempFile,
                fileName = finalFileName,
                kind = kind,
                mimeType = mimeType,
                folderName = safeFolder
            )
        } else {
            publishToLegacyAppExternalDir(
                sourceTempFile = sourceTempFile,
                fileName = finalFileName,
                kind = kind,
                mimeType = mimeType,
                folderName = safeFolder
            )
        }
    }

    private fun publishToScopedMediaStore(
        sourceTempFile: File,
        fileName: String,
        kind: MediaKind,
        mimeType: String,
        folderName: String
    ): SavedMediaResult {
        val resolver = appContext.contentResolver
        val rootDir = when (kind) {
            MediaKind.IMAGE -> Environment.DIRECTORY_PICTURES
            MediaKind.VIDEO -> Environment.DIRECTORY_MOVIES
        }
        val relativePath = "$rootDir/$folderName"
        val collection = when (kind) {
            MediaKind.IMAGE -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            MediaKind.VIDEO -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }

        // Mark row as IS_PENDING = 1 while copying so Gallery apps never inspect a partial file.
        val insertValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val itemUri = resolver.insert(collection, insertValues)
            ?: throw IOException("Unable to create MediaStore entry in $relativePath.")

        return try {
            val copiedBytes = resolver.openOutputStream(itemUri)?.use { outputStream ->
                sourceTempFile.inputStream().use { inputStream ->
                    inputStream.copyTo(outputStream, bufferSize = 64 * 1024)
                }
            } ?: throw IOException("Unable to open MediaStore output stream.")

            val finalizeValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(itemUri, finalizeValues, null, null)

            SavedMediaResult(
                uri = itemUri,
                displayPath = "$relativePath/$fileName",
                writtenBytes = copiedBytes
            )
        } catch (t: Throwable) {
            // Remove orphaned pending row on any write error or coroutine cancellation.
            runCatching { resolver.delete(itemUri, null, null) }
            throw t
        }
    }

    private fun publishToLegacyAppExternalDir(
        sourceTempFile: File,
        fileName: String,
        kind: MediaKind,
        mimeType: String,
        folderName: String
    ): SavedMediaResult {
        val dirType = when (kind) {
            MediaKind.IMAGE -> Environment.DIRECTORY_PICTURES
            MediaKind.VIDEO -> Environment.DIRECTORY_MOVIES
        }
        val baseDir = appContext.getExternalFilesDir(dirType) ?: appContext.filesDir
        val targetDir = File(baseDir, folderName).apply { mkdirs() }
        val destination = File(targetDir, fileName)

        val copiedBytes = sourceTempFile.inputStream().use { input ->
            destination.outputStream().use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        }

        MediaScannerConnection.scanFile(
            appContext,
            arrayOf(destination.absolutePath),
            arrayOf(mimeType),
            null
        )

        return SavedMediaResult(
            uri = destination.toUri(),
            displayPath = "$dirType/$folderName/$fileName",
            writtenBytes = copiedBytes
        )
    }

    private fun sanitizeFolderName(raw: String): String {
        val cleaned = raw.trim().replace(Regex("[^A-Za-z0-9 _-]"), "")
        return cleaned.ifBlank { "MediaOpt" }.take(32)
    }

    private fun sanitizeBaseName(originalName: String): String {
        val withoutExt = originalName.substringBeforeLast('.')
        val cleaned = withoutExt.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return cleaned.ifBlank { "media" }.take(48)
    }

    companion object {
        private fun resolveShareableUri(context: Context, uri: Uri): Uri {
            // On API 26-28 outputs are stored as file:// URIs; convert to content:// via FileProvider
            // to avoid FileUriExposedException when opening or sharing to external apps.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && uri.scheme == ContentResolver.SCHEME_FILE) {
                val filePath = uri.path
                if (!filePath.isNullOrBlank()) {
                    return FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        File(filePath)
                    )
                }
            }
            return uri
        }

        fun createViewIntent(context: Context, uri: Uri, mimeType: String): Intent {
            val contentUri = resolveShareableUri(context, uri)
            return Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

        fun createShareIntent(context: Context, uri: Uri, mimeType: String): Intent {
            val contentUri = resolveShareableUri(context, uri)
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, contentUri)
                clipData = ClipData.newRawUri("", contentUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            return Intent.createChooser(sendIntent, "Share compressed file").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }
}
