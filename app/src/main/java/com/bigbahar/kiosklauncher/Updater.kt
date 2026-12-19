package com.bigbahar.kiosklauncher

import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Self-update. The manifest is a tiny JSON file: {"versionCode":2,"versionName":"1.0.1","apk":"kiosk.apk","sha256":"..."}.
 * Android itself refuses an APK that is not signed with the same key, so a tampered manifest can't install anything foreign.
 */
object Updater {
    class Result(val available: Boolean, val note: String)

    fun installedCode(ctx: Context): Long = ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode
    fun installedName(ctx: Context): String = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"

    /** Network call: run off the main thread. */
    fun check(ctx: Context, store: Store, install: Boolean): Result {
        val url = store.updateUrl
        if (url.isBlank()) return Result(false, "No update address set").also { store.updateNote = it.note }
        return try {
            val m = JSONObject(get(url).toString(Charsets.UTF_8))
            val code = m.getLong("versionCode")
            store.latestCode = code
            store.latestName = m.optString("versionName", code.toString())
            store.lastCheck = System.currentTimeMillis()
            if (code <= installedCode(ctx)) {
                store.updateNote = "Up to date"
                return Result(false, store.updateNote)
            }
            store.updateNote = "Update ${store.latestName} available"
            if (install) {
                val apk = File(ctx.cacheDir, "update.apk")
                apk.writeBytes(get(URL(URL(url), m.getString("apk")).toString()))
                val want = m.optString("sha256", "")
                if (want.isNotEmpty() && sha256(apk) != want.lowercase()) {
                    apk.delete()
                    store.updateNote = "Update download was damaged"
                    return Result(true, store.updateNote)
                }
                store.updateNote = start(ctx, apk)
            }
            Result(true, store.updateNote)
        } catch (e: Exception) {
            store.updateNote = "Update check failed (${e.javaClass.simpleName})"
            Result(false, store.updateNote)
        }
    }

    private fun get(u: String): ByteArray {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 30000
        try {
            if (c.responseCode != 200) throw java.io.IOException("HTTP ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }
        } finally { c.disconnect() }
    }

    private fun sha256(f: File): String =
        MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }

    private fun start(ctx: Context, apk: File): String {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            if (!Guard.locked(ctx)) ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return "Allow installs from this app once, then it updates by itself"
        }
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            apk.inputStream().use { i -> s.openWrite("base.apk", 0, apk.length()).use { o -> i.copyTo(o); s.fsync(o) } }
            val cb = PendingIntent.getBroadcast(ctx, id, Intent(ctx, InstallResultReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            s.commit(cb.intentSender)
        }
        return "Installing update…"
    }

    fun schedule(ctx: Context) {
        try {
            val js = ctx.getSystemService(JobScheduler::class.java)
            if (js.getPendingJob(77) != null) return
            js.schedule(JobInfo.Builder(77, ComponentName(ctx, UpdateJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(6 * 3600_000L).setPersisted(true).build())
        } catch (_: Exception) {} // never let background scheduling crash the app
    }
}

class UpdateJob : JobService() {
    override fun onStartJob(p: JobParameters): Boolean {
        Thread {
            val s = Store(this)
            if (s.autoUpdate) Updater.check(this, s, install = true)
            jobFinished(p, false)
        }.start()
        return true
    }
    override fun onStopJob(p: JobParameters) = false
}

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val st = Store(ctx)
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val c = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                c?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { ctx.startActivity(it) }
            }
            PackageInstaller.STATUS_SUCCESS -> st.updateNote = "Updated"
            else -> st.updateNote = "Update failed: " + (i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "unknown")
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        Updater.schedule(ctx)
    }
}
