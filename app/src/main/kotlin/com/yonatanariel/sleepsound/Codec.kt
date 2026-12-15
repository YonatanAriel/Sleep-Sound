package com.yonatanariel.sleepsound

import android.util.Log
import com.yonatanariel.sleepsound.core.Action
import com.yonatanariel.sleepsound.core.AppTrigger
import com.yonatanariel.sleepsound.core.AutoTap
import com.yonatanariel.sleepsound.core.BatteryCondition
import com.yonatanariel.sleepsound.core.BatteryTempTrigger
import com.yonatanariel.sleepsound.core.BatteryTrigger
import com.yonatanariel.sleepsound.core.CalendarTrigger
import com.yonatanariel.sleepsound.core.BluetoothTrigger
import com.yonatanariel.sleepsound.core.ChargingCondition
import com.yonatanariel.sleepsound.core.ChargingTrigger
import com.yonatanariel.sleepsound.core.Condition
import com.yonatanariel.sleepsound.core.Notify
import com.yonatanariel.sleepsound.core.PlaySound
import com.yonatanariel.sleepsound.core.RingerMode
import com.yonatanariel.sleepsound.core.RoamingTrigger
import com.yonatanariel.sleepsound.core.Sound
import com.yonatanariel.sleepsound.core.TimeTrigger
import com.yonatanariel.sleepsound.core.TimeWindow
import com.yonatanariel.sleepsound.core.Trigger
import com.yonatanariel.sleepsound.core.UsageSource
import com.yonatanariel.sleepsound.core.UsageTrigger
import com.yonatanariel.sleepsound.core.WifiCondition
import com.yonatanariel.sleepsound.core.WifiTrigger
import com.yonatanariel.sleepsound.core.Workflow
import java.time.DayOfWeek
import org.json.JSONArray
import org.json.JSONObject

/**
 * Saves workflows as JSON. Every trigger and action has a "type" tag. A workflow whose type this
 * version doesn't know is skipped rather than breaking the whole list.
 */
object Codec {
    private const val TAG = "SleepCodec"

    fun encode(list: List<Workflow>): String = JSONArray().apply {
        list.forEach { w ->
            put(JSONObject().apply {
                put("id", w.id)
                put("on", w.enabled)
                if (w.name.isNotEmpty()) put("name", w.name)
                put("trigger", trigger(w.trigger))
                put("action", action(w.action))
                if (w.conditions.isNotEmpty()) {
                    put("conditions", JSONArray().apply { w.conditions.forEach { put(condition(it)) } })
                }
            })
        }
    }.toString()

    fun decode(json: String): List<Workflow> {
        val a = try { JSONArray(json) } catch (e: Exception) { return emptyList() }
        return (0 until a.length()).mapNotNull { i ->
            try {
                val o = a.getJSONObject(i)
                Workflow(
                    id = o.getLong("id"),
                    trigger = trigger(o.getJSONObject("trigger")),
                    action = action(o.getJSONObject("action")),
                    enabled = o.optBoolean("on", true),
                    name = o.optString("name", ""),
                    conditions = conditions(o.optJSONArray("conditions")),
                )
            } catch (e: Exception) {
                Log.w(TAG, "Skipping workflow $i: ${e.message}")
                null
            }
        }
    }

    /** Version 1 format: a list of {id, h, m, on, days}, all playing the shared sound. */
    fun decodeV1(json: String): List<Workflow> = try {
        val a = JSONArray(json)
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Workflow(o.getLong("id"), timeTrigger(o), PlaySound(), o.optBoolean("on", true))
        }
    } catch (e: Exception) {
        emptyList()
    }

    // Triggers

    private fun trigger(t: Trigger): JSONObject = when (t) {
        is TimeTrigger -> JSONObject().apply {
            put("type", "time")
            put("h", t.hour)
            put("m", t.minute)
            put("days", days(t.days))
        }
        is ChargingTrigger -> JSONObject().put("type", "charging").put("connected", t.connected)
        is BatteryTrigger -> JSONObject().put("type", "battery").put("below", t.below).put("percent", t.percent)
        is BluetoothTrigger -> JSONObject().put("type", "bluetooth").put("connected", t.connected).putOpt("device", t.deviceName)
        is WifiTrigger -> JSONObject().put("type", "wifi").put("connected", t.connected).putOpt("ssid", t.ssid)
        is AppTrigger -> JSONObject().put("type", "app").put("package", t.packageName).put("name", t.appName).put("opened", t.opened)
        is CalendarTrigger -> JSONObject().put("type", "calendar").put("starts", t.starts)
        is RoamingTrigger -> JSONObject().put("type", "roaming").put("started", t.started)
        is BatteryTempTrigger -> JSONObject().put("type", "battery_temp").put("celsius", t.celsius)
        is UsageTrigger -> JSONObject().apply {
            put("type", "usage")
            when (val src = t.source) {
                UsageSource.Screen -> put("source", "screen")
                UsageSource.Headphones -> put("source", "headphones")
                is UsageSource.Apps -> {
                    put("source", "apps")
                    put("packages", JSONArray(src.packages))
                    put("names", JSONArray(src.names))
                }
            }
            put("minutes", t.minutes)
            put("break", t.breakSeconds)
            put("break_text", t.breakEndText)
        }
    }

    private fun trigger(o: JSONObject): Trigger = when (val type = o.getString("type")) {
        "time" -> timeTrigger(o)
        "charging" -> ChargingTrigger(o.getBoolean("connected"))
        "battery" -> BatteryTrigger(o.getBoolean("below"), o.getInt("percent"))
        "bluetooth" -> BluetoothTrigger(o.getBoolean("connected"), o.optString("device").ifEmpty { null })
        "wifi" -> WifiTrigger(o.getBoolean("connected"), o.optString("ssid").ifEmpty { null })
        "app" -> AppTrigger(o.getString("package"), o.getString("name"), o.optBoolean("opened", true))
        "calendar" -> CalendarTrigger(o.getBoolean("starts"))
        "roaming" -> RoamingTrigger(o.optBoolean("started", true))
        "battery_temp" -> BatteryTempTrigger(o.getInt("celsius"))
        "usage" -> UsageTrigger(
            source = when (val src = o.getString("source")) {
                "screen" -> UsageSource.Screen
                "headphones" -> UsageSource.Headphones
                "apps" -> UsageSource.Apps(strings(o.getJSONArray("packages")), strings(o.getJSONArray("names")))
                else -> throw IllegalArgumentException("unknown usage source $src")
            },
            minutes = o.getInt("minutes"),
            breakSeconds = o.getInt("break"),
            breakEndText = o.optString("break_text", ""),
        )
        else -> throw IllegalArgumentException("unknown trigger $type")
    }

    private fun days(days: Set<DayOfWeek>) = JSONArray().apply { days.sortedBy { it.value }.forEach { put(it.value) } }

    private fun days(a: JSONArray?): Set<DayOfWeek> =
        if (a == null) emptySet() else (0 until a.length()).map { DayOfWeek.of(a.getInt(it)) }.toSet()

    // Conditions. One unknown condition skips the workflow, because running it unchecked is worse.

    private fun condition(c: Condition): JSONObject = when (c) {
        is TimeWindow -> JSONObject().put("type", "time_window").put("start", c.startMinute).put("end", c.endMinute).put("days", days(c.days))
        is ChargingCondition -> JSONObject().put("type", "charging").put("charging", c.charging)
        is BatteryCondition -> JSONObject().put("type", "battery").put("below", c.below).put("percent", c.percent)
        is WifiCondition -> JSONObject().put("type", "wifi").put("connected", c.connected).putOpt("ssid", c.ssid)
    }

    private fun conditions(a: JSONArray?): List<Condition> {
        if (a == null) return emptyList()
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            when (val type = o.getString("type")) {
                "time_window" -> TimeWindow(o.getInt("start"), o.getInt("end"), days(o.optJSONArray("days")))
                "charging" -> ChargingCondition(o.getBoolean("charging"))
                "battery" -> BatteryCondition(o.getBoolean("below"), o.getInt("percent"))
                "wifi" -> WifiCondition(o.getBoolean("connected"), o.optString("ssid").ifEmpty { null })
                else -> throw IllegalArgumentException("unknown condition $type")
            }
        }
    }

    private fun timeTrigger(o: JSONObject): TimeTrigger {
        val d = o.getJSONArray("days")
        return TimeTrigger(o.getInt("h"), o.getInt("m"), days(d))
    }

    // Actions

    private fun action(a: Action): JSONObject = when (a) {
        is PlaySound -> JSONObject().apply {
            put("type", "play_sound")
            a.sound?.let { s ->
                put("sound", JSONObject().apply {
                    put("uri", s.uri)
                    put("name", s.name)
                    put("volume", s.volumePercent)
                    put("fade", s.fadeIn)
                    put("loop", s.loop)
                    put("stop_after", s.stopAfterMinutes)
                })
            }
        }
        is AutoTap -> JSONObject().put("type", "auto_tap").put("ids", JSONArray(a.ids)).put("labels", JSONArray(a.labels))
        is Notify -> JSONObject().put("type", "notify").put("title", a.title).put("text", a.text)
        is RingerMode -> JSONObject().put("type", "ringer").put("mode", a.mode.name)
    }

    private fun action(o: JSONObject): Action = when (val type = o.getString("type")) {
        "play_sound" -> PlaySound(
            o.optJSONObject("sound")?.let { s ->
                Sound(
                    uri = s.optString("uri").ifEmpty { null },
                    name = s.optString("name").ifEmpty { null },
                    volumePercent = s.optInt("volume", 30),
                    fadeIn = s.optBoolean("fade", true),
                    loop = s.optBoolean("loop", false),
                    stopAfterMinutes = s.optInt("stop_after", 0),
                )
            },
        )
        "auto_tap" -> AutoTap(strings(o.getJSONArray("ids")), strings(o.getJSONArray("labels")))
        "notify" -> Notify(o.getString("title"), o.optString("text", ""))
        "ringer" -> RingerMode(RingerMode.Mode.valueOf(o.getString("mode")))
        else -> throw IllegalArgumentException("unknown action $type")
    }

    private fun strings(a: JSONArray) = (0 until a.length()).map { a.getString(it) }
}
