package com.palmclaw.family.usage

import com.palmclaw.family.model.FamilyElapsedClock
import com.palmclaw.family.model.FamilyWallClock
import com.palmclaw.storage.dao.FamilyDao
import com.palmclaw.storage.entities.UsagePolicyEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@Serializable
private data class UsageWindowRecord(
    val dayMask: Int,
    val startMinute: Int,
    val endMinute: Int
)

class RoomUsagePolicyStore(private val dao: FamilyDao) : UsagePolicyStore {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun get(childId: String): UsagePolicy {
        val row = dao.getUsagePolicy(childId) ?: return UsagePolicy(childId, false, 0)
        val windows = runCatching {
            json.decodeFromString<List<UsageWindowRecord>>(row.allowedWindowsJson)
        }.getOrDefault(emptyList()).map { LocalTimeWindow(it.dayMask, it.startMinute, it.endMinute) }
        return UsagePolicy(childId, row.enabled, row.dailyMinutes, windows)
    }

    suspend fun put(policy: UsagePolicy) {
        val windows = policy.allowedWindows.map { UsageWindowRecord(it.dayMask, it.startMinute, it.endMinute) }
        dao.putUsagePolicy(
            UsagePolicyEntity(
                childId = policy.childId,
                enabled = policy.enabled,
                dailyMinutes = policy.dailyMinutes,
                allowedWindowsJson = json.encodeToString(windows),
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }
}

interface UsagePolicyStore {
    suspend fun get(childId: String): UsagePolicy
}

class UsageGate(
    private val ledger: UsageLedger,
    private val policies: UsagePolicyStore,
    private val evaluator: UsageEvaluator,
    private val elapsedClock: FamilyElapsedClock,
    private val wallClock: FamilyWallClock,
    private val zoneId: ZoneId = ZoneId.systemDefault()
) {
    suspend fun check(childId: String, now: LocalDateTime = LocalDateTime.now(zoneId)): UsageDecision {
        val policy = policies.get(childId)
        val date = now.toLocalDate()
        val used = ledger.getUsedMs(childId, date)
        val extension = ledger.listExtensionsMinutes(childId, date).toLong() * 60_000L
        // Passing used - extension is equivalent to raising today's limit; evaluator stays pure.
        return evaluator.evaluate(policy, used - extension, now)
    }

    fun begin(childId: String): UsageLease = UsageLease(
        childId = childId,
        ledger = ledger,
        evaluator = evaluator,
        elapsedClock = elapsedClock,
        startedElapsedMs = elapsedClock.nowElapsedMs(),
        startedWallMs = wallClock.nowEpochMs()
    )
}

class UsageLease internal constructor(
    private val childId: String,
    private val ledger: UsageLedger,
    private val evaluator: UsageEvaluator,
    private val elapsedClock: FamilyElapsedClock,
    private val startedElapsedMs: Long,
    private val startedWallMs: Long
) {
    private var settledElapsedMs: Long = startedElapsedMs

    private suspend fun settle() {
        val now = elapsedClock.nowElapsedMs()
        val delta = now - settledElapsedMs
        if (delta <= 0) return
        val segmentStartWall = startedWallMs + (settledElapsedMs - startedElapsedMs)
        val segmentEndWall = startedWallMs + (now - startedElapsedMs)
        evaluator.splitAcrossLocalMidnight(segmentStartWall, segmentEndWall).forEach { (date, ms) ->
            ledger.addUsedMs(childId, date, ms)
        }
        settledElapsedMs = now
    }

    suspend fun checkpoint() = settle()
    suspend fun finish() = settle()
}

fun usagePolicyToJson(policy: UsagePolicy): String = Json.encodeToString(
    policy.allowedWindows.map { UsageWindowRecord(it.dayMask, it.startMinute, it.endMinute) }
)