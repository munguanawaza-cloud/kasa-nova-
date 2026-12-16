package com.example.core

import android.content.Context
import com.example.data.local.KasaDatabase
import java.io.File
import java.security.SecureRandom

object DbSafety {
    private const val PREF_KEY_PASSPHRASE = "kasa_sqlcipher_passphrase_hex"

    fun hasDatabaseArtifacts(context: Context, dbName: String = KasaDatabase.DB_NAME): Boolean {
        val dbFile = context.getDatabasePath(dbName)
        val artifacts = listOf(
            dbFile,
            File(dbFile.path + "-wal"),
            File(dbFile.path + "-shm"),
            File(dbFile.path + "-journal")
        )
        return artifacts.any { it.exists() && it.length() > 0L }
    }

    fun getPassphraseHex(context: Context): String {
        val hasExistingDb = hasDatabaseArtifacts(context)
        val prefs = try {
            KasaPreferences.get(context)
        } catch (e: Exception) {
            if (hasExistingDb) {
                throw IllegalStateException(
                    "Preferences inaccessible while database exists; refusing destructive reset",
                    e
                )
            }
            KasaPreferences.reset(context)
            KasaPreferences.get(context)
        }
        var hex = prefs.getString(PREF_KEY_PASSPHRASE, null)
        if (hex == null || hex.length != 64) {
            if (hasExistingDb) {
                throw IllegalStateException(
                    "Database files exist but SQLCipher backup key is missing; refusing key regeneration"
                )
            }
            val randomBytes = ByteArray(32)
            SecureRandom().nextBytes(randomBytes)
            hex = randomBytes.joinToString("") { "%02x".format(it) }
            val committed = prefs.edit().putString(PREF_KEY_PASSPHRASE, hex).commit()
            check(committed) { "Unable to commit database passphrase to preferences" }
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

    fun createBackupCopy(
        context: Context,
        dbName: String = KasaDatabase.DB_NAME,
        backupFile: File? = null
    ): File {
        val sourceDb = context.getDatabasePath(dbName)
        check(sourceDb.exists() && sourceDb.length() > 0L) {
            "Source database $dbName does not exist or is empty"
        }
        val target = backupFile ?: File(
            File(context.filesDir, "db_backups").apply { mkdirs() },
            "${dbName.removeSuffix(".db")}_${System.currentTimeMillis()}.bak"
        )
        target.parentFile?.mkdirs()
        sourceDb.copyTo(target, overwrite = true)
        return target
    }

    fun restoreFromBackup(
        context: Context,
        backupFile: File,
        dbName: String = KasaDatabase.DB_NAME
    ): Boolean {
        if (!backupFile.exists() || backupFile.length() == 0L) return false
        val targetDb = context.getDatabasePath(dbName)
        targetDb.parentFile?.mkdirs()
        val preRestoreSafetyCopy = if (targetDb.exists() && targetDb.length() > 0L) {
            File(targetDb.parentFile, "${targetDb.name}.pre-restore-${System.currentTimeMillis()}").also {
                runCatching { targetDb.copyTo(it, overwrite = true) }
            }
        } else {
            null
        }
        return runCatching {
            listOf("-wal", "-shm", "-journal").forEach { suffix ->
                val sidecar = File(targetDb.path + suffix)
                if (sidecar.exists()) sidecar.delete()
            }
            backupFile.copyTo(targetDb, overwrite = true)
            check(targetDb.exists() && targetDb.length() == backupFile.length())
            true
        }.getOrElse {
            if (preRestoreSafetyCopy != null && preRestoreSafetyCopy.exists()) {
                runCatching { preRestoreSafetyCopy.copyTo(targetDb, overwrite = true) }
            }
            false
        }
    }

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
