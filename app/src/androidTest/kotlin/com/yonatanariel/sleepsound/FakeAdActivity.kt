package com.yonatanariel.sleepsound

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Shows a "Skip" button with YouTube's view id, then, once tapped, a "Skip ad" button with no id,
 * so the test covers both ways the auto-tap finds a button. [taps] counts the taps.
 */
class FakeAdActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        taps = 0
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(TextView(this).apply { text = "Pretend video" })
        // A plain "Skip" with another id must never be tapped.
        box.addView(Button(this).apply { text = "Skip"; setOnClickListener { wrongTaps++ } })
        val byId = Button(this).apply {
            id = com.yonatanariel.sleepsound.test.R.id.skip_ad_button
            text = "Skip"
        }
        val byLabel = Button(this).apply { text = "Skip ad" }
        byId.setOnClickListener {
            taps++
            box.removeView(byId)
            box.addView(byLabel)
        }
        byLabel.setOnClickListener {
            taps++
            box.removeView(byLabel)
        }
        box.addView(byId)
        setContentView(box)
    }

    companion object {
        @Volatile var taps = 0
        @Volatile var wrongTaps = 0
    }
}
