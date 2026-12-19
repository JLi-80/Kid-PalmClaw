package com.palmclaw.family

import com.palmclaw.family.voice.RawWaveformFeatureExtractor
import com.palmclaw.family.voice.VoiceClip
import com.palmclaw.family.voice.VoiceFbankExtractor
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceFeatureExtractorTest {
    private val fbank = VoiceFbankExtractor()

    @Test fun fbankProducesFrameByMelMatrixForOneSecond() {
        val rate = VoiceClip.SAMPLE_RATE_HZ
        val samples = FloatArray(rate) { i -> (0.3 * sin(2.0 * PI * 440.0 * i / rate)).toFloat() }
        val matrix = fbank.extract(samples)
        assertEquals(1 + (rate - 400) / 160, matrix.frames)
        assertEquals(80, matrix.features)
        assertEquals(matrix.frames * matrix.features, matrix.values.size)
        assertTrue(matrix.values.all { it.isFinite() })
    }

    @Test fun silenceAndShortInputAreDeterministic() {
        val silence = fbank.extract(FloatArray(VoiceClip.SAMPLE_RATE_HZ))
        assertTrue(silence.frames > 0)
        assertTrue(silence.values.all { it < -20f })
        val short = fbank.extract(FloatArray(100))
        assertEquals(0, short.frames)
        assertEquals(0, short.values.size)
    }

    @Test fun rawFeatureContractKeepsSamplesInOneFrame() {
        val samples = floatArrayOf(0.1f, -0.2f)
        val matrix = RawWaveformFeatureExtractor.extract(samples)
        assertEquals(1, matrix.frames)
        assertEquals(2, matrix.features)
        assertEquals(samples.toList(), matrix.values.toList())
    }
}