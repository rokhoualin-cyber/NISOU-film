package com.example.core.epg

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.R

/**
 * Schedules and cancels local EPG reminder notifications using standard, Play-policy-compliant
 * `AlarmManager.setAndAllowWhileIdle` (no restricted USE_EXACT_ALARM permission required).
 */
class EpgReminderScheduler(private val context: Context) {

    fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.epg_notification_channel_name),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = context.getString(R.string.epg_notification_channel_desc)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    fun schedule(reminder: EpgReminderEntity) {
        ensureNotificationChannel()
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = buildBroadcastIntent(reminder)
        runCatching {
            am.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                reminder.triggerAtEpochMs,
                pending
            )
        }
    }

    fun cancel(requestCode: Int) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, EpgReminderReceiver::class.java).apply {
            action = ACTION_TRIGGER_REMINDER
        }
        val pending = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return
        runCatching { am.cancel(pending) }
        runCatching { pending.cancel() }
    }

    internal fun buildBroadcastIntent(reminder: EpgReminderEntity): PendingIntent {
        val intent = Intent(context, EpgReminderReceiver::class.java).apply {
            action = ACTION_TRIGGER_REMINDER
            putExtra(EXTRA_REMINDER_ID, reminder.id)
            putExtra(EXTRA_REQUEST_CODE, reminder.requestCode)
            putExtra(EXTRA_SUB_ID, reminder.subscriptionId)
            putExtra(EXTRA_MEDIA_ITEM_ID, reminder.mediaItemId)
            putExtra(EXTRA_CHANNEL_TITLE, reminder.channelTitle)
            putExtra(EXTRA_PROGRAM_TITLE, reminder.programTitle)
            putExtra(EXTRA_START_EPOCH_MS, reminder.startEpochMs)
            putExtra(EXTRA_LEAD_MINUTES, reminder.leadMinutes)
        }
        return PendingIntent.getBroadcast(
            context,
            reminder.requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val CHANNEL_ID = "nisou4k_epg_reminders"
        const val ACTION_TRIGGER_REMINDER = "com.aistudio.nisou4k.qrxwzk.EPG_REMINDER"
        const val EXTRA_REMINDER_ID = "epg_reminder_id"
        const val EXTRA_REQUEST_CODE = "epg_request_code"
        const val EXTRA_SUB_ID = "epg_sub_id"
        const val EXTRA_MEDIA_ITEM_ID = "epg_media_item_id"
        const val EXTRA_CHANNEL_TITLE = "epg_channel_title"
        const val EXTRA_PROGRAM_TITLE = "epg_program_title"
        const val EXTRA_START_EPOCH_MS = "epg_start_epoch_ms"
        const val EXTRA_LEAD_MINUTES = "epg_lead_minutes"
    }
}
