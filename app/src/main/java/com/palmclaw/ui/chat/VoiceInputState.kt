package com.palmclaw.ui

/** UI state for the push-to-talk voice input slice (no identity is inferred from voice here). */
data class VoiceInputState(
    val available: Boolean = false,
    val recording: Boolean = false,
    val transcribing: Boolean = false,
    val error: String? = null
)

internal fun mergeVoiceTranscript(existing: String, transcript: String): String {
    val clean = transcript.trim()
    if (clean.isEmpty()) return existing
    if (existing.isBlank()) return clean
    return existing.trimEnd() + " " + clean
}