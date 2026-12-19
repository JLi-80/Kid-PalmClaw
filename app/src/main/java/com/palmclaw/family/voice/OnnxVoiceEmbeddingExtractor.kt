package com.palmclaw.family.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException

/** Fixed model identity: version plus SHA-256 prevents silently swapping the embedding model. */
data class VoiceModelSpec(
    val modelId: String,
    val modelVersion: String,
    val expectedSha256: String,
    val inputName: String = "input",
    val outputName: String = "embedding"
)

object VoiceModelIntegrity {
    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun matchesSha256(bytes: ByteArray, expected: String): Boolean =
        expected.length == 64 && sha256Hex(bytes).equals(expected, ignoreCase = true)
}

/**
 * Local WeSpeaker ResNet embedding via Android ONNX Runtime.
 *
 * The model bytes come from a caller-provided provider and must match [VoiceModelSpec.expectedSha256]
 * before an OrtSession is created. Missing or modified model bytes fail closed (return null).
 * Feature extraction contract is the model's own input tensor: the first slice feeds the raw
 * 16 kHz mono waveform; a later slice can replace this with fbank features behind the same contract.
 */
class OnnxVoiceEmbeddingExtractor(
    private val modelBytesProvider: () -> ByteArray?,
    private val spec: VoiceModelSpec,
    private val featureExtractor: VoiceFeatureExtractor = RawWaveformFeatureExtractor
) : VoiceEmbeddingExtractor {
    private val environment: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }
    private var session: OrtSession? = null

    override suspend fun extract(clip: VoiceClip): VoiceEmbedding? {
        val modelBytes = modelBytesProvider() ?: return null
        if (!VoiceModelIntegrity.matchesSha256(modelBytes, spec.expectedSha256)) return null
        if (clip.samples.isEmpty()) return null
        return try {
            val active = session ?: createSession(modelBytes).also { session = it }
            val matrix = featureExtractor.extract(clip.samples)
            if (matrix.frames <= 0 || matrix.features <= 0 || matrix.values.isEmpty()) return null
            val inputBuffer = FloatBuffer.wrap(matrix.values)
            OnnxTensor.createTensor(
                environment,
                inputBuffer,
                longArrayOf(1, matrix.frames.toLong(), matrix.features.toLong())
            ).use { input ->
                active.run(mapOf(spec.inputName to input)).use { result ->
                    val value = result.get(spec.outputName).orElse(null) as? OnnxTensor ?: return null
                    val buffer = value.floatBuffer
                    val floats = FloatArray(buffer.remaining())
                    buffer.get(floats)
                    VoiceEmbedding(floats, spec.modelId, spec.modelVersion)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }
    }

    private fun createSession(modelBytes: ByteArray): OrtSession {
        val options = OrtSession.SessionOptions()
        return try {
            environment.createSession(modelBytes, options)
        } finally {
            runCatching { options.close() }
        }
    }
}