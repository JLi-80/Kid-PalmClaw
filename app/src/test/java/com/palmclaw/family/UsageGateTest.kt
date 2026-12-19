package com.palmclaw.family

import com.palmclaw.family.model.FamilyElapsedClock
import com.palmclaw.family.model.FamilyWallClock
import com.palmclaw.family.usage.InMemoryUsageLedger
import com.palmclaw.family.usage.UsageEvaluator
import com.palmclaw.family.usage.UsageGate
import com.palmclaw.family.usage.UsagePolicy
import com.palmclaw.family.usage.UsagePolicyStore
import com.palmclaw.family.usage.UsageState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class UsageGateTest {
    @Test fun extensionRaisesTodaysLimitAndLeasePostsMonotonicTime() = runBlocking {
        var elapsed = 0L
        var wall = LocalDateTime.of(2026, 12, 14, 10, 0).atZone(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli()
        val zone = ZoneId.of("Asia/Shanghai")
        val ledger = InMemoryUsageLedger()
        val store = object : UsagePolicyStore {
            override suspend fun get(childId: String) = UsagePolicy(childId, true, 30)
        }
        val gate = UsageGate(
            ledger, store, UsageEvaluator(zoneId = zone),
            FamilyElapsedClock { elapsed }, FamilyWallClock { wall }, zone
        )
        val date = LocalDate.of(2026, 12, 14)
        ledger.addUsedMs("kid", date, 30 * 60_000L)
        assertEquals(UsageState.EXHAUSTED, gate.check("kid", LocalDateTime.of(2026, 12, 14, 10, 0)).state)
        ledger.addExtension("kid", date, 10, "parent")
        assertEquals(UsageState.ALLOWED, gate.check("kid", LocalDateTime.of(2026, 12, 14, 10, 0)).state)

        val lease = gate.begin("kid")
        elapsed += 60_000L
        wall += 60_000L
        lease.finish()
        assertEquals(31 * 60_000L, ledger.getUsedMs("kid", date))
    }
}