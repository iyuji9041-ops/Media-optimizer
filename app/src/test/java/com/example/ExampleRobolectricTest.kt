package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.zaswix.mediaopt.data.ImageCompressor
import com.zaswix.mediaopt.data.MediaStoreWriter
import com.zaswix.mediaopt.domain.model.CompressionPreset
import com.zaswix.mediaopt.domain.model.CompressionSettings
import com.zaswix.mediaopt.domain.model.JobStatus
import com.zaswix.mediaopt.domain.model.MediaCompressionJob
import com.zaswix.mediaopt.domain.model.MediaKind
import com.zaswix.mediaopt.domain.model.SizeFormatter
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExampleRobolectricTest {

    @Test
    fun `read app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("MediaOpt", appName)
    }

    @Test
    fun `computeInSampleSize bounds high-resolution decode safely`() {
        val sample = ImageCompressor.computeInSampleSize(
            rawWidth = 8000,
            rawHeight = 6000,
            reqWidth = 1920,
            reqHeight = 1440
        )
        assertEquals(4, sample)
    }

    @Test
    fun `computeTargetDimensions preserves aspect ratio without upscaling`() {
        val (downW, downH) = ImageCompressor.computeTargetDimensions(4000, 3000, 1920)
        assertEquals(1920, downW)
        assertEquals(1440, downH)

        val (origW, origH) = ImageCompressor.computeTargetDimensions(1280, 720, 1920)
        assertEquals(1280, origW)
        assertEquals(720, origH)
    }

    @Test
    fun `size estimator yields smaller estimate for compact preset than high quality`() {
        val high = CompressionSettings().withPreset(CompressionPreset.HIGH_QUALITY)
        val compact = CompressionSettings().withPreset(CompressionPreset.COMPACT)

        val estHigh = SizeFormatter.estimateCompressedBytes(
            kind = MediaKind.VIDEO,
            originalBytes = 80_000_000L,
            width = 1920,
            height = 1080,
            durationMs = 30_000L,
            settings = high
        )
        val estCompact = SizeFormatter.estimateCompressedBytes(
            kind = MediaKind.VIDEO,
            originalBytes = 80_000_000L,
            width = 1920,
            height = 1080,
            durationMs = 30_000L,
            settings = compact
        )
        assertTrue(estCompact < estHigh)
    }

    @Test
    fun `effective bitrate caps at 70 percent of source bitrate`() {
        assertEquals(2450, SizeFormatter.computeEffectiveVideoBitrateKbps(2800, 3500))
        assertEquals(2800, SizeFormatter.computeEffectiveVideoBitrateKbps(2800, 5000))
        assertTrue(SizeFormatter.isSourceVideoAlreadyBelowTarget(2800, 2000))
    }

    @Test
    fun `size estimator does not lie when video is already below target bitrate`() {
        val balanced = CompressionSettings().withPreset(CompressionPreset.BALANCED)
        val original = 4_000_000L
        val estimated = SizeFormatter.estimateCompressedBytes(
            kind = MediaKind.VIDEO,
            originalBytes = original,
            width = 1280,
            height = 720,
            durationMs = 20_000L,
            settings = balanced,
            sourceBitrateKbps = 1_500
        )
        assertEquals(original, estimated)
    }

    @Test
    fun `skipped job reports zero savings and unchanged target size`() {
        val job = MediaCompressionJob(
            id = "job-1",
            sourceUri = Uri.parse("content://media/external/video/1"),
            displayName = "clip.mp4",
            kind = MediaKind.VIDEO,
            mimeType = "video/mp4",
            originalBytes = 2_500_000L,
            estimatedCompressedBytes = 1_500_000L,
            width = 1280,
            height = 720,
            durationMs = 10_000L,
            sourceBitrateKbps = 1_800,
            status = JobStatus.Skipped()
        )
        assertEquals(2_500_000L, job.targetOrActualBytes)
        assertEquals(0L, job.actualSavedBytes)
        assertEquals(0, job.reductionPercent)
    }

    @Test
    @Config(sdk = [28])
    fun `view and share intents convert file uri to content uri on api 28`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val picturesDir = context.getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES)!!
        val mediaOptDir = File(picturesDir, "MediaOpt").apply { mkdirs() }
        val sampleFile = File(mediaOptDir, "photo_opt_1.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val fileUri = Uri.fromFile(sampleFile)

        val viewIntent = MediaStoreWriter.createViewIntent(context, fileUri, "image/jpeg")
        assertEquals("content", viewIntent.data?.scheme)

        val chooserIntent = MediaStoreWriter.createShareIntent(context, fileUri, "image/jpeg")
        @Suppress("DEPRECATION")
        val targetIntent = chooserIntent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        @Suppress("DEPRECATION")
        val sharedUri = targetIntent?.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        assertEquals("content", sharedUri?.scheme)
    }
}
