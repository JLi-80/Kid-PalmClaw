package com.palmclaw.family.policy

import com.palmclaw.family.model.ActorContext
import com.palmclaw.family.model.AuthorizationDecision
import com.palmclaw.family.model.Capability
import com.palmclaw.family.model.CapabilityDenial
import com.palmclaw.family.model.CapabilityRequest
import com.palmclaw.family.model.FamilyElapsedClock
import com.palmclaw.family.model.GrantScope
import com.palmclaw.family.model.GuardianGrant
import com.palmclaw.family.model.MemberRole
import com.palmclaw.family.model.TurnAuthority
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Central authorization contract used by the UI, settings commands and tool dispatch. */
interface CapabilityPolicy {
    fun authorize(authority: TurnAuthority, request: CapabilityRequest): AuthorizationDecision
}

/**
 * Default-deny policy for the kid edition. The child preset is intentionally closed: unknown or
 * unclassified capabilities are never inherited from a tool toggle.
 */
class DefaultCapabilityPolicy(
    private val elapsedClock: FamilyElapsedClock
) : CapabilityPolicy {
    private val childCapabilities = setOf(
        Capability.CHAT_BASIC,
        Capability.WORKSPACE_READ_OWN,
        Capability.WORKSPACE_WRITE_OWN,
        Capability.WEB_READ,
        Capability.MEMORY_OWN
    )

    override fun authorize(
        authority: TurnAuthority,
        request: CapabilityRequest
    ): AuthorizationDecision {
        if (request.capability == Capability.UNCLASSIFIED) {
            return AuthorizationDecision.Deny(CapabilityDenial.UNCLASSIFIED)
        }
        if (request.resourceOwnerId != null && request.resourceOwnerId != authority.actor.memberId) {
            return AuthorizationDecision.Deny(CapabilityDenial.RESOURCE_NOT_OWNED)
        }
        return when (authority.actor.role) {
            MemberRole.CHILD -> authorizeChild(authority.actor, request)
            MemberRole.GUARDIAN, MemberRole.OWNER_GUARDIAN -> authorizeGuardian(authority, request)
        }
    }

    private fun authorizeChild(actor: ActorContext, request: CapabilityRequest): AuthorizationDecision {
        if (actor.assurance != com.palmclaw.family.model.Assurance.LOCAL_CHILD &&
            actor.assurance != com.palmclaw.family.model.Assurance.SYSTEM
        ) {
            return AuthorizationDecision.Deny(CapabilityDenial.ROLE_NOT_ALLOWED)
        }
        if (request.capability !in childCapabilities) {
            return AuthorizationDecision.Deny(CapabilityDenial.ROLE_NOT_ALLOWED)
        }
        // Own-resource capabilities require an explicitly owned resource when one is supplied.
        if (request.capability == Capability.WORKSPACE_READ_OWN ||
            request.capability == Capability.WORKSPACE_WRITE_OWN ||
            request.capability == Capability.MEMORY_OWN
        ) {
            if (request.resourceOwnerId != null && request.resourceOwnerId != actor.memberId) {
                return AuthorizationDecision.Deny(CapabilityDenial.RESOURCE_NOT_OWNED)
            }
        }
        return AuthorizationDecision.Allow
    }

    private fun authorizeGuardian(authority: TurnAuthority, request: CapabilityRequest): AuthorizationDecision {
        if (authority.actor.assurance == com.palmclaw.family.model.Assurance.SYSTEM) {
            return AuthorizationDecision.Allow
        }
        val grant = authority.grant
            ?: return AuthorizationDecision.Deny(CapabilityDenial.GRANT_REQUIRED)
        if (grant.memberId != authority.actor.memberId) {
            return AuthorizationDecision.Deny(CapabilityDenial.GRANT_MEMBER_MISMATCH)
        }
        if (grant.isExpired(elapsedClock.nowElapsedMs())) {
            return AuthorizationDecision.Deny(CapabilityDenial.GRANT_EXPIRED)
        }
        val required = requiredScope(request.capability)
        if (required != null && required !in grant.scopes) {
            return AuthorizationDecision.Deny(CapabilityDenial.GRANT_SCOPE_MISSING)
        }
        return AuthorizationDecision.Allow
    }

    private fun requiredScope(capability: Capability): GrantScope? = when (capability) {
        Capability.GUARDIAN_CENTER_READ,
        Capability.PERSONAL_READ -> GrantScope.CENTER_READ
        Capability.SETTINGS_WRITE,
        Capability.DEVICE_MUTATE,
        Capability.DEVICE_OPEN_URL,
        Capability.PERSONAL_WRITE,
        Capability.APP_MANAGE -> GrantScope.POLICY_EDIT
        Capability.FAMILY_ADMIN -> GrantScope.MEMBER_ADMIN
        else -> null
    }
}

/** Maps the active tool action to a capability. A missing mapping is never an allow. */
class ToolCapabilityResolver {
    fun resolve(toolName: String, arguments: kotlinx.serialization.json.JsonObject? = null): Capability {
        return when (toolName) {
            "message" -> Capability.CHAT_BASIC
            "workspace_get", "find", "grep", "read" -> Capability.WORKSPACE_READ_OWN
            "write", "edit", "mkdir", "copy", "move", "delete" -> Capability.WORKSPACE_WRITE_OWN
            "memory_get", "memory_set", "memory_history", "memory_search" -> Capability.MEMORY_OWN
            "web_search", "web_fetch", "summarize", "weather" -> Capability.WEB_READ
            "runtime_get", "runtime_set", "heartbeat_get", "heartbeat_set", "heartbeat_trigger",
            "cron", "mcp_status", "session_status", "session_set" -> Capability.SETTINGS_WRITE
            "sessions_spawn", "sessions_list", "sessions_send" -> Capability.FAMILY_ADMIN
            "device" -> when ((arguments?.get("action") as? JsonPrimitive)?.contentOrNull) {
                "open_url" -> Capability.DEVICE_OPEN_URL
                else -> Capability.DEVICE_MUTATE
            }
            "device_status", "notification", "media", "bluetooth" -> Capability.DEVICE_MUTATE
            "calendar", "contacts" -> Capability.PERSONAL_READ
            else -> Capability.UNCLASSIFIED
        }
    }

    /** Returns all names the resolver knows. Used by startup/unit assertions when new tools are registered. */
    fun knownOrDeclaredToolNames(): Set<String> = KNOWN_TOOLS

    companion object {
        val KNOWN_TOOLS: Set<String> = setOf(
            "message", "workspace_get", "find", "grep", "read", "write", "edit", "mkdir", "copy", "move", "delete",
            "memory_get", "memory_set", "memory_history", "memory_search", "web_search", "web_fetch", "summarize",
            "weather", "runtime_get", "runtime_set", "heartbeat_get", "heartbeat_set", "heartbeat_trigger", "cron",
            "mcp_status", "session_status", "session_set", "sessions_spawn", "sessions_list", "sessions_send",
            "device_status", "device", "notification", "media", "bluetooth", "calendar", "contacts"
        )
        val CHILD_DEFAULT_ALLOWED: Set<Capability> = setOf(
            Capability.CHAT_BASIC, Capability.WORKSPACE_READ_OWN, Capability.WORKSPACE_WRITE_OWN,
            Capability.WEB_READ, Capability.MEMORY_OWN
        )
    }
}