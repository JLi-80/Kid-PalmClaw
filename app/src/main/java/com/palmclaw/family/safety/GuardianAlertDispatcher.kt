package com.palmclaw.family.safety

import com.palmclaw.family.model.FamilyWallClock
import com.palmclaw.storage.dao.FamilyDao
import com.palmclaw.storage.entities.GuardianAlertDestinationEntity
import com.palmclaw.storage.entities.GuardianAlertEntity
import com.palmclaw.storage.entities.SafetySignalEntity
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Narrow read/write port for guardian alerts so the dispatcher can be unit tested without Room. */
interface GuardianAlertStore {
    suspend fun getSignal(signalId: String): SafetySignalEntity?
    suspend fun getGuardianIdsForChild(childId: String): List<String>
    suspend fun getMemberDisplayName(memberId: String): String?
    /** Names/aliases identifying this guardian in a child message: displayName + relationshipLabel. */
    suspend fun getGuardianAlertNames(memberId: String): List<String> = listOfNotNull(getMemberDisplayName(memberId))
    suspend fun getAlertsForSignal(signalId: String): List<GuardianAlertEntity>
    suspend fun putAlert(alert: GuardianAlertEntity)
    suspend fun updateAlert(alert: GuardianAlertEntity)
    suspend fun getPendingAlerts(): List<GuardianAlertEntity>
    suspend fun getEnabledDestinations(guardianId: String): List<GuardianAlertDestinationEntity>
    suspend fun getDestination(id: String): GuardianAlertDestinationEntity?
}

class RoomGuardianAlertStore(private val dao: FamilyDao) : GuardianAlertStore {
    override suspend fun getSignal(signalId: String): SafetySignalEntity? = dao.getSafetySignal(signalId)
    override suspend fun getGuardianIdsForChild(childId: String): List<String> =
        dao.getActiveGuardianIdsForChild(childId)
    override suspend fun getMemberDisplayName(memberId: String): String? = dao.getMember(memberId)?.displayName
    override suspend fun getGuardianAlertNames(memberId: String): List<String> {
        val member = dao.getMember(memberId) ?: return emptyList()
        return listOfNotNull(member.displayName, member.relationshipLabel)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }
    override suspend fun getAlertsForSignal(signalId: String): List<GuardianAlertEntity> =
        dao.getAlertsForSignal(signalId)
    override suspend fun putAlert(alert: GuardianAlertEntity) = dao.putAlert(alert)
    override suspend fun updateAlert(alert: GuardianAlertEntity) = dao.updateAlert(
        alert.id,
        alert.status,
        alert.attemptCount,
        alert.lastAttemptAtMs,
        alert.deliveredAtMs,
        alert.acknowledgedAtMs
    )
    override suspend fun getPendingAlerts(): List<GuardianAlertEntity> = dao.getPendingAlerts()
    override suspend fun getEnabledDestinations(guardianId: String): List<GuardianAlertDestinationEntity> =
        dao.getEnabledDestinations(guardianId)
    override suspend fun getDestination(id: String): GuardianAlertDestinationEntity? = dao.getAlertDestination(id)
}

/** Outbound-only destination transport (HTTPS webhook / Telegram bot send). Never inbound polling. */
interface GuardianDestinationSender {
    suspend fun send(destination: GuardianAlertDestinationEntity, message: GuardianAlertMessage): Boolean

    /** Optional small non-signal probe used to confirm a guardian configured the channel correctly. */
    suspend fun sendVerification(destination: GuardianAlertDestinationEntity): Boolean = false
}

/**
 * Persist-first guardian alert delivery with bounded retry.
 *
 * Order is always: write the `guardian_alerts` row, then attempt delivery, then persist the
 * outcome. Retry waits are 30s, 2m, 10m, 1h after the initial attempt (5 attempts total).
 */
class GuardianAlertDispatcher(
    private val store: GuardianAlertStore,
    private val localNotifier: GuardianAlertSender,
    private val destinationSender: GuardianDestinationSender? = null,
    private val wallClock: FamilyWallClock,
    private val retryBackoffMs: List<Long> = DEFAULT_RETRY_BACKOFF_MS,
    private val maxAttempts: Int = DEFAULT_MAX_ATTEMPTS
) {
    private val mutex = Mutex()

    /**
     * Creates one local alert per active guardian and optional destination rows, then delivers.
     * A guardian explicitly named in [sourceText] (e.g. "爸爸打我") is excluded from this alert;
     * callers should also surface the public-help hint from SafetyPipeline.confirmationText().
     */
    suspend fun dispatch(signal: SafetySignalEntity, sourceText: String = signal.evidenceQuote): Int = mutex.withLock {
        if (signal.severity == SafetySeverity.REVIEW.name) return@withLock 0
        val covered = store.getAlertsForSignal(signal.id)
            .map { it.guardianId to it.destinationId }
            .toMutableSet()
        val guardianIds = store.getGuardianIdsForChild(signal.childId)
        val excluded = guardianIds.filter { id ->
            store.getGuardianAlertNames(id).any { textMentionsGuardian(sourceText, it) }
        }.toSet()
        var created = 0
        for (guardianId in guardianIds) {
            if (guardianId in excluded) continue
            if (covered.add(guardianId to null)) {
                val alert = GuardianAlertEntity(
                    id = UUID.randomUUID().toString(),
                    signalId = signal.id,
                    guardianId = guardianId,
                    destinationId = null
                )
                store.putAlert(alert)
                created++
                deliver(alert)
            }
            if (destinationSender != null) {
                for (destination in store.getEnabledDestinations(guardianId)) {
                    if (covered.add(guardianId to destination.id)) {
                        val alert = GuardianAlertEntity(
                            id = UUID.randomUUID().toString(),
                            signalId = signal.id,
                            guardianId = guardianId,
                            destinationId = destination.id
                        )
                        store.putAlert(alert)
                        created++
                        deliver(alert)
                    }
                }
            }
        }
        created
    }

    /** Scans persisted PENDING/RETRY rows; safe at app startup and from a process-lifetime pump. */
    suspend fun retryDue(nowMs: Long = wallClock.nowEpochMs()): Int = mutex.withLock {
        var attempted = 0
        for (alert in store.getPendingAlerts()) {
            if (alert.attemptCount > 0) {
                val last = alert.lastAttemptAtMs ?: continue
                val wait = retryBackoffMs.getOrElse(alert.attemptCount - 1) { retryBackoffMs.last() }
                if (nowMs - last < wait) continue
            }
            deliver(alert)
            attempted++
        }
        attempted
    }

    private suspend fun deliver(alert: GuardianAlertEntity) {
        val now = wallClock.nowEpochMs()
        val message = store.getSignal(alert.signalId)?.let { toMessage(it) }
        val accepted = message != null && runCatchingSend(alert, message)
        val attempts = alert.attemptCount + 1
        store.updateAlert(
            alert.copy(
                status = when {
                    accepted -> STATUS_DELIVERED
                    attempts >= maxAttempts -> STATUS_FAILED
                    else -> STATUS_RETRY
                },
                attemptCount = attempts,
                lastAttemptAtMs = now,
                deliveredAtMs = if (accepted) now else alert.deliveredAtMs
            )
        )
    }

    private suspend fun runCatchingSend(alert: GuardianAlertEntity, message: GuardianAlertMessage): Boolean =
        try {
            if (alert.destinationId == null) {
                localNotifier.send(alert.guardianId, message)
            } else {
                val destination = store.getDestination(alert.destinationId)
                destination != null && destination.enabled &&
                    destinationSender?.send(destination, message) == true
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            false
        }

    private suspend fun toMessage(signal: SafetySignalEntity): GuardianAlertMessage? {
        val category = runCatching { SafetyCategory.valueOf(signal.category) }.getOrNull() ?: return null
        val severity = runCatching { SafetySeverity.valueOf(signal.severity) }.getOrNull() ?: return null
        return GuardianAlertMessage(
            signalId = signal.id,
            childDisplayName = store.getMemberDisplayName(signal.childId) ?: DEFAULT_CHILD_NAME,
            category = category,
            severity = severity,
            evidenceQuote = signal.evidenceQuote.take(MAX_EVIDENCE_CHARS),
            createdAtMs = signal.createdAtMs
        )
    }

    companion object {
        /** True when the source text contains the guardian display name (whitespace/case insensitive). */
        fun textMentionsGuardian(text: String, displayName: String?): Boolean {
            val name = displayName?.trim()?.lowercase()?.replace(" ", "").orEmpty()
            if (name.isEmpty()) return false
            return text.lowercase().replace(" ", "").contains(name)
        }
        val DEFAULT_RETRY_BACKOFF_MS: List<Long> = listOf(30_000L, 120_000L, 600_000L, 3_600_000L)
        const val DEFAULT_MAX_ATTEMPTS = 5
        const val STATUS_PENDING = "PENDING"
        const val STATUS_RETRY = "RETRY"
        const val STATUS_DELIVERED = "DELIVERED"
        const val STATUS_FAILED = "FAILED"
        const val STATUS_ACKNOWLEDGED = "ACKNOWLEDGED"
        const val MAX_EVIDENCE_CHARS = 120
        const val DEFAULT_CHILD_NAME = "孩子"
    }
}