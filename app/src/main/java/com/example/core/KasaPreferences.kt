package com.example.core

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.KeyStore

/**
 * Provides EncryptedSharedPreferences backed by Android Keystore MasterKey with automatic fallback recovery on corruption.
 */
object KasaPreferences {
    private const val PREFS_FILE_NAME = "kasa_nova_encrypted_prefs"
    
    @Volatile
    private var instance: SharedPreferences? = null

    @Volatile
    private var testOverride: SharedPreferences? = null

    @androidx.annotation.VisibleForTesting
    internal fun setTestInstance(prefs: SharedPreferences?) {
        testOverride = prefs
        if (prefs == null) {
            instance = null
        }
    }

    fun get(context: Context): SharedPreferences {
        testOverride?.let { return it }
        return instance ?: synchronized(this) {
            testOverride ?: instance ?: run {
                val appContext = context.applicationContext
                try {
                    createEncryptedPrefs(appContext).also { instance = it }
                } catch (e: Exception) {
                    reset(appContext)
                    createEncryptedPrefs(appContext).also { instance = it }
                }
            }
        }
    }

    internal fun reset(context: Context) {
        val appContext = context.applicationContext
        instance = null
        runCatching {
            appContext.deleteSharedPreferences(PREFS_FILE_NAME)
            val keyStore = KeyStore.getInstance("AndroidKeyStore")
            keyStore.load(null)
            if (keyStore.containsAlias("_androidx_security_master_key_")) {
                keyStore.deleteEntry("_androidx_security_master_key_")
            }
        }
    }

    private fun createEncryptedPrefs(context: Context): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        return EncryptedSharedPreferences.create(
            context,
            PREFS_FILE_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }
}
