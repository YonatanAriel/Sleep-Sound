package com.yonatanariel.sleepsound

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.util.Log
import com.yonatanariel.sleepsound.core.Busy
import com.yonatanariel.sleepsound.core.CalendarTrigger
import com.yonatanariel.sleepsound.core.Event
import com.yonatanariel.sleepsound.core.Meetings

/**
 * Keeps one exact alarm on the next moment a calendar event starts or ends, for [CalendarTrigger]
 * workflows. All-day events, free-time events and events you declined don't count.
 */
object MeetingWatch {
    private const val TAG = "SleepMeetings"
    const val EXTRA_STARTED = "started"
    const val EXTRA_AT = "at"

    fun canRead(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun events(context: Context, from: Long, to: Long): List<Busy> {
        if (!canRead(context)) return emptyList()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, from)
            ContentUris.appendId(it, to)
        }.build()
        val cols = arrayOf(
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.AVAILABILITY,
            CalendarContract.Instances.SELF_ATTENDEE_STATUS,
        )
        val out = mutableListOf<Busy>()
        try {
            context.contentResolver.query(uri, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    if (c.getInt(2) != 0) continue
                    if (c.getInt(3) == CalendarContract.Events.AVAILABILITY_FREE) continue
                    if (c.getInt(4) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) continue
                    out += Busy(c.getLong(0), c.getLong(1))
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not read the calendar: $e")
        }
        return out
    }

    /** Sets the alarm for the next start or end after [fromMillis], or clears it. */
    fun arm(context: Context, fromMillis: Long = System.currentTimeMillis()) {
        val am = context.getSystemService(AlarmManager::class.java)
        val wanted = Store(context).workflows.any { it.enabled && it.trigger is CalendarTrigger }
        val now = maxOf(fromMillis, System.currentTimeMillis())
        val next = if (wanted && canRead(context)) {
            Meetings.nextChange(events(context, now - 86_400_000L, now + 8 * 86_400_000L), now)
        } else null
        if (next == null) {
            am.cancel(operation(context, false, 0))
            return
        }
        val op = operation(context, next.second, next.first)
        try {
            if (Scheduler.canExact(context)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.first, op)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.first, op)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.first, op)
        }
        Log.i(TAG, "Next calendar ${if (next.second) "start" else "end"} at ${next.first}")
    }

    private fun operation(context: Context, started: Boolean, at: Long): PendingIntent =
        PendingIntent.getBroadcast(
            context, 6,
            Intent(context, MeetingReceiver::class.java).putExtra(EXTRA_STARTED, started).putExtra(EXTRA_AT, at),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}

class MeetingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val started = intent.getBooleanExtra(MeetingWatch.EXTRA_STARTED, true)
        val at = intent.getLongExtra(MeetingWatch.EXTRA_AT, System.currentTimeMillis())
        Log.i("SleepMeetings", "Calendar event ${if (started) "started" else "ended"}")
        MeetingWatch.arm(context, at + 1)
        Runner.onEvent(context, Event.Meeting(started))
    }
}
