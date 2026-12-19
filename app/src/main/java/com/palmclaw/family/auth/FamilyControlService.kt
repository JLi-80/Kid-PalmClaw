package com.palmclaw.family.auth

import com.palmclaw.family.data.FamilyRepository
import com.palmclaw.family.model.ActorContext
import com.palmclaw.family.model.AuthorizationDecision
import com.palmclaw.family.model.Capability
import com.palmclaw.family.model.CapabilityDenial
import com.palmclaw.family.model.CapabilityRequest
import com.palmclaw.family.model.GuardianGrant
import com.palmclaw.family.model.MemberRole
import com.palmclaw.family.model.TurnAuthority
import com.palmclaw.family.policy.CapabilityPolicy

data class FamilySetupResult(val guardianId: String, val childId: String)

class FamilyControlService(
    private val repository: FamilyRepository,
    private val authManager: GuardianAuthManager
) {
    suspend fun setupFamily(guardianName: String, childName: String, pin: String): FamilySetupResult {
        require(guardianName.isNotBlank() && childName.isNotBlank()) { "Names must not be blank" }
        require(GuardianAuthManager.isValidPin(pin)) { "PIN must be 6 to 12 digits" }
        require(!repository.isFamilyModeEnabled()) { "Family mode is already enabled" }
        val guardian = repository.addMember(
            role = MemberRole.OWNER_GUARDIAN.name,
            displayName = guardianName.trim()
        )
        val child = repository.addMember(
            role = MemberRole.CHILD.name,
            displayName = childName.trim()
        )
        repository.linkGuardianChild(guardian.id, child.id)
        check(authManager.setPin(guardian.id, pin)) { "PIN must be 6 to 12 digits" }
        repository.setFamilyModeEnabled(true, guardian.id)
        repository.log(guardian.id, "family.setup", "SUCCEEDED", "family_state", "0")
        return FamilySetupResult(guardian.id, child.id)
    }

    suspend fun unlockGuardian(memberId: String, pin: String): GuardianUnlockResult {
        val result = authManager.unlock(memberId, pin)
        if (result is GuardianUnlockResult.Success) {
            repository.log(memberId, "guardian.unlock", "SUCCEEDED")
        } else {
            repository.log(memberId, "guardian.unlock", "DENIED", reasonCode = result.javaClass.simpleName)
        }
        return result
    }

    fun lockGuardianArea() = authManager.invalidateAll()
}

class CapabilityDeniedException(val code: CapabilityDenial) : Exception("Capability denied: ${code.name}")

/**
 * Single write gate for settings mutations. UI and tool-facing code both call [run], so an
 * expired/forged/absent GuardianGrant cannot be bypassed by navigating directly to a screen.
 */
class SettingsCommandHandler(
    private val authManager: GuardianAuthManager,
    private val capabilityPolicy: CapabilityPolicy
) {
    fun check(authority: TurnAuthority, capability: Capability = Capability.SETTINGS_WRITE): AuthorizationDecision {
        if (authority.actor.assurance != com.palmclaw.family.model.Assurance.LOCAL_GUARDIAN) {
            return AuthorizationDecision.Deny(CapabilityDenial.ROLE_NOT_ALLOWED)
        }
        if (!authManager.isValid(authority.grant)) {
            return AuthorizationDecision.Deny(CapabilityDenial.GRANT_REQUIRED)
        }
        return capabilityPolicy.authorize(authority, CapabilityRequest(capability))
    }

    suspend fun <T> run(authority: TurnAuthority, block: suspend () -> T): T {
        val decision = check(authority)
        if (decision is AuthorizationDecision.Deny) throw CapabilityDeniedException(decision.code)
        return block()
    }
}