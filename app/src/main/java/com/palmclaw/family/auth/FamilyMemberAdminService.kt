package com.palmclaw.family.auth

import com.palmclaw.family.data.FamilyRepository
import com.palmclaw.family.model.AuthorizationDecision
import com.palmclaw.family.model.Capability
import com.palmclaw.family.model.CapabilityDenial
import com.palmclaw.family.model.GrantScope
import com.palmclaw.family.model.MemberRole
import com.palmclaw.family.model.TurnAuthority
import com.palmclaw.storage.entities.FamilyMemberEntity

/** Narrow port so member administration can be unit tested without Room. */
interface FamilyMemberAdminPort {
    suspend fun addMember(role: String, displayName: String, relationshipLabel: String? = null): FamilyMemberEntity
    suspend fun linkGuardianChild(guardianId: String, childId: String)
    suspend fun getMember(memberId: String): FamilyMemberEntity?
    suspend fun setMemberActive(memberId: String, active: Boolean): Boolean
    suspend fun log(
        actorMemberId: String?,
        actionCode: String,
        outcome: String,
        targetType: String?,
        targetId: String?,
        reasonCode: String?
    )
}

class RoomFamilyMemberAdminPort(private val repository: FamilyRepository) : FamilyMemberAdminPort {
    override suspend fun addMember(role: String, displayName: String, relationshipLabel: String?): FamilyMemberEntity =
        repository.addMember(role, displayName, relationshipLabel = relationshipLabel)
    override suspend fun linkGuardianChild(guardianId: String, childId: String) =
        repository.linkGuardianChild(guardianId, childId)
    override suspend fun getMember(memberId: String): FamilyMemberEntity? = repository.member(memberId)
    override suspend fun setMemberActive(memberId: String, active: Boolean): Boolean =
        repository.setMemberActive(memberId, active)
    override suspend fun log(
        actorMemberId: String?,
        actionCode: String,
        outcome: String,
        targetType: String?,
        targetId: String?,
        reasonCode: String?
    ) = repository.log(actorMemberId, actionCode, outcome, targetType, targetId, reasonCode)
}

/**
 * Multi-guardian member administration. Requires an elevated grant issued after re-verification:
 * FAMILY_ADMIN (MEMBER_ADMIN scope) plus CREDENTIALS for adding a guardian PIN.
 */
class FamilyMemberAdminService(
    private val port: FamilyMemberAdminPort,
    private val authManager: GuardianAuthManager,
    private val commandHandler: SettingsCommandHandler
) {
    suspend fun addGuardian(
        authority: TurnAuthority,
        displayName: String,
        pin: String,
        childId: String,
        relationshipLabel: String? = null
    ): FamilyMemberEntity {
        requireFamilyAdmin(authority)
        requireCredentials(authority)
        val name = displayName.trim()
        require(name.isNotEmpty()) { "家长称呼不能为空" }
        require(GuardianAuthManager.isValidPin(pin)) { "PIN 必须是 6-12 位数字" }
        val child = port.getMember(childId) ?: error("child not found")
        require(child.role == MemberRole.CHILD.name) { "目标成员不是孩子" }
        val member = port.addMember(MemberRole.GUARDIAN.name, name, relationshipLabel?.trim()?.ifBlank { null })
        port.linkGuardianChild(member.id, childId)
        check(authManager.setPin(member.id, pin)) { "PIN 必须是 6-12 位数字" }
        port.log(authority.actor.memberId, "family.member.add_guardian", "SUCCEEDED", "family_member", member.id, null)
        return member
    }

    suspend fun setMemberActive(authority: TurnAuthority, memberId: String, active: Boolean) {
        requireFamilyAdmin(authority)
        val target = port.getMember(memberId) ?: error("member not found")
        require(target.role != MemberRole.OWNER_GUARDIAN.name) { "不能停用主家长" }
        port.setMemberActive(memberId, active)
        port.log(
            authority.actor.memberId,
            if (active) "family.member.activate" else "family.member.deactivate",
            "SUCCEEDED",
            "family_member",
            memberId,
            null
        )
    }

    private fun requireFamilyAdmin(authority: TurnAuthority) {
        val decision = commandHandler.check(authority, Capability.FAMILY_ADMIN)
        if (decision is AuthorizationDecision.Deny) throw CapabilityDeniedException(decision.code)
    }

    private fun requireCredentials(authority: TurnAuthority) {
        val scopes = authority.grant?.scopes ?: emptySet()
        if (GrantScope.CREDENTIALS !in scopes) {
            throw CapabilityDeniedException(CapabilityDenial.GRANT_SCOPE_MISSING)
        }
    }
}