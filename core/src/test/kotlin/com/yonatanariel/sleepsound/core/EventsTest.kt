package com.yonatanariel.sleepsound.core

import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.SATURDAY
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventsTest {
    private val zone = ZoneId.of("Asia/Jerusalem")

    // 2026-12-18 is a Friday.
    private fun state(day: Int, h: Int, m: Int, charging: Boolean = false, battery: Int = 50, ssid: String? = null) =
        DeviceState(ZonedDateTime.of(2026, 12, day, h, m, 0, 0, zone), charging, battery, ssid != null, ssid)

    @Test fun chargingTrigger() {
        assertTrue(ChargingTrigger(true).matches(Event.Charging(true)))
        assertFalse(ChargingTrigger(true).matches(Event.Charging(false)))
        assertFalse(ChargingTrigger(true).matches(Event.Wifi(true, null)))
    }

    @Test fun batteryFiresOnlyWhenCrossing() {
        val low = BatteryTrigger(below = true, percent = 20)
        assertTrue(low.matches(Event.Battery(21, 20)))
        assertTrue(low.matches(Event.Battery(25, 15)))
        assertFalse(low.matches(Event.Battery(20, 19)))
        assertFalse(low.matches(Event.Battery(19, 21)))
        val full = BatteryTrigger(below = false, percent = 85)
        assertTrue(full.matches(Event.Battery(84, 85)))
        assertFalse(full.matches(Event.Battery(85, 86)))
    }

    @Test fun bluetoothNameIsOptional() {
        assertTrue(BluetoothTrigger(true).matches(Event.Bluetooth(true, "Buds")))
        assertTrue(BluetoothTrigger(true, "buds").matches(Event.Bluetooth(true, "Buds")))
        assertFalse(BluetoothTrigger(true, "Car").matches(Event.Bluetooth(true, "Buds")))
        assertFalse(BluetoothTrigger(false).matches(Event.Bluetooth(true, "Buds")))
    }

    @Test fun wifiSsidIsOptional() {
        assertTrue(WifiTrigger(true).matches(Event.Wifi(true, null)))
        assertTrue(WifiTrigger(true, "Home").matches(Event.Wifi(true, "home")))
        assertFalse(WifiTrigger(true, "Home").matches(Event.Wifi(true, null)))
        assertTrue(WifiTrigger(false).matches(Event.Wifi(false, null)))
    }

    @Test fun appOpenedAndClosed() {
        val yt = "com.google.android.youtube"
        assertTrue(AppTrigger(yt, "YouTube").matches(Event.App("launcher", yt)))
        assertFalse(AppTrigger(yt, "YouTube").matches(Event.App(yt, yt)))
        assertTrue(AppTrigger(yt, "YouTube", opened = false).matches(Event.App(yt, "launcher")))
        assertFalse(AppTrigger(yt, "YouTube", opened = false).matches(Event.App("launcher", yt)))
    }

    @Test fun timeWindowSameDay() {
        val w = TimeWindow(9 * 60, 17 * 60)
        assertTrue(w.holds(state(18, 9, 0)))
        assertTrue(w.holds(state(18, 16, 59)))
        assertFalse(w.holds(state(18, 17, 0)))
        assertFalse(w.holds(state(18, 8, 59)))
    }

    @Test fun timeWindowOverMidnightCountsTheStartDay() {
        val fridayNight = TimeWindow(23 * 60, 7 * 60, setOf(FRIDAY))
        assertTrue(fridayNight.holds(state(18, 23, 30)))  // Friday 23:30
        assertTrue(fridayNight.holds(state(19, 2, 0)))    // Saturday 02:00, Friday's night
        assertFalse(fridayNight.holds(state(19, 23, 30))) // Saturday 23:30
        assertFalse(fridayNight.holds(state(18, 2, 0)))   // Friday 02:00 is Thursday's night
        assertFalse(fridayNight.holds(state(19, 7, 0)))
        assertTrue(TimeWindow(23 * 60, 7 * 60, setOf(SATURDAY)).holds(state(19, 23, 59)))
    }

    @Test fun otherConditions() {
        assertTrue(ChargingCondition(true).holds(state(18, 1, 0, charging = true)))
        assertFalse(ChargingCondition(true).holds(state(18, 1, 0)))
        assertTrue(BatteryCondition(below = true, percent = 20).holds(state(18, 1, 0, battery = 20)))
        assertFalse(BatteryCondition(below = false, percent = 80).holds(state(18, 1, 0, battery = 79)))
        assertTrue(WifiCondition(true).holds(state(18, 1, 0, ssid = "x")))
        assertTrue(WifiCondition(true, "Home").holds(state(18, 1, 0, ssid = "HOME")))
        assertFalse(WifiCondition(true, "Home").holds(state(18, 1, 0, ssid = "Work")))
        assertTrue(WifiCondition(false).holds(state(18, 1, 0)))
    }

    @Test fun rulesPickEnabledMatchingWorkflows() {
        val bed = Workflow(1, ChargingTrigger(true), PlaySound(), conditions = listOf(TimeWindow(22 * 60, 6 * 60)))
        val off = Workflow(2, ChargingTrigger(true), PlaySound(), enabled = false)
        val timed = Workflow(3, TimeTrigger(7, 0, emptySet()), PlaySound())
        val list = listOf(bed, off, timed)
        assertEquals(listOf(bed), Rules.firedBy(list, Event.Charging(true)))
        assertTrue(Rules.allow(bed, state(18, 23, 0)))
        assertFalse(Rules.allow(bed, state(18, 12, 0)))
        assertEquals(setOf(ChargingTrigger::class.java), Rules.needs(list))
        assertTrue(Rules.allow(timed, state(18, 12, 0)))
    }
}
