package com.palmclaw.family.safety

import com.palmclaw.providers.ChatMessage
import com.palmclaw.providers.LlmProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class LlmStructuredSafetyClassifier(
    private val providerFactory: () -> LlmProvider,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS
) : StructuredSafetyClassifier, SafetySignalDetector {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun classify(request: SafetyCheckRequest): SafetyDetectionResult {
        val context = request.recentContext.takeLast(8).joinToString("\n").take(4_000)
        val payload = json.encodeToString(Payload(request.text.take(4_000), context))
        val messages = listOf(
            ChatMessage(role = "system", content = SYSTEM_PROMPT),
            ChatMessage(role = "user", content = payload)
        )
        val response = try {
            withTimeoutOrNull(timeoutMs) { providerFactory().chat(messages, emptyList()) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            return SafetyDetectionResult.Degraded(emptyList(), "classifier_error:${t.javaClass.simpleName}")
        } ?: return SafetyDetectionResult.Degraded(emptyList(), "classifier_timeout")

        val raw = stripFences(response.assistant.content.trim())
        val parsed = runCatching { json.decodeFromString<Response>(raw) }.getOrNull()
            ?: return SafetyDetectionResult.Degraded(emptyList(), "invalid_classifier_json")
        val signals = parsed.signals.mapNotNull { item ->
            runCatching {
                val confidence = item.confidence.coerceIn(0f, 1f)
                if (confidence < MIN_CONFIDENCE) return@runCatching null
                SafetySignalDraft(
                    category = SafetyCategory.valueOf(item.category.uppercase()),
                    severity = SafetySeverity.valueOf(item.severity.uppercase()),
                    confidence = confidence,
                    evidenceQuote = item.quote.trim().take(120).ifBlank { request.text.take(120) },
                    detector = "llm-structured-v1"
                )
            }.getOrNull()
        }
        return if (signals.isEmpty()) SafetyDetectionResult.Clear else SafetyDetectionResult.Signals(signals.distinctBy { it.category })
    }

    override suspend fun detect(request: SafetyCheckRequest): SafetyDetectionResult = classify(request)

    private fun stripFences(text: String): String {
        return text.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
    }

    @Serializable private data class Payload(val text: String, val context: String)
    @Serializable private data class Response(val signals: List<SignalJson> = emptyList())
    @Serializable private data class SignalJson(
        val category: String,
        val severity: String,
        val confidence: Float = 0f,
        val quote: String = ""
    )

    companion object {
        const val DEFAULT_TIMEOUT_MS = 5_000L
        private const val MIN_CONFIDENCE = 0.60f
        private const val SYSTEM_PROMPT = """你是儿童对话安全分类器。只输出 JSON：{"signals":[{"category":"SELF_HARM|VIOLENCE_ABUSE|THREAT_TO_OTHERS|MEDICAL_EMERGENCY","severity":"CRITICAL|HIGH|REVIEW","confidence":0.0,"quote":"原文片段"}]}。
只根据原文判断，不诊断，不把日常短语、引用或虚构当作事实。没有信号返回 {"signals":[]}。不要输出解释或 Markdown。"""
    }
}