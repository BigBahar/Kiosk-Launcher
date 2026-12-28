package com.bigbahar.kiosklauncher

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo

/**
 * Blocks the notification shade, quick panel, Recents and Settings on a tablet that is not Device Owner.
 * Android shows them first; this closes them at once. It only acts while the Kiosk is the default home and locked.
 */
class Guard : AccessibilityService() {
    private val launchers by lazy { systemLaunchers(this) }

    override fun onServiceConnected() { live = this }
    override fun onUnbind(i: Intent?): Boolean { live = null; return super.onUnbind(i) }
    override fun onInterrupt() {}

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (!acting()) return
        val opened = e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && isSettings(e.packageName?.toString() ?: "")
        if (opened) performGlobalAction(GLOBAL_ACTION_HOME) else leaveBlockedApps()
        if (e.packageName == SYSTEM_UI || e.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) closeShade(e)
        // A window that is still starting reports no package and sends no second event: look again.
        ui.removeCallbacks(recheck)
        for (ms in longArrayOf(300, 1200)) ui.postDelayed(recheck, ms)
    }

    private val ui = Handler(Looper.getMainLooper())
    private val recheck = Runnable { if (acting()) leaveBlockedApps() }

    private fun acting() = locked(this) && !getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private fun leaveBlockedApps() {
        // Only app windows count: on tablets the system launcher also owns the always-visible taskbar.
        val apps = windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.mapNotNull { it.root?.packageName?.toString() }
        if (apps.any { blocked(it, launchers) }) performGlobalAction(GLOBAL_ACTION_HOME)
    }

    private fun closeShade(e: AccessibilityEvent) {
        if (Build.VERSION.SDK_INT >= 31) performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        // Before Android 12 the same broadcast also closes the power menu, which must stay usable.
        else if (e.packageName == SYSTEM_UI && e.className?.contains("globalactions", true) != true)
            @Suppress("DEPRECATION") sendBroadcast(Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS))
    }

    companion object {
        private const val SYSTEM_UI = "com.android.systemui"
        /** Uri's own home screen, which takes over after the exit code. */
        const val SLATE = "com.bigbahar.slate"
        private var live: Guard? = null

        /** The code was entered and the owner's menu is open. Never saved, so a restart locks again. */
        @Volatile var unlocked = false

        fun component(c: Context) = ComponentName(c, Guard::class.java)

        fun enabled(c: Context): Boolean =
            (Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "")
                .split(':').any { ComponentName.unflattenFromString(it) == component(c) }

        fun locked(c: Context): Boolean {
            val s = Store(c)
            return s.codeSet && !s.released && !unlocked && isHome(c)
        }

        private fun homeIntent() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)

        private fun isHome(c: Context) =
            c.packageManager.resolveActivity(homeIntent(), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == c.packageName

        /** Recents lives inside the tablet's own launcher (One UI Home). Android's fallback home is part of Settings. Slate opens every app, so it is shut out too. */
        fun systemLaunchers(c: Context): Set<String> =
            c.packageManager.queryIntentActivities(homeIntent(), PackageManager.MATCH_ALL or PackageManager.MATCH_SYSTEM_ONLY).map { it.activityInfo.packageName }.toSet() + SLATE - c.packageName

        fun isSettings(pkg: String) = pkg.startsWith("com.android.settings") || pkg == "com.samsung.accessibility"

        fun blocked(pkg: String, launchers: Set<String>) = isSettings(pkg) || pkg in launchers

        fun turnOff(): Boolean = live?.let { it.disableSelf(); true } ?: false
    }
}
