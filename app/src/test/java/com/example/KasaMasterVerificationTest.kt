package com.example

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.auth.UserClaims
import com.example.auth.UserClaimsManager
import com.example.data.KasaOfflineRepository
import com.example.data.local.CurrencyCode
import com.example.data.local.CustomerEntity
import com.example.data.local.ExpenseCategory
import com.example.data.local.KasaDatabase
import com.example.data.local.ProductCategory
import com.example.data.local.ProductEntity
import com.example.data.local.SaleType
import com.example.data.local.SupplierDebtStatus
import com.example.data.sync.FirebaseSyncManager
import com.example.ui.KasaUiState
import com.example.utils.OperationalAnalytics
import com.example.utils.TimeUtils
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class KasaMasterVerificationTest {

    private lateinit var context: Context
    private lateinit var localDb: KasaDatabase
    private lateinit var syncManager: FirebaseSyncManager
    private lateinit var repository: KasaOfflineRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Application>()
        com.example.core.KasaPreferences.setTestInstance(
            context.getSharedPreferences("test_kasa_claims", Context.MODE_PRIVATE).also {
                it.edit().clear().commit()
            }
        )
        KasaDatabase.resetForTest()
        localDb = KasaDatabase.getInstance(context)
        syncManager = FirebaseSyncManager(context, localDb)
        repository = KasaOfflineRepository(localDb, syncManager)
    }

    @After
    fun tearDown() {
        UserClaimsManager.clearCachedClaims(context)
        com.example.core.KasaPreferences.setTestInstance(null)
        KasaDatabase.resetForTest()
    }

    @Test
    fun owner_action_restriction_fail_closed_across_roles_and_offline_pending_states() {
        val localOnly = KasaUiState(isCloudSignedIn = false, userClaims = null, isPendingApproval = false)
        assertFalse(localOnly.isOwnerActionRestricted)

        val cloudOwner = KasaUiState(
            isCloudSignedIn = true,
            userClaims = UserClaims(uid = "u1", shopId = "hamada", role = "owner", isPendingApproval = false),
            isPendingApproval = false
        )
        assertFalse(cloudOwner.isOwnerActionRestricted)

        val cloudAgent = KasaUiState(
            isCloudSignedIn = true,
            userClaims = UserClaims(uid = "u2", shopId = "hamada", role = "agent", isPendingApproval = false),
            isPendingApproval = false
        )
        assertTrue(cloudAgent.isOwnerActionRestricted)

        val pendingDismissed = KasaUiState(
            isCloudSignedIn = true,
            userClaims = UserClaims(uid = "u3", shopId = null, role = null, isPendingApproval = true),
            isPendingApproval = false
        )
        assertTrue(pendingDismissed.isOwnerActionRestricted)

        val signedInOfflineWithoutClaims = KasaUiState(
            isCloudSignedIn = true,
            userClaims = null,
            isPendingApproval = false
        )
        assertTrue(signedInOfflineWithoutClaims.isOwnerActionRestricted)
    }

    @Test
    fun user_claims_cache_roundtrip_and_clear_works() {
        val ownerClaims = UserClaims(
            uid = "owner_123",
            email = "owner@kasanova.cd",
            shopId = "hamada",
            role = "owner",
            isPendingApproval = false
        )
        UserClaimsManager.saveCachedClaims(context, ownerClaims)

        val loaded = UserClaimsManager.loadCachedClaims(context, "owner_123")
        assertNotNull(loaded)
        assertEquals("owner", loaded?.role)
        assertEquals("hamada", loaded?.shopId)
        assertFalse(loaded?.isPendingApproval ?: true)

        assertNull(UserClaimsManager.loadCachedClaims(context, "different_uid"))

        UserClaimsManager.clearCachedClaims(context)
        assertNull(UserClaimsManager.loadCachedClaims(context, "owner_123"))
    }

    @Test
    fun supplier_debts_keep_usd_and_cdf_strictly_separate_and_atomic_payment_updates_cash_vault() = runTest {
        val usdDebtRes = repository.saveSupplierDebt(
            supplierName = "Fournisseur Lubumbashi",
            phone = "+243990001111",
            description = "Lot 20 Mixeurs",
            currency = CurrencyCode.USD,
            totalAmount = 500.0
        )
        assertTrue(usdDebtRes.isSuccess)
        val usdDebt = usdDebtRes.getOrThrow()

        val cdfDebtRes = repository.saveSupplierDebt(
            supplierName = "Transporteur Manika",
            phone = "+243990002222",
            description = "Fret marchandises",
            currency = CurrencyCode.CDF,
            totalAmount = 300000.0
        )
        assertTrue(cdfDebtRes.isSuccess)
        val cdfDebt = cdfDebtRes.getOrThrow()

        // Partial USD payment ($200 of $500) -> remains ACTIVE, $300 left, cash USD -200
        val payUsd = repository.paySupplierDebt(
            debtId = usdDebt.id,
            amount = 200.0,
            actorName = "Propriétaire",
            note = "Acompte 1"
        )
        assertTrue(payUsd.isSuccess)
        assertEquals(300.0, payUsd.getOrThrow().remainingAmount, 0.001)
        assertEquals(SupplierDebtStatus.ACTIVE, payUsd.getOrThrow().status)

        // Overpayment strictly rejected
        val overpay = repository.paySupplierDebt(debtId = usdDebt.id, amount = 400.0)
        assertTrue(overpay.isFailure)

        // Full CDF payment -> marks PAID, cash CDF -300,000
        val payCdf = repository.paySupplierDebt(debtId = cdfDebt.id, amount = 300000.0)
        assertTrue(payCdf.isSuccess)
        assertEquals(0.0, payCdf.getOrThrow().remainingAmount, 0.001)
        assertEquals(SupplierDebtStatus.PAID, payCdf.getOrThrow().status)

        val usdBalance = localDb.transactionDao().getCashBalanceUSD().first() ?: 0.0
        val cdfBalance = localDb.transactionDao().getCashBalanceCDF().first() ?: 0.0
        assertEquals(-200.0, usdBalance, 0.001)
        assertEquals(-300000.0, cdfBalance, 0.001)

        val expenses = localDb.expenseDao().observeAll().first()
        assertTrue(expenses.any { it.category == ExpenseCategory.SUPPLIES && it.currency == CurrencyCode.USD && it.amount == 200.0 })
        assertTrue(expenses.any { it.category == ExpenseCategory.SUPPLIES && it.currency == CurrencyCode.CDF && it.amount == 300000.0 })
    }

    @Test
    fun sale_cancellation_refund_updates_vault_without_double_subtracting_contribution_margin() = runTest {
        val custId = localDb.customerDao().insert(
            CustomerEntity(name = "Client Test", phone = "+243810000000", address = "Dilala", zone = "Dilala")
        )
        val prodId = localDb.productDao().insert(
            ProductEntity(
                name = "Thermos 2L",
                category = ProductCategory.CUISINE,
                costUsd = 20.0,
                costCdf = 56000.0,
                priceUsd = 35.0,
                priceCdf = 98000.0,
                stockQuantity = 5
            )
        )
        val customer = localDb.customerDao().getById(custId)!!
        val product = localDb.productDao().getById(prodId)!!

        val sale = repository.createSale(
            customer = customer,
            product = product,
            quantity = 1,
            saleType = SaleType.CASH,
            currency = CurrencyCode.USD,
            paidAmountInput = 35.0
        ).getOrThrow()

        repository.addExpense(
            title = "Carburant",
            amount = 5.0,
            currency = CurrencyCode.USD,
            category = ExpenseCategory.FUEL
        )
        repository.cancelSaleWithRestock(saleId = sale.id, reason = "Erreur commande").getOrThrow()

        val allSales = localDb.saleDao().observeAll().first()
        val allExpenses = localDb.expenseDao().observeAll().first()
        val metrics = OperationalAnalytics.computeContributionMetrics(
            sales = allSales,
            expenses = allExpenses,
            dayKey = TimeUtils.todayKey(),
            workedHours = 2.0
        )

        // Cancelled sale has 0 active profit; refund expense must NOT be subtracted a second time
        assertEquals(0.0, metrics.grossProfitUsd, 0.001)
        assertEquals(5.0, metrics.fieldExpensesUsd, 0.001)
        assertEquals(-5.0, metrics.contributionMarginUsd, 0.001)

        // Vault cash balance still reflects sale (+35) - fuel (-5) - refund (-35) = -5 USD
        val vaultUsd = localDb.transactionDao().getCashBalanceUSD().first() ?: 0.0
        assertEquals(-5.0, vaultUsd, 0.001)
    }

    @Test
    fun seed_kolwezi_sample_data_records_consistent_ledger_and_transaction_balances() = runTest {
        repository.seedKolweziSampleData()

        val usdBalance = localDb.transactionDao().getCashBalanceUSD().first() ?: 0.0
        val cdfBalance = localDb.transactionDao().getCashBalanceCDF().first() ?: 0.0
        // Seeded USD: +30 (sale1 deposit) + 85 (collection) - 10 (fuel) = 105.0 USD
        assertEquals(105.0, usdBalance, 0.001)
        // Seeded CDF: +95,000 (sale2 deposit)
        assertEquals(95000.0, cdfBalance, 0.001)

        val snapshot = repository.getTodayContextForAi()
        assertEquals(90.0, snapshot.salesUsdTotal, 0.001)
        assertEquals(255000.0, snapshot.salesCdfTotal, 0.001)
        assertEquals(10.0, snapshot.expensesUsdTotal, 0.001)
    }
}
