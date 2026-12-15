package com.yonatanariel.sleepsound

import com.yonatanariel.sleepsound.core.BatteryTempTrigger
import com.yonatanariel.sleepsound.core.BatteryTrigger
import com.yonatanariel.sleepsound.core.CalendarTrigger
import com.yonatanariel.sleepsound.core.ChargingCondition
import com.yonatanariel.sleepsound.core.Notify
import com.yonatanariel.sleepsound.core.RingerMode
import com.yonatanariel.sleepsound.core.RoamingTrigger
import com.yonatanariel.sleepsound.core.TimeTrigger
import com.yonatanariel.sleepsound.core.UsageSource
import com.yonatanariel.sleepsound.core.UsageTrigger
import com.yonatanariel.sleepsound.core.Workflow
import java.time.DayOfWeek

/**
 * Ready-made workflows. Each is ordinary workflows with starting values; everything in them can
 * be changed afterwards like any other workflow.
 */
object Presets {
    class Preset(val title: String, val build: (firstId: Long) -> List<Workflow>)

    val INSTAGRAM_TIKTOK = UsageSource.Apps(
        packages = listOf("com.instagram.android", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
        names = listOf("Instagram", "TikTok"),
    )

    val ALL = listOf(
        Preset("20-20-20 eye breaks (screen time)") { id ->
            listOf(
                Workflow(
                    id, UsageTrigger(UsageSource.Screen, minutes = 20, breakSeconds = 20, breakEndText = "Back to it."),
                    Notify("Eye break", "Look at something 6 meters away for 20 seconds."),
                ),
            )
        },
        Preset("Headphone break every 50 minutes") { id ->
            listOf(
                Workflow(
                    id,
                    UsageTrigger(
                        UsageSource.Headphones, minutes = 50, breakSeconds = 600,
                        breakEndText = "10 minutes are up. You can put your headphones back on.",
                    ),
                    Notify("Headphone break", "Take your headphones off for 10 minutes."),
                ),
            )
        },
        Preset("Silent during calendar meetings") { id ->
            listOf(
                Workflow(id, CalendarTrigger(starts = true), RingerMode(RingerMode.Mode.SILENT)),
                Workflow(id + 1, CalendarTrigger(starts = false), RingerMode(RingerMode.Mode.RESTORE)),
            )
        },
        Preset("Nudge after 30 minutes in Instagram or TikTok") { id ->
            listOf(
                Workflow(
                    id, UsageTrigger(INSTAGRAM_TIKTOK, minutes = 30, breakSeconds = 300),
                    Notify("30 minutes in Instagram or TikTok", "Time to put the phone down?"),
                ),
            )
        },
        Preset("Roaming reminder") { id ->
            listOf(
                Workflow(
                    id, RoamingTrigger(started = true),
                    Notify("You're roaming", "Check that mobile data and data roaming are set the way you want, to avoid charges."),
                ),
            )
        },
        Preset("Unplug reminder at 85%") { id ->
            listOf(
                Workflow(
                    id, BatteryTrigger(below = false, percent = 85),
                    Notify("Battery at 85%", "Unplug the charger to help the battery last longer."),
                    conditions = listOf(ChargingCondition(true)),
                ),
            )
        },
        Preset("Battery too hot warning") { id ->
            listOf(
                Workflow(
                    id, BatteryTempTrigger(celsius = 42),
                    Notify("Battery is hot", "Unplug it, close heavy apps, or move the phone out of the sun."),
                ),
            )
        },
        Preset("Workout reminders (Sunday and Wednesday, 18:00)") { id ->
            listOf(
                Workflow(id, TimeTrigger(18, 0, setOf(DayOfWeek.SUNDAY)), Notify("Workout: lower body", "Time for your lower-body workout.")),
                Workflow(id + 1, TimeTrigger(18, 0, setOf(DayOfWeek.WEDNESDAY)), Notify("Workout: upper body", "Time for your upper-body workout.")),
            )
        },
    )
}
