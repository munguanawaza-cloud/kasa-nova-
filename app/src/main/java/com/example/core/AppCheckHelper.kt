package com.example.core

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"

data class AppCheckDiagnostics(
    val initialized: Boolean,
    val providerKind: String,
    val isDebugBuild: Boolean,
    val projectId: String,
    val applicationId: String,
    val hasDebugTokenOverride: Boolean
)

@Volatile
private var appCheckInstalled: Boolean = false

@Volatile
private var lastConfiguredProviderKind: String = AppCheckProviderInstaller.PROVIDER_KIND

@Volatile
private var lastDebugTokenOverrideApplied: Boolean = false

internal fun resetAppCheckStateForTest() {
    appCheckInstalled = false
    lastConfiguredProviderKind = AppCheckProviderInstaller.PROVIDER_KIND
    lastDebugTokenOverrideApplied = false
}

fun getAppCheckDiagnostics(context: Context): AppCheckDiagnostics {
    val appContext = context.applicationContext ?: context
    val app = runCatching { FirebaseApp.getApps(appContext).firstOrNull() }.getOrNull()
    return AppCheckDiagnostics(
        initialized = appCheckInstalled && app != null,
        providerKind = AppCheckProviderInstaller.PROVIDER_KIND,
        isDebugBuild = BuildConfig.DEBUG,
        projectId = app?.options?.projectId.orEmpty(),
        applicationId = BuildConfig.APPLICATION_ID,
        hasDebugTokenOverride = lastDebugTokenOverrideApplied
    )
}

fun configureAppCheck(context: Context, intent: Intent?) {
    val appContext = context.applicationContext ?: context
    try {
        if (FirebaseApp.getApps(appContext).isEmpty()) {
            val initialized = FirebaseApp.initializeApp(appContext)
            if (initialized == null && FirebaseApp.getApps(appContext).isEmpty()) {
                if (BuildConfig.DEBUG) {
                    Log.i(TAG, "FirebaseApp unavailable (local-only mode); skipping App Check.")
                }
                return
            }
        }

        val debugToken = if (BuildConfig.DEBUG) {
            intent?.getStringExtra(DEBUG_TOKEN_EXTRA)?.trim()?.takeIf { it.isNotEmpty() }
        } else {
            null
        }

        if (BuildConfig.DEBUG && debugToken != null) {
            val persistenceKey = FirebaseApp.getInstance().persistenceKey
            val prefs = appContext.getSharedPreferences(
                "$DEBUG_STORE_PREFIX$persistenceKey",
                Context.MODE_PRIVATE
            )
            // Synchronous commit guarantees the debug secret is persisted before provider creation.
            prefs.edit()
                .putString(DEBUG_SECRET_KEY, debugToken)
                .commit()
            lastDebugTokenOverrideApplied = true
            Log.d(TAG, "App Check debug secret configured from launch intent.")
        } else if (BuildConfig.DEBUG && !appCheckInstalled) {
            Log.d(TAG, "No debug token override in Intent; using stored/generated App Check debug token.")
        }

        if (!appCheckInstalled || (BuildConfig.DEBUG && debugToken != null)) {
            val appCheck = FirebaseAppCheck.getInstance()
            appCheck.setTokenAutoRefreshEnabled(true)
            AppCheckProviderInstaller.install(appCheck)
            lastConfiguredProviderKind = AppCheckProviderInstaller.PROVIDER_KIND
            appCheckInstalled = true
            if (BuildConfig.DEBUG) {
                Log.d(TAG, "Firebase App Check initialized with provider=${AppCheckProviderInstaller.PROVIDER_KIND}")
            }
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check (${AppCheckProviderInstaller.PROVIDER_KIND})", e)
    }
}
