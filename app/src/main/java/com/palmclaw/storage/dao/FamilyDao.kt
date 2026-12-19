package com.palmclaw.storage.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.palmclaw.storage.entities.AuditEventEntity
import com.palmclaw.storage.entities.FamilyMemberEntity
import com.palmclaw.storage.entities.FamilyStateEntity
import com.palmclaw.storage.entities.GuardianAlertDestinationEntity
import com.palmclaw.storage.entities.GuardianAlertEntity
import com.palmclaw.storage.entities.GuardianChildLinkEntity
import com.palmclaw.storage.entities.GuardianCredentialEntity
import com.palmclaw.storage.entities.SafetySignalEntity
import com.palmclaw.storage.entities.UsageDailyEntity
import com.palmclaw.storage.entities.UsageExtensionEntity
import com.palmclaw.storage.entities.UsagePolicyEntity
import com.palmclaw.storage.entities.VoiceProfileEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FamilyDao {
    @Query("SELECT * FROM family_state WHERE id = 0 LIMIT 1")
    suspend fun getState(): FamilyStateEntity?

    @Query("INSERT OR IGNORE INTO sessions (id, title, createdAt, updatedAt, ownerMemberId) VALUES (:id, :title, :now, :now, :ownerMemberId)")
    suspend fun insertOwnedSession(id: String, title: String, now: Long, ownerMemberId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putState(state: FamilyStateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putMember(member: FamilyMemberEntity)

    @Query("SELECT * FROM family_members WHERE id = :memberId LIMIT 1")
    suspend fun getMember(memberId: String): FamilyMemberEntity?

    @Query("SELECT * FROM family_members WHERE active = 1 ORDER BY createdAtMs ASC")
    suspend fun getActiveMembers(): List<FamilyMemberEntity>

    @Query("SELECT * FROM family_members WHERE active = 1 ORDER BY createdAtMs ASC")
    fun observeActiveMembers(): Flow<List<FamilyMemberEntity>>

    @Query("SELECT * FROM guardian_child_links WHERE guardianId = :guardianId")
    suspend fun getChildrenOf(guardianId: String): List<GuardianChildLinkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putLink(link: GuardianChildLinkEntity)

    @Query("SELECT * FROM guardian_credentials WHERE memberId = :memberId LIMIT 1")
    suspend fun getCredential(memberId: String): GuardianCredentialEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putCredential(credential: GuardianCredentialEntity)

    @Query("SELECT * FROM usage_policies WHERE childId = :childId LIMIT 1")
    suspend fun getUsagePolicy(childId: String): UsagePolicyEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putUsagePolicy(policy: UsagePolicyEntity)

    @Query("SELECT * FROM usage_daily WHERE childId = :childId AND localDate = :date LIMIT 1")
    suspend fun getUsageDaily(childId: String, date: String): UsageDailyEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putUsageDaily(entry: UsageDailyEntity)

    @Query("SELECT COALESCE(SUM(minutes), 0) FROM usage_extensions WHERE childId = :childId AND localDate = :date")
    suspend fun getExtensionMinutes(childId: String, date: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putUsageExtension(extension: UsageExtensionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSafetySignal(signal: SafetySignalEntity)

    @Query("SELECT * FROM safety_signals WHERE sessionId = :sessionId ORDER BY createdAtMs DESC LIMIT :limit")
    suspend fun getSafetySignals(sessionId: String, limit: Int = 50): List<SafetySignalEntity>
    @Query("SELECT * FROM safety_signals WHERE childId = :childId ORDER BY createdAtMs DESC LIMIT :limit")
    suspend fun getSafetySignalsForChild(childId: String, limit: Int = 50): List<SafetySignalEntity>

    @Query("SELECT * FROM safety_signals WHERE dedupeKey = :dedupeKey ORDER BY createdAtMs DESC LIMIT 1")
    suspend fun findSafetySignalByDedupe(dedupeKey: String): SafetySignalEntity?

    @Query("SELECT * FROM safety_signals WHERE id = :id LIMIT 1")
    suspend fun getSafetySignal(id: String): SafetySignalEntity?

    @Query("SELECT * FROM guardian_alerts WHERE signalId = :signalId")
    suspend fun getAlertsForSignal(signalId: String): List<GuardianAlertEntity>

    @Query("SELECT l.guardianId FROM guardian_child_links l INNER JOIN family_members m ON m.id = l.guardianId WHERE l.childId = :childId AND m.active = 1 AND m.role IN ('GUARDIAN', 'OWNER_GUARDIAN')")
    suspend fun getActiveGuardianIdsForChild(childId: String): List<String>

    @Query("SELECT * FROM guardian_alert_destinations WHERE id = :id LIMIT 1")
    suspend fun getAlertDestination(id: String): GuardianAlertDestinationEntity?

    @Query("SELECT * FROM guardian_alerts WHERE guardianId = :guardianId ORDER BY COALESCE(lastAttemptAtMs, 0) DESC, id ASC LIMIT :limit")
    suspend fun getAlertsForGuardian(guardianId: String, limit: Int = 100): List<GuardianAlertEntity>

    @Query("UPDATE guardian_alerts SET status = 'ACKNOWLEDGED', acknowledgedAtMs = :atMs WHERE id = :id")
    suspend fun acknowledgeAlert(id: String, atMs: Long)

    @Query("UPDATE safety_signals SET status = :status WHERE id = :id")
    suspend fun setSafetySignalStatus(id: String, status: String)
    @Query("UPDATE guardian_alerts SET acknowledgedAtMs = :atMs WHERE signalId = :signalId")
    suspend fun acknowledgeAlertsForSignal(signalId: String, atMs: Long)

    @Query("SELECT * FROM guardian_alert_destinations WHERE guardianId = :guardianId ORDER BY id ASC")
    suspend fun getAlertDestinationsForGuardian(guardianId: String): List<GuardianAlertDestinationEntity>

    @Query("DELETE FROM guardian_alert_destinations WHERE id = :id")
    suspend fun deleteAlertDestination(id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putAlertDestination(destination: GuardianAlertDestinationEntity)

    @Query("SELECT * FROM guardian_alert_destinations WHERE guardianId = :guardianId AND enabled = 1")
    suspend fun getEnabledDestinations(guardianId: String): List<GuardianAlertDestinationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putAlert(alert: GuardianAlertEntity)

    @Query("SELECT * FROM guardian_alerts WHERE status = 'PENDING' OR status = 'RETRY' ORDER BY attemptCount ASC")
    suspend fun getPendingAlerts(): List<GuardianAlertEntity>

    @Query("UPDATE guardian_alerts SET status = :status, attemptCount = :attemptCount, lastAttemptAtMs = :lastAttemptAtMs, deliveredAtMs = :deliveredAtMs, acknowledgedAtMs = :acknowledgedAtMs WHERE id = :id")
    suspend fun updateAlert(id: String, status: String, attemptCount: Int, lastAttemptAtMs: Long?, deliveredAtMs: Long?, acknowledgedAtMs: Long?)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putVoiceProfile(profile: VoiceProfileEntity)

    @Query("SELECT * FROM voice_profiles WHERE memberId = :memberId LIMIT 1")
    suspend fun getVoiceProfile(memberId: String): VoiceProfileEntity?
    @Query("SELECT * FROM voice_profiles")
    suspend fun getAllVoiceProfiles(): List<VoiceProfileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putAudit(event: AuditEventEntity)

    @Query("SELECT * FROM audit_events ORDER BY atMs DESC LIMIT :limit")
    suspend fun getRecentAudit(limit: Int = 200): List<AuditEventEntity>
}