package com.palmclaw.family.safety

import com.palmclaw.family.auth.CapabilityDeniedException
import com.palmclaw.family.auth.SettingsCommandHandler
import com.palmclaw.family.model.AuthorizationDecision
import com.palmclaw.family.model.Capability
import com.palmclaw.family.model.FamilyWallClock
import com.palmclaw.family.model.TurnAuthority
import com.palmclaw.storage.dao.FamilyDao
import com.palmclaw.storage.entities.AuditEventEntity
import com.palmclaw.storage.entities.GuardianAlertDestinationEntity
import com.palmclaw.storage.entities.GuardianAlertEntity
import com.palmclaw.storage.entities.SafetySignalEntity
import java.util.UUID

data class SafetySignalView(
    val signal: SafetySignalEntity,
    val alerts: List<GuardianAlertEntity>
)

/** Narrow persistence port for the guardian safety center (unit-testable without Room). */
interface GuardianSafetyCenterStore {
    suspend fun getSafetySignalsForChild(childId: String, limit: Int): List<SafetySignalEntity>
    suspend fun getAlertsForSignal(signalId: String): List<GuardianAlertEntity>
    suspend fun getSafetySignal(id: String): SafetySignalEntity?
    suspend fun setSafetySignalStatus(id: String, status: String)
    suspend fun acknowledgeAlertsForSignal(signalId: String, atMs: Long)
    suspend fun putAudit(event: AuditEventEntity)
    suspend fun getAlertDestinationsForGuardian(guardianId: String): List<GuardianAlertDestinationEntity>
    suspend fun getAlertDestination(id: String): GuardianAlertDestinationEntity?
    suspend fun putAlertDestination(destination: GuardianAlertDestinationEntity)
    suspend fun deleteAlertDestination(id: String)
}

class RoomGuardianSafetyCenterStore(private val dao: FamilyDao) : GuardianSafetyCenterStore {
    override suspend fun getSafetySignalsForChild(childId: String, limit: Int): List<SafetySignalEntity> =
        dao.getSafetySignalsForChild(childId, limit)
    override suspend fun getAlertsForSignal(signalId: String): List<GuardianAlertEntity> =
        dao.getAlertsForSignal(signalId)
    override suspend fun getSafetySignal(id: String): SafetySignalEntity? = dao.getSafetySignal(id)
    override suspend fun setSafetySignalStatus(id: String, status: String) = dao.setSafetySignalStatus(id, status)
    override suspend fun acknowledgeAlertsForSignal(signalId: String, atMs: Long) =
        dao.acknowledgeAlertsForSignal(signalId, atMs)
    override suspend fun putAudit(event: AuditEventEntity) = dao.putAudit(event)
    override suspend fun getAlertDestinationsForGuardian(guardianId: String): List<GuardianAlertDestinationEntity> =
        dao.getAlertDestinationsForGuardian(guardianId)
    override suspend fun getAlertDestination(id: String): GuardianAlertDestinationEntity? =
        dao.getAlertDestination(id)
    override suspend fun putAlertDestination(destination: GuardianAlertDestinationEntity) =
        dao.putAlertDestination(destination)
    override suspend fun deleteAlertDestination(id: String) = dao.deleteAlertDestination(id)
}

/** Guardian-center read/acknowledge surface for safety signals. All calls require an unlocked grant. */
class GuardianSafetyCenter(
    private val store: GuardianSafetyCenterStore,
    private val commandHandler: SettingsCommandHandler,
    private val wallClock: FamilyWallClock
) {
    suspend fun listSignals(authority: TurnAuthority, childId: String): List<SafetySignalView> {
        requireRead(authority)
        return store.getSafetySignalsForChild(childId, DEFAULT_LIMIT).map { signal ->
            SafetySignalView(signal = signal, alerts = store.getAlertsForSignal(signal.id))
        }
    }

    suspend fun acknowledge(authority: TurnAuthority, signalId: String) {
        commandHandler.run(authority) {
            val signal = store.getSafetySignal(signalId) ?: return@run
            val at = wallClock.nowEpochMs()
            store.setSafetySignalStatus(signalId, "ACKNOWLEDGED")
            store.acknowledgeAlertsForSignal(signalId, at)
            store.putAudit(
                AuditEventEntity(
                    atMs = at,
                    actorMemberId = authority.actor.memberId,
                    actionCode = "safety.acknowledge",
                    targetType = "safety_signal",
                    targetId = signalId,
                    outcome = "SUCCEEDED",
                    reasonCode = signal.severity
                )
            )
        }
    }

    private fun requireRead(authority: TurnAuthority) {
        val decision = commandHandler.check(authority, Capability.GUARDIAN_CENTER_READ)
        if (decision is AuthorizationDecision.Deny) throw CapabilityDeniedException(decision.code)
    }

    companion object {
        const val DEFAULT_LIMIT = 50
    }
}

/** Guardian-center management of outbound alert destinations. Secrets go to secure storage only. */
class GuardianAlertDestinationService(
    private val store: GuardianSafetyCenterStore,
    private val commandHandler: SettingsCommandHandler,
    private val secretStore: GuardianAlertSecretStore,
    private val destinationSender: GuardianDestinationSender? = null,
    private val wallClock: FamilyWallClock = FamilyWallClock { 0L }
) {
    suspend fun list(authority: TurnAuthority): List<GuardianAlertDestinationEntity> {
        requireRead(authority)
        return store.getAlertDestinationsForGuardian(authority.actor.memberId)
    }

    suspend fun addWebhook(authority: TurnAuthority, endpoint: String): GuardianAlertDestinationEntity =
        commandHandler.run(authority) {
            val url = endpoint.trim()
            require(url.startsWith("https://", ignoreCase = true)) { "Webhook 地址必须是 HTTPS" }
            val entity = GuardianAlertDestinationEntity(
                id = UUID.randomUUID().toString(),
                guardianId = authority.actor.memberId,
                kind = HttpGuardianDestinationSender.KIND_WEBHOOK,
                endpoint = url,
                secretRef = null,
                enabled = true
            )
            store.putAlertDestination(entity)
            entity
        }

    suspend fun addTelegram(
        authority: TurnAuthority,
        chatId: String,
        botToken: String
    ): GuardianAlertDestinationEntity = commandHandler.run(authority) {
        val chat = chatId.trim()
        val token = botToken.trim()
        require(chat.isNotEmpty()) { "Telegram chat id 不能为空" }
        require(token.isNotEmpty()) { "Telegram bot token 不能为空" }
        val id = UUID.randomUUID().toString()
        val secretRef = "$SECRET_REF_PREFIX$id"
        secretStore.put(secretRef, token)
        val entity = GuardianAlertDestinationEntity(
            id = id,
            guardianId = authority.actor.memberId,
            kind = HttpGuardianDestinationSender.KIND_TELEGRAM,
            endpoint = chat,
            secretRef = secretRef,
            enabled = true
        )
        store.putAlertDestination(entity)
        entity
    }

    suspend fun setEnabled(authority: TurnAuthority, id: String, enabled: Boolean) {
        commandHandler.run(authority) {
            val current = store.getAlertDestination(id) ?: return@run
            require(current.guardianId == authority.actor.memberId) { "destination not owned" }
            store.putAlertDestination(current.copy(enabled = enabled))
        }
    }

    suspend fun remove(authority: TurnAuthority, id: String) {
        commandHandler.run(authority) {
            val current = store.getAlertDestination(id) ?: return@run
            require(current.guardianId == authority.actor.memberId) { "destination not owned" }
            store.deleteAlertDestination(id)
            current.secretRef?.let(secretStore::remove)
        }
    }

    suspend fun verify(authority: TurnAuthority, id: String): Boolean {
        val destination = commandHandler.run<GuardianAlertDestinationEntity?>(authority) {
            val current = store.getAlertDestination(id) ?: return@run null
            require(current.guardianId == authority.actor.memberId) { "destination not owned" }
            current
        } ?: return false
        val sender = destinationSender ?: return false
        val ok = sender.sendVerification(destination)
        if (ok) {
            store.putAlertDestination(destination.copy(verifiedAtMs = wallClock.nowEpochMs()))
        }
        return ok
    }

    private fun requireRead(authority: TurnAuthority) {
        val decision = commandHandler.check(authority, Capability.GUARDIAN_CENTER_READ)
        if (decision is AuthorizationDecision.Deny) throw CapabilityDeniedException(decision.code)
    }

    companion object {
        const val SECRET_REF_PREFIX = "guardian_alert_destination_"
    }
}