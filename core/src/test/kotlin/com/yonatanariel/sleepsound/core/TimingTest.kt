package com.yonatanariel.sleepsound.core

import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.SUNDAY
import java.time.DayOfWeek.THURSDAY
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A sound workflow on a time trigger, as the main screen makes them. */
private fun Schedule(id: Long, h: Int, m: Int, days: Set<java.time.DayOfWeek>, enabled: Boolean = true) =
    Workflow(id, TimeTrigger(h, m, days), PlaySound(), enabled)

class TimingTest {
    private val tz = ZoneId.of("Asia/Jerusalem")

    // Thursday 2026-12-10
    private fun at(day: Int, h: Int, m: Int, s: Int = 0) = ZonedDateTime.of(2026, 12, day, h, m, s, 0, tz)

    @Test fun laterTodayOnARepeatDay() {
        val s = Schedule(1, 6, 30, setOf(THURSDAY, FRIDAY))
        assertEquals(at(10, 6, 30), Timing.nextTrigger(s, at(10, 1, 0)))
    }

    @Test fun passedTodaySkipsToNextRepeatDay() {
        val s = Schedule(1, 6, 30, setOf(THURSDAY, SUNDAY))
        assertEquals(at(13, 6, 30), Timing.nextTrigger(s, at(10, 7, 0)))
    }

    @Test fun exactlyNowIsNotNext() {
        val s = Schedule(1, 6, 30, setOf(THURSDAY))
        assertEquals(at(17, 6, 30), Timing.nextTrigger(s, at(10, 6, 30)))
    }

    @Test fun oneSecondBeforeIsNext() {
        val s = Schedule(1, 6, 30, setOf(THURSDAY))
        assertEquals(at(10, 6, 30), Timing.nextTrigger(s, at(10, 6, 29, 59)))
    }

    @Test fun onceFiresAtNextOccurrenceOfTheTime() {
        val s = Schedule(1, 6, 30, emptySet())
        assertEquals(at(11, 6, 30), Timing.nextTrigger(s, at(10, 22, 0)))
        assertEquals(at(10, 23, 0), Timing.nextTrigger(Schedule(1, 23, 0, emptySet()), at(10, 22, 0)))
    }

    @Test fun disabledIsNull() {
        assertNull(Timing.nextTrigger(Schedule(1, 6, 30, setOf(MONDAY), enabled = false), at(10, 1, 0)))
    }

    @Test fun nextOfPicksSoonest() {
        val a = Schedule(1, 7, 0, setOf(SATURDAY))
        val b = Schedule(2, 6, 0, setOf(FRIDAY))
        val c = Schedule(3, 5, 0, setOf(FRIDAY), enabled = false)
        val next = Timing.nextOf(listOf(a, b, c), at(10, 23, 0))!!
        assertEquals(2L, next.first.id)
        assertEquals(at(11, 6, 0), next.second)
        assertNull(Timing.nextOf(listOf(c), at(10, 23, 0)))
    }

    @Test fun dstGapMovesForward() {
        // Israel springs forward on Fri 2027-03-26 at 02:00 -> 03:00.
        val s = Schedule(1, 2, 30, setOf(FRIDAY))
        val now = ZonedDateTime.of(2027, 3, 25, 23, 0, 0, 0, tz)
        val next = Timing.nextTrigger(s, now)!!
        assertEquals(26, next.dayOfMonth)
        assertEquals(3, next.hour)
    }

    @Test fun everyDayLabels() {
        assertEquals("Every day", Labels.days(Labels.WEEK.toSet()))
        assertEquals("Once", Labels.days(emptySet()))
        assertEquals("Sun to Thu", Labels.days(setOf(SUNDAY, java.time.DayOfWeek.MONDAY, java.time.DayOfWeek.TUESDAY, java.time.DayOfWeek.WEDNESDAY, THURSDAY)))
        assertEquals("Sun, Fri", Labels.days(setOf(FRIDAY, SUNDAY)))
    }

    @Test fun whenAndUntil() {
        assertEquals("Today 06:30", Labels.whenAt(at(10, 6, 30), at(10, 1, 0)))
        assertEquals("Tomorrow 06:05", Labels.whenAt(at(11, 6, 5), at(10, 23, 0)))
        assertEquals("Sun 06:30", Labels.whenAt(at(13, 6, 30), at(10, 23, 0)))
        assertEquals("in 5 h 30 min", Labels.until(at(10, 6, 30), at(10, 1, 0)))
        assertEquals("in 3 min", Labels.until(at(10, 1, 3), at(10, 1, 0)))
        assertEquals("in less than a minute", Labels.until(at(10, 1, 0, 30), at(10, 1, 0)))
        assertEquals("in 2 d 3 h", Labels.until(at(12, 4, 10), at(10, 1, 0)))
    }

    @Test fun stopAfterLabels() {
        assertEquals("Never (play the whole file)", Labels.stopAfter(0))
        assertEquals("30 min", Labels.stopAfter(30))
        assertEquals("2 h", Labels.stopAfter(120))
        assertEquals("1 h 30 min", Labels.stopAfter(90))
    }

    @Test fun volumeMapping() {
        assertEquals(0, Volume.toIndex(0, 0, 15))
        assertEquals(15, Volume.toIndex(100, 0, 15))
        assertEquals(6, Volume.toIndex(40, 0, 15))
        assertEquals(1, Volume.toIndex(1, 0, 15)) // never silent above 0
        assertEquals(25, Volume.toIndex(100, 0, 25))
        assertEquals(15, Volume.toIndex(150, 0, 15))
    }
}

class WorkflowTest {
    @Test fun onceComesFromTheTrigger() {
        assertEquals(true, TimeTrigger(6, 0, emptySet()).once)
        assertEquals(false, TimeTrigger(6, 0, setOf(java.time.DayOfWeek.MONDAY)).once)
    }
}
