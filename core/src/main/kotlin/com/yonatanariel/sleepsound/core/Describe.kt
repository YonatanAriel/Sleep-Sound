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
        is CalendarTrigger -> if (t.starts) "A calendar event starts" else "A calendar event ends"
        is RoamingTrigger -> if (t.started) "Roaming starts" else "Roaming ends"
        is BatteryTempTrigger -> "Battery reaches ${t.celsius}°C"
        is UsageTrigger -> "Every ${t.minutes} min of " + source(t.source) + ", break ${duration(t.breakSeconds)}"
    }

    fun source(s: UsageSource): String = when (s) {
        UsageSource.Screen -> "screen time"
        UsageSource.Headphones -> "headphones"
        is UsageSource.Apps -> s.names.joinToString(" or ")
    }

    /** "20 s", "10 min", "1 min 30 s". */
    fun duration(seconds: Int): String = when {
        seconds < 60 -> "$seconds s"
        seconds % 60 == 0 -> "${seconds / 60} min"
        else -> "${seconds / 60} min ${seconds % 60} s"
    }

    fun action(a: Action): String = when (a) {
        is PlaySound -> "Play " + (a.sound?.name ?: "the sound")
        is AutoTap -> if (a == AutoTap.YOUTUBE_SKIP_ADS) "Skip ads" else "Tap " + a.labels.firstOrNull().orEmpty()
        is Notify -> "Remind: " + a.title
        is RingerMode -> when (a.mode) {
            RingerMode.Mode.SILENT -> "Silence the phone"
            RingerMode.Mode.VIBRATE -> "Set the phone to vibrate"
            RingerMode.Mode.NORMAL -> "Turn the ringer on"
            RingerMode.Mode.RESTORE -> "Put the ringer back"
        }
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
