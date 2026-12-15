package com.yonatanariel.sleepsound

import android.content.Context
import android.util.Log
import com.yonatanariel.sleepsound.core.AutoTap
import com.yonatanariel.sleepsound.core.Describe
import com.yonatanariel.sleepsound.core.Event
import com.yonatanariel.sleepsound.core.Notify
import com.yonatanariel.sleepsound.core.PlaySound
import com.yonatanariel.sleepsound.core.RingerMode
import com.yonatanariel.sleepsound.core.Rules
import com.yonatanariel.sleepsound.core.Workflow

/** Carries out a workflow's action. A new action type gets its branch here. */
object Runner {
    private const val TAG = "SleepRunner"

    /** Runs [workflow] if its conditions hold now. */
    fun run(context: Context, workflow: Workflow) {
        if (!Rules.allow(workflow, Device.state(context))) {
            Log.i(TAG, "Workflow ${workflow.id} skipped: ${Describe.conditions(workflow.conditions)} is not true now")
            return
        }
        Log.i(TAG, "Running workflow ${workflow.id}: ${Describe.trigger(workflow.trigger)}")
        when (val action = workflow.action) {
            is PlaySound -> PlayerService.start(context, workflow.id)
            // Taps happen in TapService while the app is on screen; nothing to do at the moment it opens.
            is AutoTap -> Unit
            is Notify -> Reminders.post(context, workflow.id, action.title, action.text)
            is RingerMode -> Ringer.apply(context, action.mode)
        }
    }

    /** Runs every workflow that [event] fires. */
    fun onEvent(context: Context, event: Event) {
        val fired = Rules.firedBy(Store(context).workflows, event)
        if (fired.isNotEmpty()) Log.i(TAG, "$event fired ${fired.map { it.id }}")
        fired.forEach { run(context, it) }
    }
}
