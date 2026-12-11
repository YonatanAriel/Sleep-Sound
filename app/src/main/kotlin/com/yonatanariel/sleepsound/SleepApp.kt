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
        // Alarms can be lost (force stop, app update); setting them again on every start is cheap.
        Scheduler.reschedule(this)
    }

    companion object {
        const val CH_PLAYING = "playing"
        const val CH_PROBLEMS = "problems"
    }
}
