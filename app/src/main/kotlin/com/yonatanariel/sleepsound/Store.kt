package com.yonatanariel.sleepsound

import android.content.Context
import com.yonatanariel.sleepsound.core.Schedule
import java.time.DayOfWeek
import org.json.JSONArray
import org.json.JSONObject

/** Settings and schedules, kept in SharedPreferences. */
class Store(context: Context) {
    private val p = context.applicationContext.getSharedPreferences("sleep_sound", Context.MODE_PRIVATE)

    var fileUri: String?
        get() = p.getString("file_uri", null)
        set(v) { p.edit().putString("file_uri", v).commit() }

    var fileName: String?
        get() = p.getString("file_name", null)
        set(v) { p.edit().putString("file_name", v).commit() }

    var volumePercent: Int
        get() = p.getInt("volume", 30)
        set(v) { p.edit().putInt("volume", v.coerceIn(0, 100)).commit() }

    var fadeIn: Boolean
        get() = p.getBoolean("fade_in", true)
        set(v) { p.edit().putBoolean("fade_in", v).commit() }

    var loop: Boolean
        get() = p.getBoolean("loop", false)
        set(v) { p.edit().putBoolean("loop", v).commit() }

    var stopAfterMinutes: Int
        get() = p.getInt("stop_after", 0)
        set(v) { p.edit().putInt("stop_after", v).commit() }

    var askedNotifications: Boolean
        get() = p.getBoolean("asked_notifications", false)
        set(v) { p.edit().putBoolean("asked_notifications", v).commit() }

    /** When the next alarm is set for (epoch ms), 0 if none. */
    var nextAt: Long
        get() = p.getLong("next_at", 0)
        set(v) { p.edit().putLong("next_at", v).commit() }

    var nextExact: Boolean
        get() = p.getBoolean("next_exact", true)
        set(v) { p.edit().putBoolean("next_exact", v).commit() }

    var schedules: List<Schedule>
        get() = decode(p.getString("schedules", "[]") ?: "[]")
        set(v) { p.edit().putString("schedules", encode(v)).commit() }

    fun upsert(s: Schedule) {
        val list = schedules.toMutableList()
        val i = list.indexOfFirst { it.id == s.id }
        if (i >= 0) list[i] = s else list += s
        schedules = list.sortedWith(compareBy({ it.hour }, { it.minute }))
    }

    fun remove(id: Long) {
        schedules = schedules.filterNot { it.id == id }
    }

    fun newId(): Long = (schedules.maxOfOrNull { it.id } ?: 0L) + 1

    companion object {
        fun encode(list: List<Schedule>): String = JSONArray().apply {
            list.forEach { s ->
                put(JSONObject().apply {
                    put("id", s.id)
                    put("h", s.hour)
                    put("m", s.minute)
                    put("on", s.enabled)
                    put("days", JSONArray().apply { s.days.sortedBy { it.value }.forEach { put(it.value) } })
                })
            }
        }.toString()

        fun decode(json: String): List<Schedule> = try {
            val a = JSONArray(json)
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                val d = o.getJSONArray("days")
                Schedule(
                    id = o.getLong("id"),
                    hour = o.getInt("h"),
                    minute = o.getInt("m"),
                    days = (0 until d.length()).map { DayOfWeek.of(d.getInt(it)) }.toSet(),
                    enabled = o.optBoolean("on", true),
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}
