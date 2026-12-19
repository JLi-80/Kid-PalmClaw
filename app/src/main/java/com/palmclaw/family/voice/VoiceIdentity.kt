package com.palmclaw.family.voice

import com.palmclaw.family.model.GuardianGrant
import kotlin.math.sqrt

/** 16 kHz mono float samples in [-1, 1]. Never persisted after the verification call. */
class VoiceClip(val samples: FloatArray) {
    val durationMs: Long get() = samples.size.toLong() * 1000L / SAMPLE_RATE_HZ
    val rms: Float get() = sqrt(samples.fold(0.0) { acc, v -> acc + v * v }.toFloat() / maxOf(1, samples.size))
    companion object { const val SAMPLE_RATE_HZ = 16_000 }
}

data class VoiceEmbedding(val values: FloatArray, val modelId: String, val modelVersion: String) {
    fun normalized(): VoiceEmbedding {
        val norm = sqrt(values.fold(0.0) { acc, v -> acc + v * v }.toFloat()).coerceAtLeast(1e-6f)
        return copy(values = FloatArray(values.size) { values[it] / norm })
    }
}

data class IdentitySuggestion(
    val memberId: String?,
    val score: Float,
    val margin: Float,
    val accepted: Boolean
)

data class VoiceEnrollmentResult(val accepted: Boolean, val reason: String? = null, val sampleCount: Int = 0)

interface VoiceIdentityVerifier {
    suspend fun enroll(memberId: String, grant: GuardianGrant, clips: List<VoiceClip>): VoiceEnrollmentResult
    suspend fun verify(clips: List<VoiceClip>): IdentitySuggestion
}

/** Cosine-similarity threshold policy; kept pure so the "voice is only a suggestion" rule is testable. */
class VoiceSuggestionPolicy(val acceptThreshold: Float = 0.78f, val marginThreshold: Float = 0.08f) {
    fun decide(candidates: List<Pair<String, Float>>): IdentitySuggestion {
        val sorted = candidates.sortedByDescending { it.second }
        if (sorted.isEmpty()) return IdentitySuggestion(null, 0f, 0f, false)
        val top = sorted.first()
        val margin = if (sorted.size > 1) top.second - sorted[1].second else 1f
        val accepted = top.second >= acceptThreshold && margin >= marginThreshold
        return IdentitySuggestion(if (accepted) top.first else null, top.second, margin, accepted)
    }
}

object VoiceEnrollmentQuality {
    const val MIN_RMS = 0.01f
    fun evaluate(clips: List<VoiceClip>): VoiceEnrollmentResult {
        if (clips.size !in 3..5) return VoiceEnrollmentResult(false, "Need 3 to 5 samples", clips.size)
        if (clips.any { it.durationMs < 1_000L || it.rms < MIN_RMS }) {
            return VoiceEnrollmentResult(false, "Sample too short or too quiet", clips.size)
        }
        return VoiceEnrollmentResult(true, sampleCount = clips.size)
    }
}

/** In-memory fake for JVM tests; production model implementation is kept behind this interface. */
class FakeVoiceIdentityVerifier(private val scores: Map<String, Float>) : VoiceIdentityVerifier {
    override suspend fun enroll(memberId: String, grant: GuardianGrant, clips: List<VoiceClip>): VoiceEnrollmentResult =
        VoiceEnrollmentQuality.evaluate(clips)
    override suspend fun verify(clips: List<VoiceClip>): IdentitySuggestion =
        VoiceSuggestionPolicy().decide(scores.toList())
}