package com.example.core

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.io.File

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
                    quarantinePrefs(appContext)
                    reset(appContext)
                    createEncryptedPrefs(appContext).also { instance = it }
                }
            }
        }
    }

    internal fun quarantinePrefs(context: Context) {
        val appContext = context.applicationContext
        val prefsFile = File(File(appContext.applicationInfo.dataDir, "shared_prefs"), "$PREFS_FILE_NAME.xml")
        if (prefsFile.exists()) {
            runCatching {
                val timestamp = System.currentTimeMillis()
                val quarantined = File(prefsFile.parentFile, "${prefsFile.name}.unreadable-$timestamp")
                prefsFile.copyTo(quarantined, overwrite = true)
            }
        }
        runCatching {
            File(appContext.filesDir, "prefs_unreadable_warning.flag").writeText(System.currentTimeMillis().toString())
        }
    }

    internal fun reset(context: Context) {
        val appContext = context.applicationContext
        quarantinePrefs(appContext)
        instance = null
        // Never delete "_androidx_security_master_key_" from AndroidKeyStore here:
        // DbEncryption shares that default MasterKey alias to protect SQLCipher passphrases.
        runCatching {
            appContext.deleteSharedPreferences(PREFS_FILE_NAME)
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
