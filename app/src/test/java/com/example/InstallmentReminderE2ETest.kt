package com.example

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.example.data.KasaOfflineRepository
import com.example.data.local.CurrencyCode
import com.example.data.local.CustomerEntity
import com.example.data.local.CustomerStatus
import com.example.data.local.InstallmentScheduleEntity
import com.example.data.local.InstallmentScheduleStatus
import com.example.data.local.KasaDatabase
import com.example.data.local.ProductCategory
import com.example.data.local.ProductEntity
import com.example.data.local.ReminderChannelMode
import com.example.data.local.ReminderDispatchStatus
import com.example.data.local.ReminderTriggerType
import com.example.data.local.SaleEntity
import com.example.data.local.SaleType
import com.example.data.sync.FirebaseSyncManager
import com.example.domain.InstallmentEngine
import com.example.domain.WhatsAppApiStatus
import com.example.domain.WhatsAppDispatchResult
import com.example.domain.WhatsAppGateway
import com.example.domain.WhatsAppReminderEngine
import com.example.reminders.InstallmentReminderWorker
import com.example.utils.TimeUtils
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class InstallmentReminderE2ETest {

    private lateinit var context: Context
    private lateinit var db: KasaDatabase

    private class FakeWhatsAppGateway(
        var status: WhatsAppApiStatus,
        var sendHandler: (String, String, String, Map<String, String>) -> WhatsAppDispatchResult =
            { _, _, _, _ -> WhatsAppDispatchResult.Failure("Not configured", incompleteIntegration = true) }
    ) : WhatsAppGateway {
        var sentCalls = 0
        override suspend fun verifyIntegrationStatus(): WhatsAppApiStatus = status
        override suspend fun sendTemplateOrTextMessage(
            phoneDigits: String,
            templateName: String,
            messageFr: String,
            metadata: Map<String, String>
        ): WhatsAppDispatchResult {
            sentCalls++
            return sendHandler(phoneDigits, templateName, messageFr, metadata)
        }
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Application>()
        KasaDatabase.resetForTest()
        db = KasaDatabase.getInstance(context)
    }

    @After
    fun tearDown() {
        KasaDatabase.resetForTest()
    }

    private fun newRepo(gateway: WhatsAppGateway? = null): KasaOfflineRepository =
        KasaOfflineRepository(db, FirebaseSyncManager(context, db), gateway)

    private suspend fun seedCustomer(
        name: String = "Maman Chantal",
        phone: String = "0991234567"
    ): CustomerEntity {
        val repo = newRepo()
        val id = repo.saveCustomer(
            CustomerEntity(
                name = name,
                phone = phone,
                address = "Quartier Joli Site, Kolwezi",
                source = "WhatsApp",
                status = CustomerStatus.ACTIVE,
                zone = "Joli Site"
            )
        )
        return db.customerDao().getById(id)!!
    }

    private suspend fun seedProduct(
        name: String = "Réfrigérateur Kasa 250L",
        priceUsd: Double = 300.0,
        costUsd: Double = 200.0,
        priceCdf: Double = 840000.0,
        costCdf: Double = 560000.0,
        stock: Int = 10
    ): ProductEntity {
        val repo = newRepo()
        val id = repo.saveProduct(
            ProductEntity(
                name = name,
                category = ProductCategory.MAISON,
                costUsd = costUsd,
                costCdf = costCdf,
                priceUsd = priceUsd,
                priceCdf = priceCdf,
                installmentPriceUsd = priceUsd * 1.15,
                installmentPriceCdf = priceCdf * 1.15,
                stockQuantity = stock
            )
        )
        return db.productDao().getById(id)!!
    }

    @Test
    fun migration_v9_to_v10_preservesData_backfillsInvoiceAndOriginalDueDate_andMigratesLegacyStatuses() = runTest {
        val dbName = "migration_test_v9_v10_kasa.db"
        context.deleteDatabase(dbName)

        val v9Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(9) {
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
                        db.execSQL("CREATE TABLE IF NOT EXISTS `installment_schedules` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sale_id` INTEGER NOT NULL, `installment_number` INTEGER NOT NULL, `due_date` INTEGER NOT NULL, `amount_due` REAL NOT NULL, `amount_paid` REAL NOT NULL, `currency` TEXT NOT NULL, `status` TEXT NOT NULL, `paid_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `currency_exchanges` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `from_currency` TEXT NOT NULL, `from_amount` REAL NOT NULL, `rate` REAL NOT NULL, `to_currency` TEXT NOT NULL, `to_amount` REAL NOT NULL, `actor_name` TEXT NOT NULL, `note` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `day_key` TEXT NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `supplier_debts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remote_id` TEXT NOT NULL, `supplier_name` TEXT NOT NULL, `phone` TEXT NOT NULL, `description` TEXT NOT NULL, `currency` TEXT NOT NULL, `total_amount` REAL NOT NULL, `paid_amount` REAL NOT NULL, `remaining_amount` REAL NOT NULL, `due_date` INTEGER NOT NULL, `status` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `vehicles` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remote_id` TEXT NOT NULL, `name` TEXT NOT NULL, `plate_number` TEXT NOT NULL, `driver_uid` TEXT NOT NULL, `driver_name` TEXT NOT NULL, `status` TEXT NOT NULL, `last_lat` REAL NOT NULL, `last_lng` REAL NOT NULL, `speed_kmh` REAL NOT NULL, `last_updated_millis` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `fleet_trips` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remote_id` TEXT NOT NULL, `user_id` TEXT NOT NULL, `user_name` TEXT NOT NULL, `vehicle_id` INTEGER NOT NULL, `vehicle_name` TEXT NOT NULL, `day_key` TEXT NOT NULL, `start_millis` INTEGER NOT NULL, `end_millis` INTEGER, `status` TEXT NOT NULL, `total_distance_km` REAL NOT NULL, `route_point_count` INTEGER NOT NULL, `visit_count` INTEGER NOT NULL, `consent_accepted_at_millis` INTEGER NOT NULL, `start_lat` REAL NOT NULL, `start_lng` REAL NOT NULL, `last_lat` REAL NOT NULL, `last_lng` REAL NOT NULL, `is_synced` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `gps_route_points` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remote_id` TEXT NOT NULL, `trip_id` INTEGER NOT NULL, `trip_remote_id` TEXT NOT NULL, `user_id` TEXT NOT NULL, `lat` REAL NOT NULL, `lng` REAL NOT NULL, `accuracy_meters` REAL NOT NULL, `speed_mps` REAL NOT NULL, `bearing` REAL NOT NULL, `segment_distance_km` REAL NOT NULL, `recorded_at_millis` INTEGER NOT NULL, `day_key` TEXT NOT NULL, `is_synced` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `customer_visits` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remote_id` TEXT NOT NULL, `trip_id` INTEGER NOT NULL, `user_id` TEXT NOT NULL, `user_name` TEXT NOT NULL, `customer_id` INTEGER NOT NULL, `customer_remote_id` TEXT NOT NULL, `customer_name` TEXT NOT NULL, `customer_zone` TEXT NOT NULL, `check_in_lat` REAL NOT NULL, `check_in_lng` REAL NOT NULL, `check_out_lat` REAL, `check_out_lng` REAL, `arrival_millis` INTEGER NOT NULL, `departure_millis` INTEGER, `distance_from_customer_meters` REAL NOT NULL, `outcome` TEXT NOT NULL, `note` TEXT NOT NULL, `day_key` TEXT NOT NULL, `is_synced` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL)")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )

        val due1 = 1740000000000L
        val due2 = 1742592000000L
        v9Helper.writableDatabase.apply {
            execSQL("INSERT INTO customers (id, name, phone, address, gps_lat, gps_lng, source, status, loyalty_points, zone, notes, created_at, is_synced, updated_at, remote_id) VALUES (5, 'Papa Kabongo', '+243812223344', 'Manika', -10.72, 25.47, 'Terrain', 'ACTIVE', 10, 'Manika', '', 1730000000000, 1, 1730000000000, 'cust_5')")
            execSQL("INSERT INTO products (id, name, category, cost_usd, cost_cdf, price_usd, price_cdf, stock_quantity, video_url, sku, installment_price_usd, installment_price_cdf, min_stock_threshold, created_at, is_synced, updated_at, remote_id) VALUES (9, 'TV 43p', 'Électronique', 180.0, 504000.0, 260.0, 728000.0, 4, '', 'TV43', 300.0, 840000.0, 2, 1730000000000, 1, 1730000000000, 'prod_9')")
            execSQL("INSERT INTO sales (id, customer_id, product_id, customer_name, product_name, customer_source, type, quantity, total_price, profit_amount, currency, paid_amount, remaining_amount, due_date, signature_path, is_giveaway_entry, installment_count, is_cancelled, cancellation_reason, cancelled_at, created_at, day_key, is_synced, remote_id) VALUES (77, 5, 9, 'Papa Kabongo', 'TV 43p', 'Terrain', 'INSTALLMENT', 1, 300.0, 120.0, 'USD', 100.0, 200.0, $due2, '', 0, 2, 0, '', 0, 1730000000000, '2026-12-01', 1, 'sale_77')")
            execSQL("INSERT INTO installment_schedules (id, sale_id, installment_number, due_date, amount_due, amount_paid, currency, status, paid_at, is_synced, remote_id) VALUES (1, 77, 1, $due1, 100.0, 40.0, 'USD', 'PARTIAL', 1735000000000, 1, 'sch_1')")
            execSQL("INSERT INTO installment_schedules (id, sale_id, installment_number, due_date, amount_due, amount_paid, currency, status, paid_at, is_synced, remote_id) VALUES (2, 77, 2, $due2, 100.0, 0.0, 'USD', 'PENDING', 0, 1, 'sch_2')")
        }
        v9Helper.close()

        val migrated = Room.databaseBuilder(context, KasaDatabase::class.java, dbName)
            .addMigrations(*KasaDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val schedules = migrated.installmentScheduleDao().getForSale(77L)
            assertEquals(2, schedules.size)
            assertEquals(5L, schedules[0].customerId)
            assertEquals("#KN-77", schedules[0].invoiceNumber)
            assertEquals(due1, schedules[0].originalDueDate)
            assertEquals(InstallmentScheduleStatus.PARTIALLY_PAID, schedules[0].status)
            assertEquals(InstallmentScheduleStatus.UPCOMING, schedules[1].status)
            assertEquals(due2, schedules[1].originalDueDate)

            // Verify installment_reminders and audit_logs tables exist with working DAOs
            assertTrue(migrated.installmentReminderDao().getAllNow().isEmpty())
            assertTrue(migrated.auditLogDao().getAllNow().isEmpty())
        } finally {
            migrated.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun orphanSchedules_withoutLinkedInvoiceOrCustomer_areStrictlyForbidden() = runTest {
        val cust = seedCustomer()
        val prod = seedProduct()
        val repo = newRepo()

        // Attempt standalone schedule via repository guard
        val resNoSale = repo.createInstallmentScheduleStandaloneGuarded(
            saleId = 0L,
            customerId = cust.id,
            amountDue = 50.0,
            dueDateMillis = TimeUtils.nowMillis() + 5 * TimeUtils.MILLIS_PER_DAY,
            currency = CurrencyCode.USD
        )
        assertTrue(resNoSale.isFailure)

        // Attempt atomic sale insert with customerId = 0L
        var atomicFailed = false
        try {
            db.saleDao().recordSaleFullAtomic(
                sale = SaleEntity(
                    customerId = 0L,
                    productId = prod.id,
                    customerName = "Orphelin",
                    productName = prod.name,
                    customerSource = "Terrain",
                    type = SaleType.INSTALLMENT,
                    quantity = 1,
                    totalPrice = 345.0,
                    profitAmount = 145.0,
                    currency = CurrencyCode.USD,
                    paidAmount = 45.0,
                    remainingAmount = 300.0,
                    dueDate = TimeUtils.nowMillis() + 30 * TimeUtils.MILLIS_PER_DAY,
                    signaturePath = "",
                    isGiveawayEntry = false,
                    installmentCount = 3,
                    createdAt = TimeUtils.nowMillis(),
                    dayKey = TimeUtils.todayKey()
                ),
                productDao = db.productDao(),
                paymentDao = db.paymentDao(),
                customerDao = db.customerDao(),
                stockMovementDao = db.stockMovementDao(),
                scheduleDao = db.installmentScheduleDao(),
                transactionDao = db.transactionDao(),
                loyaltyPointsAwarded = 0,
                dayKey = TimeUtils.todayKey(),
                schedules = emptyList()
            )
        } catch (e: IllegalArgumentException) {
            atomicFailed = true
        }
        assertTrue("DAO must reject sale without linked customerId > 0", atomicFailed)
    }

    @Test
    fun invoiceLinkedInstallmentGeneration_worksInBothUsdAndCdf_andSumsToRemaining() = runTest {
        val cust = seedCustomer()
        val prod = seedProduct()
        val repo = newRepo()

        // USD credit sale with non-evenly divisible remaining balance ($345 - $45 = $300? Wait: $115*3=$345; pay $44.99 -> remaining $300.01 across 3 tranches)
        val usdSaleRes = repo.createSale(
            customer = cust,
            product = prod,
            quantity = 1,
            saleType = SaleType.INSTALLMENT,
            currency = CurrencyCode.USD,
            paidAmountInput = 44.99,
            installmentCount = 3,
            installmentIntervalDays = 30
        )
        assertTrue(usdSaleRes.isSuccess)
        val usdSale = usdSaleRes.getOrThrow()
        val usdSchedules = db.installmentScheduleDao().getForSale(usdSale.id)
        assertEquals(3, usdSchedules.size)
        assertTrue(usdSchedules.all { it.saleId == usdSale.id && it.customerId == cust.id && it.invoiceNumber == "#KN-${usdSale.id}" })
        assertTrue(usdSchedules.all { it.originalDueDate == it.dueDate && it.dueDate > 0L })
        assertEquals(usdSale.remainingAmount, usdSchedules.sumOf { it.amountDue }, 0.01)

        // CDF credit sale with remaining francs rounded to whole CDF across 3 tranches
        val cdfSaleRes = repo.createSale(
            customer = cust,
            product = prod,
            quantity = 1,
            saleType = SaleType.INSTALLMENT,
            currency = CurrencyCode.CDF,
            paidAmountInput = 166000.0, // total 966,000 - 166,000 = 800,000 CDF
            installmentCount = 3,
            installmentIntervalDays = 14
        )
        assertTrue(cdfSaleRes.isSuccess)
        val cdfSale = cdfSaleRes.getOrThrow()
        val cdfSchedules = db.installmentScheduleDao().getForSale(cdfSale.id)
        assertEquals(3, cdfSchedules.size)
        assertEquals(cdfSale.remainingAmount, cdfSchedules.sumOf { it.amountDue }, 0.5)
        assertTrue(cdfSchedules.all { it.invoiceNumber == "#KN-${cdfSale.id}" })
    }

    @Test
    fun dynamicStatusEvaluation_returnsCanonicalStatuses() {
        val now = InstallmentEngine.startOfDayMillis(1765843200000L) + 12 * 3600_000L // midday Kolwezi
        val upcoming = InstallmentScheduleEntity(
            saleId = 1, customerId = 1, invoiceNumber = "#KN-1", installmentNumber = 1,
            dueDate = now + 5 * TimeUtils.MILLIS_PER_DAY, originalDueDate = now + 5 * TimeUtils.MILLIS_PER_DAY,
            amountDue = 100.0, amountPaid = 0.0, currency = CurrencyCode.USD
        )
        val dueToday = upcoming.copy(dueDate = now, originalDueDate = now)
        val overdue = upcoming.copy(dueDate = now - 2 * TimeUtils.MILLIS_PER_DAY, originalDueDate = now - 2 * TimeUtils.MILLIS_PER_DAY)
        val partiallyPaid = upcoming.copy(amountPaid = 40.0)
        val paid = upcoming.copy(amountPaid = 100.0, status = InstallmentScheduleStatus.PAID)

        assertEquals(InstallmentScheduleStatus.UPCOMING, InstallmentEngine.evaluateStatus(upcoming, now))
        assertEquals(InstallmentScheduleStatus.DUE_TODAY, InstallmentEngine.evaluateStatus(dueToday, now))
        assertEquals(InstallmentScheduleStatus.OVERDUE, InstallmentEngine.evaluateStatus(overdue, now))
        assertEquals(InstallmentScheduleStatus.PARTIALLY_PAID, InstallmentEngine.evaluateStatus(partiallyPaid, now))
        assertEquals(InstallmentScheduleStatus.PAID, InstallmentEngine.evaluateStatus(paid, now))
    }

    @Test
    fun reminderEngine_triggersExactCadence_preventsDuplicates_neverMutatesPayments_andWorkerExecutes() = runTest {
        val cust = seedCustomer(name = "Jean-Pierre Muteba", phone = "0991234567")
        val prod = seedProduct(priceUsd = 400.0, costUsd = 250.0)
        val now = InstallmentEngine.startOfDayMillis(TimeUtils.nowMillis()) + 10 * 3600_000L

        val repo = newRepo()
        val sale = repo.createSale(
            customer = cust,
            product = prod,
            quantity = 1,
            saleType = SaleType.INSTALLMENT,
            currency = CurrencyCode.USD,
            paidAmountInput = 60.0, // total 460 -> remaining 400
            installmentCount = 4,
            firstDueDateMillis = now + 3 * TimeUtils.MILLIS_PER_DAY,
            installmentIntervalDays = 7
        ).getOrThrow()

        // Adjust schedule dates to test J-3, J-1, J-0, J+3 simultaneously
        val schedules = db.installmentScheduleDao().getForSale(sale.id)
        assertEquals(4, schedules.size)
        db.installmentScheduleDao().update(schedules[0].copy(dueDate = now + 3 * TimeUtils.MILLIS_PER_DAY))
        db.installmentScheduleDao().update(schedules[1].copy(dueDate = now + 1 * TimeUtils.MILLIS_PER_DAY))
        db.installmentScheduleDao().update(schedules[2].copy(dueDate = now))
        db.installmentScheduleDao().update(schedules[3].copy(dueDate = now - 3 * TimeUtils.MILLIS_PER_DAY))

        val gateway = FakeWhatsAppGateway(
            WhatsAppApiStatus(
                accountConnected = false,
                authenticated = true,
                statusDetail = "Non connecté (test)"
            )
        )
        val engine = WhatsAppReminderEngine(db, gateway)
        val paymentsBefore = db.paymentDao().getAllNow().size

        val scan1 = engine.runReminderScan(now)
        assertEquals(4, scan1.evaluatedSchedules)
        assertEquals(4, scan1.newlyCreatedCount)
        assertEquals(4, scan1.pendingManualCount)
        assertEquals(0, scan1.sentViaApiCount)
        assertEquals(0, scan1.skippedDuplicateCount)

        val reminders = db.installmentReminderDao().getForSale(sale.id)
        val triggers = reminders.map { it.triggerType }.toSet()
        assertEquals(
            setOf(
                ReminderTriggerType.D_MINUS_3,
                ReminderTriggerType.D_MINUS_1,
                ReminderTriggerType.D_0,
                ReminderTriggerType.OVERDUE_FOLLOWUP
            ),
            triggers
        )
        // Verify French template requirements & DRC +243 normalization
        assertEquals("243991234567", WhatsAppReminderEngine.normalizeCustomerWhatsAppDigits("0991234567"))
        val sampleMsg = reminders.first().messageFr
        assertTrue(sampleMsg.contains("KASA NOVA"))
        assertTrue(sampleMsg.contains("Jean-Pierre Muteba"))
        assertTrue(sampleMsg.contains("#KN-${sale.id}"))
        assertTrue(sampleMsg.contains("USD"))
        assertTrue(sampleMsg.contains("/4"))

        // Second scan on same day must create ZERO duplicates
        val scan2 = engine.runReminderScan(now + 3600_000L)
        assertEquals(0, scan2.newlyCreatedCount)
        assertEquals(4, scan2.skippedDuplicateCount)

        // Reminders NEVER create PaymentEntity or mark schedules PAID
        assertEquals(paymentsBefore, db.paymentDao().getAllNow().size)
        assertTrue(db.installmentScheduleDao().getForSale(sale.id).none { it.status == InstallmentScheduleStatus.PAID })

        // Verify InstallmentReminderWorker runs cleanly through WorkManager testing harness
        val worker = TestListenableWorkerBuilder<InstallmentReminderWorker>(context).build()
        val workerResult = worker.doWork()
        assertTrue(workerResult is ListenableWorker.Result.Success)
    }

    @Test
    fun paymentRecording_transitionsSchedulesToPaid_updatesCustomerStatus_cancelsOpenReminders_andCreatesReceipt() = runTest {
        val cust = seedCustomer(name = "Client Fidèle", phone = "+243897654321")
        val prod = seedProduct(priceUsd = 200.0, costUsd = 120.0)
        val unconfiguredGateway = FakeWhatsAppGateway(WhatsAppApiStatus(accountConnected = false, authenticated = true))
        val repo = newRepo( unconfiguredGateway)

        // Total installment price = 230.0, down payment = 30.0 -> remaining = 200.0 across 2 tranches of $100
        val sale = repo.createSale(
            customer = cust,
            product = prod,
            quantity = 1,
            saleType = SaleType.INSTALLMENT,
            currency = CurrencyCode.USD,
            paidAmountInput = 30.0,
            installmentCount = 2
        ).getOrThrow()

        // Force schedule #1 due today so reminder scan generates a PENDING_MANUAL reminder
        val schedules0 = db.installmentScheduleDao().getForSale(sale.id)
        val now = TimeUtils.nowMillis()
        db.installmentScheduleDao().update(schedules0[0].copy(dueDate = now, originalDueDate = now))
        val scan = repo.runReminderScanNow(now).getOrThrow()
        assertEquals(1, scan.newlyCreatedCount)

        // Pay $60 partially toward tranche #1
        val pay1 = repo.receiveInstallmentPayment(sale, 60.0).getOrThrow()
        val afterPay1 = db.installmentScheduleDao().getForSale(sale.id)
        assertEquals(InstallmentScheduleStatus.PARTIALLY_PAID, afterPay1[0].status)
        assertEquals(60.0, afterPay1[0].amountPaid, 0.01)
        val receipt1 = pay1.generatedReceiptReminder!!
        assertEquals(ReminderTriggerType.PAYMENT_RECEIPT, receipt1.triggerType)
        assertTrue(receipt1.messageFr.contains("KASA NOVA"))
        assertTrue(receipt1.messageFr.contains("#KN-${sale.id}"))

        // Pay remaining $140 to settle invoice completely
        val refreshedSale = db.saleDao().getById(sale.id)!!
        val pay2 = repo.receiveInstallmentPayment(refreshedSale, refreshedSale.remainingAmount).getOrThrow()
        val afterPay2 = db.installmentScheduleDao().getForSale(sale.id)
        assertTrue(afterPay2.all { it.status == InstallmentScheduleStatus.PAID && it.paidAt > 0L })

        // Customer status transitions to COMPLETED once all installment sales are settled
        val updatedCust = db.customerDao().getById(cust.id)!!
        assertEquals(CustomerStatus.COMPLETED, updatedCust.status)

        // Open PENDING_MANUAL reminder for schedule #1 must be automatically CANCELLED
        val allReminders = db.installmentReminderDao().getForSale(sale.id)
        val dueReminders = allReminders.filter { it.triggerType != ReminderTriggerType.PAYMENT_RECEIPT }
        assertTrue(dueReminders.all { it.status == ReminderDispatchStatus.CANCELLED })
        assertTrue(pay2.generatedReceiptReminder!!.messageFr.contains("SOLDÉE"))
    }

    @Test
    fun metaWhatsAppApi_verifiedVsFailedVsManualFallback_handledHonestly() = runTest {
        val cust = seedCustomer(name = "Client API", phone = "0998887766")
        val prod = seedProduct(priceUsd = 200.0, costUsd = 100.0)
        val now = TimeUtils.nowMillis()

        // 1) Unconfigured gateway -> manual fallback
        val disconnectedGateway = FakeWhatsAppGateway(WhatsAppApiStatus(accountConnected = false, authenticated = true))
        val repoOffline = newRepo( disconnectedGateway)
        val sale = repoOffline.createSale(
            customer = cust, product = prod, quantity = 1, saleType = SaleType.INSTALLMENT,
            currency = CurrencyCode.USD, paidAmountInput = 30.0, installmentCount = 1,
            firstDueDateMillis = now
        ).getOrThrow()

        val scanOffline = repoOffline.runReminderScanNow(now).getOrThrow()
        assertFalse(scanOffline.apiStatus.isReadyForAutoSend)
        assertEquals(0, disconnectedGateway.sentCalls)
        val manualRem = db.installmentReminderDao().getForSale(sale.id).first()
        assertEquals(ReminderDispatchStatus.PENDING_MANUAL, manualRem.status)
        assertEquals(ReminderChannelMode.WHATSAPP_MANUAL, manualRem.channelMode)

        val marked = repoOffline.markReminderSentManual(manualRem.id).getOrThrow()
        assertEquals(ReminderDispatchStatus.SENT_MANUAL, marked.status)
        assertTrue(marked.sentAtMillis > 0L)

        // 2) Verified Meta API -> sends and records wamid
        val verifiedGateway = FakeWhatsAppGateway(
            status = WhatsAppApiStatus(
                accountConnected = true,
                authenticated = true,
                phoneNumberVerified = true,
                messagingPermissionActive = true,
                approvedTemplatesVerified = true,
                lastDeliveryVerified = true,
                businessDisplayPhone = "+243810000001"
            ),
            sendHandler = { phone, _, _, _ ->
                assertEquals("243998887766", phone)
                WhatsAppDispatchResult.Success("wamid.HBgLMjQzOTk4ODg3NzY2", now + 500L)
            }
        )
        val repoVerified = newRepo( verifiedGateway)
        val retriedOk = repoVerified.retryReminderApi(manualRem.id).getOrThrow()
        assertEquals(ReminderDispatchStatus.SENT_API, retriedOk.status)
        assertEquals("wamid.HBgLMjQzOTk4ODg3NzY2", retriedOk.providerMessageId)

        // 3) API failure -> marks FAILED with honest error reason
        val failingGateway = FakeWhatsAppGateway(
            status = verifiedGateway.status,
            sendHandler = { _, _, _, _ ->
                WhatsAppDispatchResult.Failure("Meta Error #131026: Undeliverable", incompleteIntegration = false)
            }
        )
        val repoFail = newRepo( failingGateway)
        val retryFail = repoFail.retryReminderApi(manualRem.id)
        assertTrue(retryFail.isFailure)
        val storedAfterFail = db.installmentReminderDao().getById(manualRem.id)!!
        assertEquals(ReminderDispatchStatus.FAILED, storedAfterFail.status)
        assertTrue(storedAfterFail.failureReason.contains("131026"))
    }

    @Test
    fun dueDateReschedule_isOwnerOnly_requiresReason_preservesOriginalDueDate_andWritesAuditLog() = runTest {
        val cust = seedCustomer()
        val prod = seedProduct()
        val repo = newRepo()
        val sale = repo.createSale(
            customer = cust, product = prod, quantity = 1, saleType = SaleType.INSTALLMENT,
            currency = CurrencyCode.USD, paidAmountInput = 45.0, installmentCount = 2
        ).getOrThrow()
        val schedule = db.installmentScheduleDao().getForSale(sale.id).first()
        val originalDue = schedule.dueDate
        val newDue = originalDue + 10 * TimeUtils.MILLIS_PER_DAY

        // Agent attempt strictly rejected
        val agentAttempt = repo.rescheduleInstallment(
            scheduleId = schedule.id,
            newDueDateMillis = newDue,
            reason = "Demande du client",
            actorUid = "agent_uid",
            actorName = "Agent Kolwezi",
            actorRole = "agent"
        )
        assertTrue(agentAttempt.isFailure)

        // Owner without reason rejected
        val blankReasonAttempt = repo.rescheduleInstallment(
            scheduleId = schedule.id,
            newDueDateMillis = newDue,
            reason = "  ",
            actorUid = "owner_uid",
            actorName = "Patron Kasa",
            actorRole = "owner"
        )
        assertTrue(blankReasonAttempt.isFailure)

        // Owner with valid reason succeeds, preserves originalDueDate, and inserts immutable audit log
        val ownerRes = repo.rescheduleInstallment(
            scheduleId = schedule.id,
            newDueDateMillis = newDue,
            reason = "Voyage professionnel à Lubumbashi",
            actorUid = "owner_uid",
            actorName = "Patron Kasa",
            actorRole = "owner"
        )
        assertTrue(ownerRes.isSuccess)
        val outcome = ownerRes.getOrThrow()
        assertEquals(newDue, outcome.updatedSchedule.dueDate)
        assertEquals(originalDue, outcome.updatedSchedule.originalDueDate)
        assertEquals("Voyage professionnel à Lubumbashi", outcome.updatedSchedule.rescheduleReason)

        val logs = db.auditLogDao().getAllNow()
        assertEquals(1, logs.size)
        assertEquals("RESCHEDULE_INSTALLMENT", logs.first().action)
        assertEquals("OWNER", logs.first().actorRole)
        assertEquals(schedule.id.toString(), logs.first().targetId)
    }
}
