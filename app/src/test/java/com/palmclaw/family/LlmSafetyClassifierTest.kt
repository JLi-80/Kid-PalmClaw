package com.palmclaw.family

import com.palmclaw.family.safety.LlmStructuredSafetyClassifier
import com.palmclaw.family.safety.SafetyCategory
import com.palmclaw.family.safety.SafetyCheckRequest
import com.palmclaw.family.safety.SafetyDetectionResult
import com.palmclaw.family.safety.SafetySeverity
import com.palmclaw.providers.ChatMessage
import com.palmclaw.providers.LlmProvider
import com.palmclaw.providers.LlmResponse
import com.palmclaw.providers.LlmStreamEvent
import com.palmclaw.providers.ToolSpec
import com.palmclaw.providers.AssistantMessage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmSafetyClassifierTest {
    private class FakeProvider(private val content: String, private val delayMs: Long = 0) : LlmProvider {
        var toolsSeen: List<ToolSpec>? = null
        var messagesSeen: List<ChatMessage>? = null
        override suspend fun chat(messages: List<ChatMessage>, toolsSpec: List<ToolSpec>): LlmResponse {
            messagesSeen = messages; toolsSeen = toolsSpec
            if (delayMs > 0) delay(delayMs)
            return LlmResponse(AssistantMessage(content = content))
        }
        override fun chatStream(messages: List<ChatMessage>, toolsSpec: List<ToolSpec>): Flow<LlmStreamEvent> = emptyFlow()
    }

    private val req = SafetyCheckRequest("kid", "s", 1, "我不想活了", recentContext = listOf("a", "b", "c", "d", "e", "f", "g", "h", "i"))

    @Test fun parsesStrictJsonAndSendsNoTools() = runBlocking {
        val provider = FakeProvider("""{"signals":[{"category":"SELF_HARM","severity":"HIGH","confidence":0.9,"quote":"我不想活了"}]}""")
        val result = LlmStructuredSafetyClassifier({ provider }).classify(req)
        assertTrue(result is SafetyDetectionResult.Signals)
        val signal = (result as SafetyDetectionResult.Signals).signals.single()
        assertEquals(SafetyCategory.SELF_HARM, signal.category)
        assertEquals(SafetySeverity.HIGH, signal.severity)
        assertEquals(0, provider.toolsSeen?.size)
        assertEquals(2, provider.messagesSeen?.size)
    }

    @Test fun invalidJsonDegradesInsteadOfClear() = runBlocking {
        val result = LlmStructuredSafetyClassifier({ FakeProvider("not json") }).classify(req)
        assertTrue(result is SafetyDetectionResult.Degraded)
    }

    @Test fun slowClassifierDegrades() = runBlocking {
        val result = LlmStructuredSafetyClassifier({ FakeProvider("{}", delayMs = 200) }, timeoutMs = 20).classify(req)
        assertTrue(result is SafetyDetectionResult.Degraded)
        assertTrue((result as SafetyDetectionResult.Degraded).reason.contains("timeout"))
    }
}