package com.palmclaw.cron

data class CronSchedule(
    val kind: String,
    val atMs: Long? = null,
    val everyMs: Long? = null,
    val expr: String? = null,
    val tz: String? = null
)

data class CronPayload(
    val kind: String = "agent_turn",
    val message: String = "",
    val deliver: Boolean = false,
    val channel: String? = null,
    val to: String? = null,
    val sessionId: String? = null
)

data class CronJobState(
    val nextRunAtMs: Long? = null,
    val lastRunAtMs: Long? = null,
    val lastStatus: String? = null,
    val lastError: String? = null
)

data class CronJob(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val schedule: CronSchedule,
    val payload: CronPayload = CronPayload(),
    val state: CronJobState = CronJobState(),
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val deleteAfterRun: Boolean = false
)

data class CronServiceStatus(
    val enabled: Boolean,
    val jobs: Int,
    val nextWakeAtMs: Long?,
    val minEveryMs: Long,
    val maxJobs: Int
)

object CronKinds {
    const val AT = "at"
    const val EVERY = "every"
    const val CRON = "cron"
}

object CronStatus {
    const val OK = "ok"
    const val ERROR = "error"
}

data class CronConfigUpdate(
    val enabled: Boolean? = null,
    val minEveryMs: Long? = null,
    val maxJobs: Int? = null
)

sealed interface CronFieldUpdate<out T> {
    data object Unchanged : CronFieldUpdate<Nothing>
    data class Set<T>(val value: T) : CronFieldUpdate<T>
}

data class CronJobUpdate(
    val name: CronFieldUpdate<String> = CronFieldUpdate.Unchanged,
    val enabled: CronFieldUpdate<Boolean> = CronFieldUpdate.Unchanged,
    val schedule: CronFieldUpdate<CronSchedule> = CronFieldUpdate.Unchanged,
    val message: CronFieldUpdate<String> = CronFieldUpdate.Unchanged,
    val deliver: CronFieldUpdate<Boolean> = CronFieldUpdate.Unchanged,
    val channel: CronFieldUpdate<String?> = CronFieldUpdate.Unchanged,
    val to: CronFieldUpdate<String?> = CronFieldUpdate.Unchanged,
    val sessionId: CronFieldUpdate<String?> = CronFieldUpdate.Unchanged,
    val deleteAfterRun: CronFieldUpdate<Boolean> = CronFieldUpdate.Unchanged
) {
    fun hasChanges(): Boolean = listOf(
        name,
        enabled,
        schedule,
        message,
        deliver,
        channel,
        to,
        sessionId,
        deleteAfterRun
    ).any { it !== CronFieldUpdate.Unchanged }
}
