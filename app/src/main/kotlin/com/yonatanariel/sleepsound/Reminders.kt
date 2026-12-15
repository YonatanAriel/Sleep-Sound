package com.yonatanariel.sleepsound

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log

/** Reminder notifications, on their own channel with a sound. */
object Reminders {
    private const val TAG = "SleepReminder"
    private const val BASE = 1000

    fun post(context: Context, workflowId: Long, title: String, text: String) {
        Log.i(TAG, "Reminder for workflow $workflowId: $title | $text")
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "Notifications are off; reminder not shown")
            return
        }
        val open = PendingIntent.getActivity(
            context, 4, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val n = Notification.Builder(context, SleepApp.CH_REMINDERS)
            .setSmallIcon(R.drawable.ic_moon)
            .setContentTitle(title)
            .apply { if (text.isNotEmpty()) setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)) }
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java).notify((BASE + workflowId % 100_000).toInt(), n)
    }
}
