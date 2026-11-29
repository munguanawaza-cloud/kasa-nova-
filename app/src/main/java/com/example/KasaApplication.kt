package com.example

import android.app.Application
import com.example.core.CrashReporter
import java.io.File

class KasaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashReporter.init(this)
        val crashFile = File(filesDir, "crash.txt")
        val currentHandler = Thread.getDefaultUncaughtExceptionHandler()
        if (currentHandler !is CrashApplicationHandler) {
            Thread.setDefaultUncaughtExceptionHandler(CrashApplicationHandler(crashFile, currentHandler))
        }
    }
}

private class CrashApplicationHandler(
    private val crashFile: File,
    private val previousHandler: Thread.UncaughtExceptionHandler?
) : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        runCatching {
            android.util.Log.e("CrashApplicationHandler", "Uncaught exception", throwable)
            com.google.firebase.crashlytics.FirebaseCrashlytics.getInstance().recordException(throwable)
            crashFile.writeText(android.util.Log.getStackTraceString(throwable))
        }
        if (previousHandler != null) {
            previousHandler.uncaughtException(thread, throwable)
        } else {
            android.os.Process.killProcess(android.os.Process.myPid())
        }
    }
}
