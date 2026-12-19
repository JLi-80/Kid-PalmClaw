package com.palmclaw.runtime

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import com.palmclaw.runtime.alwayson.AlwaysOnRuntimeAccess
import com.palmclaw.runtime.alwayson.AlwaysOnTrigger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * AlarmManager-based Always-on watchdog. Replaces the previous WorkManager worker so the shared
 * classpath no longer needs androidx.work. State flags keep the same SharedPreferences keys.
 */
internal object AlwaysOnHealthCheckWorker {
    private const val TAG = "AlwaysOnHealthWorker"
    private const val STATE_PREFERENCES = "palmclaw_always_on_work_state"
    private const val KEY_TRANSIENT_RECOVERY_SCHEDULED = "transient_recovery_scheduled"
    private const val KEY_WATCHDOG_SCHEDULED = "watchdog_scheduled"
    private const val WATCHDOG_INTERVAL_MS = 15 * 60 * 1000L
    private const val WATCHDOG_REQUEST_CODE = 10071
    private const val RECOVERY_REQUEST_CODE = 10072

    fun ensureScheduled(context: Context) {
        val appContext = context.applicationContext
        val manager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        manager.setInexactRepeating(
            AlarmManager.RTC_WAKEUP,
            System.currentTimeMillis() + WATCHDOG_INTERVAL_MS,
            WATCHDOG_INTERVAL_MS,
            alarmPendingIntent(appContext, AlwaysOnTrigger.WATCHDOG, WATCHDOG_REQUEST_CODE)
        )
        setWatchdogScheduled(appContext, true)
    }

    fun scheduleRecovery(context: Context, delayMillis: Long) {
        val appContext = context.applicationContext
        val manager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val at = System.currentTimeMillis() + delayMillis.coerceAtLeast(0L)
        val pending = alarmPendingIntent(appContext, AlwaysOnTrigger.RECOVERY_DUE, RECOVERY_REQUEST_CODE)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        } else {
            manager.set(AlarmManager.RTC_WAKEUP, at, pending)
        }
        setTransientRecoveryScheduled(appContext, true)
    }

    fun cancelRecovery(context: Context) {
        val appContext = context.applicationContext
        (appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager)?.cancel(
            alarmPendingIntent(appContext, AlwaysOnTrigger.RECOVERY_DUE, RECOVERY_REQUEST_CODE)
        )
        setTransientRecoveryScheduled(appContext, false)
    }

    fun cancelWatchdog(context: Context) {
        val appContext = context.applicationContext
        (appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager)?.cancel(
            alarmPendingIntent(appContext, AlwaysOnTrigger.WATCHDOG, WATCHDOG_REQUEST_CODE)
        )
        setWatchdogScheduled(appContext, false)
    }

    fun cancel(context: Context) {
        cancelRecovery(context)
        cancelWatchdog(context)
    }

    fun isTransientRecoveryScheduled(context: Context): Boolean =
        statePreferences(context).getBoolean(KEY_TRANSIENT_RECOVERY_SCHEDULED, false)

    fun isWatchdogScheduled(context: Context): Boolean =
        statePreferences(context).getBoolean(KEY_WATCHDOG_SCHEDULED, false)

    fun onAlarm(context: Context, trigger: AlwaysOnTrigger) {
        val appContext = context.applicationContext
        if (trigger == AlwaysOnTrigger.RECOVERY_DUE) setTransientRecoveryScheduled(appContext, false)
        CoroutineScope(Dispatchers.Default).launch {
            val completed = reconcileForAlarm(trigger)
            if (!completed && trigger == AlwaysOnTrigger.RECOVERY_DUE) {
                setTransientRecoveryScheduled(appContext, true)
            }
        }
    }

    private suspend fun reconcileForAlarm(trigger: AlwaysOnTrigger): Boolean =
        try {
            AlwaysOnRuntimeAccess.reconcile(trigger)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e(TAG, "Always-on health check failed", error)
            false
        }

    private fun alarmPendingIntent(context: Context, trigger: AlwaysOnTrigger, requestCode: Int): PendingIntent {
        val intent = Intent(context, AlwaysOnHealthCheckReceiver::class.java).apply {
            action = when (trigger) {
                AlwaysOnTrigger.RECOVERY_DUE -> ACTION_RECOVERY
                else -> ACTION_WATCHDOG
            }
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun setTransientRecoveryScheduled(context: Context, scheduled: Boolean) {
        statePreferences(context).edit().putBoolean(KEY_TRANSIENT_RECOVERY_SCHEDULED, scheduled).apply()
    }

    private fun setWatchdogScheduled(context: Context, scheduled: Boolean) {
        statePreferences(context).edit().putBoolean(KEY_WATCHDOG_SCHEDULED, scheduled).apply()
    }

    private fun statePreferences(context: Context) =
        context.applicationContext.getSharedPreferences(STATE_PREFERENCES, Context.MODE_PRIVATE)

    const val ACTION_WATCHDOG = "com.palmclaw.alwayson.HEALTH_CHECK_WATCHDOG"
    const val ACTION_RECOVERY = "com.palmclaw.alwayson.HEALTH_CHECK_RECOVERY"
}