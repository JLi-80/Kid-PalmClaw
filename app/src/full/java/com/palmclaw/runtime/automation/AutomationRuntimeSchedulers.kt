package com.palmclaw.runtime.automation

import com.palmclaw.cron.CronJob

internal class CronServiceRuntimeScheduler(
    private val service: CronRuntimeScheduler
) : CronRuntimeScheduler {
    override var onJob: (suspend (CronJob) -> String?)?
        get() = service.onJob
        set(value) {
            service.onJob = value
        }

    override var onLog: ((String) -> Unit)?
        get() = service.onLog
        set(value) {
            service.onLog = value
        }

    override fun updatePolicy(minEveryMs: Long, maxJobs: Int, logEnabled: Boolean) {
        service.updatePolicy(minEveryMs, maxJobs, logEnabled)
    }

    override fun start() = service.start()
    override fun stop() = service.stop()
    override suspend fun processDueJobs() = service.processDueJobs()
    override suspend fun onSystemResync() = service.onSystemResync()
}

internal class HeartbeatServiceRuntimeScheduler(
    private val service: HeartbeatRuntimeScheduler
) : HeartbeatRuntimeScheduler {
    override fun updateConfig(enabled: Boolean, intervalSeconds: Long) {
        service.updateConfig(enabled, intervalSeconds)
    }

    override fun start() = service.start()
    override fun stop() = service.stop()
    override fun armNextAlarm(timestampMs: Long) = service.armNextAlarm(timestampMs)
}
