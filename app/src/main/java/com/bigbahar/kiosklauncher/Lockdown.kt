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
            val home = IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_HOME); addCategory(Intent.CATEGORY_DEFAULT) }
            d.addPersistentPreferredActivity(a, home, ComponentName(c, HomeActivity::class.java))
            true
        } catch (_: Exception) { false }
    }

    fun start(act: Activity) {
        if (!apply(act)) return
        try {
            if (act.getSystemService(ActivityManager::class.java).lockTaskModeState == ActivityManager.LOCK_TASK_MODE_NONE) act.startLockTask()
        } catch (_: Exception) {}
    }

    /** The exit code was entered: give the tablet back to its own launcher. */
    fun release(act: Activity) {
        try { act.stopLockTask() } catch (_: Exception) {}
        if (active(act)) try { dpm(act).clearPackagePersistentPreferredActivities(admin(act), act.packageName) } catch (_: Exception) {}
    }

    /** Give up Device Owner altogether (used by `kioskctl lockdown off`). */
    @Suppress("DEPRECATION")
    fun remove(c: Context) { if (active(c)) dpm(c).clearDeviceOwnerApp(c.packageName) }
}
