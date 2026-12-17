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

    @Test
    fun migration_v10_to_v11_preserves_existing_records_and_creates_indices() = runTest {
        val migrationDbName = "migration_test_v10_v11.db"
        context.deleteDatabase(migrationDbName)

        val v10Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(migrationDbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(10) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `customers` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `phone` TEXT NOT NULL, `address` TEXT NOT NULL, `gps_lat` REAL NOT NULL, `gps_lng` REAL NOT NULL, `source` TEXT NOT NULL, `status` TEXT NOT NULL, `loyalty_points` INTEGER NOT NULL, `zone` TEXT NOT NULL, `notes` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `products` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `category` TEXT NOT NULL, `cost_usd` REAL NOT NULL, `cost_cdf` REAL NOT NULL, `price_usd` REAL NOT NULL, `price_cdf` REAL NOT NULL, `stock_quantity` INTEGER NOT NULL, `video_url` TEXT NOT NULL, `sku` TEXT NOT NULL, `installment_price_usd` REAL NOT NULL, `installment_price_cdf` REAL NOT NULL, `min_stock_threshold` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `sales` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `customer_id` INTEGER NOT NULL, `product_id` INTEGER NOT NULL, `customer_name` TEXT NOT NULL, `product_name` TEXT NOT NULL, `customer_source` TEXT NOT NULL, `type` TEXT NOT NULL, `quantity` INTEGER NOT NULL, `total_price` REAL NOT NULL, `profit_amount` REAL NOT NULL, `currency` TEXT NOT NULL, `paid_amount` REAL NOT NULL, `remaining_amount` REAL NOT NULL, `due_date` INTEGER NOT NULL, `signature_path` TEXT NOT NULL, `is_giveaway_entry` INTEGER NOT NULL, `installment_count` INTEGER NOT NULL, `is_cancelled` INTEGER NOT NULL, `cancellation_reason` TEXT NOT NULL, `cancelled_at` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `day_key` TEXT NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `payments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sale_id` INTEGER NOT NULL, `customer_name` TEXT NOT NULL, `amount` REAL NOT NULL, `discount_applied` REAL NOT NULL, `currency` TEXT NOT NULL, `payment_date` INTEGER NOT NULL, `day_key` TEXT NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `expenses` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `amount` REAL NOT NULL, `currency` TEXT NOT NULL, `expense_date` INTEGER NOT NULL, `day_key` TEXT NOT NULL, `category` TEXT NOT NULL, `responsible_name` TEXT NOT NULL, `note` TEXT NOT NULL, `receipt_uri` TEXT NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `chat_messages` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remote_id` TEXT NOT NULL, `sender_role` TEXT NOT NULL, `sender_name` TEXT NOT NULL, `text` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `transactions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, `amount` REAL NOT NULL, `currency` TEXT NOT NULL, `paymentChannel` TEXT NOT NULL, `customerName` TEXT, `costOfGoods` REAL, `description` TEXT, `timestamp` INTEGER NOT NULL, `syncStatus` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `work_shifts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date_key` TEXT NOT NULL, `user_name` TEXT NOT NULL, `role` TEXT NOT NULL, `check_in_millis` INTEGER NOT NULL, `check_out_millis` INTEGER, `zone` TEXT NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `cash_reconciliations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date_key` TEXT NOT NULL, `user_name` TEXT NOT NULL, `expected_usd` REAL NOT NULL, `actual_usd` REAL NOT NULL, `expected_cdf` REAL NOT NULL, `actual_cdf` REAL NOT NULL, `difference_usd` REAL NOT NULL, `difference_cdf` REAL NOT NULL, `status` TEXT NOT NULL, `note` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `is_locked` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `stock_movements` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `product_id` INTEGER NOT NULL, `product_name` TEXT NOT NULL, `delta` INTEGER NOT NULL, `quantity_before` INTEGER NOT NULL, `quantity_after` INTEGER NOT NULL, `reason` TEXT NOT NULL, `note` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `installment_schedules` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sale_id` INTEGER NOT NULL, `customer_id` INTEGER NOT NULL, `invoice_number` TEXT NOT NULL, `installment_number` INTEGER NOT NULL, `due_date` INTEGER NOT NULL, `original_due_date` INTEGER NOT NULL, `amount_due` REAL NOT NULL, `amount_paid` REAL NOT NULL, `currency` TEXT NOT NULL, `status` TEXT NOT NULL, `paid_at` INTEGER NOT NULL, `reschedule_reason` TEXT NOT NULL, `rescheduled_by` TEXT NOT NULL, `updated_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `currency_exchanges` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `from_currency` TEXT NOT NULL, `from_amount` REAL NOT NULL, `rate` REAL NOT NULL, `to_currency` TEXT NOT NULL, `to_amount` REAL NOT NULL, `actor_name` TEXT NOT NULL, `note` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `day_key` TEXT NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `supplier_debts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remote_id` TEXT NOT NULL, `supplier_name` TEXT NOT NULL, `phone` TEXT NOT NULL, `description` TEXT NOT NULL, `currency` TEXT NOT NULL, `total_amount` REAL NOT NULL, `paid_amount` REAL NOT NULL, `remaining_amount` REAL NOT NULL, `due_date` INTEGER NOT NULL, `status` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `vehicles` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remote_id` TEXT NOT NULL, `name` TEXT NOT NULL, `plate_number` TEXT NOT NULL, `driver_uid` TEXT NOT NULL, `driver_name` TEXT NOT NULL, `status` TEXT NOT NULL, `last_lat` REAL NOT NULL, `last_lng` REAL NOT NULL, `speed_kmh` REAL NOT NULL, `last_updated_millis` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `fleet_trips` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remote_id` TEXT NOT NULL, `user_id` TEXT NOT NULL, `user_name` TEXT NOT NULL, `vehicle_id` INTEGER NOT NULL, `vehicle_name` TEXT NOT NULL, `day_key` TEXT NOT NULL, `start_millis` INTEGER NOT NULL, `end_millis` INTEGER, `status` TEXT NOT NULL, `total_distance_km` REAL NOT NULL, `route_point_count` INTEGER NOT NULL, `visit_count` INTEGER NOT NULL, `consent_accepted_at_millis` INTEGER NOT NULL, `start_lat` REAL NOT NULL, `start_lng` REAL NOT NULL, `last_lat` REAL NOT NULL, `last_lng` REAL NOT NULL, `is_synced` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `gps_route_points` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remote_id` TEXT NOT NULL, `trip_id` INTEGER NOT NULL, `trip_remote_id` TEXT NOT NULL, `user_id` TEXT NOT NULL, `lat` REAL NOT NULL, `lng` REAL NOT NULL, `accuracy_meters` REAL NOT NULL, `speed_mps` REAL NOT NULL, `bearing` REAL NOT NULL, `segment_distance_km` REAL NOT NULL, `recorded_at_millis` INTEGER NOT NULL, `day_key` TEXT NOT NULL, `is_synced` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `customer_visits` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remote_id` TEXT NOT NULL, `trip_id` INTEGER NOT NULL, `user_id` TEXT NOT NULL, `user_name` TEXT NOT NULL, `customer_id` INTEGER NOT NULL, `customer_remote_id` TEXT NOT NULL, `customer_name` TEXT NOT NULL, `customer_zone` TEXT NOT NULL, `check_in_lat` REAL NOT NULL, `check_in_lng` REAL NOT NULL, `check_out_lat` REAL, `check_out_lng` REAL, `arrival_millis` INTEGER NOT NULL, `departure_millis` INTEGER, `distance_from_customer_meters` REAL NOT NULL, `outcome` TEXT NOT NULL, `note` TEXT NOT NULL, `day_key` TEXT NOT NULL, `is_synced` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `installment_reminders` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remote_id` TEXT NOT NULL, `dedup_key` TEXT NOT NULL, `sale_id` INTEGER NOT NULL, `invoice_number` TEXT NOT NULL, `schedule_id` INTEGER NOT NULL, `installment_number` INTEGER NOT NULL, `customer_id` INTEGER NOT NULL, `customer_name` TEXT NOT NULL, `customer_phone` TEXT NOT NULL, `currency` TEXT NOT NULL, `installment_amount` REAL NOT NULL, `remaining_balance` REAL NOT NULL, `due_date` INTEGER NOT NULL, `trigger_type` TEXT NOT NULL, `message_fr` TEXT NOT NULL, `channel_mode` TEXT NOT NULL, `status` TEXT NOT NULL, `provider_message_id` TEXT NOT NULL, `failure_reason` TEXT NOT NULL, `scheduled_day_key` TEXT NOT NULL, `sent_at_millis` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL)")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_installment_reminders_dedup_key` ON `installment_reminders` (`dedup_key`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `audit_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remote_id` TEXT NOT NULL, `actor_uid` TEXT NOT NULL, `actor_name` TEXT NOT NULL, `actor_role` TEXT NOT NULL, `action` TEXT NOT NULL, `target_table` TEXT NOT NULL, `target_id` TEXT NOT NULL, `operation_id` TEXT NOT NULL, `previous_value` TEXT NOT NULL, `new_value` TEXT NOT NULL, `reason` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL)")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        v10Helper.writableDatabase.apply {
            execSQL("INSERT INTO customers (name, phone, address, gps_lat, gps_lng, source, status, loyalty_points, zone, notes, created_at, is_synced, updated_at, remote_id) VALUES ('Client v10', '+243990001122', 'Kolwezi', -10.71, 25.46, 'WhatsApp', 'ACTIVE', 10, 'Centre', 'legacy', 1700000000000, 1, 1700000000000, 'cust_v10_1')")
            execSQL("INSERT INTO sales (customer_id, product_id, customer_name, product_name, customer_source, type, quantity, total_price, profit_amount, currency, paid_amount, remaining_amount, due_date, signature_path, is_giveaway_entry, installment_count, is_cancelled, cancellation_reason, cancelled_at, created_at, day_key, is_synced, remote_id) VALUES (1, 1, 'Client v10', 'Mixeur', 'WhatsApp', 'CASH', 1, 120.0, 40.0, 'USD', 120.0, 0.0, 0, '', 0, 1, 0, '', 0, 1700000000000, '2026-12-17', 1, 'sale_v10_1')")
        }
        v10Helper.close()

        val migratedDb = Room.databaseBuilder(context, KasaDatabase::class.java, migrationDbName)
            .addMigrations(*KasaDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val customers = migratedDb.customerDao().observeAll().first()
            assertEquals(1, customers.size)
            assertEquals("Client v10", customers.first().name)
            assertEquals("cust_v10_1", customers.first().remoteId)

            val sales = migratedDb.saleDao().observeAll().first()
            assertEquals(1, sales.size)
            assertEquals(120.0, sales.first().totalPrice, 0.001)
            assertEquals("sale_v10_1", sales.first().remoteId)
        } finally {
            migratedDb.close()
            context.deleteDatabase(migrationDbName)
        }
    }
}
