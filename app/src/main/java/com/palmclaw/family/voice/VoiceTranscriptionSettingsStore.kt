package com.palmclaw.family.voice

import android.content.Context
import com.palmclaw.config.SecureStringStore
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Pure JSON codec for the transcription settings (unit-testable); secrets stay in secure storage. */
object VoiceTranscriptionSettingsCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encode(config: VoiceTranscriptionConfig): String = json.encodeToString(config)

    fun decode(raw: String?): VoiceTranscriptionConfig? =
        raw?.takeIf { it.isNotBlank() }?.let { runCatching { json.decodeFromString<VoiceTranscriptionConfig>(it) }.getOrNull() }
}

/** Stores endpoint/apiKey/model in SecureStringStore so an API key never lands in plain SharedPreferences. */
class VoiceTranscriptionSettingsStore(context: Context) {
    private val secure = SecureStringStore(context.applicationContext)

    fun load(): VoiceTranscriptionConfig? = VoiceTranscriptionSettingsCodec.decode(secure.getString(KEY))

    fun save(config: VoiceTranscriptionConfig) {
        secure.putString(KEY, VoiceTranscriptionSettingsCodec.encode(config))
    }

    fun clear() {
        secure.putString(KEY, null)
    }

    fun isConfigured(): Boolean {
        val config = load() ?: return false
        return config.endpoint.isNotBlank() && config.model.isNotBlank()
    }

    companion object {
        const val KEY = "voice_transcription_config_json"
    }
}