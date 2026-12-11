package com.yonatanariel.sleepsound

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.yonatanariel.sleepsound.core.Timing
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** Keeps exactly one alarm set: the soonest enabled time-based workflow. */
object Scheduler {
    const val EXTRA_ID = "workflow_id"
    const val EXTRA_AT = "at"
    private const val TAG = "SleepScheduler"

    fun canExact(context: Context): Boolean {
        val am = context.getSystemService(AlarmManager::class.java)
        return Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
    }

    /**
     * Sets the alarm for the next workflow after [fromMillis]. Pass the time an alarm just fired
     * so the same minute is never picked twice.
     */
    fun reschedule(context: Context, fromMillis: Long = System.currentTimeMillis()) {
        val store = Store(context)
        val am = context.getSystemService(AlarmManager::class.java)
        val from = ZonedDateTime.ofInstant(Instant.ofEpochMilli(fromMillis), ZoneId.systemDefault())
        val now = ZonedDateTime.now()
        val next = Timing.nextOf(store.workflows, if (from.isAfter(now)) from else now)

        if (next == null) {
            am.cancel(operation(context, -1, 0))
            store.nextAt = 0
            Log.i(TAG, "No timed workflow; alarm cleared")
            return
        }
        val at = next.second.toInstant().toEpochMilli()
        val op = operation(context, next.first.id, at)
        val show = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        var exact = true
        try {
            if (canExact(context)) {
                // Alarm-clock alarms fire on time even in Doze and may start a foreground service.
                am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), op)
            } else {
                exact = false
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, op)
            }
        } catch (e: SecurityException) {
            exact = false
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, op)
        }
        store.nextAt = at
        store.nextExact = exact
        Log.i(TAG, "Alarm set for $at (workflow ${next.first.id}, exact=$exact)")
    }

    private fun operation(context: Context, id: Long, at: Long): PendingIntent =
        PendingIntent.getBroadcast(
            context, 0,
            Intent(context, AlarmReceiver::class.java).putExtra(EXTRA_ID, id).putExtra(EXTRA_AT, at),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}
