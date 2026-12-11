package com.yonatanariel.sleepsound

import android.content.Context
import com.yonatanariel.sleepsound.core.PlaySound
import com.yonatanariel.sleepsound.core.Sound
import com.yonatanariel.sleepsound.core.TimeTrigger
import com.yonatanariel.sleepsound.core.Workflow

/** Settings and workflows, kept in SharedPreferences. */
class Store(context: Context) {
    private val p = context.applicationContext.getSharedPreferences("sleep_sound", Context.MODE_PRIVATE)

    var fileUri: String?
        get() = p.getString("file_uri", null)
        set(v) { p.edit().putString("file_uri", v).commit() }

    var fileName: String?
        get() = p.getString("file_name", null)
        set(v) { p.edit().putString("file_name", v).commit() }

    var volumePercent: Int
        get() = p.getInt("volume", 30)
        set(v) { p.edit().putInt("volume", v.coerceIn(0, 100)).commit() }

    var fadeIn: Boolean
        get() = p.getBoolean("fade_in", true)
        set(v) { p.edit().putBoolean("fade_in", v).commit() }

    var loop: Boolean
        get() = p.getBoolean("loop", false)
        set(v) { p.edit().putBoolean("loop", v).commit() }

    var stopAfterMinutes: Int
        get() = p.getInt("stop_after", 0)
        set(v) { p.edit().putInt("stop_after", v).commit() }

    var askedNotifications: Boolean
        get() = p.getBoolean("asked_notifications", false)
        set(v) { p.edit().putBoolean("asked_notifications", v).commit() }

    /** When the next alarm is set for (epoch ms), 0 if none. */
    var nextAt: Long
        get() = p.getLong("next_at", 0)
        set(v) { p.edit().putLong("next_at", v).commit() }

    var nextExact: Boolean
        get() = p.getBoolean("next_exact", true)
        set(v) { p.edit().putBoolean("next_exact", v).commit() }

    /** The sound settings on the main screen, used by workflows that don't carry their own. */
    val sharedSound: Sound
        get() = Sound(fileUri, fileName, volumePercent, fadeIn, loop, stopAfterMinutes)

    /** The sound a workflow should play: its own settings, or the shared ones. */
    fun soundFor(workflowId: Long): Sound {
        val action = workflows.find { it.id == workflowId }?.action
        return (action as? PlaySound)?.sound ?: sharedSound
    }

    var workflows: List<Workflow>
        get() {
            p.getString("workflows", null)?.let { return Codec.decode(it) }
            // Version 1 kept plain schedules; turn them into sound workflows once.
            val old = p.getString("schedules", null) ?: return emptyList()
            val migrated = Codec.decodeV1(old)
            p.edit().putString("workflows", Codec.encode(migrated)).remove("schedules").commit()
            return migrated
        }
        set(v) { p.edit().putString("workflows", Codec.encode(v)).commit() }

    fun upsert(w: Workflow) {
        val list = workflows.toMutableList()
        val i = list.indexOfFirst { it.id == w.id }
        if (i >= 0) list[i] = w else list += w
        workflows = list.sortedWith(compareBy({ (it.trigger as? TimeTrigger)?.hour ?: 99 }, { (it.trigger as? TimeTrigger)?.minute ?: 0 }, { it.id }))
    }

    fun remove(id: Long) {
        workflows = workflows.filterNot { it.id == id }
    }

    fun newId(): Long = (workflows.maxOfOrNull { it.id } ?: 0L) + 1
}
