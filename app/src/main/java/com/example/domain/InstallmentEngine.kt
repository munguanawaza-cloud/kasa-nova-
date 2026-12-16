package com.example.domain

import androidx.room.withTransaction
import com.example.data.local.AuditLogEntity
import com.example.data.local.CurrencyCode
import com.example.data.local.CustomerEntity
import com.example.data.local.CustomerStatus
import com.example.data.local.InstallmentScheduleEntity
import com.example.data.local.InstallmentScheduleStatus
import com.example.data.local.KasaDatabase
import com.example.data.local.SaleEntity
import com.example.data.local.SaleType
import com.example.utils.TimeUtils
import java.util.Calendar
import java.util.TimeZone
import java.util.UUID
import kotlin.math.roundToLong

data class RescheduleOutcome(
    val updatedSchedule: InstallmentScheduleEntity,
    val auditLog: AuditLogEntity
)

object InstallmentEngine {
    private val lubumbashiTz: TimeZone = TimeZone.getTimeZone("Africa/Lubumbashi")

    fun roundCurrencyAmount(value: Double, currency: String): Double {
        if (!value.isFinite()) return 0.0
        return if (currency == CurrencyCode.USD) {
            (value * 100.0).roundToLong() / 100.0
        } else {
            value.roundToLong().toDouble()
        }
    }

    /**
     * Strictly forbids creating standalone installment schedules that are not
     * attached to an existing invoice (`saleId`) and customer (`customerId`).
     */
    fun validateLinkedScheduleCreation(saleId: Long, customerId: Long) {
        require(saleId > 0L && customerId > 0L) {
            "Création d'échéancier isolé interdite : une facture et un client liés sont obligatoires."
        }
    }

    /**
     * Generates an invoice-linked installment schedule from the invoice total, down payment,
     * installment count, and due dates.
     */
    fun generateSchedulesForInvoice(
        saleId: Long,
        customerId: Long,
        totalPrice: Double,
        paidDownPayment: Double,
        installmentCount: Int,
        nowMillis: Long,
        finalDueDateMillis: Long,
        currency: String,
        firstDueDateMillis: Long? = null,
        intervalDays: Int = 30
    ): List<InstallmentScheduleEntity> {
        require(customerId > 0L) { "Client requis pour générer l'échéancier de facture" }
        require(totalPrice.isFinite() && totalPrice > 0.0) { "Total facture invalide" }
        require(paidDownPayment.isFinite() && paidDownPayment >= 0.0 && paidDownPayment <= totalPrice + 0.001) {
            "Marge ou acompte initial invalide"
        }
        require(currency == CurrencyCode.USD || currency == CurrencyCode.CDF) {
            "Devise invalide pour l'échéancier"
        }
        val remaining = roundCurrencyAmount((totalPrice - paidDownPayment).coerceAtLeast(0.0), currency)
        if (remaining <= 0.001 || installmentCount <= 0) return emptyList()

        val safeCount = installmentCount.coerceIn(1, 24)
        val safeInterval = intervalDays.coerceIn(1, 365)
        val each = roundCurrencyAmount(remaining / safeCount, currency)
        var allocated = 0.0

        val useFirstAndInterval = firstDueDateMillis != null && firstDueDateMillis > 0L
        val span = (finalDueDateMillis - nowMillis).coerceAtLeast(TimeUtils.MILLIS_PER_DAY * safeCount)
        val stepMillis = span / safeCount
        val invoiceNumber = if (saleId > 0L) "#KN-$saleId" else ""

        return (1..safeCount).map { index ->
            val due = if (useFirstAndInterval) {
                firstDueDateMillis!! + (index - 1).toLong() * safeInterval * TimeUtils.MILLIS_PER_DAY
            } else if (index == safeCount) {
                finalDueDateMillis
            } else {
                nowMillis + stepMillis * index
            }
            val amount = if (index == safeCount) {
                roundCurrencyAmount((remaining - allocated).coerceAtLeast(0.0), currency)
            } else {
                each
            }
            allocated = roundCurrencyAmount(allocated + amount, currency)

            val initialStatus = when {
                calendarDayDiff(nowMillis, due) < 0L -> InstallmentScheduleStatus.OVERDUE
                calendarDayDiff(nowMillis, due) == 0L -> InstallmentScheduleStatus.DUE_TODAY
                else -> InstallmentScheduleStatus.UPCOMING
            }

            InstallmentScheduleEntity(
                saleId = saleId,
                customerId = customerId,
                invoiceNumber = invoiceNumber,
                installmentNumber = index,
                dueDate = due,
                originalDueDate = due,
                amountDue = amount,
                amountPaid = 0.0,
                currency = currency,
                status = initialStatus,
                paidAt = 0L,
                updatedAt = nowMillis,
                isSynced = false,
                remoteId = "sch_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            )
        }
    }

    /**
     * Calendar-day difference (`toDate - fromDate`) in `Africa/Lubumbashi` (Kolwezi) time.
     * Positive => due in future (e.g. +3 = J-3), 0 => due today, negative => overdue days.
     */
    fun calendarDayDiff(fromMillis: Long, toMillis: Long): Long {
        val fromMidnight = startOfDayMillis(fromMillis)
        val toMidnight = startOfDayMillis(toMillis)
        return (toMidnight - fromMidnight) / TimeUtils.MILLIS_PER_DAY
    }

    fun startOfDayMillis(millis: Long): Long {
        val cal = Calendar.getInstance(lubumbashiTz)
        cal.timeInMillis = millis
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    /**
     * Dynamically computes the canonical status of an installment at `nowMillis`:
     * UPCOMING, DUE_TODAY, PARTIALLY_PAID, PAID, OVERDUE, CANCELLED.
     */
    fun evaluateStatus(
        schedule: InstallmentScheduleEntity,
        nowMillis: Long = TimeUtils.nowMillis()
    ): String {
        if (schedule.status == InstallmentScheduleStatus.CANCELLED) {
            return InstallmentScheduleStatus.CANCELLED
        }
        val remaining = (schedule.amountDue - schedule.amountPaid).coerceAtLeast(0.0)
        if (schedule.status == InstallmentScheduleStatus.PAID || remaining <= 0.01) {
            return InstallmentScheduleStatus.PAID
        }
        if (schedule.dueDate > 0L) {
            val diff = calendarDayDiff(nowMillis, schedule.dueDate)
            if (diff < 0L) return InstallmentScheduleStatus.OVERDUE
            if (diff == 0L && schedule.amountPaid <= 0.001) return InstallmentScheduleStatus.DUE_TODAY
            if (diff == 0L && schedule.amountPaid > 0.001) return InstallmentScheduleStatus.PARTIALLY_PAID
        }
        if (schedule.amountPaid > 0.001 ||
            schedule.status == "PARTIAL" ||
            schedule.status == InstallmentScheduleStatus.PARTIALLY_PAID
        ) {
            return InstallmentScheduleStatus.PARTIALLY_PAID
        }
        return InstallmentScheduleStatus.UPCOMING
    }

    fun remainingBalance(schedule: InstallmentScheduleEntity): Double {
        return (schedule.amountDue - schedule.amountPaid).coerceAtLeast(0.0)
    }

    fun recomputeCustomerStatus(
        customer: CustomerEntity,
        salesForCustomer: List<SaleEntity>,
        schedulesForCustomer: List<InstallmentScheduleEntity>,
        nowMillis: Long = TimeUtils.nowMillis()
    ): String {
        val activeSales = salesForCustomer.filter { !it.isCancelled }
        if (activeSales.isEmpty()) {
            return when (customer.status) {
                CustomerStatus.NEW,
                CustomerStatus.POTENTIAL,
                CustomerStatus.INACTIVE -> customer.status
                else -> CustomerStatus.ACTIVE
            }
        }

        val activeSaleIds = activeSales.map { it.id }.toSet()
        val openSchedules = schedulesForCustomer.filter {
            it.saleId in activeSaleIds &&
                evaluateStatus(it, nowMillis).let { st ->
                    st != InstallmentScheduleStatus.PAID && st != InstallmentScheduleStatus.CANCELLED
                }
        }
        val hasOverdue = openSchedules.any {
            evaluateStatus(it, nowMillis) == InstallmentScheduleStatus.OVERDUE
        }
        if (hasOverdue) return CustomerStatus.OVERDUE

        val hasOpenDebt = activeSales.any { it.remainingAmount > 0.01 } || openSchedules.isNotEmpty()
        if (hasOpenDebt) return CustomerStatus.INSTALLMENT

        val hadInstallment = activeSales.any { it.type == SaleType.INSTALLMENT }
        return if (hadInstallment) CustomerStatus.COMPLETED else CustomerStatus.ACTIVE
    }

    /**
     * Guarded Owner-only reschedule: never deletes records, always preserves `original_due_date`,
     * requires a non-blank reason, and writes an immutable `AuditLogEntity`.
     */
    suspend fun rescheduleInstallmentAtomic(
        localDb: KasaDatabase,
        scheduleId: Long,
        newDueDateMillis: Long,
        reason: String,
        actorUid: String,
        actorName: String,
        actorRole: String,
        nowMillis: Long = TimeUtils.nowMillis()
    ): Result<RescheduleOutcome> {
        return try {
            require(actorRole.equals("OWNER", ignoreCase = true) || actorRole.equals("ADMIN", ignoreCase = true)) {
                "Accès refusé : seul le propriétaire peut modifier une date d'échéance."
            }
            val cleanReason = reason.trim()
            require(cleanReason.length >= 3) {
                "Motif obligatoire (minimum 3 caractères) pour reporter une échéance."
            }
            require(newDueDateMillis > 0L) { "Nouvelle date d'échéance invalide" }

            val outcome = localDb.withTransaction {
                val scheduleDao = localDb.installmentScheduleDao()
                val saleDao = localDb.saleDao()
                val auditDao = localDb.auditLogDao()

                val current = scheduleDao.getById(scheduleId)
                    ?: throw IllegalStateException("Échéance introuvable")
                val currentEval = evaluateStatus(current, nowMillis)
                require(currentEval != InstallmentScheduleStatus.PAID) {
                    "Impossible de modifier une échéance déjà payée."
                }
                require(currentEval != InstallmentScheduleStatus.CANCELLED) {
                    "Impossible de modifier une échéance annulée."
                }
                val sale = saleDao.getById(current.saleId)
                    ?: throw IllegalStateException("Facture liée introuvable")
                require(!sale.isCancelled) { "Facture annulée : report impossible." }

                val preservedOriginal = if (current.originalDueDate > 0L) current.originalDueDate else current.dueDate
                val nextStatus = when {
                    current.amountPaid > 0.001 -> InstallmentScheduleStatus.PARTIALLY_PAID
                    calendarDayDiff(nowMillis, newDueDateMillis) < 0L -> InstallmentScheduleStatus.OVERDUE
                    calendarDayDiff(nowMillis, newDueDateMillis) == 0L -> InstallmentScheduleStatus.DUE_TODAY
                    else -> InstallmentScheduleStatus.UPCOMING
                }

                val updated = current.copy(
                    dueDate = newDueDateMillis,
                    originalDueDate = preservedOriginal,
                    status = nextStatus,
                    rescheduleReason = cleanReason,
                    rescheduledBy = actorName.ifBlank { "Propriétaire" },
                    updatedAt = nowMillis,
                    isSynced = false
                )
                scheduleDao.update(updated)

                val allForSale = scheduleDao.getForSale(sale.id)
                val maxOpenDue = allForSale
                    .filter { it.status != InstallmentScheduleStatus.PAID && it.status != InstallmentScheduleStatus.CANCELLED }
                    .maxOfOrNull { it.dueDate }
                if (maxOpenDue != null && maxOpenDue > sale.dueDate) {
                    saleDao.updateSale(sale.copy(dueDate = maxOpenDue, isSynced = false))
                }

                val audit = AuditLogEntity(
                    remoteId = "aud_${UUID.randomUUID().toString().replace("-", "").take(16)}",
                    actorUid = actorUid,
                    actorName = actorName.ifBlank { "Propriétaire" },
                    actorRole = actorRole.uppercase(),
                    action = "RESCHEDULE_INSTALLMENT",
                    targetTable = "installment_schedules",
                    targetId = current.id.toString(),
                    operationId = "resch_${current.id}_$nowMillis",
                    previousValue = "dueDate=${TimeUtils.formatDateOnly(current.dueDate)} (${current.dueDate})",
                    newValue = "dueDate=${TimeUtils.formatDateOnly(newDueDateMillis)} ($newDueDateMillis)",
                    reason = cleanReason,
                    createdAt = nowMillis,
                    isSynced = false
                )
                val auditId = auditDao.insert(audit)
                RescheduleOutcome(updatedSchedule = updated, auditLog = audit.copy(id = auditId))
            }
            Result.success(outcome)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
