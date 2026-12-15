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
        val workflow = store.workflows.find { it.id == id }
        Log.i("SleepAlarm", "Alarm fired for workflow $id (found=${workflow != null})")
        if (workflow != null && workflow.trigger.once) store.upsert(workflow.copy(enabled = false))
        Scheduler.reschedule(context, maxOf(at, System.currentTimeMillis()) + 1000)
        if (workflow != null && workflow.enabled) Runner.run(context, workflow)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Log.i("SleepAlarm", "Rescheduling after ${intent.action}")
        Scheduler.reschedule(context)
        Monitor.sync(context)
    }
}

/** The one-tap stop from the notification. */
class StopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        PlayerService.stop(context)
    }
}
