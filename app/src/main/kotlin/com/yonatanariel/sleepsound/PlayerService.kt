package com.yonatanariel.sleepsound

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import com.yonatanariel.sleepsound.core.Sound
import com.yonatanariel.sleepsound.core.Volume

/** Plays the chosen file in the foreground, so it keeps going with the screen off. */
class PlayerService : Service(), AudioManager.OnAudioFocusChangeListener {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var audio: AudioManager
    private var player: MediaPlayer? = null
    private var workflowId = -1L
    private var focus: AudioFocusRequest? = null
    private var savedVolume = -1
    private var appliedVolume = -1
    private var pausedForFocus = false
    private var stopping = false

    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audio = getSystemService(AudioManager::class.java)
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopPlayback()
                return START_NOT_STICKY
            }
            else -> {
                if (player == null) workflowId = intent?.getLongExtra(EXTRA_WORKFLOW, -1L) ?: -1L
                if (!goForeground()) return START_NOT_STICKY
                if (player == null) startPlayback()
            }
        }
        return START_NOT_STICKY
    }

    private fun goForeground(): Boolean = try {
        val n = playingNotification(Store(this).soundFor(workflowId).name)
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_PLAYING, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_PLAYING, n)
        }
        true
    } catch (e: Exception) {
        Log.e(TAG, "startForeground failed", e)
        problem("Android blocked the sound from starting (${e.javaClass.simpleName}). Open Sleep Sound and finish the setup steps.")
        stopSelf()
        false
    }

    private fun startPlayback() {
        val sound = Store(this).soundFor(workflowId)
        val uri = sound.uri
        if (uri == null) {
            fail("No sound file is chosen. Open Sleep Sound and choose one.")
            return
        }
        stopping = false
        lastError = null
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setAudioAttributes(attrs)
            mp.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
            mp.setDataSource(this, Uri.parse(uri))
            mp.isLooping = sound.loop
            mp.setOnPreparedListener { onPrepared(it, sound) }
            mp.setOnCompletionListener { if (!it.isLooping) stopPlayback() }
            mp.setOnErrorListener { _, what, extra ->
                fail("The sound stopped because of a playback error ($what, $extra).")
                true
            }
            applyVolume(sound.volumePercent)
            requestFocus()
            mp.prepareAsync()
        } catch (e: Exception) {
            Log.e(TAG, "Could not open $uri", e)
            fail("Couldn't open the sound file (${e.javaClass.simpleName}). Open Sleep Sound and choose the file again.")
        }
    }

    private fun onPrepared(mp: MediaPlayer, sound: Sound) {
        if (player !== mp) return
        val fade = sound.fadeIn
        mp.setVolume(if (fade) 0f else 1f, if (fade) 0f else 1f)
        mp.start()
        playing = true
        startedAt = System.currentTimeMillis()
        Log.i(TAG, "Playing, duration ${mp.duration} ms")
        if (fade) ramp(mp, 0f, 1f, FADE_IN_MS, null)
        val stopAfter = stopAfterOverrideMs ?: (sound.stopAfterMinutes * 60_000L)
        if (stopAfter > 0) {
            handler.postDelayed({ fadeOutAndStop() }, maxOf(0L, stopAfter - FADE_OUT_MS))
        }
        changed()
    }

    private fun ramp(mp: MediaPlayer, from: Float, to: Float, ms: Long, done: (() -> Unit)?) {
        val steps = 30
        for (i in 1..steps) {
            handler.postDelayed({
                if (player === mp) {
                    val f = i / steps.toFloat()
                    val v = from + (to - from) * f * f
                    try { mp.setVolume(v, v) } catch (_: IllegalStateException) {}
                    if (i == steps) done?.invoke()
                }
            }, ms * i / steps)
        }
    }

    private fun fadeOutAndStop() {
        val mp = player ?: return
        handler.removeCallbacksAndMessages(null)
        ramp(mp, 1f, 0f, FADE_OUT_MS) { stopPlayback() }
    }

    /** Sets the phone's media volume for the playback; it's put back when playback stops. */
    private fun applyVolume(percent: Int) {
        val min = if (Build.VERSION.SDK_INT >= 28) audio.getStreamMinVolume(AudioManager.STREAM_MUSIC) else 0
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val index = Volume.toIndex(percent, min, max)
        if (savedVolume < 0) savedVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        try {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, index, 0)
            appliedVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        } catch (e: SecurityException) {
            Log.w(TAG, "Could not set volume", e)
        }
    }

    /** Live change from the app's slider. */
    fun setVolumePercent(percent: Int) {
        if (player != null) applyVolume(percent)
    }

    fun setLooping(loop: Boolean) {
        try { player?.isLooping = loop } catch (_: IllegalStateException) {}
    }

    private fun restoreVolume() {
        // Only put it back if nobody changed it while the sound played.
        if (savedVolume >= 0 && audio.getStreamVolume(AudioManager.STREAM_MUSIC) == appliedVolume) {
            try { audio.setStreamVolume(AudioManager.STREAM_MUSIC, savedVolume, 0) } catch (_: SecurityException) {}
        }
        savedVolume = -1
        appliedVolume = -1
    }

    private fun requestFocus() {
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener(this, handler)
            .build()
        focus = req
        // If focus is refused (rare), play anyway: the point is to cover outside noise.
        audio.requestAudioFocus(req)
    }

    override fun onAudioFocusChange(change: Int) {
        val mp = player ?: return
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                Log.i(TAG, "Another app took the audio; stopping")
                stopPlayback()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (mp.isPlaying) { mp.pause(); pausedForFocus = true }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (pausedForFocus) { pausedForFocus = false; mp.start() }
            }
        }
    }

    fun stopPlayback() {
        if (stopping) return
        stopping = true
        handler.removeCallbacksAndMessages(null)
        player?.let {
            try { it.stop() } catch (_: IllegalStateException) {}
            it.release()
        }
        player = null
        playing = false
        pausedForFocus = false
        restoreVolume()
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        Log.i(TAG, "Stopped")
        changed()
    }

    private fun fail(message: String) {
        Log.w(TAG, message)
        problem(message)
        stopPlayback()
    }

    private fun problem(message: String) {
        lastError = message
        val open = PendingIntent.getActivity(
            this, 2, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(this, SleepApp.CH_PROBLEMS)
            .setSmallIcon(R.drawable.ic_moon)
            .setContentTitle("Sleep sound didn't play")
            .setContentText(message)
            .setStyle(Notification.BigTextStyle().bigText(message))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIF_PROBLEM, n)
    }

    private fun playingNotification(fileName: String?): Notification {
        val stop = PendingIntent.getBroadcast(
            this, 1, Intent(this, StopReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = PendingIntent.getActivity(
            this, 3, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = Notification.Builder(this, SleepApp.CH_PLAYING)
            .setSmallIcon(R.drawable.ic_moon)
            .setContentTitle("Sleep sound is playing")
            .setContentText("Tap to stop" + (fileName?.let { " · $it" } ?: ""))
            // Tapping anywhere on the notification stops it: one tap, half asleep.
            .setContentIntent(stop)
            .setDeleteIntent(stop)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_stop), "Stop", stop).build())
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_moon), "Open app", open).build())
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setShowWhen(true)
            .setUsesChronometer(true)
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        return b.build()
    }

    override fun onDestroy() {
        if (player != null) {
            handler.removeCallbacksAndMessages(null)
            player?.release()
            player = null
            playing = false
            restoreVolume()
            focus?.let { audio.abandonAudioFocusRequest(it) }
            changed()
        }
        if (instance === this) instance = null
        super.onDestroy()
    }

    /** For tests: the running player. */
    internal fun playerForTest(): MediaPlayer? = player

    companion object {
        private const val TAG = "SleepPlayer"
        const val ACTION_PLAY = "com.yonatanariel.sleepsound.PLAY"
        const val EXTRA_WORKFLOW = "workflow_id"
        const val ACTION_STOP = "com.yonatanariel.sleepsound.STOP"
        const val NOTIF_PLAYING = 1
        const val NOTIF_PROBLEM = 2
        const val FADE_IN_MS = 15_000L
        const val FADE_OUT_MS = 20_000L

        @Volatile var playing = false
            private set
        @Volatile var startedAt = 0L
            private set
        @Volatile var lastError: String? = null
        @Volatile var instance: PlayerService? = null
            private set
        /** UI hook; called on the main thread. */
        var onChanged: (() -> Unit)? = null
        /** Tests can shorten "stop after". */
        @Volatile internal var stopAfterOverrideMs: Long? = null

        private fun changed() { onChanged?.invoke() }

        /** Plays the sound of [workflowId], or the main screen's sound when it is -1. */
        fun start(context: Context, workflowId: Long = -1L) {
            val i = Intent(context, PlayerService::class.java).setAction(ACTION_PLAY)
                .putExtra(EXTRA_WORKFLOW, workflowId)
            try {
                context.startForegroundService(i)
            } catch (e: Exception) {
                Log.e(TAG, "Could not start the player", e)
                lastError = "Android blocked the sound from starting (${e.javaClass.simpleName})."
            }
        }

        fun stop(context: Context) {
            val s = instance
            if (s != null) {
                s.stopPlayback()
            } else {
                context.getSystemService(NotificationManager::class.java).cancel(NOTIF_PLAYING)
            }
        }
    }
}
