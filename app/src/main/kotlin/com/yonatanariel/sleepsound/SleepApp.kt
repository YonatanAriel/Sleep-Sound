package com.yonatanariel.sleepsound

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager

class SleepApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        // Both channels are silent so a notification never wakes you up by itself.
        nm.createNotificationChannel(
            NotificationChannel(CH_PLAYING, "Playing sound", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Shown while the sound plays. Tap it to stop."
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_PROBLEMS, "Problems", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Shown when a scheduled sound could not play."
                setSound(null, null)
                enableVibration(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_MONITOR, "Watching for triggers", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while a workflow waits for the charger, battery, Wi-Fi or Bluetooth. You can hide it."
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_REMINDERS, "Reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Reminders from your workflows: breaks, workouts, battery and more."
            }
        )
        Monitor.sync(this)
        // Alarms can be lost (force stop, app update); setting them again on every start is cheap.
        Scheduler.reschedule(this)
    }

    companion object {
        const val CH_PLAYING = "playing"
        const val CH_PROBLEMS = "problems"
        const val CH_MONITOR = "monitor"
        const val CH_REMINDERS = "reminders"
    }
}
