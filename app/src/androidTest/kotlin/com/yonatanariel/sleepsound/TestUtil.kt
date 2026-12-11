package com.yonatanariel.sleepsound

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import java.io.FileInputStream

object T {
    const val PERMISSIONS = "com.google.android.permissioncontroller"

    val inst get() = InstrumentationRegistry.getInstrumentation()
    val ctx: Context get() = inst.targetContext
    val device: UiDevice get() = UiDevice.getInstance(inst)
    val pkg: String get() = ctx.packageName
    val audio: AudioManager get() = ctx.getSystemService(AudioManager::class.java)

    fun sh(cmd: String): String {
        val pfd: ParcelFileDescriptor = inst.uiAutomation.executeShellCommand(cmd)
        return FileInputStream(pfd.fileDescriptor).use { it.readBytes().toString(Charsets.UTF_8) }.also { pfd.close() }
    }

    /** Closes a "<app> isn't responding" dialog from a slow emulator, if one is showing. */
    fun dismissAnr() {
        repeat(3) {
            if (!device.hasObject(By.textContains("isn't responding"))) return
            device.findObject(By.text(java.util.regex.Pattern.compile("(?i)wait")))?.click()
            device.waitForIdle()
            Thread.sleep(1_000)
        }
    }

    /** A value for the host script, printed as "INSTRUMENTATION_STATUS: key=value". */
    fun report(key: String, value: String) {
        inst.sendStatus(2, android.os.Bundle().apply { putString(key, value.replace('\n', ' ')) })
    }

    /** A line for the CI summary (the host script turns these into notices). */
    fun note(msg: String) = report("note", msg)

    fun launch() {
        device.wakeUp()
        sh("wm dismiss-keyguard")
        dismissAnr()
        ctx.startActivity(
            Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        // The app may open with Android's notification-permission question on top; that counts.
        val opened = { device.hasObject(By.pkg(pkg)) || device.hasObject(By.pkg(PERMISSIONS)) }
        if (!waitUntil(15_000, 500, opened)) dismissAnr()
        check(waitUntil(10_000, 500, opened)) {
            "App didn't open. Top: ${device.currentPackageName}. Screen: ${texts()}. " +
                sh("dumpsys activity activities").lines().filter { "mResumedActivity" in it || "topResumedActivity" in it || "ResumedActivity" in it }.take(4)
        }
        device.waitForIdle()
    }

    /** Visible texts, for failure messages. */
    fun texts(): String = try {
        device.findObjects(By.text(java.util.regex.Pattern.compile(".+"))).mapNotNull {
            try { "${it.applicationPackage.substringAfterLast('.')}:${it.text}" } catch (_: Exception) { null }
        }.take(40).joinToString(" | ")
    } catch (e: Exception) { "?" }

    fun shot(name: String) {
        try {
            val dir = File(ctx.getExternalFilesDir(null), "shots").apply { mkdirs() }
            device.takeScreenshot(File(dir, "${android.os.Build.VERSION.SDK_INT}_$name.png"))
        } catch (_: Throwable) {}
    }

    fun waitUntil(timeoutMs: Long, stepMs: Long = 250, cond: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (cond()) return true
            Thread.sleep(stepMs)
        }
        return cond()
    }

    /** A "play the shared sound at a time" workflow, like the main screen makes. */
    fun sched(id: Long, h: Int, m: Int, days: Set<java.time.DayOfWeek>, enabled: Boolean = true) =
        com.yonatanariel.sleepsound.core.Workflow(
            id, com.yonatanariel.sleepsound.core.TimeTrigger(h, m, days),
            com.yonatanariel.sleepsound.core.PlaySound(), enabled,
        )

    fun musicVolume(): Int = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
    fun setMusicVolume(v: Int) = audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0)
    fun minVol(): Int = if (android.os.Build.VERSION.SDK_INT >= 28) audio.getStreamMinVolume(AudioManager.STREAM_MUSIC) else 0
    fun maxVol(): Int = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)

    /** Runs [block] on the main thread and returns its result. */
    fun <R> main(block: () -> R): R {
        var r: Result<R>? = null
        inst.runOnMainSync { r = runCatching(block) }
        return r!!.getOrThrow()
    }
}
