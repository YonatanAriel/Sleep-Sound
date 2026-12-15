package com.yonatanariel.sleepsound.core

import java.time.DayOfWeek
import java.time.ZonedDateTime

/** Something that happened on the phone. Event triggers react to these. */
sealed interface Event {
    data class Charging(val connected: Boolean) : Event
    /** The battery level moved from [from] to [to] percent. */
    data class Battery(val from: Int, val to: Int) : Event
    data class Bluetooth(val connected: Boolean, val deviceName: String?) : Event
    /** [ssid] is null when Android hides the network name (no location permission). */
    data class Wifi(val connected: Boolean, val ssid: String?) : Event
    /** The app on screen changed from [from] to [to] (package names). */
    data class App(val from: String?, val to: String?) : Event
    /** A calendar event started ([started] true) or the last running one ended. */
    data class Meeting(val started: Boolean) : Event
    /** The phone started ([roaming] true) or stopped roaming. */
    data class Roaming(val roaming: Boolean) : Event
    /** The battery temperature moved from [from] to [to], in tenths of a degree Celsius. */
    data class BatteryTemp(val from: Int, val to: Int) : Event
}

/** A trigger that fires when an [Event] happens, not at a time. */
sealed interface EventTrigger : Trigger {
    fun matches(event: Event): Boolean
}

/** Charger plugged in ([connected] true) or unplugged. */
data class ChargingTrigger(val connected: Boolean) : EventTrigger {
    override fun matches(event: Event) = event is Event.Charging && event.connected == connected
}

/** Battery drops to [percent] or below ([below] true), or rises to [percent] or above. */
data class BatteryTrigger(val below: Boolean, val percent: Int) : EventTrigger {
    init { require(percent in 1..100) { "percent $percent" } }

    override fun matches(event: Event): Boolean {
        if (event !is Event.Battery) return false
        return if (below) event.from > percent && event.to <= percent
        else event.from < percent && event.to >= percent
    }
}

/** A Bluetooth device connects or disconnects. [deviceName] null means any device. */
data class BluetoothTrigger(val connected: Boolean, val deviceName: String? = null) : EventTrigger {
    override fun matches(event: Event): Boolean =
        event is Event.Bluetooth && event.connected == connected &&
            (deviceName == null || deviceName.equals(event.deviceName, ignoreCase = true))
}

/** Wi-Fi connects or disconnects. [ssid] null means any network. */
data class WifiTrigger(val connected: Boolean, val ssid: String? = null) : EventTrigger {
    override fun matches(event: Event): Boolean =
        event is Event.Wifi && event.connected == connected &&
            (ssid == null || ssid.equals(event.ssid, ignoreCase = true))
}

/** An app comes on screen ([opened] true) or leaves it. */
data class AppTrigger(val packageName: String, val appName: String, val opened: Boolean = true) : EventTrigger {
    override fun matches(event: Event): Boolean {
        if (event !is Event.App || event.from == event.to) return false
        return if (opened) event.to == packageName else event.from == packageName
    }
}

/** A calendar event starts ([starts] true) or ends. Overlapping events count as one. */
data class CalendarTrigger(val starts: Boolean) : EventTrigger {
    override fun matches(event: Event) = event is Event.Meeting && event.started == starts
}

/** The phone starts roaming ([started] true) or comes back home. */
data class RoamingTrigger(val started: Boolean = true) : EventTrigger {
    override fun matches(event: Event) = event is Event.Roaming && event.roaming == started
}

/** The battery gets to [celsius] degrees or hotter. */
data class BatteryTempTrigger(val celsius: Int) : EventTrigger {
    init { require(celsius in 20..70) { "celsius $celsius" } }

    override fun matches(event: Event): Boolean =
        event is Event.BatteryTemp && event.from < celsius * 10 && event.to >= celsius * 10
}

/** What the phone is like right now, for checking [Condition]s. */
data class DeviceState(
    val now: ZonedDateTime,
    val charging: Boolean,
    val battery: Int,
    val wifiConnected: Boolean,
    val wifiSsid: String?,
)

/** Something that must be true for a workflow to run. */
sealed interface Condition {
    fun holds(state: DeviceState): Boolean
}

/**
 * Between [startMinute] and [endMinute] (minutes after midnight) on [days]. A window that ends
 * before it starts runs over midnight, and its after-midnight part counts as the day it started.
 * No days means every day.
 */
data class TimeWindow(val startMinute: Int, val endMinute: Int, val days: Set<DayOfWeek> = emptySet()) : Condition {
    init {
        require(startMinute in 0 until 1440) { "start $startMinute" }
        require(endMinute in 0 until 1440) { "end $endMinute" }
    }

    override fun holds(state: DeviceState): Boolean {
        val m = state.now.hour * 60 + state.now.minute
        val today = state.now.dayOfWeek
        fun dayOk(d: DayOfWeek) = days.isEmpty() || d in days
        return when {
            startMinute == endMinute -> dayOk(today)
            startMinute < endMinute -> m in startMinute until endMinute && dayOk(today)
            m >= startMinute -> dayOk(today)
            m < endMinute -> dayOk(today.minus(1))
            else -> false
        }
    }
}

data class ChargingCondition(val charging: Boolean) : Condition {
    override fun holds(state: DeviceState) = state.charging == charging
}

/** Battery at or below [percent] ([below] true), or at or above it. */
data class BatteryCondition(val below: Boolean, val percent: Int) : Condition {
    init { require(percent in 0..100) { "percent $percent" } }

    override fun holds(state: DeviceState) =
        if (below) state.battery <= percent else state.battery >= percent
}

/** Connected to Wi-Fi ([connected] true, optionally to [ssid]) or not connected. */
data class WifiCondition(val connected: Boolean, val ssid: String? = null) : Condition {
    override fun holds(state: DeviceState): Boolean {
        if (!connected) return !state.wifiConnected
        return state.wifiConnected && (ssid == null || ssid.equals(state.wifiSsid, ignoreCase = true))
    }
}

object Rules {
    /** Every condition of [workflow] holds. */
    fun allow(workflow: Workflow, state: DeviceState): Boolean = workflow.conditions.all { it.holds(state) }

    /** The enabled workflows that [event] fires. Conditions are checked separately with [allow]. */
    fun firedBy(workflows: List<Workflow>, event: Event): List<Workflow> =
        workflows.filter { w -> w.enabled && (w.trigger as? EventTrigger)?.matches(event) == true }

    /** Which kinds of event the enabled workflows need, so the app listens only for those. */
    fun needs(workflows: List<Workflow>): Set<Class<out EventTrigger>> =
        workflows.filter { it.enabled }.mapNotNull { it.trigger as? EventTrigger }.map { it.javaClass }.toSet()
}
