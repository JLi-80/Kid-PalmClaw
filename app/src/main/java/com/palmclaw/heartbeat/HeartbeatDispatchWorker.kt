package com.palmclaw.heartbeat

import android.content.Context
import android.util.Log
import com.palmclaw.config.ConfigStore
import com.palmclaw.runtime.GatewayRuntimeSupervisor
import com.palmclaw.runtime.alwayson.AlwaysOnRuntimeAccess
import com.palmclaw.runtime.alwayson.AlwaysOnTrigger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Lightweight alarm-triggered heartbeat dispatcher. Replaces WorkManager in the shared classpath:
 * the alarm/boot receivers already wake us, and this runs the same supervisor call on an IO scope.
 */
internal object HeartbeatDispatchWorker {
    private const val TAG = "HeartbeatWorker"
    private const val MODE_PROCESS_DUE = "process_due"
    private const val MODE_RESYNC = "resync"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun enqueueProcessDue(context: Context) {
        launch(context, MODE_PROCESS_DUE)
    }

    fun enqueueResync(context: Context) {
        launch(context, MODE_RESYNC)
    }

    private fun launch(context: Context, mode: String) {
        val appContext = context.applicationContext
        scope.launch { run(appContext, mode) }
    }

    private suspend fun run(appContext: Context, mode: String) {
        val configStore = ConfigStore(appContext)
        val heartbeatConfig = configStore.getHeartbeatConfig()
        val heartbeatService = HeartbeatService(appContext).apply {
            updateConfig(enabled = heartbeatConfig.enabled, intervalSeconds = heartbeatConfig.intervalSeconds)
        }
        if (!heartbeatConfig.enabled) {
            heartbeatService.stop()
            Log.d(TAG, "Heartbeat tick mode=$mode ignored: disabled")
            return
        }
        try {
            if (configStore.getAlwaysOnConfig().enabled) {
                if (!AlwaysOnRuntimeAccess.reconcile(AlwaysOnTrigger.WATCHDOG)) {
                    Log.w(TAG, "Always-on coordinator unavailable; continuing heartbeat processing")
                }
            }
            GatewayRuntimeSupervisor.processHeartbeatTick(appContext)
            val latestConfig = ConfigStore(appContext).getHeartbeatConfig()
            heartbeatService.updateConfig(
                enabled = latestConfig.enabled,
                intervalSeconds = latestConfig.intervalSeconds
            )
            if (latestConfig.enabled) {
                val nextAt = System.currentTimeMillis() + latestConfig.intervalSeconds * 1_000L
                heartbeatService.armNextAlarm(nextAt)
            } else {
                heartbeatService.stop()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e(TAG, "Heartbeat tick failed mode=$mode", error)
        }
    }
}