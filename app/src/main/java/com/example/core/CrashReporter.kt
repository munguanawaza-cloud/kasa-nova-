package com.example.core

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.crashlytics.FirebaseCrashlytics
import kotlinx.coroutines.CancellationException

object CrashReporter {
    private const val TAG = "CrashReporter"

    @Volatile
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        runCatching {
            val appContext = context.applicationContext ?: context
            if (FirebaseApp.getApps(appContext).isEmpty()) {
                FirebaseApp.initializeApp(appContext)
            }
            if (FirebaseApp.getApps(appContext).isNotEmpty()) {
                val crashlytics = FirebaseCrashlytics.getInstance()
                crashlytics.isCrashlyticsCollectionEnabled = true
                crashlytics.setCustomKey("build_type", BuildConfig.BUILD_TYPE)
                crashlytics.setCustomKey("app_version", BuildConfig.VERSION_NAME)
                crashlytics.setCustomKey("app_id", BuildConfig.APPLICATION_ID)
                initialized = true
            }
        }.onFailure { err ->
            Log.w(TAG, "Crashlytics initialization skipped: ${err.message}")
        }
    }

    fun setUserContext(uid: String?, languageCode: String? = null, isOnline: Boolean? = null) {
        runCatching {
            val crashlytics = FirebaseCrashlytics.getInstance()
            crashlytics.setUserId(uid?.takeIf { it.isNotBlank() } ?: "local_only")
            if (!languageCode.isNullOrBlank()) {
                crashlytics.setCustomKey("app_language", languageCode)
            }
            if (isOnline != null) {
                crashlytics.setCustomKey("is_online", isOnline)
            }
        }
    }

    fun logBreadcrumb(tag: String, message: String) {
        runCatching {
            FirebaseCrashlytics.getInstance().log("$tag: $message")
        }
    }

    fun recordNonFatal(tag: String, message: String, throwable: Throwable? = null) {
        if (throwable is CancellationException) return
        runCatching {
            val crashlytics = FirebaseCrashlytics.getInstance()
            crashlytics.log("$tag: $message")
            crashlytics.recordException(
                throwable ?: IllegalStateException("$tag: $message")
            )
        }.onFailure {
            Log.w(TAG, "[$tag] $message", throwable)
        }
    }
}
