package com.yonatanariel.sleepsound.core

import java.time.DayOfWeek
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.SUNDAY
import java.time.DayOfWeek.THURSDAY
import java.time.DayOfWeek.TUESDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.Duration
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

object Labels {
    /** Week starting on Sunday, as in Israel. */
    val WEEK = listOf(SUNDAY, MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY)
    val SHORT = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    val LONG = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")

    fun short(day: DayOfWeek): String = SHORT[WEEK.indexOf(day)]

    fun days(days: Set<DayOfWeek>): String = when {
        days.isEmpty() -> "Once"
        days.size == 7 -> "Every day"
        days == setOf(SUNDAY, MONDAY, TUESDAY, WEDNESDAY, THURSDAY) -> "Sun to Thu"
        days == setOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY) -> "Mon to Fri"
        days == setOf(FRIDAY, SATURDAY) -> "Fri and Sat"
        days == setOf(SATURDAY, SUNDAY) -> "Sat and Sun"
        else -> WEEK.filter { it in days }.joinToString(", ") { short(it) }
    }

    fun time(hour: Int, minute: Int): String = "%02d:%02d".format(hour, minute)

    /** "Fri 06:30", or "Today 06:30" / "Tomorrow 06:30". */
    fun whenAt(at: ZonedDateTime, now: ZonedDateTime): String {
        val days = ChronoUnit.DAYS.between(now.toLocalDate(), at.toLocalDate())
        val day = when (days) {
            0L -> "Today"
            1L -> "Tomorrow"
            else -> short(at.dayOfWeek)
        }
        return "$day ${time(at.hour, at.minute)}"
    }

    /** "in 7 h 5 min", "in 3 min", "in less than a minute". */
    fun until(at: ZonedDateTime, now: ZonedDateTime): String {
        val total = Duration.between(now, at).toMinutes()
        if (total < 1) return "in less than a minute"
        val days = total / (24 * 60)
        val hours = (total % (24 * 60)) / 60
        val minutes = total % 60
        val parts = mutableListOf<String>()
        if (days > 0) parts += "$days d"
        if (hours > 0) parts += "$hours h"
        if (minutes > 0 && days == 0L) parts += "$minutes min"
        return "in " + parts.joinToString(" ")
    }

    /** Options for "Stop after", in minutes. 0 means play until the file ends. */
    val STOP_AFTER = listOf(0, 30, 60, 90, 120, 180, 240, 300, 360, 420, 480, 540, 600, 720)

    fun stopAfter(minutes: Int): String = when {
        minutes <= 0 -> "Never (play the whole file)"
        minutes < 60 -> "$minutes min"
        minutes % 60 == 0 -> "${minutes / 60} h"
        else -> "${minutes / 60} h ${minutes % 60} min"
    }
}

object Volume {
    /** Maps a 0..100 slider value to a stream volume index. Any value above 0 is audible. */
    fun toIndex(percent: Int, min: Int, max: Int): Int {
        val p = percent.coerceIn(0, 100)
        if (p == 0) return min
        val index = min + Math.round((max - min) * p / 100.0).toInt()
        return index.coerceIn(min + 1, max)
    }
}
