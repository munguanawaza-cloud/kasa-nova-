package com.example.core

import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory

/**
 * Release-only Firebase App Check provider installer.
 * Uses Play Integrity exclusively in release builds with zero debug provider code.
 */
internal object AppCheckProviderInstaller {
    const val PROVIDER_KIND: String = "PLAY_INTEGRITY"

    fun install(appCheck: FirebaseAppCheck) {
        appCheck.installAppCheckProviderFactory(
            PlayIntegrityAppCheckProviderFactory.getInstance()
        )
    }
}
