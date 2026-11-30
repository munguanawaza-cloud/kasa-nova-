package com.example.core

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.crashlytics.FirebaseCrashlytics
import kotlinx.coroutines.CancellationException
import java.io.File

object CrashReporter {
    private const val TAG = "CrashReporter"

    @Volatile
    private var crashlyticsInitialized = false

    @Volatile
    private var appContextRef: Context? = null

    @Volatile
    private var currentUid: String = "local_only"

    @Volatile
    private var currentLanguage: String = "FR"

    @Volatile
    private var currentOnlineState: Boolean? = null

    fun init(context: Context) {
        val appContext = context.applicationContext ?: context
        appContextRef = appContext
        AppErrorLogger.init(appContext)

        if (crashlyticsInitialized) return
        runCatching {
            if (FirebaseApp.getApps(appContext).isEmpty()) {
                FirebaseApp.initializeApp(appContext)
            }
            if (FirebaseApp.getApps(appContext).isNotEmpty()) {
                val crashlytics = FirebaseCrashlytics.getInstance()
                crashlytics.isCrashlyticsCollectionEnabled = true
                crashlytics.setCustomKey("build_type", BuildConfig.BUILD_TYPE)
                crashlytics.setCustomKey("app_version", BuildConfig.VERSION_NAME)
                crashlytics.setCustomKey("app_id", BuildConfig.APPLICATION_ID)
                crashlyticsInitialized = true
            }
        }.onFailure { err ->
            AppErrorLogger.logBreadcrumb(
                TAG,
                "Crashlytics unavailable; continuing with local file logging only: ${err.message}"
            )
            runCatching { Log.w(TAG, "Crashlytics initialization skipped: ${err.message}") }
        }
    }

    fun setUserContext(uid: String?, languageCode: String? = null, isOnline: Boolean? = null) {
        currentUid = uid?.takeIf { it.isNotBlank() } ?: "local_only"
        if (!languageCode.isNullOrBlank()) {
            currentLanguage = languageCode
        }
        if (isOnline != null) {
            currentOnlineState = isOnline
        }

        if (!isCrashlyticsReady()) return
        runCatching {
            val crashlytics = FirebaseCrashlytics.getInstance()
            crashlytics.setUserId(currentUid)
            crashlytics.setCustomKey("app_language", currentLanguage)
            currentOnlineState?.let { crashlytics.setCustomKey("is_online", it) }
        }
    }

    fun logBreadcrumb(tag: String, message: String) {
        AppErrorLogger.logBreadcrumb(tag, message, buildMetadata())
        if (!isCrashlyticsReady()) return
        runCatching {
            FirebaseCrashlytics.getInstance().log("$tag: $message")
        }
    }

    fun recordNonFatal(tag: String, message: String, throwable: Throwable? = null) {
        if (throwable is CancellationException) return

        // Always persist non-critical exceptions locally regardless of Firebase/network availability.
        AppErrorLogger.logNonFatal(
            tag = tag,
            message = message,
            throwable = throwable,
            metadata = buildMetadata()
        )

        if (!isCrashlyticsReady()) return
        runCatching {
            val crashlytics = FirebaseCrashlytics.getInstance()
            crashlytics.log("$tag: $message")
            crashlytics.recordException(
                throwable ?: IllegalStateException("$tag: $message")
            )
        }.onFailure { err ->
            AppErrorLogger.logBreadcrumb(
                TAG,
                "Crashlytics recordException failed (logged locally): ${err.message}",
                buildMetadata()
            )
        }
    }

    fun getLocalLogFile(): File? = AppErrorLogger.getLogFile()

    fun readLocalLogs(maxChars: Int = 32_000): String = AppErrorLogger.readLogs(maxChars)

    fun clearLocalLogs() = AppErrorLogger.clearLogs()

    private fun isCrashlyticsReady(): Boolean {
        if (!crashlyticsInitialized) return false
        val ctx = appContextRef ?: return false
        return runCatching { FirebaseApp.getApps(ctx).isNotEmpty() }.getOrDefault(false)
    }

    private fun buildMetadata(): String = buildString {
        append("uid=").append(currentUid)
        append(", lang=").append(currentLanguage)
        currentOnlineState?.let { append(", online=").append(it) }
        append(", crashlytics=").append(if (isCrashlyticsReady()) "ready" else "unavailable")
    }
}
