package com.example.core

import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory

/**
 * Debug-only Firebase App Check provider installer.
 * DebugAppCheckProviderFactory is compiled exclusively into debug builds.
 */
internal object AppCheckProviderInstaller {
    const val PROVIDER_KIND: String = "DEBUG"

    fun install(appCheck: FirebaseAppCheck) {
        appCheck.installAppCheckProviderFactory(
            DebugAppCheckProviderFactory.getInstance()
        )
    }
}
