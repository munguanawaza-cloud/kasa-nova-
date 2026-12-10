package com.example

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.data.KasaOfflineRepository
import com.example.data.OperationalMetricsStore
import com.example.data.local.ChatEntity
import com.example.data.local.CurrencyCode
import com.example.data.local.CustomerEntity
import com.example.data.local.ExpenseCategory
import com.example.data.local.KasaDatabase
import com.example.data.local.ProductCategory
import com.example.data.local.ProductEntity
import com.example.data.local.SaleType
import com.example.data.local.SupplierDebtStatus
import com.example.data.sync.ChatMessageRecord
import com.example.data.sync.ConflictOutcome
import com.example.data.sync.FirebaseSyncManager
import com.example.data.sync.KasaSyncScheduler
import com.example.data.sync.KasaSyncWorker
import com.example.data.sync.SyncConflictResolver
import com.example.ui.mergeChatRecords
import com.example.utils.ReconciliationStatus
import com.example.utils.TimeUtils
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class KasaP1SyncAndP2Tests {

    private lateinit var context: Context
    private lateinit var db: KasaDatabase
    private lateinit var syncManager: FirebaseSyncManager
    private lateinit var repository: KasaOfflineRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Application>()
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
    }

    @Test
    fun p2_accounting_usdAndCdfStrictlyIsolated_installments_cancelRestock_andSupplierDebt() = runBlocking {
        val cId = repository.saveCustomer(
            CustomerEntity(name = "Client Kolwezi", phone = "+243990001122", address = "Manika, Kolwezi")
        )
        val pId = repository.saveProduct(
            ProductEntity(
                name = "Robot Cuisine Pro",
                category = ProductCategory.CUISINE,
                costUsd = 30.0,
                costCdf = 84_000.0,
                priceUsd = 50.0,
                priceCdf = 140_000.0,
                installmentPriceUsd = 60.0,
                installmentPriceCdf = 168_000.0,
                stockQuantity = 10
            )
        )
        val customer = db.customerDao().getById(cId)!!
        val product = db.productDao().getById(pId)!!

        // Sale 1: USD Cash (qty 2 -> 100 USD, stock 10 -> 8)
        val cashUsdSale = repository.createSale(
            customer = customer,
            product = product,
            quantity = 2,
            saleType = SaleType.CASH,
            currency = CurrencyCode.USD,
            paidAmountInput = 100.0
        ).getOrThrow()
        assertNotEquals("", cashUsdSale.remoteId)
        assertEquals(8, db.productDao().getById(pId)!!.stockQuantity)

        // Sale 2: CDF Installment (qty 1 -> 168_000 CDF, paid 68_000 CDF, remaining 100_000 CDF, stock 8 -> 7)
        val instCdfSale = repository.createSale(
            customer = customer,
            product = product,
            quantity = 1,
            saleType = SaleType.INSTALLMENT,
            currency = CurrencyCode.CDF,
            paidAmountInput = 68_000.0,
            dueDateMillis = TimeUtils.defaultDueDateMillis(daysAhead = 20),
            installmentCount = 2
        ).getOrThrow()
        assertEquals(7, db.productDao().getById(pId)!!.stockQuantity)
        assertEquals(100_000.0, instCdfSale.remainingAmount, 0.01)

        // Partial installment payment in CDF -> must NOT affect USD balance
        val payOutcome = repository.receiveInstallmentPayment(instCdfSale, 50_000.0).getOrThrow()
        assertEquals(50_000.0, payOutcome.updatedSale.remainingAmount, 0.01)

        // USD expense (15 USD)
        repository.addExpense("Carburant", 15.0, CurrencyCode.USD, ExpenseCategory.FUEL)

        val usdBalanceBeforeCancel = db.transactionDao().getCashBalanceUSD().first() ?: 0.0
        val cdfBalanceBeforeCancel = db.transactionDao().getCashBalanceCDF().first() ?: 0.0
        assertEquals(85.0, usdBalanceBeforeCancel, 0.01) // 100 - 15
        assertEquals(68_000.0 + payOutcome.netCashPaid, cdfBalanceBeforeCancel, 0.01)

        // Cancel USD sale -> stock restored 7 -> 9, refund expense 100 USD recorded
        repository.cancelSaleWithRestock(cashUsdSale.id, "Client annulé", "Patron").getOrThrow()
        assertEquals(9, db.productDao().getById(pId)!!.stockQuantity)
        assertTrue(db.saleDao().getById(cashUsdSale.id)!!.isCancelled)

        val usdBalanceAfterCancel = db.transactionDao().getCashBalanceUSD().first() ?: 0.0
        val cdfBalanceAfterCancel = db.transactionDao().getCashBalanceCDF().first() ?: 0.0
        assertEquals(-15.0, usdBalanceAfterCancel, 0.01) // 100 refunded, 15 expense remains
        assertEquals(cdfBalanceBeforeCancel, cdfBalanceAfterCancel, 0.01) // CDF untouched

        // Supplier debt creation & full payment
        val debt = repository.saveSupplierDebt("Grossiste Lualaba", "", "Stock mixeurs", CurrencyCode.USD, 40.0).getOrThrow()
        assertNotEquals("", debt.remoteId)
        val settled = repository.paySupplierDebt(debt.id, 40.0).getOrThrow()
        assertEquals(SupplierDebtStatus.PAID, settled.status)
        assertEquals(0.0, settled.remainingAmount, 0.01)

        // Every created outbox row must have unique non-blank remote_id and remain unsynced offline
        val unsyncedSales = db.saleDao().getUnsynced()
        val unsyncedPayments = db.paymentDao().getUnsynced()
        val unsyncedExpenses = db.expenseDao().getUnsynced()
        val unsyncedMovements = db.stockMovementDao().getUnsynced()
        assertTrue(unsyncedSales.all { it.remoteId.isNotBlank() && !it.isSynced })
        assertTrue(unsyncedPayments.all { it.remoteId.isNotBlank() && !it.isSynced })
        assertTrue(unsyncedExpenses.all { it.remoteId.isNotBlank() && !it.isSynced })
        assertTrue(unsyncedMovements.all { it.remoteId.isNotBlank() && !it.isSynced })
    }

    @Test
    fun p1_conflictResolver_protectsUnsyncedLocal_andNeverRegressesPaidAmount() {
        // Unsynced local always wins even when cloud has newer timestamp
        assertEquals(
            ConflictOutcome.KEEP_LOCAL,
            SyncConflictResolver.resolveMutableConflict(
                localIsSynced = false,
                localUpdatedAtMillis = 1_000L,
                remoteUpdatedAtMillis = 9_999L
            )
        )
        // Synced local yields to newer cloud record
        assertEquals(
            ConflictOutcome.UPDATE_FROM_CLOUD,
            SyncConflictResolver.resolveMutableConflict(
                localIsSynced = true,
                localUpdatedAtMillis = 1_000L,
                remoteUpdatedAtMillis = 2_000L
            )
        )
        // Unknown doc inserts remotely
        assertEquals(
            ConflictOutcome.INSERT_REMOTE,
            SyncConflictResolver.resolveMutableConflict(
                localIsSynced = null,
                localUpdatedAtMillis = 0L,
                remoteUpdatedAtMillis = 2_000L
            )
        )

        val localSale = com.example.data.local.SaleEntity(
            id = 10L,
            customerId = 1L,
            productId = 1L,
            type = SaleType.INSTALLMENT,
            quantity = 1,
            totalPrice = 100.0,
            currency = CurrencyCode.USD,
            paidAmount = 70.0,
            remainingAmount = 30.0,
            createdAt = 1_000L,
            dayKey = "2026-12-09",
            isSynced = true
        )
        // Stale remote paidAmount (50 < 70) must NEVER roll back paidAmount
        assertEquals(
            ConflictOutcome.KEEP_LOCAL,
            SyncConflictResolver.resolveSaleConflict(
                local = localSale,
                remoteUpdatedAtMillis = 5_000L,
                remotePaidAmount = 50.0,
                remoteIsCancelled = false
            )
        )
        // Cloud cancellation on synced sale applies cleanly
        assertEquals(
            ConflictOutcome.UPDATE_FROM_CLOUD,
            SyncConflictResolver.resolveSaleConflict(
                local = localSale,
                remoteUpdatedAtMillis = 5_000L,
                remotePaidAmount = 70.0,
                remoteIsCancelled = true
            )
        )
    }

    @Test
    fun p1_offlineChat_persistsPendingThenDeduplicatesAfterCloudSync() = runBlocking {
        // Offline send saves locally with isSynced = false and unique remoteId
        val result = repository.sendChatMessage("AGENT", "agent.kolwezi", "Livraison effectuée")
        assertTrue(result.isFailure)

        val localRows = db.chatDao().observeAll().first()
        assertEquals(1, localRows.size)
        val pendingRow = localRows.single()
        assertFalse(pendingRow.isSynced)
        assertTrue(pendingRow.remoteId.startsWith("msg_"))

        // While offline/unsynced + remote stream already has older message: pending appears once with isPendingSync=true
        val remoteExisting = listOf(
            ChatMessageRecord(
                id = "msg_remote_old",
                senderRole = "OWNER",
                senderName = "Patron",
                text = "Bonjour",
                createdAtMillis = pendingRow.createdAt - 5_000L,
                isPendingSync = false
            )
        )
        val mergedPending = mergeChatRecords(remoteExisting, localRows)
        assertEquals(2, mergedPending.size)
        assertFalse(mergedPending[0].isPendingSync)
        assertTrue(mergedPending[1].isPendingSync)
        assertEquals(pendingRow.remoteId, mergedPending[1].id)

        // After cloud upload succeeds & remote echoes same docId -> ZERO duplicates!
        db.chatDao().markSyncedWithRemoteId(pendingRow.id, pendingRow.remoteId)
        val updatedLocal = db.chatDao().observeAll().first()
        val remoteWithUploaded = remoteExisting + ChatMessageRecord(
            id = pendingRow.remoteId,
            senderRole = "AGENT",
            senderName = "agent.kolwezi",
            text = "Livraison effectuée",
            createdAtMillis = pendingRow.createdAt,
            isPendingSync = false
        )
        val mergedSynced = mergeChatRecords(remoteWithUploaded, updatedLocal)
        assertEquals(2, mergedSynced.size)
        assertEquals(1, mergedSynced.count { it.text == "Livraison effectuée" })
        assertFalse(mergedSynced.last().isPendingSync)
    }

    @Test
    fun p1_workManager_schedulesUniqueConnectedSync_andWorkerHandlesSignedOutSafely() = runBlocking {
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().build()
        )
        val wm = WorkManager.getInstance(context)

        KasaSyncScheduler.enqueueImmediateSync(context)
        KasaSyncScheduler.enqueueImmediateSync(context) // ExistingWorkPolicy.KEEP -> still 1 unique job
        val immediateInfos = wm.getWorkInfosForUniqueWork(KasaSyncScheduler.UNIQUE_IMMEDIATE_SYNC).get()
        assertEquals(1, immediateInfos.size)
        assertEquals(WorkInfo.State.ENQUEUED, immediateInfos.first().state)
        assertEquals(NetworkType.CONNECTED, immediateInfos.first().constraints.requiredNetworkType)

        KasaSyncScheduler.ensurePeriodicSync(context)
        val periodicInfos = wm.getWorkInfosForUniqueWork(KasaSyncScheduler.UNIQUE_PERIODIC_SYNC).get()
        assertEquals(1, periodicInfos.size)
        assertEquals(NetworkType.CONNECTED, periodicInfos.first().constraints.requiredNetworkType)

        // Worker returns Result.success(skipped_reason=unauthenticated) cleanly when not signed in
        val worker = TestListenableWorkerBuilder<KasaSyncWorker>(context).build()
        val workResult = worker.doWork()
        assertTrue(workResult is ListenableWorker.Result.Success)
        assertEquals(
            "unauthenticated",
            (workResult as ListenableWorker.Result.Success).outputData.getString("skipped_reason")
        )

        KasaSyncScheduler.cancelAllSyncWork(context)
    }

    @Test
    fun p2_cashReconciliation_evaluatesMatchedAndDiscrepancyWithUniqueRemoteId() = runBlocking {
        val matched = OperationalAnalyticsHarness.evaluate(
            expectedUsd = 150.0,
            actualUsd = 150.0,
            expectedCdf = 280_000.0,
            actualCdf = 280_000.0
        )
        assertEquals(ReconciliationStatus.MATCHED, matched)

        val discrepancy = OperationalAnalyticsHarness.evaluate(
            expectedUsd = 150.0,
            actualUsd = 140.0,
            expectedCdf = 280_000.0,
            actualCdf = 280_000.0
        )
        assertEquals(ReconciliationStatus.DISCREPANCY, discrepancy)

        val dao = db.cashReconciliationDao()
        val rowId = dao.insert(
            com.example.data.local.CashReconciliationEntity(
                dateKey = "2026-12-09",
                userName = "Caissier",
                expectedUsd = 150.0,
                actualUsd = 140.0,
                expectedCdf = 280_000.0,
                actualCdf = 280_000.0,
                differenceUsd = -10.0,
                differenceCdf = 0.0,
                status = ReconciliationStatus.DISCREPANCY.name,
                createdAt = 1000L,
                isSynced = false,
                remoteId = "recon_test_unique_1"
            )
        )
        assertNotNull(dao.findByRemoteId("recon_test_unique_1"))
        dao.markSyncedWithRemoteId(rowId, "recon_test_unique_1")
        assertTrue(dao.getUnsynced().isEmpty())
    }
}

private object OperationalAnalyticsHarness {
    fun evaluate(
        expectedUsd: Double,
        actualUsd: Double,
        expectedCdf: Double,
        actualCdf: Double
    ): ReconciliationStatus =
        com.example.utils.OperationalAnalytics.evaluateReconciliation(
            expectedUsd = expectedUsd,
            actualUsd = actualUsd,
            expectedCdf = expectedCdf,
            actualCdf = actualCdf
        ).status
}
