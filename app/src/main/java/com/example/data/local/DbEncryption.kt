package com.example.data.local

import android.content.Context
import android.os.Build
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import net.sqlcipher.database.SQLiteDatabase
import net.sqlcipher.database.SupportFactory
import java.security.SecureRandom

object DbEncryption {
    private const val PREFS_NAME = "db_secure_prefs"
    private const val KEY_PASSPHRASE = "db_passphrase"

    @Volatile
    private var testSupportFactoryOverride: SupportFactory? = null

    fun setTestSupportFactory(factory: SupportFactory?) {
        testSupportFactoryOverride = factory
    }

    fun isRobolectric(): Boolean {
        return "robolectric".equals(Build.FINGERPRINT, ignoreCase = true)
    }

    private fun getOrCreatePassphrase(context: Context): ByteArray {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        val sharedPreferences = EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )

        var passphraseString = sharedPreferences.getString(KEY_PASSPHRASE, null)

        if (passphraseString == null) {
            val random = SecureRandom()
            val bytes = ByteArray(32)
            random.nextBytes(bytes)
            passphraseString = bytes.joinToString("") { "%02x".format(it) }
            sharedPreferences.edit().putString(KEY_PASSPHRASE, passphraseString).apply()
        }

        return SQLiteDatabase.getBytes(passphraseString.toCharArray())
    }

    fun getSupportFactory(context: Context): SupportFactory? {
        testSupportFactoryOverride?.let { return it }

        if (isRobolectric()) {
            return null
        }

        SQLiteDatabase.loadLibs(context.applicationContext)
        val passphrase = getOrCreatePassphrase(context.applicationContext)
        return SupportFactory(passphrase)
    }
}
