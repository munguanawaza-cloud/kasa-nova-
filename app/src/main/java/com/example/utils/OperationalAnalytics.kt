package com.example.utils

import com.example.data.local.CurrencyCode
import com.example.data.local.ExpenseCategory
import com.example.data.local.ExpenseEntity
import com.example.data.local.SaleEntity
import kotlin.math.abs

enum class ReconciliationStatus {
    PENDING,
    MATCHED,
    DISCREPANCY
}

data class ContributionMetrics(
    val grossProfitUsd: Double,
    val fieldExpensesUsd: Double,
    val contributionMarginUsd: Double,
    val grossProfitCdf: Double,
    val fieldExpensesCdf: Double,
    val contributionMarginCdf: Double,
    val workedHours: Double,
    val hourlyMarginUsd: Double,
    val hourlyMarginCdf: Double
)

data class ReconciliationEvaluation(
    val differenceUsd: Double,
    val differenceCdf: Double,
    val status: ReconciliationStatus
)

object OperationalAnalytics {

    fun computeContributionMetrics(
        sales: List<SaleEntity>,
        expenses: List<ExpenseEntity>,
        dayKey: String,
        workedHours: Double
    ): ContributionMetrics {
        val daySales = sales.filter { it.dayKey == dayKey && !it.isCancelled }
        val dayExpenses = expenses.filter { it.dayKey == dayKey && it.category != ExpenseCategory.REFUND }

        val grossProfitUsd = daySales
            .filter { it.currency == CurrencyCode.USD }
            .sumOf { it.profitAmount }
        val fieldExpensesUsd = dayExpenses
            .filter { it.currency == CurrencyCode.USD }
            .sumOf { it.amount }
        val contributionMarginUsd = grossProfitUsd - fieldExpensesUsd

        val grossProfitCdf = daySales
            .filter { it.currency == CurrencyCode.CDF }
            .sumOf { it.profitAmount }
        val fieldExpensesCdf = dayExpenses
            .filter { it.currency == CurrencyCode.CDF }
            .sumOf { it.amount }
        val contributionMarginCdf = grossProfitCdf - fieldExpensesCdf

        val safeHours = workedHours.coerceAtLeast(0.0)
        val hourlyMarginUsd = if (safeHours > 0.01) contributionMarginUsd / safeHours else 0.0
        val hourlyMarginCdf = if (safeHours > 0.01) contributionMarginCdf / safeHours else 0.0

        return ContributionMetrics(
            grossProfitUsd = grossProfitUsd,
            fieldExpensesUsd = fieldExpensesUsd,
            contributionMarginUsd = contributionMarginUsd,
            grossProfitCdf = grossProfitCdf,
            fieldExpensesCdf = fieldExpensesCdf,
            contributionMarginCdf = contributionMarginCdf,
            workedHours = safeHours,
            hourlyMarginUsd = hourlyMarginUsd,
            hourlyMarginCdf = hourlyMarginCdf
        )
    }

    fun evaluateReconciliation(
        expectedUsd: Double,
        actualUsd: Double,
        expectedCdf: Double,
        actualCdf: Double
    ): ReconciliationEvaluation {
        val diffUsd = actualUsd - expectedUsd
        val diffCdf = actualCdf - expectedCdf
        val usdMatched = abs(diffUsd) < 0.01
        val cdfMatched = abs(diffCdf) < 1.0
        val status = if (usdMatched && cdfMatched) {
            ReconciliationStatus.MATCHED
        } else {
            ReconciliationStatus.DISCREPANCY
        }
        return ReconciliationEvaluation(
            differenceUsd = diffUsd,
            differenceCdf = diffCdf,
            status = status
        )
    }

    fun extractCustomerZone(address: String): String {
        val normalized = address.trim()
        if (normalized.isEmpty()) return "Autre"
        val lower = normalized.lowercase()
        return when {
            lower.contains("lumumba") -> "Lumumba"
            lower.contains("manika") -> "Manika"
            lower.contains("dilala") -> "Dilala"
            lower.contains("golf") || lower.contains("istm") -> "Golf / ISTM"
            lower.contains("mutoshi") -> "Mutoshi"
            lower.contains("joli") -> "Joli Site"
            lower.contains("mwangeji") -> "Mwangeji"
            lower.contains("kanina") -> "Kanina"
            lower.contains("kasulo") -> "Kasulo"
            lower.contains("kolwezi") -> {
                val cleaned = normalized
                    .replace("Kolwezi", "", ignoreCase = true)
                    .replace(",", " ")
                    .trim()
                cleaned.ifEmpty { "Kolwezi Centre" }
            }
            else -> normalized.substringBefore(",").trim().ifEmpty { "Autre" }
        }
    }
}
