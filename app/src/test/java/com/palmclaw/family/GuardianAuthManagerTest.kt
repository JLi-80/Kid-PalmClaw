package com.palmclaw.family

import com.palmclaw.family.auth.GuardianAuthManager
import com.palmclaw.family.auth.GuardianUnlockResult
import com.palmclaw.family.auth.InMemoryGuardianCredentialStore
import com.palmclaw.family.model.FamilyElapsedClock
import com.palmclaw.family.model.FamilyWallClock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardianAuthManagerTest {
    @Test fun pinUnlockIssuesShortGrantAndExpiresInMemory() = runBlocking {
        var elapsed = 0L
        val manager = GuardianAuthManager(
            InMemoryGuardianCredentialStore(), FamilyElapsedClock { elapsed }, FamilyWallClock { 10_000L },
            iterations = 1_000
        )
        assertTrue(manager.setPin("parent", "123456"))
        val result = manager.unlock("parent", "123456")
        assertTrue(result is GuardianUnlockResult.Success)
        val grant = (result as GuardianUnlockResult.Success).grant
        assertTrue(manager.isValid(grant))
        elapsed = 10 * 60 * 1000L
        assertFalse(manager.isValid(grant))
    }

    @Test fun repeatedWrongPinsLockTheCredential() = runBlocking {
        var now = 10_000L
        val manager = GuardianAuthManager(
            InMemoryGuardianCredentialStore(), FamilyElapsedClock { 0L }, FamilyWallClock { now },
            iterations = 1_000
        )
        manager.setPin("parent", "123456")
        repeat(4) { assertTrue(manager.unlock("parent", "000000") is GuardianUnlockResult.InvalidCredentials) }
        assertNotNull(manager.unlock("parent", "000000") as? GuardianUnlockResult.Locked)
        now += 31_000L
        assertTrue(manager.unlock("parent", "123456") is GuardianUnlockResult.Success)
    }

    @Test fun invalidPinFormatDoesNotReachCredentialCheck() = runBlocking {
        val manager = GuardianAuthManager(InMemoryGuardianCredentialStore(), FamilyElapsedClock { 0L }, FamilyWallClock { 0L }, iterations = 1_000)
        assertTrue(manager.unlock("parent", "12") is GuardianUnlockResult.InvalidPinFormat)
        assertFalse(manager.setPin("parent", "abcdef"))
    }
}