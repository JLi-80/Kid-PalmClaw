package com.palmclaw.family

import com.palmclaw.family.voice.OpenAiCompatibleSpeechTranscriber
import com.palmclaw.family.voice.VoiceClip
import com.palmclaw.family.voice.VoicePcmCodec
import com.palmclaw.family.voice.VoiceSilenceTrimmer
import com.palmclaw.family.voice.VoiceTranscriptionConfig
import com.palmclaw.family.voice.VoiceTranscriptionHttpResponse
import com.palmclaw.family.voice.VoiceTranscriptionHttpTransport
import com.palmclaw.family.voice.VoiceWavEncoder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCaptureAudioTest {
    private class FakeTransport(private val response: VoiceTranscriptionHttpResponse) : VoiceTranscriptionHttpTransport {
        data class Call(val url: String, val headers: Map<String, String>, val body: ByteArray, val contentType: String)
        val calls = mutableListOf<Call>()
        override suspend fun post(
            url: String,
            headers: Map<String, String>,
            body: ByteArray,
            contentType: String
        ): VoiceTranscriptionHttpResponse {
            calls += Call(url, headers, body, contentType)
            return response
        }
    }

    private fun clip(level: Float = 0.2f, ms: Int = 1_000) =
        VoiceClip(FloatArray(VoiceClip.SAMPLE_RATE_HZ * ms / 1_000) { level })

    @Test fun pcm16RoundTripKeepsSampleScale() {
        val samples = floatArrayOf(0f, 0.5f, -0.5f, 1f, -1f)
        val roundTrip = VoicePcmCodec.pcm16ToFloat(VoicePcmCodec.floatToPcm16(samples))
        assertEquals(samples.size, roundTrip.size)
        for (i in samples.indices) assertEquals(samples[i], roundTrip[i], 1e-3f)
    }

    @Test fun silenceTrimmerKeepsSpeechAndPadsEdges() {
        val rate = VoiceClip.SAMPLE_RATE_HZ
        val silence = FloatArray(rate) { 0f }
        val speech = FloatArray(rate / 2) { 0.2f }
        val trimmed = VoiceSilenceTrimmer.trim(silence + speech + silence)
        assertTrue(trimmed.isNotEmpty())
        assertTrue(trimmed.size >= speech.size)
        assertTrue(trimmed.size < silence.size + speech.size + silence.size)
        assertTrue(trimmed.maxOf { kotlin.math.abs(it) } > 0.1f)
        assertTrue(VoiceSilenceTrimmer.trim(silence).isEmpty())
    }

    @Test fun wavEncoderWritesRiffHeaderAndPcmData() {
        val c = clip(ms = 100)
        val wav = VoiceWavEncoder.encode(c)
        assertEquals(44 + c.samples.size * 2, wav.size)
        assertArrayEquals("RIFF".toByteArray(), wav.copyOfRange(0, 4))
        assertArrayEquals("WAVE".toByteArray(), wav.copyOfRange(8, 12))
        assertArrayEquals("data".toByteArray(), wav.copyOfRange(36, 40))
    }

    @Test fun openAiTranscriberPostsMultipartAndParsesText() = runBlocking {
        val transport = FakeTransport(VoiceTranscriptionHttpResponse(200, "{\"text\":\" 你好 \"}"))
        val transcriber = OpenAiCompatibleSpeechTranscriber(
            configProvider = { VoiceTranscriptionConfig("https://example.test/v1", "secret-key", "whisper-1") },
            transport = transport
        )
        val text = transcriber.transcribe(clip(ms = 100))
        assertEquals("你好", text)
        val call = transport.calls.single()
        assertEquals("https://example.test/v1/audio/transcriptions", call.url)
        assertEquals("Bearer secret-key", call.headers["Authorization"])
        assertTrue(call.contentType.startsWith("multipart/form-data; boundary="))
        val bodyText = String(call.body, Charsets.UTF_8)
        assertTrue(bodyText.contains("name=\"model\""))
        assertTrue(bodyText.contains("whisper-1"))
        assertTrue(bodyText.contains("name=\"file\""))
        assertTrue(bodyText.contains("RIFF"))
    }

    @Test fun missingConfigOrErrorReturnsNullAndNeverCallsTransport() = runBlocking {
        val transport = FakeTransport(VoiceTranscriptionHttpResponse(200, "{}"))
        val unconfigured = OpenAiCompatibleSpeechTranscriber({ null }, transport)
        assertNull(unconfigured.transcribe(clip(ms = 100)))
        assertTrue(transport.calls.isEmpty())

        val error = OpenAiCompatibleSpeechTranscriber(
            { VoiceTranscriptionConfig("https://example.test/v1") },
            FakeTransport(VoiceTranscriptionHttpResponse(500, "error"))
        )
        assertNull(error.transcribe(clip(ms = 100)))
    }
}