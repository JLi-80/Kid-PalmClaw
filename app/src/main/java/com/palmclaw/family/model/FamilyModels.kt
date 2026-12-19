package com.palmclaw.family.model

import kotlinx.serialization.json.JsonObject

enum class MemberRole {
    CHILD,
    GUARDIAN,
    OWNER_GUARDIAN
}

enum class Assurance {
    LOCAL_CHILD,
    LOCAL_GUARDIAN,
    SYSTEM
}

/** The only identity accepted by authorization. It is always created by host code, never by a model. */
data class ActorContext(
    val memberId: String,
    val role: MemberRole,
    val assurance: Assurance
) {
    init {
        require(memberId.isNotBlank()) { "Actor member id must not be blank." }
    }

    companion object {
        fun localChild(memberId: String): ActorContext =
            ActorContext(memberId = memberId, role = MemberRole.CHILD, assurance = Assurance.LOCAL_CHILD)

        fun localGuardian(memberId: String, role: MemberRole = MemberRole.GUARDIAN): ActorContext {
            require(role != MemberRole.CHILD) { "Guardian actor cannot have a child role." }
            return ActorContext(memberId = memberId, role = role, assurance = Assurance.LOCAL_GUARDIAN)
        }

        fun system(): ActorContext =
            ActorContext(memberId = "system", role = MemberRole.OWNER_GUARDIAN, assurance = Assurance.SYSTEM)
    }
}

enum class GrantScope {
    CENTER_READ,
    POLICY_EDIT,
    MEMBER_ADMIN,
    CREDENTIALS
}

/**
 * Short-lived, in-memory proof that a guardian completed local PIN/biometric verification.
 * It must never be serialized, logged, put in a prompt, or persisted.
 */
data class GuardianGrant(
    val grantId: String,
    val memberId: String,
    val scopes: Set<GrantScope>,
    val expiresAtElapsedMs: Long
) {
    init {
        require(grantId.isNotBlank()) { "Grant id must not be blank." }
        require(memberId.isNotBlank()) { "Grant member id must not be blank." }
        require(scopes.isNotEmpty()) { "Grant must carry at least one scope." }
    }

    fun isExpired(nowElapsedMs: Long): Boolean = nowElapsedMs >= expiresAtElapsedMs
}

/**
 * Authority is scoped to one accepted turn. Pass it explicitly through AgentLoop and ToolRegistry;
 * never put it in a process-wide singleton or a thread-local.
 */
data class TurnAuthority(
    val actor: ActorContext,
    val grant: GuardianGrant? = null
) {
    companion object {
        fun localChild(memberId: String): TurnAuthority = TurnAuthority(ActorContext.localChild(memberId))

        fun localGuardian(memberId: String, grant: GuardianGrant, role: MemberRole = MemberRole.GUARDIAN): TurnAuthority =
            TurnAuthority(ActorContext.localGuardian(memberId, role), grant)

        fun system(): TurnAuthority = TurnAuthority(ActorContext.system())
    }
}

enum class Capability {
    CHAT_BASIC,
    WORKSPACE_READ_OWN,
    WORKSPACE_WRITE_OWN,
    WEB_READ,
    MEMORY_OWN,
    GUARDIAN_CENTER_READ,
    SETTINGS_WRITE,
    DEVICE_MUTATE,
    DEVICE_OPEN_URL,
    PERSONAL_READ,
    PERSONAL_WRITE,
    APP_MANAGE,
    FAMILY_ADMIN,
    UNCLASSIFIED
}

enum class CapabilityDenial {
    ROLE_NOT_ALLOWED,
    GRANT_REQUIRED,
    GRANT_MEMBER_MISMATCH,
    GRANT_EXPIRED,
    GRANT_SCOPE_MISSING,
    RESOURCE_NOT_OWNED,
    UNCLASSIFIED
}

data class CapabilityRequest(
    val capability: Capability,
    val resourceId: String? = null,
    val resourceOwnerId: String? = null,
    val arguments: JsonObject? = null
)

sealed interface AuthorizationDecision {
    data object Allow : AuthorizationDecision
    data class Deny(val code: CapabilityDenial) : AuthorizationDecision
}

fun interface FamilyElapsedClock {
    fun nowElapsedMs(): Long
}

fun interface FamilyWallClock {
    fun nowEpochMs(): Long
}