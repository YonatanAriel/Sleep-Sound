package com.yonatanariel.sleepsound.core

/** Plain-English descriptions of workflows, for the main screen. */
object Describe {
    fun trigger(t: Trigger): String = when (t) {
        is TimeTrigger -> "${Labels.time(t.hour, t.minute)} · ${Labels.days(t.days)}"
        is ChargingTrigger -> if (t.connected) "Charger plugged in" else "Charger unplugged"
        is BatteryTrigger -> if (t.below) "Battery drops to ${t.percent}%" else "Battery reaches ${t.percent}%"
        is BluetoothTrigger -> (t.deviceName ?: "Any Bluetooth device") + if (t.connected) " connects" else " disconnects"
        is WifiTrigger -> (t.ssid?.let { "Wi-Fi \"$it\"" } ?: "Any Wi-Fi") + if (t.connected) " connects" else " disconnects"
        is AppTrigger -> t.appName + if (t.opened) " opens" else " closes"
    }

    fun action(a: Action): String = when (a) {
        is PlaySound -> "Play " + (a.sound?.name ?: "the sound")
        is AutoTap -> if (a == AutoTap.YOUTUBE_SKIP_ADS) "Skip ads" else "Tap " + a.labels.firstOrNull().orEmpty()
    }

    fun condition(c: Condition): String = when (c) {
        is TimeWindow -> {
            val span = "${Labels.time(c.startMinute / 60, c.startMinute % 60)} to ${Labels.time(c.endMinute / 60, c.endMinute % 60)}"
            if (c.days.isEmpty()) span else "$span, ${Labels.days(c.days)}"
        }
        is ChargingCondition -> if (c.charging) "while charging" else "while not charging"
        is BatteryCondition -> if (c.below) "battery at most ${c.percent}%" else "battery at least ${c.percent}%"
        is WifiCondition -> when {
            !c.connected -> "no Wi-Fi"
            c.ssid != null -> "on Wi-Fi \"${c.ssid}\""
            else -> "on any Wi-Fi"
        }
    }

    /** "Only if 23:00 to 07:00 and while charging", or "" with no conditions. */
    fun conditions(list: List<Condition>): String =
        if (list.isEmpty()) "" else "Only if " + list.joinToString(" and ") { condition(it) }
}
