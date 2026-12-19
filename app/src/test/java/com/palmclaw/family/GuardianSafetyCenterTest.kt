package com.palmclaw.family

import com.palmclaw.family.auth.GuardianAuthManager
import com.palmclaw.family.auth.GuardianUnlockResult
import com.palmclaw.family.auth.InMemoryGuardianCredentialStore
import com.palmclaw.family.auth.SettingsCommandHandler
import com.palmclaw.family.model.FamilyElapsedClock
import com.palmclaw.family.model.FamilyWallClock
import com.palmclaw.family.model.TurnAuthority
import com.palmclaw.family.policy.DefaultCapabilityPolicy
import com.palmclaw.family.safety.GuardianAlertDestinationService
import com.palmclaw.family.safety.GuardianAlertMessage
import com.palmclaw.family.safety.GuardianAlertSecretStore
import com.palmclaw.family.safety.GuardianDestinationSender
import com.palmclaw.family.safety.GuardianSafetyCenter
import com.palmclaw.family.safety.GuardianSafetyCenterStore
import com.palmclaw.storage.entities.AuditEventEntity
import com.palmclaw.storage.entities.GuardianAlertDestinationEntity
import com.palmclaw.storage.entities.GuardianAlertEntity
import com.palmclaw.storage.entities.SafetySignalEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardianSafetyCenterTest {
    private class FakeCenterStore : GuardianSafetyCenterStore {
        val signals = mutableListOf<SafetySignalEntity>()
        val alerts = mutableListOf<GuardianAlertEntity>()
        val destinations = mutableListOf<GuardianAlertDestinationEntity>()
        val audits = mutableListOf<AuditEventEntity>()

        override suspend fun getSafetySignalsForChild(childId: String, limit: Int): List<SafetySignalEntity> =
            signals.filter { it.childId == childId }.sortedByDescending { it.createdAtMs }.take(limit)
        override suspend fun getAlertsForSignal(signalId: String): List<GuardianAlertEntity> =
            alerts.filter { it.signalId == signalId }
        override suspend fun getSafetySignal(id: String): SafetySignalEntity? = signals.firstOrNull { it.id == id }
        override suspend fun setSafetySignalStatus(id: String, status: String) {
            val i = signals.indexOfFirst { it.id == id }
            if (i >= 0) signals[i] = signals[i].copy(status = status)
        }
        override suspend fun acknowledgeAlertsForSignal(signalId: String, atMs: Long) {
            alerts.replaceAll { if (it.signalId == signalId) it.copy(acknowledgedAtMs = atMs) else it }
        }
        override suspend fun putAudit(event: AuditEventEntity) { audits += event }
        override suspend fun getAlertDestinationsForGuardian(guardianId: String) =
            destinations.filter { it.guardianId == guardianId }
        override suspend fun getAlertDestination(id: String) = destinations.firstOrNull { it.id == id }
        override suspend fun putAlertDestination(destination: GuardianAlertDestinationEntity) {
            val i = destinations.indexOfFirst { it.id == destination.id }
            if (i >= 0) destinations[i] = destination else destinations += destination
        }
        override suspend fun deleteAlertDestination(id: String) { destinations.removeAll { it.id == id } }
    }

    private class FakeSecretStore : GuardianAlertSecretStore {
        val values = mutableMapOf<String, String>()
        override fun get(secretRef: String): String? = values[secretRef]
        override fun put(secretRef: String, value: String?) {
            if (value == null) values.remove(secretRef) else values[secretRef] = value
        }
        override fun remove(secretRef: String) { values.remove(secretRef) }
    }

    private class FakeDestinationSender : GuardianDestinationSender {
        var accepts = true
        var probes = 0
        override suspend fun send(destination: GuardianAlertDestinationEntity, message: GuardianAlertMessage): Boolean = accepts
        override suspend fun sendVerification(destination: GuardianAlertDestinationEntity): Boolean {
            probes++
            return accepts
        }
    }

    private class Fixture {
        val elapsed = FamilyElapsedClock { 0L }
        val auth = GuardianAuthManager(InMemoryGuardianCredentialStore(), elapsed, FamilyWallClock { 0L })
        val handler = SettingsCommandHandler(auth, DefaultCapabilityPolicy(elapsed))
        val store = FakeCenterStore()
        val secrets = FakeSecretStore()
        lateinit var authority: TurnAuthority

        suspend fun setUp() {
            auth.setPin("g1", "123456")
            val result = auth.unlock("g1", "123456") as GuardianUnlockResult.Success
            authority = TurnAuthority.localGuardian("g1", result.grant)
        }
    }

    private fun signal(id: String = "s1") = SafetySignalEntity(
        id = id, childId = "c1", sessionId = "sess", messageId = 1, category = "SELF_HARM",
        severity = "HIGH", confidence = 0.9, evidenceQuote = "证据", detector = "lexicon-v1",
        detectorVersion = "v1", dedupeKey = "k", status = "OPEN", createdAtMs = 1000L
    )

    @Test fun acknowledgeUpdatesSignalAlertsAndAudit() = runBlocking {
        val f = Fixture()
        f.setUp()
        f.store.signals += signal()
        f.store.alerts += GuardianAlertEntity(id = "a1", signalId = "s1", guardianId = "g1", status = "DELIVERED")
        val center = GuardianSafetyCenter(f.store, f.handler, FamilyWallClock { 55L })

        center.acknowledge(f.authority, "s1")

        assertEquals("ACKNOWLEDGED", f.store.signals.single().status)
        assertEquals(55L, f.store.alerts.single().acknowledgedAtMs)
        assertEquals("safety.acknowledge", f.store.audits.single().actionCode)
    }

    @Test fun listSignalsReturnsViewsWithAlerts() = runBlocking {
        val f = Fixture()
        f.setUp()
        f.store.signals += signal()
        f.store.alerts += GuardianAlertEntity(id = "a1", signalId = "s1", guardianId = "g1", status = "DELIVERED")
        val center = GuardianSafetyCenter(f.store, f.handler, FamilyWallClock { 0L })

        val views = center.listSignals(f.authority, "c1")

        assertEquals(1, views.size)
        assertEquals("s1", views.single().signal.id)
        assertEquals(1, views.single().alerts.size)
    }

    @Test fun childCannotReadOrAcknowledge() = runBlocking {
        val f = Fixture()
        f.setUp()
        val center = GuardianSafetyCenter(f.store, f.handler, FamilyWallClock { 0L })
        val child = TurnAuthority.localChild("c1")

        assertTrue(runCatching { center.listSignals(child, "c1") }.isFailure)
        assertTrue(runCatching { center.acknowledge(child, "s1") }.isFailure)
    }

    @Test fun destinationServiceStoresTelegramTokenOutOfRoom() = runBlocking {
        val f = Fixture()
        f.setUp()
        val service = GuardianAlertDestinationService(f.store, f.handler, f.secrets)

        val created = service.addTelegram(f.authority, "12345", "secret-token")

        assertEquals("TELEGRAM", created.kind)
        assertNotNull(created.secretRef)
        assertEquals("secret-token", f.secrets.get(created.secretRef!!))
        assertEquals(listOf(created.id), service.list(f.authority).map { it.id })

        service.setEnabled(f.authority, created.id, false)
        assertEquals(false, f.store.destinations.single().enabled)

        service.remove(f.authority, created.id)
        assertTrue(f.store.destinations.isEmpty())
        assertNull(f.secrets.get(created.secretRef!!))
    }

    @Test fun verifyStampsVerifiedAtOnlyWhenProbeSucceeds() = runBlocking {
        val f = Fixture()
        f.setUp()
        val sender = FakeDestinationSender()
        val service = GuardianAlertDestinationService(f.store, f.handler, f.secrets, sender, FamilyWallClock { 777L })
        val created = service.addWebhook(f.authority, "https://example.test/hook")

        assertTrue(service.verify(f.authority, created.id))
        assertEquals(777L, f.store.destinations.single().verifiedAtMs)
        assertEquals(1, sender.probes)

        sender.accepts = false
        assertTrue(!service.verify(f.authority, created.id))
        assertEquals(777L, f.store.destinations.single().verifiedAtMs)
    }

    @Test fun destinationServiceRejectsNonHttpsWebhook() = runBlocking {
        val f = Fixture()
        f.setUp()
        val service = GuardianAlertDestinationService(f.store, f.handler, f.secrets)

        assertTrue(runCatching { service.addWebhook(f.authority, "http://example.test/hook") }.isFailure)
        assertTrue(f.store.destinations.isEmpty())
    }
}