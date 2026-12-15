package com.yonatanariel.sleepsound.core

/** What a [UsageTrigger] counts time for. */
sealed interface UsageSource {
    /** The screen is on and unlocked. */
    data object Screen : UsageSource

    /** Headphones or earbuds are connected (wired, USB or Bluetooth audio). */
    data object Headphones : UsageSource

    /** One of these apps is on screen. [names] are for showing to the user. */
    data class Apps(val packages: List<String>, val names: List<String>) : UsageSource
}

/**
 * Fires after [minutes] of use of [source]. A pause shorter than [breakSeconds] doesn't reset the
 * count; a longer one does. After it fires, use isn't counted during a break of [breakSeconds],
 * and at the end of that break [breakEndText] is shown, if it isn't empty.
 */
data class UsageTrigger(
    val source: UsageSource,
    val minutes: Int,
    val breakSeconds: Int,
    val breakEndText: String = "",
) : Trigger {
    init {
        require(minutes in 1..600) { "minutes $minutes" }
        require(breakSeconds in 5..7200) { "break $breakSeconds" }
    }
}

/**
 * Counts use for one [UsageTrigger]. Pure: the caller passes the time and whether the source is in
 * use, every time that changes and whenever [nextCheckAt] says.
 */
class UsageClock(val trigger: UsageTrigger, now: Long) {
    enum class Signal { FIRE, BREAK_OVER }

    private val limitMs = trigger.minutes * 60_000L
    private val breakMs = trigger.breakSeconds * 1000L

    /** Use counted so far, in milliseconds. */
    var usedMs = 0L
        private set
    private var active = false
    private var lastAt = now
    private var idleSince: Long? = now
    /** When the last alert fired, while its break is running. */
    var breakStartedAt: Long? = null
        private set

    fun update(now: Long, inUse: Boolean): List<Signal> {
        val out = mutableListOf<Signal>()
        val onBreak = breakStartedAt
        if (onBreak != null && now - onBreak >= breakMs) {
            breakStartedAt = null
            usedMs = 0
            // The break ends at its own time; use after that counts.
            lastAt = maxOf(lastAt, onBreak + breakMs)
            if (trigger.breakEndText.isNotEmpty()) out += Signal.BREAK_OVER
        }
        if (breakStartedAt == null) {
            if (active) usedMs += (now - lastAt).coerceAtLeast(0)
            val idle = idleSince
            if (!active && idle != null && now - idle >= breakMs) usedMs = 0
            if (usedMs >= limitMs) {
                out += Signal.FIRE
                usedMs = 0
                breakStartedAt = now
            }
        }
        if (inUse && !active) idleSince = null
        if (!inUse && active) idleSince = now
        active = inUse
        lastAt = now
        return out
    }

    /** When [update] must be called next even if nothing changes, or null. */
    fun nextCheckAt(): Long? {
        breakStartedAt?.let { return it + breakMs }
        return if (active) lastAt + (limitMs - usedMs) else null
    }
}
