package com.example.data

import android.content.Context
import com.example.data.local.CashReconciliationEntity
import com.example.data.local.KasaDatabase
import com.example.data.local.WorkShiftEntity
import com.example.utils.OperationalAnalytics
import com.example.utils.ReconciliationStatus
import com.example.utils.TimeUtils
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking

data class WorkShiftRecord(
    val id: String,
    val dateKey: String,
    val userName: String,
    val role: String,
    val checkInMillis: Long,
    val checkOutMillis: Long? = null
)

data class CashReconciliationRecord(
    val id: String,
    val dateKey: String,
    val userName: String,
    val expectedUsd: Double,
    val actualUsd: Double,
    val expectedCdf: Double,
    val actualCdf: Double,
    val differenceUsd: Double,
    val differenceCdf: Double,
    val status: ReconciliationStatus,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val isLocked: Boolean = true
)

class OperationalMetricsStore(context: Context) {
    private val db = KasaDatabase.getInstance(context.applicationContext)
    private val shiftDao = db.workShiftDao()
    private val reconciliationDao = db.cashReconciliationDao()

    val shifts: Flow<List<WorkShiftRecord>> = shiftDao.observeAll().map { entities ->
        entities.map { e ->
            WorkShiftRecord(
                id = e.id.toString(),
                dateKey = e.dateKey,
                userName = e.userName,
                role = e.role,
                checkInMillis = e.checkInMillis,
                checkOutMillis = e.checkOutMillis
            )
        }
    }

    val reconciliations: Flow<List<CashReconciliationRecord>> = reconciliationDao.observeAll().map { entities ->
        entities.map { e ->
            CashReconciliationRecord(
                id = e.id.toString(),
                dateKey = e.dateKey,
                userName = e.userName,
                expectedUsd = e.expectedUsd,
                actualUsd = e.actualUsd,
                expectedCdf = e.expectedCdf,
                actualCdf = e.actualCdf,
                differenceUsd = e.differenceUsd,
                differenceCdf = e.differenceCdf,
                status = runCatching { ReconciliationStatus.valueOf(e.status) }.getOrDefault(ReconciliationStatus.PENDING),
                note = e.note,
                createdAt = e.createdAt,
                isLocked = e.isLocked
            )
        }
    }

    fun getActiveShift(dateKey: String = TimeUtils.todayKey()): WorkShiftRecord? = runBlocking {
        val list = shiftDao.getByDate(dateKey)
        list.firstOrNull { it.checkOutMillis == null }?.let { e ->
            WorkShiftRecord(
                id = e.id.toString(),
                dateKey = e.dateKey,
                userName = e.userName,
                role = e.role,
                checkInMillis = e.checkInMillis,
                checkOutMillis = e.checkOutMillis
            )
        }
    }

    suspend fun checkIn(
        userName: String,
        role: String = "collector",
        nowMillis: Long = TimeUtils.nowMillis()
    ): WorkShiftRecord {
        val today = TimeUtils.todayKey()
        getActiveShift(today)?.let { return it }
        val entity = WorkShiftEntity(
            dateKey = today,
            userName = userName.ifBlank { "Agent Kolwezi" },
            role = role,
            checkInMillis = nowMillis,
            checkOutMillis = null
        )
        val id = shiftDao.insert(entity)
        return WorkShiftRecord(
            id = id.toString(),
            dateKey = today,
            userName = entity.userName,
            role = role,
            checkInMillis = nowMillis,
            checkOutMillis = null
        )
    }

    suspend fun checkOut(nowMillis: Long = TimeUtils.nowMillis()): WorkShiftRecord? {
        val today = TimeUtils.todayKey()
        val list = shiftDao.getByDate(today)
        val active = list.firstOrNull { it.checkOutMillis == null } ?: return null
        val closed = active.copy(checkOutMillis = nowMillis.coerceAtLeast(active.checkInMillis))
        shiftDao.update(closed)
        return WorkShiftRecord(
            id = closed.id.toString(),
            dateKey = closed.dateKey,
            userName = closed.userName,
            role = closed.role,
            checkInMillis = closed.checkInMillis,
            checkOutMillis = closed.checkOutMillis
        )
    }

    fun computeWorkedHoursForDay(
        dateKey: String = TimeUtils.todayKey(),
        nowMillis: Long = TimeUtils.nowMillis()
    ): Double = runBlocking {
        val dayShifts = shiftDao.getByDate(dateKey)
        val totalMillis = dayShifts.sumOf { shift ->
            val end = shift.checkOutMillis ?: nowMillis
            (end - shift.checkInMillis).coerceAtLeast(0L)
        }
        totalMillis.toDouble() / 3_600_000.0
    }

    suspend fun saveReconciliation(
        userName: String,
        expectedUsd: Double,
        actualUsd: Double,
        expectedCdf: Double,
        actualCdf: Double,
        note: String = "",
        nowMillis: Long = TimeUtils.nowMillis()
    ): CashReconciliationRecord {
        val evaluation = OperationalAnalytics.evaluateReconciliation(
            expectedUsd = expectedUsd,
            actualUsd = actualUsd,
            expectedCdf = expectedCdf,
            actualCdf = actualCdf
        )
        val entity = CashReconciliationEntity(
            dateKey = TimeUtils.todayKey(),
            userName = userName.ifBlank { "Caissier" },
            expectedUsd = expectedUsd,
            actualUsd = actualUsd,
            expectedCdf = expectedCdf,
            actualCdf = actualCdf,
            differenceUsd = evaluation.differenceUsd,
            differenceCdf = evaluation.differenceCdf,
            status = evaluation.status.name,
            note = note.trim(),
            createdAt = nowMillis
        )
        val id = reconciliationDao.insert(entity)
        return CashReconciliationRecord(
            id = id.toString(),
            dateKey = entity.dateKey,
            userName = entity.userName,
            expectedUsd = expectedUsd,
            actualUsd = actualUsd,
            expectedCdf = expectedCdf,
            actualCdf = actualCdf,
            differenceUsd = evaluation.differenceUsd,
            differenceCdf = evaluation.differenceCdf,
            status = evaluation.status,
            note = entity.note,
            createdAt = nowMillis,
            isLocked = entity.isLocked
        )
    }
}
