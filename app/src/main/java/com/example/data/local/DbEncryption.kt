package com.example.data.local

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.annotation.VisibleForTesting
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.example.core.CrashReporter
import com.example.core.DbSafety
import net.sqlcipher.database.SQLiteDatabase
import net.sqlcipher.database.SupportFactory
import java.security.SecureRandom

object DbEncryption {
    private const val PREFS_NAME = "db_secure_prefs"
    private const val KEY_PASSPHRASE = "db_passphrase"
    private const val TAG = "DbEncryption"

    @Volatile
    private var testSupportFactoryOverride: SupportFactory? = null

    fun setTestSupportFactory(factory: SupportFactory?) {
        testSupportFactoryOverride = factory
    }

    fun isRobolectric(): Boolean {
        return "robolectric".equals(Build.FINGERPRINT, ignoreCase = true)
    }

    @Synchronized
    private fun getOrCreatePassphrase(context: Context): ByteArray {
        val hasExistingDb = DbSafety.hasDatabaseArtifacts(context, KasaDatabase.DB_NAME)
        return resolvePassphraseForTest(
            hasExistingDb = hasExistingDb,
            prefsProvider = { createEncryptedPrefs(context) },
            prefsCleaner = { runCatching { context.deleteSharedPreferences(PREFS_NAME) } }
        )
    }

    @VisibleForTesting
    internal fun resolvePassphraseForTest(
        hasExistingDb: Boolean,
        prefsProvider: () -> SharedPreferences,
        prefsCleaner: () -> Unit = {}
    ): ByteArray {
        val sharedPreferences = try {
            prefsProvider()
        } catch (e: Exception) {
            CrashReporter.recordNonFatal(TAG, "EncryptedSharedPreferences initialization failed", e)
            if (!hasExistingDb) {
                prefsCleaner()
                prefsProvider()
            } else {
                throw IllegalStateException("Keystore inaccessible while encrypted database exists; refusing destructive reset", e)
            }
        }

        var passphraseString = sharedPreferences.getString(KEY_PASSPHRASE, null)

        if (passphraseString.isNullOrBlank()) {
            if (hasExistingDb) {
                CrashReporter.recordNonFatal(TAG, "Missing DB passphrase for existing encrypted database file")
                throw IllegalStateException("KASA database files exist but the SQLCipher key is missing; refusing to generate a replacement key.")
            }
            val random = SecureRandom()
            val bytes = ByteArray(32)
            random.nextBytes(bytes)
            passphraseString = bytes.joinToString("") { "%02x".format(it) }
            val committed = sharedPreferences.edit()
                .putString(KEY_PASSPHRASE, passphraseString)
                .commit()
            check(committed) { "Failed to persist SQLCipher passphrase in EncryptedSharedPreferences" }
        }

        return SQLiteDatabase.getBytes(passphraseString.toCharArray())
    }

    private fun createEncryptedPrefs(context: Context) = EncryptedSharedPreferences.create(
        context,
        PREFS_NAME,
        MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun getSupportFactory(context: Context): SupportFactory? {
        testSupportFactoryOverride?.let { return it }

        if (isRobolectric()) {
            return null
        }

        val appContext = context.applicationContext
        SQLiteDatabase.loadLibs(appContext)
        val passphrase = getOrCreatePassphrase(appContext)
        return SupportFactory(passphrase)
    }
}
