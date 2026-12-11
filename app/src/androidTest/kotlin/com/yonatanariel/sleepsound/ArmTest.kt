package com.yonatanariel.sleepsound

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yonatanariel.sleepsound.T.ctx
import com.yonatanariel.sleepsound.core.Labels
import com.yonatanariel.sleepsound.core.PlaySound
import com.yonatanariel.sleepsound.core.Sound
import com.yonatanariel.sleepsound.core.TimeTrigger
import com.yonatanariel.sleepsound.core.Workflow
import com.yonatanariel.sleepsound.core.Volume
import java.io.File
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Not a test on its own: sets a schedule a few minutes ahead for the host script, which then
 * kills the app, puts the phone in Doze or reboots it, and checks that the sound starts.
 */
@RunWith(AndroidJUnit4::class)
class ArmTest {
    @Test
    fun arm() {
        val store = Store(ctx)
        assertNotNull("pick a file first (E2eTest)", store.fileUri)
        val minutes = InstrumentationRegistry.getArguments().getString("minutes")?.toLong() ?: 2L
        val at = E2eTest.nextMinute(minutes * 60)
        store.fadeIn = false
        store.loop = false
        store.stopAfterMinutes = 0
        store.volumePercent = 60
        store.workflows = listOf(T.sched(100, at.hour, at.minute, Labels.WEEK.toSet()))
        Scheduler.reschedule(ctx)
        T.setMusicVolume(2)
        val expected = Volume.toIndex(60, T.minVol(), T.maxVol())
        // The host script reads this from the instrumentation output (it can't read app files on Android 11).
        T.report("armed", "${store.nextAt} $expected 2")
    }
}
