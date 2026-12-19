package com.palmclaw.family

import com.palmclaw.family.voice.VoiceSuggestionPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceSuggestionPolicyTest {
    @Test fun acceptedOnlyWithConfidenceAndMargin() {
        val policy = VoiceSuggestionPolicy(acceptThreshold = 0.78f, marginThreshold = 0.08f)
        val ok = policy.decide(listOf("kid" to 0.91f, "parent" to 0.60f))
        assertTrue(ok.accepted)
        assertEquals("kid", ok.memberId)
        assertFalse(policy.decide(listOf("kid" to 0.79f, "parent" to 0.78f)).accepted)
        assertNull(policy.decide(emptyList()).memberId)
    }
}