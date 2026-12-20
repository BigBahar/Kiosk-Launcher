package com.bigbahar.kiosklauncher

import android.content.ComponentName
import android.content.Context
import android.util.Log
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Blocking through `su` (KernelSU, Magisk, APatch, permanent or temporary). Android's own status bar switch keeps the shade and
 * Recents shut until the next reboot. Settings is left to [Guard], which root turns on, so blocking goes on when temporary root is gone.
 * Every call here waits for `su`: never on the main thread, use [io].
 */
object Root {
    val io = Executors.newSingleThreadExecutor()
    private const val OK = "kiosk-root-ok"
    private const val RETRY_MS = 60_000L

    /** Root is doing the blocking now. */
    @Volatile var active = false; private set
    @Volatile private var failedAt = 0L

    /** Runs a script as root; true when it really ran as root. Replaced in tests. */
    @Volatile var su: (String) -> Boolean = ::runSu

    private fun runSu(script: String): Boolean = try {
        val p = ProcessBuilder("su", "-c", "[ \"$(id -u)\" = 0 ] || exit 1\n$script\necho $OK").redirectErrorStream(true).start()
        p.outputStream.close()
        // Long enough to answer the root app's question.
        if (p.waitFor(30, TimeUnit.SECONDS)) p.inputStream.bufferedReader().readText().contains(OK) else { p.destroy(); false }
    } catch (e: Exception) { Log.i("Kiosk", "no root: ${e.message}"); false }

    // `cmd` hands its output to the system, which may not write to an app's pipe, so it all goes to /dev/null.
    private const val QUIET = "</dev/null >/dev/null 2>&1"

    private fun home(c: ComponentName) = "cmd package set-home-activity '${c.flattenToString()}' $QUIET"

    internal fun lockScript(c: Context): String {
        val guard = Guard.component(c).flattenToString(); val key = "enabled_accessibility_services"
        return """
            cmd statusbar send-disable-flag statusbar-expansion recents notification-peek $QUIET
            ${home(ComponentName(c, HomeActivity::class.java))}
            on=${'$'}(settings get secure $key)
            case ":${'$'}on:" in
              *":$guard:"*) ;;
              ::|:null:) settings put secure $key '$guard' ;;
              *) settings put secure $key "${'$'}on:$guard" ;;
            esac
            settings put secure accessibility_enabled 1
        """.trimIndent()
    }

    /** Runs after anything already queued, so a lock that is waiting cannot undo a release. */
    fun <T> await(f: () -> T): T = io.submit(java.util.concurrent.Callable { f() }).get()

    /** [force]: the owner asked. Otherwise a failed try rests a minute, or the root app's question would come back each time it closes. */
    fun lock(c: Context, force: Boolean = false): Boolean {
        if (active) return true
        val now = System.currentTimeMillis()
        if (!force && now - failedAt in 0 until RETRY_MS) return false
        active = su(lockScript(c))
        failedAt = if (active) 0 else now
        return active
    }

    /** Opens everything again; [systemHome] becomes the default home when given. False when root is gone: then only a reboot does it. */
    fun release(systemHome: ComponentName?): Boolean {
        active = false; failedAt = 0
        return su("cmd statusbar send-disable-flag none $QUIET" + (systemHome?.let { "\n" + home(it) } ?: ""))
    }
}
