package com.palmclaw.family.voice

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Minimal RIFF/WAVE encoder for the 16 kHz mono 16-bit PCM VoiceClip. */
object VoiceWavEncoder {
    fun encode(clip: VoiceClip): ByteArray {
        val dataSize = clip.samples.size * 2
        val out = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray(Charsets.US_ASCII))
        out.putInt(36 + dataSize)
        out.put("WAVE".toByteArray(Charsets.US_ASCII))
        out.put("fmt ".toByteArray(Charsets.US_ASCII))
        out.putInt(16)
        out.putShort(1.toShort()) // PCM
        out.putShort(1.toShort()) // mono
        out.putInt(VoiceClip.SAMPLE_RATE_HZ)
        out.putInt(VoiceClip.SAMPLE_RATE_HZ * 2)
        out.putShort(2.toShort())
        out.putShort(16.toShort())
        out.put("data".toByteArray(Charsets.US_ASCII))
        out.putInt(dataSize)
        clip.samples.forEach { out.putShort((it.coerceIn(-1f, 1f) * 32767f).toInt().toShort()) }
        return out.array()
    }
}

@Serializable
data class VoiceTranscriptionConfig(
    val endpoint: String,
    val apiKey: String? = null,
    val model: String = "whisper-1"
)

interface SpeechTranscriber {
    /** Returns null when transcription is not configured or the request failed. */
    suspend fun transcribe(clip: VoiceClip): String?
}

class UnavailableSpeechTranscriber : SpeechTranscriber {
    override suspend fun transcribe(clip: VoiceClip): String? = null
}

data class VoiceTranscriptionHttpResponse(val code: Int, val body: String)

fun interface VoiceTranscriptionHttpTransport {
    suspend fun post(
        url: String,
        headers: Map<String, String>,
        body: ByteArray,
        contentType: String
    ): VoiceTranscriptionHttpResponse
}

class OkHttpVoiceTranscriptionHttpTransport(
    private val client: OkHttpClient = defaultClient()
) : VoiceTranscriptionHttpTransport {
    override suspend fun post(
        url: String,
        headers: Map<String, String>,
        body: ByteArray,
        contentType: String
    ): VoiceTranscriptionHttpResponse = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .post(body.toRequestBody(contentType.toMediaType()))
            .apply { headers.forEach { (name, value) -> addHeader(name, value) } }
            .build()
        client.newCall(request).execute().use { response ->
            VoiceTranscriptionHttpResponse(response.code, response.body?.string().orEmpty())
        }
    }

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .build()
    }
}

/**
 * OpenAI-compatible /audio/transcriptions adapter for the first voice slice.
 * When [configProvider] returns null the caller must disable the voice button; text input still works.
 */
class OpenAiCompatibleSpeechTranscriber(
    private val configProvider: () -> VoiceTranscriptionConfig?,
    private val transport: VoiceTranscriptionHttpTransport = OkHttpVoiceTranscriptionHttpTransport()
) : SpeechTranscriber {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun transcribe(clip: VoiceClip): String? {
        val config = configProvider() ?: return null
        if (config.endpoint.isBlank() || config.model.isBlank() || clip.samples.isEmpty()) return null
        val boundary = "----palmclaw-voice-boundary"
        val body = buildMultipart(config, VoiceWavEncoder.encode(clip), boundary)
        val headers = buildMap {
            put("Content-Type", "multipart/form-data; boundary=$boundary")
            config.apiKey?.takeIf { it.isNotBlank() }?.let { put("Authorization", "Bearer $it") }
        }
        val response = try {
            transport.post(endpointUrl(config.endpoint), headers, body, "multipart/form-data; boundary=$boundary")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            return null
        }
        if (response.code !in 200..299) return null
        return runCatching {
            json.decodeFromString<TranscriptionResponse>(response.body).text?.trim()?.ifBlank { null }
        }.getOrNull()
    }

    private fun endpointUrl(endpoint: String): String {
        val trimmed = endpoint.trim().trimEnd('/')
        return if (trimmed.endsWith("/audio/transcriptions")) trimmed else "$trimmed/audio/transcriptions"
    }

    private fun buildMultipart(config: VoiceTranscriptionConfig, wav: ByteArray, boundary: String): ByteArray {
        val out = ByteArrayOutputStream()
        fun text(value: String) = out.write(value.toByteArray(Charsets.UTF_8))
        text("--$boundary\r\nContent-Disposition: form-data; name=\"model\"\r\n\r\n${config.model}\r\n")
        text("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"voice.wav\"\r\nContent-Type: audio/wav\r\n\r\n")
        out.write(wav)
        text("\r\n--$boundary--\r\n")
        return out.toByteArray()
    }

    @Serializable
    private data class TranscriptionResponse(val text: String? = null)
}