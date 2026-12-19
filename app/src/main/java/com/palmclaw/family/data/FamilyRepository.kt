package com.palmclaw.family.data

import com.palmclaw.family.auth.GuardianCredentialRecord
import com.palmclaw.family.auth.GuardianCredentialStore
import com.palmclaw.family.model.FamilyWallClock
import com.palmclaw.family.usage.UsageLedger
import com.palmclaw.storage.dao.FamilyDao
import com.palmclaw.storage.entities.AuditEventEntity
import com.palmclaw.storage.entities.FamilyMemberEntity
import com.palmclaw.storage.entities.FamilyStateEntity
import com.palmclaw.storage.entities.GuardianChildLinkEntity
import com.palmclaw.storage.entities.GuardianCredentialEntity
import com.palmclaw.storage.entities.UsageDailyEntity
import com.palmclaw.storage.entities.UsageExtensionEntity
import java.time.LocalDate
import java.util.UUID

class RoomGuardianCredentialStore(private val dao: FamilyDao) : GuardianCredentialStore {
    override suspend fun get(memberId: String): GuardianCredentialRecord? {
        val row = dao.getCredential(memberId) ?: return null
        return GuardianCredentialRecord(
            memberId = row.memberId,
            saltBase64 = row.saltBase64,
            pinHashBase64 = row.pinHashBase64,
            iterations = row.iterations,
            failedAttempts = row.failedAttempts,
            lockedUntilEpochMs = row.lockedUntilEpochMs,
            biometricAllowed = row.biometricAllowed
        )
    }

    override suspend fun upsert(record: GuardianCredentialRecord) {
        dao.putCredential(
            GuardianCredentialEntity(
                memberId = record.memberId,
                saltBase64 = record.saltBase64,
                pinHashBase64 = record.pinHashBase64,
                iterations = record.iterations,
                failedAttempts = record.failedAttempts,
                lockedUntilEpochMs = record.lockedUntilEpochMs,
                biometricAllowed = record.biometricAllowed
            )
        )
    }
}

class RoomUsageLedger(private val dao: FamilyDao) : UsageLedger {
    override suspend fun getUsedMs(childId: String, date: LocalDate): Long =
        dao.getUsageDaily(childId, date.toString())?.usedMs ?: 0L

    override suspend fun addUsedMs(childId: String, date: LocalDate, deltaMs: Long) {
        if (deltaMs <= 0) return
        val current = dao.getUsageDaily(childId, date.toString())?.usedMs ?: 0L
        dao.putUsageDaily(
            UsageDailyEntity(
                childId = childId,
                localDate = date.toString(),
                usedMs = current + deltaMs,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    override suspend fun listExtensionsMinutes(childId: String, date: LocalDate): Int =
        dao.getExtensionMinutes(childId, date.toString())

    override suspend fun addExtension(childId: String, date: LocalDate, minutes: Int, grantedByMemberId: String) {
        dao.putUsageExtension(
            UsageExtensionEntity(
                id = UUID.randomUUID().toString(),
                childId = childId,
                localDate = date.toString(),
                minutes = minutes,
                grantedByMemberId = grantedByMemberId,
                createdAtMs = System.currentTimeMillis()
            )
        )
    }
}

class FamilyRepository(
    private val dao: FamilyDao,
    private val wallClock: FamilyWallClock
) {
    @Volatile private var cachedModeEnabled: Boolean = false
    @Volatile private var cachedActiveChildId: String? = null

    suspend fun state(): FamilyStateEntity? = dao.getState()
    suspend fun isFamilyModeEnabled(): Boolean {
        val value = dao.getState()?.modeEnabled == true
        cachedModeEnabled = value
        return value
    }
    suspend fun members(): List<FamilyMemberEntity> = dao.getActiveMembers().also { rows ->
        cachedActiveChildId = rows.firstOrNull { it.role == "CHILD" }?.id
        cachedModeEnabled = dao.getState()?.modeEnabled == true
    }
    fun isFamilyModeEnabledCached(): Boolean = cachedModeEnabled
    fun activeChildIdCached(): String? = cachedActiveChildId
    suspend fun refreshCache() { members() }
    suspend fun member(memberId: String): FamilyMemberEntity? = dao.getMember(memberId)

    suspend fun setFamilyModeEnabled(enabled: Boolean, ownerGuardianId: String? = null): FamilyStateEntity {
        val next = FamilyStateEntity(
            id = 0,
            modeEnabled = enabled,
            ownerGuardianId = ownerGuardianId ?: dao.getState()?.ownerGuardianId,
            createdAtMs = dao.getState()?.createdAtMs ?: wallClock.nowEpochMs()
        )
        dao.putState(next)
        cachedModeEnabled = enabled
        return next
    }

    suspend fun addMember(
        role: String,
        displayName: String,
        ageBand: String? = null,
        relationshipLabel: String? = null
    ): FamilyMemberEntity {
        val member = FamilyMemberEntity(
            id = UUID.randomUUID().toString(),
            role = role,
            displayName = displayName,
            ageBand = ageBand,
            active = true,
            createdAtMs = wallClock.nowEpochMs(),
            relationshipLabel = relationshipLabel
        )
        dao.putMember(member)
        return member
    }

    suspend fun linkGuardianChild(guardianId: String, childId: String) {
        dao.putLink(GuardianChildLinkEntity(guardianId, childId, wallClock.nowEpochMs()))
    }
    suspend fun setMemberActive(memberId: String, active: Boolean): Boolean {
        val member = dao.getMember(memberId) ?: return false
        dao.putMember(member.copy(active = active))
        return true
    }

    suspend fun ensureChildSession(child: FamilyMemberEntity): String {
        val id = FamilySessionIds.forChild(child.id)
        dao.insertOwnedSession(id, "与${child.displayName}的对话", wallClock.nowEpochMs(), child.id)
        return id
    }

    suspend fun log(
        actorMemberId: String?,
        actionCode: String,
        outcome: String,
        targetType: String? = null,
        targetId: String? = null,
        reasonCode: String? = null,
        metadataJson: String? = null
    ) {
        dao.putAudit(
            AuditEventEntity(
                atMs = wallClock.nowEpochMs(),
                actorMemberId = actorMemberId,
                actionCode = actionCode,
                targetType = targetType,
                targetId = targetId,
                outcome = outcome,
                reasonCode = reasonCode,
                metadataJson = metadataJson
            )
        )
    }
}

object FamilySessionIds {
    fun forChild(childId: String): String = "child:$childId:main"
}
