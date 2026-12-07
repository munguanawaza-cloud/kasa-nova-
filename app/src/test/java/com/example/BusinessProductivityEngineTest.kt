package com.example

import com.example.data.BusinessProductivityEngine
import com.example.data.local.CurrencyCode
import com.example.data.local.CustomerEntity
import com.example.data.local.ExpenseEntity
import com.example.data.local.PaymentEntity
import com.example.data.local.ProductEntity
import com.example.data.local.SaleEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BusinessProductivityEngineTest {
    private val now = 1_800_000_000_000L
    private val day = 24L * 60L * 60L * 1000L

    @Test
    fun derivesSeparateCurrencyPerformanceAndDemandBasedRestockFromPersistedRecords() {
        val product = ProductEntity(
            id = 7L,
            name = "Recorded mixer",
            costUsd = 10.0,
            costCdf = 28000.0,
            priceUsd = 20.0,
            priceCdf = 56000.0,
            stockQuantity = 2,
            minStockThreshold = 3
        )
        val snapshot = BusinessProductivityEngine.analyze(
            products = listOf(product),
            sales = listOf(
                sale(id = 1L, productId = 7L, currency = CurrencyCode.USD, total = 40.0, profit = 20.0, quantity = 2, createdAt = now - day),
                sale(id = 2L, productId = 7L, currency = CurrencyCode.CDF, total = 56000.0, profit = 28000.0, quantity = 1, createdAt = now - 2 * day),
                sale(id = 3L, productId = 7L, currency = CurrencyCode.USD, total = 999.0, profit = 999.0, quantity = 9, createdAt = now, cancelled = true),
                sale(id = 4L, productId = 7L, currency = CurrencyCode.USD, total = 500.0, profit = 100.0, quantity = 5, createdAt = now - 40 * day)
            ),
            payments = listOf(payment(15.0, CurrencyCode.USD), payment(28000.0, CurrencyCode.CDF)),
            expenses = listOf(expense(5.0, CurrencyCode.USD), expense(7000.0, CurrencyCode.CDF)),
            customers = emptyList(),
            nowMillis = now,
            periodDays = 30,
            targetStockCoverDays = 30
        )

        assertEquals(2, snapshot.salesCount)
        assertEquals(3, snapshot.unitsSold)
        assertEquals(40.0, snapshot.salesUsd, 0.001)
        assertEquals(56000.0, snapshot.salesCdf, 0.001)
        assertEquals(20.0, snapshot.contributionUsd, 0.001)
        assertEquals(21000.0, snapshot.contributionCdf, 0.001)
        assertEquals(15.0, snapshot.collectionsUsd, 0.001)
        assertEquals(28000.0, snapshot.collectionsCdf, 0.001)

        val signal = snapshot.productSignals.single()
        assertEquals(3, signal.unitsSoldInPeriod)
        assertEquals(20.0, signal.grossProfitUsd, 0.001)
        assertEquals(28000.0, signal.grossProfitCdf, 0.001)
        assertEquals(2, signal.suggestedRestockUnits)
        assertEquals("RESTOCK", snapshot.recommendations.first().code)
        assertTrue(snapshot.recommendations.first().detail.contains("sold 3 in 30 days"))
    }

    @Test
    fun overdueRecommendationsUseActualCustomerAndOutstandingSaleBalance() {
        val customer = CustomerEntity(id = 9L, name = "Recorded customer", phone = "", address = "")
        val overdue = sale(
            id = 22L,
            productId = 4L,
            currency = CurrencyCode.CDF,
            total = 100000.0,
            profit = 20000.0,
            quantity = 1,
            createdAt = now - 10 * day,
            remaining = 35000.0,
            customerId = customer.id,
            dueDate = now - day
        )
        val snapshot = BusinessProductivityEngine.analyze(
            products = emptyList(),
            sales = listOf(overdue),
            payments = emptyList(),
            expenses = emptyList(),
            customers = listOf(customer),
            nowMillis = now
        )

        assertEquals(1, snapshot.overdueCount)
        assertEquals(35000.0, snapshot.outstandingCdf, 0.001)
        assertEquals(0.0, snapshot.outstandingUsd, 0.001)
        val action = snapshot.recommendations.single()
        assertEquals("COLLECT_OVERDUE", action.code)
        assertEquals(BusinessProductivityEngine.Priority.HIGH, action.priority)
        assertEquals(22L, action.referenceId)
        assertEquals(35000.0, action.amount!!, 0.001)
        assertTrue(action.title.contains("Recorded customer"))
    }

    @Test
    fun noSalesHistoryDoesNotInventDemandOrRestockRecommendation() {
        val product = ProductEntity(
            id = 3L,
            name = "Unproven item",
            costUsd = 5.0,
            costCdf = 14000.0,
            priceUsd = 10.0,
            priceCdf = 28000.0,
            stockQuantity = 8,
            minStockThreshold = 5
        )
        val snapshot = BusinessProductivityEngine.analyze(
            products = listOf(product),
            sales = emptyList(),
            payments = emptyList(),
            expenses = emptyList(),
            customers = emptyList(),
            nowMillis = now
        )

        assertEquals(0, snapshot.unitsSold)
        assertNull(snapshot.productSignals.single().estimatedDaysOfStock)
        assertEquals(0, snapshot.productSignals.single().suggestedRestockUnits)
        assertFalse(snapshot.recommendations.any { it.code == "RESTOCK" })
    }

    private fun sale(
        id: Long,
        productId: Long,
        currency: String,
        total: Double,
        profit: Double,
        quantity: Int,
        createdAt: Long,
        cancelled: Boolean = false,
        remaining: Double = 0.0,
        customerId: Long = 1L,
        dueDate: Long = 0L
    ) = SaleEntity(
        id = id,
        customerId = customerId,
        productId = productId,
        customerName = "Customer $customerId",
        productName = "Product $productId",
        type = "CASH",
        quantity = quantity,
        totalPrice = total,
        profitAmount = profit,
        currency = currency,
        paidAmount = total - remaining,
        remainingAmount = remaining,
        dueDate = dueDate,
        isCancelled = cancelled,
        createdAt = createdAt,
        dayKey = "test"
    )

    private fun payment(amount: Double, currency: String) = PaymentEntity(
        saleId = 1L,
        customerName = "Recorded payer",
        amount = amount,
        currency = currency,
        paymentDate = now - day,
        dayKey = "test"
    )

    private fun expense(amount: Double, currency: String) = ExpenseEntity(
        title = "Recorded expense",
        amount = amount,
        currency = currency,
        expenseDate = now - day,
        dayKey = "test"
    )
}
