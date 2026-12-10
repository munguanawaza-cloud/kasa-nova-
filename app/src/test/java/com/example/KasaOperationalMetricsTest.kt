package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.data.OperationalMetricsStore
import com.example.data.local.CurrencyCode
import com.example.data.local.ExpenseEntity
import com.example.data.local.SaleEntity
import com.example.data.local.SaleType
import com.example.utils.OperationalAnalytics
import com.example.utils.ReconciliationStatus
import com.example.utils.TimeUtils
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class KasaOperationalMetricsTest {

    @Test
    fun contributionMarginAndHourlyMarginSeparateUsdAndCdfStrictly() {
        val today = TimeUtils.todayKey()
        val sales = listOf(
            SaleEntity(
                id = 1L,
                customerId = 1L,
                productId = 1L,
                type = SaleType.CASH,
                quantity = 1,
                totalPrice = 100.0,
                profitAmount = 40.0,
                currency = CurrencyCode.USD,
                paidAmount = 100.0,
                remainingAmount = 0.0,
                createdAt = System.currentTimeMillis(),
                dayKey = today
            ),
            SaleEntity(
                id = 2L,
                customerId = 2L,
                productId = 2L,
                type = SaleType.CASH,
                quantity = 1,
                totalPrice = 150000.0,
                profitAmount = 50000.0,
                currency = CurrencyCode.CDF,
                paidAmount = 150000.0,
                remainingAmount = 0.0,
                createdAt = System.currentTimeMillis(),
                dayKey = today
            )
        )
        val expenses = listOf(
            ExpenseEntity(id = 1L, title = "Fuel", amount = 10.0, currency = CurrencyCode.USD, expenseDate = System.currentTimeMillis(), dayKey = today),
            ExpenseEntity(id = 2L, title = "Moto", amount = 10000.0, currency = CurrencyCode.CDF, expenseDate = System.currentTimeMillis(), dayKey = today)
        )

        val metrics = OperationalAnalytics.computeContributionMetrics(
            sales = sales,
            expenses = expenses,
            dayKey = today,
            workedHours = 5.0
        )

        assertEquals(40.0, metrics.grossProfitUsd, 0.001)
        assertEquals(10.0, metrics.fieldExpensesUsd, 0.001)
        assertEquals(30.0, metrics.contributionMarginUsd, 0.001)
        assertEquals(6.0, metrics.hourlyMarginUsd, 0.001)

        assertEquals(50000.0, metrics.grossProfitCdf, 0.001)
        assertEquals(10000.0, metrics.fieldExpensesCdf, 0.001)
        assertEquals(40000.0, metrics.contributionMarginCdf, 0.001)
        assertEquals(8000.0, metrics.hourlyMarginCdf, 0.001)
    }

    @Test
    fun cashReconciliationDetectsMatchedAndDiscrepancyAcrossBothCurrencies() {
        val matched = OperationalAnalytics.evaluateReconciliation(
            expectedUsd = 250.0,
            actualUsd = 250.0,
            expectedCdf = 120000.0,
            actualCdf = 120000.0
        )
        assertEquals(0.0, matched.differenceUsd, 0.001)
        assertEquals(0.0, matched.differenceCdf, 0.001)
        assertEquals(ReconciliationStatus.MATCHED, matched.status)

        val discrepancy = OperationalAnalytics.evaluateReconciliation(
            expectedUsd = 250.0,
            actualUsd = 240.0,
            expectedCdf = 120000.0,
            actualCdf = 125000.0
        )
        assertEquals(-10.0, discrepancy.differenceUsd, 0.001)
        assertEquals(5000.0, discrepancy.differenceCdf, 0.001)
        assertEquals(ReconciliationStatus.DISCREPANCY, discrepancy.status)
    }

    @Test
    fun customerZonesNormalizeForFieldRoutes() {
        assertEquals("Lumumba", OperationalAnalytics.extractCustomerZone("Avenue Lumumba 45, Kolwezi"))
        assertEquals("Manika", OperationalAnalytics.extractCustomerZone("Commune de Manika"))
        assertEquals("Dilala", OperationalAnalytics.extractCustomerZone("Kolwezi Dilala"))
        assertEquals("Golf / ISTM", OperationalAnalytics.extractCustomerZone("Quartier Golf ISTM"))
    }

    @Test
    fun operationalMetricsStoreTracksWorkShiftsAndReconciliations() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val store = OperationalMetricsStore(context)
        val startMillis = 1_764_000_000_000L
        val endMillis = startMillis + 7_200_000L // +2 hours

        val shift = store.checkIn(userName = "Moussa", role = "collector", nowMillis = startMillis)
        assertNotNull(store.getActiveShift(dateKey = shift.dateKey))
        assertEquals("Moussa", shift.userName)

        val closed = store.checkOut(nowMillis = endMillis)
        assertNotNull(closed)
        assertNull(store.getActiveShift(dateKey = shift.dateKey))
        assertEquals(2.0, store.computeWorkedHoursForDay(dateKey = shift.dateKey, nowMillis = endMillis), 0.01)

        val rec = store.saveReconciliation(
            userName = "Caissier",
            expectedUsd = 100.0,
            actualUsd = 95.0,
            expectedCdf = 50000.0,
            actualCdf = 50000.0,
            note = "Billet manquant"
        )
        assertEquals(ReconciliationStatus.DISCREPANCY, rec.status)
        assertEquals(-5.0, rec.differenceUsd, 0.001)
    }
}
