package com.palmclaw.family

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
import com.palmclaw.family.policy.DefaultCapabilityPolicy
import com.palmclaw.family.policy.ToolCapabilityResolver
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilityPolicyTest {
    private val clock = FamilyElapsedClock { 1_000L }
    private val policy = DefaultCapabilityPolicy(clock)

    private fun guardianGrant(scopes: Set<GrantScope>, expires: Long = 2_000L) =
        GuardianGrant("g1", "parent", scopes, expires)

    @Test fun childCanUseOnlyClosedSafePreset() = runBlocking {
        val child = TurnAuthority.localChild("kid")
        assertTrue(policy.authorize(child, CapabilityRequest(Capability.CHAT_BASIC)) is AuthorizationDecision.Allow)
        assertTrue(policy.authorize(child, CapabilityRequest(Capability.WEB_READ)) is AuthorizationDecision.Allow)
        assertTrue(policy.authorize(child, CapabilityRequest(Capability.SETTINGS_WRITE)) is AuthorizationDecision.Deny)
        assertTrue(policy.authorize(child, CapabilityRequest(Capability.APP_MANAGE)) is AuthorizationDecision.Deny)
        assertTrue(policy.authorize(child, CapabilityRequest(Capability.UNCLASSIFIED)) is AuthorizationDecision.Deny)
    }

    @Test fun childCannotSpendAnotherMembersResource() = runBlocking {
        val tall = policy.authorize(
            TurnAuthority.localChild("kid"),
            CapabilityRequest(Capability.WORKSPACE_READ_OWN, resourceOwnerId = "other-child")
        )
        assertEquals(AuthorizationDecision.Deny(CapabilityDenial.RESOURCE_NOT_OWNED), tall)
    }

    @Test fun guardianSettingsNeedValidScopedGrant() = runBlocking {
        val noGrant = TurnAuthority(ActorContext.localGuardian("parent"), null)
        assertEquals(
            AuthorizationDecision.Deny(CapabilityDenial.GRANT_REQUIRED),
            policy.authorize(noGrant, CapabilityRequest(Capability.SETTINGS_WRITE))
        )
        val readOnly = TurnAuthority.localGuardian("parent", guardianGrant(setOf(GrantScope.CENTER_READ)))
        assertEquals(
            AuthorizationDecision.Deny(CapabilityDenial.GRANT_SCOPE_MISSING),
            policy.authorize(readOnly, CapabilityRequest(Capability.SETTINGS_WRITE))
        )
        val allowed = TurnAuthority.localGuardian("parent", guardianGrant(setOf(GrantScope.POLICY_EDIT)))
        assertTrue(policy.authorize(allowed, CapabilityRequest(Capability.SETTINGS_WRITE)) is AuthorizationDecision.Allow)
    }

    @Test fun expiredAndForeignGrantsAreDenied() = runBlocking {
        val expired = TurnAuthority.localGuardian("parent", guardianGrant(setOf(GrantScope.POLICY_EDIT), expires = 1_000L))
        assertEquals(
            AuthorizationDecision.Deny(CapabilityDenial.GRANT_EXPIRED),
            policy.authorize(expired, CapabilityRequest(Capability.SETTINGS_WRITE))
        )
        val foreign = TurnAuthority.localGuardian("kid-parent", guardianGrant(setOf(GrantScope.POLICY_EDIT)))
        assertEquals(
            AuthorizationDecision.Deny(CapabilityDenial.GRANT_MEMBER_MISMATCH),
            policy.authorize(foreign, CapabilityRequest(Capability.SETTINGS_WRITE))
        )
    }

    @Test fun actionLevelResolverSeparatesSameToolActions() {
        val resolver = ToolCapabilityResolver()
        val openUrl = resolver.resolve("device", buildJsonObject { put("action", "open_url") })
        val settings = resolver.resolve("device", buildJsonObject { put("action", "open_app_settings") })
        assertNotEquals(openUrl, settings)
        assertEquals(Capability.DEVICE_OPEN_URL, openUrl)
        assertEquals(Capability.DEVICE_MUTATE, settings)
        assertEquals(Capability.UNCLASSIFIED, resolver.resolve("new_unclassified_tool"))
    }

    @Test fun unclassifiedCanNeverBeAllowedEvenForOwner() = runBlocking {
        val owner = TurnAuthority(ActorContext("owner", MemberRole.OWNER_GUARDIAN, com.palmclaw.family.model.Assurance.LOCAL_GUARDIAN), guardianGrant(GrantScope.entries.toSet()))
        val decision = policy.authorize(owner, CapabilityRequest(Capability.UNCLASSIFIED))
        assertEquals(AuthorizationDecision.Deny(CapabilityDenial.UNCLASSIFIED), decision)
    }
}