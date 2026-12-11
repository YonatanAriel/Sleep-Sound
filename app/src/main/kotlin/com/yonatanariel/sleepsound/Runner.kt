package com.yonatanariel.sleepsound

import android.content.Context
import com.yonatanariel.sleepsound.core.PlaySound
import com.yonatanariel.sleepsound.core.Workflow

/** Carries out a workflow's action. A new action type gets its branch here. */
object Runner {
    fun run(context: Context, workflow: Workflow) {
        when (workflow.action) {
            is PlaySound -> PlayerService.start(context, workflow.id)
        }
    }
}
