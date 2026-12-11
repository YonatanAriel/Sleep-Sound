package com.yonatanariel.sleepsound

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val store = Store(context)
        val id = intent.getLongExtra(Scheduler.EXTRA_ID, -1)
        val at = intent.getLongExtra(Scheduler.EXTRA_AT, System.currentTimeMillis())
        val schedule = store.schedules.find { it.id == id }
        Log.i("SleepAlarm", "Alarm fired for schedule $id (found=${schedule != null})")
        if (schedule != null && schedule.isOnce) store.upsert(schedule.copy(enabled = false))
        Scheduler.reschedule(context, maxOf(at, System.currentTimeMillis()) + 1000)
        if (schedule != null && schedule.enabled) PlayerService.start(context)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Log.i("SleepAlarm", "Rescheduling after ${intent.action}")
        Scheduler.reschedule(context)
    }
}

/** The one-tap stop from the notification. */
class StopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        PlayerService.stop(context)
    }
}
