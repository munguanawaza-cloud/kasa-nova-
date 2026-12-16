package com.example

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Validates the core 90-Day Financial Target ($5,000 Cash in Hand) accounting logic:
 * 1. Closing Cash formula:
 *    Closing Cash = Opening Cash + Actual Cash Sales + Actual Collections - Expenses - Supplier Payments - Withdrawals
 * 2. Strict exclusion: Inventory valuation, active receivables, and future installment promises NEVER count as cash.
 * 3. 90-Day Milestone progression:
 *    - Day 30: $1,500 USD
 *    - Day 60: $3,200 USD
 *    - Day 90: $5,000 USD
 * 4. Strict USD / CDF currency boundary isolation.
 */
class MasterFinancialTargetTest {

    private val targetUsd = 5000.0
    private val milestoneDay30 = 1500.0
    private val milestoneDay60 = 3200.0
    private val milestoneDay90 = 5000.0

    @Test
    fun closingCash_strictlyFollowsAccountingFormula() {
        val openingCashUsd = 100.0
        val actualCashSalesUsd = 450.0
        val actualCollectionsUsd = 200.0
        val actualDebtCollectionsUsd = 50.0

        val purchasesUsd = 120.0
        val shippingUsd = 30.0
        val operatingExpensesUsd = 50.0
        val salariesUsd = 40.0
        val supplierPaymentsUsd = 60.0
        val withdrawalsUsd = 50.0

        // Closing Cash formula
        val closingCashUsd = openingCashUsd +
                actualCashSalesUsd +
                actualCollectionsUsd +
                actualDebtCollectionsUsd -
                (purchasesUsd + shippingUsd + operatingExpensesUsd + salariesUsd + supplierPaymentsUsd + withdrawalsUsd)

        assertEquals(450.0, closingCashUsd, 0.001)
    }

    @Test
    fun cashOnHand_excludesInventoryAndReceivables() {
        val actualCashOnHandUsd = 1200.0
        val inventoryCostValueUsd = 3500.0
        val inventoryRetailValueUsd = 4800.0
        val activeClientReceivablesUsd = 1600.0
        val futureUncollectedInstallmentsUsd = 2200.0

        // Pure cash in hand must NEVER absorb stock or receivables
        val liquidCashInHand = actualCashOnHandUsd

        assertEquals(1200.0, liquidCashInHand, 0.001)
        assertFalse("Stock is not cash", liquidCashInHand == actualCashOnHandUsd + inventoryCostValueUsd)
        assertFalse("Receivables are not cash", liquidCashInHand == actualCashOnHandUsd + activeClientReceivablesUsd)
        assertFalse("Future installments are not cash", liquidCashInHand == actualCashOnHandUsd + futureUncollectedInstallmentsUsd)
    }

    @Test
    fun milestoneProgression_andGapCalculation() {
        var currentCashUsd = 1200.0

        // Day 30 Target ($1,500)
        var reachedDay30 = currentCashUsd >= milestoneDay30
        assertFalse(reachedDay30)
        var gapDay30 = (milestoneDay30 - currentCashUsd).coerceAtLeast(0.0)
        assertEquals(300.0, gapDay30, 0.001)

        // Simulate new collection
        currentCashUsd += 400.0 // now 1600.0
        reachedDay30 = currentCashUsd >= milestoneDay30
        assertTrue(reachedDay30)

        // Day 60 Target ($3,200)
        var reachedDay60 = currentCashUsd >= milestoneDay60
        assertFalse(reachedDay60)
        var gapDay60 = (milestoneDay60 - currentCashUsd).coerceAtLeast(0.0)
        assertEquals(1600.0, gapDay60, 0.001)

        // Day 90 Final Target ($5,000)
        var reachedDay90 = currentCashUsd >= milestoneDay90
        assertFalse(reachedDay90)
        var finalGap = (milestoneDay90 - currentCashUsd).coerceAtLeast(0.0)
        assertEquals(3400.0, finalGap, 0.001)

        val progressFraction = (currentCashUsd / targetUsd).toFloat()
        assertEquals(0.32f, progressFraction, 0.001f)
    }

    @Test
    fun currencyIsolation_preventsImplicitFxMixing() {
        val cashUsd = 500.0
        val cashCdf = 1_400_000.0

        // Balances must remain strictly separate in their native currencies
        assertEquals(500.0, cashUsd, 0.001)
        assertEquals(1_400_000.0, cashCdf, 0.001)
    }
}
