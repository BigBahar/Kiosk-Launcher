package com.bigbahar.kiosklauncher

import android.app.ActivityManager
import android.app.Activity
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build

class AdminReceiver : DeviceAdminReceiver()

/**
 * Blocks Recents (the app switcher), the notification shade and the gestures. Android only allows an app to do that
 * when it is Device Owner (`kioskctl lockdown`); without that, [active] is false and the app is a plain launcher.
 */
object Lockdown {
    private fun dpm(c: Context) = c.getSystemService(DevicePolicyManager::class.java)
    private fun admin(c: Context) = ComponentName(c, AdminReceiver::class.java)

    fun active(c: Context): Boolean = try { dpm(c).isDeviceOwnerApp(c.packageName) } catch (_: Exception) { false }

    /** Allow the launcher and every app on the grid inside lock task mode, with only the Home key left on. */
    fun apply(c: Context): Boolean {
        if (!active(c)) return false
        return try {
            val d = dpm(c); val a = admin(c)
            val pkgs = (Catalog.installed(c).map { it.applicationInfo.packageName } + c.packageName + "com.android.settings").distinct()
            d.setLockTaskPackages(a, pkgs.toTypedArray())
            if (Build.VERSION.SDK_INT >= 28) d.setLockTaskFeatures(a, DevicePolicyManager.LOCK_TASK_FEATURE_HOME)
            // drop any "One UI is home" pin left by the last exit before pinning ourselves again
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).let { q -> c.packageManager.queryIntentActivities(q, android.content.pm.PackageManager.MATCH_ALL) }
                .map { it.activityInfo.packageName }.filter { it != c.packageName }.distinct().forEach { d.clearPackagePersistentPreferredActivities(a, it) }
            d.addPersistentPreferredActivity(a, homeFilter(), ComponentName(c, HomeActivity::class.java))
            true
        } catch (_: Exception) { false }
    }

    fun start(act: Activity) {
        if (!apply(act)) return
        try {
            if (act.getSystemService(ActivityManager::class.java).lockTaskModeState == ActivityManager.LOCK_TASK_MODE_NONE) act.startLockTask()
        } catch (_: Exception) {}
    }

    private fun homeFilter() = IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_HOME); addCategory(Intent.CATEGORY_DEFAULT) }

    /** The exit code was entered: unlock and make the tablet's own launcher the default home again. */
    fun release(act: Activity, systemHome: ComponentName?) {
        try { act.stopLockTask() } catch (_: Exception) {}
        if (!active(act)) return
        try {
            val d = dpm(act); val a = admin(act)
            d.clearPackagePersistentPreferredActivities(a, act.packageName)
            if (systemHome != null) d.addPersistentPreferredActivity(a, homeFilter(), systemHome)
        } catch (_: Exception) {}
    }

    /** Give up Device Owner altogether (used by `kioskctl lockdown off`). */
    @Suppress("DEPRECATION")
    fun remove(c: Context) { if (active(c)) dpm(c).clearDeviceOwnerApp(c.packageName) }
}
