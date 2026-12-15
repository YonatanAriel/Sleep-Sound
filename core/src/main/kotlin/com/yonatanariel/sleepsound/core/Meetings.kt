package com.yonatanariel.sleepsound.core

/** A calendar event, in epoch milliseconds. */
data class Busy(val begin: Long, val end: Long)

object Meetings {
    /** True when any event is running at [now]. */
    fun inMeeting(events: List<Busy>, now: Long): Boolean = events.any { now >= it.begin && now < it.end }

    /**
     * The next moment after [now] when "in a meeting" changes, and whether it starts (true) or
     * ends (false). Back-to-back and overlapping events merge into one.
     */
    fun nextChange(events: List<Busy>, now: Long): Pair<Long, Boolean>? {
        val merged = mutableListOf<Busy>()
        for (e in events.filter { it.end > it.begin }.sortedBy { it.begin }) {
            val last = merged.lastOrNull()
            if (last != null && e.begin <= last.end) merged[merged.size - 1] = Busy(last.begin, maxOf(last.end, e.end))
            else merged += e
        }
        for (m in merged) {
            if (m.begin > now) return m.begin to true
            if (m.end > now) return m.end to false
        }
        return null
    }
}
