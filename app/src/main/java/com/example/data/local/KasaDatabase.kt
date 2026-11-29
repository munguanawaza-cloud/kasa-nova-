package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.core.CrashReporter
import com.example.core.KasaPreferences
import net.sqlcipher.database.SQLiteDatabase
import net.sqlcipher.database.SupportFactory
import java.io.File
import java.security.SecureRandom

@Database(
    entities = [
        CustomerEntity::class,
        ProductEntity::class,
        SaleEntity::class,
        PaymentEntity::class,
        ExpenseEntity::class,
        ChatEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class KasaDatabase : RoomDatabase() {
    abstract fun customerDao(): CustomerDao
    abstract fun productDao(): ProductDao
    abstract fun saleDao(): SaleDao
    abstract fun paymentDao(): PaymentDao
    abstract fun expenseDao(): ExpenseDao
    abstract fun chatDao(): ChatDao

    companion object {
        private const val DB_NAME = "kasa_nova_offline.db"
        private const val PREF_KEY_PASSPHRASE = "kasa_sqlcipher_passphrase_hex"
        private const val PREF_KEY_MIGRATED = "kasa_db_migrated_to_sqlcipher"

        @Volatile
        private var INSTANCE: KasaDatabase? = null

        fun getInstance(context: Context): KasaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: buildEncryptedDatabase(context.applicationContext).also { INSTANCE = it }
            }
        }

        private fun buildEncryptedDatabase(context: Context): KasaDatabase {
            SQLiteDatabase.loadLibs(context)
            val (passphraseBytes, passphraseHex) = getOrCreatePassphrase(context)

            // Migrate unencrypted legacy database if present
            migrateExistingPlainDbIfNeeded(context, passphraseHex)

            val openHelperFactory = SupportFactory(passphraseBytes)

            return Room.databaseBuilder(
                context,
                KasaDatabase::class.java,
                DB_NAME
            )
                .openHelperFactory(openHelperFactory)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
        }

        private fun getOrCreatePassphrase(context: Context): Pair<ByteArray, String> {
            val prefs = KasaPreferences.get(context)
            val existingHex = prefs.getString(PREF_KEY_PASSPHRASE, null)
            if (existingHex != null && existingHex.length == 64) {
                val bytes = existingHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
                return Pair(bytes, existingHex)
            }

            val randomBytes = ByteArray(32)
            SecureRandom().nextBytes(randomBytes)
            val hexString = randomBytes.joinToString("") { "%02x".format(it) }
            prefs.edit().putString(PREF_KEY_PASSPHRASE, hexString).commit()
            return Pair(randomBytes, hexString)
        }

        private fun migrateExistingPlainDbIfNeeded(context: Context, passphraseHex: String) {
            val dbFile = context.getDatabasePath(DB_NAME)
            if (!dbFile.exists()) return

            val prefs = KasaPreferences.get(context)
            if (prefs.getBoolean(PREF_KEY_MIGRATED, false)) return

            try {
                val tempPlainBackup = File(dbFile.parentFile, "kasa_plain_pre_encrypt.db")
                if (dbFile.renameTo(tempPlainBackup)) {
                    val plainDb = SQLiteDatabase.openDatabase(
                        tempPlainBackup.absolutePath,
                        "",
                        null,
                        SQLiteDatabase.OPEN_READWRITE
                    )
                    plainDb.rawExecSQL("ATTACH DATABASE '${dbFile.absolutePath}' AS encrypted KEY 'x\'$passphraseHex\'';")
                    plainDb.rawExecSQL("SELECT sqlcipher_export('encrypted');")
                    plainDb.rawExecSQL("DETACH DATABASE encrypted;")
                    plainDb.close()

                    tempPlainBackup.delete()
                    File(tempPlainBackup.parentFile, "${tempPlainBackup.name}-shm").delete()
                    File(tempPlainBackup.parentFile, "${tempPlainBackup.name}-wal").delete()

                    prefs.edit().putBoolean(PREF_KEY_MIGRATED, true).commit()
                }
            } catch (e: Exception) {
                CrashReporter.logBreadcrumb("KasaDatabase", "Database already encrypted or fresh install: ${e.message}")
                prefs.edit().putBoolean(PREF_KEY_MIGRATED, true).commit()
            }
        }
    }
}
