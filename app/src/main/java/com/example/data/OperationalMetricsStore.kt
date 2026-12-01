package com.example.data

import android.content.Context
import com.example.utils.OperationalAnalytics
import com.example.utils.ReconciliationStatus
import com.example.utils.TimeUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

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
    val createdAt: Long = System.currentTimeMillis()
)

class OperationalMetricsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _shifts = MutableStateFlow(loadShifts())
    val shifts: StateFlow<List<WorkShiftRecord>> = _shifts.asStateFlow()

    private val _reconciliations = MutableStateFlow(loadReconciliations())
    val reconciliations: StateFlow<List<CashReconciliationRecord>> = _reconciliations.asStateFlow()

    fun getActiveShift(dateKey: String = TimeUtils.todayKey()): WorkShiftRecord? {
        return _shifts.value.firstOrNull { it.dateKey == dateKey && it.checkOutMillis == null }
    }

    fun checkIn(
        userName: String,
        role: String = "collector",
        nowMillis: Long = TimeUtils.nowMillis()
    ): WorkShiftRecord {
        val today = TimeUtils.todayKey()
        getActiveShift(today)?.let { return it }
        val newShift = WorkShiftRecord(
            id = UUID.randomUUID().toString(),
            dateKey = today,
            userName = userName.ifBlank { "Agent Kolwezi" },
            role = role,
            checkInMillis = nowMillis,
            checkOutMillis = null
        )
        val updated = listOf(newShift) + _shifts.value
        persistShifts(updated.take(MAX_HISTORY))
        return newShift
    }

    fun checkOut(nowMillis: Long = TimeUtils.nowMillis()): WorkShiftRecord? {
        val today = TimeUtils.todayKey()
        val active = getActiveShift(today) ?: return null
        val closed = active.copy(checkOutMillis = nowMillis.coerceAtLeast(active.checkInMillis))
        val updated = _shifts.value.map { if (it.id == active.id) closed else it }
        persistShifts(updated)
        return closed
    }

    fun computeWorkedHoursForDay(
        dateKey: String = TimeUtils.todayKey(),
        nowMillis: Long = TimeUtils.nowMillis()
    ): Double {
        val dayShifts = _shifts.value.filter { it.dateKey == dateKey }
        val totalMillis = dayShifts.sumOf { shift ->
            val end = shift.checkOutMillis ?: nowMillis
            (end - shift.checkInMillis).coerceAtLeast(0L)
        }
        return totalMillis.toDouble() / MILLIS_PER_HOUR
    }

    fun saveReconciliation(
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
        val record = CashReconciliationRecord(
            id = UUID.randomUUID().toString(),
            dateKey = TimeUtils.todayKey(),
            userName = userName.ifBlank { "Caissier" },
            expectedUsd = expectedUsd,
            actualUsd = actualUsd,
            expectedCdf = expectedCdf,
            actualCdf = actualCdf,
            differenceUsd = evaluation.differenceUsd,
            differenceCdf = evaluation.differenceCdf,
            status = evaluation.status,
            note = note.trim(),
            createdAt = nowMillis
        )
        val updated = listOf(record) + _reconciliations.value
        persistReconciliations(updated.take(MAX_HISTORY))
        return record
    }

    private fun persistShifts(items: List<WorkShiftRecord>) {
        val arr = JSONArray()
        items.forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("dateKey", s.dateKey)
                    put("userName", s.userName)
                    put("role", s.role)
                    put("checkInMillis", s.checkInMillis)
                    if (s.checkOutMillis != null) put("checkOutMillis", s.checkOutMillis)
                }
            )
        }
        prefs.edit().putString(KEY_SHIFTS, arr.toString()).apply()
        _shifts.value = items
    }

    private fun loadShifts(): List<WorkShiftRecord> {
        val raw = prefs.getString(KEY_SHIFTS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { idx ->
                val obj = arr.getJSONObject(idx)
                WorkShiftRecord(
                    id = obj.getString("id"),
                    dateKey = obj.getString("dateKey"),
                    userName = obj.optString("userName", "Agent"),
                    role = obj.optString("role", "collector"),
                    checkInMillis = obj.getLong("checkInMillis"),
                    checkOutMillis = if (obj.has("checkOutMillis") && !obj.isNull("checkOutMillis")) {
                        obj.getLong("checkOutMillis")
                    } else null
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun persistReconciliations(items: List<CashReconciliationRecord>) {
        val arr = JSONArray()
        items.forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("dateKey", r.dateKey)
                    put("userName", r.userName)
                    put("expectedUsd", r.expectedUsd)
                    put("actualUsd", r.actualUsd)
                    put("expectedCdf", r.expectedCdf)
                    put("actualCdf", r.actualCdf)
                    put("differenceUsd", r.differenceUsd)
                    put("differenceCdf", r.differenceCdf)
                    put("status", r.status.name)
                    put("note", r.note)
                    put("createdAt", r.createdAt)
                }
            )
        }
        prefs.edit().putString(KEY_RECONCILIATIONS, arr.toString()).apply()
        _reconciliations.value = items
    }

    private fun loadReconciliations(): List<CashReconciliationRecord> {
        val raw = prefs.getString(KEY_RECONCILIATIONS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { idx ->
                val obj = arr.getJSONObject(idx)
                CashReconciliationRecord(
                    id = obj.getString("id"),
                    dateKey = obj.getString("dateKey"),
                    userName = obj.optString("userName", "Caissier"),
                    expectedUsd = obj.getDouble("expectedUsd"),
                    actualUsd = obj.getDouble("actualUsd"),
                    expectedCdf = obj.getDouble("expectedCdf"),
                    actualCdf = obj.getDouble("actualCdf"),
                    differenceUsd = obj.getDouble("differenceUsd"),
                    differenceCdf = obj.getDouble("differenceCdf"),
                    status = runCatching { ReconciliationStatus.valueOf(obj.getString("status")) }
                        .getOrDefault(ReconciliationStatus.PENDING),
                    note = obj.optString("note", ""),
                    createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                )
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        private const val PREFS_NAME = "kasa_operational_metrics"
        private const val KEY_SHIFTS = "working_hours_shifts"
        private const val KEY_RECONCILIATIONS = "cash_reconciliations"
        private const val MAX_HISTORY = 90
        private const val MILLIS_PER_HOUR = 3_600_000.0
    }
}
