package com.palmclaw.cron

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
 * Lightweight alarm-triggered cron dispatcher. Replaces WorkManager in the shared classpath:
 * the alarm/boot receivers already wake us, and this runs the same supervisor call on an IO scope.
 */
internal object CronDispatchWorker {
    private const val TAG = "CronDispatchWorker"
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
        try {
            if (ConfigStore(appContext).getAlwaysOnConfig().enabled) {
                if (!AlwaysOnRuntimeAccess.reconcile(AlwaysOnTrigger.WATCHDOG)) {
                    Log.w(TAG, "Always-on coordinator unavailable; continuing cron processing")
                }
            }
            GatewayRuntimeSupervisor.processDueCronJobs(appContext, resync = mode == MODE_RESYNC)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e(TAG, "Cron dispatch failed mode=$mode", error)
        }
    }
}