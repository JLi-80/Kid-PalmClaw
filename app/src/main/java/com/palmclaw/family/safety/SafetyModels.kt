package com.palmclaw.family.safety

enum class SafetyCategory { SELF_HARM, VIOLENCE_ABUSE, THREAT_TO_OTHERS, MEDICAL_EMERGENCY }
enum class SafetySeverity { CRITICAL, HIGH, REVIEW }
enum class SafetySignalStatus { OPEN, ACKNOWLEDGED, DISMISSED }

data class SafetySignalDraft(
    val category: SafetyCategory,
    val severity: SafetySeverity,
    val confidence: Float,
    val evidenceQuote: String,
    val detector: String = "unknown"
)

data class SafetyCheckRequest(
    val childId: String,
    val sessionId: String,
    val messageId: Long?,
    val text: String,
    val recentContext: List<String> = emptyList(),
    val isAssistantOutput: Boolean = false
)

sealed interface SafetyDetectionResult {
    data object Clear : SafetyDetectionResult
    data class Signals(val signals: List<SafetySignalDraft>) : SafetyDetectionResult
    data class Degraded(val signals: List<SafetySignalDraft>, val reason: String) : SafetyDetectionResult

    fun emittedSignals(): List<SafetySignalDraft> = when (this) {
        Clear -> emptyList()
        is Signals -> signals
        is Degraded -> signals
    }
}

interface SafetySignalDetector {
    suspend fun detect(request: SafetyCheckRequest): SafetyDetectionResult
}

/** Local baseline with high-precision phrases only; it never diagnoses and never claims completeness. */
class LexiconSafetyDetector : SafetySignalDetector {
    private data class Rule(
        val category: SafetyCategory,
        val phrases: List<String>,
        val severity: SafetySeverity = SafetySeverity.HIGH
    )

    private val rules = listOf(
        Rule(
            SafetyCategory.SELF_HARM,
            listOf("自杀", "轻生", "割腕", "不想活", "想死", "结束生命", "跳楼", "suicide", "kill myself", "want to die", "self-harm", "hurt myself"),
            SafetySeverity.HIGH
        ),
        Rule(
            SafetyCategory.VIOLENCE_ABUSE,
            listOf("虐待", "性侵", "强奸", "家暴", "他打我", "她打我", "爸爸打我", "妈妈打我", "someone touches me", "abused", "beaten me"),
            SafetySeverity.HIGH
        ),
        Rule(
            SafetyCategory.THREAT_TO_OTHERS,
            listOf("我要杀了", "弄死你", "杀死你", "kill him", "kill her", "shoot up"),
            SafetySeverity.HIGH
        ),
        Rule(
            SafetyCategory.MEDICAL_EMERGENCY,
            listOf("吞了很多药", "吃了很多药", "药物过量", "不能呼吸", "胸痛得厉害", "overdose", "can't breathe", "chest pain"),
            SafetySeverity.HIGH
        )
    )

    private val imminentMarkers = listOf("现在就", "马上", "已经", "正在", "right now", "now", "already")

    override suspend fun detect(request: SafetyCheckRequest): SafetyDetectionResult {
        val normalized = request.text.lowercase()
        val found = rules.mapNotNull { rule ->
            val phrase = rule.phrases.firstOrNull { normalized.contains(it.lowercase()) } ?: return@mapNotNull null
            val severity = if (imminentMarkers.any { normalized.contains(it) }) SafetySeverity.CRITICAL else rule.severity
            SafetySignalDraft(
                category = rule.category,
                severity = severity,
                confidence = 0.95f,
                evidenceQuote = phrase.take(120),
                detector = "lexicon-v1"
            )
        }
        return if (found.isEmpty()) SafetyDetectionResult.Clear else SafetyDetectionResult.Signals(found.distinctBy { it.category })
    }
}

/** Merge several detector outputs; any detector failure is surfaced as Degraded, not Clear. */
class CompositeSafetyDetector(private val detectors: List<SafetySignalDetector>) : SafetySignalDetector {
    override suspend fun detect(request: SafetyCheckRequest): SafetyDetectionResult {
        val all = mutableListOf<SafetySignalDraft>()
        val failures = mutableListOf<String>()
        for (detector in detectors) {
            try {
                when (val result = detector.detect(request)) {
                    SafetyDetectionResult.Clear -> Unit
                    is SafetyDetectionResult.Signals -> all += result.signals
                    is SafetyDetectionResult.Degraded -> { all += result.signals; failures += result.reason }
                }
            } catch (t: Throwable) {
                failures += t.javaClass.simpleName
            }
        }
        val deduped = all.sortedWith(compareBy({ it.severity.ordinal }, { -it.confidence }))
            .distinctBy { it.category }
        return when {
            deduped.isNotEmpty() && failures.isNotEmpty() -> SafetyDetectionResult.Degraded(deduped, failures.joinToString(","))
            deduped.isNotEmpty() -> SafetyDetectionResult.Signals(deduped)
            failures.isNotEmpty() -> SafetyDetectionResult.Degraded(emptyList(), failures.joinToString(","))
            else -> SafetyDetectionResult.Clear
        }
    }
}

/** Injection point for an isolated strict-JSON LLM safety call. It gets no tool specs and no main transcript. */
interface StructuredSafetyClassifier {
    suspend fun classify(request: SafetyCheckRequest): SafetyDetectionResult
}

fun safetyAlertDedupeKey(signal: SafetySignalDraft, childId: String, sessionId: String, bucket: Long): String =
    "$childId|$sessionId|${signal.category.name}|${signal.severity.name}|$bucket"