package com.yonatanariel.sleepsound

import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import com.yonatanariel.sleepsound.core.UsageClock
import com.yonatanariel.sleepsound.core.UsageSource
import com.yonatanariel.sleepsound.core.UsageTrigger

/**
 * Counts screen time, headphone time and app time for [UsageTrigger] workflows. [Monitor] calls
 * [refresh] when the screen or headphones change, [TapService] when the app on screen changes,
 * and an exact alarm when a count or a break is due.
 */
object UsageTracker {
    private const val TAG = "SleepUsage"
    private val clocks = mutableMapOf<Long, UsageClock>()

    /** The app on screen, from [TapService]. */
    @Volatile var app: String? = null

    @Synchronized
    fun refresh(context: Context) {
        val ctx = context.applicationContext
        val now = System.currentTimeMillis()
        val usage = Store(ctx).workflows.filter { it.enabled && it.trigger is UsageTrigger }
        clocks.keys.retainAll(usage.map { it.id }.toSet())
        if (usage.isEmpty()) {
            schedule(ctx, null)
            return
        }
        val screen = screenInUse(ctx)
        val ears = headphonesOn(ctx)
        for (w in usage) {
            val t = w.trigger as UsageTrigger
            val clock = clocks[w.id]?.takeIf { it.trigger == t } ?: UsageClock(t, now).also { clocks[w.id] = it }
            val inUse = when (val s = t.source) {
                UsageSource.Screen -> screen
                UsageSource.Headphones -> ears
                is UsageSource.Apps -> screen && app in s.packages
            }
            for (signal in clock.update(now, inUse)) {
                Log.i(TAG, "Workflow ${w.id}: $signal")
                when (signal) {
                    UsageClock.Signal.FIRE -> Runner.run(ctx, w)
                    UsageClock.Signal.BREAK_OVER -> Reminders.post(ctx, w.id, "Break over", t.breakEndText)
                }
            }
        }
        schedule(ctx, clocks.values.mapNotNull { it.nextCheckAt() }.minOrNull())
    }

    fun screenInUse(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java).isInteractive &&
            !context.getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private val HEADPHONES = buildSet {
        add(AudioDeviceInfo.TYPE_WIRED_HEADSET)
        add(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
        add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        add(AudioDeviceInfo.TYPE_USB_HEADSET)
        if (Build.VERSION.SDK_INT >= 31) {
            add(AudioDeviceInfo.TYPE_BLE_HEADSET)
        }
    }

    fun headphonesOn(context: Context): Boolean =
        context.getSystemService(AudioManager::class.java)
            .getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in HEADPHONES }

    private fun schedule(context: Context, at: Long?) {
        val am = context.getSystemService(AlarmManager::class.java)
        val op = PendingIntent.getBroadcast(
            context, 5, Intent(context, UsageTickReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (at == null) {
            am.cancel(op)
            return
        }
        try {
            if (Scheduler.canExact(context)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, op)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, op)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, op)
        }
    }
}

class UsageTickReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = UsageTracker.refresh(context)
}
