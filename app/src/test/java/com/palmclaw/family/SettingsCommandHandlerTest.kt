package com.palmclaw.family

import com.palmclaw.family.auth.CapabilityDeniedException
import com.palmclaw.family.auth.GuardianAuthManager
import com.palmclaw.family.auth.GuardianUnlockResult
import com.palmclaw.family.auth.InMemoryGuardianCredentialStore
import com.palmclaw.family.auth.SettingsCommandHandler
import com.palmclaw.family.model.FamilyElapsedClock
import com.palmclaw.family.model.FamilyWallClock
import com.palmclaw.family.model.TurnAuthority
import com.palmclaw.family.policy.DefaultCapabilityPolicy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCommandHandlerTest {
    @Test fun childCannotRunSettingsCommandAndGuardianGrantCan() = runBlocking {
        val clock = FamilyElapsedClock { 1000L }
        val auth = GuardianAuthManager(
            InMemoryGuardianCredentialStore(), clock, FamilyWallClock { 10_000L }, iterations = 1000
        )
        auth.setPin("parent", "123456")
        val grant = (auth.unlock("parent", "123456") as GuardianUnlockResult.Success).grant
        val handler = SettingsCommandHandler(auth, DefaultCapabilityPolicy(clock))
        var writes = 0
        assertThrows(CapabilityDeniedException::class.java) {
            runBlocking { handler.run(TurnAuthority.localChild("kid")) { writes++ } }
        }
        assertEquals(0, writes)
        val guardian = TurnAuthority.localGuardian("parent", grant)
        handler.run(guardian) { writes++ }
        assertEquals(1, writes)
        assertTrue(handler.check(guardian) is com.palmclaw.family.model.AuthorizationDecision.Allow)
    }
}
