package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.data.local.CashReconciliationEntity
import com.example.data.local.CurrencyType
import com.example.data.local.CustomerEntity
import com.example.data.local.DbEncryption
import com.example.data.local.KasaDatabase
import com.example.data.local.PaymentChannel
import com.example.data.local.TransactionEntity
import com.example.data.local.TransactionType
import com.example.data.local.WorkShiftEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class KasaDatabaseRobolectricTest {

    private lateinit var context: Context

    @Before
    fun setUpDbForTest() {
        context = ApplicationProvider.getApplicationContext()
        KasaDatabase.resetForTest()
    }

    @After
    fun tearDownDbForTest() {
        KasaDatabase.resetForTest()
    }

    @Test
    fun robolectric_uses_inMemory_room_without_sqlcipher_unsatisfiedLinkError() = runTest {
        assertTrue(DbEncryption.isRobolectric())
        assertNull(DbEncryption.getSupportFactory(context))

        val db = KasaDatabase.getInstance(context)
        val customerId = db.customerDao().insert(
            CustomerEntity(
                name = "Client Test",
                phone = "+243810000000",
                address = "Kolwezi"
            )
        )
        assertTrue(customerId > 0L)

        val customers = db.customerDao().observeAll().first()
        assertEquals(1, customers.size)
        assertEquals("Client Test", customers.first().name)
    }

    @Test
    fun unified_kasaDatabase_keeps_usd_and_cdf_transactions_separated() = runTest {
        val db = KasaDatabase.getInstance(context)
        val txDao = db.transactionDao()

        txDao.insertTransaction(
            TransactionEntity(
                type = TransactionType.SALE,
                amount = 150.0,
                currency = CurrencyType.USD,
                paymentChannel = PaymentChannel.CASH_USD,
                customerName = "Amina"
            )
        )
        txDao.insertTransaction(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                amount = 25000.0,
                currency = CurrencyType.CDF,
                paymentChannel = PaymentChannel.CASH_CDF,
                description = "Transport"
            )
        )

        assertEquals(150.0, txDao.getCashBalanceUSD().first() ?: 0.0, 0.001)
        assertEquals(-25000.0, txDao.getCashBalanceCDF().first() ?: 0.0, 0.001)
    }

    @Test
    fun migration_v5_to_v6_preserves_existing_records_and_adds_operational_tables() = runTest {
        val migrationDbName = "migration_test_v5_v6.db"
        context.deleteDatabase(migrationDbName)

        // Create a v5 SQLite database with pre-existing customer and transaction records (without v6 tables)
        val v5Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(migrationDbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `customers` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `phone` TEXT NOT NULL, `address` TEXT NOT NULL, `gps_lat` REAL NOT NULL, `gps_lng` REAL NOT NULL, `source` TEXT NOT NULL, `status` TEXT NOT NULL, `loyalty_points` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `products` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `category` TEXT NOT NULL, `cost_usd` REAL NOT NULL, `cost_cdf` REAL NOT NULL, `price_usd` REAL NOT NULL, `price_cdf` REAL NOT NULL, `stock_quantity` INTEGER NOT NULL, `video_url` TEXT NOT NULL, `is_synced` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `sales` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `customer_id` INTEGER NOT NULL, `product_id` INTEGER NOT NULL, `customer_name` TEXT NOT NULL, `product_name` TEXT NOT NULL, `customer_source` TEXT NOT NULL, `type` TEXT NOT NULL, `quantity` INTEGER NOT NULL, `total_price` REAL NOT NULL, `profit_amount` REAL NOT NULL, `currency` TEXT NOT NULL, `paid_amount` REAL NOT NULL, `remaining_amount` REAL NOT NULL, `due_date` INTEGER NOT NULL, `signature_path` TEXT NOT NULL, `is_giveaway_entry` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `day_key` TEXT NOT NULL, `is_synced` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `payments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sale_id` INTEGER NOT NULL, `customer_name` TEXT NOT NULL, `amount` REAL NOT NULL, `discount_applied` REAL NOT NULL, `currency` TEXT NOT NULL, `payment_date` INTEGER NOT NULL, `day_key` TEXT NOT NULL, `is_synced` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `expenses` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `amount` REAL NOT NULL, `currency` TEXT NOT NULL, `expense_date` INTEGER NOT NULL, `day_key` TEXT NOT NULL, `is_synced` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `chat_messages` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remote_id` TEXT NOT NULL, `sender_role` TEXT NOT NULL, `sender_name` TEXT NOT NULL, `text` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `transactions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, `amount` REAL NOT NULL, `currency` TEXT NOT NULL, `paymentChannel` TEXT NOT NULL, `customerName` TEXT, `costOfGoods` REAL, `description` TEXT, `timestamp` INTEGER NOT NULL, `syncStatus` TEXT NOT NULL)")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        v5Helper.writableDatabase.apply {
            execSQL("INSERT INTO customers (name, phone, address, gps_lat, gps_lng, source, status, loyalty_points, is_synced, updated_at) VALUES ('Client Historique', '+243991112233', 'Lumumba', -10.71, 25.46, 'WhatsApp', 'ACTIVE', 5, 1, 1700000000000)")
            execSQL("INSERT INTO transactions (type, amount, currency, paymentChannel, customerName, timestamp, syncStatus) VALUES ('SALE', 200.0, 'USD', 'CASH_USD', 'Client Historique', 1700000000000, 'SYNCED')")
        }
        v5Helper.close()

        val migratedDb = Room.databaseBuilder(context, KasaDatabase::class.java, migrationDbName)
            .addMigrations(*KasaDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val customers = migratedDb.customerDao().observeAll().first()
            assertEquals(1, customers.size)
            assertEquals("Client Historique", customers.first().name)
            assertEquals(200.0, migratedDb.transactionDao().getCashBalanceUSD().first() ?: 0.0, 0.001)

            val shiftId = migratedDb.workShiftDao().insert(
                WorkShiftEntity(
                    dateKey = "2026-12-02",
                    userName = "Agent",
                    role = "collector",
                    checkInMillis = 1_764_000_000_000L
                )
            )
            val recId = migratedDb.cashReconciliationDao().insert(
                CashReconciliationEntity(
                    dateKey = "2026-12-02",
                    userName = "Caissier",
                    expectedUsd = 200.0,
                    actualUsd = 200.0,
                    expectedCdf = 0.0,
                    actualCdf = 0.0,
                    differenceUsd = 0.0,
                    differenceCdf = 0.0,
                    status = "MATCHED",
                    createdAt = 1_764_000_100_000L
                )
            )
            assertTrue(shiftId > 0L)
            assertTrue(recId > 0L)
        } finally {
            migratedDb.close()
            context.deleteDatabase(migrationDbName)
        }
    }
}
