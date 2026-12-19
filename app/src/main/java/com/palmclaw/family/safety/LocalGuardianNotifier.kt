package com.palmclaw.family.safety

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.palmclaw.family.ui.GuardianCenterActivity

/**
 * Local-only guardian safety alert sink.
 *
 * Uses its own high-importance channel. The notification never carries child details: the public
 * (lock screen) version is only "重要提醒，请打开 PalmClaw", and even the unlocked notification
 * just points at the guardian center. Detailed evidence is read after GuardianCenterActivity
 * unlock. Missing POST_NOTIFICATIONS degrades to a safe false so the dispatcher retries.
 */
class LocalGuardianNotifier(context: Context) : GuardianAlertSender {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    @SuppressLint("MissingPermission")
    override suspend fun send(guardianId: String, message: GuardianAlertMessage): Boolean {
        return try {
            if (!canPost()) return false
            ensureChannel()
            NotificationManagerCompat.from(appContext).notify(
                notificationId(message.signalId),
                buildNotification(message.signalId)
            )
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun canPost(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(appContext).areNotificationsEnabled()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH).apply {
                description = "PalmClaw 家长安全提醒"
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }
        )
    }

    private fun buildNotification(signalId: String): Notification {
        val openIntent = Intent(appContext, GuardianCenterActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_SAFETY_SIGNAL_ID, signalId)
        }
        val contentIntent = PendingIntent.getActivity(
            appContext,
            notificationId(signalId),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val publicVersion = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(PUBLIC_TITLE)
            .build()
        return NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(PRIVATE_TITLE)
            .setContentText(PRIVATE_TEXT)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()
    }

    private fun notificationId(signalId: String): Int = signalId.hashCode()

    companion object {
        const val CHANNEL_ID = "palmclaw_guardian_safety"
        const val CHANNEL_NAME = "PalmClaw 家长安全提醒"
        const val EXTRA_SAFETY_SIGNAL_ID = "palmclaw.family.SAFETY_SIGNAL_ID"
        const val PUBLIC_TITLE = "重要提醒，请打开 PalmClaw"
        const val PRIVATE_TITLE = "PalmClaw 家长提醒"
        const val PRIVATE_TEXT = "有新的安全提醒，请打开家长中心查看详情。"
    }
}