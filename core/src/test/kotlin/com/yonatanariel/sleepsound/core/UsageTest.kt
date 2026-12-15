package com.yonatanariel.sleepsound.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageTest {
    private val min = 60_000L
    private val none = emptyList<UsageClock.Signal>()
    private val eyes = UsageTrigger(UsageSource.Screen, minutes = 20, breakSeconds = 20, breakEndText = "Back to it")

    @Test
    fun firesAfterContinuousUse() {
        val c = UsageClock(eyes, 0)
        assertEquals(none, c.update(0, true))
        assertEquals(20 * min, c.nextCheckAt()!!)
        assertEquals(none, c.update(19 * min, true))
        assertEquals(listOf(UsageClock.Signal.FIRE), c.update(20 * min, true))
        // The break ends 20 s later, and the count starts again from there.
        assertEquals(20 * min + 20_000, c.nextCheckAt()!!)
        assertEquals(listOf(UsageClock.Signal.BREAK_OVER), c.update(20 * min + 20_000, true))
        assertEquals(40 * min + 20_000, c.nextCheckAt()!!)
    }

    @Test
    fun shortPauseKeepsTheCountLongPauseResetsIt() {
        val c = UsageClock(eyes, 0)
        c.update(0, true)
        c.update(10 * min, false)
        c.update(10 * min + 10_000, true) // 10 s off: still 10 min used
        assertEquals(10 * min, c.usedMs)
        c.update(15 * min, false)
        c.update(16 * min, true) // 1 min off, longer than the 20 s break: starts over
        assertEquals(0L, c.usedMs)
        assertEquals(36 * min, c.nextCheckAt()!!)
    }

    @Test
    fun idleTimeNeverCounts() {
        val c = UsageClock(eyes, 0)
        c.update(0, false)
        assertNull(c.nextCheckAt())
        assertEquals(none, c.update(60 * min, true))
        assertEquals(80 * min, c.nextCheckAt()!!)
    }

    @Test
    fun headphoneBreakWithoutEndAlert() {
        val ears = UsageTrigger(UsageSource.Headphones, minutes = 50, breakSeconds = 600)
        val c = UsageClock(ears, 0)
        c.update(0, true)
        assertEquals(listOf(UsageClock.Signal.FIRE), c.update(50 * min, true))
        // Use during the break isn't counted, and no "break over" alert without a text.
        assertEquals(none, c.update(60 * min, true))
        assertEquals(110 * min, c.nextCheckAt()!!)
    }

    @Test
    fun meetingsMergeAndReportChanges() {
        val events = listOf(Busy(100, 200), Busy(150, 300), Busy(300, 400), Busy(500, 600))
        assertEquals(100L to true, Meetings.nextChange(events, 0))
        assertEquals(400L to false, Meetings.nextChange(events, 100))
        assertEquals(500L to true, Meetings.nextChange(events, 400))
        assertNull(Meetings.nextChange(events, 600))
        assertTrue(Meetings.inMeeting(events, 350))
    }

    @Test
    fun newTriggersMatchTheirEvents() {
        assertTrue(CalendarTrigger(true).matches(Event.Meeting(true)))
        assertTrue(!CalendarTrigger(true).matches(Event.Meeting(false)))
        assertTrue(RoamingTrigger().matches(Event.Roaming(true)))
        assertTrue(BatteryTempTrigger(42).matches(Event.BatteryTemp(415, 420)))
        assertTrue(!BatteryTempTrigger(42).matches(Event.BatteryTemp(420, 425)))
        assertEquals("Every 20 min of screen time, break 20 s", Describe.trigger(eyes))
    }
}
