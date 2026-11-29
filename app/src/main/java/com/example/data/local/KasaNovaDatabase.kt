package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import kotlinx.coroutines.flow.Flow

// ==========================================
// 1. Entities & Definitions (HAMADA GROUP Cash-Flow)
// ==========================================

enum class TransactionType { SALE, COLLECTION, EXPENSE }
enum class CurrencyType { USD, CDF }
enum class PaymentChannel { CASH_USD, CASH_CDF, MOBILE_MONEY, BANK_TRANSFER }
enum class SyncStatus { PENDING, SYNCED }

@Entity(tableName = "transactions")
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val type: TransactionType,
    val amount: Double,
    val currency: CurrencyType,
    val paymentChannel: PaymentChannel,
    val customerName: String? = null,
    val costOfGoods: Double? = null,
    val description: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
    val syncStatus: SyncStatus = SyncStatus.PENDING
)

class KasaTransactionConverters {
    @TypeConverter
    fun fromTransactionType(value: TransactionType): String = value.name

    @TypeConverter
    fun toTransactionType(value: String): TransactionType =
        runCatching { TransactionType.valueOf(value) }.getOrDefault(TransactionType.SALE)

    @TypeConverter
    fun fromCurrencyType(value: CurrencyType): String = value.name

    @TypeConverter
    fun toCurrencyType(value: String): CurrencyType =
        runCatching { CurrencyType.valueOf(value) }.getOrDefault(CurrencyType.USD)

    @TypeConverter
    fun fromPaymentChannel(value: PaymentChannel): String = value.name

    @TypeConverter
    fun toPaymentChannel(value: String): PaymentChannel =
        runCatching { PaymentChannel.valueOf(value) }.getOrDefault(PaymentChannel.CASH_USD)

    @TypeConverter
    fun fromSyncStatus(value: SyncStatus): String = value.name

    @TypeConverter
    fun toSyncStatus(value: String): SyncStatus =
        runCatching { SyncStatus.valueOf(value) }.getOrDefault(SyncStatus.PENDING)
}

// ==========================================
// 2. Data Access Object (DAO)
// ==========================================

@Dao
interface TransactionDao {
    @Insert
    suspend fun insertTransaction(transaction: TransactionEntity)

    @Query("SELECT * FROM transactions ORDER BY timestamp DESC")
    fun getAllTransactions(): Flow<List<TransactionEntity>>

    // Actual USD liquidity = (Sales + Collections) - Expenses
    @Query(
        """
        SELECT COALESCE(SUM(CASE WHEN type = 'EXPENSE' THEN -amount ELSE amount END), 0.0)
        FROM transactions
        WHERE currency = 'USD'
        """
    )
    fun getCashBalanceUSD(): Flow<Double?>

    // Actual CDF liquidity = (Sales + Collections) - Expenses
    @Query(
        """
        SELECT COALESCE(SUM(CASE WHEN type = 'EXPENSE' THEN -amount ELSE amount END), 0.0)
        FROM transactions
        WHERE currency = 'CDF'
        """
    )
    fun getCashBalanceCDF(): Flow<Double?>

    @Query("SELECT COALESCE(SUM(amount), 0.0) FROM transactions WHERE type = 'SALE' AND currency = 'USD'")
    fun getTotalSalesUSD(): Flow<Double?>

    @Query("SELECT COALESCE(SUM(amount), 0.0) FROM transactions WHERE type = 'EXPENSE' AND currency = 'USD'")
    fun getTotalExpensesUSD(): Flow<Double?>

    @Query("SELECT COALESCE(SUM(amount), 0.0) FROM transactions WHERE type = 'SALE' AND currency = 'CDF'")
    fun getTotalSalesCDF(): Flow<Double?>

    @Query("SELECT COALESCE(SUM(amount), 0.0) FROM transactions WHERE type = 'EXPENSE' AND currency = 'CDF'")
    fun getTotalExpensesCDF(): Flow<Double?>

    @Query("SELECT COALESCE(SUM(amount), 0.0) FROM transactions WHERE type = 'COLLECTION' AND currency = 'USD'")
    fun getTotalCollectionsUSD(): Flow<Double?>

    @Query("SELECT COALESCE(SUM(amount), 0.0) FROM transactions WHERE type = 'COLLECTION' AND currency = 'CDF'")
    fun getTotalCollectionsCDF(): Flow<Double?>

    @Query("SELECT * FROM transactions WHERE currency = :currency ORDER BY timestamp DESC")
    fun getTransactionsByCurrency(currency: CurrencyType): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE syncStatus = 'PENDING'")
    suspend fun getPendingTransactions(): List<TransactionEntity>

    @Query("UPDATE transactions SET syncStatus = 'SYNCED' WHERE id IN (:ids)")
    suspend fun markTransactionsSynced(ids: List<Long>)
}

// ==========================================
// 3. Room Database
// ==========================================

@Database(entities = [TransactionEntity::class], version = 1, exportSchema = false)
@TypeConverters(KasaTransactionConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun transactionDao(): TransactionDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                net.sqlcipher.database.SQLiteDatabase.loadLibs(context)
                val prefs = com.example.core.KasaPreferences.get(context)
                val hex = prefs.getString("kasa_sqlcipher_passphrase_hex", "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef")!!
                val bytes = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
                val factory = net.sqlcipher.database.SupportFactory(bytes)

                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "kasa_nova_db"
                )
                    .openHelperFactory(factory)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
