package com.example.core.epg

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.Nisou4kApp
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Receives scheduled EPG reminders and displays a tap-to-watch notification,
 * and reschedules pending reminders after device reboot.
 */
class EpgReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val app = context.applicationContext as? Nisou4kApp ?: return

        if (action == Intent.ACTION_BOOT_COMPLETED) {
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    runCatching { app.container.epgRepository.rescheduleAllPendingReminders() }
                } finally {
                    pendingResult.finish()
                }
            }
            return
        }

        if (action == EpgReminderScheduler.ACTION_TRIGGER_REMINDER) {
            val reminderId = intent.getLongExtra(EpgReminderScheduler.EXTRA_REMINDER_ID, -1L)
            val requestCode = intent.getIntExtra(EpgReminderScheduler.EXTRA_REQUEST_CODE, 0)
            val subId = intent.getLongExtra(EpgReminderScheduler.EXTRA_SUB_ID, -1L)
            val mediaItemId = intent.getStringExtra(EpgReminderScheduler.EXTRA_MEDIA_ITEM_ID).orEmpty()
            val channelTitle = intent.getStringExtra(EpgReminderScheduler.EXTRA_CHANNEL_TITLE).orEmpty()
            val programTitle = intent.getStringExtra(EpgReminderScheduler.EXTRA_PROGRAM_TITLE).orEmpty()
            val startMs = intent.getLongExtra(EpgReminderScheduler.EXTRA_START_EPOCH_MS, 0L)

            val scheduler = EpgReminderScheduler(context)
            scheduler.ensureNotificationChannel()

            val canNotify = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED

            if (canNotify && programTitle.isNotBlank()) {
                val timeStr = if (startMs > 0L) {
                    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(startMs))
                } else ""
                val openIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra(EXTRA_OPEN_SUB_ID, subId)
                    putExtra(EXTRA_OPEN_ITEM_ID, mediaItemId)
                }
                val contentPending = PendingIntent.getActivity(
                    context,
                    requestCode,
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val bodyText = if (timeStr.isNotBlank()) "$channelTitle · $timeStr" else channelTitle
                val notification = NotificationCompat.Builder(context, EpgReminderScheduler.CHANNEL_ID)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle(programTitle)
                    .setContentText(bodyText)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setAutoCancel(true)
                    .setContentIntent(contentPending)
                    .build()
                runCatching {
                    NotificationManagerCompat.from(context).notify(requestCode, notification)
                }
            }

            if (reminderId > 0L) {
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        runCatching { app.container.epgRepository.cancelReminder(reminderId) }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_OPEN_SUB_ID = "nisou4k_open_sub_id"
        const val EXTRA_OPEN_ITEM_ID = "nisou4k_open_item_id"
    }
}
