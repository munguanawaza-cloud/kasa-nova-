package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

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
        CashReconciliationEntity::class,
        StockMovementEntity::class,
        InstallmentScheduleEntity::class,
        CurrencyExchangeEntity::class,
        SupplierDebtEntity::class,
        FleetVehicleEntity::class,
        FleetTripEntity::class,
        GpsRoutePointEntity::class,
        CustomerVisitEntity::class,
        InstallmentReminderEntity::class,
        AuditLogEntity::class
    ],
    version = 10,
    exportSchema = true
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
    abstract fun stockMovementDao(): StockMovementDao
    abstract fun installmentScheduleDao(): InstallmentScheduleDao
    abstract fun currencyExchangeDao(): CurrencyExchangeDao
    abstract fun supplierDebtDao(): SupplierDebtDao
    abstract fun vehicleDao(): VehicleDao
    abstract fun fleetTripDao(): FleetTripDao
    abstract fun gpsRoutePointDao(): GpsRoutePointDao
    abstract fun customerVisitDao(): CustomerVisitDao
    abstract fun installmentReminderDao(): InstallmentReminderDao
    abstract fun auditLogDao(): AuditLogDao

    companion object {
        const val DB_NAME = "kasa_nova_offline.db"

        @Volatile
        private var INSTANCE: KasaDatabase? = null

        val MIGRATION_1_2: Migration = nonDestructiveMigration(1, 2)
        val MIGRATION_2_3: Migration = nonDestructiveMigration(2, 3)
        val MIGRATION_3_4: Migration = nonDestructiveMigration(3, 4)
        val MIGRATION_4_5: Migration = nonDestructiveMigration(4, 5)
        val MIGRATION_5_6: Migration = nonDestructiveMigration(5, 6)
        val MIGRATION_6_7: Migration = nonDestructiveMigration(6, 7)
        val MIGRATION_7_8: Migration = nonDestructiveMigration(7, 8)
        val MIGRATION_8_9: Migration = nonDestructiveMigration(8, 9)
        val MIGRATION_9_10: Migration = nonDestructiveMigration(9, 10)

        val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7,
            MIGRATION_7_8,
            MIGRATION_8_9,
            MIGRATION_9_10
        )

        private fun nonDestructiveMigration(startVersion: Int, endVersion: Int): Migration {
            return object : Migration(startVersion, endVersion) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    ensureSchemaPreservingData(db)
                }
            }
        }

        private fun ensureSchemaPreservingData(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `customers` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `phone` TEXT NOT NULL, `address` TEXT NOT NULL, `gps_lat` REAL NOT NULL, `gps_lng` REAL NOT NULL, `source` TEXT NOT NULL, `status` TEXT NOT NULL, `loyalty_points` INTEGER NOT NULL, `zone` TEXT NOT NULL, `notes` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)"
            )
            addMissingColumns(
                db, "customers",
                mapOf(
                    "gps_lat" to "REAL NOT NULL DEFAULT -10.7167",
                    "gps_lng" to "REAL NOT NULL DEFAULT 25.4667",
                    "source" to "TEXT NOT NULL DEFAULT 'WhatsApp'",
                    "status" to "TEXT NOT NULL DEFAULT 'ACTIVE'",
                    "loyalty_points" to "INTEGER NOT NULL DEFAULT 0",
                    "zone" to "TEXT NOT NULL DEFAULT ''",
                    "notes" to "TEXT NOT NULL DEFAULT ''",
                    "created_at" to "INTEGER NOT NULL DEFAULT 0",
                    "is_synced" to "INTEGER NOT NULL DEFAULT 0",
                    "updated_at" to "INTEGER NOT NULL DEFAULT 0",
                    "remote_id" to "TEXT NOT NULL DEFAULT ''"
                )
            )

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `products` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `category` TEXT NOT NULL, `cost_usd` REAL NOT NULL, `cost_cdf` REAL NOT NULL, `price_usd` REAL NOT NULL, `price_cdf` REAL NOT NULL, `stock_quantity` INTEGER NOT NULL, `video_url` TEXT NOT NULL, `sku` TEXT NOT NULL, `installment_price_usd` REAL NOT NULL, `installment_price_cdf` REAL NOT NULL, `min_stock_threshold` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)"
            )
            addMissingColumns(
                db, "products",
                mapOf(
                    "category" to "TEXT NOT NULL DEFAULT 'Cuisine'",
                    "cost_usd" to "REAL NOT NULL DEFAULT 0.0",
                    "cost_cdf" to "REAL NOT NULL DEFAULT 0.0",
                    "price_usd" to "REAL NOT NULL DEFAULT 0.0",
                    "price_cdf" to "REAL NOT NULL DEFAULT 0.0",
                    "stock_quantity" to "INTEGER NOT NULL DEFAULT 0",
                    "video_url" to "TEXT NOT NULL DEFAULT ''",
                    "sku" to "TEXT NOT NULL DEFAULT ''",
                    "installment_price_usd" to "REAL NOT NULL DEFAULT 0.0",
                    "installment_price_cdf" to "REAL NOT NULL DEFAULT 0.0",
                    "min_stock_threshold" to "INTEGER NOT NULL DEFAULT 5",
                    "created_at" to "INTEGER NOT NULL DEFAULT 0",
                    "is_synced" to "INTEGER NOT NULL DEFAULT 0",
                    "updated_at" to "INTEGER NOT NULL DEFAULT 0",
                    "remote_id" to "TEXT NOT NULL DEFAULT ''"
                )
            )

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `sales` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `customer_id` INTEGER NOT NULL, `product_id` INTEGER NOT NULL, `customer_name` TEXT NOT NULL, `product_name` TEXT NOT NULL, `customer_source` TEXT NOT NULL, `type` TEXT NOT NULL, `quantity` INTEGER NOT NULL, `total_price` REAL NOT NULL, `profit_amount` REAL NOT NULL, `currency` TEXT NOT NULL, `paid_amount` REAL NOT NULL, `remaining_amount` REAL NOT NULL, `due_date` INTEGER NOT NULL, `signature_path` TEXT NOT NULL, `is_giveaway_entry` INTEGER NOT NULL, `installment_count` INTEGER NOT NULL, `is_cancelled` INTEGER NOT NULL, `cancellation_reason` TEXT NOT NULL, `cancelled_at` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `day_key` TEXT NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)"
            )
            addMissingColumns(
                db, "sales",
                mapOf(
                    "customer_name" to "TEXT NOT NULL DEFAULT ''",
                    "product_name" to "TEXT NOT NULL DEFAULT ''",
                    "customer_source" to "TEXT NOT NULL DEFAULT 'WhatsApp'",
                    "quantity" to "INTEGER NOT NULL DEFAULT 1",
                    "profit_amount" to "REAL NOT NULL DEFAULT 0.0",
                    "due_date" to "INTEGER NOT NULL DEFAULT 0",
                    "signature_path" to "TEXT NOT NULL DEFAULT ''",
                    "is_giveaway_entry" to "INTEGER NOT NULL DEFAULT 0",
                    "installment_count" to "INTEGER NOT NULL DEFAULT 1",
                    "is_cancelled" to "INTEGER NOT NULL DEFAULT 0",
                    "cancellation_reason" to "TEXT NOT NULL DEFAULT ''",
                    "cancelled_at" to "INTEGER NOT NULL DEFAULT 0",
                    "day_key" to "TEXT NOT NULL DEFAULT ''",
                    "is_synced" to "INTEGER NOT NULL DEFAULT 0",
                    "remote_id" to "TEXT NOT NULL DEFAULT ''"
                )
            )

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `payments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sale_id` INTEGER NOT NULL, `customer_name` TEXT NOT NULL, `amount` REAL NOT NULL, `discount_applied` REAL NOT NULL, `currency` TEXT NOT NULL, `payment_date` INTEGER NOT NULL, `day_key` TEXT NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)"
            )
            addMissingColumns(
                db, "payments",
                mapOf(
                    "customer_name" to "TEXT NOT NULL DEFAULT ''",
                    "discount_applied" to "REAL NOT NULL DEFAULT 0.0",
                    "day_key" to "TEXT NOT NULL DEFAULT ''",
                    "is_synced" to "INTEGER NOT NULL DEFAULT 0",
                    "remote_id" to "TEXT NOT NULL DEFAULT ''"
                )
            )

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `expenses` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `amount` REAL NOT NULL, `currency` TEXT NOT NULL, `expense_date` INTEGER NOT NULL, `day_key` TEXT NOT NULL, `category` TEXT NOT NULL, `responsible_name` TEXT NOT NULL, `note` TEXT NOT NULL, `receipt_uri` TEXT NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)"
            )
            addMissingColumns(
                db, "expenses",
                mapOf(
                    "day_key" to "TEXT NOT NULL DEFAULT ''",
                    "category" to "TEXT NOT NULL DEFAULT 'Autre'",
                    "responsible_name" to "TEXT NOT NULL DEFAULT ''",
                    "note" to "TEXT NOT NULL DEFAULT ''",
                    "receipt_uri" to "TEXT NOT NULL DEFAULT ''",
                    "is_synced" to "INTEGER NOT NULL DEFAULT 0",
                    "remote_id" to "TEXT NOT NULL DEFAULT ''"
                )
            )

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `chat_messages` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remote_id` TEXT NOT NULL, `sender_role` TEXT NOT NULL, `sender_name` TEXT NOT NULL, `text` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL)"
            )
            addMissingColumns(
                db, "chat_messages",
                mapOf(
                    "is_synced" to "INTEGER NOT NULL DEFAULT 0"
                )
            )

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `transactions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, `amount` REAL NOT NULL, `currency` TEXT NOT NULL, `paymentChannel` TEXT NOT NULL, `customerName` TEXT, `costOfGoods` REAL, `description` TEXT, `timestamp` INTEGER NOT NULL, `syncStatus` TEXT NOT NULL)"
            )
            addMissingColumns(
                db, "transactions",
                mapOf(
                    "customerName" to "TEXT",
                    "costOfGoods" to "REAL",
                    "description" to "TEXT",
                    "timestamp" to "INTEGER NOT NULL DEFAULT 0",
                    "syncStatus" to "TEXT NOT NULL DEFAULT 'PENDING'"
                )
            )

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `work_shifts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date_key` TEXT NOT NULL, `user_name` TEXT NOT NULL, `role` TEXT NOT NULL, `check_in_millis` INTEGER NOT NULL, `check_out_millis` INTEGER, `zone` TEXT NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)"
            )
            addMissingColumns(
                db, "work_shifts",
                mapOf(
                    "zone" to "TEXT NOT NULL DEFAULT 'Kolwezi'",
                    "is_synced" to "INTEGER NOT NULL DEFAULT 0",
                    "remote_id" to "TEXT NOT NULL DEFAULT ''"
                )
            )

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `cash_reconciliations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date_key` TEXT NOT NULL, `user_name` TEXT NOT NULL, `expected_usd` REAL NOT NULL, `actual_usd` REAL NOT NULL, `expected_cdf` REAL NOT NULL, `actual_cdf` REAL NOT NULL, `difference_usd` REAL NOT NULL, `difference_cdf` REAL NOT NULL, `status` TEXT NOT NULL, `note` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `is_locked` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)"
            )
            addMissingColumns(
                db, "cash_reconciliations",
                mapOf(
                    "note" to "TEXT NOT NULL DEFAULT ''",
                    "is_locked" to "INTEGER NOT NULL DEFAULT 1",
                    "is_synced" to "INTEGER NOT NULL DEFAULT 0",
                    "remote_id" to "TEXT NOT NULL DEFAULT ''"
                )
            )

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `stock_movements` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `product_id` INTEGER NOT NULL, `product_name` TEXT NOT NULL, `delta` INTEGER NOT NULL, `quantity_before` INTEGER NOT NULL, `quantity_after` INTEGER NOT NULL, `reason` TEXT NOT NULL, `note` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)"
            )
            addMissingColumns(
                db, "stock_movements",
                mapOf("remote_id" to "TEXT NOT NULL DEFAULT ''")
            )

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `installment_schedules` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sale_id` INTEGER NOT NULL, `customer_id` INTEGER NOT NULL, `invoice_number` TEXT NOT NULL, `installment_number` INTEGER NOT NULL, `due_date` INTEGER NOT NULL, `original_due_date` INTEGER NOT NULL, `amount_due` REAL NOT NULL, `amount_paid` REAL NOT NULL, `currency` TEXT NOT NULL, `status` TEXT NOT NULL, `paid_at` INTEGER NOT NULL, `reschedule_reason` TEXT NOT NULL, `rescheduled_by` TEXT NOT NULL, `updated_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)"
            )
            addMissingColumns(
                db, "installment_schedules",
                mapOf(
                    "customer_id" to "INTEGER NOT NULL DEFAULT 0",
                    "invoice_number" to "TEXT NOT NULL DEFAULT ''",
                    "original_due_date" to "INTEGER NOT NULL DEFAULT 0",
                    "reschedule_reason" to "TEXT NOT NULL DEFAULT ''",
                    "rescheduled_by" to "TEXT NOT NULL DEFAULT ''",
                    "updated_at" to "INTEGER NOT NULL DEFAULT 0",
                    "remote_id" to "TEXT NOT NULL DEFAULT ''"
                )
            )
            db.execSQL("UPDATE installment_schedules SET original_due_date = due_date WHERE original_due_date = 0")
            db.execSQL("UPDATE installment_schedules SET invoice_number = '#KN-' || sale_id WHERE invoice_number = '' AND sale_id > 0")
            db.execSQL("UPDATE installment_schedules SET customer_id = COALESCE((SELECT s.customer_id FROM sales s WHERE s.id = installment_schedules.sale_id LIMIT 1), 0) WHERE customer_id = 0")
            db.execSQL("UPDATE installment_schedules SET status = 'PARTIALLY_PAID' WHERE status = 'PARTIAL'")
            db.execSQL("UPDATE installment_schedules SET status = 'UPCOMING' WHERE status = 'PENDING'")

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `currency_exchanges` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `from_currency` TEXT NOT NULL, `from_amount` REAL NOT NULL, `rate` REAL NOT NULL, `to_currency` TEXT NOT NULL, `to_amount` REAL NOT NULL, `actor_name` TEXT NOT NULL, `note` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `day_key` TEXT NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)"
            )
            addMissingColumns(
                db, "currency_exchanges",
                mapOf("remote_id" to "TEXT NOT NULL DEFAULT ''")
            )

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `supplier_debts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remote_id` TEXT NOT NULL, `supplier_name` TEXT NOT NULL, `phone` TEXT NOT NULL, `description` TEXT NOT NULL, `currency` TEXT NOT NULL, `total_amount` REAL NOT NULL, `paid_amount` REAL NOT NULL, `remaining_amount` REAL NOT NULL, `due_date` INTEGER NOT NULL, `status` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL)"
            )
            addMissingColumns(
                db, "supplier_debts",
                mapOf(
                    "remote_id" to "TEXT NOT NULL DEFAULT ''",
                    "phone" to "TEXT NOT NULL DEFAULT ''",
                    "description" to "TEXT NOT NULL DEFAULT ''",
                    "paid_amount" to "REAL NOT NULL DEFAULT 0.0",
                    "due_date" to "INTEGER NOT NULL DEFAULT 0",
                    "status" to "TEXT NOT NULL DEFAULT 'ACTIVE'",
                    "is_synced" to "INTEGER NOT NULL DEFAULT 0"
                )
            )

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `vehicles` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remote_id` TEXT NOT NULL, `name` TEXT NOT NULL, `plate_number` TEXT NOT NULL, `driver_uid` TEXT NOT NULL, `driver_name` TEXT NOT NULL, `status` TEXT NOT NULL, `last_lat` REAL NOT NULL, `last_lng` REAL NOT NULL, `speed_kmh` REAL NOT NULL, `last_updated_millis` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL)"
            )
            addMissingColumns(
                db, "vehicles",
                mapOf(
                    "remote_id" to "TEXT NOT NULL DEFAULT ''",
                    "plate_number" to "TEXT NOT NULL DEFAULT ''",
                    "driver_uid" to "TEXT NOT NULL DEFAULT ''",
                    "driver_name" to "TEXT NOT NULL DEFAULT ''",
                    "status" to "TEXT NOT NULL DEFAULT 'IDLE'",
                    "last_lat" to "REAL NOT NULL DEFAULT -10.7167",
                    "last_lng" to "REAL NOT NULL DEFAULT 25.4667",
                    "speed_kmh" to "REAL NOT NULL DEFAULT 0.0",
                    "last_updated_millis" to "INTEGER NOT NULL DEFAULT 0",
                    "is_synced" to "INTEGER NOT NULL DEFAULT 0",
                    "updated_at" to "INTEGER NOT NULL DEFAULT 0"
                )
            )

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `fleet_trips` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remote_id` TEXT NOT NULL, `user_id` TEXT NOT NULL, `user_name` TEXT NOT NULL, `vehicle_id` INTEGER NOT NULL, `vehicle_name` TEXT NOT NULL, `day_key` TEXT NOT NULL, `start_millis` INTEGER NOT NULL, `end_millis` INTEGER, `status` TEXT NOT NULL, `total_distance_km` REAL NOT NULL, `route_point_count` INTEGER NOT NULL, `visit_count` INTEGER NOT NULL, `consent_accepted_at_millis` INTEGER NOT NULL, `start_lat` REAL NOT NULL, `start_lng` REAL NOT NULL, `last_lat` REAL NOT NULL, `last_lng` REAL NOT NULL, `is_synced` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL)"
            )
            addMissingColumns(
                db, "fleet_trips",
                mapOf(
                    "remote_id" to "TEXT NOT NULL DEFAULT ''",
                    "user_id" to "TEXT NOT NULL DEFAULT ''",
                    "user_name" to "TEXT NOT NULL DEFAULT ''",
                    "vehicle_id" to "INTEGER NOT NULL DEFAULT 0",
                    "vehicle_name" to "TEXT NOT NULL DEFAULT ''",
                    "end_millis" to "INTEGER",
                    "status" to "TEXT NOT NULL DEFAULT 'ACTIVE'",
                    "total_distance_km" to "REAL NOT NULL DEFAULT 0.0",
                    "route_point_count" to "INTEGER NOT NULL DEFAULT 0",
                    "visit_count" to "INTEGER NOT NULL DEFAULT 0",
                    "consent_accepted_at_millis" to "INTEGER NOT NULL DEFAULT 0",
                    "start_lat" to "REAL NOT NULL DEFAULT 0.0",
                    "start_lng" to "REAL NOT NULL DEFAULT 0.0",
                    "last_lat" to "REAL NOT NULL DEFAULT 0.0",
                    "last_lng" to "REAL NOT NULL DEFAULT 0.0",
                    "is_synced" to "INTEGER NOT NULL DEFAULT 0",
                    "updated_at" to "INTEGER NOT NULL DEFAULT 0"
                )
            )

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `gps_route_points` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remote_id` TEXT NOT NULL, `trip_id` INTEGER NOT NULL, `trip_remote_id` TEXT NOT NULL, `user_id` TEXT NOT NULL, `lat` REAL NOT NULL, `lng` REAL NOT NULL, `accuracy_meters` REAL NOT NULL, `speed_mps` REAL NOT NULL, `bearing` REAL NOT NULL, `segment_distance_km` REAL NOT NULL, `recorded_at_millis` INTEGER NOT NULL, `day_key` TEXT NOT NULL, `is_synced` INTEGER NOT NULL)"
            )
            addMissingColumns(
                db, "gps_route_points",
                mapOf(
                    "remote_id" to "TEXT NOT NULL DEFAULT ''",
                    "trip_remote_id" to "TEXT NOT NULL DEFAULT ''",
                    "user_id" to "TEXT NOT NULL DEFAULT ''",
                    "accuracy_meters" to "REAL NOT NULL DEFAULT 0.0",
                    "speed_mps" to "REAL NOT NULL DEFAULT 0.0",
                    "bearing" to "REAL NOT NULL DEFAULT 0.0",
                    "segment_distance_km" to "REAL NOT NULL DEFAULT 0.0",
                    "is_synced" to "INTEGER NOT NULL DEFAULT 0"
                )
            )

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `customer_visits` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remote_id` TEXT NOT NULL, `trip_id` INTEGER NOT NULL, `user_id` TEXT NOT NULL, `user_name` TEXT NOT NULL, `customer_id` INTEGER NOT NULL, `customer_remote_id` TEXT NOT NULL, `customer_name` TEXT NOT NULL, `customer_zone` TEXT NOT NULL, `check_in_lat` REAL NOT NULL, `check_in_lng` REAL NOT NULL, `check_out_lat` REAL, `check_out_lng` REAL, `arrival_millis` INTEGER NOT NULL, `departure_millis` INTEGER, `distance_from_customer_meters` REAL NOT NULL, `outcome` TEXT NOT NULL, `note` TEXT NOT NULL, `day_key` TEXT NOT NULL, `is_synced` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL)"
            )
            addMissingColumns(
                db, "customer_visits",
                mapOf(
                    "remote_id" to "TEXT NOT NULL DEFAULT ''",
                    "trip_id" to "INTEGER NOT NULL DEFAULT 0",
                    "user_id" to "TEXT NOT NULL DEFAULT ''",
                    "user_name" to "TEXT NOT NULL DEFAULT ''",
                    "customer_remote_id" to "TEXT NOT NULL DEFAULT ''",
                    "customer_zone" to "TEXT NOT NULL DEFAULT ''",
                    "check_out_lat" to "REAL",
                    "check_out_lng" to "REAL",
                    "departure_millis" to "INTEGER",
                    "distance_from_customer_meters" to "REAL NOT NULL DEFAULT 0.0",
                    "outcome" to "TEXT NOT NULL DEFAULT 'IN_PROGRESS'",
                    "note" to "TEXT NOT NULL DEFAULT ''",
                    "is_synced" to "INTEGER NOT NULL DEFAULT 0",
                    "updated_at" to "INTEGER NOT NULL DEFAULT 0"
                )
            )

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `installment_reminders` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remote_id` TEXT NOT NULL, `dedup_key` TEXT NOT NULL, `sale_id` INTEGER NOT NULL, `invoice_number` TEXT NOT NULL, `schedule_id` INTEGER NOT NULL, `installment_number` INTEGER NOT NULL, `customer_id` INTEGER NOT NULL, `customer_name` TEXT NOT NULL, `customer_phone` TEXT NOT NULL, `currency` TEXT NOT NULL, `installment_amount` REAL NOT NULL, `remaining_balance` REAL NOT NULL, `due_date` INTEGER NOT NULL, `trigger_type` TEXT NOT NULL, `message_fr` TEXT NOT NULL, `channel_mode` TEXT NOT NULL, `status` TEXT NOT NULL, `provider_message_id` TEXT NOT NULL, `failure_reason` TEXT NOT NULL, `scheduled_day_key` TEXT NOT NULL, `sent_at_millis` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL)"
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_installment_reminders_dedup_key` ON `installment_reminders` (`dedup_key`)"
            )

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `audit_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remote_id` TEXT NOT NULL, `actor_uid` TEXT NOT NULL, `actor_name` TEXT NOT NULL, `actor_role` TEXT NOT NULL, `action` TEXT NOT NULL, `target_table` TEXT NOT NULL, `target_id` TEXT NOT NULL, `operation_id` TEXT NOT NULL, `previous_value` TEXT NOT NULL, `new_value` TEXT NOT NULL, `reason` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL)"
            )

            // High-Performance Query Indices (Non-Destructive & Idempotent)
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_sales_customer_id` ON `sales` (`customer_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_sales_day_key` ON `sales` (`day_key`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_sales_is_synced` ON `sales` (`is_synced`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_payments_sale_id` ON `payments` (`sale_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_payments_day_key` ON `payments` (`day_key`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_payments_is_synced` ON `payments` (`is_synced`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_installment_schedules_sale_id` ON `installment_schedules` (`sale_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_installment_schedules_customer_id` ON `installment_schedules` (`customer_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_installment_schedules_due_date` ON `installment_schedules` (`due_date`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_installment_schedules_status` ON `installment_schedules` (`status`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_installment_schedules_is_synced` ON `installment_schedules` (`is_synced`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_expenses_day_key` ON `expenses` (`day_key`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_expenses_is_synced` ON `expenses` (`is_synced`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_customers_is_synced` ON `customers` (`is_synced`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_customers_phone` ON `customers` (`phone`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_products_is_synced` ON `products` (`is_synced`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_products_category` ON `products` (`category`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_stock_movements_product_id` ON `stock_movements` (`product_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_supplier_debts_status` ON `supplier_debts` (`status`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_supplier_debts_is_synced` ON `supplier_debts` (`is_synced`)")
        }

        private fun addMissingColumns(
            db: SupportSQLiteDatabase,
            tableName: String,
            expectedColumns: Map<String, String>
        ) {
            val existingColumns = mutableSetOf<String>()
            db.query("PRAGMA table_info(`$tableName`)").use { cursor ->
                val nameIndex = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) {
                    if (nameIndex >= 0) {
                        existingColumns.add(cursor.getString(nameIndex))
                    }
                }
            }
            for ((columnName, definition) in expectedColumns) {
                if (!existingColumns.contains(columnName)) {
                    db.execSQL("ALTER TABLE `$tableName` ADD COLUMN `$columnName` $definition")
                }
            }
        }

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

            val schemaCallback = object : RoomDatabase.Callback() {
                override fun onOpen(db: SupportSQLiteDatabase) {
                    super.onOpen(db)
                    ensureSchemaPreservingData(db)
                }
            }

            return builder
                .addCallback(schemaCallback)
                .addMigrations(*ALL_MIGRATIONS)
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
