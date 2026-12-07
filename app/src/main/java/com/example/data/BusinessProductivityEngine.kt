package com.example.data

import com.example.data.local.CurrencyCode
import com.example.data.local.CustomerEntity
import com.example.data.local.ExpenseEntity
import com.example.data.local.PaymentEntity
import com.example.data.local.ProductEntity
import com.example.data.local.SaleEntity
import kotlin.math.ceil

/**
 * Deterministic business analysis over the app's persisted Room records.
 * This class does not create, seed, or mutate business data; callers provide the
 * current records and a clock value so calculations are reproducible in tests.
 */
object BusinessProductivityEngine {
    private const val MILLIS_PER_DAY = 24L * 60L * 60L * 1000L

    enum class Priority { HIGH, MEDIUM, LOW }

    data class ProductSignal(
        val productId: Long,
        val productName: String,
        val stockOnHand: Int,
        val unitsSoldInPeriod: Int,
        val unitsPerDay: Double,
        val estimatedDaysOfStock: Double?,
        val suggestedRestockUnits: Int,
        val grossProfitUsd: Double,
        val grossProfitCdf: Double
    )

    data class ActionRecommendation(
        val code: String,
        val priority: Priority,
        val title: String,
        val detail: String,
        val referenceId: Long? = null,
        val amount: Double? = null,
        val currency: String? = null
    )

    data class BusinessSnapshot(
        val periodDays: Int,
        val salesCount: Int,
        val unitsSold: Int,
        val salesUsd: Double,
        val salesCdf: Double,
        val grossProfitUsd: Double,
        val grossProfitCdf: Double,
        val collectionsUsd: Double,
        val collectionsCdf: Double,
        val expensesUsd: Double,
        val expensesCdf: Double,
        val contributionUsd: Double,
        val contributionCdf: Double,
        val outstandingUsd: Double,
        val outstandingCdf: Double,
        val overdueCount: Int,
        val productSignals: List<ProductSignal>,
        val recommendations: List<ActionRecommendation>
    )

    /**
     * Computes commercial KPIs and action items from actual local records.
     * USD and CDF totals are deliberately kept separate; no implicit FX rate is used.
     */
    fun analyze(
        products: List<ProductEntity>,
        sales: List<SaleEntity>,
        payments: List<PaymentEntity>,
        expenses: List<ExpenseEntity>,
        customers: List<CustomerEntity>,
        nowMillis: Long,
        periodDays: Int = 30,
        targetStockCoverDays: Int = 30
    ): BusinessSnapshot {
        require(periodDays in 1..3650) { "Period must be between 1 and 3650 days" }
        require(targetStockCoverDays in 1..3650) { "Stock cover must be between 1 and 3650 days" }

        val cutoff = nowMillis - periodDays * MILLIS_PER_DAY
        val periodSales = sales.filter {
            !it.isCancelled && it.createdAt in cutoff..nowMillis &&
                (it.currency == CurrencyCode.USD || it.currency == CurrencyCode.CDF)
        }
        val periodPayments = payments.filter {
            it.paymentDate in cutoff..nowMillis &&
                (it.currency == CurrencyCode.USD || it.currency == CurrencyCode.CDF)
        }
        val periodExpenses = expenses.filter {
            it.expenseDate in cutoff..nowMillis &&
                (it.currency == CurrencyCode.USD || it.currency == CurrencyCode.CDF)
        }
        val activeReceivables = sales.filter {
            !it.isCancelled && it.remainingAmount > 0.0 &&
                (it.currency == CurrencyCode.USD || it.currency == CurrencyCode.CDF)
        }
        val customerNames = customers.associate { it.id to it.name }

        val salesUsd = periodSales.filter { it.currency == CurrencyCode.USD }
        val salesCdf = periodSales.filter { it.currency == CurrencyCode.CDF }
        val grossProfitUsd = salesUsd.sumOf { it.profitAmount }
        val grossProfitCdf = salesCdf.sumOf { it.profitAmount }
        val expensesUsd = periodExpenses.filter { it.currency == CurrencyCode.USD }.sumOf { it.amount }
        val expensesCdf = periodExpenses.filter { it.currency == CurrencyCode.CDF }.sumOf { it.amount }
        val collectionsUsd = periodPayments.filter { it.currency == CurrencyCode.USD }.sumOf { it.amount }
        val collectionsCdf = periodPayments.filter { it.currency == CurrencyCode.CDF }.sumOf { it.amount }

        val productSignals = products.map { product ->
            val productSales = periodSales.filter { it.productId == product.id }
            val units = productSales.sumOf { it.quantity.coerceAtLeast(0) }
            val velocity = units.toDouble() / periodDays
            val targetUnits = maxOf(
                product.minStockThreshold.coerceAtLeast(0),
                ceil(velocity * targetStockCoverDays).toInt()
            )
            val restockUnits = (targetUnits - product.stockQuantity.coerceAtLeast(0)).coerceAtLeast(0)
            ProductSignal(
                productId = product.id,
                productName = product.name,
                stockOnHand = product.stockQuantity,
                unitsSoldInPeriod = units,
                unitsPerDay = velocity,
                estimatedDaysOfStock = if (velocity > 0.0) product.stockQuantity.coerceAtLeast(0) / velocity else null,
                suggestedRestockUnits = restockUnits,
                grossProfitUsd = productSales.filter { it.currency == CurrencyCode.USD }.sumOf { it.profitAmount },
                grossProfitCdf = productSales.filter { it.currency == CurrencyCode.CDF }.sumOf { it.profitAmount }
            )
        }

        val recommendations = buildList {
            productSignals
                .filter { it.suggestedRestockUnits > 0 }
                .sortedWith(compareBy<ProductSignal> { it.estimatedDaysOfStock ?: Double.POSITIVE_INFINITY }
                    .thenByDescending { it.grossProfitUsd + it.grossProfitCdf })
                .forEach { signal ->
                    val product = products.first { it.id == signal.productId }
                    val urgent = signal.stockOnHand <= 0 ||
                        (signal.estimatedDaysOfStock != null && signal.estimatedDaysOfStock <= 7.0)
                    add(
                        ActionRecommendation(
                            code = "RESTOCK",
                            priority = if (urgent) Priority.HIGH else Priority.MEDIUM,
                            title = "Replenish ${signal.productName}",
                            detail = "On hand: ${signal.stockOnHand}; sold ${signal.unitsSoldInPeriod} in $periodDays days; suggested order: ${signal.suggestedRestockUnits} units.",
                            referenceId = signal.productId
                        )
                    )
                }

            activeReceivables
                .filter { it.dueDate > 0L && it.dueDate < nowMillis }
                .sortedBy { it.dueDate }
                .forEach { sale ->
                    val name = customerNames[sale.customerId]?.takeIf { it.isNotBlank() } ?: sale.customerName
                    add(
                        ActionRecommendation(
                            code = "COLLECT_OVERDUE",
                            priority = Priority.HIGH,
                            title = "Follow up overdue balance · $name",
                            detail = "Sale #${sale.id} is overdue; remaining balance ${sale.remainingAmount} ${sale.currency}.",
                            referenceId = sale.id,
                            amount = sale.remainingAmount,
                            currency = sale.currency
                        )
                    )
                }
        }.sortedBy { it.priority.ordinal }

        return BusinessSnapshot(
            periodDays = periodDays,
            salesCount = periodSales.size,
            unitsSold = periodSales.sumOf { it.quantity.coerceAtLeast(0) },
            salesUsd = salesUsd.sumOf { it.totalPrice },
            salesCdf = salesCdf.sumOf { it.totalPrice },
            grossProfitUsd = grossProfitUsd,
            grossProfitCdf = grossProfitCdf,
            collectionsUsd = collectionsUsd,
            collectionsCdf = collectionsCdf,
            expensesUsd = expensesUsd,
            expensesCdf = expensesCdf,
            contributionUsd = grossProfitUsd - expensesUsd,
            contributionCdf = grossProfitCdf - expensesCdf,
            outstandingUsd = activeReceivables.filter { it.currency == CurrencyCode.USD }.sumOf { it.remainingAmount },
            outstandingCdf = activeReceivables.filter { it.currency == CurrencyCode.CDF }.sumOf { it.remainingAmount },
            overdueCount = activeReceivables.count { it.dueDate > 0L && it.dueDate < nowMillis },
            productSignals = productSignals,
            recommendations = recommendations
        )
    }
}
