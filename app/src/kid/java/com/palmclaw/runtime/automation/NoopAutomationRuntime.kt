package com.palmclaw.runtime.automation

import com.palmclaw.cron.CronJob
import com.palmclaw.cron.CronJobUpdate
import com.palmclaw.cron.CronPayload
import com.palmclaw.cron.CronSchedule
import com.palmclaw.cron.CronServiceStatus

internal class DisabledCronRuntimeService : CronRuntimeService {
    override var onJob: (suspend (CronJob) -> String?)? = null
    override var onLog: ((String) -> Unit)? = null

    override fun updatePolicy(minEveryMs: Long, maxJobs: Int, logEnabled: Boolean) = Unit
    override fun start() = Unit
    override fun stop() = Unit
    override fun close() = Unit
    override fun isExecutingJob(): Boolean = false

    override suspend fun listJobs(includeDisabled: Boolean): List<CronJob> = emptyList()

    override suspend fun getJob(jobId: String): CronJob? = null

    override suspend fun addJob(
        name: String,
        schedule: CronSchedule,
        payload: CronPayload,
        deleteAfterRun: Boolean
    ): CronJob = unsupported()

    override suspend fun updateJob(jobId: String, update: CronJobUpdate): CronJob? = null
    override suspend fun removeJob(jobId: String): Boolean = false
    override suspend fun enableJob(jobId: String, enabled: Boolean): CronJob? = null
    override suspend fun runJob(jobId: String, force: Boolean): Boolean = false

    override suspend fun status(): CronServiceStatus = CronServiceStatus(
        enabled = false,
        jobs = 0,
        nextWakeAtMs = null,
        minEveryMs = 60_000L,
        maxJobs = 0
    )

    override suspend fun processDueJobs() = Unit
    override suspend fun onSystemResync() = Unit

    private fun <T> unsupported(): T =
        throw UnsupportedOperationException("Cron automation is not available in kid edition")
}

internal object DisabledCronLogAccess : CronLogAccess {
    override fun append(raw: String) = Unit
    override fun readRecent(maxLines: Int): String = ""
    override fun clear() = Unit
}

internal object DisabledHeartbeatRuntimeScheduler : HeartbeatRuntimeScheduler {
    override fun updateConfig(enabled: Boolean, intervalSeconds: Long) = Unit
    override fun start() = Unit
    override fun stop() = Unit
    override fun armNextAlarm(timestampMs: Long) = Unit
}
