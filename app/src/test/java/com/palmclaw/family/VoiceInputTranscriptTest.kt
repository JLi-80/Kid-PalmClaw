package com.palmclaw.family

import com.palmclaw.ui.mergeVoiceTranscript
import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceInputTranscriptTest {
    @Test fun appendsTranscriptToExistingInput() {
        assertEquals("我想问 今天天气怎么样", mergeVoiceTranscript("我想问", " 今天天气怎么样 "))
        assertEquals("今天天气怎么样", mergeVoiceTranscript("   ", "今天天气怎么样"))
        assertEquals("我想问", mergeVoiceTranscript("我想问", "   "))
    }
}