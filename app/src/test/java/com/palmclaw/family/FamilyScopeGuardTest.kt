package com.palmclaw.family

import com.palmclaw.family.model.ActorContext
import com.palmclaw.family.policy.FamilyScopeDeniedException
import com.palmclaw.family.policy.FamilyScopeGuard
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Test

class FamilyScopeGuardTest {
    @Test fun ownedSessionPassesAndUnclaimedOrOtherSessionFails(): Unit = runBlocking {
        val guard = FamilyScopeGuard { id -> when (id) { "owned" -> "kid-a"; "other" -> "kid-b"; else -> null } }
        val actor = ActorContext.localChild("kid-a")
        guard.requireOwned("owned", actor)
        assertThrows(FamilyScopeDeniedException::class.java) { runBlocking { guard.requireOwned("other", actor) } }
        assertThrows(FamilyScopeDeniedException::class.java) { runBlocking { guard.requireOwned("legacy", actor) } }
    }
}
