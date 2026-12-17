package com.example.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object SaleType {
    const val CASH = "CASH"
    const val INSTALLMENT = "INSTALLMENT"
}

object CurrencyCode {
    const val USD = "USD"
    const val CDF = "CDF"
}

object CustomerSource {
    const val FACEBOOK = "Facebook"
    const val TIKTOK = "TikTok"
    const val WHATSAPP = "WhatsApp"
    const val REFERRAL = "Referral"

    val ALL = listOf(FACEBOOK, TIKTOK, WHATSAPP, REFERRAL)
}

object CustomerStatus {
    const val NEW = "NEW"
    const val ACTIVE = "ACTIVE"
    const val POTENTIAL = "POTENTIAL"
    const val INSTALLMENT = "INSTALLMENT"
    const val OVERDUE = "OVERDUE"
    const val COMPLETED = "COMPLETED"
    const val INACTIVE = "INACTIVE"
}

object ProductCategory {
    const val CUISINE = "Cuisine"
    const val BEAUTE = "Beauté"
    const val MAISON = "Maison"

    val ALL = listOf(CUISINE, BEAUTE, MAISON)
}

object ExpenseCategory {
    const val FUEL = "Carburant"
    const val DELIVERY = "Livraison"
    const val RENT = "Loyer"
    const val SUPPLIES = "Fournitures"
    const val TELECOM = "Communication"
    const val PAYROLL = "Salaires"
    const val EXCHANGE = "Change"
    const val REFUND = "Remboursement"
    const val OTHER = "Autre"

    val ALL = listOf(FUEL, DELIVERY, RENT, SUPPLIES, TELECOM, PAYROLL, OTHER)
}

object StockMovementReason {
    const val SALE = "SALE"
    const val RETURN = "RETURN"
    const val RESTOCK = "RESTOCK"
    const val ADJUSTMENT = "ADJUSTMENT"
}

@Entity(
    tableName = "customers",
    indices = [
        Index(value = ["is_synced"], name = "idx_customers_is_synced"),
        Index(value = ["phone"], name = "idx_customers_phone")
    ]
)
data class CustomerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val phone: String,
    val address: String,
    @ColumnInfo(name = "gps_lat") val gpsLat: Double = -10.7167,
    @ColumnInfo(name = "gps_lng") val gpsLng: Double = 25.4667,
    val source: String = CustomerSource.WHATSAPP,
    val status: String = CustomerStatus.ACTIVE,
    @ColumnInfo(name = "loyalty_points") val loyaltyPoints: Int = 0,
    val zone: String = "",
    val notes: String = "",
    @ColumnInfo(name = "created_at") val createdAt: Long = 0L,
    @ColumnInfo(name = "is_synced") val isSynced: Boolean = false,
    @ColumnInfo(name = "updated_at") val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "remote_id") val remoteId: String = ""
)

@Entity(
    tableName = "products",
    indices = [
        Index(value = ["is_synced"], name = "idx_products_is_synced"),
        Index(value = ["category"], name = "idx_products_category")
    ]
)
data class ProductEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val category: String = ProductCategory.CUISINE,
    @ColumnInfo(name = "cost_usd") val costUsd: Double,
    @ColumnInfo(name = "cost_cdf") val costCdf: Double,
    @ColumnInfo(name = "price_usd") val priceUsd: Double,
    @ColumnInfo(name = "price_cdf") val priceCdf: Double,
    @ColumnInfo(name = "stock_quantity") val stockQuantity: Int,
    @ColumnInfo(name = "video_url") val videoUrl: String = "",
    val sku: String = "",
    @ColumnInfo(name = "installment_price_usd") val installmentPriceUsd: Double = 0.0,
    @ColumnInfo(name = "installment_price_cdf") val installmentPriceCdf: Double = 0.0,
    @ColumnInfo(name = "min_stock_threshold") val minStockThreshold: Int = 5,
    @ColumnInfo(name = "created_at") val createdAt: Long = 0L,
    @ColumnInfo(name = "is_synced") val isSynced: Boolean = false,
    @ColumnInfo(name = "updated_at") val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "remote_id") val remoteId: String = ""
) {
    fun unitPrice(currency: String): Double = if (currency == CurrencyCode.USD) priceUsd else priceCdf
    fun unitPrice(currency: String, isInstallment: Boolean): Double {
        if (!isInstallment) return unitPrice(currency)
        return if (currency == CurrencyCode.USD) {
            if (installmentPriceUsd > 0.0) installmentPriceUsd else priceUsd
        } else {
            if (installmentPriceCdf > 0.0) installmentPriceCdf else priceCdf
        }
    }
    fun unitCost(currency: String): Double = if (currency == CurrencyCode.USD) costUsd else costCdf
    fun unitProfit(currency: String): Double = unitPrice(currency) - unitCost(currency)
    val isLowStock: Boolean get() = stockQuantity < minStockThreshold.coerceAtLeast(1)
}

@Entity(
    tableName = "sales",
    indices = [
        Index(value = ["customer_id"], name = "idx_sales_customer_id"),
        Index(value = ["day_key"], name = "idx_sales_day_key"),
        Index(value = ["is_synced"], name = "idx_sales_is_synced")
    ]
)
data class SaleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "customer_id") val customerId: Long,
    @ColumnInfo(name = "product_id") val productId: Long,
    @ColumnInfo(name = "customer_name") val customerName: String = "",
    @ColumnInfo(name = "product_name") val productName: String = "",
    @ColumnInfo(name = "customer_source") val customerSource: String = CustomerSource.WHATSAPP,
    val type: String, // CASH or INSTALLMENT
    val quantity: Int = 1,
    @ColumnInfo(name = "total_price") val totalPrice: Double,
    @ColumnInfo(name = "profit_amount") val profitAmount: Double = 0.0,
    val currency: String, // USD or CDF (strictly separated)
    @ColumnInfo(name = "paid_amount") val paidAmount: Double,
    @ColumnInfo(name = "remaining_amount") val remainingAmount: Double,
    @ColumnInfo(name = "due_date") val dueDate: Long = 0L,
    @ColumnInfo(name = "signature_path") val signaturePath: String = "",
    @ColumnInfo(name = "is_giveaway_entry") val isGiveawayEntry: Boolean = false,
    @ColumnInfo(name = "installment_count") val installmentCount: Int = 1,
    @ColumnInfo(name = "is_cancelled") val isCancelled: Boolean = false,
    @ColumnInfo(name = "cancellation_reason") val cancellationReason: String = "",
    @ColumnInfo(name = "cancelled_at") val cancelledAt: Long = 0L,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "day_key") val dayKey: String,
    @ColumnInfo(name = "is_synced") val isSynced: Boolean = false,
    @ColumnInfo(name = "remote_id") val remoteId: String = ""
)

@Entity(
    tableName = "payments",
    indices = [
        Index(value = ["sale_id"], name = "idx_payments_sale_id"),
        Index(value = ["day_key"], name = "idx_payments_day_key"),
        Index(value = ["is_synced"], name = "idx_payments_is_synced")
    ]
)
data class PaymentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "sale_id") val saleId: Long,
    @ColumnInfo(name = "customer_name") val customerName: String = "",
    val amount: Double,
    @ColumnInfo(name = "discount_applied") val discountApplied: Double = 0.0,
    val currency: String, // USD or CDF
    @ColumnInfo(name = "payment_date") val paymentDate: Long,
    @ColumnInfo(name = "day_key") val dayKey: String,
    @ColumnInfo(name = "is_synced") val isSynced: Boolean = false,
    @ColumnInfo(name = "remote_id") val remoteId: String = ""
)

@Entity(
    tableName = "expenses",
    indices = [
        Index(value = ["day_key"], name = "idx_expenses_day_key"),
        Index(value = ["is_synced"], name = "idx_expenses_is_synced")
    ]
)
data class ExpenseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val amount: Double,
    val currency: String, // USD or CDF
    @ColumnInfo(name = "expense_date") val expenseDate: Long,
    @ColumnInfo(name = "day_key") val dayKey: String,
    val category: String = ExpenseCategory.OTHER,
    @ColumnInfo(name = "responsible_name") val responsibleName: String = "",
    val note: String = "",
    @ColumnInfo(name = "receipt_uri") val receiptUri: String = "",
    @ColumnInfo(name = "is_synced") val isSynced: Boolean = false,
    @ColumnInfo(name = "remote_id") val remoteId: String = ""
)

@Entity(tableName = "chat_messages")
data class ChatEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "remote_id") val remoteId: String,
    @ColumnInfo(name = "sender_role") val senderRole: String, // OWNER or AGENT
    @ColumnInfo(name = "sender_name") val senderName: String,
    val text: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "is_synced") val isSynced: Boolean = false
)

enum class TransactionType { SALE, COLLECTION, EXPENSE }
enum class CurrencyType { USD, CDF }
enum class PaymentChannel { CASH_USD, CASH_CDF, MOBILE_MONEY, BANK_TRANSFER }
enum class SyncStatus { PENDING, SYNCED }

@Entity(tableName = "transactions")
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val type: TransactionType,
    val amount: Double,
    val currency: CurrencyType,
    val paymentChannel: PaymentChannel,
    val customerName: String? = null,
    val costOfGoods: Double? = null,
    val description: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
    val syncStatus: SyncStatus = SyncStatus.PENDING
)

@Entity(tableName = "work_shifts")
data class WorkShiftEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "date_key") val dateKey: String,
    @ColumnInfo(name = "user_name") val userName: String,
    val role: String,
    @ColumnInfo(name = "check_in_millis") val checkInMillis: Long,
    @ColumnInfo(name = "check_out_millis") val checkOutMillis: Long? = null,
    val zone: String = "Kolwezi",
    @ColumnInfo(name = "is_synced") val isSynced: Boolean = false,
    @ColumnInfo(name = "remote_id") val remoteId: String = ""
)

@Entity(tableName = "cash_reconciliations")
data class CashReconciliationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "date_key") val dateKey: String,
    @ColumnInfo(name = "user_name") val userName: String,
    @ColumnInfo(name = "expected_usd") val expectedUsd: Double,
    @ColumnInfo(name = "actual_usd") val actualUsd: Double,
    @ColumnInfo(name = "expected_cdf") val expectedCdf: Double,
    @ColumnInfo(name = "actual_cdf") val actualCdf: Double,
    @ColumnInfo(name = "difference_usd") val differenceUsd: Double,
    @ColumnInfo(name = "difference_cdf") val differenceCdf: Double,
    val status: String, // MATCHED or DISCREPANCY
    val note: String = "",
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "is_locked") val isLocked: Boolean = true,
    @ColumnInfo(name = "is_synced") val isSynced: Boolean = false,
    @ColumnInfo(name = "remote_id") val remoteId: String = ""
)

@Entity(
    tableName = "stock_movements",
    indices = [
        Index(value = ["product_id"], name = "idx_stock_movements_product_id")
    ]
)
data class StockMovementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "product_id") val productId: Long,
    @ColumnInfo(name = "product_name") val productName: String,
    val delta: Int,
    @ColumnInfo(name = "quantity_before") val quantityBefore: Int,
    @ColumnInfo(name = "quantity_after") val quantityAfter: Int,
    val reason: String,
    val note: String = "",
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "is_synced") val isSynced: Boolean = false,
    @ColumnInfo(name = "remote_id") val remoteId: String = ""
)

object InstallmentScheduleStatus {
    const val UPCOMING = "UPCOMING"
    const val DUE_TODAY = "DUE_TODAY"
    const val PARTIALLY_PAID = "PARTIALLY_PAID"
    const val PAID = "PAID"
    const val OVERDUE = "OVERDUE"
    const val CANCELLED = "CANCELLED"
}

@Entity(
    tableName = "installment_schedules",
    indices = [
        Index(value = ["sale_id"], name = "idx_installment_schedules_sale_id"),
        Index(value = ["customer_id"], name = "idx_installment_schedules_customer_id"),
        Index(value = ["due_date"], name = "idx_installment_schedules_due_date"),
        Index(value = ["status"], name = "idx_installment_schedules_status"),
        Index(value = ["is_synced"], name = "idx_installment_schedules_is_synced")
    ]
)
data class InstallmentScheduleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "sale_id") val saleId: Long,
    @ColumnInfo(name = "customer_id") val customerId: Long = 0L,
    @ColumnInfo(name = "invoice_number") val invoiceNumber: String = "",
    @ColumnInfo(name = "installment_number") val installmentNumber: Int,
    @ColumnInfo(name = "due_date") val dueDate: Long,
    @ColumnInfo(name = "original_due_date") val originalDueDate: Long = 0L,
    @ColumnInfo(name = "amount_due") val amountDue: Double,
    @ColumnInfo(name = "amount_paid") val amountPaid: Double = 0.0,
    val currency: String,
    val status: String = InstallmentScheduleStatus.UPCOMING, // UPCOMING, DUE_TODAY, PARTIALLY_PAID, PAID, OVERDUE, CANCELLED
    @ColumnInfo(name = "paid_at") val paidAt: Long = 0L,
    @ColumnInfo(name = "reschedule_reason") val rescheduleReason: String = "",
    @ColumnInfo(name = "rescheduled_by") val rescheduledBy: String = "",
    @ColumnInfo(name = "updated_at") val updatedAt: Long = 0L,
    @ColumnInfo(name = "is_synced") val isSynced: Boolean = false,
    @ColumnInfo(name = "remote_id") val remoteId: String = ""
)

object ReminderTriggerType {
    const val D_MINUS_3 = "D_MINUS_3"
    const val D_MINUS_1 = "D_MINUS_1"
    const val D_0 = "D_0"
    const val OVERDUE_FOLLOWUP = "OVERDUE_FOLLOWUP"
    const val PAYMENT_RECEIPT = "PAYMENT_RECEIPT"
}

object ReminderChannelMode {
    const val WHATSAPP_CLOUD_API = "WHATSAPP_CLOUD_API"
    const val WHATSAPP_MANUAL = "WHATSAPP_MANUAL"
}

object ReminderDispatchStatus {
    const val PENDING_MANUAL = "PENDING_MANUAL"
    const val SENT_API = "SENT_API"
    const val SENT_MANUAL = "SENT_MANUAL"
    const val FAILED = "FAILED"
    const val CANCELLED = "CANCELLED"
}

@Entity(
    tableName = "installment_reminders",
    indices = [Index(value = ["dedup_key"], unique = true)]
)
data class InstallmentReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "remote_id") val remoteId: String = "",
    @ColumnInfo(name = "dedup_key") val dedupKey: String,
    @ColumnInfo(name = "sale_id") val saleId: Long,
    @ColumnInfo(name = "invoice_number") val invoiceNumber: String,
    @ColumnInfo(name = "schedule_id") val scheduleId: Long,
    @ColumnInfo(name = "installment_number") val installmentNumber: Int,
    @ColumnInfo(name = "customer_id") val customerId: Long,
    @ColumnInfo(name = "customer_name") val customerName: String,
    @ColumnInfo(name = "customer_phone") val customerPhone: String,
    val currency: String,
    @ColumnInfo(name = "installment_amount") val installmentAmount: Double,
    @ColumnInfo(name = "remaining_balance") val remainingBalance: Double,
    @ColumnInfo(name = "due_date") val dueDate: Long,
    @ColumnInfo(name = "trigger_type") val triggerType: String,
    @ColumnInfo(name = "message_fr") val messageFr: String,
    @ColumnInfo(name = "channel_mode") val channelMode: String = ReminderChannelMode.WHATSAPP_MANUAL,
    val status: String = ReminderDispatchStatus.PENDING_MANUAL,
    @ColumnInfo(name = "provider_message_id") val providerMessageId: String = "",
    @ColumnInfo(name = "failure_reason") val failureReason: String = "",
    @ColumnInfo(name = "scheduled_day_key") val scheduledDayKey: String,
    @ColumnInfo(name = "sent_at_millis") val sentAtMillis: Long = 0L,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "is_synced") val isSynced: Boolean = false
)

@Entity(tableName = "audit_logs")
data class AuditLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "remote_id") val remoteId: String = "",
    @ColumnInfo(name = "actor_uid") val actorUid: String = "",
    @ColumnInfo(name = "actor_name") val actorName: String,
    @ColumnInfo(name = "actor_role") val actorRole: String,
    val action: String,
    @ColumnInfo(name = "target_table") val targetTable: String,
    @ColumnInfo(name = "target_id") val targetId: String,
    @ColumnInfo(name = "operation_id") val operationId: String = "",
    @ColumnInfo(name = "previous_value") val previousValue: String = "",
    @ColumnInfo(name = "new_value") val newValue: String = "",
    val reason: String = "",
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "is_synced") val isSynced: Boolean = false
)

@Entity(tableName = "currency_exchanges")
data class CurrencyExchangeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "from_currency") val fromCurrency: String,
    @ColumnInfo(name = "from_amount") val fromAmount: Double,
    val rate: Double,
    @ColumnInfo(name = "to_currency") val toCurrency: String,
    @ColumnInfo(name = "to_amount") val toAmount: Double,
    @ColumnInfo(name = "actor_name") val actorName: String = "Caissier",
    val note: String = "",
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "day_key") val dayKey: String,
    @ColumnInfo(name = "is_synced") val isSynced: Boolean = false,
    @ColumnInfo(name = "remote_id") val remoteId: String = ""
)

object SupplierDebtStatus {
    const val ACTIVE = "ACTIVE"
    const val PAID = "PAID"
}

@Entity(
    tableName = "supplier_debts",
    indices = [
        Index(value = ["status"], name = "idx_supplier_debts_status"),
        Index(value = ["is_synced"], name = "idx_supplier_debts_is_synced")
    ]
)
data class SupplierDebtEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "remote_id") val remoteId: String = "",
    @ColumnInfo(name = "supplier_name") val supplierName: String,
    val phone: String = "",
    val description: String = "",
    val currency: String, // USD or CDF (strictly separated)
    @ColumnInfo(name = "total_amount") val totalAmount: Double,
    @ColumnInfo(name = "paid_amount") val paidAmount: Double = 0.0,
    @ColumnInfo(name = "remaining_amount") val remainingAmount: Double,
    @ColumnInfo(name = "due_date") val dueDate: Long = 0L,
    val status: String = SupplierDebtStatus.ACTIVE,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "is_synced") val isSynced: Boolean = false
)
