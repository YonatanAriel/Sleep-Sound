package com.yonatanariel.sleepsound

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import com.yonatanariel.sleepsound.core.AppTrigger
import com.yonatanariel.sleepsound.core.AutoTap
import com.yonatanariel.sleepsound.core.Event
import com.yonatanariel.sleepsound.core.Rules
import com.yonatanariel.sleepsound.core.UsageSource
import com.yonatanariel.sleepsound.core.UsageTrigger
import com.yonatanariel.sleepsound.core.Workflow

/**
 * The Accessibility service. It sees which app is on screen (for "app opens" triggers) and taps
 * buttons for [AutoTap] workflows, such as YouTube's "Skip ad". It reads nothing else.
 */
class TapService : AccessibilityService() {
    private var current: String? = null
    private var lastTap = 0L
    private var cached: List<Workflow> = emptyList()
    private var cachedAt = 0L

    override fun onServiceConnected() {
        Log.i(TAG, "Accessibility service connected")
        connected = true
    }

    override fun onDestroy() {
        connected = false
        super.onDestroy()
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && pkg != current && !ignored(pkg)) {
            val from = current
            current = pkg
            Runner.onEvent(this, Event.App(from, pkg))
            UsageTracker.app = pkg
            if (workflows().any { w -> w.enabled && (w.trigger as? UsageTrigger)?.source is UsageSource.Apps }) {
                UsageTracker.refresh(this)
            }
        }
        if (pkg == current) autoTap(pkg)
    }

    private fun workflows(): List<Workflow> {
        // Reading settings on every screen change is wasteful; a few seconds old is fine.
        val now = SystemClock.uptimeMillis()
        if (now - cachedAt > 3000) {
            cached = Store(this).workflows
            cachedAt = now
        }
        return cached
    }

    private fun autoTap(pkg: String) {
        val taps = workflows().filter { w ->
            w.enabled && w.action is AutoTap && (w.trigger as? AppTrigger)?.let { it.packageName == pkg && it.opened } == true
        }
        if (taps.isEmpty()) return
        val now = SystemClock.uptimeMillis()
        if (now - lastTap < 700) return
        val root = rootInActiveWindow ?: return
        val state by lazy { Device.state(this) }
        for (w in taps) {
            if (w.conditions.isNotEmpty() && !Rules.allow(w, state)) continue
            val node = find(root, w.action as AutoTap) ?: continue
            if (click(node)) {
                lastTap = now
                Log.i(TAG, "Tapped ${node.viewIdResourceName ?: node.text} for workflow ${w.id}")
                return
            }
        }
    }

    private fun find(root: AccessibilityNodeInfo, tap: AutoTap): AccessibilityNodeInfo? {
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.add(root)
        var seen = 0
        while (stack.isNotEmpty() && seen < 2000) {
            val n = stack.removeLast()
            seen++
            if (n.isVisibleToUser && matches(n, tap)) return n
            for (i in 0 until n.childCount) n.getChild(i)?.let { stack.add(it) }
        }
        return null
    }

    private fun matches(n: AccessibilityNodeInfo, tap: AutoTap): Boolean {
        val id = n.viewIdResourceName?.substringAfter(":id/")
        if (id != null && tap.ids.any { id == it || id.startsWith(it + "_") }) return true
        val words = listOfNotNull(n.text?.toString(), n.contentDescription?.toString()).map { it.trim() }
        return words.any { w -> tap.labels.any { it.equals(w, ignoreCase = true) } }
    }

    /** Clicks the node, or the nearest clickable parent. */
    private fun click(node: AccessibilityNodeInfo): Boolean {
        var n: AccessibilityNodeInfo? = node
        var depth = 0
        while (n != null && depth < 5) {
            if (n.isClickable) return n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            n = n.parent
            depth++
        }
        return false
    }

    /** The keyboard and the status bar come and go over apps; they don't count as switching app. */
    private fun ignored(pkg: String): Boolean {
        if (pkg == "com.android.systemui") return true
        val imm = getSystemService(InputMethodManager::class.java)
        return imm?.enabledInputMethodList?.any { it.packageName == pkg } == true
    }

    companion object {
        private const val TAG = "SleepTap"

        @Volatile var connected = false
            private set

        /** True when the user turned the service on in Accessibility settings. */
        fun enabled(context: Context): Boolean {
            val me = ComponentName(context, TapService::class.java).flattenToString()
            val list = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return list.split(':').any { it.equals(me, ignoreCase = true) }
        }
    }
}
