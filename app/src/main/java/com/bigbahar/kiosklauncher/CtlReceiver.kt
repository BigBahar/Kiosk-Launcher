package com.bigbahar.kiosklauncher

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject

/**
 * Command channel for the `kioskctl` tool (and any AI agent): `adb shell am broadcast -n .../.CtlReceiver --es cmd status`.
 * `status` and `apps` are read-only. Anything that changes something needs `--es code <exit code>`.
 */
class CtlReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val pending = goAsync()
        Thread {
            val out = try { run(ctx, i) } catch (e: Exception) { err("${e.javaClass.simpleName}: ${e.message}") }
            pending.setResultCode(if (out.optBoolean("ok")) Activity.RESULT_OK else Activity.RESULT_CANCELED)
            pending.setResultData(out.toString())
            pending.finish()
        }.start()
    }

    private fun err(m: String) = JSONObject().put("ok", false).put("error", m)

    private fun run(ctx: Context, i: Intent): JSONObject {
        val s = Store(ctx)
        val cmd = i.getStringExtra("cmd") ?: return err("missing --es cmd")
        val readOnly = cmd == "status" || cmd == "apps"
        if (!readOnly) {
            if (s.codeSet) {
                when (val a = s.tryCode(i.getStringExtra("code") ?: "")) {
                    is Store.Attempt.Bad -> return err("wrong code")
                    is Store.Attempt.Locked -> return err("locked, try again in ${a.ms / 1000}s")
                    else -> {}
                }
            } else if (cmd != "set-code") return err("no exit code set yet; run set-code first")
        }
        val r = JSONObject().put("ok", true)
        when (cmd) {
            "status" -> {
                val resolved = Catalog.resolve(ctx, s)
                r.put("version", Updater.installedName(ctx)).put("versionCode", Updater.installedCode(ctx))
                    .put("lockdown", Lockdown.active(ctx)).put("lockdownBy", Lockdown.by(ctx)).put("root", Root.active).put("useRoot", s.useRoot).put("guard", Guard.enabled(ctx)).put("locked", Guard.locked(ctx)).put("codeSet", s.codeSet).put("released", s.released).put("autoUpdate", s.autoUpdate).put("updateUrl", s.updateUrl)
                    .put("latest", s.latestName).put("updateNote", s.updateNote).put("lastCheck", s.lastCheck)
                    .put("missing", JSONArray(resolved.filter { it.info == null }.map { it.slot.id }))
            }
            "apps" -> r.put("apps", JSONArray(Catalog.resolve(ctx, s).map {
                JSONObject().put("slot", it.slot.id).put("label", it.slot.label)
                    .put("app", it.info?.componentName?.flattenToString() ?: JSONObject.NULL)
            }))
            "installed" -> r.put("installed", JSONArray(Catalog.installed(ctx).map {
                JSONObject().put("label", it.label.toString()).put("component", Catalog.encode(ctx, it))
            }))
            "set-code" -> {
                val n = i.getStringExtra("new") ?: return err("missing --es new")
                if (!Regex("\\d{4,8}").matches(n)) return err("code must be 4 to 8 digits")
                s.setCode(n)
            }
            "set-info" -> { i.getStringExtra("user")?.let { s.userId = it }; i.getStringExtra("tenant")?.let { s.tenantId = it } }
            "leave" -> {
                s.released = true; Lockdown.release(ctx, ctx.systemHome())
                if (s.useRoot && !Root.await { Root.release(ctx.systemHome()) }) return err("released, but root is gone: restart the tablet to get notifications and recents back")
            }
            "root-on" -> {
                if (!Root.await { if (s.released) Root.su("") else Root.lock(ctx, force = true) }) return err("no root: allow Kiosk in the KernelSU, Magisk or APatch app, then try again")
                s.useRoot = true
            }
            "root-off" -> if (s.useRoot) {
                s.useRoot = false
                if (!Root.await { Root.release(null) }) return err("turned off, but root is gone: restart the tablet to get notifications and recents back")
            }
            "guard-off" -> if (!Guard.turnOff()) return err("blocking is not running")
            "lockdown-off" -> Lockdown.remove(ctx)
            "set-update-url" -> s.updateUrl = i.getStringExtra("url") ?: ""
            "auto-update" -> s.autoUpdate = i.getBooleanExtra("on", true)
            "assign" -> s.setOverride(i.getStringExtra("slot") ?: return err("missing --es slot"), i.getStringExtra("app") ?: return err("missing --es app"))
            "add-app" -> {
                val app = i.getStringExtra("app") ?: return err("missing --es app")
                val cn = ComponentName.unflattenFromString(app.substringBefore("|")) ?: return err("bad component")
                val label = i.getStringExtra("label") ?: Catalog.installed(ctx).firstOrNull { it.componentName == cn }?.label?.toString() ?: return err("app not installed")
                s.addCustom(label, app)
            }
            "remove-app" -> s.removeCustom(i.getStringExtra("slot") ?: return err("missing --es slot"))
            "unassign" -> s.setOverride(i.getStringExtra("slot") ?: return err("missing --es slot"), null)
            "check-update", "install-update" -> {
                val x = Updater.check(ctx, s, install = cmd == "install-update")
                r.put("available", x.available).put("note", x.note)
            }
            else -> return err("unknown cmd $cmd")
        }
        return r
    }
}
