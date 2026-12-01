package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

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

@Database(
    entities = [
        CustomerEntity::class,
        ProductEntity::class,
        SaleEntity::class,
        PaymentEntity::class,
        ExpenseEntity::class,
        ChatEntity::class,
        TransactionEntity::class,
        WorkShiftEntity::class,
        CashReconciliationEntity::class
    ],
    version = 6,
    exportSchema = false
)
@TypeConverters(KasaTransactionConverters::class)
abstract class KasaDatabase : RoomDatabase() {
    abstract fun customerDao(): CustomerDao
    abstract fun productDao(): ProductDao
    abstract fun saleDao(): SaleDao
    abstract fun paymentDao(): PaymentDao
    abstract fun expenseDao(): ExpenseDao
    abstract fun chatDao(): ChatDao
    abstract fun transactionDao(): TransactionDao
    abstract fun workShiftDao(): WorkShiftDao
    abstract fun cashReconciliationDao(): CashReconciliationDao

    companion object {
        private const val DB_NAME = "kasa_nova_offline.db"

        @Volatile
        private var INSTANCE: KasaDatabase? = null

        fun getInstance(context: Context): KasaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: buildDatabase(context.applicationContext).also { INSTANCE = it }
            }
        }

        private fun buildDatabase(appContext: Context): KasaDatabase {
            val isTestEnv = DbEncryption.isRobolectric()

            val builder = if (isTestEnv) {
                Room.inMemoryDatabaseBuilder(appContext, KasaDatabase::class.java)
                    .allowMainThreadQueries()
            } else {
                Room.databaseBuilder(appContext, KasaDatabase::class.java, DB_NAME)
            }

            val factory = DbEncryption.getSupportFactory(appContext)
            if (factory != null) {
                builder.openHelperFactory(factory)
            }

            return builder
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
        }

        fun resetForTest() {
            synchronized(this) {
                INSTANCE?.close()
                INSTANCE = null
                DbEncryption.setTestSupportFactory(null)
            }
        }
    }
}
