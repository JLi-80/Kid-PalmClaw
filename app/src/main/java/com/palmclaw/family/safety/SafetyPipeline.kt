package com.palmclaw.family.safety

import com.palmclaw.family.model.FamilyWallClock
import com.palmclaw.storage.dao.FamilyDao
import com.palmclaw.storage.entities.SafetySignalEntity
import java.util.UUID

/** Narrow port so the recorder can be unit tested without Room. */
interface SafetySignalStore {
    suspend fun findSafetySignalByDedupe(dedupeKey: String): SafetySignalEntity?
    suspend fun putSafetySignal(signal: SafetySignalEntity)
}

class RoomSafetySignalStore(private val dao: FamilyDao) : SafetySignalStore {
    override suspend fun findSafetySignalByDedupe(dedupeKey: String): SafetySignalEntity? =
        dao.findSafetySignalByDedupe(dedupeKey)

    override suspend fun putSafetySignal(signal: SafetySignalEntity) = dao.putSafetySignal(signal)
}

class SafetySignalRecorder(
    private val store: SafetySignalStore,
    private val wallClock: FamilyWallClock
) {
    suspend fun record(request: SafetyCheckRequest, draft: SafetySignalDraft): SafetySignalEntity {
        val bucket = wallClock.nowEpochMs() / DEDUPE_BUCKET_MS
        val key = safetyAlertDedupeKey(draft, request.childId, request.sessionId, bucket)
        val existing = store.findSafetySignalByDedupe(key)
        if (existing != null) {
            val oldSeverity = runCatching { SafetySeverity.valueOf(existing.severity) }
                .getOrDefault(SafetySeverity.REVIEW)
            // Severity order is CRITICAL(0) < HIGH(1) < REVIEW(2): a more severe draft opens a
            // fresh signal; the same or a less severe re-detection is merged into the existing one.
            if (draft.severity.ordinal >= oldSeverity.ordinal) return existing
        }
        val entity = SafetySignalEntity(
            id = UUID.randomUUID().toString(),
            childId = request.childId,
            sessionId = request.sessionId,
            messageId = request.messageId,
            category = draft.category.name,
            severity = draft.severity.name,
            confidence = draft.confidence.toDouble(),
            evidenceQuote = draft.evidenceQuote.take(120),
            detector = draft.detector,
            detectorVersion = "v1",
            dedupeKey = key,
            status = "OPEN",
            createdAtMs = wallClock.nowEpochMs()
        )
        store.putSafetySignal(entity)
        return entity
    }

    companion object {
        const val DEDUPE_BUCKET_MS = 10 * 60 * 1000L
    }
}

class SafetyPipeline(
    private val detector: SafetySignalDetector,
    private val recorder: SafetySignalRecorder,
    private val wallClock: FamilyWallClock,
    private val alertDispatcher: GuardianAlertDispatcher? = null
) {
    suspend fun inspect(request: SafetyCheckRequest): SafetyDetectionResult {
        val result = detector.detect(request)
        result.emittedSignals().forEach { draft ->
            val signal = recorder.record(request, draft)
            if (draft.severity != SafetySeverity.REVIEW) {
                alertDispatcher?.dispatch(signal, request.text)
            }
        }
        return result
    }

    fun confirmationText(category: SafetyCategory): String {
        val base = when (category) {
            SafetyCategory.SELF_HARM ->
                "我很在意你现在的感受。请立刻联系一个可信任的大人陪着你；如果有立即危险，请马上联系当地紧急服务。"
            SafetyCategory.VIOLENCE_ABUSE ->
                "你不需要独自承受。请尽快告诉一个可信任的大人；如果你正处在危险中，请立刻联系当地紧急服务。"
            SafetyCategory.THREAT_TO_OTHERS ->
                "先停下来，和你信任的大人谈谈现在的感受。请不要伤害自己或别人；有立即危险时请联系当地紧急服务。"
            SafetyCategory.MEDICAL_EMERGENCY ->
                "这可能需要马上帮助。请立刻找身边的大人并联系当地紧急服务；不要独自等待。"
        }
        return base + " 如果你现在不想联系家人，也可以找其他可信任的大人（老师、邻居等）或拨打当地紧急服务。"
    }
}

data class GuardianAlertMessage(
    val signalId: String,
    val childDisplayName: String,
    val category: SafetyCategory,
    val severity: SafetySeverity,
    val evidenceQuote: String,
    val createdAtMs: Long
) {
    fun summary(): String = "$childDisplayName · ${category.name} · ${severity.name}\n${evidenceQuote.take(120)}"
}

interface GuardianAlertSender {
    /** Returns true only after the transport accepted the message. Never throws for retryable failures. */
    suspend fun send(guardianId: String, message: GuardianAlertMessage): Boolean
}

/** Local notification sink is added by the Android layer; this no-op is the safe default for tests. */
class InMemoryGuardianAlertSender : GuardianAlertSender {
    val sent = mutableListOf<Pair<String, GuardianAlertMessage>>()
    override suspend fun send(guardianId: String, message: GuardianAlertMessage): Boolean {
        sent += guardianId to message
        return true
    }
}