package com.palmclaw.family

import com.palmclaw.family.auth.CapabilityDeniedException
import com.palmclaw.family.auth.FamilyMemberAdminPort
import com.palmclaw.family.auth.FamilyMemberAdminService
import com.palmclaw.family.auth.GuardianAuthManager
import com.palmclaw.family.auth.GuardianUnlockResult
import com.palmclaw.family.auth.InMemoryGuardianCredentialStore
import com.palmclaw.family.auth.SettingsCommandHandler
import com.palmclaw.family.model.CapabilityDenial
import com.palmclaw.family.model.FamilyElapsedClock
import com.palmclaw.family.model.FamilyWallClock
import com.palmclaw.family.model.TurnAuthority
import com.palmclaw.family.policy.DefaultCapabilityPolicy
import com.palmclaw.storage.entities.FamilyMemberEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyMemberAdminServiceTest {
    private class FakePort : FamilyMemberAdminPort {
        val members = linkedMapOf<String, FamilyMemberEntity>()
        val links = mutableListOf<Pair<String, String>>()
        val logs = mutableListOf<Triple<String?, String, String?>>()

        override suspend fun addMember(role: String, displayName: String, relationshipLabel: String?): FamilyMemberEntity {
            val member = FamilyMemberEntity(
                id = "m${members.size + 1}", role = role, displayName = displayName,
                ageBand = null, active = true, createdAtMs = 0L, relationshipLabel = relationshipLabel
            )
            members[member.id] = member
            return member
        }
        override suspend fun linkGuardianChild(guardianId: String, childId: String) {
            links += guardianId to childId
        }
        override suspend fun getMember(memberId: String): FamilyMemberEntity? = members[memberId]
        override suspend fun setMemberActive(memberId: String, active: Boolean): Boolean {
            val member = members[memberId] ?: return false
            members[memberId] = member.copy(active = active)
            return true
        }
        override suspend fun log(
            actorMemberId: String?, actionCode: String, outcome: String,
            targetType: String?, targetId: String?, reasonCode: String?
        ) {
            logs += Triple(actorMemberId, actionCode, targetId)
        }
    }

    private class Fixture {
        val elapsed = FamilyElapsedClock { 0L }
        val auth = GuardianAuthManager(
            InMemoryGuardianCredentialStore(), elapsed, FamilyWallClock { 0L }, iterations = 1_000
        )
        val handler = SettingsCommandHandler(auth, DefaultCapabilityPolicy(elapsed))
        val port = FakePort()
        val service = FamilyMemberAdminService(port, auth, handler)

        suspend fun setUp() {
            auth.setPin("g1", "123456")
            port.members["g1"] = FamilyMemberEntity("g1", "OWNER_GUARDIAN", "爸爸", null, true, 0L)
            port.members["c1"] = FamilyMemberEntity("c1", "CHILD", "小明", null, true, 0L)
        }

        suspend fun adminAuthority(): TurnAuthority {
            val result = auth.unlockAdmin("g1", "123456") as GuardianUnlockResult.Success
            return TurnAuthority.localGuardian("g1", result.grant)
        }
    }

    @Test fun adminGrantCanAddSecondGuardianWithPinAndLink() = runBlocking {
        val f = Fixture()
        f.setUp()

        val added = f.service.addGuardian(f.adminAuthority(), "妈妈", "654321", "c1", "妈妈")

        assertEquals("GUARDIAN", added.role)
        assertEquals("妈妈", added.displayName)
        assertEquals("妈妈", added.relationshipLabel)
        assertTrue(f.port.links.contains(added.id to "c1"))
        assertTrue(f.auth.unlock(added.id, "654321") is GuardianUnlockResult.Success)
        assertEquals("family.member.add_guardian", f.port.logs.single().second)
    }

    @Test fun defaultGrantWithoutMemberAdminCannotAddGuardian() = runBlocking {
        val f = Fixture()
        f.setUp()
        val result = f.auth.unlock("g1", "123456") as GuardianUnlockResult.Success
        val authority = TurnAuthority.localGuardian("g1", result.grant)

        val failure = runCatching { f.service.addGuardian(authority, "妈妈", "654321", "c1") }.exceptionOrNull()

        assertTrue(failure is CapabilityDeniedException)
        assertEquals(CapabilityDenial.GRANT_SCOPE_MISSING, (failure as CapabilityDeniedException).code)
        assertEquals(2, f.port.members.size)
    }

    @Test fun childCannotAddGuardian() = runBlocking {
        val f = Fixture()
        f.setUp()
        val failure = runCatching {
            f.service.addGuardian(TurnAuthority.localChild("c1"), "妈妈", "654321", "c1")
        }.exceptionOrNull()
        assertTrue(failure is CapabilityDeniedException)
    }

    @Test fun setMemberActiveProtectsOwnerAndWorksForGuardian() = runBlocking {
        val f = Fixture()
        f.setUp()
        f.port.members["g2"] = FamilyMemberEntity("g2", "GUARDIAN", "妈妈", null, true, 0L)
        val authority = f.adminAuthority()

        assertTrue(runCatching { f.service.setMemberActive(authority, "g1", false) }.isFailure)
        f.service.setMemberActive(authority, "g2", false)
        assertEquals(false, f.port.members["g2"]!!.active)
        f.service.setMemberActive(authority, "g2", true)
        assertEquals(true, f.port.members["g2"]!!.active)
    }
}