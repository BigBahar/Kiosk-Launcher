package com.bigbahar.kiosklauncher

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.Activity
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.IBinder
import android.os.IInterface
import android.util.Log
import com.rosan.dhizuku.api.Dhizuku
import org.lsposed.hiddenapibypass.HiddenApiBypass

class AdminReceiver : DeviceAdminReceiver()

/**
 * Real blocking of Recents, the notification shade, gestures and Settings. Android only allows that to the Device Owner:
 * either this app (`kioskctl lockdown on`) or the Dhizuku app, which lends its Device Owner rights once the owner allows it.
 * Without either, [active] is false and [Guard] is the fallback.
 */
object Lockdown {
    private class Owner(val dpm: DevicePolicyManager, val admin: ComponentName)

    private fun isOwner(c: Context) = try { c.getSystemService(DevicePolicyManager::class.java).isDeviceOwnerApp(c.packageName) } catch (_: Exception) { false }

    /** Dhizuku was allowed but Android refused the call: say so and fall back to [Guard]. */
    @Volatile private var dhizukuFailed = false

    /** Dhizuku is the tablet's Device Owner and answers; it may still need to be allowed. */
    fun dhizukuReady(c: Context): Boolean = try { !dhizukuFailed && !isOwner(c) && Dhizuku.init(c.applicationContext) } catch (_: Exception) { false }

    private fun dhizukuAllowed(c: Context) = try { dhizukuReady(c) && Dhizuku.isPermissionGranted() } catch (_: Exception) { false }

    fun active(c: Context): Boolean = isOwner(c) || dhizukuAllowed(c)

    /** For `kioskctl status`: who does the blocking. */
    fun by(c: Context) = when { isOwner(c) -> "app"; dhizukuAllowed(c) -> "dhizuku"; dhizukuReady(c) -> "dhizuku-not-allowed"; else -> "none" }

    private fun owner(c: Context): Owner? = when {
        isOwner(c) -> Owner(c.getSystemService(DevicePolicyManager::class.java), ComponentName(c, AdminReceiver::class.java))
        dhizukuAllowed(c) -> Owner(dhizukuDpm(c), Dhizuku.getOwnerComponent())
        else -> null
    }

    /** A DevicePolicyManager whose calls travel through Dhizuku, so Android sees them as coming from the Device Owner. */
    @SuppressLint("DiscouragedPrivateApi", "PrivateApi")
    private fun dhizukuDpm(c: Context): DevicePolicyManager {
        if (Build.VERSION.SDK_INT >= 28) HiddenApiBypass.addHiddenApiExemptions("Landroid/app/admin/")
        val dpm = c.createPackageContext(Dhizuku.getOwnerComponent().packageName, 0).getSystemService(DevicePolicyManager::class.java)
        val field = DevicePolicyManager::class.java.getDeclaredField("mService").apply { isAccessible = true }
        val wrapped = Dhizuku.binderWrapper((field.get(dpm) as IInterface).asBinder())
        field.set(dpm, Class.forName("android.app.admin.IDevicePolicyManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, wrapped))
        return dpm
    }

    /** Allow the launcher and every app on the grid inside lock task mode, with only the Home key left on. */
    fun apply(c: Context): Boolean {
        return try {
            val o = owner(c) ?: return false; val d = o.dpm; val a = o.admin
            val launchers = Guard.systemLaunchers(c) // Recents lives in there
            val pkgs = (Catalog.installed(c).map { it.applicationInfo.packageName } + c.packageName + "com.android.settings").distinct()
                .filter { it !in launchers && (Guard.unlocked || !Guard.isSettings(it)) }
                .let { if (Guard.unlocked) (it + "com.android.settings").distinct() else it }
            d.setLockTaskPackages(a, pkgs.toTypedArray())
            if (Build.VERSION.SDK_INT >= 28) d.setLockTaskFeatures(a, DevicePolicyManager.LOCK_TASK_FEATURE_HOME or
                DevicePolicyManager.LOCK_TASK_FEATURE_KEYGUARD or DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS) // keep the PIN screen and power menu
            // drop any "One UI is home" pin left by the last exit before pinning ourselves again
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).let { q -> c.packageManager.queryIntentActivities(q, android.content.pm.PackageManager.MATCH_ALL) }
                .map { it.activityInfo.packageName }.filter { it != c.packageName }.distinct().forEach { d.clearPackagePersistentPreferredActivities(a, it) }
            d.addPersistentPreferredActivity(a, homeFilter(), ComponentName(c, HomeActivity::class.java))
            true
        } catch (e: Exception) { Log.e("Kiosk", "lock-down failed", e); if (!isOwner(c)) dhizukuFailed = true; false }
    }

    fun start(act: Activity) {
        if (!apply(act)) return
        try {
            if (act.getSystemService(ActivityManager::class.java).lockTaskModeState == ActivityManager.LOCK_TASK_MODE_NONE) act.startLockTask()
        } catch (_: Exception) {}
    }

    private fun homeFilter() = IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_HOME); addCategory(Intent.CATEGORY_DEFAULT) }

    /** The exit code was entered: unlock and make the tablet's own launcher the default home again. */
    fun release(c: Context, systemHome: ComponentName?) {
        try { (c as? Activity)?.stopLockTask() } catch (_: Exception) {}
        dhizukuFailed = false // one failed call must not keep the tablet locked
        try {
            val o = owner(c) ?: return; val d = o.dpm; val a = o.admin
            d.setLockTaskPackages(a, emptyArray()) // stopLockTask frees only our own task; this frees the apps opened from the grid too
            d.clearPackagePersistentPreferredActivities(a, c.packageName)
            if (systemHome != null) d.addPersistentPreferredActivity(a, homeFilter(), systemHome)
        } catch (_: Exception) {}
    }

    /** Undo the lock-down (`kioskctl lockdown off`). Dhizuku itself stays Device Owner; only this app's rules go. */
    @Suppress("DEPRECATION")
    fun remove(c: Context) {
        val o = owner(c) ?: return
        o.dpm.setLockTaskPackages(o.admin, emptyArray())
        o.dpm.clearPackagePersistentPreferredActivities(o.admin, c.packageName)
        if (isOwner(c)) o.dpm.clearDeviceOwnerApp(c.packageName)
    }
}
