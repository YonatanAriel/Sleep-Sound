package com.yonatanariel.sleepsound.core

import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * A workflow is "when [trigger] happens, do [action]".
 *
 * To add a new kind of workflow, add a [Trigger] or an [Action] subtype. Both are sealed, so the
 * compiler points at every place that must handle the new type (the JSON codec and the runner).
 */
data class Workflow(
    val id: Long,
    val trigger: Trigger,
    val action: Action,
    val enabled: Boolean = true,
    val name: String = "",
    /** All of these must hold when the trigger fires, or the action is skipped. */
    val conditions: List<Condition> = emptyList(),
)

/** What starts a workflow. */
sealed interface Trigger {
    /** True when the workflow should turn itself off after firing once. */
    val once: Boolean get() = false
}

/**
 * A trigger the app fires with an exact alarm. Any trigger that implements this is scheduled
 * automatically; triggers that react to events (charging, headphones, etc.) don't implement it.
 */
interface TimedTrigger {
    /** The first moment strictly after [now] when this should fire, or null if never. */
    fun nextAfter(now: ZonedDateTime): ZonedDateTime?
}

/** A time of day and the days it repeats on. No days means it fires once. */
data class TimeTrigger(
    val hour: Int,
    val minute: Int,
    val days: Set<DayOfWeek>,
) : Trigger, TimedTrigger {
    init {
        require(hour in 0..23) { "hour $hour" }
        require(minute in 0..59) { "minute $minute" }
    }

    override val once: Boolean get() = days.isEmpty()

    override fun nextAfter(now: ZonedDateTime): ZonedDateTime? {
        val time = LocalTime.of(hour, minute)
        for (offset in 0L..7L) {
            val date = now.toLocalDate().plusDays(offset)
            if (!once && date.dayOfWeek !in days) continue
            // ZonedDateTime.of moves a time that falls in a DST gap forward, so it still fires.
            val at = ZonedDateTime.of(date, time, now.zone)
            if (at.isAfter(now)) return at
        }
        return null
    }
}

/** What a workflow does. */
sealed interface Action

/** Plays a sound file. [sound] null means "use the sound settings on the main screen". */
data class PlaySound(val sound: Sound? = null) : Action

/**
 * While the trigger's app is on screen, taps any button whose view id contains one of [ids] or
 * whose text or description is one of [labels] (ignoring case). Works through the Accessibility service.
 */
data class AutoTap(val ids: List<String>, val labels: List<String>) : Action {
    companion object {
        const val YOUTUBE = "com.google.android.youtube"

        /** The YouTube "Skip ad" button, by its view ids and its label in common languages. */
        val YOUTUBE_SKIP_ADS = AutoTap(
            ids = listOf("skip_ad_button", "skip_ad", "modern_skip_ad"),
            // Labels are a fallback for when YouTube renames the view ids. Kept specific to ads, so
            // they never match an ordinary "Skip" button elsewhere in the app.
            labels = listOf("Skip ad", "Skip ads", "דילוג על המודעה", "דילוג על מודעה", "דילוג על המודעות"),
        )
    }
}

/** Shows a reminder notification with a sound. */
data class Notify(val title: String, val text: String = "") : Action

/** Sets the phone's ringer. [RESTORE] puts back what it was before the last change this app made. */
data class RingerMode(val mode: Mode) : Action {
    enum class Mode { SILENT, VIBRATE, NORMAL, RESTORE }
}

/** How to play a sound. */
data class Sound(
    val uri: String?,
    val name: String?,
    val volumePercent: Int = 30,
    val fadeIn: Boolean = true,
    val loop: Boolean = false,
    val stopAfterMinutes: Int = 0,
)

object Timing {
    /** When [workflow] fires next after [now], or null if it is off or not time based. */
    fun nextTrigger(workflow: Workflow, now: ZonedDateTime): ZonedDateTime? {
        if (!workflow.enabled) return null
        return (workflow.trigger as? TimedTrigger)?.nextAfter(now)
    }

    /** The workflow that fires soonest after [now], with its time. */
    fun nextOf(workflows: List<Workflow>, now: ZonedDateTime): Pair<Workflow, ZonedDateTime>? =
        workflows.mapNotNull { w -> nextTrigger(w, now)?.let { w to it } }.minByOrNull { it.second }
}
