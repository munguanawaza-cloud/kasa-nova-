package com.example.domain

import android.content.Context
import com.example.core.CrashReporter
import com.example.data.firebase.KasaFirebaseService
import com.example.data.local.CurrencyCode
import com.example.data.local.CustomerEntity
import com.example.data.local.InstallmentReminderEntity
import com.example.data.local.InstallmentScheduleEntity
import com.example.data.local.InstallmentScheduleStatus
import com.example.data.local.KasaDatabase
import com.example.data.local.PaymentEntity
import com.example.data.local.ReminderChannelMode
import com.example.data.local.ReminderDispatchStatus
import com.example.data.local.ReminderTriggerType
import com.example.data.local.SaleEntity
import com.example.data.local.SaleType
import com.example.utils.TimeUtils
import com.google.firebase.FirebaseApp
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.tasks.await
import java.util.Locale
import java.util.UUID

data class WhatsAppApiStatus(
    val accountConnected: Boolean = false,
    val authenticated: Boolean = false,
    val phoneNumberVerified: Boolean = false,
    val messagingPermissionActive: Boolean = false,
    val approvedTemplatesVerified: Boolean = false,
    val lastDeliveryVerified: Boolean = false,
    val businessDisplayPhone: String = "",
    val statusDetail: String = "Non connecté : API WhatsApp Business non configurée",
    val checkedAtMillis: Long = 0L
) {
    /**
     * Automatic API sending is permitted ONLY when all 5 upstream Meta Graph API checks pass.
     */
    val isReadyForAutoSend: Boolean
        get() = accountConnected &&
            authenticated &&
            phoneNumberVerified &&
            messagingPermissionActive &&
            approvedTemplatesVerified

    val isFullyVerified: Boolean
        get() = isReadyForAutoSend && lastDeliveryVerified
}

sealed class WhatsAppDispatchResult {
    data class Success(
        val providerMessageId: String,
        val deliveredAtMillis: Long
    ) : WhatsAppDispatchResult()

    data class Failure(
        val reason: String,
        val incompleteIntegration: Boolean = false
    ) : WhatsAppDispatchResult()
}

interface WhatsAppGateway {
    suspend fun verifyIntegrationStatus(): WhatsAppApiStatus
    suspend fun sendTemplateOrTextMessage(
        phoneDigits: String,
        templateName: String,
        messageFr: String,
        metadata: Map<String, String>
    ): WhatsAppDispatchResult
}

/**
 * Production WhatsApp gateway backed exclusively by Firebase Cloud Functions calling the
 * official Meta WhatsApp Business Platform Graph API. Never stores permanent tokens in the APK,
 * and never reports success unless all verification checks and Graph API delivery succeed.
 */
class FirebaseWhatsAppGateway(private val context: Context) : WhatsAppGateway {
    private val appContext = context.applicationContext

    override suspend fun verifyIntegrationStatus(): WhatsAppApiStatus {
        val now = TimeUtils.nowMillis()
        val user = KasaFirebaseService.currentUser(appContext)
        if (user == null || FirebaseApp.getApps(appContext).isEmpty()) {
            return WhatsAppApiStatus(
                accountConnected = false,
                authenticated = false,
                phoneNumberVerified = false,
                messagingPermissionActive = false,
                approvedTemplatesVerified = false,
                lastDeliveryVerified = false,
                statusDetail = "Non connecté : session Firebase ou passerelle Meta requise. Envoi manuel WhatsApp disponible.",
                checkedAtMillis = now
            )
        }

        return try {
            val result = FirebaseFunctions.getInstance()
                .getHttpsCallable("getWhatsAppBusinessStatus")
                .call()
                .await()
            @Suppress("UNCHECKED_CAST")
            val data = result.getData() as? Map<String, Any?> ?: emptyMap()
            val connected = data["accountConnected"] as? Boolean ?: false
            val auth = data["authenticated"] as? Boolean ?: false
            val phoneOk = data["phoneNumberVerified"] as? Boolean ?: false
            val permissionOk = data["messagingPermissionActive"] as? Boolean ?: false
            val templatesOk = data["approvedTemplatesVerified"] as? Boolean ?: false
            val deliveryOk = data["lastDeliveryVerified"] as? Boolean ?: false
            val displayPhone = data["businessDisplayPhone"] as? String ?: ""
            val detail = (data["statusDetail"] as? String).orEmpty().ifBlank {
                if (connected && auth && phoneOk && permissionOk && templatesOk) {
                    "Connecté à WhatsApp Business Platform API"
                } else {
                    "Intégration incomplète : identifiants Meta WhatsApp Business manquants côté serveur."
                }
            }
            WhatsAppApiStatus(
                accountConnected = connected,
                authenticated = auth,
                phoneNumberVerified = phoneOk,
                messagingPermissionActive = permissionOk,
                approvedTemplatesVerified = templatesOk,
                lastDeliveryVerified = deliveryOk,
                businessDisplayPhone = displayPhone,
                statusDetail = detail,
                checkedAtMillis = now
            )
        } catch (e: Exception) {
            CrashReporter.logBreadcrumb("WhatsAppGateway", "Status check fallback: ${e.message}")
            WhatsAppApiStatus(
                accountConnected = false,
                authenticated = true,
                phoneNumberVerified = false,
                messagingPermissionActive = false,
                approvedTemplatesVerified = false,
                lastDeliveryVerified = false,
                statusDetail = "Non connecté (${e.message ?: "service Cloud indisponible"}). Mode manuel actif.",
                checkedAtMillis = now
            )
        }
    }

    override suspend fun sendTemplateOrTextMessage(
        phoneDigits: String,
        templateName: String,
        messageFr: String,
        metadata: Map<String, String>
    ): WhatsAppDispatchResult {
        val user = KasaFirebaseService.currentUser(appContext)
        if (user == null || FirebaseApp.getApps(appContext).isEmpty()) {
            return WhatsAppDispatchResult.Failure(
                reason = "Non authentifié : envoi API impossible (utilisez l'envoi manuel WhatsApp).",
                incompleteIntegration = true
            )
        }

        return try {
            val payload = hashMapOf<String, Any>(
                "toPhone" to phoneDigits,
                "templateName" to templateName,
                "messageFr" to messageFr,
                "metadata" to metadata
            )
            val result = FirebaseFunctions.getInstance()
                .getHttpsCallable("sendWhatsAppBusinessReminder")
                .call(payload)
                .await()
            @Suppress("UNCHECKED_CAST")
            val data = result.getData() as? Map<String, Any?> ?: emptyMap()
            val sent = data["sent"] as? Boolean ?: false
            val messageId = (data["providerMessageId"] as? String).orEmpty()
            if (sent && messageId.isNotBlank()) {
                WhatsAppDispatchResult.Success(
                    providerMessageId = messageId,
                    deliveredAtMillis = TimeUtils.nowMillis()
                )
            } else {
                WhatsAppDispatchResult.Failure(
                    reason = (data["reason"] as? String).orEmpty().ifBlank {
                        "Échec d'envoi WhatsApp Cloud API : confirmation wamid absente"
                    },
                    incompleteIntegration = data["incompleteIntegration"] as? Boolean ?: true
                )
            }
        } catch (e: Exception) {
            WhatsAppDispatchResult.Failure(
                reason = e.message ?: "Erreur réseau ou serveur WhatsApp Business API",
                incompleteIntegration = true
            )
        }
    }
}

data class ReminderScanSummary(
    val evaluatedSchedules: Int,
    val newlyCreatedCount: Int,
    val sentViaApiCount: Int,
    val pendingManualCount: Int,
    val failedApiCount: Int,
    val skippedDuplicateCount: Int,
    val apiStatus: WhatsAppApiStatus,
    val scannedAtMillis: Long
)

class WhatsAppReminderEngine(
    private val localDb: KasaDatabase,
    private val gateway: WhatsAppGateway
) {

    suspend fun refreshApiStatus(): WhatsAppApiStatus = gateway.verifyIntegrationStatus()

    /**
     * Scans all active installment sales and open installments, evaluates reminder stage
     * (`D_MINUS_3`, `D_MINUS_1`, `D_0`, `OVERDUE_FOLLOWUP`), prevents duplicate notifications
     * via `dedup_key`, and dispatches via verified Meta Graph API or queues `PENDING_MANUAL`.
     *
     * Never alters `due_date`, never creates `PaymentEntity`, and never marks installments `PAID`.
     */
    suspend fun runReminderScan(nowMillis: Long = TimeUtils.nowMillis()): ReminderScanSummary {
        val status = gateway.verifyIntegrationStatus()
        val dayKey = TimeUtils.todayKey(nowMillis)
        val sales = localDb.saleDao().getAllNow()
        val schedules = localDb.installmentScheduleDao().getAllNow()
        val customers = localDb.customerDao().getAllNow().associateBy { it.id }
        val reminderDao = localDb.installmentReminderDao()

        val activeInstallmentSales = sales
            .filter { !it.isCancelled && it.type == SaleType.INSTALLMENT && it.remainingAmount > 0.001 }
            .associateBy { it.id }

        val schedulesBySale = schedules.groupBy { it.saleId }

        var evaluated = 0
        var newlyCreated = 0
        var sentApi = 0
        var pendingManual = 0
        var failedApi = 0
        var skippedDuplicate = 0

        for ((saleId, sale) in activeInstallmentSales) {
            val saleSchedules = schedulesBySale[saleId].orEmpty()
            val totalInstallments = saleSchedules.size.coerceAtLeast(sale.installmentCount.coerceAtLeast(1))
            val customer = customers[sale.customerId]
            val customerName = customer?.name?.ifBlank { sale.customerName } ?: sale.customerName
            val customerPhone = customer?.phone.orEmpty()

            for (schedule in saleSchedules) {
                val dynamicStatus = InstallmentEngine.evaluateStatus(schedule, nowMillis)
                if (dynamicStatus == InstallmentScheduleStatus.PAID ||
                    dynamicStatus == InstallmentScheduleStatus.CANCELLED
                ) {
                    continue
                }
                evaluated++

                // Keep persisted schedule status aligned with dynamic calendar evaluation without touching dueDate
                if (schedule.status != dynamicStatus &&
                    (dynamicStatus == InstallmentScheduleStatus.OVERDUE ||
                        dynamicStatus == InstallmentScheduleStatus.DUE_TODAY)
                ) {
                    localDb.installmentScheduleDao().update(
                        schedule.copy(
                            status = dynamicStatus,
                            updatedAt = nowMillis,
                            isSynced = false
                        )
                    )
                }

                val trigger = resolveTriggerForSchedule(schedule.dueDate, nowMillis) ?: continue
                val dedupKey = buildDedupKey(
                    saleId = saleId,
                    installmentNumber = schedule.installmentNumber,
                    triggerType = trigger,
                    scheduledDayKey = dayKey
                )
                if (reminderDao.findByDedupKey(dedupKey) != null) {
                    skippedDuplicate++
                    continue
                }

                val remainingInst = InstallmentEngine.remainingBalance(schedule)
                val invoiceNumber = schedule.invoiceNumber.ifBlank { "#KN-$saleId" }
                val messageFr = formatFrenchInstallmentReminder(
                    customerName = customerName,
                    invoiceNumber = invoiceNumber,
                    installmentNumber = schedule.installmentNumber,
                    totalInstallments = totalInstallments,
                    installmentAmount = remainingInst,
                    remainingInvoiceBalance = sale.remainingAmount,
                    currency = schedule.currency,
                    dueDateMillis = schedule.dueDate,
                    triggerType = trigger
                )

                val normalizedPhone = normalizeCustomerWhatsAppDigits(customerPhone)
                val baseRecord = InstallmentReminderEntity(
                    remoteId = "rem_${UUID.randomUUID().toString().replace("-", "").take(16)}",
                    dedupKey = dedupKey,
                    saleId = saleId,
                    invoiceNumber = invoiceNumber,
                    scheduleId = schedule.id,
                    installmentNumber = schedule.installmentNumber,
                    customerId = sale.customerId,
                    customerName = customerName,
                    customerPhone = customerPhone,
                    currency = schedule.currency,
                    installmentAmount = remainingInst,
                    remainingBalance = sale.remainingAmount,
                    dueDate = schedule.dueDate,
                    triggerType = trigger,
                    messageFr = messageFr,
                    channelMode = if (status.isReadyForAutoSend) {
                        ReminderChannelMode.WHATSAPP_CLOUD_API
                    } else {
                        ReminderChannelMode.WHATSAPP_MANUAL
                    },
                    status = ReminderDispatchStatus.PENDING_MANUAL,
                    scheduledDayKey = dayKey,
                    createdAt = nowMillis,
                    updatedAt = nowMillis,
                    isSynced = false
                )

                val insertedId = reminderDao.insertIgnore(baseRecord)
                if (insertedId <= 0L) {
                    skippedDuplicate++
                    continue
                }
                newlyCreated++

                if (status.isReadyForAutoSend) {
                    if (normalizedPhone.length < 8) {
                        reminderDao.update(
                            baseRecord.copy(
                                id = insertedId,
                                status = ReminderDispatchStatus.FAILED,
                                failureReason = "Numéro WhatsApp client invalide ou manquant",
                                updatedAt = nowMillis
                            )
                        )
                        failedApi++
                    } else {
                        when (
                            val dispatch = gateway.sendTemplateOrTextMessage(
                                phoneDigits = normalizedPhone,
                                templateName = TEMPLATE_REMINDER_FR,
                                messageFr = messageFr,
                                metadata = mapOf(
                                    "saleId" to saleId.toString(),
                                    "invoiceNumber" to invoiceNumber,
                                    "installmentNumber" to schedule.installmentNumber.toString(),
                                    "triggerType" to trigger
                                )
                            )
                        ) {
                            is WhatsAppDispatchResult.Success -> {
                                reminderDao.update(
                                    baseRecord.copy(
                                        id = insertedId,
                                        status = ReminderDispatchStatus.SENT_API,
                                        providerMessageId = dispatch.providerMessageId,
                                        sentAtMillis = dispatch.deliveredAtMillis,
                                        updatedAt = dispatch.deliveredAtMillis,
                                        isSynced = false
                                    )
                                )
                                sentApi++
                            }

                            is WhatsAppDispatchResult.Failure -> {
                                reminderDao.update(
                                    baseRecord.copy(
                                        id = insertedId,
                                        status = ReminderDispatchStatus.FAILED,
                                        failureReason = dispatch.reason,
                                        updatedAt = nowMillis,
                                        isSynced = false
                                    )
                                )
                                failedApi++
                            }
                        }
                    }
                } else {
                    pendingManual++
                }
            }
        }

        // Sync customer OVERDUE status based on refreshed schedule evaluations
        syncCustomerStatuses(customers.values.toList(), sales, schedules, nowMillis)

        return ReminderScanSummary(
            evaluatedSchedules = evaluated,
            newlyCreatedCount = newlyCreated,
            sentViaApiCount = sentApi,
            pendingManualCount = pendingManual,
            failedApiCount = failedApi,
            skippedDuplicateCount = skippedDuplicate,
            apiStatus = status,
            scannedAtMillis = nowMillis
        )
    }

    /**
     * Called right after a payment is recorded atomically:
     * 1) Cancels open reminders for schedules that are now `PAID` (or full sale if balance == 0).
     * 2) Recomputes customer status (`COMPLETED` / `INSTALLMENT` / `OVERDUE`).
     * 3) Queues or dispatches a French payment receipt notification.
     */
    suspend fun onPaymentRecorded(
        sale: SaleEntity,
        payment: PaymentEntity,
        customer: CustomerEntity?,
        schedulesAfterPayment: List<InstallmentScheduleEntity>,
        nowMillis: Long = TimeUtils.nowMillis()
    ): InstallmentReminderEntity {
        val reminderDao = localDb.installmentReminderDao()
        val invoiceNumber = "#KN-${sale.id}"

        // Cancel pending/failed reminders for any installment now PAID
        for (schedule in schedulesAfterPayment) {
            if (schedule.status == InstallmentScheduleStatus.PAID) {
                reminderDao.cancelPendingForSchedule(schedule.id, nowMillis)
            }
        }
        if (sale.remainingAmount <= 0.01) {
            reminderDao.cancelPendingForSale(sale.id, nowMillis)
        }

        // Update customer status
        if (customer != null) {
            val allSales = localDb.saleDao().getAllNow().filter { it.customerId == customer.id }
            val allSchedules = localDb.installmentScheduleDao().getForCustomer(customer.id)
            val nextStatus = InstallmentEngine.recomputeCustomerStatus(
                customer = customer,
                salesForCustomer = allSales,
                schedulesForCustomer = allSchedules,
                nowMillis = nowMillis
            )
            if (customer.status != nextStatus) {
                localDb.customerDao().updateStatus(customer.id, nextStatus, nowMillis)
            }
        }

        val status = gateway.verifyIntegrationStatus()
        val dayKey = TimeUtils.todayKey(nowMillis)
        val customerName = customer?.name?.ifBlank { sale.customerName } ?: sale.customerName
        val customerPhone = customer?.phone.orEmpty()
        val normalizedPhone = normalizeCustomerWhatsAppDigits(customerPhone)
        val receiptFr = formatFrenchPaymentReceipt(
            customerName = customerName,
            invoiceNumber = invoiceNumber,
            paymentAmount = payment.amount,
            discountApplied = payment.discountApplied,
            remainingInvoiceBalance = sale.remainingAmount,
            currency = sale.currency,
            paymentDateMillis = payment.paymentDate
        )
        val dedupKey = "receipt_sale_${sale.id}_pay_${payment.id}_${payment.paymentDate}"

        val baseReceipt = InstallmentReminderEntity(
            remoteId = "rem_${UUID.randomUUID().toString().replace("-", "").take(16)}",
            dedupKey = dedupKey,
            saleId = sale.id,
            invoiceNumber = invoiceNumber,
            scheduleId = schedulesAfterPayment.lastOrNull { it.paidAt == payment.paymentDate }?.id ?: 0L,
            installmentNumber = schedulesAfterPayment.lastOrNull { it.paidAt == payment.paymentDate }?.installmentNumber ?: 0,
            customerId = sale.customerId,
            customerName = customerName,
            customerPhone = customerPhone,
            currency = sale.currency,
            installmentAmount = payment.amount,
            remainingBalance = sale.remainingAmount,
            dueDate = sale.dueDate,
            triggerType = ReminderTriggerType.PAYMENT_RECEIPT,
            messageFr = receiptFr,
            channelMode = if (status.isReadyForAutoSend) {
                ReminderChannelMode.WHATSAPP_CLOUD_API
            } else {
                ReminderChannelMode.WHATSAPP_MANUAL
            },
            status = ReminderDispatchStatus.PENDING_MANUAL,
            scheduledDayKey = dayKey,
            createdAt = nowMillis,
            updatedAt = nowMillis,
            isSynced = false
        )

        val receiptId = reminderDao.insert(baseReceipt)
        var finalReceipt = baseReceipt.copy(id = receiptId)
        if (status.isReadyForAutoSend && normalizedPhone.length >= 8) {
            finalReceipt = when (
                val dispatch = gateway.sendTemplateOrTextMessage(
                    phoneDigits = normalizedPhone,
                    templateName = TEMPLATE_RECEIPT_FR,
                    messageFr = receiptFr,
                    metadata = mapOf(
                        "saleId" to sale.id.toString(),
                        "invoiceNumber" to invoiceNumber,
                        "paymentId" to payment.id.toString(),
                        "triggerType" to ReminderTriggerType.PAYMENT_RECEIPT
                    )
                )
            ) {
                is WhatsAppDispatchResult.Success -> finalReceipt.copy(
                    status = ReminderDispatchStatus.SENT_API,
                    providerMessageId = dispatch.providerMessageId,
                    sentAtMillis = dispatch.deliveredAtMillis,
                    updatedAt = dispatch.deliveredAtMillis,
                    isSynced = false
                )

                is WhatsAppDispatchResult.Failure -> finalReceipt.copy(
                    status = ReminderDispatchStatus.FAILED,
                    failureReason = dispatch.reason,
                    updatedAt = nowMillis,
                    isSynced = false
                )
            }
            reminderDao.update(finalReceipt)
        }
        return finalReceipt
    }

    suspend fun markSentManually(reminderId: Long, nowMillis: Long = TimeUtils.nowMillis()): Result<InstallmentReminderEntity> {
        return try {
            val dao = localDb.installmentReminderDao()
            val existing = dao.getById(reminderId) ?: throw IllegalStateException("Rappel introuvable")
            require(existing.status != ReminderDispatchStatus.CANCELLED) { "Rappel annulé" }
            val updated = existing.copy(
                channelMode = ReminderChannelMode.WHATSAPP_MANUAL,
                status = ReminderDispatchStatus.SENT_MANUAL,
                sentAtMillis = nowMillis,
                updatedAt = nowMillis,
                failureReason = "",
                isSynced = false
            )
            dao.update(updated)
            Result.success(updated)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun retrySendViaApi(reminderId: Long, nowMillis: Long = TimeUtils.nowMillis()): Result<InstallmentReminderEntity> {
        return try {
            val dao = localDb.installmentReminderDao()
            val existing = dao.getById(reminderId) ?: throw IllegalStateException("Rappel introuvable")
            require(existing.status != ReminderDispatchStatus.CANCELLED) { "Rappel annulé" }
            val status = gateway.verifyIntegrationStatus()
            require(status.isReadyForAutoSend) { status.statusDetail }
            val phoneDigits = normalizeCustomerWhatsAppDigits(existing.customerPhone)
            require(phoneDigits.length >= 8) { "Numéro WhatsApp client invalide" }

            val template = if (existing.triggerType == ReminderTriggerType.PAYMENT_RECEIPT) {
                TEMPLATE_RECEIPT_FR
            } else {
                TEMPLATE_REMINDER_FR
            }
            val updated = when (
                val res = gateway.sendTemplateOrTextMessage(
                    phoneDigits = phoneDigits,
                    templateName = template,
                    messageFr = existing.messageFr,
                    metadata = mapOf(
                        "saleId" to existing.saleId.toString(),
                        "invoiceNumber" to existing.invoiceNumber,
                        "installmentNumber" to existing.installmentNumber.toString(),
                        "triggerType" to existing.triggerType
                    )
                )
            ) {
                is WhatsAppDispatchResult.Success -> existing.copy(
                    channelMode = ReminderChannelMode.WHATSAPP_CLOUD_API,
                    status = ReminderDispatchStatus.SENT_API,
                    providerMessageId = res.providerMessageId,
                    failureReason = "",
                    sentAtMillis = res.deliveredAtMillis,
                    updatedAt = res.deliveredAtMillis,
                    isSynced = false
                )

                is WhatsAppDispatchResult.Failure -> existing.copy(
                    channelMode = ReminderChannelMode.WHATSAPP_CLOUD_API,
                    status = ReminderDispatchStatus.FAILED,
                    failureReason = res.reason,
                    updatedAt = nowMillis,
                    isSynced = false
                )
            }
            dao.update(updated)
            if (updated.status == ReminderDispatchStatus.SENT_API) {
                Result.success(updated)
            } else {
                Result.failure(IllegalStateException(updated.failureReason))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun syncCustomerStatuses(
        customers: List<CustomerEntity>,
        sales: List<SaleEntity>,
        schedules: List<InstallmentScheduleEntity>,
        nowMillis: Long
    ) {
        val salesByCust = sales.groupBy { it.customerId }
        val schedulesByCust = schedules.groupBy { it.customerId }
        for (cust in customers) {
            val recomputed = InstallmentEngine.recomputeCustomerStatus(
                customer = cust,
                salesForCustomer = salesByCust[cust.id].orEmpty(),
                schedulesForCustomer = schedulesByCust[cust.id].orEmpty(),
                nowMillis = nowMillis
            )
            if (cust.status != recomputed) {
                localDb.customerDao().updateStatus(cust.id, recomputed, nowMillis)
            }
        }
    }

    companion object {
        const val TEMPLATE_REMINDER_FR = "kasa_installment_reminder_fr"
        const val TEMPLATE_RECEIPT_FR = "kasa_payment_receipt_fr"

        fun resolveTriggerForSchedule(dueDateMillis: Long, nowMillis: Long): String? {
            if (dueDateMillis <= 0L) return null
            val daysUntilDue = InstallmentEngine.calendarDayDiff(nowMillis, dueDateMillis)
            return when {
                daysUntilDue == 3L -> ReminderTriggerType.D_MINUS_3
                daysUntilDue == 1L -> ReminderTriggerType.D_MINUS_1
                daysUntilDue == 0L -> ReminderTriggerType.D_0
                daysUntilDue < 0L -> {
                    val overdueDays = -daysUntilDue
                    if (overdueDays == 1L || overdueDays == 3L || overdueDays == 7L || overdueDays == 14L ||
                        (overdueDays > 14L && overdueDays % 7L == 0L)
                    ) {
                        ReminderTriggerType.OVERDUE_FOLLOWUP
                    } else {
                        null
                    }
                }
                else -> null
            }
        }

        fun buildDedupKey(
            saleId: Long,
            installmentNumber: Int,
            triggerType: String,
            scheduledDayKey: String
        ): String = "sale_${saleId}_inst_${installmentNumber}_${triggerType}_$scheduledDayKey"

        fun normalizeCustomerWhatsAppDigits(phoneRaw: String): String {
            var digits = phoneRaw.filter { it.isDigit() }
            if (digits.isBlank()) return ""
            if (digits.startsWith("00") && digits.length > 4) {
                digits = digits.drop(2)
            }
            if (digits.startsWith("2430") && digits.length >= 12) {
                digits = "243" + digits.drop(4)
            } else if (digits.startsWith("0") && digits.length in 9..11) {
                digits = "243" + digits.drop(1)
            }
            return if (digits.length >= 8) digits else ""
        }

        fun formatAmountWithCurrencyFr(amount: Double, currency: String): String {
            return if (currency == CurrencyCode.USD) {
                "$${String.format(Locale.US, "%.2f", amount)} USD"
            } else {
                "${String.format(Locale.US, "%,.0f", amount)} CDF"
            }
        }

        fun formatFrenchInstallmentReminder(
            customerName: String,
            invoiceNumber: String,
            installmentNumber: Int,
            totalInstallments: Int,
            installmentAmount: Double,
            remainingInvoiceBalance: Double,
            currency: String,
            dueDateMillis: Long,
            triggerType: String
        ): String {
            val dueText = TimeUtils.formatDateOnly(dueDateMillis)
            val instAmountStr = formatAmountWithCurrencyFr(installmentAmount, currency)
            val remBalanceStr = formatAmountWithCurrencyFr(remainingInvoiceBalance, currency)

            val introLine = when (triggerType) {
                ReminderTriggerType.D_MINUS_3 ->
                    "Rappel amical : votre prochaine tranche arrive à échéance dans 3 jours (le $dueText)."
                ReminderTriggerType.D_MINUS_1 ->
                    "Rappel important : votre échéance est prévue pour demain, le $dueText."
                ReminderTriggerType.D_0 ->
                    "Rappel du jour : votre échéance arrive à terme aujourd'hui ($dueText)."
                ReminderTriggerType.OVERDUE_FOLLOWUP ->
                    "Relance de paiement : votre échéance prévue le $dueText est actuellement en retard."
                else ->
                    "Information sur votre échéancier de paiement."
            }

            return buildString {
                appendLine("Bonjour $customerName,")
                appendLine()
                appendLine("Message de *KASA NOVA* (Kolwezi) :")
                appendLine(introLine)
                appendLine("• Facture : $invoiceNumber")
                appendLine("• Tranche : #$installmentNumber/$totalInstallments")
                appendLine("• Montant de la tranche : $instAmountStr")
                appendLine("• Date d'échéance : $dueText")
                appendLine("• Solde restant total : $remBalanceStr")
                appendLine()
                append("Merci pour votre confiance et votre fidélité chez KASA NOVA.")
            }
        }

        fun formatFrenchPaymentReceipt(
            customerName: String,
            invoiceNumber: String,
            paymentAmount: Double,
            discountApplied: Double,
            remainingInvoiceBalance: Double,
            currency: String,
            paymentDateMillis: Long
        ): String {
            val paidDate = TimeUtils.formatDateOnly(paymentDateMillis)
            val paidStr = formatAmountWithCurrencyFr(paymentAmount, currency)
            val remainingStr = formatAmountWithCurrencyFr(remainingInvoiceBalance, currency)

            return buildString {
                appendLine("Bonjour $customerName,")
                appendLine()
                appendLine("*KASA NOVA* confirme la réception de votre paiement :")
                appendLine("• Facture : $invoiceNumber")
                appendLine("• Date de paiement : $paidDate")
                appendLine("• Montant encaissé : $paidStr")
                if (discountApplied > 0.009) {
                    appendLine("• Remise Early-Bird : ${formatAmountWithCurrencyFr(discountApplied, currency)}")
                }
                if (remainingInvoiceBalance <= 0.01) {
                    appendLine("• Statut facture : *SOLDÉE (0 $currency restant)*")
                } else {
                    appendLine("• Solde restant sur facture : $remainingStr")
                }
                appendLine()
                append("Merci pour votre paiement — KASA NOVA Kolwezi.")
            }
        }
    }
}
