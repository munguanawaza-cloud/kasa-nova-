package com.example.location

import com.example.data.local.CurrencyCode
import com.example.data.local.CustomerVisitEntity
import com.example.data.local.FleetTripEntity
import com.example.data.local.FleetTripStatus
import com.example.data.local.GpsRoutePointEntity
import com.example.data.local.PaymentEntity
import com.example.data.local.SaleEntity
import com.example.utils.TimeUtils
import java.util.Locale

data class AgentFleetDaySummary(
    val userId: String,
    val userName: String,
    val tripCount: Int,
    val distanceKm: Double,
    val visitCount: Int,
    val activeMinutes: Long
)

data class VisitFinancialLink(
    val visitId: Long,
    val salesCount: Int,
    val salesUsd: Double,
    val salesCdf: Double,
    val collectionsCount: Int,
    val collectionsUsd: Double,
    val collectionsCdf: Double
) {
    val hasAnyActivity: Boolean
        get() = salesCount > 0 || collectionsCount > 0
}

data class DailyFleetReport(
    val dayKey: String,
    val tripCount: Int,
    val activeTripCount: Int,
    val totalDistanceKm: Double,
    val totalActiveMinutes: Long,
    val visitCount: Int,
    val completedVisitCount: Int,
    val agentSummaries: List<AgentFleetDaySummary>,
    val linkedSalesUsd: Double = 0.0,
    val linkedSalesCdf: Double = 0.0,
    val linkedCollectionsUsd: Double = 0.0,
    val linkedCollectionsCdf: Double = 0.0
)

object FleetAnalytics {
    const val MAX_ACCEPTABLE_ACCURACY_METERS = 60f
    const val MIN_MOVEMENT_JITTER_METERS = 8.0
    const val MAX_PLAUSIBLE_SPEED_KMH = 180.0

    fun isValidCoordinate(lat: Double, lng: Double): Boolean {
        if (!lat.isFinite() || !lng.isFinite()) return false
        if (lat < -90.0 || lat > 90.0 || lng < -180.0 || lng > 180.0) return false
        if (lat == 0.0 && lng == 0.0) return false
        return true
    }

    fun shouldAcceptGpsPoint(
        previous: GpsRoutePointEntity?,
        lat: Double,
        lng: Double,
        accuracyMeters: Float,
        timestampMillis: Long
    ): Boolean {
        if (!isValidCoordinate(lat, lng)) return false
        if (accuracyMeters < 0f || accuracyMeters > MAX_ACCEPTABLE_ACCURACY_METERS) return false
        if (previous == null) return true
        if (timestampMillis <= previous.recordedAtMillis) return false

        val distKm = TimeUtils.distanceKm(previous.lat, previous.lng, lat, lng)
        val distMeters = distKm * 1000.0
        if (distMeters < MIN_MOVEMENT_JITTER_METERS) return false

        val elapsedHours = (timestampMillis - previous.recordedAtMillis).toDouble() / 3_600_000.0
        if (elapsedHours > 0.0 && distMeters > 500.0) {
            val speedKmh = distKm / elapsedHours
            if (speedKmh > MAX_PLAUSIBLE_SPEED_KMH) return false
        }
        return true
    }

    fun computeTripDistanceKm(points: List<GpsRoutePointEntity>): Double {
        if (points.size < 2) return 0.0
        val sorted = points.sortedBy { it.recordedAtMillis }
        var total = 0.0
        for (i in 1 until sorted.size) {
            val prev = sorted[i - 1]
            val curr = sorted[i]
            total += TimeUtils.distanceKm(prev.lat, prev.lng, curr.lat, curr.lng).coerceAtLeast(0.0)
        }
        return total
    }

    fun linkVisitFinancials(
        visit: CustomerVisitEntity,
        sales: List<SaleEntity>,
        payments: List<PaymentEntity>
    ): VisitFinancialLink {
        val customerSalesAll = sales.filter { s ->
            !s.isCancelled && (
                (visit.customerId > 0L && s.customerId == visit.customerId) ||
                    s.customerName.equals(visit.customerName, ignoreCase = true)
                )
        }
        val customerSaleIds = customerSalesAll.map { it.id }.toSet()
        val daySales = customerSalesAll.filter { it.dayKey == visit.dayKey }
        val dayPayments = payments.filter { p ->
            p.dayKey == visit.dayKey && (
                (p.saleId > 0L && p.saleId in customerSaleIds) ||
                    p.customerName.equals(visit.customerName, ignoreCase = true)
                )
        }
        return VisitFinancialLink(
            visitId = visit.id,
            salesCount = daySales.size,
            salesUsd = daySales.filter { it.currency == CurrencyCode.USD }.sumOf { it.totalPrice },
            salesCdf = daySales.filter { it.currency == CurrencyCode.CDF }.sumOf { it.totalPrice },
            collectionsCount = dayPayments.size,
            collectionsUsd = dayPayments.filter { it.currency == CurrencyCode.USD }.sumOf { it.amount },
            collectionsCdf = dayPayments.filter { it.currency == CurrencyCode.CDF }.sumOf { it.amount }
        )
    }

    fun computeDailyActivityReport(
        dayKey: String,
        trips: List<FleetTripEntity>,
        visits: List<CustomerVisitEntity>,
        sales: List<SaleEntity> = emptyList(),
        payments: List<PaymentEntity> = emptyList(),
        nowMillis: Long = TimeUtils.nowMillis()
    ): DailyFleetReport {
        val dayTrips = trips.filter { it.dayKey == dayKey }
        val dayVisits = visits.filter { it.dayKey == dayKey }
        val totalDistance = dayTrips.sumOf { it.totalDistanceKm }
        val totalActiveMinutes = dayTrips.sumOf { trip ->
            val end = trip.endMillis ?: nowMillis
            ((end - trip.startMillis).coerceAtLeast(0L) / 60_000L)
        }
        val activeCount = dayTrips.count { it.status == FleetTripStatus.ACTIVE }
        val completedVisits = dayVisits.count { it.departureMillis != null }

        val groupedUsers = (dayTrips.map { it.userId to it.userName } + dayVisits.map { it.userId to it.userName })
            .distinctBy { it.first.ifBlank { it.second } }

        val agentSummaries = groupedUsers.map { (uid, name) ->
            val key = uid.ifBlank { name }
            val userTrips = dayTrips.filter { (it.userId.ifBlank { it.userName }) == key }
            val userVisits = dayVisits.filter { (it.userId.ifBlank { it.userName }) == key }
            val activeMins = userTrips.sumOf { t ->
                val end = t.endMillis ?: nowMillis
                ((end - t.startMillis).coerceAtLeast(0L) / 60_000L)
            }
            AgentFleetDaySummary(
                userId = uid,
                userName = name.ifBlank { "Agent" },
                tripCount = userTrips.size,
                distanceKm = userTrips.sumOf { it.totalDistanceKm },
                visitCount = userVisits.size,
                activeMinutes = activeMins
            )
        }.sortedByDescending { it.distanceKm }

        val visitedCustomerIds = dayVisits.map { it.customerId }.filter { it > 0L }.toSet()
        val visitedCustomerNames = dayVisits.map { it.customerName.trim().lowercase(Locale.ROOT) }.toSet()
        val customerSales = sales.filter { s ->
            !s.isCancelled && (
                (s.customerId in visitedCustomerIds) ||
                    s.customerName.trim().lowercase(Locale.ROOT) in visitedCustomerNames
                )
        }
        val visitedSaleIds = customerSales.map { it.id }.toSet()
        val dayLinkedSales = customerSales.filter { it.dayKey == dayKey }
        val dayLinkedPayments = payments.filter { p ->
            p.dayKey == dayKey && (
                (p.saleId in visitedSaleIds) ||
                    p.customerName.trim().lowercase(Locale.ROOT) in visitedCustomerNames
                )
        }

        return DailyFleetReport(
            dayKey = dayKey,
            tripCount = dayTrips.size,
            activeTripCount = activeCount,
            totalDistanceKm = totalDistance,
            totalActiveMinutes = totalActiveMinutes,
            visitCount = dayVisits.size,
            completedVisitCount = completedVisits,
            agentSummaries = agentSummaries,
            linkedSalesUsd = dayLinkedSales.filter { it.currency == CurrencyCode.USD }.sumOf { it.totalPrice },
            linkedSalesCdf = dayLinkedSales.filter { it.currency == CurrencyCode.CDF }.sumOf { it.totalPrice },
            linkedCollectionsUsd = dayLinkedPayments.filter { it.currency == CurrencyCode.USD }.sumOf { it.amount },
            linkedCollectionsCdf = dayLinkedPayments.filter { it.currency == CurrencyCode.CDF }.sumOf { it.amount }
        )
    }

    fun formatDailyActivityReportText(
        report: DailyFleetReport,
        visits: List<CustomerVisitEntity>,
        isArabic: Boolean,
        sales: List<SaleEntity> = emptyList(),
        payments: List<PaymentEntity> = emptyList()
    ): String {
        val dayVisits = visits.filter { it.dayKey == report.dayKey }
        val kmFormatted = String.format(Locale.US, "%.2f", report.totalDistanceKm)
        return buildString {
            if (isArabic) {
                appendLine("تقرير نشاط الأسطول والميدان — KASA NOVA (${report.dayKey})")
                appendLine("الرحلات: ${report.tripCount} (نشطة: ${report.activeTripCount})")
                appendLine("المسافة الإجمالية: $kmFormatted كم · مدة النشاط: ${report.totalActiveMinutes} دقيقة")
                appendLine("زيارات العملاء: ${report.visitCount} (مكتملة: ${report.completedVisitCount})")
                if (report.linkedSalesUsd > 0.0 || report.linkedSalesCdf > 0.0 ||
                    report.linkedCollectionsUsd > 0.0 || report.linkedCollectionsCdf > 0.0
                ) {
                    appendLine(
                        "مبيعات الزيارات: ${String.format(Locale.US, "%.2f", report.linkedSalesUsd)} USD | ${report.linkedSalesCdf.toLong()} CDF"
                    )
                    appendLine(
                        "تحصيلات الزيارات: ${String.format(Locale.US, "%.2f", report.linkedCollectionsUsd)} USD | ${report.linkedCollectionsCdf.toLong()} CDF"
                    )
                }
                if (report.agentSummaries.isNotEmpty()) {
                    appendLine("--- ملخص المندوبين ---")
                    report.agentSummaries.forEach { agent ->
                        appendLine("• ${agent.userName}: ${String.format(Locale.US, "%.2f", agent.distanceKm)} كم · ${agent.visitCount} زيارة · ${agent.activeMinutes} د")
                    }
                }
                if (dayVisits.isNotEmpty()) {
                    appendLine("--- تفاصيل الزيارات ---")
                    dayVisits.forEach { v ->
                        val dep = v.departureMillis?.let { TimeUtils.formatDateTime(it) } ?: "جارية"
                        val link = linkVisitFinancials(v, sales, payments)
                        val linkNote = if (link.hasAnyActivity) {
                            " | مبيعات: ${String.format(Locale.US, "%.2f", link.salesUsd)} USD / ${link.salesCdf.toLong()} CDF · تحصيل: ${String.format(Locale.US, "%.2f", link.collectionsUsd)} USD / ${link.collectionsCdf.toLong()} CDF"
                        } else ""
                        appendLine("• ${v.customerName} (${v.customerZone}) | وصول: ${TimeUtils.formatDateTime(v.arrivalMillis)} | مغادرة: $dep | النتيجة: ${v.outcome}$linkNote")
                    }
                }
            } else {
                appendLine("RAPPORT JOURNALIER FLOTTE GPS — KASA NOVA (${report.dayKey})")
                appendLine("Trajets : ${report.tripCount} (Actifs : ${report.activeTripCount})")
                appendLine("Distance totale : $kmFormatted km · Durée active : ${report.totalActiveMinutes} min")
                appendLine("Visites clients : ${report.visitCount} (Clôturées : ${report.completedVisitCount})")
                if (report.linkedSalesUsd > 0.0 || report.linkedSalesCdf > 0.0 ||
                    report.linkedCollectionsUsd > 0.0 || report.linkedCollectionsCdf > 0.0
                ) {
                    appendLine(
                        "Ventes liées : ${String.format(Locale.US, "%.2f", report.linkedSalesUsd)} USD | ${report.linkedSalesCdf.toLong()} CDF"
                    )
                    appendLine(
                        "Encaissements liés : ${String.format(Locale.US, "%.2f", report.linkedCollectionsUsd)} USD | ${report.linkedCollectionsCdf.toLong()} CDF"
                    )
                }
                if (report.agentSummaries.isNotEmpty()) {
                    appendLine("--- Résumé par Agent ---")
                    report.agentSummaries.forEach { agent ->
                        appendLine("• ${agent.userName} : ${String.format(Locale.US, "%.2f", agent.distanceKm)} km · ${agent.visitCount} visites · ${agent.activeMinutes} min")
                    }
                }
                if (dayVisits.isNotEmpty()) {
                    appendLine("--- Visites Clients ---")
                    dayVisits.forEach { v ->
                        val dep = v.departureMillis?.let { TimeUtils.formatDateTime(it) } ?: "En cours"
                        val link = linkVisitFinancials(v, sales, payments)
                        val linkNote = if (link.hasAnyActivity) {
                            " | Ventes: ${String.format(Locale.US, "%.2f", link.salesUsd)} USD / ${link.salesCdf.toLong()} CDF · Encaissements: ${String.format(Locale.US, "%.2f", link.collectionsUsd)} USD / ${link.collectionsCdf.toLong()} CDF"
                        } else ""
                        appendLine("• ${v.customerName} (${v.customerZone}) | Arrivée: ${TimeUtils.formatDateTime(v.arrivalMillis)} | Départ: $dep | Issue: ${v.outcome}$linkNote")
                    }
                }
            }
        }.trim()
    }
}
