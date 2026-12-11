package com.yonatanariel.sleepsound

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.yonatanariel.sleepsound.T.ctx
import com.yonatanariel.sleepsound.T.device
import com.yonatanariel.sleepsound.T.pkg
import com.yonatanariel.sleepsound.T.sh
import com.yonatanariel.sleepsound.core.Labels
import com.yonatanariel.sleepsound.core.PlaySound
import com.yonatanariel.sleepsound.core.Sound
import com.yonatanariel.sleepsound.core.TimeTrigger
import com.yonatanariel.sleepsound.core.Workflow
import com.yonatanariel.sleepsound.core.Timing
import com.yonatanariel.sleepsound.core.Volume
import java.time.Duration
import java.time.ZonedDateTime
import java.util.regex.Pattern
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/**
 * End-to-end tests on a real emulator. They run in order and share state: t02 picks the file the
 * later tests play. The host script pushes Download/fan_9h.mp3 (a 9-hour MP3) first.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class E2eTest {
    private val store = Store(ctx)
    private val res = { id: String -> By.res(pkg, id) }

    @get:Rule
    val watcher = object : TestWatcher() {
        override fun failed(e: Throwable?, d: Description) { T.shot("FAIL_${d.methodName}") }
    }

    @After
    fun cleanup() {
        PlayerService.stopAfterOverrideMs = null
        if (PlayerService.instance != null) T.main { PlayerService.stop(ctx) }
        T.waitUntil(5_000) { PlayerService.instance == null }
        device.pressBack()
    }

    /** Finds a view of the app by id, scrolling the main screen to it if needed. */
    private fun find(id: String): UiObject2 {
        device.wait(Until.findObject(res(id)), 3_000)?.let { return it }
        repeat(2) { safely { device.findObject(res("scroll"))?.scroll(Direction.UP, 1f) } }
        for (i in 0 until 8) {
            device.findObject(res(id))?.let { return it }
            safely { device.findObject(res("scroll"))?.scroll(Direction.DOWN, 0.6f) }
            device.waitForIdle()
        }
        return device.findObject(res(id)) ?: throw AssertionError("$id not on screen. Screen: ${T.texts()}")
    }

    /** Clicks a view by id; the list is rebuilt after each change, so retry a stale view. */
    private fun tap(id: String) {
        for (i in 0 until 4) {
            device.waitForIdle()
            try { find(id).click(); return } catch (e: StaleObjectException) { Thread.sleep(500) }
        }
        find(id).click()
    }

    private fun textOf(id: String): String? = try { find(id).text } catch (e: Throwable) { null }

    private fun waitText(id: String, text: String) =
        assertTrue("$id should say '$text' but says '${textOf(id)}'", T.waitUntil(6_000, 500) { textOf(id) == text })

    private fun waitPlaying(timeoutMs: Long = 15_000) =
        assertTrue("sound didn't start; last error: ${PlayerService.lastError}", T.waitUntil(timeoutMs) { PlayerService.playing })

    private fun waitStopped(timeoutMs: Long = 10_000) =
        assertTrue("sound didn't stop", T.waitUntil(timeoutMs) { !PlayerService.playing && PlayerService.instance == null })

    private fun playingNotificationShown(): Boolean =
        ctx.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id == PlayerService.NOTIF_PLAYING }

    private fun expectedIndex(percent: Int) = Volume.toIndex(percent, T.minVol(), T.maxVol())

    private fun position(): Int = T.main { PlayerService.instance?.playerForTest()?.currentPosition ?: -1 }
    private fun duration(): Int = T.main { PlayerService.instance?.playerForTest()?.duration ?: -1 }
    private fun seek(ms: Int) = T.main { PlayerService.instance?.playerForTest()?.seekTo(ms) }

    @Test
    fun t01_setupPermissions() {
        T.launch()
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = {
                ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            }
            var shown = false
            for (i in 0 until 4) {
                if (granted()) break
                val allow = device.wait(
                    Until.findObject(By.res(Pattern.compile("com.android.permissioncontroller:id/permission_allow_button"))), 8_000
                ) ?: device.findObject(By.text(Pattern.compile("(?i)allow")))
                if (allow != null) {
                    shown = true
                    safely { allow.click() }
                }
                T.waitUntil(3_000) { granted() }
            }
            assertTrue("notification permission dialog not shown. Screen: ${T.texts()}", shown || granted())
            assertTrue("notification permission not granted. Screen: ${T.texts()}", granted())
        }
        val pm = ctx.getSystemService(PowerManager::class.java)
        if (!pm.isIgnoringBatteryOptimizations(pkg)) {
            tap("batteryButton")
            val ok = device.wait(Until.findObject(By.res("android:id/button1")), 10_000)
                ?: device.wait(Until.findObject(By.text(Pattern.compile("(?i)allow"))), 3_000)
            assertNotNull("battery dialog not shown", ok)
            ok!!.click()
            assertTrue("battery optimization still on", T.waitUntil(5_000) { pm.isIgnoringBatteryOptimizations(pkg) })
        }
        assertTrue("exact alarms not allowed", Scheduler.canExact(ctx))
        T.launch()
        assertTrue("setup card still shown", device.wait(Until.gone(res("setupCard")), 5_000))
        T.shot("t01_setup_done")
    }

    @Test
    fun t02_pickFileWithSystemPicker() {
        T.launch()
        tap("chooseFile")
        pickInDocumentsUi("fan_9h.mp3")
        assertTrue("file name not shown", device.wait(Until.hasObject(res("fileName").text("fan_9h.mp3")), 10_000))
        val uri = Uri.parse(store.fileUri!!)
        assertTrue(
            "permission not persisted",
            ctx.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission },
        )
        val size = ctx.contentResolver.openFileDescriptor(uri, "r")!!.use { it.statSize }
        assertTrue("file looks too small: $size", size > 30_000_000)
        T.shot("t02_file_chosen")
    }

    private fun pickInDocumentsUi(name: String) {
        val docs = Pattern.compile(".*documentsui.*")
        assertTrue("file picker didn't open", device.wait(Until.hasObject(By.pkg(docs)), 15_000))
        device.waitForIdle()
        val tries = listOf<() -> Unit>(
            {},
            { openRoot("Downloads") },
            { openRoot("Audio") },
            { openDeviceRoot(); clickText("Download") },
        )
        val seen = StringBuilder()
        for ((i, attempt) in tries.withIndex()) {
            safely { attempt() }
            device.waitForIdle()
            Thread.sleep(1_000)
            for (scroll in 0..2) {
                val picked = safely {
                    val item = device.wait(Until.findObject(By.text(name)), if (scroll == 0) 4_000 else 1_500)
                    if (item != null) { item.click(); true } else false
                } == true
                if (picked && device.wait(Until.gone(By.pkg(docs)), 8_000)) return
                safely { device.findObject(By.scrollable(true))?.scroll(Direction.DOWN, 1f) }
            }
            seen.append("try $i: ${T.texts()}\n")
            T.shot("t02_picker_try_$i")
        }
        fail("couldn't find $name in the file picker. Seen:\n$seen")
    }

    private fun <R> safely(block: () -> R): R? = try {
        block()
    } catch (e: StaleObjectException) {
        device.waitForIdle(); null
    }

    private fun clickText(text: String) {
        repeat(3) {
            val o = device.wait(Until.findObject(By.text(text)), 4_000) ?: return
            try { o.click(); device.waitForIdle(); return } catch (_: StaleObjectException) { Thread.sleep(500) }
        }
    }

    private fun openDrawer() {
        device.findObject(By.desc(Pattern.compile("(?i)show roots|open navigation drawer")))?.click()
        device.waitForIdle()
        Thread.sleep(800) // drawer animation
    }

    private fun openRoot(label: String) {
        openDrawer()
        clickText(label)
    }

    private fun openDeviceRoot() {
        openDrawer()
        val root: UiObject2? = device.findObject(By.text(Pattern.compile("(?i).*(sdk|android sdk|internal|phone|gphone).*")))
        root?.click()
        device.waitForIdle()
    }

    @Test
    fun t03_volumeAndStopFromNotificationButton() {
        store.fadeIn = false
        store.loop = false
        T.launch()
        val seek = find("volumeSeek")
        val b = seek.visibleBounds
        device.click(b.left + (b.width() * 0.4).toInt(), b.centerY())
        assertTrue(T.waitUntil(3_000) { store.volumePercent in 30..50 })
        val percent = store.volumePercent
        assertTrue(device.hasObject(res("volumeValue").text("$percent%")))

        T.setMusicVolume(2)
        tap("playButton")
        waitPlaying()
        assertEquals("media volume while playing", expectedIndex(percent), T.musicVolume())
        val p1 = position()
        Thread.sleep(2_500)
        assertTrue("playback isn't moving (${p1} -> ${position()})", position() > p1 + 1_000)
        assertTrue(find("stopButton").isEnabled)
        assertTrue(playingNotificationShown())
        T.shot("t03_playing_app")

        device.openNotification()
        assertTrue(device.wait(Until.hasObject(By.text("Sleep sound is playing")), 10_000))
        var stop = device.findObject(By.pkg("com.android.systemui").text(Pattern.compile("(?i)stop")))
        if (stop == null) {
            device.findObject(By.res("android:id/expand_button"))?.click()
            stop = device.wait(Until.findObject(By.pkg("com.android.systemui").text(Pattern.compile("(?i)stop"))), 5_000)
        }
        T.shot("t03_shade")
        assertNotNull("no Stop button on the notification", stop)
        stop!!.click()
        waitStopped()
        assertTrue("notification still shown", T.waitUntil(3_000) { !playingNotificationShown() })
        assertEquals("volume not put back", 2, T.musicVolume())
        device.pressBack()
    }

    @Test
    fun t04_longFileEndsLoopsAndStopsAfter() {
        store.fadeIn = false
        store.loop = false
        T.launch()
        T.main { PlayerService.start(ctx) }
        waitPlaying()
        val d = duration()
        assertTrue("duration should be about 9 hours, was $d ms", d in 32_300_000..32_500_000)
        // Jump to the last seconds: it should end on its own and clean up.
        seek(d - 4_000)
        waitStopped(20_000)
        assertFalse(playingNotificationShown())

        store.loop = true
        T.main { PlayerService.start(ctx) }
        waitPlaying()
        seek(duration() - 3_000)
        Thread.sleep(8_000)
        assertTrue("stopped instead of repeating", PlayerService.playing)
        val pos = position()
        assertTrue("didn't wrap to the start, at $pos", pos in 0..15_000)
        T.main { PlayerService.stop(ctx) }
        waitStopped()

        store.loop = false
        PlayerService.stopAfterOverrideMs = 25_000
        T.main { PlayerService.start(ctx) }
        waitPlaying()
        Thread.sleep(8_000)
        assertTrue("stopped too early", PlayerService.playing)
        waitStopped(40_000)
    }

    @Test
    fun t05_addEditToggleDeleteScheduleInTheApp() {
        store.workflows = emptyList()
        Scheduler.reschedule(ctx)
        T.launch()
        tap("addButton")
        device.wait(Until.findObject(By.res("android:id/button1")), 5_000)!!.click() // time picker OK (06:30)
        device.wait(Until.findObject(By.text(Pattern.compile("(?i)save"))), 5_000)!!.click() // all days ticked
        waitText("rowTime", "06:30")
        waitText("rowDays", "Every day")
        T.shot("t05_added")
        val s = store.workflows.single()
        val t = s.trigger as TimeTrigger
        assertEquals(6, t.hour); assertEquals(30, t.minute); assertEquals(7, t.days.size)
        assertEquals(PlaySound(), s.action)
        val expected = Timing.nextTrigger(s, ZonedDateTime.now())!!.toInstant().toEpochMilli()
        assertEquals(expected, store.nextAt)
        val am = ctx.getSystemService(AlarmManager::class.java)
        assertEquals("system alarm", expected, am.nextAlarmClock?.triggerTime)

        // Turn it off: no alarm.
        tap("rowSwitch")
        assertTrue(T.waitUntil(3_000) { store.nextAt == 0L })
        assertNull("alarm still set", am.nextAlarmClock)
        tap("rowSwitch")
        assertTrue(T.waitUntil(3_000) { store.nextAt == expected })

        // Edit: untick Saturday.
        tap("rowTime")
        device.wait(Until.findObject(By.res("android:id/button1")), 5_000)!!.click()
        device.wait(Until.findObject(By.text("Saturday")), 5_000)!!.click()
        device.findObject(By.text(Pattern.compile("(?i)save"))).click()
        waitText("rowDays", "Sun, Mon, Tue, Wed, Thu, Fri")
        assertEquals(6, (store.workflows.single().trigger as TimeTrigger).days.size)

        tap("rowDelete")
        assertTrue(T.waitUntil(5_000, 500) { textOf("emptyText") != null })
        assertTrue(store.workflows.isEmpty())
        assertNull(am.nextAlarmClock)
    }

    /** The real use: screen off, phone in deep Doze, the alarm fires and the sound starts. */
    @Test
    fun t06_firesOnTimeInDozeThenTapNotificationToStop() {
        store.fadeIn = true
        store.loop = false
        store.volumePercent = 50
        val at = nextMinute(70)
        store.workflows = listOf(T.sched(1, at.hour, at.minute, Labels.WEEK.toSet()))
        Scheduler.reschedule(ctx)
        val expected = at.toInstant().toEpochMilli()
        assertEquals(expected, store.nextAt)
        T.setMusicVolume(2)

        device.pressHome()
        try {
            val (idle, why) = forceDoze()
            T.note("t06 deep Doze: " + (if (idle) "IDLE" else "not reached ($why)"))
            waitPlaying(expected - System.currentTimeMillis() + 60_000)
            val late = PlayerService.startedAt - expected
            assertTrue("started ${late} ms after the scheduled time", late in -1_000..30_000)
            assertEquals(expectedIndex(50), T.musicVolume())
            assertEquals("next alarm should be tomorrow", expected + 86_400_000L, store.nextAt)
        } finally {
            sh("dumpsys deviceidle unforce")
            sh("dumpsys battery reset")
        }
        device.wakeUp()
        sh("wm dismiss-keyguard")
        device.openNotification()
        val n = device.wait(Until.findObject(By.text("Sleep sound is playing")), 10_000)
        T.shot("t06_shade")
        assertNotNull("notification not shown", n)
        n!!.click() // one tap on the notification itself
        waitStopped()
        assertEquals("volume not put back", 2, T.musicVolume())
        store.workflows = emptyList()
        Scheduler.reschedule(ctx)
    }

    @Test
    fun t07_oneTimeScheduleTurnsItselfOff() {
        store.fadeIn = false
        val at = nextMinute(65)
        store.workflows = listOf(T.sched(5, at.hour, at.minute, emptySet()))
        Scheduler.reschedule(ctx)
        assertEquals(at.toInstant().toEpochMilli(), store.nextAt)
        waitPlaying(at.toInstant().toEpochMilli() - System.currentTimeMillis() + 60_000)
        assertFalse("one-time schedule still on", store.workflows.single().enabled)
        assertEquals(0L, store.nextAt)
        T.main { PlayerService.stop(ctx) }
        waitStopped()
        store.workflows = emptyList()
        Scheduler.reschedule(ctx)
    }

    @Test
    fun t08_missingFileShowsAProblemInsteadOfCrashing() {
        val good = store.fileUri
        store.fileUri = "content://com.android.externalstorage.documents/document/primary%3ADownload%2Fmissing.mp3"
        try {
            T.main { PlayerService.start(ctx) }
            assertTrue(T.waitUntil(10_000) { PlayerService.lastError != null && PlayerService.instance == null })
            assertTrue(
                "problem notification not shown",
                ctx.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id == PlayerService.NOTIF_PROBLEM },
            )
            assertFalse(PlayerService.playing)
        } finally {
            store.fileUri = good
            PlayerService.lastError = null
            ctx.getSystemService(NotificationManager::class.java).cancel(PlayerService.NOTIF_PROBLEM)
        }
    }

    @Test
    fun t09_storeRoundTrip() {
        val list = listOf(
            T.sched(1, 6, 30, Labels.WEEK.toSet()),
            T.sched(2, 23, 5, emptySet(), enabled = false),
        )
        val own = Workflow(3, TimeTrigger(1, 2, setOf(java.time.DayOfWeek.MONDAY)),
            PlaySound(Sound("content://x/y", "y.mp3", 70, false, true, 90)), name = "Nap")
        assertEquals(list + own, Codec.decode(Codec.encode(list + own)))
        assertTrue(Codec.decode("not json").isEmpty())
        // A workflow of a type this version doesn't know is skipped, the rest survive.
        val withUnknown = Codec.encode(list).replaceFirst("\"type\":\"time\"", "\"type\":\"future\"")
        assertEquals(1, Codec.decode(withUnknown).size)
    }

    @Test
    fun t10_oldSchedulesMoveToWorkflows() {
        val prefs = ctx.getSharedPreferences("sleep_sound", android.content.Context.MODE_PRIVATE)
        prefs.edit().remove("workflows")
            .putString("schedules", "[{\"id\":4,\"h\":6,\"m\":30,\"on\":false,\"days\":[5,7]}]").commit()
        val w = store.workflows.single()
        assertEquals(T.sched(4, 6, 30, setOf(java.time.DayOfWeek.FRIDAY, java.time.DayOfWeek.SUNDAY), enabled = false), w)
        assertTrue(prefs.contains("workflows")); assertFalse(prefs.contains("schedules"))
        store.workflows = emptyList()
    }

    @Test
    fun t11_workflowWithItsOwnSoundUsesIt() {
        store.volumePercent = 20
        T.setMusicVolume(2)
        val sound = store.sharedSound.copy(volumePercent = 70, fadeIn = false, loop = false)
        val w = Workflow(9, TimeTrigger(3, 0, emptySet()), PlaySound(sound), enabled = true)
        store.workflows = listOf(w)
        T.main { Runner.run(ctx, w) }
        assertTrue("didn't start", T.waitUntil(15_000) { PlayerService.playing })
        assertEquals(Volume.toIndex(70, T.minVol(), T.maxVol()), T.musicVolume())
        T.main { PlayerService.stop(ctx) }
        assertTrue(T.waitUntil(5_000) { !PlayerService.playing })
        store.workflows = emptyList()
    }

    companion object {
        /** Screen off, unplugged, deep Doze. Retries because the screen turns off asynchronously. */
        /** Puts the device in deep Doze, like a phone left alone at night. Returns what happened. */
        fun forceDoze(): Pair<Boolean, String> {
            val log = StringBuilder()
            log.append(sh("dumpsys deviceidle enable deep").trim()).append("; ")
            sh("dumpsys battery unplug")
            for (i in 0 until 6) {
                sh("input keyevent KEYCODE_SLEEP")
                Thread.sleep(1_500)
                val out = sh("dumpsys deviceidle force-idle deep").trim()
                val state = sh("dumpsys deviceidle get deep").trim()
                if (i == 0) log.append("force-idle: ").append(out).append("; ")
                if (state == "IDLE" || state == "IDLE_MAINTENANCE") return true to state
                if (i == 5) log.append("state: ").append(state).append("; ")
            }
            val dump = sh("dumpsys deviceidle").lines()
                .filter { l -> listOf("mDeepEnabled", "mForceIdle", "mScreenOn", "mCharging", "mState=", "mLightEnabled", "mHasNetwork").any { it in l } }
                .joinToString(" ") { it.trim() }
            log.append(dump)
            return false to log.toString()
        }

        /** The start of a minute at least [minSeconds] from now. */
        fun nextMinute(minSeconds: Long): ZonedDateTime {
            val now = ZonedDateTime.now()
            var t = now.withSecond(0).withNano(0).plusMinutes(1)
            while (Duration.between(now, t).seconds < minSeconds) t = t.plusMinutes(1)
            return t
        }
    }
}
