package com.palmclaw.family

import com.palmclaw.family.voice.OnnxVoiceEmbeddingExtractor
import com.palmclaw.family.voice.VoiceClip
import com.palmclaw.family.voice.VoiceModelIntegrity
import com.palmclaw.family.voice.VoiceModelSpec
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceModelIntegrityTest {
    private val spec = VoiceModelSpec(
        modelId = "wespeaker-resnet",
        modelVersion = "v1",
        expectedSha256 = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    )

    @Test fun sha256MatchesKnownVector() {
        assertEquals(spec.expectedSha256, VoiceModelIntegrity.sha256Hex("abc".toByteArray()))
        assertTrue(VoiceModelIntegrity.matchesSha256("abc".toByteArray(), spec.expectedSha256.uppercase()))
        assertFalse(VoiceModelIntegrity.matchesSha256("abd".toByteArray(), spec.expectedSha256))
        assertFalse(VoiceModelIntegrity.matchesSha256("abc".toByteArray(), "short"))
    }

    @Test fun onnxExtractorFailsClosedWithoutModelOrChecksumMatch() = runBlocking {
        val clip = VoiceClip(FloatArray(VoiceClip.SAMPLE_RATE_HZ) { 0.1f })
        assertNull(OnnxVoiceEmbeddingExtractor({ null }, spec).extract(clip))
        assertNull(OnnxVoiceEmbeddingExtractor({ byteArrayOf(1, 2, 3) }, spec).extract(clip))
    }
}