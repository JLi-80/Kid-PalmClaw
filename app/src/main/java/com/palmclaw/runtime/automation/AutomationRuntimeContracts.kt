package com.palmclaw.runtime.automation

import com.palmclaw.cron.CronJob
import com.palmclaw.cron.CronPayload
import com.palmclaw.cron.CronSchedule
import com.palmclaw.cron.CronServiceStatus
import com.palmclaw.cron.CronJobUpdate

interface CronRuntimeScheduler {
    var onJob: (suspend (CronJob) -> String?)?
    var onLog: ((String) -> Unit)?

    fun updatePolicy(minEveryMs: Long, maxJobs: Int, logEnabled: Boolean)
    fun start()
    fun stop()
    suspend fun processDueJobs()
    suspend fun onSystemResync()
}

/** Process-owned cron runtime contract; concrete scheduling stays in the full flavor. */
interface CronRuntimeService : CronRuntimeScheduler {
    fun close()
    fun isExecutingJob(): Boolean

    suspend fun listJobs(includeDisabled: Boolean = false): List<CronJob>
    suspend fun getJob(jobId: String): CronJob?
    suspend fun addJob(
        name: String,
        schedule: CronSchedule,
        payload: CronPayload,
        deleteAfterRun: Boolean = false
    ): CronJob
    suspend fun updateJob(jobId: String, update: CronJobUpdate): CronJob?
    suspend fun removeJob(jobId: String): Boolean
    suspend fun enableJob(jobId: String, enabled: Boolean = true): CronJob?
    suspend fun runJob(jobId: String, force: Boolean = false): Boolean
    suspend fun status(): CronServiceStatus
}

interface CronLogAccess {
    fun append(raw: String)
    fun readRecent(maxLines: Int = 300): String
    fun clear()
}

interface HeartbeatRuntimeScheduler {
    fun updateConfig(enabled: Boolean, intervalSeconds: Long)
    fun start()
    fun stop()
    fun armNextAlarm(timestampMs: Long)
}
