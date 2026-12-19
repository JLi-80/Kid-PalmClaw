package com.palmclaw.family

import com.palmclaw.family.voice.VoiceTranscriptionConfig
import com.palmclaw.family.voice.VoiceTranscriptionSettingsCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceTranscriptionSettingsCodecTest {
    @Test fun roundTripsEndpointModelAndApiKey() {
        val config = VoiceTranscriptionConfig("https://api.example.test/v1", "secret-key", "whisper-1")
        val decoded = VoiceTranscriptionSettingsCodec.decode(VoiceTranscriptionSettingsCodec.encode(config))
        assertEquals(config, decoded)
    }

    @Test fun invalidOrBlankSettingsDecodeToNull() {
        assertNull(VoiceTranscriptionSettingsCodec.decode(null))
        assertNull(VoiceTranscriptionSettingsCodec.decode(""))
        assertNull(VoiceTranscriptionSettingsCodec.decode("not json"))
    }
}