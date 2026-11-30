package com.example.core

import android.content.Context
import java.io.File
import java.security.SecureRandom

object DbSafety {
    private const val PREF_KEY_PASSPHRASE = "kasa_sqlcipher_passphrase_hex"

    fun getPassphraseHex(context: Context): String {
        val prefs = try {
            KasaPreferences.get(context)
        } catch (e: Exception) {
            KasaPreferences.reset(context)
            KasaPreferences.get(context)
        }
        var hex = prefs.getString(PREF_KEY_PASSPHRASE, null)
        if (hex == null || hex.length != 64) {
            val randomBytes = ByteArray(32)
            SecureRandom().nextBytes(randomBytes)
            hex = randomBytes.joinToString("") { "%02x".format(it) }
            prefs.edit().putString(PREF_KEY_PASSPHRASE, hex).commit()
        }
        return hex
    }

    fun getPassphraseBytes(context: Context): ByteArray {
        val hex = getPassphraseHex(context)
        return hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    fun getOrCreateDeviceEncryptionKey(context: Context): Pair<ByteArray, String> {
        val hex = getPassphraseHex(context)
        val bytes = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        return bytes to hex
    }

    fun passphrase(context: Context): ByteArray = getPassphraseBytes(context)

    fun quarantine(context: Context, dbName: String) {
        val dbFile = context.getDatabasePath(dbName)
        val timestamp = System.currentTimeMillis()
        val filesToQuarantine = listOf(
            dbFile,
            File(dbFile.parentFile, "${dbFile.name}-wal"),
            File(dbFile.parentFile, "${dbFile.name}-shm"),
            File(dbFile.parentFile, "${dbFile.name}-journal")
        )
        for (f in filesToQuarantine) {
            if (f.exists()) {
                runCatching {
                    val quarantined = File(f.parentFile, "${f.name}.unreadable-$timestamp")
                    f.renameTo(quarantined)
                }
            }
        }
    }
}
