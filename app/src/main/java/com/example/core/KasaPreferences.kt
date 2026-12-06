package com.example.core

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Provides EncryptedSharedPreferences backed by Android Keystore MasterKey.
 *
 * If the encrypted preferences cannot be opened, fail closed instead of deleting
 * the preferences or Keystore key. Those preferences contain the SQLCipher key;
 * silently replacing them would make an existing local database unreadable.
 */
object KasaPreferences {
    private const val PREFS_FILE_NAME = "kasa_nova_encrypted_prefs"

    @Volatile
    private var instance: SharedPreferences? = null

    fun get(context: Context): SharedPreferences {
        return instance ?: synchronized(this) {
            instance ?: createEncryptedPrefs(context.applicationContext).also { instance = it }
        }
    }

    /** Clears only the in-memory handle; persisted key material is never removed automatically. */
    internal fun reset(context: Context) {
        synchronized(this) {
            instance = null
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
