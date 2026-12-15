package com.yonatanariel.sleepsound

import android.Manifest
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.NumberPicker
import android.widget.Toast
import com.yonatanariel.sleepsound.core.AppTrigger
import com.yonatanariel.sleepsound.core.AutoTap
import com.yonatanariel.sleepsound.core.BatteryCondition
import com.yonatanariel.sleepsound.core.BatteryTrigger
import com.yonatanariel.sleepsound.core.BluetoothTrigger
import com.yonatanariel.sleepsound.core.ChargingCondition
import com.yonatanariel.sleepsound.core.ChargingTrigger
import com.yonatanariel.sleepsound.core.Condition
import com.yonatanariel.sleepsound.core.Describe
import com.yonatanariel.sleepsound.core.Labels
import com.yonatanariel.sleepsound.core.PlaySound
import com.yonatanariel.sleepsound.core.TimeWindow
import com.yonatanariel.sleepsound.core.Trigger
import com.yonatanariel.sleepsound.core.WifiCondition
import com.yonatanariel.sleepsound.core.WifiTrigger
import com.yonatanariel.sleepsound.core.Workflow

/** The dialogs that build workflows, triggers and conditions. Plain dialogs, no libraries. */
class Editors(private val a: MainActivity, private val store: Store) {

    fun save(w: Workflow) {
        store.upsert(w)
        Scheduler.reschedule(a)
        Monitor.sync(a)
        a.refreshNow()
    }

    // New workflow

    fun addWorkflow() {
        val kinds = arrayOf(
            "Skip YouTube ads",
            "Charger plugged in or unplugged",
            "Battery level",
            "Bluetooth device connects or disconnects",
            "Wi-Fi connects or disconnects",
            "An app opens or closes",
        )
        AlertDialog.Builder(a)
            .setTitle("New workflow")
            .setItems(kinds) { _, i ->
                when (i) {
                    0 -> addYouTubeSkip()
                    else -> pickTrigger(i - 1, null) { t -> save(Workflow(store.newId(), t, PlaySound())) }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun addYouTubeSkip() {
        if (store.workflows.any { it.action == AutoTap.YOUTUBE_SKIP_ADS }) {
            Toast.makeText(a, "You already have it", Toast.LENGTH_SHORT).show()
        } else {
            save(Workflow(store.newId(), AppTrigger(AutoTap.YOUTUBE, "YouTube"), AutoTap.YOUTUBE_SKIP_ADS))
        }
        if (!TapService.enabled(a)) askAccessibility()
    }

    fun askAccessibility() {
        AlertDialog.Builder(a)
            .setTitle("Turn on Accessibility")
            .setMessage(
                "App and YouTube workflows need Sleep Sound turned on in Accessibility. " +
                    "It lets the app see which app is open and tap the buttons you chose. Nothing else.\n\n" +
                    "If the switch is grey, open App info, tap the ⋮ menu, choose Allow restricted settings, and try again.",
            )
            .setPositiveButton("Open Accessibility") { _, _ -> a.openAccessibility() }
            .setNeutralButton("App info") { _, _ -> a.openAppInfo() }
            .setNegativeButton("Later", null)
            .show()
    }

    // Editing

    fun edit(w: Workflow) {
        val options = mutableListOf<Pair<String, () -> Unit>>()
        when {
            w.action is AutoTap -> Unit
            w.trigger is com.yonatanariel.sleepsound.core.TimeTrigger -> options += "Change time and days" to { a.editSchedule(w) }
            else -> options += "Change trigger" to {
                pickTrigger(kindOf(w.trigger), w.trigger) { t -> save(w.copy(trigger = t, enabled = true)) }
            }
        }
        options += "Conditions (${w.conditions.size})" to { conditions(w) }
        AlertDialog.Builder(a)
            .setTitle(Describe.trigger(w.trigger))
            .setItems(options.map { it.first }.toTypedArray()) { _, i -> options[i].second() }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun kindOf(t: Trigger): Int = when (t) {
        is ChargingTrigger -> 0
        is BatteryTrigger -> 1
        is BluetoothTrigger -> 2
        is WifiTrigger -> 3
        else -> 4
    }

    // Triggers. kind: 0 charging, 1 battery, 2 Bluetooth, 3 Wi-Fi, 4 app.

    private fun pickTrigger(kind: Int, old: Trigger?, done: (Trigger) -> Unit) {
        when (kind) {
            0 -> choose("When the charger is", arrayOf("Plugged in", "Unplugged")) { i -> done(ChargingTrigger(i == 0)) }
            1 -> choose("When the battery", arrayOf("Drops to a level", "Rises to a level")) { i ->
                val below = i == 0
                val start = (old as? BatteryTrigger)?.percent ?: if (below) 20 else 85
                number("Battery level (%)", 1, 100, start) { p -> done(BatteryTrigger(below, p)) }
            }
            2 -> needBluetooth {
                choose("When a Bluetooth device", arrayOf("Connects", "Disconnects")) { i ->
                    val names = bondedNames()
                    choose("Which device", (listOf("Any device") + names).toTypedArray()) { d ->
                        done(BluetoothTrigger(i == 0, if (d == 0) null else names[d - 1]))
                    }
                }
            }
            3 -> choose("When Wi-Fi", arrayOf("Connects", "Disconnects")) { i ->
                wifiName((old as? WifiTrigger)?.ssid) { ssid -> done(WifiTrigger(i == 0, ssid)) }
            }
            else -> choose("When the app", arrayOf("Opens", "Closes")) { i ->
                pickApp { pkg, name ->
                    done(AppTrigger(pkg, name, opened = i == 0))
                    if (!TapService.enabled(a)) askAccessibility()
                }
            }
        }
    }

    private fun needBluetooth(then: () -> Unit) {
        if (Monitor.canBluetooth(a)) then()
        else a.ask(arrayOf(Manifest.permission.BLUETOOTH_CONNECT)) { ok ->
            if (ok) then() else Toast.makeText(a, "Bluetooth workflows need the Nearby devices permission", Toast.LENGTH_LONG).show()
        }
    }

    @Suppress("MissingPermission")
    private fun bondedNames(): List<String> = try {
        a.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices
            ?.mapNotNull { it.name }?.distinct()?.sorted() ?: emptyList()
    } catch (e: SecurityException) {
        emptyList()
    }

    /** Any network (null) or a named one. Naming one needs location, because Android hides names without it. */
    private fun wifiName(old: String?, done: (String?) -> Unit) {
        choose("Which network", arrayOf("Any Wi-Fi network", "A network I name")) { i ->
            if (i == 0) return@choose done(null)
            val type = {
                val field = EditText(a).apply {
                    inputType = InputType.TYPE_CLASS_TEXT
                    setText(old ?: Device.wifiSsid(a) ?: "")
                    hint = "Network name"
                }
                AlertDialog.Builder(a)
                    .setTitle("Network name")
                    .setView(padded(field))
                    .setPositiveButton("OK") { _, _ ->
                        val name = field.text.toString().trim()
                        done(name.ifEmpty { null })
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            if (Device.canReadWifiName(a)) type()
            else a.ask(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) { ok ->
                if (!ok) Toast.makeText(a, "Without location, Android hides Wi-Fi names, so this would never match", Toast.LENGTH_LONG).show()
                type()
            }
        }
    }

    private fun pickApp(done: (String, String) -> Unit) {
        val pm = a.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { it.first != a.packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
        choose("Which app", apps.map { it.second }.toTypedArray()) { i -> done(apps[i].first, apps[i].second) }
    }

    // Conditions

    fun conditions(w: Workflow) {
        val list = w.conditions
        val keep = BooleanArray(list.size) { true }
        AlertDialog.Builder(a)
            .setTitle("Only run if")
            .apply {
                if (list.isEmpty()) setMessage("No conditions yet, so it always runs.")
                else setMultiChoiceItems(list.map { Describe.condition(it) }.toTypedArray(), keep) { _, i, on -> keep[i] = on }
            }
            .setPositiveButton("Save") { _, _ -> save(w.copy(conditions = list.filterIndexed { i, _ -> keep[i] })) }
            .setNeutralButton("Add") { _, _ ->
                val kept = w.copy(conditions = list.filterIndexed { i, _ -> keep[i] })
                newCondition { c -> conditions(kept.copy(conditions = kept.conditions + c).also { save(it) }) }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun newCondition(done: (Condition) -> Unit) {
        val kinds = arrayOf("Time of day", "Charging", "Battery level", "Wi-Fi")
        choose("Add a condition", kinds) { k ->
            when (k) {
                0 -> TimePickerDialog(a, { _, h1, m1 ->
                    TimePickerDialog(a, { _, h2, m2 ->
                        pickDays { days -> done(TimeWindow(h1 * 60 + m1, h2 * 60 + m2, days)) }
                    }, 7, 0, true).apply { setTitle("Until") }.show()
                }, 23, 0, true).apply { setTitle("From") }.show()
                1 -> choose("Only while", arrayOf("Charging", "Not charging")) { i -> done(ChargingCondition(i == 0)) }
                2 -> choose("Only when the battery is", arrayOf("At most", "At least")) { i ->
                    number("Battery level (%)", 0, 100, if (i == 0) 20 else 50) { p -> done(BatteryCondition(i == 0, p)) }
                }
                else -> choose("Only when", arrayOf("On Wi-Fi", "Not on Wi-Fi")) { i ->
                    if (i == 1) done(WifiCondition(false)) else wifiName(null) { ssid -> done(WifiCondition(true, ssid)) }
                }
            }
        }
    }

    private fun pickDays(done: (Set<java.time.DayOfWeek>) -> Unit) {
        val checked = BooleanArray(7) { true }
        AlertDialog.Builder(a)
            .setTitle("On these days (when it starts)")
            .setMultiChoiceItems(Labels.LONG.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton("OK") { _, _ ->
                val days = Labels.WEEK.filterIndexed { i, _ -> checked[i] }.toSet()
                // All days or none both mean every day.
                done(if (days.size == 7) emptySet() else days)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // Small helpers

    private fun choose(title: String, items: Array<String>, done: (Int) -> Unit) {
        AlertDialog.Builder(a)
            .setTitle(title)
            .setItems(items) { _, i -> done(i) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun number(title: String, min: Int, max: Int, start: Int, done: (Int) -> Unit) {
        val picker = NumberPicker(a).apply {
            minValue = min
            maxValue = max
            value = start.coerceIn(min, max)
            wrapSelectorWheel = false
        }
        AlertDialog.Builder(a)
            .setTitle(title)
            .setView(padded(picker))
            .setPositiveButton("OK") { _, _ -> done(picker.value) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun padded(v: android.view.View): FrameLayout {
        val pad = (20 * a.resources.displayMetrics.density).toInt()
        return FrameLayout(a).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(v)
        }
    }


}
