package com.yonatanariel.sleepsound

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import com.yonatanariel.sleepsound.core.DeviceState
import java.time.ZonedDateTime

/** Reads what conditions need to know about the phone right now. */
object Device {
    fun state(context: Context): DeviceState {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        return DeviceState(
            now = ZonedDateTime.now(),
            charging = charging(battery),
            battery = level(battery),
            wifiConnected = wifiConnected(context),
            wifiSsid = wifiSsid(context),
        )
    }

    fun charging(battery: Intent?): Boolean {
        val plugged = battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        return plugged != 0
    }

    fun level(battery: Intent?): Int {
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        return if (level < 0 || scale <= 0) 50 else level * 100 / scale
    }

    fun wifiConnected(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        return cm.allNetworks.any { n ->
            cm.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
    }

    /** True when Android will tell us Wi-Fi names (needs location permission). */
    fun canReadWifiName(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** The connected network's name, or null when not connected or Android hides it. */
    @Suppress("DEPRECATION")
    fun wifiSsid(context: Context): String? {
        if (!canReadWifiName(context)) return null
        val wm = context.applicationContext.getSystemService(WifiManager::class.java) ?: return null
        val raw = wm.connectionInfo?.ssid ?: return null
        val name = raw.trim('"')
        return if (name.isEmpty() || name == "<unknown ssid>") null else name
    }
}
