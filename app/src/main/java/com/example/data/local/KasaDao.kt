package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import java.util.UUID
import kotlin.math.abs

private fun atomicRemoteId(prefix: String): String =
    "${prefix}_${UUID.randomUUID().toString().replace("-", "").take(16)}"

@Dao
interface CustomerDao {
    @Query("SELECT * FROM customers ORDER BY name ASC")
    fun observeAll(): Flow<List<CustomerEntity>>

    @Query("SELECT * FROM customers ORDER BY id ASC")
    suspend fun getAllNow(): List<CustomerEntity>

    @Query("SELECT * FROM customers WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): CustomerEntity?

    @Query("SELECT * FROM customers WHERE remote_id = :remoteId LIMIT 1")
    suspend fun findByRemoteId(remoteId: String): CustomerEntity?

    @Query("SELECT * FROM customers WHERE status = 'POTENTIAL' ORDER BY updated_at DESC")
    suspend fun getPotentialLeads(): List<CustomerEntity>

    @Query("SELECT * FROM customers WHERE is_synced = 0")
    suspend fun getUnsynced(): List<CustomerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(customer: CustomerEntity): Long

    @Update
    suspend fun update(customer: CustomerEntity)

    @Query("UPDATE customers SET loyalty_points = loyalty_points + :pointsDelta, is_synced = 0, updated_at = :updatedAt WHERE id = :customerId")
    suspend fun addLoyaltyPoints(customerId: Long, pointsDelta: Int, updatedAt: Long)

    @Query("UPDATE customers SET status = 'ACTIVE', is_synced = 0, updated_at = :updatedAt WHERE id = :customerId AND status = 'POTENTIAL'")
    suspend fun promotePotentialToActive(customerId: Long, updatedAt: Long)

    @Query("UPDATE customers SET status = :status, is_synced = 0, updated_at = :updatedAt WHERE id = :customerId")
    suspend fun updateStatus(customerId: Long, status: String, updatedAt: Long)

    @Query("UPDATE customers SET is_synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)

    @Query("UPDATE customers SET is_synced = 1, remote_id = :remoteId WHERE id = :id")
    suspend fun markSyncedWithRemoteId(id: Long, remoteId: String)
}

@Dao
interface ProductDao {
    @Query("SELECT * FROM products ORDER BY name ASC")
    fun observeAll(): Flow<List<ProductEntity>>

    @Query("SELECT * FROM products ORDER BY id ASC")
    suspend fun getAllNow(): List<ProductEntity>

    @Query("SELECT * FROM products WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ProductEntity?

    @Query("SELECT * FROM products WHERE remote_id = :remoteId LIMIT 1")
    suspend fun findByRemoteId(remoteId: String): ProductEntity?

    @Query("SELECT * FROM products WHERE is_synced = 0")
    suspend fun getUnsynced(): List<ProductEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(product: ProductEntity): Long

    @Update
    suspend fun update(product: ProductEntity)

    @Delete
    suspend fun delete(product: ProductEntity)

    @Query("UPDATE products SET stock_quantity = :newStock, is_synced = 0, updated_at = :updatedAt WHERE id = :productId")
    suspend fun updateStock(productId: Long, newStock: Int, updatedAt: Long)

    @Query("UPDATE products SET is_synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)

    @Query("UPDATE products SET is_synced = 1, remote_id = :remoteId WHERE id = :id")
    suspend fun markSyncedWithRemoteId(id: Long, remoteId: String)

    @Transaction
    suspend fun adjustStockAtomic(
        productId: Long,
        newStock: Int,
        reason: String,
        note: String,
        nowMillis: Long,
        stockMovementDao: StockMovementDao
    ) {
        val product = getById(productId) ?: throw IllegalStateException("Product not found")
        require(newStock >= 0) { "Stock cannot be negative" }
        val delta = newStock - product.stockQuantity
        updateStock(productId, newStock, nowMillis)
        stockMovementDao.insert(
            StockMovementEntity(
                productId = product.id,
                productName = product.name,
                delta = delta,
                quantityBefore = product.stockQuantity,
                quantityAfter = newStock,
                reason = reason,
                note = note,
                createdAt = nowMillis,
                isSynced = false,
                remoteId = atomicRemoteId("sm")
            )
        )
    }
}

@Dao
interface SaleDao {
    @Query("SELECT * FROM sales ORDER BY created_at DESC")
    fun observeAll(): Flow<List<SaleEntity>>

    @Query("SELECT * FROM sales ORDER BY id ASC")
    suspend fun getAllNow(): List<SaleEntity>

    @Query("SELECT * FROM sales WHERE type = 'INSTALLMENT' AND remaining_amount > 0.0 AND is_cancelled = 0 ORDER BY due_date ASC, created_at DESC")
    fun observeActiveInstallments(): Flow<List<SaleEntity>>

    @Query("SELECT * FROM sales WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): SaleEntity?

    @Query("SELECT * FROM sales WHERE remote_id = :remoteId LIMIT 1")
    suspend fun findByRemoteId(remoteId: String): SaleEntity?

    @Query("SELECT * FROM sales WHERE day_key = :dayKey AND is_cancelled = 0")
    suspend fun getByDay(dayKey: String): List<SaleEntity>

    @Query("SELECT * FROM sales WHERE is_synced = 0")
    suspend fun getUnsynced(): List<SaleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSale(sale: SaleEntity): Long

    @Update
    suspend fun updateSale(sale: SaleEntity)

    @Query("UPDATE sales SET is_synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)

    @Query("UPDATE sales SET is_synced = 1, remote_id = :remoteId WHERE id = :id")
    suspend fun markSyncedWithRemoteId(id: Long, remoteId: String)

    @Transaction
    suspend fun recordSaleAndDecrementStock(
        sale: SaleEntity,
        productDao: ProductDao,
        paymentDao: PaymentDao,
        customerDao: CustomerDao,
        loyaltyPointsAwarded: Int,
        dayKey: String
    ): Long {
        val product = productDao.getById(sale.productId)
            ?: throw IllegalStateException("Product not found")
        require(product.stockQuantity >= sale.quantity) { "Insufficient stock" }
        val newStock = product.stockQuantity - sale.quantity
        productDao.updateStock(product.id, newStock, sale.createdAt)
        val saleId = insertSale(sale)
        if (sale.paidAmount > 0.0) {
            paymentDao.insert(
                PaymentEntity(
                    saleId = saleId,
                    customerName = sale.customerName,
                    amount = sale.paidAmount,
                    discountApplied = 0.0,
                    currency = sale.currency,
                    paymentDate = sale.createdAt,
                    dayKey = dayKey,
                    isSynced = false,
                    remoteId = atomicRemoteId("inst")
                )
            )
        }
        customerDao.promotePotentialToActive(sale.customerId, sale.createdAt)
        if (loyaltyPointsAwarded > 0) {
            customerDao.addLoyaltyPoints(sale.customerId, loyaltyPointsAwarded, sale.createdAt)
        }
        return saleId
    }

    @Transaction
    suspend fun recordSaleFullAtomic(
        sale: SaleEntity,
        productDao: ProductDao,
        paymentDao: PaymentDao,
        customerDao: CustomerDao,
        stockMovementDao: StockMovementDao,
        scheduleDao: InstallmentScheduleDao,
        transactionDao: TransactionDao,
        loyaltyPointsAwarded: Int,
        dayKey: String,
        schedules: List<InstallmentScheduleEntity>
    ): Long {
        require(sale.customerId > 0L) { "Client requis pour toute facture et échéancier" }
        if (sale.remoteId.isNotBlank()) {
            findByRemoteId(sale.remoteId)?.let { return it.id }
        }
        val product = productDao.getById(sale.productId)
            ?: throw IllegalStateException("Product not found")
        require(product.stockQuantity >= sale.quantity) { "Insufficient stock" }
        val newStock = product.stockQuantity - sale.quantity
        productDao.updateStock(product.id, newStock, sale.createdAt)
        val saleId = insertSale(sale)

        stockMovementDao.insert(
            StockMovementEntity(
                productId = product.id,
                productName = product.name,
                delta = -sale.quantity,
                quantityBefore = product.stockQuantity,
                quantityAfter = newStock,
                reason = StockMovementReason.SALE,
                note = "Vente #$saleId (${sale.customerName})",
                createdAt = sale.createdAt,
                isSynced = false,
                remoteId = atomicRemoteId("sm")
            )
        )

        if (sale.paidAmount > 0.0) {
            paymentDao.insert(
                PaymentEntity(
                    saleId = saleId,
                    customerName = sale.customerName,
                    amount = sale.paidAmount,
                    discountApplied = 0.0,
                    currency = sale.currency,
                    paymentDate = sale.createdAt,
                    dayKey = dayKey,
                    isSynced = false,
                    remoteId = atomicRemoteId("inst")
                )
            )
            val txCurr = if (sale.currency == CurrencyCode.USD) CurrencyType.USD else CurrencyType.CDF
            val txChannel = if (sale.currency == CurrencyCode.USD) PaymentChannel.CASH_USD else PaymentChannel.CASH_CDF
            transactionDao.insertTransaction(
                TransactionEntity(
                    type = TransactionType.SALE,
                    amount = sale.paidAmount,
                    currency = txCurr,
                    paymentChannel = txChannel,
                    customerName = sale.customerName,
                    costOfGoods = product.unitCost(sale.currency) * sale.quantity,
                    description = "Vente #$saleId: ${product.name} (x${sale.quantity})",
                    timestamp = sale.createdAt,
                    syncStatus = SyncStatus.PENDING
                )
            )
        }

        if (schedules.isNotEmpty()) {
            val invoiceNumber = "#KN-$saleId"
            scheduleDao.insertAll(
                schedules.map { item ->
                    item.copy(
                        saleId = saleId,
                        customerId = sale.customerId,
                        invoiceNumber = invoiceNumber,
                        originalDueDate = if (item.originalDueDate > 0L) item.originalDueDate else item.dueDate,
                        updatedAt = sale.createdAt,
                        remoteId = item.remoteId.ifBlank { atomicRemoteId("sch") }
                    )
                }
            )
        }

        customerDao.promotePotentialToActive(sale.customerId, sale.createdAt)
        if (sale.type == SaleType.INSTALLMENT && sale.remainingAmount > 0.001) {
            val cust = customerDao.getById(sale.customerId)
            if (cust != null && cust.status != CustomerStatus.OVERDUE) {
                customerDao.updateStatus(sale.customerId, CustomerStatus.INSTALLMENT, sale.createdAt)
            }
        }
        if (loyaltyPointsAwarded > 0) {
            customerDao.addLoyaltyPoints(sale.customerId, loyaltyPointsAwarded, sale.createdAt)
        }
        return saleId
    }

    @Transaction
    suspend fun receiveInstallmentPaymentAtomic(
        saleId: Long,
        expectedSale: SaleEntity,
        updatedSale: SaleEntity,
        payment: PaymentEntity,
        paymentChannel: PaymentChannel,
        loyaltyPointsAwarded: Int,
        nowMillis: Long,
        creditedToBalance: Double,
        paymentDao: PaymentDao,
        transactionDao: TransactionDao,
        customerDao: CustomerDao,
        scheduleDao: InstallmentScheduleDao,
        targetScheduleId: Long? = null
    ): PaymentEntity {
        if (payment.remoteId.isNotBlank()) {
            paymentDao.findByRemoteId(payment.remoteId)?.let { return it }
        }
        val currentSale = getById(saleId)
            ?: throw IllegalStateException("Vente introuvable")
        require(!currentSale.isCancelled) { "Vente annulée : encaissement refusé" }
        require(currentSale.currency == expectedSale.currency) {
            "La devise de la vente a changé : encaissement refusé"
        }
        require(
            abs(currentSale.remainingAmount - expectedSale.remainingAmount) <= 0.001 &&
                abs(currentSale.paidAmount - expectedSale.paidAmount) <= 0.001
        ) {
            "Le solde de cette vente a changé. Actualisez la vente avant d'enregistrer le paiement."
        }
        require(updatedSale.remainingAmount >= 0.0 && updatedSale.paidAmount <= updatedSale.totalPrice + 0.001) {
            "Mise à jour du solde invalide"
        }
        updateSale(updatedSale)
        val paymentId = paymentDao.insert(payment)
        val finalPayment = payment.copy(id = paymentId)

        val txCurr = if (updatedSale.currency == CurrencyCode.USD) CurrencyType.USD else CurrencyType.CDF
        transactionDao.insertTransaction(
            TransactionEntity(
                type = TransactionType.COLLECTION,
                amount = payment.amount,
                currency = txCurr,
                paymentChannel = paymentChannel,
                customerName = updatedSale.customerName,
                description = "Encaissement #REC-$paymentId vente #$saleId: ${updatedSale.productName}",
                timestamp = nowMillis,
                syncStatus = SyncStatus.PENDING
            )
        )

        var toAllocate = creditedToBalance
        val schedules = scheduleDao.getForSale(saleId).let { list ->
            if (targetScheduleId != null) {
                list.sortedWith(
                    compareBy<InstallmentScheduleEntity> { if (it.id == targetScheduleId) 0 else 1 }
                        .thenBy { it.installmentNumber }
                )
            } else {
                list
            }
        }
        for (item in schedules) {
            if (toAllocate <= 0.0001) break
            val itemRemaining = (item.amountDue - item.amountPaid).coerceAtLeast(0.0)
            if (itemRemaining <= 0.0001 ||
                item.status == InstallmentScheduleStatus.PAID ||
                item.status == InstallmentScheduleStatus.CANCELLED
            ) continue
            val alloc = toAllocate.coerceAtMost(itemRemaining)
            val newPaidItem = item.amountPaid + alloc
            val newStatus = if (newPaidItem >= item.amountDue - 0.01) {
                InstallmentScheduleStatus.PAID
            } else {
                InstallmentScheduleStatus.PARTIALLY_PAID
            }
            scheduleDao.update(
                item.copy(
                    amountPaid = newPaidItem,
                    status = newStatus,
                    paidAt = nowMillis,
                    updatedAt = nowMillis,
                    isSynced = false
                )
            )
            toAllocate -= alloc
        }

        if (loyaltyPointsAwarded > 0) {
            customerDao.addLoyaltyPoints(updatedSale.customerId, loyaltyPointsAwarded, nowMillis)
        }

        return finalPayment
    }

    @Transaction
    suspend fun cancelSaleWithRestockAtomic(
        saleId: Long,
        reason: String,
        actorName: String,
        nowMillis: Long,
        dayKey: String,
        productDao: ProductDao,
        paymentDao: PaymentDao,
        stockMovementDao: StockMovementDao,
        scheduleDao: InstallmentScheduleDao,
        expenseDao: ExpenseDao,
        transactionDao: TransactionDao,
        chatDao: ChatDao
    ): SaleEntity {
        val sale = getById(saleId) ?: throw IllegalStateException("Vente introuvable")
        require(!sale.isCancelled) { "Cette vente est déjà annulée" }

        val cancelledSale = sale.copy(
            isCancelled = true,
            cancellationReason = reason.trim(),
            cancelledAt = nowMillis,
            isSynced = false
        )
        updateSale(cancelledSale)
        scheduleDao.cancelForSale(saleId, nowMillis)

        val product = productDao.getById(sale.productId)
        if (product != null) {
            val newStock = product.stockQuantity + sale.quantity
            productDao.updateStock(product.id, newStock, nowMillis)
            stockMovementDao.insert(
                StockMovementEntity(
                    productId = product.id,
                    productName = product.name,
                    delta = sale.quantity,
                    quantityBefore = product.stockQuantity,
                    quantityAfter = newStock,
                    reason = StockMovementReason.RETURN,
                    note = "Annulation vente #$saleId: $reason",
                    createdAt = nowMillis,
                    isSynced = false,
                    remoteId = atomicRemoteId("sm")
                )
            )
        }

        val recordedDiscounts = paymentDao.getForSaleNow(saleId)
            .sumOf { it.discountApplied.coerceAtLeast(0.0) }
        val netCashToRefund = (sale.paidAmount - recordedDiscounts).coerceIn(0.0, sale.paidAmount)

        if (netCashToRefund > 0.0) {
            val txCurr = if (sale.currency == CurrencyCode.USD) CurrencyType.USD else CurrencyType.CDF
            val txChannel = if (sale.currency == CurrencyCode.USD) PaymentChannel.CASH_USD else PaymentChannel.CASH_CDF
            expenseDao.insert(
                ExpenseEntity(
                    title = "Remboursement annulation #KN-$saleId",
                    amount = netCashToRefund,
                    currency = sale.currency,
                    expenseDate = nowMillis,
                    dayKey = dayKey,
                    category = ExpenseCategory.REFUND,
                    responsibleName = actorName,
                    note = reason.trim(),
                    isSynced = false,
                    remoteId = atomicRemoteId("exp")
                )
            )
            transactionDao.insertTransaction(
                TransactionEntity(
                    type = TransactionType.EXPENSE,
                    amount = netCashToRefund,
                    currency = txCurr,
                    paymentChannel = txChannel,
                    customerName = sale.customerName,
                    description = "Remboursement annulation #KN-$saleId ($reason)",
                    timestamp = nowMillis,
                    syncStatus = SyncStatus.PENDING
                )
            )
        }

        chatDao.insert(
            ChatEntity(
                remoteId = "audit_sale_cancel_${saleId}_$nowMillis",
                senderRole = "OWNER",
                senderName = actorName,
                text = "[AUDIT] Vente #KN-$saleId annulée par $actorName. Restock +${sale.quantity}. Motif: $reason",
                createdAt = nowMillis,
                isSynced = false
            )
        )
        return cancelledSale
    }
}

@Dao
interface PaymentDao {
    @Query("SELECT * FROM payments ORDER BY payment_date DESC")
    fun observeAll(): Flow<List<PaymentEntity>>

    @Query("SELECT * FROM payments ORDER BY id ASC")
    suspend fun getAllNow(): List<PaymentEntity>

    @Query("SELECT * FROM payments WHERE sale_id = :saleId ORDER BY payment_date DESC")
    fun observeForSale(saleId: Long): Flow<List<PaymentEntity>>

    @Query("SELECT * FROM payments WHERE sale_id = :saleId ORDER BY payment_date DESC")
    suspend fun getForSaleNow(saleId: Long): List<PaymentEntity>

    @Query("SELECT * FROM payments WHERE day_key = :dayKey")
    suspend fun getByDay(dayKey: String): List<PaymentEntity>

    @Query("SELECT * FROM payments WHERE remote_id = :remoteId LIMIT 1")
    suspend fun findByRemoteId(remoteId: String): PaymentEntity?

    @Query("SELECT * FROM payments WHERE is_synced = 0")
    suspend fun getUnsynced(): List<PaymentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(payment: PaymentEntity): Long

    @Query("UPDATE payments SET is_synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)

    @Query("UPDATE payments SET is_synced = 1, remote_id = :remoteId WHERE id = :id")
    suspend fun markSyncedWithRemoteId(id: Long, remoteId: String)
}

@Dao
interface ExpenseDao {
    @Query("SELECT * FROM expenses ORDER BY expense_date DESC")
    fun observeAll(): Flow<List<ExpenseEntity>>

    @Query("SELECT * FROM expenses ORDER BY id ASC")
    suspend fun getAllNow(): List<ExpenseEntity>

    @Query("SELECT * FROM expenses WHERE day_key = :dayKey")
    suspend fun getByDay(dayKey: String): List<ExpenseEntity>

    @Query("SELECT * FROM expenses WHERE remote_id = :remoteId LIMIT 1")
    suspend fun findByRemoteId(remoteId: String): ExpenseEntity?

    @Query("SELECT * FROM expenses WHERE is_synced = 0")
    suspend fun getUnsynced(): List<ExpenseEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(expense: ExpenseEntity): Long

    @Query("UPDATE expenses SET is_synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)

    @Query("UPDATE expenses SET is_synced = 1, remote_id = :remoteId WHERE id = :id")
    suspend fun markSyncedWithRemoteId(id: Long, remoteId: String)

    @Transaction
    suspend fun recordExpenseAtomic(
        expense: ExpenseEntity,
        transactionDao: TransactionDao
    ): Long {
        val id = insert(expense)
        val txCurr = if (expense.currency == CurrencyCode.USD) CurrencyType.USD else CurrencyType.CDF
        val txChannel = if (expense.currency == CurrencyCode.USD) PaymentChannel.CASH_USD else PaymentChannel.CASH_CDF
        transactionDao.insertTransaction(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                amount = expense.amount,
                currency = txCurr,
                paymentChannel = txChannel,
                description = "[${expense.category}] ${expense.title}",
                timestamp = expense.expenseDate,
                syncStatus = SyncStatus.PENDING
            )
        )
        return id
    }
}

@Dao
interface ChatDao {
    @Query("SELECT * FROM chat_messages ORDER BY created_at ASC")
    fun observeAll(): Flow<List<ChatEntity>>

    @Query("SELECT * FROM chat_messages WHERE remote_id = :remoteId LIMIT 1")
    suspend fun findByRemoteId(remoteId: String): ChatEntity?

    @Query("SELECT * FROM chat_messages WHERE is_synced = 0")
    suspend fun getUnsynced(): List<ChatEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: ChatEntity): Long

    @Query("UPDATE chat_messages SET is_synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)

    @Query("UPDATE chat_messages SET is_synced = 1, remote_id = :remoteId WHERE id = :id")
    suspend fun markSyncedWithRemoteId(id: Long, remoteId: String)

    @Query("UPDATE chat_messages SET is_synced = 1 WHERE remote_id = :remoteId")
    suspend fun markSyncedByRemoteId(remoteId: String)
}

@Dao
interface TransactionDao {
    @Insert
    suspend fun insertTransaction(transaction: TransactionEntity)

    @Query("SELECT * FROM transactions ORDER BY timestamp DESC")
    fun getAllTransactions(): Flow<List<TransactionEntity>>

    // Actual USD liquidity = (Sales + Collections) - Expenses
    @Query(
        """
        SELECT COALESCE(SUM(CASE WHEN type = 'EXPENSE' THEN -amount ELSE amount END), 0.0)
        FROM transactions
        WHERE currency = 'USD'
        """
    )
    fun getCashBalanceUSD(): Flow<Double?>

    // Actual CDF liquidity = (Sales + Collections) - Expenses
    @Query(
        """
        SELECT COALESCE(SUM(CASE WHEN type = 'EXPENSE' THEN -amount ELSE amount END), 0.0)
        FROM transactions
        WHERE currency = 'CDF'
        """
    )
    fun getCashBalanceCDF(): Flow<Double?>

    @Query("SELECT COALESCE(SUM(amount), 0.0) FROM transactions WHERE type = 'SALE' AND currency = 'USD'")
    fun getTotalSalesUSD(): Flow<Double?>

    @Query("SELECT COALESCE(SUM(amount), 0.0) FROM transactions WHERE type = 'EXPENSE' AND currency = 'USD'")
    fun getTotalExpensesUSD(): Flow<Double?>

    @Query("SELECT COALESCE(SUM(amount), 0.0) FROM transactions WHERE type = 'SALE' AND currency = 'CDF'")
    fun getTotalSalesCDF(): Flow<Double?>

    @Query("SELECT COALESCE(SUM(amount), 0.0) FROM transactions WHERE type = 'EXPENSE' AND currency = 'CDF'")
    fun getTotalExpensesCDF(): Flow<Double?>

    @Query("SELECT COALESCE(SUM(amount), 0.0) FROM transactions WHERE type = 'COLLECTION' AND currency = 'USD'")
    fun getTotalCollectionsUSD(): Flow<Double?>

    @Query("SELECT COALESCE(SUM(amount), 0.0) FROM transactions WHERE type = 'COLLECTION' AND currency = 'CDF'")
    fun getTotalCollectionsCDF(): Flow<Double?>

    @Query("SELECT * FROM transactions WHERE currency = :currency ORDER BY timestamp DESC")
    fun getTransactionsByCurrency(currency: CurrencyType): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE syncStatus = 'PENDING'")
    suspend fun getPendingTransactions(): List<TransactionEntity>

    @Query("UPDATE transactions SET syncStatus = 'SYNCED' WHERE id IN (:ids)")
    suspend fun markTransactionsSynced(ids: List<Long>)
}

@Dao
interface WorkShiftDao {
    @Query("SELECT * FROM work_shifts ORDER BY check_in_millis DESC")
    fun observeAll(): Flow<List<WorkShiftEntity>>

    @Query("SELECT * FROM work_shifts WHERE date_key = :dateKey ORDER BY check_in_millis DESC")
    suspend fun getByDate(dateKey: String): List<WorkShiftEntity>

    @Query("SELECT * FROM work_shifts WHERE remote_id = :remoteId LIMIT 1")
    suspend fun findByRemoteId(remoteId: String): WorkShiftEntity?

    @Query("SELECT * FROM work_shifts WHERE is_synced = 0")
    suspend fun getUnsynced(): List<WorkShiftEntity>

    @Query("SELECT * FROM work_shifts ORDER BY id ASC")
    suspend fun getAllNow(): List<WorkShiftEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(shift: WorkShiftEntity): Long

    @Update
    suspend fun update(shift: WorkShiftEntity)

    @Query("UPDATE work_shifts SET is_synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)

    @Query("UPDATE work_shifts SET is_synced = 1, remote_id = :remoteId WHERE id = :id")
    suspend fun markSyncedWithRemoteId(id: Long, remoteId: String)
}

@Dao
interface CashReconciliationDao {
    @Query("SELECT * FROM cash_reconciliations ORDER BY created_at DESC")
    fun observeAll(): Flow<List<CashReconciliationEntity>>

    @Query("SELECT * FROM cash_reconciliations WHERE remote_id = :remoteId LIMIT 1")
    suspend fun findByRemoteId(remoteId: String): CashReconciliationEntity?

    @Query("SELECT * FROM cash_reconciliations WHERE is_synced = 0")
    suspend fun getUnsynced(): List<CashReconciliationEntity>

    @Query("SELECT * FROM cash_reconciliations ORDER BY id ASC")
    suspend fun getAllNow(): List<CashReconciliationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(reconciliation: CashReconciliationEntity): Long

    @Query("UPDATE cash_reconciliations SET is_synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)

    @Query("UPDATE cash_reconciliations SET is_synced = 1, remote_id = :remoteId WHERE id = :id")
    suspend fun markSyncedWithRemoteId(id: Long, remoteId: String)
}

@Dao
interface StockMovementDao {
    @Query("SELECT * FROM stock_movements ORDER BY created_at DESC")
    fun observeAll(): Flow<List<StockMovementEntity>>

    @Query("SELECT * FROM stock_movements WHERE product_id = :productId ORDER BY created_at DESC")
    fun observeForProduct(productId: Long): Flow<List<StockMovementEntity>>

    @Query("SELECT * FROM stock_movements WHERE remote_id = :remoteId LIMIT 1")
    suspend fun findByRemoteId(remoteId: String): StockMovementEntity?

    @Query("SELECT * FROM stock_movements WHERE is_synced = 0")
    suspend fun getUnsynced(): List<StockMovementEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(movement: StockMovementEntity): Long

    @Query("UPDATE stock_movements SET is_synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)

    @Query("UPDATE stock_movements SET is_synced = 1, remote_id = :remoteId WHERE id = :id")
    suspend fun markSyncedWithRemoteId(id: Long, remoteId: String)
}

@Dao
interface InstallmentScheduleDao {
    @Query("SELECT * FROM installment_schedules ORDER BY due_date ASC, installment_number ASC")
    fun observeAll(): Flow<List<InstallmentScheduleEntity>>

    @Query("SELECT * FROM installment_schedules ORDER BY due_date ASC, installment_number ASC")
    suspend fun getAllNow(): List<InstallmentScheduleEntity>

    @Query("SELECT * FROM installment_schedules WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): InstallmentScheduleEntity?

    @Query("SELECT * FROM installment_schedules WHERE remote_id = :remoteId LIMIT 1")
    suspend fun findByRemoteId(remoteId: String): InstallmentScheduleEntity?

    @Query("SELECT * FROM installment_schedules WHERE sale_id = :saleId ORDER BY installment_number ASC")
    fun observeForSale(saleId: Long): Flow<List<InstallmentScheduleEntity>>

    @Query("SELECT * FROM installment_schedules WHERE sale_id = :saleId ORDER BY installment_number ASC")
    suspend fun getForSale(saleId: Long): List<InstallmentScheduleEntity>

    @Query("SELECT * FROM installment_schedules WHERE customer_id = :customerId ORDER BY due_date ASC, installment_number ASC")
    suspend fun getForCustomer(customerId: Long): List<InstallmentScheduleEntity>

    @Query("SELECT * FROM installment_schedules WHERE is_synced = 0")
    suspend fun getUnsynced(): List<InstallmentScheduleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: InstallmentScheduleEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<InstallmentScheduleEntity>)

    @Update
    suspend fun update(item: InstallmentScheduleEntity)

    @Query("UPDATE installment_schedules SET status = 'CANCELLED', updated_at = :updatedAt, is_synced = 0 WHERE sale_id = :saleId")
    suspend fun cancelForSale(saleId: Long, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE installment_schedules SET is_synced = 1, remote_id = :remoteId WHERE id = :id")
    suspend fun markSyncedWithRemoteId(id: Long, remoteId: String)
}

@Dao
interface InstallmentReminderDao {
    @Query("SELECT * FROM installment_reminders ORDER BY created_at DESC")
    fun observeAll(): Flow<List<InstallmentReminderEntity>>

    @Query("SELECT * FROM installment_reminders ORDER BY created_at DESC")
    suspend fun getAllNow(): List<InstallmentReminderEntity>

    @Query("SELECT * FROM installment_reminders WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): InstallmentReminderEntity?

    @Query("SELECT * FROM installment_reminders WHERE sale_id = :saleId ORDER BY created_at DESC")
    suspend fun getForSale(saleId: Long): List<InstallmentReminderEntity>

    @Query("SELECT * FROM installment_reminders WHERE dedup_key = :dedupKey LIMIT 1")
    suspend fun findByDedupKey(dedupKey: String): InstallmentReminderEntity?

    @Query("SELECT * FROM installment_reminders WHERE remote_id = :remoteId LIMIT 1")
    suspend fun findByRemoteId(remoteId: String): InstallmentReminderEntity?

    @Query("SELECT * FROM installment_reminders WHERE is_synced = 0")
    suspend fun getUnsynced(): List<InstallmentReminderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(reminder: InstallmentReminderEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(reminder: InstallmentReminderEntity): Long

    @Update
    suspend fun update(reminder: InstallmentReminderEntity)

    @Query("UPDATE installment_reminders SET status = 'CANCELLED', updated_at = :updatedAt, is_synced = 0 WHERE schedule_id = :scheduleId AND status IN ('PENDING_MANUAL', 'FAILED')")
    suspend fun cancelPendingForSchedule(scheduleId: Long, updatedAt: Long)

    @Query("UPDATE installment_reminders SET status = 'CANCELLED', updated_at = :updatedAt, is_synced = 0 WHERE sale_id = :saleId AND status IN ('PENDING_MANUAL', 'FAILED')")
    suspend fun cancelPendingForSale(saleId: Long, updatedAt: Long)

    @Query("UPDATE installment_reminders SET is_synced = 1, remote_id = :remoteId WHERE id = :id")
    suspend fun markSyncedWithRemoteId(id: Long, remoteId: String)
}

@Dao
interface AuditLogDao {
    @Query("SELECT * FROM audit_logs ORDER BY created_at DESC")
    fun observeAll(): Flow<List<AuditLogEntity>>

    @Query("SELECT * FROM audit_logs ORDER BY created_at DESC")
    suspend fun getAllNow(): List<AuditLogEntity>

    @Query("SELECT * FROM audit_logs WHERE is_synced = 0")
    suspend fun getUnsynced(): List<AuditLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: AuditLogEntity): Long

    @Query("UPDATE audit_logs SET is_synced = 1, remote_id = :remoteId WHERE id = :id")
    suspend fun markSyncedWithRemoteId(id: Long, remoteId: String)
}

@Dao
interface CurrencyExchangeDao {
    @Query("SELECT * FROM currency_exchanges ORDER BY created_at DESC")
    fun observeAll(): Flow<List<CurrencyExchangeEntity>>

    @Query("SELECT * FROM currency_exchanges WHERE remote_id = :remoteId LIMIT 1")
    suspend fun findByRemoteId(remoteId: String): CurrencyExchangeEntity?

    @Query("SELECT * FROM currency_exchanges WHERE is_synced = 0")
    suspend fun getUnsynced(): List<CurrencyExchangeEntity>

    @Query("SELECT * FROM currency_exchanges ORDER BY id ASC")
    suspend fun getAllNow(): List<CurrencyExchangeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(exchange: CurrencyExchangeEntity): Long

    @Query("UPDATE currency_exchanges SET is_synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)

    @Query("UPDATE currency_exchanges SET is_synced = 1, remote_id = :remoteId WHERE id = :id")
    suspend fun markSyncedWithRemoteId(id: Long, remoteId: String)

    @Transaction
    suspend fun recordExchangeAtomic(
        exchange: CurrencyExchangeEntity,
        transactionDao: TransactionDao
    ): Long {
        val id = insert(exchange)
        val outCurr = if (exchange.fromCurrency == CurrencyCode.USD) CurrencyType.USD else CurrencyType.CDF
        val outChannel = if (exchange.fromCurrency == CurrencyCode.USD) PaymentChannel.CASH_USD else PaymentChannel.CASH_CDF
        val inCurr = if (exchange.toCurrency == CurrencyCode.USD) CurrencyType.USD else CurrencyType.CDF
        val inChannel = if (exchange.toCurrency == CurrencyCode.USD) PaymentChannel.CASH_USD else PaymentChannel.CASH_CDF

        transactionDao.insertTransaction(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                amount = exchange.fromAmount,
                currency = outCurr,
                paymentChannel = outChannel,
                description = "Change #$id sortie (${exchange.fromCurrency} -> ${exchange.toCurrency} @ ${exchange.rate})",
                timestamp = exchange.createdAt,
                syncStatus = SyncStatus.PENDING
            )
        )
        transactionDao.insertTransaction(
            TransactionEntity(
                type = TransactionType.COLLECTION,
                amount = exchange.toAmount,
                currency = inCurr,
                paymentChannel = inChannel,
                description = "Change #$id entrée (${exchange.fromCurrency} -> ${exchange.toCurrency} @ ${exchange.rate})",
                timestamp = exchange.createdAt,
                syncStatus = SyncStatus.PENDING
            )
        )
        return id
    }
}

@Dao
interface SupplierDebtDao {
    @Query("SELECT * FROM supplier_debts ORDER BY CASE WHEN status = 'ACTIVE' THEN 0 ELSE 1 END, due_date ASC, created_at DESC")
    fun observeAll(): Flow<List<SupplierDebtEntity>>

    @Query("SELECT * FROM supplier_debts ORDER BY id ASC")
    suspend fun getAllNow(): List<SupplierDebtEntity>

    @Query("SELECT * FROM supplier_debts WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): SupplierDebtEntity?

    @Query("SELECT * FROM supplier_debts WHERE remote_id = :remoteId LIMIT 1")
    suspend fun findByRemoteId(remoteId: String): SupplierDebtEntity?

    @Query("SELECT * FROM supplier_debts WHERE is_synced = 0")
    suspend fun getUnsynced(): List<SupplierDebtEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(debt: SupplierDebtEntity): Long

    @Update
    suspend fun update(debt: SupplierDebtEntity)

    @Query("UPDATE supplier_debts SET is_synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)

    @Query("UPDATE supplier_debts SET is_synced = 1, remote_id = :remoteId WHERE id = :id")
    suspend fun markSyncedWithRemoteId(id: Long, remoteId: String)

    @Transaction
    suspend fun recordSupplierPaymentAtomic(
        debtId: Long,
        amount: Double,
        actorName: String,
        note: String,
        nowMillis: Long,
        dayKey: String,
        expenseDao: ExpenseDao,
        transactionDao: TransactionDao
    ): SupplierDebtEntity {
        val debt = getById(debtId) ?: throw IllegalStateException("Dette fournisseur introuvable")
        require(debt.status == SupplierDebtStatus.ACTIVE && debt.remainingAmount > 0.0) {
            "Cette dette fournisseur est déjà réglée"
        }
        require(amount > 0.0 && amount <= debt.remainingAmount + 0.0001) {
            "Montant invalide pour le règlement fournisseur"
        }
        val applied = amount.coerceAtMost(debt.remainingAmount)
        val newPaid = debt.paidAmount + applied
        val newRemaining = (debt.remainingAmount - applied).coerceAtLeast(0.0)
        val newStatus = if (newRemaining <= 0.0001) SupplierDebtStatus.PAID else SupplierDebtStatus.ACTIVE

        val updated = debt.copy(
            paidAmount = newPaid,
            remainingAmount = newRemaining,
            status = newStatus,
            updatedAt = nowMillis,
            isSynced = false
        )
        update(updated)

        val detailNote = note.trim().ifBlank { "Règlement fournisseur ${debt.supplierName}" }
        expenseDao.recordExpenseAtomic(
            expense = ExpenseEntity(
                title = "Paiement fournisseur: ${debt.supplierName}",
                amount = applied,
                currency = debt.currency,
                expenseDate = nowMillis,
                dayKey = dayKey,
                category = ExpenseCategory.SUPPLIES,
                responsibleName = actorName,
                note = detailNote,
                isSynced = false,
                remoteId = atomicRemoteId("exp")
            ),
            transactionDao = transactionDao
        )
        return updated
    }
}

