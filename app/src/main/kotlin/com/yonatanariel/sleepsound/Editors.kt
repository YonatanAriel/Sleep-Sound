package com.yonatanariel.sleepsound

import android.Manifest
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.provider.Settings
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.NumberPicker
import android.widget.Toast
import com.yonatanariel.sleepsound.core.AppTrigger
import com.yonatanariel.sleepsound.core.AutoTap
import com.yonatanariel.sleepsound.core.BatteryCondition
import com.yonatanariel.sleepsound.core.Action
import com.yonatanariel.sleepsound.core.BatteryTempTrigger
import com.yonatanariel.sleepsound.core.BatteryTrigger
import com.yonatanariel.sleepsound.core.CalendarTrigger
import com.yonatanariel.sleepsound.core.BluetoothTrigger
import com.yonatanariel.sleepsound.core.ChargingCondition
import com.yonatanariel.sleepsound.core.ChargingTrigger
import com.yonatanariel.sleepsound.core.Condition
import com.yonatanariel.sleepsound.core.Describe
import com.yonatanariel.sleepsound.core.Labels
import com.yonatanariel.sleepsound.core.Notify
import com.yonatanariel.sleepsound.core.PlaySound
import com.yonatanariel.sleepsound.core.RingerMode
import com.yonatanariel.sleepsound.core.RoamingTrigger
import com.yonatanariel.sleepsound.core.TimeTrigger
import com.yonatanariel.sleepsound.core.TimeWindow
import com.yonatanariel.sleepsound.core.Trigger
import com.yonatanariel.sleepsound.core.UsageSource
import com.yonatanariel.sleepsound.core.UsageTrigger
import com.yonatanariel.sleepsound.core.WifiCondition
import com.yonatanariel.sleepsound.core.WifiTrigger
import com.yonatanariel.sleepsound.core.Workflow

/** The dialogs that build workflows, triggers and conditions. Plain dialogs, no libraries. */
class Editors(private val a: MainActivity, private val store: Store) {

    fun save(w: Workflow) {
        store.upsert(w)
        changed()
        if (w.enabled) askFor(listOf(w))
    }

    private fun changed() {
        Scheduler.reschedule(a)
        Monitor.sync(a)
        a.refreshNow()
    }

    /** Asks for whatever these workflows need and don't have yet: calendar, Do Not Disturb, Accessibility. */
    fun askFor(list: List<Workflow>) {
        val calendar = list.any { it.trigger is CalendarTrigger } && !MeetingWatch.canRead(a)
        val ringer = list.any { it.action is RingerMode } && !Ringer.allowed(a)
        val tap = list.any { needsTap(it) } && !TapService.enabled(a)
        val then = {
            if (ringer) askRinger() else if (tap) askAccessibility()
        }
        if (calendar) {
            a.ask(arrayOf(Manifest.permission.READ_CALENDAR)) { ok ->
                if (ok) Monitor.restart(a)
                else Toast.makeText(a, "Without the calendar, meeting workflows can't run", Toast.LENGTH_LONG).show()
                then()
            }
        } else {
            then()
        }
    }

    fun askRinger() {
        AlertDialog.Builder(a)
            .setTitle("Allow Do Not Disturb access")
            .setMessage("To silence the phone and put the ringer back, Android needs you to allow Sleep Sound in Do Not Disturb access.")
            .setPositiveButton("Open settings") { _, _ -> a.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
            .setNegativeButton("Later", null)
            .show()
    }

    // New workflow

    fun addWorkflow() {
        val kinds = arrayOf(
            "Ready-made workflows",
            "Skip YouTube ads",
            "Charger plugged in or unplugged",
            "Battery level",
            "Bluetooth device connects or disconnects",
            "Wi-Fi connects or disconnects",
            "An app opens or closes",
            "A calendar event starts or ends",
            "Roaming starts or ends",
            "Battery gets hot",
            "Time spent: screen, headphones or apps",
            "A time of day",
        )
        AlertDialog.Builder(a)
            .setTitle("New workflow")
            .setItems(kinds) { _, i ->
                when (i) {
                    0 -> addPreset()
                    1 -> addYouTubeSkip()
                    11 -> TimePickerDialog(a, { _, h, m ->
                        pickDaysFor(null) { days ->
                            pickAction(null) { act -> save(Workflow(store.newId(), TimeTrigger(h, m, days), act)) }
                        }
                    }, 18, 0, true).show()
                    else -> pickTrigger(i - 2, null) { t ->
                        pickAction(null) { act -> save(Workflow(store.newId(), t, act)) }
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun addPreset() {
        choose("Ready-made workflows", Presets.ALL.map { it.title }.toTypedArray()) { i ->
            val list = Presets.ALL[i].build(store.newId())
            list.forEach { store.upsert(it) }
            changed()
            Toast.makeText(a, "Added. Tap it to change any value.", Toast.LENGTH_LONG).show()
            askFor(list)
        }
    }

    // Actions

    private fun pickAction(old: Action?, done: (Action) -> Unit) {
        choose("Then", arrayOf("Play the sound", "Show a reminder", "Change the ringer")) { i ->
            when (i) {
                0 -> done(PlaySound())
                1 -> reminder(old as? Notify) { done(it) }
                else -> ringer { done(it) }
            }
        }
    }

    private fun reminder(old: Notify?, done: (Notify) -> Unit) {
        text("Reminder title", old?.title ?: "") { title ->
            if (title.isEmpty()) return@text
            text("Reminder text (optional)", old?.text ?: "") { body -> done(Notify(title, body)) }
        }
    }

    private fun ringer(done: (RingerMode) -> Unit) {
        val modes = RingerMode.Mode.values()
        choose("Set the ringer to", arrayOf("Silent", "Vibrate", "Normal", "What it was before")) { i -> done(RingerMode(modes[i])) }
    }

    private fun addYouTubeSkip() {
        if (store.workflows.any { it.action == AutoTap.YOUTUBE_SKIP_ADS }) {
            Toast.makeText(a, "You already have it", Toast.LENGTH_SHORT).show()
            if (!TapService.enabled(a)) askAccessibility()
        } else {
            save(Workflow(store.newId(), AppTrigger(AutoTap.YOUTUBE, "YouTube"), AutoTap.YOUTUBE_SKIP_ADS))
        }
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
        val t = w.trigger
        when {
            w.action is AutoTap -> Unit
            t is TimeTrigger -> options += "Change time and days" to { a.editSchedule(w) }
            t is UsageTrigger -> {
                options += "Change minutes (now ${t.minutes})" to {
                    number("Minutes of ${Describe.source(t.source)}", 1, 600, t.minutes) { m -> save(w.copy(trigger = t.copy(minutes = m))) }
                }
                options += "Change break (now ${Describe.duration(t.breakSeconds)})" to {
                    seconds(t.breakSeconds) { sec -> save(w.copy(trigger = t.copy(breakSeconds = sec))) }
                }
                options += "Change the break-over message" to {
                    text("Shown when the break ends (empty for none)", t.breakEndText) { msg -> save(w.copy(trigger = t.copy(breakEndText = msg))) }
                }
                val src = t.source
                if (src is UsageSource.Apps) options += "Change apps" to {
                    pickApps(src.packages) { apps -> save(w.copy(trigger = t.copy(source = apps))) }
                }
            }
            else -> options += "Change trigger" to {
                pickTrigger(kindOf(t), t) { nt -> save(w.copy(trigger = nt, enabled = true)) }
            }
        }
        when (val act = w.action) {
            is Notify -> options += "Change reminder" to { reminder(act) { n -> save(w.copy(action = n)) } }
            is RingerMode -> options += "Change ringer mode" to { ringer { r -> save(w.copy(action = r)) } }
            else -> Unit
        }
        if (w.action !is AutoTap) options += "Change what it does" to { pickAction(w.action) { act -> save(w.copy(action = act)) } }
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
        is AppTrigger -> 4
        is CalendarTrigger -> 5
        is RoamingTrigger -> 6
        is BatteryTempTrigger -> 7
        else -> 8
    }

    // Triggers. kind: 0 charging, 1 battery, 2 Bluetooth, 3 Wi-Fi, 4 app, 5 calendar, 6 roaming,
    // 7 battery heat, 8 time spent.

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
            4 -> choose("When the app", arrayOf("Opens", "Closes")) { i ->
                pickApp { pkg, name -> done(AppTrigger(pkg, name, opened = i == 0)) }
            }
            5 -> choose("When a calendar event", arrayOf("Starts", "Ends")) { i -> done(CalendarTrigger(i == 0)) }
            6 -> choose("When roaming", arrayOf("Starts", "Ends")) { i -> done(RoamingTrigger(i == 0)) }
            7 -> number("Battery temperature (°C)", 30, 60, (old as? BatteryTempTrigger)?.celsius ?: 42) { c -> done(BatteryTempTrigger(c)) }
            else -> choose("Count time of", arrayOf("Screen on and unlocked", "Headphones connected", "Apps I pick")) { i ->
                val start = { src: UsageSource ->
                    number("After how many minutes", 1, 600, if (i == 1) 50 else if (i == 0) 20 else 30) { m ->
                        seconds(if (i == 1) 600 else 20) { sec -> done(UsageTrigger(src, m, sec)) }
                    }
                }
                when (i) {
                    0 -> start(UsageSource.Screen)
                    1 -> start(UsageSource.Headphones)
                    else -> pickApps(emptyList()) { src -> start(src) }
                }
            }
        }
    }

    private fun needsTap(w: Workflow): Boolean =
        w.trigger is AppTrigger || (w.trigger as? UsageTrigger)?.source is UsageSource.Apps

    /** A break length: seconds or minutes. */
    private fun seconds(start: Int, done: (Int) -> Unit) {
        choose("Break length in", arrayOf("Seconds", "Minutes")) { i ->
            if (i == 0) number("Break (seconds)", 5, 300, start.coerceAtMost(300)) { done(it) }
            else number("Break (minutes)", 1, 120, (start / 60).coerceAtLeast(1)) { done(it * 60) }
        }
    }

    private fun launcherApps(): List<Pair<String, String>> {
        val pm = a.packageManager
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { it.first != a.packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
    }

    private fun pickApps(selected: List<String>, done: (UsageSource.Apps) -> Unit) {
        val apps = launcherApps()
        val checked = BooleanArray(apps.size) { apps[it].first in selected }
        AlertDialog.Builder(a)
            .setTitle("Which apps")
            .setMultiChoiceItems(apps.map { it.second }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton("OK") { _, _ ->
                val picked = apps.filterIndexed { i, _ -> checked[i] }
                // Keep apps that were picked before but aren't installed now (like TikTok's other package name).
                val missing = selected.filter { p -> apps.none { it.first == p } }
                if (picked.isEmpty()) Toast.makeText(a, "Pick at least one app", Toast.LENGTH_SHORT).show()
                else done(UsageSource.Apps(picked.map { it.first } + missing, picked.map { it.second }))
            }
            .setNegativeButton("Cancel", null)
            .show()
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
        val apps = launcherApps()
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

    /** Days for a time trigger. None picked means once. */
    private fun pickDaysFor(old: Set<java.time.DayOfWeek>?, done: (Set<java.time.DayOfWeek>) -> Unit) {
        val checked = BooleanArray(7) { i -> old?.contains(Labels.WEEK[i]) ?: true }
        AlertDialog.Builder(a)
            .setTitle("Repeat on")
            .setMultiChoiceItems(Labels.LONG.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton("OK") { _, _ -> done(Labels.WEEK.filterIndexed { i, _ -> checked[i] }.toSet()) }
            .setNegativeButton("Cancel", null)
            .show()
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

    private fun text(title: String, start: String, done: (String) -> Unit) {
        val field = EditText(a).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setText(start)
            setSelection(start.length)
        }
        AlertDialog.Builder(a)
            .setTitle(title)
            .setView(padded(field))
            .setPositiveButton("OK") { _, _ -> done(field.text.toString().trim()) }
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
