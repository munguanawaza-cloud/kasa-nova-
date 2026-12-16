package com.example.data

import com.example.data.local.AuditLogEntity
import com.example.data.local.ChatEntity
import com.example.data.local.CurrencyCode
import com.example.data.local.CurrencyExchangeEntity
import com.example.data.local.CurrencyType
import com.example.data.local.CustomerEntity
import com.example.data.local.CustomerSource
import com.example.data.local.CustomerStatus
import com.example.data.local.CustomerVisitEntity
import com.example.data.local.ExpenseCategory
import com.example.data.local.ExpenseEntity
import com.example.data.local.FleetTripEntity
import com.example.data.local.FleetTripStatus
import com.example.data.local.FleetVehicleEntity
import com.example.data.local.FleetVehicleStatus
import com.example.data.local.GpsRoutePointEntity
import com.example.data.local.InstallmentReminderEntity
import com.example.data.local.InstallmentScheduleEntity
import com.example.data.local.KasaDatabase
import com.example.data.local.PaymentChannel
import com.example.data.local.PaymentEntity
import com.example.data.local.ProductCategory
import com.example.data.local.ProductEntity
import com.example.data.local.SaleEntity
import com.example.data.local.SaleType
import com.example.data.local.StockMovementEntity
import com.example.data.local.StockMovementReason
import com.example.data.local.SupplierDebtEntity
import com.example.data.local.SupplierDebtStatus
import com.example.data.local.SyncStatus
import com.example.data.local.VisitOutcome
import com.example.data.local.TransactionEntity
import com.example.data.local.TransactionType
import com.example.data.sync.AccessRequestRecord
import com.example.data.sync.CashDropRecord
import com.example.data.sync.ChatMessageRecord
import com.example.data.sync.FirebaseSyncManager
import com.example.data.sync.SyncReport
import com.example.domain.InstallmentEngine
import com.example.domain.ReminderScanSummary
import com.example.domain.RescheduleOutcome
import com.example.domain.WhatsAppApiStatus
import com.example.domain.WhatsAppDispatchResult
import com.example.domain.WhatsAppGateway
import com.example.domain.WhatsAppReminderEngine
import com.example.utils.OperationalAnalytics
import com.example.utils.TimeUtils
import kotlinx.coroutines.flow.Flow
import java.util.UUID
import kotlin.math.abs

private fun newOutboxRemoteId(prefix: String): String =
    "${prefix}_${UUID.randomUUID().toString().replace("-", "").take(16)}"

private class DisconnectedWhatsAppGateway : WhatsAppGateway {
    override suspend fun verifyIntegrationStatus(): WhatsAppApiStatus = WhatsAppApiStatus(
        accountConnected = false,
        authenticated = false,
        phoneNumberVerified = false,
        messagingPermissionActive = false,
        approvedTemplatesVerified = false,
        lastDeliveryVerified = false,
        statusDetail = "Non connecté : passerelle WhatsApp Cloud API non configurée. Mode manuel actif.",
        checkedAtMillis = TimeUtils.nowMillis()
    )

    override suspend fun sendTemplateOrTextMessage(
        phoneDigits: String,
        templateName: String,
        messageFr: String,
        metadata: Map<String, String>
    ): WhatsAppDispatchResult = WhatsAppDispatchResult.Failure(
        reason = "API WhatsApp Business non connectée",
        incompleteIntegration = true
    )
}

data class InstallmentPaymentOutcome(
    val updatedSale: SaleEntity,
    val netCashPaid: Double,
    val discountApplied: Double,
    val earlyBirdApplied: Boolean,
    val loyaltyPointsAwarded: Int,
    val createdPayment: PaymentEntity? = null,
    val generatedReceiptReminder: InstallmentReminderEntity? = null
)

class KasaOfflineRepository(
    private val localDb: KasaDatabase,
    private val syncManager: FirebaseSyncManager,
    private val whatsAppGateway: WhatsAppGateway? = null
) {
    private val reminderEngine: WhatsAppReminderEngine by lazy {
        WhatsAppReminderEngine(localDb, whatsAppGateway ?: DisconnectedWhatsAppGateway())
    }

    fun observeCustomers(): Flow<List<CustomerEntity>> = localDb.customerDao().observeAll()
    suspend fun getPotentialLeads(): List<CustomerEntity> = localDb.customerDao().getPotentialLeads()
    fun observeProducts(): Flow<List<ProductEntity>> = localDb.productDao().observeAll()
    fun observeSales(): Flow<List<SaleEntity>> = localDb.saleDao().observeAll()
    fun observeActiveInstallments(): Flow<List<SaleEntity>> = localDb.saleDao().observeActiveInstallments()
    fun observePayments(): Flow<List<PaymentEntity>> = localDb.paymentDao().observeAll()
    fun observeExpenses(): Flow<List<ExpenseEntity>> = localDb.expenseDao().observeAll()
    fun observeStockMovements(): Flow<List<StockMovementEntity>> = localDb.stockMovementDao().observeAll()
    fun observeStockMovementsForProduct(productId: Long): Flow<List<StockMovementEntity>> =
        localDb.stockMovementDao().observeForProduct(productId)
    fun observeInstallmentSchedules(): Flow<List<InstallmentScheduleEntity>> =
        localDb.installmentScheduleDao().observeAll()
    fun observeInstallmentSchedulesForSale(saleId: Long): Flow<List<InstallmentScheduleEntity>> =
        localDb.installmentScheduleDao().observeForSale(saleId)
    fun observeInstallmentReminders(): Flow<List<InstallmentReminderEntity>> =
        localDb.installmentReminderDao().observeAll()
    fun observeAuditLogs(): Flow<List<AuditLogEntity>> =
        localDb.auditLogDao().observeAll()
    fun observeCurrencyExchanges(): Flow<List<CurrencyExchangeEntity>> =
        localDb.currencyExchangeDao().observeAll()
    fun observeSupplierDebts(): Flow<List<SupplierDebtEntity>> =
        localDb.supplierDebtDao().observeAll()
    fun observeVehicles(): Flow<List<FleetVehicleEntity>> =
        localDb.vehicleDao().observeAll()
    fun observeFleetTrips(): Flow<List<FleetTripEntity>> =
        localDb.fleetTripDao().observeAll()
    fun observeGpsRoutePoints(): Flow<List<GpsRoutePointEntity>> =
        localDb.gpsRoutePointDao().observeAll()
    fun observeCustomerVisits(): Flow<List<CustomerVisitEntity>> =
        localDb.customerVisitDao().observeAll()

    fun observeCashDrops(): Flow<List<CashDropRecord>> = syncManager.observeCashDrops()
    fun observeChatMessages(): Flow<List<ChatMessageRecord>> = syncManager.observeChatMessages()
    fun observeLocalChatMessages(): Flow<List<ChatEntity>> = localDb.chatDao().observeAll()
    fun observeLiveRemoteVehicles(): Flow<List<FleetVehicleEntity>> = syncManager.observeLiveVehicles()
    fun observeLiveRemoteTrips(isOwner: Boolean): Flow<List<FleetTripEntity>> = syncManager.observeLiveActiveTrips(isOwner)
    fun observeShopAccessRequests(): Flow<List<AccessRequestRecord>> = syncManager.observeShopAccessRequests()

    fun getSavedPendingShopId(uid: String): String = syncManager.getSavedPendingShopId(uid)

    suspend fun fetchMyAccessRequest(shopId: String): AccessRequestRecord? =
        syncManager.fetchMyAccessRequest(shopId)

    suspend fun submitAccessRequest(
        shopId: String,
        fullName: String,
        phone: String,
        requestedRole: String,
        note: String
    ): Result<AccessRequestRecord> = syncManager.submitAccessRequest(
        shopId = shopId,
        fullName = fullName,
        phone = phone,
        requestedRole = requestedRole,
        note = note
    )

    suspend fun resolveAccessRequest(
        targetUid: String,
        decision: String,
        assignedRole: String,
        reason: String
    ): Result<Unit> = syncManager.resolveAccessRequest(
        targetUid = targetUid,
        decision = decision,
        assignedRole = assignedRole,
        reason = reason
    )

    suspend fun assignUserRoleDirect(targetUid: String, role: String): Result<Unit> =
        syncManager.assignUserRoleDirect(targetUid, role)

    fun isOnline(): Boolean = syncManager.isOnline()
    fun isFirebaseAvailable(): Boolean = syncManager.isFirebaseAvailable()
    fun isCloudSignedIn(): Boolean = syncManager.isCloudSignedIn()

    suspend fun syncNow(): Result<SyncReport> = syncManager.syncPendingData()

    suspend fun createCashDrop(
        amount: Double,
        currency: String,
        agentName: String,
        note: String
    ): Result<com.example.data.sync.CashDropCreationResult> = syncManager.createCashDrop(amount, currency, agentName, note)

    suspend fun confirmCashDropWithOtp(dropId: String, enteredOtp: String): Result<Unit> =
        syncManager.confirmCashDropWithOtp(dropId, enteredOtp)

    suspend fun sendChatMessage(senderRole: String, senderName: String, text: String): Result<Unit> {
        val cleanText = text.trim()
        require(cleanText.isNotEmpty()) { "Message vide" }
        val now = TimeUtils.nowMillis()
        val stableRemoteId = newOutboxRemoteId("msg_$now")
        val rowId = localDb.chatDao().insert(
            ChatEntity(
                remoteId = stableRemoteId,
                senderRole = senderRole,
                senderName = senderName.trim().ifBlank { senderRole },
                text = cleanText,
                createdAt = now,
                isSynced = false
            )
        )
        val res = syncManager.sendChatMessageWithId(
            docId = stableRemoteId,
            senderName = senderName,
            text = cleanText
        )
        if (res.isSuccess) {
            localDb.chatDao().markSyncedWithRemoteId(rowId, stableRemoteId)
        }
        return res
    }

    suspend fun saveCustomer(customer: CustomerEntity): Long {
        val now = TimeUtils.nowMillis()
        val resolvedZone = customer.zone.ifBlank { OperationalAnalytics.extractCustomerZone(customer.address) }
        val resolvedRemoteId = customer.remoteId.ifBlank { newOutboxRemoteId("cust") }
        val row = customer.copy(
            name = customer.name.trim(),
            phone = customer.phone.trim(),
            address = customer.address.trim(),
            zone = resolvedZone,
            notes = customer.notes.trim(),
            createdAt = if (customer.createdAt > 0L) customer.createdAt else now,
            isSynced = false,
            updatedAt = now,
            remoteId = resolvedRemoteId
        )
        return if (row.id == 0L) {
            localDb.customerDao().insert(row)
        } else {
            localDb.customerDao().update(row)
            row.id
        }
    }

    suspend fun savePotentialLead(
        name: String,
        phone: String,
        address: String,
        gpsLat: Double,
        gpsLng: Double,
        source: String
    ): Long {
        val now = TimeUtils.nowMillis()
        val cleanName = name.trim()
        val cleanPhone = phone.trim()
        val normalizedPhone = cleanPhone.filter { it.isDigit() }
        val normalizedName = cleanName.lowercase()

        val existing = localDb.customerDao().getAllNow().firstOrNull { current ->
            val existingDigits = current.phone.filter { it.isDigit() }
            val phoneMatch = normalizedPhone.length >= 6 && existingDigits.length >= 6 &&
                (existingDigits == normalizedPhone || existingDigits.endsWith(normalizedPhone.takeLast(9)) || normalizedPhone.endsWith(existingDigits.takeLast(9)))
            val nameMatch = current.name.trim().lowercase() == normalizedName && normalizedName.isNotBlank()
            phoneMatch || nameMatch
        }
        if (existing != null) {
            return existing.id
        }

        val resolvedZone = OperationalAnalytics.extractCustomerZone(address)
        return localDb.customerDao().insert(
            CustomerEntity(
                name = cleanName,
                phone = cleanPhone,
                address = address.trim(),
                gpsLat = gpsLat,
                gpsLng = gpsLng,
                source = source,
                status = CustomerStatus.POTENTIAL,
                loyaltyPoints = 0,
                zone = resolvedZone,
                createdAt = now,
                isSynced = false,
                updatedAt = now,
                remoteId = newOutboxRemoteId("cust")
            )
        )
    }

    suspend fun saveProduct(product: ProductEntity): Long {
        val now = TimeUtils.nowMillis()
        val previous = if (product.id > 0L) localDb.productDao().getById(product.id) else null
        val resolvedRemoteId = product.remoteId.ifBlank { previous?.remoteId?.ifBlank { null } ?: newOutboxRemoteId("prod") }
        val row = product.copy(
            name = product.name.trim(),
            sku = product.sku.trim(),
            createdAt = if (product.createdAt > 0L) product.createdAt else (previous?.createdAt?.takeIf { it > 0L } ?: now),
            isSynced = false,
            updatedAt = now,
            remoteId = resolvedRemoteId
        )
        return if (row.id == 0L) {
            val id = localDb.productDao().insert(row)
            if (row.stockQuantity > 0) {
                localDb.stockMovementDao().insert(
                    StockMovementEntity(
                        productId = id,
                        productName = row.name,
                        delta = row.stockQuantity,
                        quantityBefore = 0,
                        quantityAfter = row.stockQuantity,
                        reason = StockMovementReason.RESTOCK,
                        note = "Stock initial produit",
                        createdAt = now,
                        isSynced = false,
                        remoteId = newOutboxRemoteId("sm")
                    )
                )
            }
            id
        } else {
            localDb.productDao().update(row)
            if (previous != null && previous.stockQuantity != row.stockQuantity) {
                val delta = row.stockQuantity - previous.stockQuantity
                localDb.stockMovementDao().insert(
                    StockMovementEntity(
                        productId = row.id,
                        productName = row.name,
                        delta = delta,
                        quantityBefore = previous.stockQuantity,
                        quantityAfter = row.stockQuantity,
                        reason = if (delta > 0) StockMovementReason.RESTOCK else StockMovementReason.ADJUSTMENT,
                        note = "Mise à jour inventaire",
                        createdAt = now,
                        isSynced = false,
                        remoteId = newOutboxRemoteId("sm")
                    )
                )
            }
            row.id
        }
    }

    suspend fun createSale(
        customer: CustomerEntity,
        product: ProductEntity,
        quantity: Int,
        saleType: String,
        currency: String,
        paidAmountInput: Double,
        dueDateMillis: Long = TimeUtils.defaultDueDateMillis(),
        signaturePath: String = "",
        isGiveawayEntry: Boolean = false,
        installmentCount: Int = 1,
        firstDueDateMillis: Long? = null,
        installmentIntervalDays: Int = 30
    ): Result<SaleEntity> {
        return try {
            require(customer.id > 0L) { "Client enregistré requis pour émettre une facture" }
            require(quantity > 0) { "La quantité doit être positive" }
            require(saleType == SaleType.CASH || saleType == SaleType.INSTALLMENT) {
                "Type de vente invalide"
            }
            require(currency == CurrencyCode.USD || currency == CurrencyCode.CDF) {
                "Devise invalide : seules USD et CDF sont autorisées"
            }
            require(paidAmountInput.isFinite()) { "Montant payé invalide" }
            if (saleType == SaleType.INSTALLMENT) {
                require(paidAmountInput >= 0.0) { "Le montant initial payé ne peut pas être négatif" }
            }
            val freshProduct = localDb.productDao().getById(product.id) ?: product
            require(freshProduct.stockQuantity >= quantity) { "Stock insuffisant (${freshProduct.stockQuantity} disponible)" }

            val isInstallment = saleType == SaleType.INSTALLMENT
            val unitPrice = freshProduct.unitPrice(currency, isInstallment = isInstallment)
            val unitCost = freshProduct.unitCost(currency)
            val totalPrice = unitPrice * quantity
            val profitAmount = (unitPrice - unitCost) * quantity
            require(unitPrice.isFinite() && totalPrice.isFinite() && totalPrice > 0.0) {
                "Le prix total de la vente doit être positif"
            }
            require(unitCost.isFinite() && profitAmount.isFinite()) {
                "Coût ou marge invalide"
            }
            require(profitAmount >= 0.0) { "Marge négative bloquée : le prix de vente est inférieur au coût" }

            val paidAmount = if (saleType == SaleType.CASH) {
                totalPrice
            } else {
                paidAmountInput.coerceIn(0.0, totalPrice)
            }
            val remainingAmount = (totalPrice - paidAmount).coerceAtLeast(0.0)
            val now = TimeUtils.nowMillis()
            val dayKey = TimeUtils.todayKey(now)
            val effectiveDueDate = if (isInstallment && remainingAmount > 0.0) {
                if (dueDateMillis > now) dueDateMillis else TimeUtils.defaultDueDateMillis(now)
            } else {
                0L
            }

            val safeCount = if (isInstallment && remainingAmount > 0.0) installmentCount.coerceIn(1, 24) else 1
            val schedules = if (isInstallment && remainingAmount > 0.0) {
                InstallmentEngine.generateSchedulesForInvoice(
                    saleId = 0L,
                    customerId = customer.id,
                    totalPrice = totalPrice,
                    paidDownPayment = paidAmount,
                    installmentCount = safeCount,
                    nowMillis = now,
                    finalDueDateMillis = effectiveDueDate,
                    currency = currency,
                    firstDueDateMillis = firstDueDateMillis,
                    intervalDays = installmentIntervalDays
                )
            } else {
                emptyList()
            }
            val saleDueDate = schedules.lastOrNull()?.dueDate ?: effectiveDueDate

            // Reward Loyalty Points whenever customer buys CASH
            val loyaltyAward = if (saleType == SaleType.CASH) 10 else 0

            val sale = SaleEntity(
                customerId = customer.id,
                productId = freshProduct.id,
                customerName = customer.name,
                productName = freshProduct.name,
                customerSource = customer.source,
                type = saleType,
                quantity = quantity,
                totalPrice = totalPrice,
                profitAmount = profitAmount,
                currency = currency,
                paidAmount = paidAmount,
                remainingAmount = remainingAmount,
                dueDate = saleDueDate,
                signaturePath = signaturePath,
                isGiveawayEntry = isGiveawayEntry,
                installmentCount = safeCount,
                isCancelled = false,
                createdAt = now,
                dayKey = dayKey,
                isSynced = false,
                remoteId = newOutboxRemoteId("sale")
            )

            val insertedId = localDb.saleDao().recordSaleFullAtomic(
                sale = sale,
                productDao = localDb.productDao(),
                paymentDao = localDb.paymentDao(),
                customerDao = localDb.customerDao(),
                stockMovementDao = localDb.stockMovementDao(),
                scheduleDao = localDb.installmentScheduleDao(),
                transactionDao = localDb.transactionDao(),
                loyaltyPointsAwarded = loyaltyAward,
                dayKey = dayKey,
                schedules = schedules
            )

            Result.success(sale.copy(id = insertedId))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Explicit guard against creating orphan installment schedules unlinked from a valid invoice & customer.
     */
    suspend fun createInstallmentScheduleStandaloneGuarded(
        saleId: Long,
        customerId: Long,
        amountDue: Double,
        dueDateMillis: Long,
        currency: String
    ): Result<Unit> {
        return try {
            InstallmentEngine.validateLinkedScheduleCreation(saleId, customerId)
            val sale = localDb.saleDao().getById(saleId)
                ?: throw IllegalStateException("Facture #$saleId introuvable : échéancier orphelin interdit")
            require(sale.customerId == customerId) {
                "Client incohérent avec la facture #$saleId"
            }
            require(amountDue.isFinite() && amountDue > 0.0) { "Montant d'échéance invalide" }
            require(dueDateMillis > 0L) { "Date d'échéance invalide" }
            throw IllegalStateException("Les échéanciers doivent être générés automatiquement lors de la facturation.")
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun receiveInstallmentPayment(
        sale: SaleEntity,
        amount: Double,
        paymentChannel: PaymentChannel = if (sale.currency == CurrencyCode.USD) PaymentChannel.CASH_USD else PaymentChannel.CASH_CDF,
        targetScheduleId: Long? = null
    ): Result<InstallmentPaymentOutcome> {
        return try {
            val freshSale = localDb.saleDao().getById(sale.id) ?: sale
            require(freshSale.currency == CurrencyCode.USD || freshSale.currency == CurrencyCode.CDF) {
                "Devise de vente invalide : encaissement refusé"
            }
            require(paymentChannel != PaymentChannel.CASH_USD || freshSale.currency == CurrencyCode.USD) {
                "Le canal de paiement USD ne correspond pas à la devise de la vente"
            }
            require(paymentChannel != PaymentChannel.CASH_CDF || freshSale.currency == CurrencyCode.CDF) {
                "Le canal de paiement CDF ne correspond pas à la devise de la vente"
            }
            require(!freshSale.isCancelled) { "Vente annulée : encaissement refusé" }
            require(freshSale.remainingAmount > 0.001) { "Cette vente est déjà entièrement soldée" }
            require(amount.isFinite() && amount > 0.0) { "Le montant encaissé doit être positif" }
            require(amount <= freshSale.remainingAmount + 0.001) {
                "Surpaiement refusé : le montant dépasse le solde restant"
            }

            val now = TimeUtils.nowMillis()
            val dayKey = TimeUtils.todayKey(now)

            val creditedToBalance = amount.coerceAtMost(freshSale.remainingAmount)
            val earlyBird = TimeUtils.isEarlyBirdEligible(now, freshSale.dueDate)
            val discount = if (earlyBird) creditedToBalance * 0.05 else 0.0
            val netCashPaid = (creditedToBalance - discount).coerceAtLeast(0.0)

            val newRemaining = (freshSale.remainingAmount - creditedToBalance).let { if (it < 0.005) 0.0 else it }
            val newPaid = (freshSale.totalPrice - newRemaining).coerceAtLeast(freshSale.paidAmount)

            val updatedSale = freshSale.copy(
                paidAmount = newPaid,
                remainingAmount = newRemaining,
                isSynced = false
            )
            val payment = PaymentEntity(
                saleId = freshSale.id,
                customerName = freshSale.customerName,
                amount = netCashPaid,
                discountApplied = discount,
                currency = freshSale.currency,
                paymentDate = now,
                dayKey = dayKey,
                isSynced = false,
                remoteId = newOutboxRemoteId("inst")
            )
            val pointsAwarded = if (earlyBird) 15 else 0

            val finalPayment = localDb.saleDao().receiveInstallmentPaymentAtomic(
                saleId = freshSale.id,
                expectedSale = freshSale,
                updatedSale = updatedSale,
                payment = payment,
                paymentChannel = paymentChannel,
                loyaltyPointsAwarded = pointsAwarded,
                nowMillis = now,
                creditedToBalance = creditedToBalance,
                paymentDao = localDb.paymentDao(),
                transactionDao = localDb.transactionDao(),
                customerDao = localDb.customerDao(),
                scheduleDao = localDb.installmentScheduleDao(),
                targetScheduleId = targetScheduleId
            )

            val customer = localDb.customerDao().getById(updatedSale.customerId)
            val updatedSchedules = localDb.installmentScheduleDao().getForSale(updatedSale.id)
            val generatedReceipt = runCatching {
                reminderEngine.onPaymentRecorded(
                    sale = updatedSale,
                    payment = finalPayment,
                    customer = customer,
                    schedulesAfterPayment = updatedSchedules,
                    nowMillis = now
                )
            }.getOrNull()

            Result.success(
                InstallmentPaymentOutcome(
                    updatedSale = updatedSale,
                    netCashPaid = netCashPaid,
                    discountApplied = discount,
                    earlyBirdApplied = earlyBird,
                    loyaltyPointsAwarded = pointsAwarded,
                    createdPayment = finalPayment,
                    generatedReceiptReminder = generatedReceipt
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun cancelSaleWithRestock(
        saleId: Long,
        reason: String,
        actorName: String = "Propriétaire"
    ): Result<SaleEntity> {
        return try {
            require(reason.trim().length >= 3) { "Motif d'annulation requis (min 3 caractères)" }
            val now = TimeUtils.nowMillis()
            val cancelled = localDb.saleDao().cancelSaleWithRestockAtomic(
                saleId = saleId,
                reason = reason,
                actorName = actorName,
                nowMillis = now,
                dayKey = TimeUtils.todayKey(now),
                productDao = localDb.productDao(),
                paymentDao = localDb.paymentDao(),
                stockMovementDao = localDb.stockMovementDao(),
                scheduleDao = localDb.installmentScheduleDao(),
                expenseDao = localDb.expenseDao(),
                transactionDao = localDb.transactionDao(),
                chatDao = localDb.chatDao()
            )
            localDb.installmentReminderDao().cancelPendingForSale(saleId, now)
            localDb.customerDao().getById(cancelled.customerId)?.let { cust ->
                val allSales = localDb.saleDao().getAllNow().filter { it.customerId == cust.id }
                val allSchedules = localDb.installmentScheduleDao().getForCustomer(cust.id)
                val nextStatus = InstallmentEngine.recomputeCustomerStatus(cust, allSales, allSchedules, now)
                if (cust.status != nextStatus) {
                    localDb.customerDao().updateStatus(cust.id, nextStatus, now)
                }
            }
            Result.success(cancelled)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun rescheduleInstallment(
        scheduleId: Long,
        newDueDateMillis: Long,
        reason: String,
        actorUid: String,
        actorName: String,
        actorRole: String
    ): Result<RescheduleOutcome> = InstallmentEngine.rescheduleInstallmentAtomic(
        localDb = localDb,
        scheduleId = scheduleId,
        newDueDateMillis = newDueDateMillis,
        reason = reason,
        actorUid = actorUid,
        actorName = actorName,
        actorRole = actorRole,
        nowMillis = TimeUtils.nowMillis()
    )

    suspend fun refreshWhatsAppApiStatus(): WhatsAppApiStatus = reminderEngine.refreshApiStatus()

    suspend fun runReminderScanNow(nowMillis: Long = TimeUtils.nowMillis()): Result<ReminderScanSummary> {
        return try {
            Result.success(reminderEngine.runReminderScan(nowMillis))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun markReminderSentManual(reminderId: Long): Result<InstallmentReminderEntity> =
        reminderEngine.markSentManually(reminderId, TimeUtils.nowMillis())

    suspend fun retryReminderApi(reminderId: Long): Result<InstallmentReminderEntity> =
        reminderEngine.retrySendViaApi(reminderId, TimeUtils.nowMillis())

    suspend fun addExpense(
        title: String,
        amount: Double,
        currency: String,
        category: String = ExpenseCategory.OTHER,
        responsibleName: String = "",
        note: String = "",
        receiptUri: String = ""
    ) {
        require(title.trim().isNotEmpty()) { "Titre de dépense requis" }
        require(amount.isFinite() && amount > 0.0) { "Expense amount must be positive" }
        require(currency == CurrencyCode.USD || currency == CurrencyCode.CDF) {
            "Devise invalide : seules USD et CDF sont autorisées"
        }
        val now = TimeUtils.nowMillis()
        localDb.expenseDao().recordExpenseAtomic(
            expense = ExpenseEntity(
                title = title.trim(),
                amount = amount,
                currency = currency,
                expenseDate = now,
                dayKey = TimeUtils.todayKey(now),
                category = category.ifBlank { ExpenseCategory.OTHER },
                responsibleName = responsibleName.trim(),
                note = note.trim(),
                receiptUri = receiptUri.trim(),
                isSynced = false,
                remoteId = newOutboxRemoteId("exp")
            ),
            transactionDao = localDb.transactionDao()
        )
    }

    suspend fun recordCurrencyExchange(
        fromCurrency: String,
        fromAmount: Double,
        rate: Double,
        actorName: String = "Caissier",
        note: String = ""
    ): Result<CurrencyExchangeEntity> {
        return try {
            require(fromCurrency == CurrencyCode.USD || fromCurrency == CurrencyCode.CDF) { "Devise source invalide" }
            require(fromAmount.isFinite() && fromAmount > 0.0) { "Montant source invalide" }
            require(rate.isFinite() && rate > 0.0) { "Taux de change invalide" }

            val toCurrency = if (fromCurrency == CurrencyCode.USD) CurrencyCode.CDF else CurrencyCode.USD
            val toAmount = if (fromCurrency == CurrencyCode.USD) fromAmount * rate else fromAmount / rate
            val now = TimeUtils.nowMillis()
            val entity = CurrencyExchangeEntity(
                fromCurrency = fromCurrency,
                fromAmount = fromAmount,
                rate = rate,
                toCurrency = toCurrency,
                toAmount = toAmount,
                actorName = actorName.ifBlank { "Caissier" },
                note = note.trim(),
                createdAt = now,
                dayKey = TimeUtils.todayKey(now),
                isSynced = false,
                remoteId = newOutboxRemoteId("fx")
            )
            val id = localDb.currencyExchangeDao().recordExchangeAtomic(entity, localDb.transactionDao())
            Result.success(entity.copy(id = id))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun recordPaymentAuditCancellation(
        paymentId: Long,
        reason: String,
        actorName: String = "Admin / Caissier"
    ): Result<Unit> {
        return try {
            val now = TimeUtils.nowMillis()
            localDb.chatDao().insert(
                ChatEntity(
                    remoteId = "audit_cancel_${paymentId}_$now",
                    senderRole = "OWNER",
                    senderName = actorName,
                    text = "[AUDIT FISCAL] Annulation documentée du reçu #REC-$paymentId. Motif: $reason. Heure: ${TimeUtils.formatDateTime(now)}",
                    createdAt = now,
                    isSynced = false
                )
            )
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveSupplierDebt(
        supplierName: String,
        phone: String,
        description: String,
        currency: String,
        totalAmount: Double,
        dueDateMillis: Long = TimeUtils.defaultDueDateMillis()
    ): Result<SupplierDebtEntity> {
        return try {
            val cleanName = supplierName.trim()
            require(cleanName.isNotBlank()) { "Nom du fournisseur requis" }
            require(currency == CurrencyCode.USD || currency == CurrencyCode.CDF) { "Devise invalide" }
            require(totalAmount.isFinite() && totalAmount > 0.0) { "Montant invalide" }
            val now = TimeUtils.nowMillis()
            val entity = SupplierDebtEntity(
                remoteId = "sup_${now}_${cleanName.hashCode().toUInt()}",
                supplierName = cleanName,
                phone = phone.trim(),
                description = description.trim(),
                currency = currency,
                totalAmount = totalAmount,
                paidAmount = 0.0,
                remainingAmount = totalAmount,
                dueDate = dueDateMillis,
                status = SupplierDebtStatus.ACTIVE,
                createdAt = now,
                updatedAt = now,
                isSynced = false
            )
            val id = localDb.supplierDebtDao().insert(entity)
            Result.success(entity.copy(id = id))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun paySupplierDebt(
        debtId: Long,
        amount: Double,
        actorName: String = "Propriétaire",
        note: String = ""
    ): Result<SupplierDebtEntity> {
        return try {
            require(amount.isFinite() && amount > 0.0) { "Montant invalide pour le règlement fournisseur" }
            val now = TimeUtils.nowMillis()
            val updated = localDb.supplierDebtDao().recordSupplierPaymentAtomic(
                debtId = debtId,
                amount = amount,
                actorName = actorName,
                note = note,
                nowMillis = now,
                dayKey = TimeUtils.todayKey(now),
                expenseDao = localDb.expenseDao(),
                transactionDao = localDb.transactionDao()
            )
            Result.success(updated)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getCustomerById(id: Long): CustomerEntity? = localDb.customerDao().getById(id)

    suspend fun ensureDefaultFleetVehicles() {
        if (localDb.vehicleDao().getAllNow().isNotEmpty()) return
        val now = TimeUtils.nowMillis()
        if (localDb.vehicleDao().findByRemoteId("veh_default_kolwezi_1") == null) {
            localDb.vehicleDao().insert(
                FleetVehicleEntity(
                    remoteId = "veh_default_kolwezi_1",
                    name = "Moto Livraison Kolwezi #1",
                    plateNumber = "LUALABA-01",
                    status = FleetVehicleStatus.IDLE,
                    lastLat = TimeUtils.GOLF_ISTM_LAT,
                    lastLng = TimeUtils.GOLF_ISTM_LNG,
                    lastUpdatedMillis = now,
                    isSynced = false,
                    updatedAt = now
                )
            )
        }
        if (localDb.vehicleDao().findByRemoteId("veh_default_kolwezi_2") == null) {
            localDb.vehicleDao().insert(
                FleetVehicleEntity(
                    remoteId = "veh_default_kolwezi_2",
                    name = "Camionnette KASA #2",
                    plateNumber = "LUALABA-02",
                    status = FleetVehicleStatus.IDLE,
                    lastLat = -10.7215,
                    lastLng = 25.4790,
                    lastUpdatedMillis = now,
                    isSynced = false,
                    updatedAt = now
                )
            )
        }
    }

    suspend fun saveVehicle(
        id: Long = 0L,
        name: String,
        plateNumber: String,
        driverUid: String = "",
        driverName: String = ""
    ): Result<FleetVehicleEntity> {
        return try {
            val cleanName = name.trim()
            require(cleanName.isNotBlank()) { "Nom du véhicule requis" }
            val now = TimeUtils.nowMillis()
            val previous = if (id > 0L) localDb.vehicleDao().getById(id) else null
            val entity = FleetVehicleEntity(
                id = id,
                remoteId = previous?.remoteId?.ifBlank { null } ?: newOutboxRemoteId("veh"),
                name = cleanName,
                plateNumber = plateNumber.trim(),
                driverUid = driverUid.ifBlank { previous?.driverUid.orEmpty() },
                driverName = driverName.trim().ifBlank { previous?.driverName.orEmpty() },
                status = previous?.status ?: FleetVehicleStatus.IDLE,
                lastLat = previous?.lastLat ?: TimeUtils.GOLF_ISTM_LAT,
                lastLng = previous?.lastLng ?: TimeUtils.GOLF_ISTM_LNG,
                speedKmh = previous?.speedKmh ?: 0.0,
                lastUpdatedMillis = previous?.lastUpdatedMillis ?: now,
                isSynced = false,
                updatedAt = now
            )
            val finalId = if (id == 0L) localDb.vehicleDao().insert(entity) else {
                localDb.vehicleDao().update(entity)
                id
            }
            Result.success(entity.copy(id = finalId))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun startConsentedTrip(
        userId: String,
        userName: String,
        vehicleId: Long?,
        consentAcceptedAtMillis: Long,
        initialLat: Double? = null,
        initialLng: Double? = null
    ): Result<FleetTripEntity> {
        return try {
            require(consentAcceptedAtMillis > 0L) {
                "Consentement explicite de l'employé requis avant le suivi GPS"
            }
            val now = TimeUtils.nowMillis()
            val existing = localDb.fleetTripDao().getActiveTrip()
            if (existing != null) {
                return Result.success(existing)
            }
            val vehicle = vehicleId?.let { localDb.vehicleDao().getById(it) }
            val tripRemoteId = newOutboxRemoteId("trip")
            val validInit = initialLat != null && initialLng != null &&
                com.example.location.FleetAnalytics.isValidCoordinate(initialLat, initialLng)
            val startLat = if (validInit) initialLat else 0.0
            val startLng = if (validInit) initialLng else 0.0

            val trip = FleetTripEntity(
                remoteId = tripRemoteId,
                userId = userId,
                userName = userName.trim().ifBlank { "Agent Kolwezi" },
                vehicleId = vehicle?.id ?: 0L,
                vehicleName = vehicle?.name ?: "À pied / Terrain",
                dayKey = TimeUtils.todayKey(now),
                startMillis = now,
                endMillis = null,
                status = FleetTripStatus.ACTIVE,
                totalDistanceKm = 0.0,
                routePointCount = 0,
                visitCount = 0,
                consentAcceptedAtMillis = consentAcceptedAtMillis,
                startLat = startLat,
                startLng = startLng,
                lastLat = startLat,
                lastLng = startLng,
                isSynced = false,
                updatedAt = now
            )
            val tripId = localDb.fleetTripDao().insert(trip)
            val createdTrip = trip.copy(id = tripId)

            if (vehicle != null) {
                localDb.vehicleDao().update(
                    vehicle.copy(
                        driverUid = userId,
                        driverName = createdTrip.userName,
                        status = FleetVehicleStatus.ON_TRIP,
                        lastLat = if (validInit) startLat else vehicle.lastLat,
                        lastLng = if (validInit) startLng else vehicle.lastLng,
                        lastUpdatedMillis = now,
                        updatedAt = now,
                        isSynced = false
                    )
                )
            }

            if (validInit) {
                localDb.gpsRoutePointDao().insertRoutePointAndUpdateTrip(
                    point = GpsRoutePointEntity(
                        remoteId = newOutboxRemoteId("pt"),
                        tripId = tripId,
                        tripRemoteId = tripRemoteId,
                        userId = userId,
                        lat = startLat,
                        lng = startLng,
                        accuracyMeters = 10f,
                        recordedAtMillis = now,
                        dayKey = createdTrip.dayKey,
                        isSynced = false
                    ),
                    speedKmh = 0.0,
                    tripDao = localDb.fleetTripDao(),
                    vehicleDao = localDb.vehicleDao()
                )
            }
            Result.success(localDb.fleetTripDao().getById(tripId) ?: createdTrip)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun stopActiveTrip(): Result<FleetTripEntity?> {
        return try {
            val active = localDb.fleetTripDao().getActiveTrip() ?: return Result.success(null)
            val now = TimeUtils.nowMillis()
            val completed = active.copy(
                status = FleetTripStatus.COMPLETED,
                endMillis = now.coerceAtLeast(active.startMillis),
                updatedAt = now,
                isSynced = false
            )
            localDb.fleetTripDao().update(completed)
            if (active.vehicleId > 0L) {
                localDb.vehicleDao().getById(active.vehicleId)?.let { veh ->
                    localDb.vehicleDao().update(
                        veh.copy(
                            status = FleetVehicleStatus.IDLE,
                            speedKmh = 0.0,
                            lastUpdatedMillis = now,
                            updatedAt = now,
                            isSynced = false
                        )
                    )
                }
            }
            Result.success(completed)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun checkInCustomerVisit(
        customer: CustomerEntity,
        userId: String,
        userName: String,
        lat: Double,
        lng: Double,
        note: String = ""
    ): Result<CustomerVisitEntity> {
        return try {
            require(com.example.location.FleetAnalytics.isValidCoordinate(lat, lng)) {
                "Coordonnées GPS invalides"
            }
            val activeVisit = localDb.customerVisitDao().getActiveVisit()
            if (activeVisit != null && activeVisit.customerId == customer.id) {
                return Result.success(activeVisit)
            }
            val now = TimeUtils.nowMillis()
            val activeTrip = localDb.fleetTripDao().getActiveTrip()
            val distanceMeters = TimeUtils.distanceKm(lat, lng, customer.gpsLat, customer.gpsLng) * 1000.0
            val visit = CustomerVisitEntity(
                remoteId = newOutboxRemoteId("visit"),
                tripId = activeTrip?.id ?: 0L,
                userId = userId,
                userName = userName.trim().ifBlank { "Agent Kolwezi" },
                customerId = customer.id,
                customerRemoteId = customer.remoteId,
                customerName = customer.name,
                customerZone = customer.zone.ifBlank { OperationalAnalytics.extractCustomerZone(customer.address) },
                checkInLat = lat,
                checkInLng = lng,
                arrivalMillis = now,
                distanceFromCustomerMeters = distanceMeters,
                outcome = VisitOutcome.IN_PROGRESS,
                note = note.trim(),
                dayKey = TimeUtils.todayKey(now),
                isSynced = false,
                updatedAt = now
            )
            val id = localDb.customerVisitDao().insert(visit)
            if (activeTrip != null) {
                localDb.fleetTripDao().update(
                    activeTrip.copy(
                        visitCount = activeTrip.visitCount + 1,
                        updatedAt = now,
                        isSynced = false
                    )
                )
            }
            Result.success(visit.copy(id = id))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun checkOutCustomerVisit(
        visitId: Long,
        lat: Double,
        lng: Double,
        outcome: String,
        note: String
    ): Result<CustomerVisitEntity> {
        return try {
            val visit = localDb.customerVisitDao().getById(visitId)
                ?: throw IllegalStateException("Visite client introuvable")
            val now = TimeUtils.nowMillis()
            val safeOutcome = if (outcome in VisitOutcome.COMPLETED_OPTIONS) outcome else VisitOutcome.FOLLOW_UP
            val updated = visit.copy(
                checkOutLat = lat.takeIf { com.example.location.FleetAnalytics.isValidCoordinate(it, lng) } ?: visit.checkInLat,
                checkOutLng = lng.takeIf { com.example.location.FleetAnalytics.isValidCoordinate(lat, it) } ?: visit.checkInLng,
                departureMillis = now.coerceAtLeast(visit.arrivalMillis),
                outcome = safeOutcome,
                note = note.trim().ifBlank { visit.note },
                updatedAt = now,
                isSynced = false
            )
            localDb.customerVisitDao().update(updated)
            Result.success(updated)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getTodayContextForAi(): TodayBusinessSnapshot {
        val today = TimeUtils.todayKey()
        val sales = localDb.saleDao().getByDay(today).filter { !it.isCancelled }
        val payments = localDb.paymentDao().getByDay(today)
        val expenses = localDb.expenseDao().getByDay(today).filter { it.category != ExpenseCategory.REFUND }

        val usdSales = sales.filter { it.currency == CurrencyCode.USD }
        val cdfSales = sales.filter { it.currency == CurrencyCode.CDF }
        val usdCollections = payments.filter { it.currency == CurrencyCode.USD }.sumOf { it.amount }
        val cdfCollections = payments.filter { it.currency == CurrencyCode.CDF }.sumOf { it.amount }
        val usdExpenses = expenses.filter { it.currency == CurrencyCode.USD }.sumOf { it.amount }
        val cdfExpenses = expenses.filter { it.currency == CurrencyCode.CDF }.sumOf { it.amount }

        return TodayBusinessSnapshot(
            dayKey = today,
            salesUsdTotal = usdSales.sumOf { it.totalPrice },
            salesUsdProfit = usdSales.sumOf { it.profitAmount },
            collectionsUsdTotal = usdCollections,
            expensesUsdTotal = usdExpenses,
            salesCdfTotal = cdfSales.sumOf { it.totalPrice },
            salesCdfProfit = cdfSales.sumOf { it.profitAmount },
            collectionsCdfTotal = cdfCollections,
            expensesCdfTotal = cdfExpenses
        )
    }

    suspend fun seedKolweziSampleData() {
        val now = TimeUtils.nowMillis()
        val today = TimeUtils.todayKey(now)
        val dueSoonEarlyBird = TimeUtils.defaultDueDateMillis(now, daysAhead = 14)

        val c1 = localDb.customerDao().insert(
            CustomerEntity(
                name = "Dépôt Mwamba",
                phone = "+243 992 120 772",
                address = "Manika, Kolwezi",
                zone = "Manika",
                gpsLat = -10.7235,
                gpsLng = 25.4920,
                source = CustomerSource.WHATSAPP,
                loyaltyPoints = 40,
                createdAt = now,
                updatedAt = now
            )
        )
        val c2 = localDb.customerDao().insert(
            CustomerEntity(
                name = "Quincaillerie Dilala",
                phone = "+243 970 903 085",
                address = "Dilala, Kolwezi",
                zone = "Dilala",
                gpsLat = -10.7112,
                gpsLng = 25.4615,
                source = CustomerSource.FACEBOOK,
                loyaltyPoints = 25,
                createdAt = now,
                updatedAt = now
            )
        )
        localDb.customerDao().insert(
            CustomerEntity(
                name = "Marché Musompo",
                phone = "+243 994 128 810",
                address = "Musompo, Kolwezi",
                zone = "Musompo",
                gpsLat = -10.7310,
                gpsLng = 25.4480,
                source = CustomerSource.TIKTOK,
                loyaltyPoints = 10,
                createdAt = now,
                updatedAt = now
            )
        )
        localDb.customerDao().insert(
            CustomerEntity(
                name = "Entrepôt Tenke-Route (Radar)",
                phone = "+243 991 550 321",
                address = "Axe Lualaba (> 18 km)",
                zone = "Axe Lualaba",
                gpsLat = -10.5850,
                gpsLng = 25.5650,
                source = CustomerSource.REFERRAL,
                loyaltyPoints = 55,
                createdAt = now,
                updatedAt = now
            )
        )

        val p1 = localDb.productDao().insert(
            ProductEntity(
                name = "Mixeur Électrique Pro 2L",
                sku = "KN-MIX-2L",
                category = ProductCategory.CUISINE,
                costUsd = 28.0,
                costCdf = 79000.0,
                priceUsd = 45.0,
                priceCdf = 128000.0,
                installmentPriceUsd = 48.0,
                installmentPriceCdf = 136000.0,
                stockQuantity = 3,
                minStockThreshold = 5,
                createdAt = now,
                updatedAt = now
            )
        )
        val p2 = localDb.productDao().insert(
            ProductEntity(
                name = "Coffret Soin & Lissage Beauté",
                sku = "KN-SOIN-02",
                category = ProductCategory.BEAUTE,
                costUsd = 18.0,
                costCdf = 51000.0,
                priceUsd = 30.0,
                priceCdf = 85000.0,
                installmentPriceUsd = 32.0,
                installmentPriceCdf = 91000.0,
                stockQuantity = 16,
                minStockThreshold = 5,
                createdAt = now,
                updatedAt = now
            )
        )
        localDb.productDao().insert(
            ProductEntity(
                name = "Batterie Casseroles Inox 12 Pcs",
                sku = "KN-CAS-12",
                category = ProductCategory.CUISINE,
                costUsd = 42.0,
                costCdf = 119000.0,
                priceUsd = 65.0,
                priceCdf = 185000.0,
                stockQuantity = 11,
                minStockThreshold = 5,
                createdAt = now,
                updatedAt = now
            )
        )
        localDb.productDao().insert(
            ProductEntity(
                name = "Fer Vapeur & Table Maison",
                sku = "KN-FER-04",
                category = ProductCategory.MAISON,
                costUsd = 22.0,
                costCdf = 62000.0,
                priceUsd = 35.0,
                priceCdf = 99000.0,
                stockQuantity = 4,
                minStockThreshold = 5,
                createdAt = now,
                updatedAt = now
            )
        )

        val sale1Id = localDb.saleDao().insertSale(
            SaleEntity(
                customerId = c1,
                productId = p1,
                customerName = "Dépôt Mwamba",
                productName = "Mixeur Électrique Pro 2L",
                customerSource = CustomerSource.WHATSAPP,
                type = SaleType.INSTALLMENT,
                quantity = 2,
                totalPrice = 90.0,
                profitAmount = 34.0,
                currency = CurrencyCode.USD,
                paidAmount = 30.0,
                remainingAmount = 60.0,
                dueDate = dueSoonEarlyBird,
                isGiveawayEntry = true,
                installmentCount = 3,
                createdAt = now,
                dayKey = today
            )
        )
        localDb.transactionDao().insertTransaction(
            TransactionEntity(
                type = TransactionType.SALE,
                amount = 30.0,
                currency = CurrencyType.USD,
                paymentChannel = PaymentChannel.CASH_USD,
                customerName = "Dépôt Mwamba",
                costOfGoods = 56.0,
                description = "Vente #$sale1Id: Mixeur Électrique Pro 2L (x2)",
                timestamp = now,
                syncStatus = SyncStatus.PENDING
            )
        )
        val sale2Id = localDb.saleDao().insertSale(
            SaleEntity(
                customerId = c2,
                productId = p2,
                customerName = "Boutique Dilala Beauté",
                productName = "Coffret Soin & Lissage Beauté",
                customerSource = CustomerSource.FACEBOOK,
                type = SaleType.INSTALLMENT,
                quantity = 3,
                totalPrice = 255000.0,
                profitAmount = 102000.0,
                currency = CurrencyCode.CDF,
                paidAmount = 95000.0,
                remainingAmount = 160000.0,
                dueDate = dueSoonEarlyBird,
                isGiveawayEntry = false,
                installmentCount = 3,
                createdAt = now,
                dayKey = today
            )
        )
        localDb.transactionDao().insertTransaction(
            TransactionEntity(
                type = TransactionType.SALE,
                amount = 95000.0,
                currency = CurrencyType.CDF,
                paymentChannel = PaymentChannel.CASH_CDF,
                customerName = "Boutique Dilala Beauté",
                costOfGoods = 153000.0,
                description = "Vente #$sale2Id: Coffret Soin & Lissage Beauté (x3)",
                timestamp = now,
                syncStatus = SyncStatus.PENDING
            )
        )
        val payId = localDb.paymentDao().insert(
            PaymentEntity(
                saleId = sale1Id,
                customerName = "Dépôt Mwamba",
                amount = 85.0,
                discountApplied = 0.0,
                currency = CurrencyCode.USD,
                paymentDate = now,
                dayKey = today
            )
        )
        localDb.transactionDao().insertTransaction(
            TransactionEntity(
                type = TransactionType.COLLECTION,
                amount = 85.0,
                currency = CurrencyType.USD,
                paymentChannel = PaymentChannel.CASH_USD,
                customerName = "Dépôt Mwamba",
                description = "Encaissement #REC-$payId vente #$sale1Id",
                timestamp = now,
                syncStatus = SyncStatus.PENDING
            )
        )
        localDb.expenseDao().recordExpenseAtomic(
            expense = ExpenseEntity(
                title = "Carburant livraison Kolwezi",
                amount = 10.0,
                currency = CurrencyCode.USD,
                expenseDate = now,
                dayKey = today,
                category = ExpenseCategory.FUEL,
                responsibleName = "Agent Kolwezi"
            ),
            transactionDao = localDb.transactionDao()
        )
    }
}

data class TodayBusinessSnapshot(
    val dayKey: String,
    val salesUsdTotal: Double,
    val salesUsdProfit: Double,
    val collectionsUsdTotal: Double,
    val expensesUsdTotal: Double,
    val salesCdfTotal: Double,
    val salesCdfProfit: Double,
    val collectionsCdfTotal: Double,
    val expensesCdfTotal: Double
)

