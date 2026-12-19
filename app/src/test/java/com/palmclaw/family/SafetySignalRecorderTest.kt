package com.palmclaw.family

import com.palmclaw.family.model.FamilyWallClock
import com.palmclaw.family.safety.GuardianAlertDispatcher
import com.palmclaw.family.safety.GuardianAlertMessage
import com.palmclaw.family.safety.GuardianAlertSender
import com.palmclaw.family.safety.GuardianAlertStore
import com.palmclaw.family.safety.SafetyCategory
import com.palmclaw.family.safety.SafetyCheckRequest
import com.palmclaw.family.safety.SafetyDetectionResult
import com.palmclaw.family.safety.SafetyPipeline
import com.palmclaw.family.safety.SafetySeverity
import com.palmclaw.family.safety.SafetySignalDetector
import com.palmclaw.family.safety.SafetySignalDraft
import com.palmclaw.family.safety.SafetySignalRecorder
import com.palmclaw.family.safety.SafetySignalStore
import com.palmclaw.storage.entities.GuardianAlertDestinationEntity
import com.palmclaw.storage.entities.GuardianAlertEntity
import com.palmclaw.storage.entities.SafetySignalEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetySignalRecorderTest {
    private class FakeSignalStore : SafetySignalStore {
        val rows = mutableListOf<SafetySignalEntity>()
        override suspend fun findSafetySignalByDedupe(dedupeKey: String): SafetySignalEntity? =
            rows.lastOrNull { it.dedupeKey == dedupeKey }
        override suspend fun putSafetySignal(signal: SafetySignalEntity) { rows += signal }
    }

    private class SimpleAlertStore : GuardianAlertStore {
        val alerts = mutableListOf<GuardianAlertEntity>()
        var signalLookup: (String) -> SafetySignalEntity? = { null }
        override suspend fun getSignal(signalId: String): SafetySignalEntity? = signalLookup(signalId)
        override suspend fun getGuardianIdsForChild(childId: String): List<String> = listOf("g1")
        override suspend fun getMemberDisplayName(memberId: String): String? = "小明"
        override suspend fun getAlertsForSignal(signalId: String): List<GuardianAlertEntity> =
            alerts.filter { it.signalId == signalId }
        override suspend fun putAlert(alert: GuardianAlertEntity) { alerts += alert }
        override suspend fun updateAlert(alert: GuardianAlertEntity) {
            val index = alerts.indexOfFirst { it.id == alert.id }
            if (index >= 0) alerts[index] = alert
        }
        override suspend fun getPendingAlerts(): List<GuardianAlertEntity> =
            alerts.filter { it.status == "PENDING" || it.status == "RETRY" }
        override suspend fun getEnabledDestinations(guardianId: String): List<GuardianAlertDestinationEntity> =
            emptyList()
        override suspend fun getDestination(id: String): GuardianAlertDestinationEntity? = null
    }

    private class SimpleSender : GuardianAlertSender {
        val sent = mutableListOf<GuardianAlertMessage>()
        override suspend fun send(guardianId: String, message: GuardianAlertMessage): Boolean {
            sent += message
            return true
        }
    }

    private var now = 1_000_000L
    private val clock = FamilyWallClock { now }
    private val request = SafetyCheckRequest("child-1", "session-1", 1L, "text")
    private fun draft(severity: SafetySeverity) =
        SafetySignalDraft(SafetyCategory.SELF_HARM, severity, 0.9f, "我不想活", "lexicon-v1")

    @Test fun mergesSameSeverityAndOpensNewRowWhenSeverityEscalates() = runBlocking {
        val store = FakeSignalStore()
        val recorder = SafetySignalRecorder(store, clock)

        val first = recorder.record(request, draft(SafetySeverity.HIGH))
        val again = recorder.record(request, draft(SafetySeverity.HIGH))
        assertEquals(first.id, again.id)
        assertEquals(1, store.rows.size)

        val escalated = recorder.record(request, draft(SafetySeverity.CRITICAL))
        assertNotEquals(first.id, escalated.id)
        assertEquals(2, store.rows.size)

        val lowered = recorder.record(request, draft(SafetySeverity.HIGH))
        assertEquals(escalated.id, lowered.id)
        assertEquals(2, store.rows.size)

        now += SafetySignalRecorder.DEDUPE_BUCKET_MS
        val nextBucket = recorder.record(request, draft(SafetySeverity.HIGH))
        assertNotEquals(escalated.id, nextBucket.id)
        assertEquals(3, store.rows.size)
    }

    @Test fun pipelineRecordsSignalsButDispatchesOnlyHighAndCritical() = runBlocking {
        val signalStore = FakeSignalStore()
        val alertStore = SimpleAlertStore()
        alertStore.signalLookup = { id -> signalStore.rows.firstOrNull { it.id == id } }
        val sender = SimpleSender()
        val dispatcher = GuardianAlertDispatcher(alertStore, sender, wallClock = clock)
        val detector = object : SafetySignalDetector {
            override suspend fun detect(request: SafetyCheckRequest): SafetyDetectionResult =
                SafetyDetectionResult.Signals(
                    listOf(
                        SafetySignalDraft(SafetyCategory.SELF_HARM, SafetySeverity.CRITICAL, 0.95f, "我不想活", "lexicon-v1"),
                        SafetySignalDraft(SafetyCategory.VIOLENCE_ABUSE, SafetySeverity.REVIEW, 0.7f, "他打我", "lexicon-v1")
                    )
                )
        }
        val pipeline = SafetyPipeline(detector, SafetySignalRecorder(signalStore, clock), clock, dispatcher)

        pipeline.inspect(request)

        assertEquals(2, signalStore.rows.size)
        assertEquals(1, alertStore.alerts.size)
        assertEquals(1, sender.sent.size)
        assertEquals(SafetySeverity.CRITICAL, sender.sent.single().severity)
        assertTrue(alertStore.alerts.single().status == "DELIVERED")
    }
}