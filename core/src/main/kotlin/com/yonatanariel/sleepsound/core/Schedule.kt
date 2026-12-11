package com.yonatanariel.sleepsound.core

import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime

/** One alarm: a time of day and the days it repeats on. No days means it fires once. */
data class Schedule(
    val id: Long,
    val hour: Int,
    val minute: Int,
    val days: Set<DayOfWeek>,
    val enabled: Boolean = true,
) {
    init {
        require(hour in 0..23) { "hour $hour" }
        require(minute in 0..59) { "minute $minute" }
    }

    val isOnce: Boolean get() = days.isEmpty()
}

object Timing {
    /** The first moment strictly after [now] when [schedule] should fire, or null if it is off. */
    fun nextTrigger(schedule: Schedule, now: ZonedDateTime): ZonedDateTime? {
        if (!schedule.enabled) return null
        val time = LocalTime.of(schedule.hour, schedule.minute)
        for (offset in 0L..7L) {
            val date = now.toLocalDate().plusDays(offset)
            if (!schedule.isOnce && date.dayOfWeek !in schedule.days) continue
            // ZonedDateTime.of moves a time that falls in a DST gap forward, so it still fires.
            val at = ZonedDateTime.of(date, time, now.zone)
            if (at.isAfter(now)) return at
        }
        return null
    }

    /** The schedule that fires soonest after [now], with its time. */
    fun nextOf(schedules: List<Schedule>, now: ZonedDateTime): Pair<Schedule, ZonedDateTime>? =
        schedules.mapNotNull { s -> nextTrigger(s, now)?.let { s to it } }.minByOrNull { it.second }
}
