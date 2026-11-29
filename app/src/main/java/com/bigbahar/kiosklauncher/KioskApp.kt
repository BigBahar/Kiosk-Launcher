package com.bigbahar.kiosklauncher

import android.app.Application
import java.io.File

/** Saves the stack trace of any crash so the next start can show it instead of failing silently. */
class KioskApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { File(filesDir, "crash.txt").writeText("${Thread.currentThread().name}\n" + e.stackTraceToString().take(6000)) } catch (_: Exception) {}
            old?.uncaughtException(t, e)
        }
    }
}
