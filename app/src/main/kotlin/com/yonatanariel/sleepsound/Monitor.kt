package com.yonatanariel.sleepsound

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.CalendarContract
import android.telephony.TelephonyManager
import android.util.Log
import com.yonatanariel.sleepsound.core.BatteryTempTrigger
import com.yonatanariel.sleepsound.core.BatteryTrigger
import com.yonatanariel.sleepsound.core.CalendarTrigger
import com.yonatanariel.sleepsound.core.BluetoothTrigger
import com.yonatanariel.sleepsound.core.ChargingTrigger
import com.yonatanariel.sleepsound.core.Event
import com.yonatanariel.sleepsound.core.RoamingTrigger
import com.yonatanariel.sleepsound.core.Rules
import com.yonatanariel.sleepsound.core.UsageTrigger
import com.yonatanariel.sleepsound.core.WifiTrigger

/**
 * Android no longer wakes apps for charging, battery, Wi-Fi or Bluetooth changes, so while a
 * workflow needs one of those this small foreground service listens for them. It runs only when
 * such a workflow is on. App triggers come from [TapService] instead.
 */
class Monitor : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var registered = false
    private var lastBattery = -1
    private var lastTemp = Int.MIN_VALUE
    private var roaming: Boolean? = null
    private var cellCallback: ConnectivityManager.NetworkCallback? = null
    private var audioCallback: AudioDeviceCallback? = null
    private var calendarObserver: ContentObserver? = null
    private var wifiUp: Boolean? = null
    private var wifiCallback: ConnectivityManager.NetworkCallback? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> emit(Event.Charging(true))
                Intent.ACTION_POWER_DISCONNECTED -> emit(Event.Charging(false))
                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = Device.level(intent)
                    // The first value only sets the starting point; triggers fire on a change.
                    if (lastBattery >= 0 && level != lastBattery) emit(Event.Battery(lastBattery, level))
                    lastBattery = level
                    val temp = intent.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
                    if (temp != Int.MIN_VALUE) {
                        if (lastTemp != Int.MIN_VALUE && temp != lastTemp) emit(Event.BatteryTemp(lastTemp, temp))
                        lastTemp = temp
                    }
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF, Intent.ACTION_USER_PRESENT ->
                    UsageTracker.refresh(this@Monitor)
                BluetoothDevice.ACTION_ACL_CONNECTED -> emit(Event.Bluetooth(true, deviceName(intent)))
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> emit(Event.Bluetooth(false, deviceName(intent)))
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        goForeground()
        listen()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        if (registered) unregisterReceiver(receiver)
        wifiCallback?.let { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) }
        cellCallback?.let { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) }
        audioCallback?.let { getSystemService(AudioManager::class.java).unregisterAudioDeviceCallback(it) }
        calendarObserver?.let { contentResolver.unregisterContentObserver(it) }
        super.onDestroy()
    }

    private fun goForeground() {
        val open = PendingIntent.getActivity(
            this, 3, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val n = Notification.Builder(this, SleepApp.CH_MONITOR)
            .setSmallIcon(R.drawable.ic_moon)
            .setContentTitle("Watching for your workflow triggers")
            .setContentText("Long-press to hide this notification. Workflows keep working.")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(ID, n)
        }
    }

    private fun listen() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            if (canBluetooth(this@Monitor)) {
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            }
        }
        // System broadcasts; RECEIVER_EXPORTED is required to receive them on Android 14+.
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, RECEIVER_EXPORTED)
        else registerReceiver(receiver, filter)
        registered = true

        val cm = getSystemService(ConnectivityManager::class.java)
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = wifiChanged()
            override fun onLost(network: Network) = wifiChanged()
        }
        cm.registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), cb)
        wifiCallback = cb
        // The callback reports the current state at once; that is the starting point, not a change.
        wifiUp = Device.wifiConnected(this)

        // Roaming: checked whenever the mobile network changes.
        roaming = isRoaming()
        val cell = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = roamingChanged()
            override fun onLost(network: Network) = roamingChanged()
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = roamingChanged()
        }
        try {
            cm.registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR).build(), cell)
            cellCallback = cell
        } catch (e: Exception) {
            Log.w(TAG, "No mobile network callback: $e")
        }

        // Headphones, for usage timers.
        val audio = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = UsageTracker.refresh(this@Monitor)
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = UsageTracker.refresh(this@Monitor)
        }
        getSystemService(AudioManager::class.java).registerAudioDeviceCallback(audio, handler)
        audioCallback = audio

        // Calendar edits move the next meeting alarm.
        if (MeetingWatch.canRead(this)) {
            val obs = object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) {
                    handler.removeCallbacksAndMessages(CALENDAR)
                    handler.postAtTime({ MeetingWatch.arm(this@Monitor) }, CALENDAR, android.os.SystemClock.uptimeMillis() + 3000)
                }
            }
            try {
                contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, obs)
                calendarObserver = obs
            } catch (e: Exception) {
                Log.w(TAG, "Can't watch the calendar: $e")
            }
        }
        UsageTracker.refresh(this)
    }

    private fun isRoaming(): Boolean = try {
        getSystemService(TelephonyManager::class.java)?.isNetworkRoaming == true
    } catch (e: Exception) {
        false
    }

    private fun roamingChanged() {
        handler.removeCallbacksAndMessages(ROAMING)
        handler.postAtTime({
            val now = isRoaming()
            if (roaming != null && now != roaming) emit(Event.Roaming(now))
            roaming = now
        }, ROAMING, android.os.SystemClock.uptimeMillis() + 2000)
    }

    private fun wifiChanged() {
        // Give Android a moment to settle, so a quick drop-and-reconnect counts as one change.
        handler.removeCallbacksAndMessages(WIFI)
        handler.postAtTime({
            val up = Device.wifiConnected(this)
            if (up != wifiUp) {
                wifiUp = up
                emit(Event.Wifi(up, if (up) Device.wifiSsid(this) else lastSsid))
            }
            if (up) lastSsid = Device.wifiSsid(this)
        }, WIFI, android.os.SystemClock.uptimeMillis() + 2000)
    }

    private var lastSsid: String? = null

    private fun emit(event: Event) {
        Log.i(TAG, "Event $event")
        Runner.onEvent(this, event)
    }

    @Suppress("DEPRECATION", "MissingPermission")
    private fun deviceName(intent: Intent): String? = try {
        val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
        device?.name
    } catch (e: SecurityException) {
        null
    }

    companion object {
        private const val TAG = "SleepMonitor"
        private const val ID = 7
        private val WIFI = Any()
        private val ROAMING = Any()
        private val CALENDAR = Any()

        @Volatile var running = false
            private set

        /** Trigger kinds this service listens for. */
        private val KINDS = setOf(
            ChargingTrigger::class.java, BatteryTrigger::class.java,
            BluetoothTrigger::class.java, WifiTrigger::class.java,
            CalendarTrigger::class.java, RoamingTrigger::class.java, BatteryTempTrigger::class.java,
        )

        fun canBluetooth(context: Context): Boolean = Build.VERSION.SDK_INT < 31 ||
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

        /** True when an enabled workflow needs this service. */
        fun needed(context: Context): Boolean {
            val list = Store(context).workflows
            return Rules.needs(list).any { it in KINDS } || list.any { it.enabled && it.trigger is UsageTrigger }
        }

        /** Starts the service afresh, after a permission it uses was granted. */
        fun restart(context: Context) {
            if (running) context.stopService(Intent(context, Monitor::class.java))
            sync(context)
        }

        /** Starts or stops the service to match the workflows. Call after any change. */
        fun sync(context: Context) {
            MeetingWatch.arm(context)
            UsageTracker.refresh(context)
            val need = needed(context)
            val intent = Intent(context, Monitor::class.java)
            try {
                if (need) context.startForegroundService(intent)
                else if (running) context.stopService(intent)
            } catch (e: Exception) {
                // Android blocks starting it from the background in some cases; the next app
                // start or reboot tries again.
                Log.w(TAG, "Could not ${if (need) "start" else "stop"} the monitor: $e")
            }
        }

    }
}
