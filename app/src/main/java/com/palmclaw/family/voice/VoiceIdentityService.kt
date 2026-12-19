package com.palmclaw.family.voice

import com.palmclaw.family.auth.GuardianAuthManager
import com.palmclaw.family.model.GuardianGrant
import kotlin.math.sqrt

/** Turns one clip into a fixed-size embedding (WeSpeaker ResNet ONNX in a later slice). */
interface VoiceEmbeddingExtractor {
    suspend fun extract(clip: VoiceClip): VoiceEmbedding?
}
/** Safe default until a WeSpeaker ONNX model asset is configured: enrollment fails closed. */
object UnconfiguredVoiceEmbeddingExtractor : VoiceEmbeddingExtractor {
    override suspend fun extract(clip: VoiceClip): VoiceEmbedding? = null
}

/**
 * Voice enrollment / verification core.
 *
 * Enrollment requires a currently valid guardian grant (the caller's guardian center unlock).
 * Templates are only held encrypted via [VoiceTemplateStore]; raw audio is never persisted.
 * [verify] only returns an [IdentitySuggestion] — it never returns or creates a GuardianGrant.
 */
class VoiceIdentityService(
    private val store: VoiceTemplateStore,
    private val extractor: VoiceEmbeddingExtractor,
    private val authManager: GuardianAuthManager,
    private val policy: VoiceSuggestionPolicy = VoiceSuggestionPolicy(),
    private val consistencyThreshold: Float = 0.70f
) : VoiceIdentityVerifier {
    override suspend fun enroll(memberId: String, grant: GuardianGrant, clips: List<VoiceClip>): VoiceEnrollmentResult {
        if (!authManager.isValid(grant)) {
            return VoiceEnrollmentResult(false, "guardian_grant_required", clips.size)
        }
        val quality = VoiceEnrollmentQuality.evaluate(clips)
        if (!quality.accepted) return quality

        val embeddings = clips.mapIndexed { index, clip ->
            val embedding = runCatching { extractor.extract(clip) }.getOrNull()
                ?: return VoiceEnrollmentResult(false, "embedding_failed:$index", clips.size)
            embedding.normalized()
        }
        for (i in embeddings.indices) {
            for (j in i + 1 until embeddings.size) {
                if (cosine(embeddings[i].values, embeddings[j].values) < consistencyThreshold) {
                    return VoiceEnrollmentResult(false, "samples_inconsistent", clips.size)
                }
            }
        }
        val size = embeddings.first().values.size
        val mean = FloatArray(size) { index ->
            embeddings.sumOf { it.values[index].toDouble() }.toFloat() / embeddings.size
        }
        val normalized = VoiceEmbedding(mean, embeddings.first().modelId, embeddings.first().modelVersion).normalized()
        store.save(VoiceTemplateRecord(memberId, normalized, policy.acceptThreshold))
        return VoiceEnrollmentResult(true, null, clips.size)
    }

    override suspend fun verify(clips: List<VoiceClip>): IdentitySuggestion {
        val clip = clips.firstOrNull() ?: return NO_MATCH
        if (clip.durationMs < VERIFY_MIN_DURATION_MS || clip.rms < VoiceEnrollmentQuality.MIN_RMS) return NO_MATCH
        val probe = runCatching { extractor.extract(clip) }.getOrNull() ?: return NO_MATCH
        val probeValues = probe.normalized().values
        val candidates = store.list().map { record ->
            record.memberId to cosine(probeValues, record.embedding.normalized().values).coerceIn(0f, 1f)
        }
        return policy.decide(candidates)
    }

    companion object {
        const val VERIFY_MIN_DURATION_MS = 500L
        private val NO_MATCH = IdentitySuggestion(null, 0f, 0f, false)

        private fun cosine(a: FloatArray, b: FloatArray): Float {
            val n = minOf(a.size, b.size)
            if (n == 0) return 0f
            var dot = 0.0
            var normA = 0.0
            var normB = 0.0
            for (i in 0 until n) {
                dot += a[i] * b[i]
                normA += a[i] * a[i]
                normB += b[i] * b[i]
            }
            if (normA <= 0.0 || normB <= 0.0) return 0f
            return (dot / (sqrt(normA) * sqrt(normB))).toFloat()
        }
    }
}

