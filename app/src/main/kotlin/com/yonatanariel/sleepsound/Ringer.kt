package com.yonatanariel.sleepsound

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.util.Log
import com.yonatanariel.sleepsound.core.RingerMode

/** Sets the ringer for [RingerMode] workflows, and remembers what it was so it can be put back. */
object Ringer {
    private const val TAG = "SleepRinger"

    /** Silencing the phone needs "Do Not Disturb access" on Android 7 and later. */
    fun allowed(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted

    fun apply(context: Context, mode: RingerMode.Mode) {
        val am = context.getSystemService(AudioManager::class.java)
        val prefs = context.getSharedPreferences("ringer", Context.MODE_PRIVATE)
        val target = when (mode) {
            RingerMode.Mode.SILENT -> AudioManager.RINGER_MODE_SILENT
            RingerMode.Mode.VIBRATE -> AudioManager.RINGER_MODE_VIBRATE
            RingerMode.Mode.NORMAL -> AudioManager.RINGER_MODE_NORMAL
            RingerMode.Mode.RESTORE -> prefs.getInt("before", AudioManager.RINGER_MODE_NORMAL)
        }
        // Remember the mode from before the first change only, so two changes in a row still restore it.
        if (mode == RingerMode.Mode.RESTORE) prefs.edit().remove("before").apply()
        else if (!prefs.contains("before")) prefs.edit().putInt("before", am.ringerMode).apply()
        try {
            am.ringerMode = target
            Log.i(TAG, "Ringer set to $target ($mode)")
        } catch (e: SecurityException) {
            Log.w(TAG, "No Do Not Disturb access; ringer unchanged")
            Reminders.post(context, -1, "Couldn't silence the phone", "Allow Do Not Disturb access for Sleep Sound in the app's setup card.")
        }
    }
}
