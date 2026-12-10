package com.example

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.data.KasaOfflineRepository
import com.example.data.local.CurrencyCode
import com.example.data.local.CurrencyType
import com.example.data.local.CustomerEntity
import com.example.data.local.CustomerSource
import com.example.data.local.CustomerStatus
import com.example.data.local.ExpenseCategory
import com.example.data.local.KasaDatabase
import com.example.data.local.PaymentChannel
import com.example.data.local.ProductCategory
import com.example.data.local.ProductEntity
import com.example.data.local.SaleType
import com.example.data.local.StockMovementReason
import com.example.data.local.TransactionType
import com.example.data.sync.FirebaseSyncManager
import com.example.scan.ProductRef
import com.example.scan.Scanner
import com.example.ui.KasaUiState
import com.example.utils.KasaReportType
import com.example.utils.KasaReportsGenerator
import com.example.utils.TimeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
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
class KasaRepairVerificationTest {

    private lateinit var context: Context
    private lateinit var localDb: KasaDatabase
    private lateinit var syncManager: FirebaseSyncManager
    private lateinit var repository: KasaOfflineRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Application>()
        KasaDatabase.resetForTest()
        localDb = KasaDatabase.getInstance(context)
        syncManager = FirebaseSyncManager(context, localDb)
        repository = KasaOfflineRepository(localDb, syncManager)
    }

    @After
    fun tearDown() {
        KasaDatabase.resetForTest()
    }

    @Test
    fun migration_v5_to_v8_preserves_existing_records_and_adds_v8_ledger_tables() = runTest {
        val migrationDbName = "migration_test_v5_v8.db"
        context.deleteDatabase(migrationDbName)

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
            execSQL("INSERT INTO customers (name, phone, address, gps_lat, gps_lng, source, status, loyalty_points, is_synced, updated_at) VALUES ('Client Lumumba', '+243991234567', 'Lumumba', -10.71, 25.46, 'WhatsApp', 'ACTIVE', 12, 1, 1700000000000)")
            execSQL("INSERT INTO products (name, category, cost_usd, cost_cdf, price_usd, price_cdf, stock_quantity, video_url, is_synced, updated_at) VALUES ('Marmite Inox', 'Cuisine', 20.0, 56000.0, 35.0, 98000.0, 8, '', 1, 1700000000000)")
        }
        v5Helper.close()

        val migratedDb = Room.databaseBuilder(context, KasaDatabase::class.java, migrationDbName)
            .addMigrations(*KasaDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val customers = migratedDb.customerDao().observeAll().first()
            assertEquals(1, customers.size)
            assertEquals("Client Lumumba", customers.first().name)
            assertEquals(5, migratedDb.productDao().observeAll().first().first().minStockThreshold)

            // Verify v7 & v8 tables are live and queryable
            assertTrue(migratedDb.stockMovementDao().observeAll().first().isEmpty())
            assertTrue(migratedDb.installmentScheduleDao().observeAll().first().isEmpty())
            assertTrue(migratedDb.currencyExchangeDao().observeAll().first().isEmpty())
            assertTrue(migratedDb.supplierDebtDao().observeAll().first().isEmpty())
        } finally {
            migratedDb.close()
            context.deleteDatabase(migrationDbName)
        }
    }

    @Test
    fun atomic_sale_creates_stock_movement_installment_schedules_and_persists_cancellation_with_restock() = runTest {
        val custId = localDb.customerDao().insert(
            CustomerEntity(
                name = "Chantal Banza",
                phone = "+243812345678",
                address = "Manika, Kolwezi",
                zone = "Manika"
            )
        )
        val customer = localDb.customerDao().getById(custId)!!

        val prodId = localDb.productDao().insert(
            ProductEntity(
                name = "Cuisinière Compacte",
                category = ProductCategory.CUISINE,
                sku = "KN-CUIS-09",
                costUsd = 50.0,
                costCdf = 142500.0,
                priceUsd = 80.0,
                priceCdf = 228000.0,
                installmentPriceUsd = 90.0,
                installmentPriceCdf = 256500.0,
                stockQuantity = 10,
                minStockThreshold = 4
            )
        )
        val product = localDb.productDao().getById(prodId)!!

        // Create 3-installment sale with $30 deposit
        val createResult = repository.createSale(
            customer = customer,
            product = product,
            quantity = 2,
            saleType = SaleType.INSTALLMENT,
            currency = CurrencyCode.USD,
            paidAmountInput = 30.0,
            dueDateMillis = TimeUtils.defaultDueDateMillis(30),
            installmentCount = 3
        )
        assertTrue(createResult.isSuccess)
        val sale = createResult.getOrThrow()
        assertEquals(180.0, sale.totalPrice, 0.001) // uses installmentPriceUsd (90 * 2)
        assertEquals(150.0, sale.remainingAmount, 0.001)

        // Stock decremented atomically and movement logged
        val updatedProduct = localDb.productDao().getById(prodId)!!
        assertEquals(8, updatedProduct.stockQuantity)
        val saleMovements = localDb.stockMovementDao().observeForProduct(prodId).first()
        assertEquals(1, saleMovements.size)
        assertEquals(StockMovementReason.SALE, saleMovements.first().reason)
        assertEquals(-2, saleMovements.first().delta)

        // 3 installment schedules generated
        val schedules = localDb.installmentScheduleDao().getForSale(sale.id)
        assertEquals(3, schedules.size)
        assertEquals(50.0, schedules.first().amountDue, 0.001)

        // Overpayment strictly rejected
        val overpayResult = repository.receiveInstallmentPayment(
            sale = sale,
            amount = 200.0,
            paymentChannel = PaymentChannel.CASH_USD
        )
        assertTrue(overpayResult.isFailure)

        // Valid partial payment updates schedule & remaining balance
        val payResult = repository.receiveInstallmentPayment(
            sale = sale,
            amount = 50.0,
            paymentChannel = PaymentChannel.CASH_USD
        )
        assertTrue(payResult.isSuccess)
        val afterPaySchedules = localDb.installmentScheduleDao().getForSale(sale.id)
        assertEquals("PAID", afterPaySchedules.first().status)

        // Cancel & restock restores stock (+2 -> 10), marks sale/schedules cancelled, inserts RETURN movement & REFUND expense
        val cancelResult = repository.cancelSaleWithRestock(
            saleId = sale.id,
            reason = "Client a changé d'avis",
            actorName = "Patron"
        )
        assertTrue(cancelResult.isSuccess)
        val cancelledSale = cancelResult.getOrThrow()
        assertTrue(cancelledSale.isCancelled)
        assertEquals(10, localDb.productDao().getById(prodId)!!.stockQuantity)

        val movementsAfterCancel = localDb.stockMovementDao().observeForProduct(prodId).first()
        assertEquals(2, movementsAfterCancel.size)
        assertTrue(movementsAfterCancel.any { it.reason == StockMovementReason.RETURN && it.delta == 2 })

        val expenses = localDb.expenseDao().observeAll().first()
        assertTrue(expenses.any { it.category == ExpenseCategory.REFUND && it.currency == CurrencyCode.USD })
    }

    @Test
    fun duplicate_potential_lead_prevention_and_explicit_currency_exchange_isolation() = runTest {
        val lead1Id = repository.savePotentialLead(
            name = "Boutique Espoir",
            phone = "+243 998 112 233",
            address = "Lumumba, Kolwezi",
            gpsLat = -10.71,
            gpsLng = 25.46,
            source = CustomerSource.TIKTOK
        )
        val lead2Id = repository.savePotentialLead(
            name = "Boutique Espoir Duplicate",
            phone = "+243998112233",
            address = "Lumumba, Kolwezi",
            gpsLat = -10.71,
            gpsLng = 25.46,
            source = CustomerSource.TIKTOK
        )
        assertEquals(lead1Id, lead2Id)
        assertEquals(1, localDb.customerDao().getAllNow().size)

        // Explicit FX conversion USD -> CDF ($100 @ 2850 = 285,000 CDF)
        val fxRes = repository.recordCurrencyExchange(
            fromCurrency = CurrencyCode.USD,
            fromAmount = 100.0,
            rate = 2850.0,
            actorName = "Caissier",
            note = "Change bureau"
        )
        assertTrue(fxRes.isSuccess)
        val fx = fxRes.getOrThrow()
        assertEquals(285000.0, fx.toAmount, 0.001)

        val usdBalance = localDb.transactionDao().getCashBalanceUSD().first() ?: 0.0
        val cdfBalance = localDb.transactionDao().getCashBalanceCDF().first() ?: 0.0
        assertEquals(-100.0, usdBalance, 0.001)
        assertEquals(285000.0, cdfBalance, 0.001)
    }

    @Test
    fun ai_scanner_parses_invoiceDate_and_arabic_numerals_correctly() {
        val json = """
            ```json
            {
              "invoiceDate": "2026-12-03",
              "items": [
                { "name": "Mixeur Pro 500W", "qty": "٢", "price": "32.5" },
                { "name": "Thermos Luxe", "qty": "1", "price": "18" }
              ]
            }
            ```
        """.trimIndent()
        val products = listOf(
            ProductRef(id = 10L, name = "Mixeur Pro 500W"),
            ProductRef(id = 11L, name = "Thermos Luxe")
        )
        val extracted = Scanner.parseExtractionResponse(json, products)
        assertEquals("2026-12-03", extracted.invoiceDate)
        assertEquals(2, extracted.lines.size)
        assertEquals("2", extracted.lines[0].qty)
        assertEquals(10L, extracted.lines[0].pid)
    }

    @Test
    fun all_nine_official_reports_generate_valid_pdf_and_csv() {
        val customer = CustomerEntity(
            id = 1L,
            name = "Ferdinand Kasongo",
            phone = "+243997776655",
            address = "Avenue Lumumba",
            zone = "Lumumba",
            createdAt = System.currentTimeMillis()
        )
        val state = KasaUiState(
            customers = listOf(customer),
            products = listOf(
                ProductEntity(
                    id = 1L,
                    name = "Mixeur Pro",
                    sku = "MIX-01",
                    costUsd = 20.0,
                    costCdf = 56000.0,
                    priceUsd = 35.0,
                    priceCdf = 98000.0,
                    stockQuantity = 6
                )
            )
        )

        assertEquals(9, KasaReportType.entries.size)
        for (reportType in KasaReportType.entries) {
            val pdfFile = KasaReportsGenerator.generateReportPdf(
                context = context,
                type = reportType,
                state = state,
                selectedCustomer = customer,
                isArabic = false
            )
            assertTrue("${reportType.id} PDF missing", pdfFile.exists())
            assertTrue("${reportType.id} PDF empty", pdfFile.length() > 400)

            val csvFile = KasaReportsGenerator.generateReportCsvFile(
                context = context,
                type = reportType,
                state = state,
                selectedCustomer = customer
            )
            assertTrue("${reportType.id} CSV missing", csvFile.exists())
            val csvText = csvFile.readText(Charsets.UTF_8)
            assertFalse("${reportType.id} CSV empty", csvText.isBlank())
        }
    }
    @Test
    fun create_sale_rejects_unsupported_currency_without_mutating_inventory() = runTest {
        val customerId = localDb.customerDao().insert(
            CustomerEntity(name = "Client Test Devise", phone = "+243900000001", address = "Kolwezi")
        )
        val productId = localDb.productDao().insert(
            ProductEntity(
                name = "Produit Test Devise",
                costUsd = 5.0,
                costCdf = 14000.0,
                priceUsd = 10.0,
                priceCdf = 28000.0,
                stockQuantity = 5
            )
        )
        val customer = localDb.customerDao().getById(customerId)!!
        val product = localDb.productDao().getById(productId)!!

        val result = repository.createSale(
            customer = customer,
            product = product,
            quantity = 1,
            saleType = SaleType.INSTALLMENT,
            currency = "EUR",
            paidAmountInput = 0.0
        )

        assertTrue("Unsupported currency must be rejected", result.isFailure)
        assertTrue(localDb.saleDao().getAllNow().isEmpty())
        assertEquals(5, localDb.productDao().getById(productId)!!.stockQuantity)
    }

    @Test
    fun concurrent_installment_submissions_cannot_collect_the_same_balance_twice() = runTest {
        val customerId = localDb.customerDao().insert(
            CustomerEntity(name = "Client Test Paiement", phone = "+243900000002", address = "Kolwezi")
        )
        val productId = localDb.productDao().insert(
            ProductEntity(
                name = "Produit Test Paiement",
                costUsd = 5.0,
                costCdf = 14000.0,
                priceUsd = 10.0,
                priceCdf = 28000.0,
                stockQuantity = 5
            )
        )
        val customer = localDb.customerDao().getById(customerId)!!
        val product = localDb.productDao().getById(productId)!!
        val sale = repository.createSale(
            customer = customer,
            product = product,
            quantity = 1,
            saleType = SaleType.INSTALLMENT,
            currency = CurrencyCode.USD,
            paidAmountInput = 0.0,
            installmentCount = 1
        ).getOrThrow()

        val firstAttempt = async(Dispatchers.IO) {
            repository.receiveInstallmentPayment(sale, 6.0, PaymentChannel.CASH_USD)
        }
        val secondAttempt = async(Dispatchers.IO) {
            repository.receiveInstallmentPayment(sale, 6.0, PaymentChannel.CASH_USD)
        }
        val results = listOf(firstAttempt.await(), secondAttempt.await())

        assertEquals("Exactly one concurrent collection may succeed", 1, results.count { it.isSuccess })
        val storedSale = localDb.saleDao().getById(sale.id)!!
        assertEquals(4.0, storedSale.remainingAmount, 0.001)
        assertEquals(1, localDb.paymentDao().getAllNow().count { it.saleId == sale.id })
    }

}
