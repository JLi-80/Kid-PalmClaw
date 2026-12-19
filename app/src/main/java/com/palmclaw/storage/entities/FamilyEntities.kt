package com.palmclaw.storage.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "family_state")
data class FamilyStateEntity(
    @PrimaryKey val id: Int = 0,
    val modeEnabled: Boolean = false,
    val ownerGuardianId: String? = null,
    val createdAtMs: Long = 0L
)

@Entity(tableName = "family_members")
data class FamilyMemberEntity(
    @PrimaryKey val id: String,
    val role: String,
    val displayName: String,
    val ageBand: String? = null,
    val active: Boolean = true,
    val createdAtMs: Long,
    /** What the child calls this member (e.g. 爸爸 / 妈妈). Used only to match safety alert text. */
    val relationshipLabel: String? = null
)

@Entity(tableName = "guardian_child_links", primaryKeys = ["guardianId", "childId"])
data class GuardianChildLinkEntity(
    val guardianId: String,
    val childId: String,
    val createdAtMs: Long
)

@Entity(tableName = "guardian_credentials")
data class GuardianCredentialEntity(
    @PrimaryKey val memberId: String,
    val saltBase64: String,
    val pinHashBase64: String,
    val iterations: Int,
    val failedAttempts: Int = 0,
    val lockedUntilEpochMs: Long = 0L,
    val biometricAllowed: Boolean = false
)

@Entity(tableName = "usage_policies")
data class UsagePolicyEntity(
    @PrimaryKey val childId: String,
    val enabled: Boolean,
    val dailyMinutes: Int,
    val allowedWindowsJson: String = "[]",
    val updatedAtMs: Long
)

@Entity(tableName = "usage_daily", primaryKeys = ["childId", "localDate"])
data class UsageDailyEntity(
    val childId: String,
    val localDate: String,
    val usedMs: Long,
    val updatedAtMs: Long
)

@Entity(tableName = "usage_extensions")
data class UsageExtensionEntity(
    @PrimaryKey val id: String,
    val childId: String,
    val localDate: String,
    val minutes: Int,
    val grantedByMemberId: String,
    val createdAtMs: Long
)

@Entity(tableName = "safety_signals")
data class SafetySignalEntity(
    @PrimaryKey val id: String,
    val childId: String,
    val sessionId: String,
    val messageId: Long? = null,
    val category: String,
    val severity: String,
    val confidence: Double,
    val evidenceQuote: String,
    val detector: String,
    val detectorVersion: String,
    val dedupeKey: String,
    val status: String = "OPEN",
    val createdAtMs: Long
)

@Entity(tableName = "guardian_alert_destinations")
data class GuardianAlertDestinationEntity(
    @PrimaryKey val id: String,
    val guardianId: String,
    val kind: String,
    val endpoint: String,
    val secretRef: String? = null,
    val enabled: Boolean = true,
    val verifiedAtMs: Long? = null
)

@Entity(tableName = "guardian_alerts")
data class GuardianAlertEntity(
    @PrimaryKey val id: String,
    val signalId: String,
    val guardianId: String,
    val destinationId: String? = null,
    val status: String = "PENDING",
    val attemptCount: Int = 0,
    val lastAttemptAtMs: Long? = null,
    val deliveredAtMs: Long? = null,
    val acknowledgedAtMs: Long? = null
)

@Entity(tableName = "voice_profiles")
data class VoiceProfileEntity(
    @PrimaryKey val memberId: String,
    val modelId: String,
    val modelVersion: String,
    val embeddingCiphertext: ByteArray,
    val threshold: Float,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Entity(tableName = "audit_events")
data class AuditEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val atMs: Long,
    val actorMemberId: String? = null,
    val actionCode: String,
    val targetType: String? = null,
    val targetId: String? = null,
    val outcome: String,
    val reasonCode: String? = null,
    val metadataJson: String? = null
)
@Entity(tableName = "child_profiles")
data class ChildProfileEntity(
    @PrimaryKey val memberId: String,
    val preferredName: String,
    val ageYears: Int? = null,
    val gradeText: String? = null,
    val gender: String? = null,
    val languagesJson: String = "[]",
    val interestsJson: String = "[]",
    val favoriteThingsJson: String = "[]",
    val updatedAtMs: Long
)

@Entity(tableName = "companion_styles")
data class CompanionStyleEntity(
    @PrimaryKey val memberId: String,
    val companionName: String,
    val archetype: String,
    val tone: String,
    val responseLength: String,
    val humorLevel: Int,
    val praiseStyle: String,
    val supportStyle: String,
    val avoidTopicsJson: String = "[]",
    val updatedAtMs: Long
)

@Entity(tableName = "parent_observation_notes")
data class ParentObservationNotesEntity(
    @PrimaryKey val memberId: String,
    val enabled: Boolean = false,
    val energyNotes: String = "",
    val stressorsJson: String = "[]",
    val calmingStrategiesJson: String = "[]",
    val recentChanges: String = "",
    val updatedAtMs: Long
)

@Entity(tableName = "companion_profile_versions")
data class CompanionProfileVersionEntity(
    @PrimaryKey val id: String,
    val memberId: String,
    val versionNumber: Int,
    val profileJson: String,
    val userMd: String,
    val soulMd: String,
    val promptHash: String,
    val status: String,
    val createdByGuardianId: String,
    val createdAtMs: Long
)

@Entity(tableName = "companion_profile_state")
data class CompanionProfileStateEntity(
    @PrimaryKey val memberId: String,
    val activeVersionId: String?
)