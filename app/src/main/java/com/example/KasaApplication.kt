package com.example

import android.app.Application
import android.content.Context
import android.util.Log
import com.example.core.CrashReporter
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.firestoreSettings
import java.io.File

class KasaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        initFirebaseAndFirestore()
        CrashReporter.init(this)
        val crashFile = File(filesDir, "crash.txt")
        val currentHandler = Thread.getDefaultUncaughtExceptionHandler()
        if (currentHandler !is CrashApplicationHandler) {
            Thread.setDefaultUncaughtExceptionHandler(
                CrashApplicationHandler(applicationContext, crashFile, currentHandler)
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun initFirebaseAndFirestore() {
        runCatching {
            if (FirebaseApp.getApps(this).isEmpty()) {
                FirebaseApp.initializeApp(this)
            }
            if (FirebaseApp.getApps(this).isNotEmpty()) {
                FirebaseFirestore.getInstance().firestoreSettings = firestoreSettings {
                    isPersistenceEnabled = true
                }
            }
        }.onFailure { err ->
            Log.w("KasaApplication", "Firebase/Firestore initialization skipped: ${err.message}")
        }
    }
}

private class CrashApplicationHandler(
    private val appContext: Context,
    private val crashFile: File,
    private val previousHandler: Thread.UncaughtExceptionHandler?
) : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        runCatching {
            android.util.Log.e("CrashApplicationHandler", "Uncaught exception", throwable)
            if (FirebaseApp.getApps(appContext).isNotEmpty()) {
                com.google.firebase.crashlytics.FirebaseCrashlytics.getInstance().recordException(throwable)
            }
            crashFile.writeText(android.util.Log.getStackTraceString(throwable))
        }
        if (previousHandler != null) {
            previousHandler.uncaughtException(thread, throwable)
        } else {
            android.os.Process.killProcess(android.os.Process.myPid())
        }
    }
}
