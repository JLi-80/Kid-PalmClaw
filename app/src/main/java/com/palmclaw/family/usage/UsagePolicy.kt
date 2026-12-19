package com.palmclaw.family.usage

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** A permitted window. startMinute is inclusive, endMinute is exclusive; overnight windows are allowed. */
data class LocalTimeWindow(
    val dayMask: Int,
    val startMinute: Int,
    val endMinute: Int
) {
    init {
        require(startMinute in 0..1439) { "startMinute out of range" }
        require(endMinute in 0..1440) { "endMinute out of range" }
        require(startMinute != endMinute) { "A window must have positive length" }
        require(dayMask in 1..127) { "dayMask must select at least one weekday" }
    }

    fun contains(now: LocalDateTime): Boolean {
        val minute = now.hour * 60 + now.minute
        if (startMinute < endMinute) {
            return now.daySelected() && minute in startMinute until endMinute
        }
        // Overnight: the tail after midnight belongs to the previous day's window.
        return (now.daySelected() && minute >= startMinute) ||
            (now.minusDays(1).daySelected() && minute < endMinute)
    }

    private fun LocalDateTime.daySelected(): Boolean =
        (dayMask and (1 shl (dayOfWeek.value - 1))) != 0
}

data class UsagePolicy(
    val childId: String,
    val enabled: Boolean,
    val dailyMinutes: Int,
    val allowedWindows: List<LocalTimeWindow> = emptyList()
) {
    init { require(dailyMinutes in 0..1440) { "dailyMinutes out of range" } }
    val dailyLimitMs: Long get() = dailyMinutes.toLong() * 60_000L
}

enum class UsageState { DISABLED, ALLOWED, WARNING, EXHAUSTED, OUTSIDE_WINDOW }

data class UsageDecision(
    val state: UsageState,
    val remainingMs: Long?
) {
    val allowed: Boolean get() = state != UsageState.EXHAUSTED && state != UsageState.OUTSIDE_WINDOW
}

/** Pure evaluator: no Android imports so boundary logic is unit-testable. */
class UsageEvaluator(
    private val warnAtMs: Long = DEFAULT_WARN_AT_MS,
    private val zoneId: ZoneId = ZoneId.systemDefault()
) {
    fun evaluate(policy: UsagePolicy, usedMs: Long, now: LocalDateTime): UsageDecision {
        if (!policy.enabled) return UsageDecision(UsageState.DISABLED, null)
        if (policy.allowedWindows.isNotEmpty() && policy.allowedWindows.none { it.contains(now) }) {
            return UsageDecision(UsageState.OUTSIDE_WINDOW, maxOf(0L, policy.dailyLimitMs - usedMs))
        }
        val remaining = policy.dailyLimitMs - usedMs
        return when {
            remaining <= 0L -> UsageDecision(UsageState.EXHAUSTED, 0L)
            remaining <= warnAtMs -> UsageDecision(UsageState.WARNING, remaining)
            else -> UsageDecision(UsageState.ALLOWED, remaining)
        }
    }

    fun evaluate(policy: UsagePolicy, usedMs: Long, instant: Instant): UsageDecision =
        evaluate(policy, usedMs, LocalDateTime.ofInstant(instant, zoneId))

    /** Split an active-time interval at local midnight; pieces are ordered by local date. */
    fun splitAcrossLocalMidnight(startEpochMs: Long, endEpochMs: Long): List<Pair<LocalDate, Long>> {
        if (endEpochMs <= startEpochMs) return emptyList()
        val start = Instant.ofEpochMilli(startEpochMs).atZone(zoneId)
        val out = mutableListOf<Pair<LocalDate, Long>>()
        var cursor = startEpochMs
        while (cursor < endEpochMs) {
            val date = Instant.ofEpochMilli(cursor).atZone(zoneId).toLocalDate()
            val nextMidnight = date.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
            val pieceEnd = minOf(endEpochMs, nextMidnight)
            if (pieceEnd > cursor) out += date to (pieceEnd - cursor)
            cursor = pieceEnd
        }
        return out
    }

    fun dayMaskOf(vararg days: DayOfWeek): Int = days.fold(0) { mask, d -> mask or (1 shl (d.value - 1)) }

    companion object { const val DEFAULT_WARN_AT_MS = 5 * 60_000L }
}

interface UsageLedger {
    suspend fun getUsedMs(childId: String, date: LocalDate): Long
    suspend fun addUsedMs(childId: String, date: LocalDate, deltaMs: Long)
    suspend fun listExtensionsMinutes(childId: String, date: LocalDate): Int
    suspend fun addExtension(childId: String, date: LocalDate, minutes: Int, grantedByMemberId: String)
}

class InMemoryUsageLedger : UsageLedger {
    private val used = mutableMapOf<Pair<String, LocalDate>, Long>()
    private val extensions = mutableMapOf<Pair<String, LocalDate>, Int>()
    override suspend fun getUsedMs(childId: String, date: LocalDate): Long = used[childId to date] ?: 0L
    override suspend fun addUsedMs(childId: String, date: LocalDate, deltaMs: Long) {
        if (deltaMs > 0) used[childId to date] = (used[childId to date] ?: 0L) + deltaMs
    }
    override suspend fun listExtensionsMinutes(childId: String, date: LocalDate): Int =
        extensions[childId to date] ?: 0
    override suspend fun addExtension(childId: String, date: LocalDate, minutes: Int, grantedByMemberId: String) {
        require(minutes > 0)
        extensions[childId to date] = (extensions[childId to date] ?: 0) + minutes
    }
}

class UsageBlockedException(val state: UsageState) : IllegalStateException("USAGE_BLOCKED:${state.name}")
