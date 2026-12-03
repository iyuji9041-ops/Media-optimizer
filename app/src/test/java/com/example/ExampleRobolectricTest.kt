package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.zaswix.mediaopt.data.ImageCompressor
import com.zaswix.mediaopt.domain.model.CompressionPreset
import com.zaswix.mediaopt.domain.model.CompressionSettings
import com.zaswix.mediaopt.domain.model.MediaKind
import com.zaswix.mediaopt.domain.model.SizeFormatter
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
}
