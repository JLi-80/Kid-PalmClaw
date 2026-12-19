package com.palmclaw.family

import com.palmclaw.family.model.FamilyWallClock
import com.palmclaw.family.safety.GuardianAlertDispatcher
import com.palmclaw.family.safety.GuardianAlertMessage
import com.palmclaw.family.safety.GuardianAlertSender
import com.palmclaw.family.safety.GuardianAlertStore
import com.palmclaw.family.safety.GuardianDestinationSender
import com.palmclaw.family.safety.SafetyCategory
import com.palmclaw.storage.entities.GuardianAlertDestinationEntity
import com.palmclaw.storage.entities.GuardianAlertEntity
import com.palmclaw.storage.entities.SafetySignalEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardianAlertDispatcherTest {
    private class FakeStore : GuardianAlertStore {
        val signals = mutableMapOf<String, SafetySignalEntity>()
        val guardians = mutableMapOf<String, List<String>>()
        val names = mutableMapOf<String, String>()
        val alertNames = mutableMapOf<String, List<String>>()
        val alerts = linkedMapOf<String, GuardianAlertEntity>()
        val destinations = mutableListOf<GuardianAlertDestinationEntity>()

        override suspend fun getSignal(signalId: String): SafetySignalEntity? = signals[signalId]
        override suspend fun getGuardianIdsForChild(childId: String): List<String> = guardians[childId].orEmpty()
        override suspend fun getMemberDisplayName(memberId: String): String? = names[memberId]
        override suspend fun getGuardianAlertNames(memberId: String): List<String> =
            alertNames[memberId] ?: listOfNotNull(names[memberId])
        override suspend fun getAlertsForSignal(signalId: String): List<GuardianAlertEntity> =
            alerts.values.filter { it.signalId == signalId }
        override suspend fun putAlert(alert: GuardianAlertEntity) { alerts[alert.id] = alert }
        override suspend fun updateAlert(alert: GuardianAlertEntity) { alerts[alert.id] = alert }
        override suspend fun getPendingAlerts(): List<GuardianAlertEntity> =
            alerts.values.filter { it.status == "PENDING" || it.status == "RETRY" }
        override suspend fun getEnabledDestinations(guardianId: String): List<GuardianAlertDestinationEntity> =
            destinations.filter { it.guardianId == guardianId && it.enabled }
        override suspend fun getDestination(id: String): GuardianAlertDestinationEntity? =
            destinations.firstOrNull { it.id == id }
    }

    private class RecordingSender(var accepts: Boolean = true) : GuardianAlertSender {
        val sent = mutableListOf<Pair<String, GuardianAlertMessage>>()
        override suspend fun send(guardianId: String, message: GuardianAlertMessage): Boolean {
            sent += guardianId to message
            return accepts
        }
    }

    private class RecordingDestinationSender : GuardianDestinationSender {
        val sent = mutableListOf<Pair<GuardianAlertDestinationEntity, GuardianAlertMessage>>()
        override suspend fun send(destination: GuardianAlertDestinationEntity, message: GuardianAlertMessage): Boolean {
            sent += destination to message
            return true
        }
    }

    private var now = 1_000_000L
    private val clock = FamilyWallClock { now }

    private fun signal(id: String = "sig-1", severity: String = "HIGH", evidence: String = "x".repeat(200)) =
        SafetySignalEntity(
            id = id,
            childId = "child-1",
            sessionId = "session-1",
            messageId = 1L,
            category = SafetyCategory.SELF_HARM.name,
            severity = severity,
            confidence = 0.95,
            evidenceQuote = evidence,
            detector = "lexicon-v1",
            detectorVersion = "v1",
            dedupeKey = "k-$id",
            status = "OPEN",
            createdAtMs = 500L
        )

    private fun storeWithGuardians(): FakeStore = FakeStore().apply {
        guardians["child-1"] = listOf("g1", "g2")
        names["child-1"] = "小明"
    }

    @Test fun dispatchPersistsThenDeliversToEveryGuardian() = runBlocking {
        val store = storeWithGuardians()
        val sender = RecordingSender()
        val dispatcher = GuardianAlertDispatcher(store, sender, wallClock = clock)
        val sig = signal()
        store.signals[sig.id] = sig

        val created = dispatcher.dispatch(sig)

        assertEquals(2, created)
        assertEquals(setOf("g1", "g2"), sender.sent.map { it.first }.toSet())
        assertEquals(2, store.alerts.size)
        assertTrue(store.alerts.values.all {
            it.status == "DELIVERED" && it.attemptCount == 1 && it.deliveredAtMs == now
        })
        val message = sender.sent.first().second
        assertEquals("小明", message.childDisplayName)
        assertEquals(SafetyCategory.SELF_HARM, message.category)
        assertEquals(120, message.evidenceQuote.length)
    }

    @Test fun repeatedDispatchForSameSignalDoesNotDuplicateAlerts() = runBlocking {
        val store = storeWithGuardians()
        val sender = RecordingSender()
        val dispatcher = GuardianAlertDispatcher(store, sender, wallClock = clock)
        val sig = signal()
        store.signals[sig.id] = sig

        assertEquals(2, dispatcher.dispatch(sig))
        assertEquals(0, dispatcher.dispatch(sig))
        assertEquals(2, sender.sent.size)
        assertEquals(2, store.alerts.size)
    }

    @Test fun reviewSeverityIsNeverDispatched() = runBlocking {
        val store = storeWithGuardians()
        val sender = RecordingSender()
        val dispatcher = GuardianAlertDispatcher(store, sender, wallClock = clock)
        val sig = signal(severity = "REVIEW")
        store.signals[sig.id] = sig

        assertEquals(0, dispatcher.dispatch(sig))
        assertTrue(store.alerts.isEmpty())
        assertTrue(sender.sent.isEmpty())
    }

    @Test fun failedLocalDeliveryRetriesWithBackoffThenFails() = runBlocking {
        val store = FakeStore().apply {
            guardians["child-1"] = listOf("g1")
            names["child-1"] = "小明"
        }
        val sender = RecordingSender(accepts = false)
        val dispatcher = GuardianAlertDispatcher(store, sender, wallClock = clock)
        val sig = signal()
        store.signals[sig.id] = sig
        val t0 = now

        dispatcher.dispatch(sig)
        val alert = store.alerts.values.single()
        assertEquals("RETRY", alert.status)
        assertEquals(1, alert.attemptCount)

        now = t0 + 29_999
        assertEquals(0, dispatcher.retryDue())
        now = t0 + 30_000
        assertEquals(1, dispatcher.retryDue())
        assertEquals(2, store.alerts.values.single().attemptCount)
        assertEquals("RETRY", store.alerts.values.single().status)

        now = t0 + 30_000 + 119_999
        assertEquals(0, dispatcher.retryDue())
        now = t0 + 30_000 + 120_000
        assertEquals(1, dispatcher.retryDue())
        assertEquals(3, store.alerts.values.single().attemptCount)

        now = t0 + 30_000 + 120_000 + 600_000
        assertEquals(1, dispatcher.retryDue())
        assertEquals(4, store.alerts.values.single().attemptCount)

        now = t0 + 30_000 + 120_000 + 600_000 + 3_600_000
        assertEquals(1, dispatcher.retryDue())
        val finalAlert = store.alerts.values.single()
        assertEquals(5, finalAlert.attemptCount)
        assertEquals("FAILED", finalAlert.status)
        assertEquals(5, sender.sent.size)

        now += 10_000_000L
        assertEquals(0, dispatcher.retryDue())
        assertEquals(5, sender.sent.size)
    }

    @Test fun enabledDestinationGetsItsOwnAlertRow() = runBlocking {
        val store = FakeStore().apply {
            guardians["child-1"] = listOf("g1")
            names["child-1"] = "小明"
        }
        val destination = GuardianAlertDestinationEntity(
            id = "dest-1",
            guardianId = "g1",
            kind = "WEBHOOK",
            endpoint = "https://example.test/hook",
            enabled = true
        )
        store.destinations += destination
        val local = RecordingSender()
        val destinationSender = RecordingDestinationSender()
        val dispatcher = GuardianAlertDispatcher(store, local, destinationSender, clock)
        val sig = signal()
        store.signals[sig.id] = sig

        assertEquals(2, dispatcher.dispatch(sig))
        assertEquals(1, local.sent.size)
        assertEquals(1, destinationSender.sent.size)
        assertEquals("dest-1", destinationSender.sent.single().first.id)
        assertEquals(2, store.alerts.size)
        assertEquals(setOf(null, "dest-1"), store.alerts.values.map { it.destinationId }.toSet())
    }

    @Test fun mentionedGuardianIsExcludedFromDispatch() = runBlocking {
        val store = FakeStore().apply {
            guardians["child-1"] = listOf("g1", "g2")
            names["g1"] = "爸爸"
            names["g2"] = "妈妈"
        }
        val sender = RecordingSender()
        val dispatcher = GuardianAlertDispatcher(store, sender, wallClock = clock)
        val sig = signal()
        store.signals[sig.id] = sig

        val created = dispatcher.dispatch(sig, "爸爸今天打我了")

        assertEquals(1, created)
        assertEquals(listOf("g2"), sender.sent.map { it.first })
        assertEquals("g2", store.alerts.values.single().guardianId)
    }

    @Test fun mentionedOnlyGuardianLeavesNoRecipient() = runBlocking {
        val store = FakeStore().apply {
            guardians["child-1"] = listOf("g1")
            names["g1"] = "爸爸"
        }
        val sender = RecordingSender()
        val dispatcher = GuardianAlertDispatcher(store, sender, wallClock = clock)
        val sig = signal()
        store.signals[sig.id] = sig

        assertEquals(0, dispatcher.dispatch(sig, "爸爸打我"))
        assertTrue(store.alerts.isEmpty())
        assertTrue(sender.sent.isEmpty())
    }

    @Test fun mentionMatchIsCaseAndWhitespaceInsensitive() {
        assertTrue(GuardianAlertDispatcher.textMentionsGuardian("我 恨 妈 妈", "妈妈"))
        assertTrue(GuardianAlertDispatcher.textMentionsGuardian("DAD hit me", "dad"))
        assertTrue(!GuardianAlertDispatcher.textMentionsGuardian("今天天气很好", "妈妈"))
        assertTrue(!GuardianAlertDispatcher.textMentionsGuardian("妈妈", "  "))
    }

    @Test fun relationshipLabelAlsoExcludesGuardian() = runBlocking {
        val store = FakeStore().apply {
            guardians["child-1"] = listOf("g1")
            names["g1"] = "张伟"
            alertNames["g1"] = listOf("张伟", "爸爸")
        }
        val sender = RecordingSender()
        val dispatcher = GuardianAlertDispatcher(store, sender, wallClock = clock)
        val sig = signal()
        store.signals[sig.id] = sig

        assertEquals(0, dispatcher.dispatch(sig, "爸爸打我了"))
        assertTrue(store.alerts.isEmpty())
    }
}
