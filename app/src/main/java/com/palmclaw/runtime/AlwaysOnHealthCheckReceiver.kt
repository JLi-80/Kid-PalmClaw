package com.palmclaw.runtime

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.palmclaw.runtime.alwayson.AlwaysOnTrigger

class AlwaysOnHealthCheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val trigger = when (intent?.action) {
            AlwaysOnHealthCheckWorker.ACTION_RECOVERY -> AlwaysOnTrigger.RECOVERY_DUE
            AlwaysOnHealthCheckWorker.ACTION_WATCHDOG -> AlwaysOnTrigger.WATCHDOG
            else -> return
        }
        AlwaysOnHealthCheckWorker.onAlarm(context, trigger)
    }
}