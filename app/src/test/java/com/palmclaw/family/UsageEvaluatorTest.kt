package com.palmclaw.family

import com.palmclaw.family.usage.LocalTimeWindow
import com.palmclaw.family.usage.UsageEvaluator
import com.palmclaw.family.usage.UsagePolicy
import com.palmclaw.family.usage.UsageState
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId

class UsageEvaluatorTest {
    private val evaluator = UsageEvaluator(zoneId = ZoneId.of("Asia/Shanghai"))
    private val monday = LocalDateTime.of(2026, 12, 14, 9, 0)

    @Test fun disabledPolicyNeverBlocks() {
        assertEquals(UsageState.DISABLED, evaluator.evaluate(UsagePolicy("kid", false, 30), 99_999_999L, monday).state)
    }

    @Test fun remainingBoundaryWarnsAndExhausts() {
        val policy = UsagePolicy("kid", true, 30)
        assertEquals(UsageState.ALLOWED, evaluator.evaluate(policy, 0L, monday).state)
        assertEquals(UsageState.WARNING, evaluator.evaluate(policy, 25 * 60_000L, monday).state)
        assertEquals(UsageState.EXHAUSTED, evaluator.evaluate(policy, 30 * 60_000L, monday).state)
    }

    @Test fun allowedWindowIsHalfOpenAndOvernightWindowUsesPreviousDay() {
        val mask = evaluator.dayMaskOf(DayOfWeek.MONDAY)
        val policy = UsagePolicy("kid", true, 30, listOf(LocalTimeWindow(mask, 9 * 60, 10 * 60)))
        assertEquals(UsageState.OUTSIDE_WINDOW, evaluator.evaluate(policy, 0, monday.withHour(10)).state)
        assertEquals(UsageState.ALLOWED, evaluator.evaluate(policy, 0, monday.withHour(9)).state)

        val overnight = UsagePolicy("kid", true, 30, listOf(LocalTimeWindow(1, 22 * 60, 2 * 60)))
        assertEquals(UsageState.ALLOWED, evaluator.evaluate(overnight, 0, LocalDateTime.of(2026, 12, 15, 1, 0)).state)
    }

    @Test fun splitAcrossMidnightCreatesTwoDateBuckets() {
        val start = LocalDateTime.of(2026, 12, 14, 23, 59).atZone(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli()
        val parts = evaluator.splitAcrossLocalMidnight(start, start + 120_000L)
        assertEquals(2, parts.size)
        assertEquals(60_000L, parts[0].second)
        assertEquals(60_000L, parts[1].second)
    }
}