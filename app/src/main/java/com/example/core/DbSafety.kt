package com.example.core

import android.content.Context
import java.io.File
import java.security.SecureRandom

object DbSafety {
    private const val PREF_KEY_PASSPHRASE = "kasa_sqlcipher_passphrase_hex"
    private val passphrasePattern = Regex("[0-9a-fA-F]{64}")

    fun getPassphraseHex(context: Context): String {
        val prefs = try {
            KasaPreferences.get(context)
        } catch (e: Exception) {
            // Do not clear encrypted preferences or the Keystore key: they may hold
            // the only key capable of opening an existing database.
            KasaPreferences.reset(context)
            KasaPreferences.get(context)
        }

        val storedHex = prefs.getString(PREF_KEY_PASSPHRASE, null)
        if (storedHex != null) {
            check(passphrasePattern.matches(storedHex)) {
                "Stored database key is invalid; refusing to replace it and risk losing access to existing data."
            }
            return storedHex
        }

        val randomBytes = ByteArray(32)
        SecureRandom().nextBytes(randomBytes)
        val generatedHex = randomBytes.joinToString("") { "%02x".format(it) }
        check(prefs.edit().putString(PREF_KEY_PASSPHRASE, generatedHex).commit()) {
            "Unable to persist the database key; refusing to open the database with an ephemeral key."
        }
        return generatedHex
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
