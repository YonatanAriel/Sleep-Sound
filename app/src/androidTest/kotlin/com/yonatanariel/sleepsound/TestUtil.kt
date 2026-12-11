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
    val inst get() = InstrumentationRegistry.getInstrumentation()
    val ctx: Context get() = inst.targetContext
    val device: UiDevice get() = UiDevice.getInstance(inst)
    val pkg: String get() = ctx.packageName
    val audio: AudioManager get() = ctx.getSystemService(AudioManager::class.java)

    fun sh(cmd: String): String {
        val pfd: ParcelFileDescriptor = inst.uiAutomation.executeShellCommand(cmd)
        return FileInputStream(pfd.fileDescriptor).use { it.readBytes().toString(Charsets.UTF_8) }.also { pfd.close() }
    }

    fun launch() {
        device.wakeUp()
        sh("wm dismiss-keyguard")
        ctx.startActivity(
            Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        check(device.wait(Until.hasObject(By.pkg(pkg)), 15_000)) {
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
