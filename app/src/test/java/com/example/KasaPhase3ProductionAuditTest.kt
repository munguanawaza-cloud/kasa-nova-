package com.example

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.core.DbSafety
import com.example.core.KasaPreferences
import com.example.data.KasaOfflineRepository
import com.example.data.OperationalMetricsStore
import com.example.data.local.CurrencyCode
import com.example.data.local.CustomerEntity
import com.example.data.local.CustomerSource
import com.example.data.local.DbEncryption
import com.example.data.local.ExpenseCategory
import com.example.data.local.KasaDatabase
import com.example.data.local.PaymentChannel
import com.example.data.local.ProductCategory
import com.example.data.local.ProductEntity
import com.example.data.local.SaleEntity
import com.example.data.local.SaleType
import com.example.data.local.SupplierDebtStatus
import com.example.data.local.TransactionType
import com.example.data.local.VisitOutcome
import com.example.data.sync.FirebaseSyncManager
import com.example.data.sync.KasaSyncScheduler
import com.example.location.FleetAnalytics
import com.example.utils.ReconciliationStatus
import com.example.utils.TimeUtils
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import android.os.Looper
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class KasaPhase3ProductionAuditTest {

    private lateinit var context: Context
    private lateinit var db: KasaDatabase
    private lateinit var syncManager: FirebaseSyncManager
    private lateinit var repository: KasaOfflineRepository

    private val createdTempFiles = mutableListOf<File>()
    private val createdDbNames = mutableListOf<String>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Application>()
        KasaPreferences.setTestInstance(
            context.getSharedPreferences("phase3_prefs_test", Context.MODE_PRIVATE).also {
                it.edit().clear().commit()
            }
        )
        KasaDatabase.resetForTest()
        db = Room.inMemoryDatabaseBuilder(context, KasaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        syncManager = FirebaseSyncManager(context, db)
        repository = KasaOfflineRepository(db, syncManager)
    }

    @After
    fun tearDown() {
        db.close()
        KasaDatabase.resetForTest()
        KasaPreferences.setTestInstance(null)
        createdDbNames.forEach { context.deleteDatabase(it) }
        createdTempFiles.forEach { it.delete() }
        val mainDbFile = context.getDatabasePath(KasaDatabase.DB_NAME)
        listOf("", "-wal", "-shm", "-journal").forEach { suffix ->
            File(mainDbFile.path + suffix).delete()
        }
    }

    @Test
    fun phase3_encryptionAndSafety_failClosedWhenDbExists_andKeepPrefsIsolated() {
        // 1. Fresh install key generation & repeatability
        val securePrefs: SharedPreferences = context
            .getSharedPreferences("phase3_db_encryption_fresh", Context.MODE_PRIVATE)
            .also { it.edit().clear().commit() }
        val firstKey = DbEncryption.resolvePassphraseForTest(
            hasExistingDb = false,
            prefsProvider = { securePrefs }
        )
        val secondKey = DbEncryption.resolvePassphraseForTest(
            hasExistingDb = false,
            prefsProvider = { securePrefs }
        )
        assertEquals(64, firstKey.size)
        assertArrayEquals(firstKey, secondKey)

        // 2. Existing DB + Keystore failure -> fail closed, cleaner MUST NOT run
        var cleanerInvoked = false
        try {
            DbEncryption.resolvePassphraseForTest(
                hasExistingDb = true,
                prefsProvider = { throw SecurityException("Simulated Keystore failure") },
                prefsCleaner = { cleanerInvoked = true }
            )
            fail("Expected IllegalStateException when DB exists and Keystore fails")
        } catch (expected: IllegalStateException) {
            assertFalse(cleanerInvoked)
            assertTrue(expected.message!!.contains("refusing destructive reset"))
        }

        // 3. Existing DB + missing passphrase -> fail closed, NEVER generate replacement key
        val emptyPrefs = context
            .getSharedPreferences("phase3_db_encryption_empty", Context.MODE_PRIVATE)
            .also { it.edit().clear().commit() }
        try {
            DbEncryption.resolvePassphraseForTest(
                hasExistingDb = true,
                prefsProvider = { emptyPrefs }
            )
            fail("Expected IllegalStateException when DB exists and passphrase is missing")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("refusing to generate a replacement key"))
        }

        // 4. DbSafety also fails closed when main DB WAL/DB artifact exists on disk without passphrase
        val walFile = File(context.getDatabasePath(KasaDatabase.DB_NAME).path + "-wal")
        walFile.parentFile?.mkdirs()
        walFile.writeText("simulated-wal-bytes")
        createdTempFiles += walFile
        assertTrue(DbSafety.hasDatabaseArtifacts(context))
        try {
            DbSafety.getPassphraseHex(context)
            fail("Expected DbSafety.getPassphraseHex to refuse key generation when DB artifacts exist")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("refusing key regeneration"))
        }

        // 5. KasaPreferences.reset must NOT touch DbEncryption's separate passphrase prefs
        securePrefs.edit().putString("sentinel", "keep_me").commit()
        KasaPreferences.reset(context)
        assertEquals("keep_me", securePrefs.getString("sentinel", null))
    }

    @Test
    fun phase3_databaseBackupAndRestore_roundtripPreservesBusinessRecords() = runBlocking {
        val dbName = "kasa_phase3_backup_restore.db"
        createdDbNames += dbName
        context.deleteDatabase(dbName)

        val fileDb = Room.databaseBuilder(context, KasaDatabase::class.java, dbName)
            .addMigrations(*KasaDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        val repo = KasaOfflineRepository(fileDb, FirebaseSyncManager(context, fileDb))
        val custId = repo.saveCustomer(
            CustomerEntity(name = "Client Sauvegarde", phone = "+243990001234", address = "Manika, Kolwezi")
        )
        val prodId = repo.saveProduct(
            ProductEntity(
                name = "Friteuse Sans Huile",
                category = ProductCategory.CUISINE,
                costUsd = 40.0,
                costCdf = 112_000.0,
                priceUsd = 65.0,
                priceCdf = 182_000.0,
                stockQuantity = 8
            )
        )
        val sale = repo.createSale(
            customer = fileDb.customerDao().getById(custId)!!,
            product = fileDb.productDao().getById(prodId)!!,
            quantity = 2,
            saleType = SaleType.CASH,
            currency = CurrencyCode.USD,
            paidAmountInput = 130.0
        ).getOrThrow()
        fileDb.close()

        val backupFile = File(context.filesDir, "phase3_backup_test.bak")
        createdTempFiles += backupFile
        val copied = DbSafety.createBackupCopy(context, dbName = dbName, backupFile = backupFile)
        assertTrue(copied.exists() && copied.length() > 0L)

        // Simulate data corruption / loss on primary DB path, then restore from backup
        context.getDatabasePath(dbName).writeText("corrupted")
        assertTrue(DbSafety.restoreFromBackup(context, backupFile = copied, dbName = dbName))

        val restoredDb = Room.databaseBuilder(context, KasaDatabase::class.java, dbName)
            .addMigrations(*KasaDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val restoredSales = restoredDb.saleDao().getAllNow()
            assertEquals(1, restoredSales.size)
            assertEquals(sale.remoteId, restoredSales.single().remoteId)
            assertEquals(130.0, restoredSales.single().totalPrice, 0.001)
            assertEquals(6, restoredDb.productDao().getById(prodId)!!.stockQuantity)
            assertEquals(130.0, restoredDb.transactionDao().getCashBalanceUSD().first() ?: 0.0, 0.001)
        } finally {
            restoredDb.close()
        }
    }

    @Test
    fun phase3_accounting_idempotency_validation_andEarlyBirdCancellationRefundAccuracy() = runBlocking {
        val custId = repository.saveCustomer(
            CustomerEntity(name = "Client Comptable", phone = "+243991112233", address = "Dilala, Kolwezi")
        )
        val zeroProdId = repository.saveProduct(
            ProductEntity(
                name = "Produit Prix Zéro",
                category = ProductCategory.MAISON,
                costUsd = 0.0,
                costCdf = 0.0,
                priceUsd = 0.0,
                priceCdf = 0.0,
                stockQuantity = 10
            )
        )
        val validProdId = repository.saveProduct(
            ProductEntity(
                name = "Batmixeur Pro",
                category = ProductCategory.CUISINE,
                costUsd = 30.0,
                costCdf = 84_000.0,
                priceUsd = 50.0,
                priceCdf = 140_000.0,
                installmentPriceUsd = 50.0,
                installmentPriceCdf = 140_000.0,
                stockQuantity = 10
            )
        )
        val customer = db.customerDao().getById(custId)!!
        val zeroProd = db.productDao().getById(zeroProdId)!!
        val validProd = db.productDao().getById(validProdId)!!

        // Reject zero-price & NaN sales
        val zeroSale = repository.createSale(customer, zeroProd, 1, SaleType.CASH, CurrencyCode.USD, 0.0)
        assertTrue(zeroSale.isFailure)
        val nanSale = repository.createSale(customer, validProd, 1, SaleType.INSTALLMENT, CurrencyCode.USD, Double.NaN)
        assertTrue(nanSale.isFailure)

        // Idempotent atomic sale recording with same remoteId does NOT double-deduct stock or double-credit cash
        val idempotentSale = SaleEntity(
            customerId = customer.id,
            productId = validProd.id,
            customerName = customer.name,
            productName = validProd.name,
            customerSource = CustomerSource.WHATSAPP,
            type = SaleType.CASH,
            quantity = 2,
            totalPrice = 100.0,
            profitAmount = 40.0,
            currency = CurrencyCode.USD,
            paidAmount = 100.0,
            remainingAmount = 0.0,
            createdAt = TimeUtils.nowMillis(),
            dayKey = TimeUtils.todayKey(),
            remoteId = "sale_idem_001"
        )
        val id1 = db.saleDao().recordSaleFullAtomic(
            sale = idempotentSale,
            productDao = db.productDao(),
            paymentDao = db.paymentDao(),
            customerDao = db.customerDao(),
            stockMovementDao = db.stockMovementDao(),
            scheduleDao = db.installmentScheduleDao(),
            transactionDao = db.transactionDao(),
            loyaltyPointsAwarded = 10,
            dayKey = idempotentSale.dayKey,
            schedules = emptyList()
        )
        val id2 = db.saleDao().recordSaleFullAtomic(
            sale = idempotentSale,
            productDao = db.productDao(),
            paymentDao = db.paymentDao(),
            customerDao = db.customerDao(),
            stockMovementDao = db.stockMovementDao(),
            scheduleDao = db.installmentScheduleDao(),
            transactionDao = db.transactionDao(),
            loyaltyPointsAwarded = 10,
            dayKey = idempotentSale.dayKey,
            schedules = emptyList()
        )
        assertEquals(id1, id2)
        assertEquals(8, db.productDao().getById(validProd.id)!!.stockQuantity)
        assertEquals(100.0, db.transactionDao().getCashBalanceUSD().first() ?: 0.0, 0.001)

        // Installment sale with Early-Bird 5% discount -> cancelling refunds ONLY net cash actually collected!
        val dueSoon = TimeUtils.defaultDueDateMillis(daysAhead = 14) // within 30d => Early Bird eligible
        val instSale = repository.createSale(
            customer = customer,
            product = db.productDao().getById(validProd.id)!!,
            quantity = 2, // 2 x 50 = 100 USD
            saleType = SaleType.INSTALLMENT,
            currency = CurrencyCode.USD,
            paidAmountInput = 40.0, // initial deposit = 40 USD, remaining = 60 USD
            dueDateMillis = dueSoon,
            installmentCount = 2
        ).getOrThrow()
        assertEquals(6, db.productDao().getById(validProd.id)!!.stockQuantity)

        // Collect 60 USD balance -> 5% discount = 3 USD, net cash collected = 57 USD
        val outcome = repository.receiveInstallmentPayment(instSale, 60.0, PaymentChannel.CASH_USD).getOrThrow()
        assertTrue(outcome.earlyBirdApplied)
        assertEquals(3.0, outcome.discountApplied, 0.001)
        assertEquals(57.0, outcome.netCashPaid, 0.001)
        assertEquals(0.0, outcome.updatedSale.remainingAmount, 0.001)

        // Total cash before cancellation: 100 (first sale) + 40 (deposit) + 57 (early-bird payoff) = 197 USD
        assertEquals(197.0, db.transactionDao().getCashBalanceUSD().first() ?: 0.0, 0.001)

        // Cancel the installment sale -> must refund 97.0 (NOT 100.0), leaving exact 100.0 USD in vault!
        val cancelled = repository.cancelSaleWithRestock(instSale.id, "Retour client test").getOrThrow()
        assertTrue(cancelled.isCancelled)
        assertEquals(8, db.productDao().getById(validProd.id)!!.stockQuantity)
        assertEquals(100.0, db.transactionDao().getCashBalanceUSD().first() ?: 0.0, 0.001)
        assertEquals(0.0, db.transactionDao().getCashBalanceCDF().first() ?: 0.0, 0.001)
    }

    @Test
    fun phase3_currencyExchange_expensesValidation_andSupplierDebtAtomicity() = runBlocking {
        // Expense validation rejects invalid input
        var expenseRejected = false
        try {
            repository.addExpense("   ", 10.0, CurrencyCode.USD)
        } catch (_: IllegalArgumentException) {
            expenseRejected = true
        }
        assertTrue(expenseRejected)

        var badCurrencyRejected = false
        try {
            repository.addExpense("Test", 10.0, "EUR")
        } catch (_: IllegalArgumentException) {
            badCurrencyRejected = true
        }
        assertTrue(badCurrencyRejected)

        // Currency exchange USD -> CDF atomically decrements USD and credits CDF
        val fxResult = repository.recordCurrencyExchange(
            fromCurrency = CurrencyCode.USD,
            fromAmount = 50.0,
            rate = 2850.0,
            actorName = "Caissier",
            note = "Approvisionnement CDF"
        )
        assertTrue(fxResult.isSuccess)
        assertEquals(142_500.0, fxResult.getOrThrow().toAmount, 0.01)
        assertEquals(-50.0, db.transactionDao().getCashBalanceUSD().first() ?: 0.0, 0.001)
        assertEquals(142_500.0, db.transactionDao().getCashBalanceCDF().first() ?: 0.0, 0.01)

        // NaN rate rejected
        assertTrue(repository.recordCurrencyExchange(CurrencyCode.USD, 10.0, Double.NaN).isFailure)

        // Supplier debt settlement
        val debt = repository.saveSupplierDebt("Fournisseur K", "+243990009999", "Lot A", CurrencyCode.CDF, 100_000.0).getOrThrow()
        assertTrue(repository.paySupplierDebt(debt.id, Double.NaN).isFailure)
        val settled = repository.paySupplierDebt(debt.id, 100_000.0).getOrThrow()
        assertEquals(SupplierDebtStatus.PAID, settled.status)
        assertEquals(42_500.0, db.transactionDao().getCashBalanceCDF().first() ?: 0.0, 0.01)
        assertEquals(-50.0, db.transactionDao().getCashBalanceUSD().first() ?: 0.0, 0.001)
    }

    @Test
    fun phase3_migration_v5_to_v9_preservesExistingDataNonDestructively() = runBlocking {
        val dbName = "kasa_phase3_migration_v5_v9.db"
        createdDbNames += dbName
        context.deleteDatabase(dbName)

        val v5Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `customers` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `phone` TEXT NOT NULL, `address` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `products` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `stock_quantity` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `sales` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `customer_id` INTEGER NOT NULL, `product_id` INTEGER NOT NULL, `type` TEXT NOT NULL, `total_price` REAL NOT NULL, `currency` TEXT NOT NULL, `paid_amount` REAL NOT NULL, `remaining_amount` REAL NOT NULL, `created_at` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `payments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sale_id` INTEGER NOT NULL, `amount` REAL NOT NULL, `currency` TEXT NOT NULL, `payment_date` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `expenses` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `amount` REAL NOT NULL, `currency` TEXT NOT NULL, `expense_date` INTEGER NOT NULL)")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        v5Helper.writableDatabase.apply {
            execSQL("INSERT INTO customers (id, name, phone, address) VALUES (1, 'Legacy Client', '+243990000001', 'Manika, Kolwezi')")
            execSQL("INSERT INTO products (id, name, stock_quantity) VALUES (1, 'Legacy Mixeur', 4)")
            execSQL("INSERT INTO sales (id, customer_id, product_id, type, total_price, currency, paid_amount, remaining_amount, created_at) VALUES (1, 1, 1, 'INSTALLMENT', 80.0, 'USD', 30.0, 50.0, 1700000000000)")
            execSQL("INSERT INTO payments (id, sale_id, amount, currency, payment_date) VALUES (1, 1, 30.0, 'USD', 1700000000000)")
            execSQL("INSERT INTO expenses (id, title, amount, currency, expense_date) VALUES (1, 'Legacy Fuel', 5.0, 'USD', 1700000000000)")
        }
        v5Helper.close()

        val migrated = Room.databaseBuilder(context, KasaDatabase::class.java, dbName)
            .addMigrations(*KasaDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val cust = migrated.customerDao().getById(1L)
            val prod = migrated.productDao().getById(1L)
            val sale = migrated.saleDao().getById(1L)
            val payments = migrated.paymentDao().getForSaleNow(1L)
            val expenses = migrated.expenseDao().getAllNow()

            assertNotNull(cust)
            assertEquals("Legacy Client", cust!!.name)
            assertNotNull(prod)
            assertEquals(4, prod!!.stockQuantity)
            assertNotNull(sale)
            assertEquals(50.0, sale!!.remainingAmount, 0.001)
            assertEquals(1, payments.size)
            assertEquals(1, expenses.size)
            // v9 tables initialized cleanly
            assertTrue(migrated.fleetTripDao().getAllNow().isEmpty())
            assertTrue(migrated.supplierDebtDao().getAllNow().isEmpty())
        } finally {
            migrated.close()
        }
    }

    @Test
    fun phase3_endToEndJourney_offlineOps_fleetTracking_syncScheduling_andReopenRecovery() = runBlocking {
        val dbName = "kasa_phase3_e2e_journey.db"
        createdDbNames += dbName
        context.deleteDatabase(dbName)

        var fileDb = Room.databaseBuilder(context, KasaDatabase::class.java, dbName)
            .addMigrations(*KasaDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        var repo = KasaOfflineRepository(fileDb, FirebaseSyncManager(context, fileDb))

        // 1. Setup Fleet & Start Shift
        repo.ensureDefaultFleetVehicles()
        val vehicle = fileDb.vehicleDao().getAllNow().first()
        val ops = OperationalMetricsStore(context)
        val cId = repo.saveCustomer(
            CustomerEntity(
                name = "Dépôt Musompo",
                phone = "+243992223344",
                address = "Musompo, Kolwezi",
                gpsLat = -10.7310,
                gpsLng = 25.4480
            )
        )
        val pId = repo.saveProduct(
            ProductEntity(
                name = "Casserole Inox 12 Pcs",
                category = ProductCategory.CUISINE,
                costUsd = 40.0,
                costCdf = 112_000.0,
                priceUsd = 65.0,
                priceCdf = 182_000.0,
                installmentPriceUsd = 70.0,
                installmentPriceCdf = 196_000.0,
                stockQuantity = 10
            )
        )
        val customer = fileDb.customerDao().getById(cId)!!
        val product = fileDb.productDao().getById(pId)!!

        // 2. Start consented GPS trip & customer visit
        val trip = repo.startConsentedTrip(
            userId = "agent_kolwezi",
            userName = "Agent Kolwezi",
            vehicleId = vehicle.id,
            consentAcceptedAtMillis = TimeUtils.nowMillis(),
            initialLat = -10.7167,
            initialLng = 25.4667
        ).getOrThrow()
        assertEquals(1, trip.routePointCount)

        val visit = repo.checkInCustomerVisit(
            customer = customer,
            userId = "agent_kolwezi",
            userName = "Agent Kolwezi",
            lat = -10.7310,
            lng = 25.4480
        ).getOrThrow()

        // 3. Sale + Installment Collection + Expense during visit
        val sale = repo.createSale(
            customer = customer,
            product = product,
            quantity = 1,
            saleType = SaleType.INSTALLMENT,
            currency = CurrencyCode.USD,
            paidAmountInput = 30.0,
            dueDateMillis = TimeUtils.defaultDueDateMillis(daysAhead = 2) // <5d -> no early bird discount
        ).getOrThrow()
        repo.receiveInstallmentPayment(sale, 20.0, PaymentChannel.CASH_USD).getOrThrow()
        repo.addExpense("Carburant Moto", 5.0, CurrencyCode.USD, ExpenseCategory.FUEL)

        val closedVisit = repo.checkOutCustomerVisit(
            visitId = visit.id,
            lat = -10.7311,
            lng = 25.4481,
            outcome = VisitOutcome.SALE,
            note = "Acompte 30 + recouvrement 20 USD"
        ).getOrThrow()
        assertEquals(VisitOutcome.SALE, closedVisit.outcome)

        val stoppedTrip = repo.stopActiveTrip().getOrThrow()!!
        assertNotNull(stoppedTrip.endMillis)

        // 4. Verify WorkManager connected sync schedule is queued for when connectivity returns
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().build())
        val wm = WorkManager.getInstance(context)
        KasaSyncScheduler.enqueueImmediateSync(context)
        val workInfos = wm.getWorkInfosForUniqueWork(KasaSyncScheduler.UNIQUE_IMMEDIATE_SYNC).get()
        assertEquals(1, workInfos.size)
        assertEquals(WorkInfo.State.ENQUEUED, workInfos.first().state)
        assertEquals(NetworkType.CONNECTED, workInfos.first().constraints.requiredNetworkType)
        KasaSyncScheduler.cancelAllSyncWork(context)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // 5. Evaluate Cash Reconciliation (expected = 30 + 20 - 5 = 45 USD) & persist in fileDb + OperationalMetricsStore
        val expectedUsd = fileDb.transactionDao().getCashBalanceUSD().first() ?: 0.0
        assertEquals(45.0, expectedUsd, 0.001)
        val recon = ops.saveReconciliation(
            userName = "Agent Kolwezi",
            expectedUsd = expectedUsd,
            actualUsd = 45.0,
            expectedCdf = 0.0,
            actualCdf = 0.0
        )
        assertEquals(ReconciliationStatus.MATCHED, recon.status)
        fileDb.cashReconciliationDao().insert(
            com.example.data.local.CashReconciliationEntity(
                dateKey = recon.dateKey,
                userName = recon.userName,
                expectedUsd = recon.expectedUsd,
                actualUsd = recon.actualUsd,
                expectedCdf = recon.expectedCdf,
                actualCdf = recon.actualCdf,
                differenceUsd = recon.differenceUsd,
                differenceCdf = recon.differenceCdf,
                status = recon.status.name,
                createdAt = recon.createdAt,
                isSynced = false,
                remoteId = "recon_phase3_e2e_1"
            )
        )

        // 6. Close and reopen database -> all offline ledgers, trips, visits, stock & vault persist cleanly
        fileDb.close()
        fileDb = Room.databaseBuilder(context, KasaDatabase::class.java, dbName)
            .addMigrations(*KasaDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals(45.0, fileDb.transactionDao().getCashBalanceUSD().first() ?: 0.0, 0.001)
            assertEquals(9, fileDb.productDao().getById(pId)!!.stockQuantity)
            assertEquals(1, fileDb.fleetTripDao().getAllNow().size)
            assertEquals(1, fileDb.customerVisitDao().observeAll().first().size)
            assertEquals(2, fileDb.paymentDao().getAllNow().size)
            assertEquals(1, fileDb.expenseDao().getAllNow().size)
            assertEquals(1, fileDb.cashReconciliationDao().getAllNow().size)
            assertTrue(FleetAnalytics.isValidCoordinate(stoppedTrip.lastLat, stoppedTrip.lastLng))
            assertTrue(fileDb.saleDao().getUnsynced().isNotEmpty())
        } finally {
            fileDb.close()
        }
    }
}
