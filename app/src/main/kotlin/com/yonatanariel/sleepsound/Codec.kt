package com.yonatanariel.sleepsound

import android.util.Log
import com.yonatanariel.sleepsound.core.Action
import com.yonatanariel.sleepsound.core.PlaySound
import com.yonatanariel.sleepsound.core.Sound
import com.yonatanariel.sleepsound.core.TimeTrigger
import com.yonatanariel.sleepsound.core.Trigger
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
            put("days", JSONArray().apply { t.days.sortedBy { it.value }.forEach { put(it.value) } })
        }
    }

    private fun trigger(o: JSONObject): Trigger = when (val type = o.getString("type")) {
        "time" -> timeTrigger(o)
        else -> throw IllegalArgumentException("unknown trigger $type")
    }

    private fun timeTrigger(o: JSONObject): TimeTrigger {
        val d = o.getJSONArray("days")
        return TimeTrigger(o.getInt("h"), o.getInt("m"), (0 until d.length()).map { DayOfWeek.of(d.getInt(it)) }.toSet())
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
        else -> throw IllegalArgumentException("unknown action $type")
    }
}
