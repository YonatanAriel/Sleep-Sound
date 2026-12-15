package com.yonatanariel.sleepsound

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.yonatanariel.sleepsound.core.AppTrigger
import com.yonatanariel.sleepsound.core.CalendarTrigger
import com.yonatanariel.sleepsound.core.Describe
import com.yonatanariel.sleepsound.core.RingerMode
import com.yonatanariel.sleepsound.core.UsageSource
import com.yonatanariel.sleepsound.core.UsageTrigger
import com.yonatanariel.sleepsound.core.Labels
import com.yonatanariel.sleepsound.core.PlaySound
import com.yonatanariel.sleepsound.core.TimeTrigger
import com.yonatanariel.sleepsound.core.Workflow
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class MainActivity : Activity() {
    private lateinit var store: Store
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 20_000)
        }
    }

    private lateinit var statusLabel: TextView
    private lateinit var statusTitle: TextView
    private lateinit var statusSub: TextView
    private lateinit var stopButton: Button
    private lateinit var playButton: Button
    private lateinit var setupCard: View
    private lateinit var fileName: TextView
    private lateinit var volumeValue: TextView
    private lateinit var volumeSeek: SeekBar
    private lateinit var scheduleList: LinearLayout
    private lateinit var emptyText: TextView
    private lateinit var workflowList: LinearLayout
    private lateinit var workflowEmpty: TextView
    private lateinit var editors: Editors

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        store = Store(this)

        statusLabel = findViewById(R.id.statusLabel)
        statusTitle = findViewById(R.id.statusTitle)
        statusSub = findViewById(R.id.statusSub)
        stopButton = findViewById(R.id.stopButton)
        playButton = findViewById(R.id.playButton)
        setupCard = findViewById(R.id.setupCard)
        fileName = findViewById(R.id.fileName)
        volumeValue = findViewById(R.id.volumeValue)
        volumeSeek = findViewById(R.id.volumeSeek)
        scheduleList = findViewById(R.id.scheduleList)
        emptyText = findViewById(R.id.emptyText)
        workflowList = findViewById(R.id.workflowList)
        workflowEmpty = findViewById(R.id.workflowEmpty)
        editors = Editors(this, store)
        findViewById<Button>(R.id.addWorkflowButton).setOnClickListener { editors.addWorkflow() }
        findViewById<Button>(R.id.tapButton).setOnClickListener { openAccessibility() }
        findViewById<Button>(R.id.appInfoButton).setOnClickListener { openAppInfo() }
        findViewById<Button>(R.id.dndButton).setOnClickListener { editors.askRinger() }
        findViewById<Button>(R.id.calendarButton).setOnClickListener {
            ask(arrayOf(Manifest.permission.READ_CALENDAR)) { ok -> if (ok) Monitor.restart(this); refresh() }
        }

        stopButton.setOnClickListener { PlayerService.stop(this); refresh() }
        playButton.setOnClickListener {
            if (store.fileUri == null) {
                Toast.makeText(this, "Choose a sound file first", Toast.LENGTH_SHORT).show()
            } else {
                PlayerService.start(this)
            }
        }
        findViewById<Button>(R.id.chooseFile).setOnClickListener { chooseFile() }
        findViewById<Button>(R.id.addButton).setOnClickListener { editSchedule(null) }
        findViewById<Button>(R.id.notifButton).setOnClickListener { askNotifications(fromButton = true) }
        findViewById<Button>(R.id.alarmButton).setOnClickListener {
            if (Build.VERSION.SDK_INT >= 31) {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            }
        }
        findViewById<Button>(R.id.batteryButton).setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }

        volumeSeek.progress = store.volumePercent
        volumeValue.text = "${store.volumePercent}%"
        volumeSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                volumeValue.text = "$p%"
                if (fromUser) {
                    store.volumePercent = p
                    PlayerService.instance?.setVolumePercent(p)
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) {
                store.volumePercent = sb.progress
                PlayerService.instance?.setVolumePercent(sb.progress)
            }
        })

        findViewById<Switch>(R.id.fadeSwitch).apply {
            isChecked = store.fadeIn
            setOnCheckedChangeListener { _, on -> store.fadeIn = on }
        }
        findViewById<Switch>(R.id.loopSwitch).apply {
            isChecked = store.loop
            setOnCheckedChangeListener { _, on ->
                store.loop = on
                PlayerService.instance?.setLooping(on)
            }
        }
        findViewById<Spinner>(R.id.stopSpinner).apply {
            adapter = ArrayAdapter(
                this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                Labels.STOP_AFTER.map { Labels.stopAfter(it) },
            )
            setSelection(Labels.STOP_AFTER.indexOf(store.stopAfterMinutes).coerceAtLeast(0))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                    store.stopAfterMinutes = Labels.STOP_AFTER[pos]
                }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        }

        if (!store.askedNotifications) askNotifications(fromButton = false)
    }

    override fun onResume() {
        super.onResume()
        PlayerService.onChanged = { runOnUiThread { refresh() } }
        Scheduler.reschedule(this)
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        PlayerService.onChanged = null
        handler.removeCallbacks(ticker)
    }

    private fun chooseFile() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("audio/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        try {
            startActivityForResult(i, REQ_FILE)
        } catch (e: Exception) {
            Toast.makeText(this, "No file picker found on this phone", Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Activity result API needs AndroidX; this app has no dependencies.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_FILE || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            // Keeps access to the file after a reboot, without any storage permission.
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            Toast.makeText(this, "Android didn't allow keeping access to that file. Try another location.", Toast.LENGTH_LONG).show()
            return
        }
        val old = store.fileUri
        if (old != null && old != uri.toString()) {
            try {
                contentResolver.releasePersistableUriPermission(Uri.parse(old), Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {}
        }
        store.fileUri = uri.toString()
        store.fileName = displayName(uri) ?: uri.lastPathSegment ?: "Sound file"
        refresh()
    }

    private fun displayName(uri: Uri): String? = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }

    private fun askNotifications(fromButton: Boolean) {
        store.askedNotifications = true
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            (!fromButton || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) || !triedOnce)
        ) {
            triedOnce = true
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
        } else if (fromButton) {
            startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            )
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_ASK) {
            val then = pending
            pending = null
            then?.invoke(grantResults.isNotEmpty() && grantResults.any { it == PackageManager.PERMISSION_GRANTED })
        }
        refresh()
    }

    private var pending: ((Boolean) -> Unit)? = null

    /** Asks for [permissions], then calls [then] with whether any was granted. */
    fun ask(permissions: Array<String>, then: (Boolean) -> Unit) {
        pending = then
        requestPermissions(permissions, REQ_ASK)
    }

    fun refreshNow() = refresh()

    fun openAccessibility() {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    fun openAppInfo() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    /** Adds or edits a "play the sound at a time" workflow. */
    fun editSchedule(existing: Workflow?) {
        val t = existing?.trigger as? TimeTrigger
        val h = t?.hour ?: 6
        val m = t?.minute ?: 30
        TimePickerDialog(this, { _, hour, minute -> pickDays(existing, hour, minute) }, h, m, true).show()
    }

    private fun pickDays(existing: Workflow?, hour: Int, minute: Int) {
        val oldDays = (existing?.trigger as? TimeTrigger)?.days
        val checked = BooleanArray(7) { i -> oldDays?.contains(Labels.WEEK[i]) ?: true }
        AlertDialog.Builder(this)
            .setTitle("Repeat at ${Labels.time(hour, minute)} on")
            .setMultiChoiceItems(Labels.LONG.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton("Save") { _, _ ->
                val days = Labels.WEEK.filterIndexed { i, _ -> checked[i] }.toSet()
                val trigger = TimeTrigger(hour, minute, days)
                val w = existing?.copy(trigger = trigger, enabled = true)
                    ?: Workflow(store.newId(), trigger, PlaySound())
                editors.save(w)
                if (days.isEmpty()) Toast.makeText(this, "No days picked, so it plays once", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun refresh() {
        val now = ZonedDateTime.now()

        // Status
        if (PlayerService.playing || PlayerService.instance != null) {
            statusLabel.text = "Now"
            statusTitle.text = "Playing"
            statusSub.text = store.fileName ?: ""
            stopButton.visibility = View.VISIBLE
            playButton.visibility = View.GONE
        } else {
            stopButton.visibility = View.GONE
            playButton.visibility = View.VISIBLE
            val at = store.nextAt
            if (at > 0) {
                val next = ZonedDateTime.ofInstant(Instant.ofEpochMilli(at), ZoneId.systemDefault())
                statusLabel.text = "Next"
                statusTitle.text = Labels.whenAt(next, now)
                statusSub.text = buildString {
                    append(Labels.until(next, now))
                    if (store.fileUri == null) append(" · choose a sound file below")
                    if (!store.nextExact) append(" · may start a few minutes late until alarms are allowed")
                }
            } else {
                statusLabel.text = "Next"
                statusTitle.text = "Nothing scheduled"
                statusSub.text = "Add a schedule below"
            }
            PlayerService.lastError?.let { statusSub.text = "Last time: $it" }
        }

        // Setup checklist
        val nm = getSystemService(NotificationManager::class.java)
        val notifOk = nm.areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
        val alarmOk = Scheduler.canExact(this)
        val batteryOk = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        findViewById<View>(R.id.notifRow).visibility = if (notifOk) View.GONE else View.VISIBLE
        findViewById<View>(R.id.alarmRow).visibility = if (alarmOk) View.GONE else View.VISIBLE
        findViewById<View>(R.id.batteryRow).visibility = if (batteryOk) View.GONE else View.VISIBLE
        val on = store.workflows.filter { it.enabled }
        val needsTap = on.any { it.trigger is AppTrigger || (it.trigger as? UsageTrigger)?.source is UsageSource.Apps }
        val tapOk = !needsTap || TapService.enabled(this)
        findViewById<View>(R.id.tapRow).visibility = if (tapOk) View.GONE else View.VISIBLE
        val dndOk = on.none { it.action is RingerMode } || Ringer.allowed(this)
        findViewById<View>(R.id.dndRow).visibility = if (dndOk) View.GONE else View.VISIBLE
        val calendarOk = on.none { it.trigger is CalendarTrigger } || MeetingWatch.canRead(this)
        findViewById<View>(R.id.calendarRow).visibility = if (calendarOk) View.GONE else View.VISIBLE
        setupCard.visibility = if (notifOk && alarmOk && batteryOk && tapOk && dndOk && calendarOk) View.GONE else View.VISIBLE

        // Sound
        fileName.text = store.fileName ?: "No file chosen"

        // Schedules
        // This screen shows the "play a sound at a time" workflows. Other kinds get their own rows.
        val list = store.workflows.filter { it.trigger is TimeTrigger && it.action is PlaySound }
        emptyText.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        scheduleList.removeAllViews()
        for (s in list) {
            val t = s.trigger as TimeTrigger
            val row = layoutInflater.inflate(R.layout.item_schedule, scheduleList, false)
            row.findViewById<TextView>(R.id.rowTime).apply {
                text = Labels.time(t.hour, t.minute)
                alpha = if (s.enabled) 1f else 0.45f
            }
            row.findViewById<TextView>(R.id.rowDays).text = Labels.days(t.days)
            showConditions(row, s)
            row.findViewById<Switch>(R.id.rowSwitch).apply {
                isChecked = s.enabled
                contentDescription = "Turn ${Labels.time(t.hour, t.minute)} on or off"
                setOnCheckedChangeListener { _, on ->
                    store.upsert(s.copy(enabled = on))
                    Scheduler.reschedule(this@MainActivity)
                    handler.post { refresh() }
                }
            }
            row.findViewById<ImageButton>(R.id.rowDelete).setOnClickListener {
                store.remove(s.id)
                Scheduler.reschedule(this)
                refresh()
            }
            row.setOnClickListener { editors.edit(s) }
            scheduleList.addView(row)
        }

        // Every other workflow: event triggers and auto-taps.
        val others = store.workflows.filterNot { it.trigger is TimeTrigger && it.action is PlaySound }
        workflowEmpty.visibility = if (others.isEmpty()) View.VISIBLE else View.GONE
        workflowList.removeAllViews()
        for (w in others) {
            val row = layoutInflater.inflate(R.layout.item_workflow, workflowList, false)
            val title = Describe.trigger(w.trigger)
            row.findViewById<TextView>(R.id.rowTitle).apply {
                text = title
                alpha = if (w.enabled) 1f else 0.45f
            }
            row.findViewById<TextView>(R.id.rowAction).text = Describe.action(w.action)
            showConditions(row, w)
            row.findViewById<Switch>(R.id.rowSwitch).apply {
                isChecked = w.enabled
                contentDescription = "Turn \"$title\" on or off"
                setOnCheckedChangeListener { _, on ->
                    handler.post { editors.save(w.copy(enabled = on)) }
                }
            }
            row.findViewById<ImageButton>(R.id.rowDelete).setOnClickListener {
                store.remove(w.id)
                Scheduler.reschedule(this)
                Monitor.sync(this)
                refresh()
            }
            row.setOnClickListener { editors.edit(w) }
            workflowList.addView(row)
        }
    }

    private fun showConditions(row: View, w: Workflow) {
        row.findViewById<TextView>(R.id.rowConditions).apply {
            text = Describe.conditions(w.conditions)
            visibility = if (w.conditions.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    companion object {
        private const val REQ_FILE = 10
        private const val REQ_NOTIF = 11
        private const val REQ_ASK = 12
        private var triedOnce = false
    }
}
