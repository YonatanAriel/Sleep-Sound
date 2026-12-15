package com.yonatanariel.sleepsound.core

import org.junit.Assert.assertEquals
import org.junit.Test

class DescribeTest {
    @Test fun triggers() {
        assertEquals("Charger plugged in", Describe.trigger(ChargingTrigger(true)))
        assertEquals("Battery drops to 20%", Describe.trigger(BatteryTrigger(true, 20)))
        assertEquals("Buds connects", Describe.trigger(BluetoothTrigger(true, "Buds")))
        assertEquals("Any Wi-Fi disconnects", Describe.trigger(WifiTrigger(false)))
        assertEquals("YouTube opens", Describe.trigger(AppTrigger(AutoTap.YOUTUBE, "YouTube")))
        assertEquals("06:30 · Every day", Describe.trigger(TimeTrigger(6, 30, Labels.WEEK.toSet())))
    }

    @Test fun conditions() {
        assertEquals("", Describe.conditions(emptyList()))
        assertEquals(
            "Only if 23:00 to 07:00 and while charging",
            Describe.conditions(listOf(TimeWindow(23 * 60, 7 * 60), ChargingCondition(true))),
        )
        assertEquals("on Wi-Fi \"Home\"", Describe.condition(WifiCondition(true, "Home")))
    }

    @Test fun actions() {
        assertEquals("Skip ads", Describe.action(AutoTap.YOUTUBE_SKIP_ADS))
        assertEquals("Play fan.mp3", Describe.action(PlaySound(Sound("u", "fan.mp3"))))
    }
}
