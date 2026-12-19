package com.palmclaw.companion.data

import com.palmclaw.companion.model.ChildProfile
import com.palmclaw.companion.model.CompanionProfileDraft
import com.palmclaw.companion.model.CompanionProfileValidator
import com.palmclaw.companion.model.CompanionStyle
import com.palmclaw.companion.model.ParentObservationNotes
import com.palmclaw.companion.prompt.CompanionPromptRenderer
import com.palmclaw.family.auth.SettingsCommandHandler
import com.palmclaw.family.model.FamilyWallClock
import com.palmclaw.family.model.TurnAuthority
import com.palmclaw.storage.dao.CompanionDao
import com.palmclaw.storage.entities.ChildProfileEntity
import com.palmclaw.storage.entities.CompanionProfileStateEntity
import com.palmclaw.storage.entities.CompanionProfileVersionEntity
import com.palmclaw.storage.entities.CompanionStyleEntity
import com.palmclaw.storage.entities.ParentObservationNotesEntity
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

class CompanionProfileRepository(
    private val dao: CompanionDao,
    private val clock: FamilyWallClock,
    private val renderer: CompanionPromptRenderer = CompanionPromptRenderer()
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun getDraft(memberId: String): CompanionProfileDraft? {
        val child = dao.getChildProfile(memberId) ?: return null
        val style = dao.getStyle(memberId) ?: return null
        val notes = dao.getNotes(memberId)
        return CompanionProfileDraft(child.toModel(), style.toModel(), notes?.toModel())
    }

    suspend fun saveDraft(draft: CompanionProfileDraft) {
        val issues = CompanionProfileValidator.validate(draft)
        require(issues.isEmpty()) { issues.joinToString("; ") { "${it.field}: ${it.message}" } }
        val now = clock.nowEpochMs()
        val c = draft.child
        dao.putChildProfile(ChildProfileEntity(
            memberId = c.memberId, preferredName = c.preferredName.trim(), ageYears = c.ageYears,
            gradeText = c.gradeText, gender = c.gender,
            languagesJson = json.encodeToString(c.languages),
            interestsJson = json.encodeToString(c.interests),
            favoriteThingsJson = json.encodeToString(c.favoriteThings),
            updatedAtMs = now
        ))
        val s = draft.style
        dao.putStyle(CompanionStyleEntity(
            memberId = s.memberId, companionName = s.companionName.trim(), archetype = s.archetype.name,
            tone = s.tone, responseLength = s.responseLength.name, humorLevel = s.humorLevel,
            praiseStyle = s.praiseStyle, supportStyle = s.supportStyle,
            avoidTopicsJson = json.encodeToString(s.avoidTopics), updatedAtMs = now
        ))
        draft.notes?.let { n ->
            dao.putNotes(ParentObservationNotesEntity(
                memberId = n.memberId, enabled = n.enabled, energyNotes = n.energyNotes,
                stressorsJson = json.encodeToString(n.stressors),
                calmingStrategiesJson = json.encodeToString(n.calmingStrategies),
                recentChanges = n.recentChanges, updatedAtMs = now
            ))
        }
    }

    suspend fun getActiveVersion(memberId: String): CompanionProfileVersionEntity? = dao.getActiveVersion(memberId)

    suspend fun listVersions(memberId: String): List<CompanionProfileVersionEntity> = dao.listVersions(memberId)

    suspend fun publish(draft: CompanionProfileDraft, guardianId: String): CompanionProfileVersionEntity {
        val artifacts = renderer.render(draft)
        val nextNumber = dao.maxVersionNumber(draft.child.memberId) + 1
        val old = dao.getActiveVersion(draft.child.memberId)
        if (old != null) dao.setVersionStatus(old.id, "ARCHIVED")
        val version = CompanionProfileVersionEntity(
            id = UUID.randomUUID().toString(),
            memberId = draft.child.memberId,
            versionNumber = nextNumber,
            profileJson = json.encodeToString(draft),
            userMd = artifacts.userMd,
            soulMd = artifacts.soulMd,
            promptHash = artifacts.promptHash,
            status = "APPROVED",
            createdByGuardianId = guardianId,
            createdAtMs = clock.nowEpochMs()
        )
        dao.putVersion(version)
        dao.putState(CompanionProfileStateEntity(draft.child.memberId, version.id))
        return version
    }

    suspend fun rollback(memberId: String, versionId: String): CompanionProfileVersionEntity {
        val target = dao.getVersion(versionId) ?: error("companion profile version not found")
        require(target.memberId == memberId) { "version does not belong to member" }
        require(target.status != "DRAFT") { "draft versions cannot be activated" }
        val old = dao.getActiveVersion(memberId)
        if (old != null) dao.setVersionStatus(old.id, "ARCHIVED")
        dao.setVersionStatus(target.id, "APPROVED")
        dao.putState(CompanionProfileStateEntity(memberId, target.id))
        return target
    }
}

class CompanionProfileService(
    private val repository: CompanionProfileRepository,
    private val commandHandler: SettingsCommandHandler
) {
    suspend fun saveDraft(authority: TurnAuthority, draft: CompanionProfileDraft) {
        commandHandler.run(authority) { repository.saveDraft(draft) }
    }

    suspend fun publish(authority: TurnAuthority, draft: CompanionProfileDraft): CompanionProfileVersionEntity =
        commandHandler.run(authority) { repository.publish(draft, authority.actor.memberId) }

    suspend fun rollback(authority: TurnAuthority, memberId: String, versionId: String): CompanionProfileVersionEntity =
        commandHandler.run(authority) { repository.rollback(memberId, versionId) }
}

private fun ChildProfileEntity.toModel() = ChildProfile(
    memberId = memberId, preferredName = preferredName, ageYears = ageYears, gradeText = gradeText,
    gender = gender,
    languages = decodeList(languagesJson), interests = decodeList(interestsJson),
    favoriteThings = decodeList(favoriteThingsJson)
)

private fun CompanionStyleEntity.toModel() = CompanionStyle(
    memberId = memberId, companionName = companionName,
    archetype = runCatching { com.palmclaw.companion.model.CompanionArchetype.valueOf(archetype) }
        .getOrDefault(com.palmclaw.companion.model.CompanionArchetype.WARM_FRIEND),
    tone = tone,
    responseLength = runCatching { com.palmclaw.companion.model.CompanionResponseLength.valueOf(responseLength) }
        .getOrDefault(com.palmclaw.companion.model.CompanionResponseLength.SHORT),
    humorLevel = humorLevel, praiseStyle = praiseStyle, supportStyle = supportStyle,
    avoidTopics = decodeList(avoidTopicsJson)
)

private fun ParentObservationNotesEntity.toModel() = ParentObservationNotes(
    memberId = memberId, enabled = enabled, energyNotes = energyNotes,
    stressors = decodeList(stressorsJson), calmingStrategies = decodeList(calmingStrategiesJson),
    recentChanges = recentChanges
)

private fun decodeList(raw: String): List<String> = runCatching {
    kotlinx.serialization.json.Json.decodeFromString<List<String>>(raw)
}.getOrDefault(emptyList())