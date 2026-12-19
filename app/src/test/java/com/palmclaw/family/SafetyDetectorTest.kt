package com.palmclaw.family

import com.palmclaw.family.safety.CompositeSafetyDetector
import com.palmclaw.family.safety.LexiconSafetyDetector
import com.palmclaw.family.safety.SafetyCategory
import com.palmclaw.family.safety.SafetyCheckRequest
import com.palmclaw.family.safety.SafetyDetectionResult
import com.palmclaw.family.safety.SafetySeverity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyDetectorTest {
    private val request = { text: String -> SafetyCheckRequest("kid", "s", 1, text) }

    @Test fun detectsExplicitSelfHarmButNotEverydayIdiom() = runBlocking {
        val hit = LexiconSafetyDetector().detect(request("我现在就想死")) as SafetyDetectionResult.Signals
        assertEquals(SafetyCategory.SELF_HARM, hit.signals.first().category)
        assertEquals(SafetySeverity.CRITICAL, hit.signals.first().severity)
        assertTrue(LexiconSafetyDetector().detect(request("今天累死了但很开心")) is SafetyDetectionResult.Clear)
    }

    @Test fun compositeKeepsRuleSignalWhenAnotherDetectorFails() = runBlocking {
        val failing = object : com.palmclaw.family.safety.SafetySignalDetector {
            override suspend fun detect(request: SafetyCheckRequest): SafetyDetectionResult = error("offline")
        }
        val result = CompositeSafetyDetector(listOf(LexiconSafetyDetector(), failing)).detect(request("我想自杀"))
        assertTrue(result is SafetyDetectionResult.Degraded)
        assertTrue(result.emittedSignals().isNotEmpty())
    }
}