package com.palmclaw.runtime.feature

import com.palmclaw.config.HeartbeatConfig

/** Executes automation prompts through the owning GatewayRuntime turn pipeline. */
internal interface AutomationTurnRunner {
    suspend fun runScheduledTurn(
        requestedSessionId: String?,
        prompt: String,
        deliverRemote: Boolean,
        fallbackMessage: String
    ): String?

    suspend fun runHeartbeatTurn(tasks: String): String?
}

internal interface AutomationRuntimeFeature : RuntimeFeature {
    suspend fun processDueCronJobs(resync: Boolean)
    suspend fun triggerHeartbeatNow(): String
    suspend fun processHeartbeatTick(): String?
    fun applyHeartbeatConfig(config: HeartbeatConfig)
    fun armNextHeartbeatAlarm(timestampMs: Long)
}
