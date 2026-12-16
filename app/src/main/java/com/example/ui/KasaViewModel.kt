package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiLeadProfile
import com.example.ai.AiQuickAction
import com.example.ai.KasaAiManager
import com.example.core.AppErrorLogger
import com.example.core.CrashReporter
import com.example.data.CashReconciliationRecord
import com.example.data.InstallmentPaymentOutcome
import com.example.data.KasaOfflineRepository
import com.example.data.OperationalMetricsStore
import com.example.data.firebase.KasaFirebaseService
import com.example.data.local.AuditLogEntity
import com.example.data.local.ChatEntity
import com.example.data.local.CurrencyCode
import com.example.data.local.CurrencyExchangeEntity
import com.example.data.local.CustomerEntity
import com.example.data.local.CustomerSource
import com.example.data.local.CustomerVisitEntity
import com.example.data.local.ExpenseCategory
import com.example.data.local.ExpenseEntity
import com.example.data.local.FleetTripEntity
import com.example.data.local.FleetTripStatus
import com.example.data.local.FleetVehicleEntity
import com.example.data.local.GpsRoutePointEntity
import com.example.data.local.InstallmentReminderEntity
import com.example.data.local.InstallmentScheduleEntity
import com.example.data.local.KasaDatabase
import com.example.data.local.PaymentChannel
import com.example.data.local.PaymentEntity
import com.example.data.local.ProductEntity
import com.example.data.local.SaleEntity
import com.example.data.local.SaleType
import com.example.data.local.StockMovementEntity
import com.example.data.local.StockMovementReason
import com.example.data.local.SupplierDebtEntity
import com.example.data.local.SupplierDebtStatus
import com.example.data.sync.AccessRequestRecord
import com.example.data.sync.AccessRequestStatus
import com.example.data.sync.CashDropRecord
import com.example.data.sync.ChatMessageRecord
import com.example.data.sync.FirebaseSyncManager
import com.example.data.sync.KasaSyncScheduler
import com.example.domain.FirebaseWhatsAppGateway
import com.example.domain.ReminderScanSummary
import com.example.domain.RescheduleOutcome
import com.example.domain.WhatsAppApiStatus
import com.example.location.FleetLocationService
import com.example.location.FleetTrackingController
import com.example.reminders.InstallmentReminderScheduler
import com.example.scan.Confirmed
import com.example.utils.ReconciliationStatus
import com.example.utils.TimeUtils
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AiChatBubble(
    val id: String,
    val fromUser: Boolean,
    val text: String
)

data class FinancialSummary(
    val grossSalesUsd: Double = 0.0,
    val grossSalesCdf: Double = 0.0,
    val collectionsUsd: Double = 0.0,
    val collectionsCdf: Double = 0.0,
    val cogsUsd: Double = 0.0,
    val cogsCdf: Double = 0.0,
    val grossProfitUsd: Double = 0.0,
    val grossProfitCdf: Double = 0.0,
    val totalExpensesUsd: Double = 0.0,
    val totalExpensesCdf: Double = 0.0,
    val netProfitUsd: Double = 0.0,
    val netProfitCdf: Double = 0.0,
    val expectedCashUsd: Double = 0.0,
    val expectedCashCdf: Double = 0.0,
    val activeDebtsUsd: Double = 0.0,
    val activeDebtsCdf: Double = 0.0,
    val supplierDebtsUsd: Double = 0.0,
    val supplierDebtsCdf: Double = 0.0,
    val stockCostValueUsd: Double = 0.0,
    val stockCostValueCdf: Double = 0.0,
    val stockRetailValueUsd: Double = 0.0,
    val stockRetailValueCdf: Double = 0.0
)

data class KasaUiState(
    val language: AppLanguage = AppLanguage.AR,
    val isDarkTheme: Boolean = true,
    val customers: List<CustomerEntity> = emptyList(),
    val products: List<ProductEntity> = emptyList(),
    val sales: List<SaleEntity> = emptyList(),
    val activeInstallments: List<SaleEntity> = emptyList(),
    val payments: List<PaymentEntity> = emptyList(),
    val expenses: List<ExpenseEntity> = emptyList(),
    val stockMovements: List<StockMovementEntity> = emptyList(),
    val installmentSchedules: List<InstallmentScheduleEntity> = emptyList(),
    val currencyExchanges: List<CurrencyExchangeEntity> = emptyList(),
    val supplierDebts: List<SupplierDebtEntity> = emptyList(),
    val supplierDebtsUsd: Double = 0.0,
    val supplierDebtsCdf: Double = 0.0,
    val cashDrops: List<CashDropRecord> = emptyList(),
    val chatMessages: List<ChatMessageRecord> = emptyList(),
    val todaySalesUsd: Double = 0.0,
    val todaySalesCdf: Double = 0.0,
    val todayCollectionsUsd: Double = 0.0,
    val todayCollectionsCdf: Double = 0.0,
    val overdueUsd: Double = 0.0,
    val overdueCdf: Double = 0.0,
    val netProfitUsd: Double = 0.0,
    val netProfitCdf: Double = 0.0,
    val salesBySource: Map<String, Int> = CustomerSource.ALL.associateWith { 0 },
    val lowStockCount: Int = 0,
    val unsyncedCount: Int = 0,
    val isSyncing: Boolean = false,
    val isOperationBusy: Boolean = false,
    val isOnline: Boolean = false,
    val isFirebaseAvailable: Boolean = false,
    val isCloudSignedIn: Boolean = false,
    val bannerMessage: String? = null,
    val greenToastMessage: String? = null,
    val latestCashDropOtp: CashDropRecord? = null,
    val latestCashDropPlainOtp: String? = null,
    val userClaims: com.example.auth.UserClaims? = null,
    val isPendingApproval: Boolean = false,
    val isRefreshingClaims: Boolean = false,
    val lastCreatedSale: SaleEntity? = null,
    val aiMessages: List<AiChatBubble> = emptyList(),
    val isAiGenerating: Boolean = false,
    val aiError: String? = null,
    val discoveredLeads: List<AiLeadProfile> = emptyList(),
    val isSearchingLeads: Boolean = false,
    val leadSearchError: String? = null,
    val generatingPitchLeadIds: Set<String> = emptySet(),
    val savedLeadIds: Set<String> = emptySet(),
    val todayGrossProfitUsd: Double = 0.0,
    val todayExpensesUsd: Double = 0.0,
    val todayGrossProfitCdf: Double = 0.0,
    val todayExpensesCdf: Double = 0.0,
    val isShiftActive: Boolean = false,
    val activeShiftStartMillis: Long = 0L,
    val todayWorkedHours: Double = 0.0,
    val expectedCashUsd: Double = 0.0,
    val expectedCashCdf: Double = 0.0,
    val reconciliations: List<CashReconciliationRecord> = emptyList(),
    val financialSummary: FinancialSummary = FinancialSummary(),
    val lastSyncAtMillis: Long = 0L,
    val errorLogsPreview: String = "",
    val vehicles: List<FleetVehicleEntity> = emptyList(),
    val fleetTrips: List<FleetTripEntity> = emptyList(),
    val gpsRoutePoints: List<GpsRoutePointEntity> = emptyList(),
    val customerVisits: List<CustomerVisitEntity> = emptyList(),
    val isFleetTrackingActive: Boolean = false,
    val isFleetServiceRunning: Boolean = false,
    val selectedFleetDayKey: String = TimeUtils.todayKey(),
    val installmentReminders: List<InstallmentReminderEntity> = emptyList(),
    val auditLogs: List<AuditLogEntity> = emptyList(),
    val whatsAppApiStatus: WhatsAppApiStatus = WhatsAppApiStatus(),
    val lastReminderScanSummary: ReminderScanSummary? = null,
    val isScanningReminders: Boolean = false,
    val accessRequests: List<AccessRequestRecord> = emptyList(),
    val myAccessRequest: AccessRequestRecord? = null,
    val isSubmittingAccessRequest: Boolean = false,
    val isResolvingAccessRequest: Boolean = false,
    val defaultShopIdInput: String = "kasa_kolwezi_main"
) {
    val isOwnerActionRestricted: Boolean
        get() = isPendingApproval ||
            (userClaims?.isPendingApproval == true) ||
            (isCloudSignedIn && userClaims?.isOwner != true)
}

class KasaViewModel(application: Application) : AndroidViewModel(application) {

    private val localDb = KasaDatabase.getInstance(application)
    private val syncManager = FirebaseSyncManager(application, localDb)
    private val whatsAppGateway = FirebaseWhatsAppGateway(application)
    private val repository = KasaOfflineRepository(localDb, syncManager, whatsAppGateway)
    private val operationalStore = OperationalMetricsStore(application)
    private val aiManager by lazy { KasaAiManager() }

    private val _uiState = MutableStateFlow(KasaUiState(isOnline = repository.isOnline()))
    val uiState: StateFlow<KasaUiState> = _uiState.asStateFlow()

    private var cashDropStreamJob: Job? = null
    private var chatStreamJob: Job? = null
    private var liveFleetVehiclesJob: Job? = null
    private var liveFleetTripsJob: Job? = null
    private var accessRequestStreamJob: Job? = null
    private val remoteVehiclesFlow = MutableStateFlow<List<FleetVehicleEntity>>(emptyList())
    private val remoteTripsFlow = MutableStateFlow<List<FleetTripEntity>>(emptyList())

    init {
        CrashReporter.setUserContext(
            uid = null,
            languageCode = _uiState.value.language.name,
            isOnline = _uiState.value.isOnline
        )
        observeLocalLedgers()
        observeExtendedLedgerStreams()
        observeFleetStreams()
        observeOperationalMetrics()
        observeCloudStreams()
        refreshCloudStatus()
        refreshErrorLogs()
    }

    private fun isVerifiedAgentLocked(): Boolean {
        return _uiState.value.isOwnerActionRestricted
    }

    private fun observeExtendedLedgerStreams() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val coreExt = combine(
                    repository.observeStockMovements(),
                    repository.observeInstallmentSchedules(),
                    repository.observeCurrencyExchanges(),
                    repository.observeSupplierDebts()
                ) { movements, schedules, exchanges, supplierDebts ->
                    Quad(movements, schedules, exchanges, supplierDebts)
                }
                combine(
                    coreExt,
                    repository.observeInstallmentReminders(),
                    repository.observeAuditLogs()
                ) { quad, reminders, audits ->
                    Triple(quad, reminders, audits)
                }.catch { err ->
                    CrashReporter.recordNonFatal("KasaViewModel", "Extended ledger observation error", err)
                }.collect { (quad, reminders, audits) ->
                    val (movements, schedules, exchanges, supplierDebts) = quad
                    val activeSup = supplierDebts.filter {
                        it.status == SupplierDebtStatus.ACTIVE && it.remainingAmount > 0.0
                    }
                    val supUsd = activeSup.filter { it.currency == CurrencyCode.USD }.sumOf { it.remainingAmount }
                    val supCdf = activeSup.filter { it.currency == CurrencyCode.CDF }.sumOf { it.remainingAmount }
                    _uiState.update { current ->
                        current.copy(
                            stockMovements = movements,
                            installmentSchedules = schedules,
                            installmentReminders = reminders,
                            auditLogs = audits,
                            currencyExchanges = exchanges,
                            supplierDebts = supplierDebts,
                            supplierDebtsUsd = supUsd,
                            supplierDebtsCdf = supCdf,
                            financialSummary = current.financialSummary.copy(
                                supplierDebtsUsd = supUsd,
                                supplierDebtsCdf = supCdf
                            )
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "Failed observing extended ledgers", e)
            }
        }
    }

    private fun observeLocalLedgers() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val baseStreams = combine(
                    repository.observeCustomers(),
                    repository.observeProducts(),
                    repository.observeSales(),
                    repository.observeActiveInstallments()
                ) { customers, products, sales, installments ->
                    Quad(customers, products, sales, installments)
                }

                combine(
                    baseStreams,
                    repository.observePayments(),
                    repository.observeExpenses()
                ) { quad, payments, expenses ->
                    Triple(quad, payments, expenses)
                }.catch { err ->
                    CrashReporter.recordNonFatal("KasaViewModel", "Local ledger observation error", err)
                }.collect { (quad, payments, expenses) ->
                    val (customers, products, sales, installments) = quad
                    val today = TimeUtils.todayKey()
                    val activeSales = sales.filter { !it.isCancelled }

                    val todaySalesUsd = activeSales
                        .filter { it.dayKey == today && it.currency == CurrencyCode.USD }
                        .sumOf { it.totalPrice }
                    val todaySalesCdf = activeSales
                        .filter { it.dayKey == today && it.currency == CurrencyCode.CDF }
                        .sumOf { it.totalPrice }

                    val todayCollectionsUsd = payments
                        .filter { it.dayKey == today && it.currency == CurrencyCode.USD }
                        .sumOf { it.amount }
                    val todayCollectionsCdf = payments
                        .filter { it.dayKey == today && it.currency == CurrencyCode.CDF }
                        .sumOf { it.amount }

                    val overdueUsd = installments
                        .filter { !it.isCancelled && it.currency == CurrencyCode.USD }
                        .sumOf { it.remainingAmount }
                    val overdueCdf = installments
                        .filter { !it.isCancelled && it.currency == CurrencyCode.CDF }
                        .sumOf { it.remainingAmount }

                    val todayProfitUsd = activeSales
                        .filter { it.dayKey == today && it.currency == CurrencyCode.USD }
                        .sumOf { it.profitAmount }
                    val todayExpensesUsd = expenses
                        .filter { it.dayKey == today && it.currency == CurrencyCode.USD && it.category != ExpenseCategory.REFUND }
                        .sumOf { it.amount }

                    val todayProfitCdf = activeSales
                        .filter { it.dayKey == today && it.currency == CurrencyCode.CDF }
                        .sumOf { it.profitAmount }
                    val todayExpensesCdf = expenses
                        .filter { it.dayKey == today && it.currency == CurrencyCode.CDF && it.category != ExpenseCategory.REFUND }
                        .sumOf { it.amount }

                    val grossSalesUsdAll = activeSales.filter { it.currency == CurrencyCode.USD }.sumOf { it.totalPrice }
                    val grossSalesCdfAll = activeSales.filter { it.currency == CurrencyCode.CDF }.sumOf { it.totalPrice }
                    val grossProfitUsdAll = activeSales.filter { it.currency == CurrencyCode.USD }.sumOf { it.profitAmount }
                    val grossProfitCdfAll = activeSales.filter { it.currency == CurrencyCode.CDF }.sumOf { it.profitAmount }
                    val cogsUsdAll = (grossSalesUsdAll - grossProfitUsdAll).coerceAtLeast(0.0)
                    val cogsCdfAll = (grossSalesCdfAll - grossProfitCdfAll).coerceAtLeast(0.0)
                    val collectionsUsdAll = payments.filter { it.currency == CurrencyCode.USD }.sumOf { it.amount }
                    val collectionsCdfAll = payments.filter { it.currency == CurrencyCode.CDF }.sumOf { it.amount }
                    val expensesUsdAll = expenses
                        .filter { it.currency == CurrencyCode.USD && it.category != ExpenseCategory.REFUND }
                        .sumOf { it.amount }
                    val expensesCdfAll = expenses
                        .filter { it.currency == CurrencyCode.CDF && it.category != ExpenseCategory.REFUND }
                        .sumOf { it.amount }
                    val stockCostUsd = products.sumOf { it.costUsd * it.stockQuantity.coerceAtLeast(0) }
                    val stockCostCdf = products.sumOf { it.costCdf * it.stockQuantity.coerceAtLeast(0) }
                    val stockRetailUsd = products.sumOf { it.priceUsd * it.stockQuantity.coerceAtLeast(0) }
                    val stockRetailCdf = products.sumOf { it.priceCdf * it.stockQuantity.coerceAtLeast(0) }

                    val sourceMap = CustomerSource.ALL.associateWith { src ->
                        activeSales.count { it.customerSource == src }
                    }

                    val ledgerUnsynced = customers.count { !it.isSynced } +
                        products.count { !it.isSynced } +
                        sales.count { !it.isSynced } +
                        payments.count { !it.isSynced } +
                        expenses.count { !it.isSynced }

                    _uiState.update { current ->
                        val fleetUnsynced = current.vehicles.count { !it.isSynced } +
                            current.fleetTrips.count { !it.isSynced } +
                            current.gpsRoutePoints.count { !it.isSynced } +
                            current.customerVisits.count { !it.isSynced } +
                            current.installmentSchedules.count { !it.isSynced } +
                            current.installmentReminders.count { !it.isSynced }
                        val summary = FinancialSummary(
                            grossSalesUsd = grossSalesUsdAll,
                            grossSalesCdf = grossSalesCdfAll,
                            collectionsUsd = collectionsUsdAll,
                            collectionsCdf = collectionsCdfAll,
                            cogsUsd = cogsUsdAll,
                            cogsCdf = cogsCdfAll,
                            grossProfitUsd = grossProfitUsdAll,
                            grossProfitCdf = grossProfitCdfAll,
                            totalExpensesUsd = expensesUsdAll,
                            totalExpensesCdf = expensesCdfAll,
                            netProfitUsd = grossProfitUsdAll - expensesUsdAll,
                            netProfitCdf = grossProfitCdfAll - expensesCdfAll,
                            expectedCashUsd = current.expectedCashUsd,
                            expectedCashCdf = current.expectedCashCdf,
                            activeDebtsUsd = overdueUsd,
                            activeDebtsCdf = overdueCdf,
                            supplierDebtsUsd = current.supplierDebtsUsd,
                            supplierDebtsCdf = current.supplierDebtsCdf,
                            stockCostValueUsd = stockCostUsd,
                            stockCostValueCdf = stockCostCdf,
                            stockRetailValueUsd = stockRetailUsd,
                            stockRetailValueCdf = stockRetailCdf
                        )
                        current.copy(
                            customers = customers,
                            products = products,
                            sales = sales,
                            activeInstallments = installments,
                            payments = payments,
                            expenses = expenses,
                            todaySalesUsd = todaySalesUsd,
                            todaySalesCdf = todaySalesCdf,
                            todayCollectionsUsd = todayCollectionsUsd,
                            todayCollectionsCdf = todayCollectionsCdf,
                            overdueUsd = overdueUsd,
                            overdueCdf = overdueCdf,
                            todayGrossProfitUsd = todayProfitUsd,
                            todayExpensesUsd = todayExpensesUsd,
                            todayGrossProfitCdf = todayProfitCdf,
                            todayExpensesCdf = todayExpensesCdf,
                            netProfitUsd = todayProfitUsd - todayExpensesUsd,
                            netProfitCdf = todayProfitCdf - todayExpensesCdf,
                            salesBySource = sourceMap,
                            lowStockCount = products.count { it.isLowStock },
                            unsyncedCount = ledgerUnsynced + fleetUnsynced,
                            isOnline = repository.isOnline(),
                            financialSummary = summary
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "Failed observing local ledgers", e)
            }
        }
    }

    private fun observeCloudStreams() {
        cashDropStreamJob?.cancel()
        cashDropStreamJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                repository.observeCashDrops()
                    .catch { err -> CrashReporter.logBreadcrumb("KasaViewModel", "Cloud cash drops skipped: ${err.message}") }
                    .collect { drops ->
                        _uiState.update { it.copy(cashDrops = drops) }
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "Cloud cash drops stream error", e)
            }
        }
        chatStreamJob?.cancel()
        chatStreamJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                combine(
                    repository.observeChatMessages()
                        .catch { emit(emptyList()) },
                    repository.observeLocalChatMessages()
                ) { remote, local ->
                    mergeChatRecords(remote, local)
                }
                    .catch { err -> CrashReporter.logBreadcrumb("KasaViewModel", "Chat stream skipped: ${err.message}") }
                    .collect { messages ->
                        _uiState.update { it.copy(chatMessages = messages) }
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "Cloud chat stream error", e)
            }
        }
        liveFleetVehiclesJob?.cancel()
        liveFleetVehiclesJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                repository.observeLiveRemoteVehicles()
                    .catch { err -> CrashReporter.logBreadcrumb("KasaViewModel", "Live vehicles stream skipped: ${err.message}") }
                    .collect { remote ->
                        remoteVehiclesFlow.value = remote
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "Live vehicles stream error", e)
            }
        }
        val isOwner = _uiState.value.userClaims?.isOwner == true
        liveFleetTripsJob?.cancel()
        liveFleetTripsJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                repository.observeLiveRemoteTrips(isOwner)
                    .catch { err -> CrashReporter.logBreadcrumb("KasaViewModel", "Live trips stream skipped: ${err.message}") }
                    .collect { remote ->
                        remoteTripsFlow.value = remote
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "Live trips stream error", e)
            }
        }
        accessRequestStreamJob?.cancel()
        if (isOwner) {
            accessRequestStreamJob = viewModelScope.launch(Dispatchers.IO) {
                try {
                    repository.observeShopAccessRequests()
                        .catch { err ->
                            CrashReporter.logBreadcrumb("KasaViewModel", "Access requests stream skipped: ${err.message}")
                        }
                        .collect { requests ->
                            _uiState.update { it.copy(accessRequests = requests) }
                        }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    CrashReporter.recordNonFatal("KasaViewModel", "Access requests stream error", e)
                }
            }
        } else {
            _uiState.update { it.copy(accessRequests = emptyList()) }
        }
    }

    private fun observeFleetStreams() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repository.ensureDefaultFleetVehicles() }
            try {
                val fleetLocalStreams = combine(
                    repository.observeVehicles(),
                    repository.observeFleetTrips(),
                    repository.observeGpsRoutePoints(),
                    repository.observeCustomerVisits()
                ) { vehicles, trips, points, visits ->
                    Quad(vehicles, trips, points, visits)
                }
                combine(
                    fleetLocalStreams,
                    remoteVehiclesFlow,
                    remoteTripsFlow,
                    FleetLocationService.isTrackingRunning
                ) { localQuad, remoteVehicles, remoteTrips, serviceRunning ->
                    val mergedVehicles = mergeFleetVehicles(localQuad.a, remoteVehicles)
                    val mergedTrips = mergeFleetTrips(localQuad.b, remoteTrips)
                    Quad(
                        mergedVehicles,
                        mergedTrips,
                        localQuad.c,
                        localQuad.d to serviceRunning
                    )
                }.catch { err ->
                    CrashReporter.recordNonFatal("KasaViewModel", "Fleet stream observation error", err)
                }.collect { (vehicles, trips, points, visitsAndService) ->
                    val (visits, serviceRunning) = visitsAndService
                    val localActiveTrip = trips.any { it.status == FleetTripStatus.ACTIVE }
                    _uiState.update { current ->
                        val ledgerUnsynced = current.customers.count { !it.isSynced } +
                            current.products.count { !it.isSynced } +
                            current.sales.count { !it.isSynced } +
                            current.payments.count { !it.isSynced } +
                            current.expenses.count { !it.isSynced }
                        val fleetUnsynced = vehicles.count { !it.isSynced } +
                            trips.count { !it.isSynced } +
                            points.count { !it.isSynced } +
                            visits.count { !it.isSynced }
                        current.copy(
                            vehicles = vehicles,
                            fleetTrips = trips,
                            gpsRoutePoints = points,
                            customerVisits = visits,
                            isFleetTrackingActive = localActiveTrip,
                            isFleetServiceRunning = serviceRunning,
                            unsyncedCount = ledgerUnsynced + fleetUnsynced
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "Failed observing fleet streams", e)
            }
        }
    }

    private fun scheduleBackgroundSync() {
        KasaSyncScheduler.enqueueImmediateSync(getApplication())
    }

    fun refreshAfterSignIn() {
        refreshCloudStatus()
        refreshUserClaims()
    }

    fun onSignedOut() {
        cashDropStreamJob?.cancel()
        cashDropStreamJob = null
        chatStreamJob?.cancel()
        chatStreamJob = null
        liveFleetVehiclesJob?.cancel()
        liveFleetVehiclesJob = null
        liveFleetTripsJob?.cancel()
        liveFleetTripsJob = null
        accessRequestStreamJob?.cancel()
        accessRequestStreamJob = null
        remoteVehiclesFlow.value = emptyList()
        remoteTripsFlow.value = emptyList()
        KasaSyncScheduler.cancelAllSyncWork(getApplication())
        com.example.auth.UserClaimsManager.clearCachedClaims(getApplication())
        CrashReporter.setUserContext(uid = null)
        _uiState.update {
            it.copy(
                userClaims = null,
                isCloudSignedIn = false,
                isPendingApproval = false,
                isRefreshingClaims = false,
                cashDrops = emptyList(),
                chatMessages = emptyList(),
                accessRequests = emptyList(),
                myAccessRequest = null,
                isSubmittingAccessRequest = false,
                isResolvingAccessRequest = false,
                lastCreatedSale = null,
                latestCashDropOtp = null,
                latestCashDropPlainOtp = null,
                discoveredLeads = emptyList(),
                aiMessages = emptyList(),
                bannerMessage = null,
                greenToastMessage = null
            )
        }
    }

    fun refreshUserClaims() {
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshingClaims = true) }
            val claims = com.example.auth.UserClaimsManager.refreshClaims(getApplication())
            val signedIn = claims != null || repository.isCloudSignedIn()
            val isPending = claims != null && claims.isPendingApproval
            val savedShop = claims?.uid?.let { repository.getSavedPendingShopId(it) } ?: "kasa_kolwezi_main"
            _uiState.update {
                it.copy(
                    userClaims = claims,
                    isPendingApproval = isPending,
                    isRefreshingClaims = false,
                    isCloudSignedIn = signedIn,
                    defaultShopIdInput = savedShop
                )
            }
            if (claims != null && !claims.isPendingApproval) {
                observeCloudStreams()
                KasaSyncScheduler.ensurePeriodicSync(getApplication())
                KasaSyncScheduler.enqueueImmediateSync(getApplication())
                InstallmentReminderScheduler.ensurePeriodicReminders(getApplication())
                refreshWhatsAppStatus()
            } else if (claims != null && claims.isPendingApproval) {
                refreshMyAccessRequest(savedShop)
            }
        }
    }

    fun dismissPendingApproval() {
        _uiState.update { it.copy(isPendingApproval = false) }
    }

    fun refreshConnectivity() {
        refreshCloudStatus()
    }

    fun refreshCloudStatus() {
        viewModelScope.launch(Dispatchers.IO) {
            val online = repository.isOnline()
            val firebaseAvailable = repository.isFirebaseAvailable()
            val cloudSignedIn = if (firebaseAvailable) repository.isCloudSignedIn() else false
            _uiState.update {
                it.copy(
                    isOnline = online,
                    isFirebaseAvailable = firebaseAvailable,
                    isCloudSignedIn = cloudSignedIn
                )
            }
            CrashReporter.setUserContext(uid = null, isOnline = online)
        }
    }

    fun showBanner(message: String) {
        if (message.isNotBlank()) {
            _uiState.update { it.copy(bannerMessage = message) }
        }
    }

    fun toggleLanguage() {
        _uiState.update {
            val next = if (it.language == AppLanguage.FR) AppLanguage.AR else AppLanguage.FR
            CrashReporter.setUserContext(uid = null, languageCode = next.name)
            it.copy(language = next)
        }
    }

    fun toggleTheme() {
        _uiState.update { it.copy(isDarkTheme = !it.isDarkTheme) }
    }

    fun clearBanner() {
        _uiState.update { it.copy(bannerMessage = null) }
    }

    fun clearGreenToast() {
        _uiState.update { it.copy(greenToastMessage = null) }
    }

    fun seedSampleData() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repository.seedKolweziSampleData()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "seedSampleData failed", e)
                _uiState.update {
                    it.copy(bannerMessage = e.localizedMessage ?: "Failed to load sample data")
                }
            }
        }
    }

    fun syncToCloud() {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isSyncing = true, bannerMessage = null, isOnline = repository.isOnline()) }
            try {
                val firebaseAvailable = repository.isFirebaseAvailable()
                val cloudSignedIn = if (firebaseAvailable) repository.isCloudSignedIn() else false
                val result = repository.syncNow()
                val logsText = AppErrorLogger.readLogs(12_000)
                _uiState.update { state ->
                    state.copy(
                        isSyncing = false,
                        isFirebaseAvailable = firebaseAvailable,
                        isCloudSignedIn = cloudSignedIn,
                        lastSyncAtMillis = if (result.isSuccess) TimeUtils.nowMillis() else state.lastSyncAtMillis,
                        errorLogsPreview = logsText,
                        bannerMessage = result.fold(
                            onSuccess = { report ->
                                val strings = if (state.language == AppLanguage.FR) FrenchStrings else ArabicStrings
                                "${strings.syncComplete} (${report.totalSynced})"
                            },
                            onFailure = { err -> err.localizedMessage ?: "Sync error" }
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "syncToCloud failed", e)
                _uiState.update {
                    it.copy(
                        isSyncing = false,
                        bannerMessage = e.localizedMessage ?: "Sync unavailable"
                    )
                }
            }
        }
    }

    fun refreshErrorLogs() {
        viewModelScope.launch(Dispatchers.IO) {
            val preview = AppErrorLogger.readLogs(12_000)
            _uiState.update { it.copy(errorLogsPreview = preview) }
        }
    }

    fun clearErrorLogs() {
        viewModelScope.launch(Dispatchers.IO) {
            AppErrorLogger.clearLogs()
            _uiState.update { it.copy(errorLogsPreview = "") }
        }
    }

    fun saveCustomer(
        id: Long = 0L,
        name: String,
        phone: String,
        address: String,
        gpsLat: Double,
        gpsLng: Double,
        source: String,
        loyaltyPoints: Int = 0,
        zone: String = "",
        notes: String = "",
        createdAt: Long = 0L
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val existing = if (id > 0L) localDb.customerDao().getById(id) else null
                repository.saveCustomer(
                    CustomerEntity(
                        id = id,
                        name = name.trim(),
                        phone = phone.trim(),
                        address = address.trim(),
                        gpsLat = gpsLat,
                        gpsLng = gpsLng,
                        source = source,
                        status = existing?.status ?: com.example.data.local.CustomerStatus.ACTIVE,
                        loyaltyPoints = loyaltyPoints,
                        zone = zone.trim(),
                        notes = notes.trim(),
                        createdAt = if (createdAt > 0L) createdAt else (existing?.createdAt ?: 0L)
                    )
                )
                scheduleBackgroundSync()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "saveCustomer failed", e)
                showBanner(e.localizedMessage ?: "Failed to save customer")
            }
        }
    }

    fun saveProduct(
        id: Long = 0L,
        name: String,
        category: String,
        costUsd: Double,
        costCdf: Double,
        priceUsd: Double,
        priceCdf: Double,
        stockQuantity: Int,
        videoUrl: String,
        sku: String = "",
        installmentPriceUsd: Double = 0.0,
        installmentPriceCdf: Double = 0.0,
        minStockThreshold: Int = 5
    ) {
        if (isVerifiedAgentLocked()) {
            val strings = if (_uiState.value.language == AppLanguage.FR) FrenchStrings else ArabicStrings
            showBanner(strings.ownerOnlyActionNotice)
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repository.saveProduct(
                    ProductEntity(
                        id = id,
                        name = name.trim(),
                        category = category,
                        costUsd = costUsd,
                        costCdf = costCdf,
                        priceUsd = priceUsd,
                        priceCdf = priceCdf,
                        stockQuantity = stockQuantity.coerceAtLeast(0),
                        videoUrl = videoUrl.trim(),
                        sku = sku.trim(),
                        installmentPriceUsd = installmentPriceUsd.coerceAtLeast(0.0),
                        installmentPriceCdf = installmentPriceCdf.coerceAtLeast(0.0),
                        minStockThreshold = minStockThreshold.coerceAtLeast(1)
                    )
                )
                scheduleBackgroundSync()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "saveProduct failed", e)
                showBanner(e.localizedMessage ?: "Failed to save product")
            }
        }
    }

    fun adjustStock(product: ProductEntity, delta: Int) {
        if (isVerifiedAgentLocked()) {
            val strings = if (_uiState.value.language == AppLanguage.FR) FrenchStrings else ArabicStrings
            showBanner(strings.ownerOnlyActionNotice)
            return
        }
        val nextQty = (product.stockQuantity + delta).coerceAtLeast(0)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val reason = if (delta >= 0) StockMovementReason.RESTOCK else StockMovementReason.ADJUSTMENT
                localDb.productDao().adjustStockAtomic(
                    productId = product.id,
                    newStock = nextQty,
                    reason = reason,
                    note = "Ajustement rapide ($delta)",
                    nowMillis = TimeUtils.nowMillis(),
                    stockMovementDao = localDb.stockMovementDao()
                )
                scheduleBackgroundSync()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "adjustStock failed", e)
                showBanner(e.localizedMessage ?: "Failed to update stock")
            }
        }
    }

    fun createSale(
        customer: CustomerEntity,
        product: ProductEntity,
        quantity: Int,
        saleType: String,
        currency: String,
        paidAmountInput: Double,
        dueDaysAhead: Int,
        signaturePath: String,
        isGiveawayEntry: Boolean,
        installmentCount: Int = 1,
        onSuccess: (SaleEntity) -> Unit,
        onError: (String) -> Unit,
        installmentIntervalDays: Int = 30
    ) {
        if (_uiState.value.isOperationBusy) {
            onError("Opération déjà en cours")
            return
        }
        _uiState.update { it.copy(isOperationBusy = true) }
        viewModelScope.launch {
            try {
                val now = TimeUtils.nowMillis()
                val firstDue = if (saleType == SaleType.INSTALLMENT) {
                    TimeUtils.defaultDueDateMillis(fromMillis = now, daysAhead = dueDaysAhead.coerceAtLeast(1))
                } else {
                    0L
                }
                val finalDue = if (saleType == SaleType.INSTALLMENT) {
                    firstDue + (installmentCount.coerceIn(1, 24) - 1).toLong() *
                        installmentIntervalDays.coerceIn(1, 365) * TimeUtils.MILLIS_PER_DAY
                } else {
                    0L
                }
                val result = withContext(Dispatchers.IO) {
                    repository.createSale(
                        customer = customer,
                        product = product,
                        quantity = quantity,
                        saleType = saleType,
                        currency = currency,
                        paidAmountInput = paidAmountInput,
                        dueDateMillis = finalDue,
                        signaturePath = signaturePath,
                        isGiveawayEntry = isGiveawayEntry,
                        installmentCount = installmentCount,
                        firstDueDateMillis = if (saleType == SaleType.INSTALLMENT) firstDue else null,
                        installmentIntervalDays = installmentIntervalDays
                    )
                }
                result.fold(
                    onSuccess = { sale ->
                        _uiState.update { it.copy(lastCreatedSale = sale) }
                        KasaFirebaseService.trackSaleRecorded(
                            context = getApplication(),
                            saleType = sale.type,
                            currency = sale.currency,
                            amount = sale.totalPrice,
                            profitAmount = sale.profitAmount,
                            quantity = sale.quantity
                        )
                        scheduleBackgroundSync()
                        onSuccess(sale)
                    },
                    onFailure = { err ->
                        onError(err.localizedMessage ?: "Sale blocked")
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "createSale failed", e)
                onError(e.localizedMessage ?: "Sale blocked")
            } finally {
                _uiState.update { it.copy(isOperationBusy = false) }
            }
        }
    }

    fun cancelSale(
        saleId: Long,
        reason: String,
        onSuccess: (SaleEntity) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        if (isVerifiedAgentLocked()) {
            val strings = if (_uiState.value.language == AppLanguage.FR) FrenchStrings else ArabicStrings
            showBanner(strings.ownerOnlyActionNotice)
            onError(strings.ownerOnlyActionNotice)
            return
        }
        if (_uiState.value.isOperationBusy) {
            onError("Opération déjà en cours")
            return
        }
        _uiState.update { it.copy(isOperationBusy = true) }
        viewModelScope.launch {
            try {
                val actor = _uiState.value.userClaims?.email?.substringBefore("@")?.ifBlank { "Propriétaire" }
                    ?: "Propriétaire"
                val result = withContext(Dispatchers.IO) {
                    repository.cancelSaleWithRestock(saleId = saleId, reason = reason, actorName = actor)
                }
                result.fold(
                    onSuccess = { cancelled ->
                        val isArabic = _uiState.value.language == AppLanguage.AR
                        val msg = if (isArabic) {
                            "تم إلغاء الفاتورة #KN-$saleId وإرجاع المخزون"
                        } else {
                            "Vente #KN-$saleId annulée et stock restauré"
                        }
                        _uiState.update { it.copy(greenToastMessage = msg) }
                        scheduleBackgroundSync()
                        onSuccess(cancelled)
                    },
                    onFailure = { err ->
                        val msg = err.localizedMessage ?: "Annulation impossible"
                        showBanner(msg)
                        onError(msg)
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "cancelSale failed", e)
                val msg = e.localizedMessage ?: "Annulation impossible"
                showBanner(msg)
                onError(msg)
            } finally {
                _uiState.update { it.copy(isOperationBusy = false) }
            }
        }
    }

    fun recordScannedSales(
        confirmed: List<Confirmed>,
        currency: String,
        customerId: Long?,
        onDone: (recordedCount: Int, errors: List<String>) -> Unit
    ) {
        if (confirmed.isEmpty()) {
            onDone(0, emptyList())
            return
        }
        viewModelScope.launch {
            try {
                val (recordedCount, errors) = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    val stateSnap = _uiState.value
                    var targetCustomer = stateSnap.customers.find { it.id == customerId }
                        ?: stateSnap.customers.firstOrNull()
                    if (targetCustomer == null) {
                        val fallbackId = repository.saveCustomer(
                            CustomerEntity(
                                name = "Client Comptoir",
                                phone = "",
                                address = "Kolwezi",
                                source = CustomerSource.REFERRAL
                            )
                        )
                        targetCustomer = repository.getCustomerById(fallbackId)
                    }
                    if (targetCustomer == null) {
                        return@withContext 0 to listOf("Aucun client disponible")
                    }

                    var count = 0
                    val failures = mutableListOf<String>()
                    for (item in confirmed) {
                        val product = stateSnap.products.find { it.id == item.productId }
                        if (product == null) {
                            failures += "Produit #${item.productId} introuvable"
                            continue
                        }
                        val qtyInt = kotlin.math.round(item.qty).toInt().coerceAtLeast(1)
                        val effectiveProduct = if (item.price > 0.0) {
                            if (currency == CurrencyCode.USD) product.copy(priceUsd = item.price)
                            else product.copy(priceCdf = item.price)
                        } else {
                            product
                        }
                        val res = repository.createSale(
                            customer = targetCustomer,
                            product = effectiveProduct,
                            quantity = qtyInt,
                            saleType = SaleType.CASH,
                            currency = currency,
                            paidAmountInput = effectiveProduct.unitPrice(currency) * qtyInt
                        )
                        res.fold(
                            onSuccess = { sale ->
                                count++
                                _uiState.update { it.copy(lastCreatedSale = sale) }
                            },
                            onFailure = { err ->
                                failures += "${product.name}: ${err.localizedMessage ?: "Erreur"}"
                            }
                        )
                    }
                    count to failures
                }

                val isArabic = _uiState.value.language == AppLanguage.AR
                if (recordedCount > 0) {
                    KasaFirebaseService.trackScanImport(
                        context = getApplication(),
                        itemCount = recordedCount,
                        currency = currency
                    )
                    val toast = if (isArabic) {
                        "تم تسجيل $recordedCount عمليات بيع من الفاتورة ($currency)"
                    } else {
                        "$recordedCount ventes enregistrées depuis le rapport ($currency)"
                    }
                    _uiState.update { it.copy(greenToastMessage = toast) }
                    scheduleBackgroundSync()
                }
                if (errors.isNotEmpty()) {
                    showBanner(errors.joinToString(" · "))
                }
                onDone(recordedCount, errors)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "recordScannedSales failed", e)
                val msg = e.localizedMessage ?: "Scan save error"
                showBanner(msg)
                onDone(0, listOf(msg))
            }
        }
    }

    fun receiveInstallmentPayment(
        sale: SaleEntity,
        amount: Double,
        paymentChannel: PaymentChannel = if (sale.currency == CurrencyCode.USD) PaymentChannel.CASH_USD else PaymentChannel.CASH_CDF,
        onSuccess: (InstallmentPaymentOutcome) -> Unit,
        onError: (String) -> Unit,
        targetScheduleId: Long? = null
    ) {
        if (_uiState.value.isOperationBusy) {
            onError("Opération déjà en cours")
            return
        }
        _uiState.update { it.copy(isOperationBusy = true) }
        viewModelScope.launch {
            try {
                val result = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    repository.receiveInstallmentPayment(sale, amount, paymentChannel, targetScheduleId)
                }
                result.fold(
                    onSuccess = { outcome ->
                        KasaFirebaseService.trackInstallmentCollected(
                            context = getApplication(),
                            currency = outcome.updatedSale.currency,
                            netAmount = outcome.netCashPaid,
                            discountApplied = outcome.discountApplied,
                            earlyBirdApplied = outcome.earlyBirdApplied
                        )
                        if (outcome.earlyBirdApplied) {
                            val strings = if (_uiState.value.language == AppLanguage.FR) {
                                FrenchStrings
                            } else {
                                ArabicStrings
                            }
                            _uiState.update { it.copy(greenToastMessage = strings.earlyBirdToast) }
                        }
                        scheduleBackgroundSync()
                        onSuccess(outcome)
                    },
                    onFailure = { err ->
                        onError(err.localizedMessage ?: "Payment failed")
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "receiveInstallmentPayment failed", e)
                onError(e.localizedMessage ?: "Payment failed")
            } finally {
                _uiState.update { it.copy(isOperationBusy = false) }
            }
        }
    }

    fun addExpense(
        title: String,
        amount: Double,
        currency: String,
        category: String = ExpenseCategory.OTHER,
        responsibleName: String = "",
        note: String = "",
        receiptUri: String = ""
    ) {
        if (title.isBlank() || amount <= 0.0) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repository.addExpense(
                    title = title,
                    amount = amount,
                    currency = currency,
                    category = category,
                    responsibleName = responsibleName,
                    note = note,
                    receiptUri = receiptUri
                )
                KasaFirebaseService.trackExpenseLogged(getApplication(), currency, amount)
                scheduleBackgroundSync()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "addExpense failed", e)
                showBanner(e.localizedMessage ?: "Failed to record expense")
            }
        }
    }

    fun saveSupplierDebt(
        supplierName: String,
        phone: String,
        description: String,
        currency: String,
        totalAmount: Double,
        dueDaysAhead: Int = 30
    ) {
        if (isVerifiedAgentLocked()) {
            val strings = if (_uiState.value.language == AppLanguage.FR) FrenchStrings else ArabicStrings
            showBanner(strings.ownerOnlyActionNotice)
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val res = repository.saveSupplierDebt(
                supplierName = supplierName,
                phone = phone,
                description = description,
                currency = currency,
                totalAmount = totalAmount,
                dueDateMillis = TimeUtils.defaultDueDateMillis(daysAhead = dueDaysAhead.coerceAtLeast(1))
            )
            res.onSuccess { scheduleBackgroundSync() }
            res.onFailure { err ->
                showBanner(err.localizedMessage ?: "Erreur dette fournisseur")
            }
        }
    }

    fun paySupplierDebt(
        debtId: Long,
        amount: Double,
        note: String = ""
    ) {
        if (isVerifiedAgentLocked()) {
            val strings = if (_uiState.value.language == AppLanguage.FR) FrenchStrings else ArabicStrings
            showBanner(strings.ownerOnlyActionNotice)
            return
        }
        if (_uiState.value.isOperationBusy) return
        _uiState.update { it.copy(isOperationBusy = true) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val actor = _uiState.value.userClaims?.email?.substringBefore("@")?.ifBlank { "Propriétaire" }
                    ?: "Propriétaire"
                val res = repository.paySupplierDebt(
                    debtId = debtId,
                    amount = amount,
                    actorName = actor,
                    note = note
                )
                res.fold(
                    onSuccess = {
                        val isArabic = _uiState.value.language == AppLanguage.AR
                        _uiState.update {
                            it.copy(
                                greenToastMessage = if (isArabic) "تم تسجيل دفعة المورد بنجاح" else "Règlement fournisseur enregistré"
                            )
                        }
                        scheduleBackgroundSync()
                    },
                    onFailure = { err ->
                        showBanner(err.localizedMessage ?: "Erreur règlement fournisseur")
                    }
                )
            } finally {
                _uiState.update { it.copy(isOperationBusy = false) }
            }
        }
    }

    fun recordCurrencyExchange(
        fromCurrency: String,
        fromAmount: Double,
        rate: Double,
        note: String = "",
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        if (_uiState.value.isOperationBusy) {
            onError("Opération déjà en cours")
            return
        }
        _uiState.update { it.copy(isOperationBusy = true) }
        viewModelScope.launch {
            try {
                val actor = _uiState.value.userClaims?.email?.substringBefore("@")?.ifBlank { "Caissier" }
                    ?: "Caissier"
                val result = withContext(Dispatchers.IO) {
                    repository.recordCurrencyExchange(
                        fromCurrency = fromCurrency,
                        fromAmount = fromAmount,
                        rate = rate,
                        actorName = actor,
                        note = note
                    )
                }
                result.fold(
                    onSuccess = { fx ->
                        val isArabic = _uiState.value.language == AppLanguage.AR
                        val msg = if (isArabic) {
                            "تم صرف ${fx.fromAmount} ${fx.fromCurrency} إلى ${String.format(java.util.Locale.US, "%.2f", fx.toAmount)} ${fx.toCurrency}"
                        } else {
                            "Change enregistré : ${fx.fromAmount} ${fx.fromCurrency} → ${String.format(java.util.Locale.US, "%.2f", fx.toAmount)} ${fx.toCurrency}"
                        }
                        _uiState.update { it.copy(greenToastMessage = msg) }
                        scheduleBackgroundSync()
                        onSuccess()
                    },
                    onFailure = { err ->
                        val msg = err.localizedMessage ?: "Erreur change"
                        showBanner(msg)
                        onError(msg)
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "recordCurrencyExchange failed", e)
                val msg = e.localizedMessage ?: "Erreur change"
                showBanner(msg)
                onError(msg)
            } finally {
                _uiState.update { it.copy(isOperationBusy = false) }
            }
        }
    }

    fun createCashDrop(amount: Double, currency: String, agentName: String, note: String) {
        if (amount <= 0.0) return
        viewModelScope.launch {
            try {
                val result = repository.createCashDrop(amount, currency, agentName, note)
                result.fold(
                    onSuccess = { res ->
                        _uiState.update {
                            it.copy(
                                latestCashDropPlainOtp = res.plainOtp,
                                bannerMessage = "Dépôt créé. Code OTP : ${res.plainOtp} (Validité 5 min)"
                            )
                        }
                    },
                    onFailure = { err ->
                        _uiState.update { it.copy(bannerMessage = err.message ?: "Erreur versement") }
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "createCashDrop failed", e)
                showBanner(e.localizedMessage ?: "Erreur création versement")
            }
        }
    }

    fun confirmCashDropOtp(drop: CashDropRecord, enteredOtp: String) {
        if (isVerifiedAgentLocked()) {
            val strings = if (_uiState.value.language == AppLanguage.FR) FrenchStrings else ArabicStrings
            showBanner(strings.ownerOnlyActionNotice)
            return
        }
        viewModelScope.launch {
            try {
                val strings = if (_uiState.value.language == AppLanguage.FR) FrenchStrings else ArabicStrings
                val result = repository.confirmCashDropWithOtp(drop.id, enteredOtp)
                result.fold(
                    onSuccess = {
                        _uiState.update { it.copy(greenToastMessage = strings.otpConfirmedSuccess, bannerMessage = null) }
                    },
                    onFailure = { err ->
                        _uiState.update { it.copy(bannerMessage = err.message ?: strings.otpInvalidError) }
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "confirmCashDropOtp failed", e)
                showBanner(e.localizedMessage ?: "Échec validation OTP")
            }
        }
    }

    fun sendChatMessage(text: String) {
        if (text.isBlank()) return
        val stateSnap = _uiState.value
        val claims = stateSnap.userClaims
        val verifiedRole = when {
            !stateSnap.isCloudSignedIn || claims == null || claims.isPendingApproval -> {
                showBanner("Session boutique non vérifiée — envoi refusé")
                return
            }
            claims.isOwner -> "OWNER"
            claims.isAgent -> "AGENT"
            else -> {
                showBanner("Rôle utilisateur invalide")
                return
            }
        }
        val strings = if (stateSnap.language == AppLanguage.AR) ArabicStrings else FrenchStrings
        val senderName = claims.email.substringBefore("@").takeIf { it.isNotBlank() }
            ?: if (verifiedRole == "OWNER") strings.roleOwner else strings.roleAgent

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val res = repository.sendChatMessage(verifiedRole, senderName, text)
                res.onFailure { err ->
                    scheduleBackgroundSync()
                    _uiState.update { it.copy(bannerMessage = err.localizedMessage ?: "Chat send error") }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "sendChatMessage failed", e)
                showBanner(e.localizedMessage ?: "Chat send error")
            }
        }
    }

    fun analyzeTodayWithAi() {
        runAiQuickAction(AiQuickAction.DAILY_TARGET_LIQUIDITY)
    }

    fun runAiQuickAction(action: AiQuickAction, targetProduct: ProductEntity? = null) {
        val isFrench = _uiState.value.language == AppLanguage.FR
        val prompt = when (action) {
            AiQuickAction.DAILY_TARGET_LIQUIDITY -> if (isFrench) {
                "Analyse le bilan du jour séparément en USD et CDF, évalue l'atteinte de l'objectif net de 50 USD/jour et donne 3 actions de liquidité."
            } else {
                "حلّل بيانات اليوم مع فصل تام بين USD و CDF، وقيّم مدى اقترابنا من هدف 50 USD صافي ربح يومي مع 3 توصيات عملية للسيولة."
            }
            AiQuickAction.COLLECTIONS_PRIORITY -> if (isFrench) {
                "Classe les clients ayant des crédits actifs par priorité de recouvrement pour demain, et rédige un court message WhatsApp professionnel (FR + AR) pour le premier client."
            } else {
                "رتّب العملاء أصحاب الأقساط النشطة حسب أولوية التحصيل لغداً، وصغ رسالة واتساب مهذبة بالفرنسية والعربية لأول عميل."
            }
            AiQuickAction.SALES_OFFER_COMPOSER -> {
                val productLabel = targetProduct?.let {
                    "${it.name} (${it.category}) — ${it.priceUsd} USD / ${it.priceCdf.toInt()} CDF"
                } ?: "nos meilleurs produits Cuisine, Beauté & Maison"
                if (isFrench) {
                    "Rédige une offre commerciale percutante en Français et en Arabe (prête à copier sur WhatsApp et TikTok) pour : $productLabel, en mentionnant la disponibilité à Kolwezi et la tombola client."
                } else {
                    "صغ عرض بيع جذاب وجاهز للنشر على واتساب وتيك توك باللغتين العربية والفرنسية للمنتج: $productLabel، مع ذكر التوفر في كولويزي وفرصة سحب الجوائز."
                }
            }
            AiQuickAction.RESTOCK_ADVISOR -> if (isFrench) {
                "Analyse les articles en alerte stock bas (< 5 unités) dans Cuisine, Beauté et Maison, et recommande l'ordre de réapprovisionnement sans mélanger USD et CDF."
            } else {
                "حلّل المنتجات منخفضة المخزون (< 5 وحدات) في أقسام المطبخ والجمال والمنزل، واقترح خطة إعادة التزويد ذات الأولوية مع فصل USD و CDF."
            }
        }
        askAi(prompt)
    }

    fun askAi(prompt: String) {
        val trimmed = prompt.trim()
        if (trimmed.isEmpty() || _uiState.value.isAiGenerating) return

        val strings = if (_uiState.value.language == AppLanguage.FR) FrenchStrings else ArabicStrings
        if (!repository.isOnline()) {
            _uiState.update { it.copy(isOnline = false, aiError = strings.aiOfflineError) }
            return
        }

        val userBubble = AiChatBubble(
            id = "u_${System.currentTimeMillis()}",
            fromUser = true,
            text = trimmed
        )
        val assistantId = "ai_${System.currentTimeMillis() + 1}"
        _uiState.update {
            it.copy(
                isOnline = true,
                aiError = null,
                isAiGenerating = true,
                aiMessages = it.aiMessages + userBubble + AiChatBubble(assistantId, false, "")
            )
        }

        viewModelScope.launch {
            try {
                val snapshot = repository.getTodayContextForAi()
                val stateSnapshot = _uiState.value
                val builder = StringBuilder()
                aiManager.streamAnalysis(
                    userPrompt = trimmed,
                    snapshot = snapshot,
                    activeInstallmentsUsd = stateSnapshot.overdueUsd,
                    activeInstallmentsCdf = stateSnapshot.overdueCdf,
                    lowStockProducts = stateSnapshot.products.filter { it.isLowStock },
                    activeInstallments = stateSnapshot.activeInstallments,
                    catalogProducts = stateSnapshot.products
                ).collect { chunk ->
                    builder.append(chunk)
                    val textSoFar = builder.toString()
                    _uiState.update { state ->
                        state.copy(
                            aiMessages = state.aiMessages.map { bubble ->
                                if (bubble.id == assistantId) bubble.copy(text = textSoFar) else bubble
                            }
                        )
                    }
                }
                _uiState.update { it.copy(isAiGenerating = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "askAi failed", e)
                _uiState.update { state ->
                    state.copy(
                        isAiGenerating = false,
                        aiError = e.localizedMessage ?: strings.aiOfflineError,
                        aiMessages = state.aiMessages.filterNot { it.id == assistantId && it.text.isBlank() }
                    )
                }
            }
        }
    }

    suspend fun getCustomerForSale(customerId: Long): CustomerEntity? = repository.getCustomerById(customerId)

    fun searchHighIntentLeads(
        targetArea: String,
        productInterest: String,
        budgetCapability: String
    ) {
        val cleanArea = targetArea.trim()
        val cleanInterest = productInterest.trim()
        val cleanBudget = budgetCapability.trim()
        if (cleanArea.isEmpty() || cleanInterest.isEmpty() || _uiState.value.isSearchingLeads) return

        val strings = if (_uiState.value.language == AppLanguage.FR) FrenchStrings else ArabicStrings
        if (!repository.isOnline()) {
            _uiState.update { it.copy(isOnline = false, leadSearchError = strings.aiOfflineError) }
            return
        }

        _uiState.update {
            it.copy(
                isOnline = true,
                isSearchingLeads = true,
                leadSearchError = null
            )
        }

        viewModelScope.launch {
            try {
                val leads = aiManager.findHighIntentLeads(
                    targetArea = cleanArea,
                    productInterest = cleanInterest,
                    budgetCapability = cleanBudget.ifBlank { "Flexible installment plan" }
                )
                _uiState.update {
                    it.copy(
                        isSearchingLeads = false,
                        discoveredLeads = leads,
                        savedLeadIds = emptySet()
                    )
                }
            } catch (e: TimeoutCancellationException) {
                CrashReporter.recordNonFatal("KasaViewModel", "Lead search timed out", e)
                _uiState.update {
                    it.copy(
                        isSearchingLeads = false,
                        leadSearchError = "Lead search timed out. Please retry."
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "Lead search failed", e)
                _uiState.update {
                    it.copy(
                        isSearchingLeads = false,
                        leadSearchError = e.localizedMessage ?: strings.aiOfflineError
                    )
                }
            }
        }
    }

    fun generateSwahiliPitchForLead(leadId: String) {
        val lead = _uiState.value.discoveredLeads.find { it.id == leadId } ?: return
        if (leadId in _uiState.value.generatingPitchLeadIds) return

        val strings = if (_uiState.value.language == AppLanguage.FR) FrenchStrings else ArabicStrings
        if (!repository.isOnline()) {
            _uiState.update { it.copy(isOnline = false, leadSearchError = strings.aiOfflineError) }
            return
        }

        _uiState.update {
            it.copy(
                generatingPitchLeadIds = it.generatingPitchLeadIds + leadId,
                leadSearchError = null
            )
        }

        viewModelScope.launch {
            try {
                val pitch = aiManager.generateSwahiliPitch(lead)
                _uiState.update { state ->
                    state.copy(
                        generatingPitchLeadIds = state.generatingPitchLeadIds - leadId,
                        discoveredLeads = state.discoveredLeads.map { item ->
                            if (item.id == leadId) item.copy(swahiliPitch = pitch) else item
                        }
                    )
                }
            } catch (e: TimeoutCancellationException) {
                CrashReporter.recordNonFatal("KasaViewModel", "Swahili pitch timed out", e)
                _uiState.update {
                    it.copy(
                        generatingPitchLeadIds = it.generatingPitchLeadIds - leadId,
                        leadSearchError = "Pitch generation timed out. Please retry."
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "Swahili pitch failed", e)
                _uiState.update {
                    it.copy(
                        generatingPitchLeadIds = it.generatingPitchLeadIds - leadId,
                        leadSearchError = e.localizedMessage ?: strings.aiOfflineError
                    )
                }
            }
        }
    }

    fun savePotentialLead(lead: AiLeadProfile) {
        if (lead.id in _uiState.value.savedLeadIds) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repository.savePotentialLead(
                    name = lead.name,
                    phone = lead.phone,
                    address = "${lead.neighborhood}, Kolwezi (${lead.productInterest})",
                    gpsLat = lead.gpsLat,
                    gpsLng = lead.gpsLng,
                    source = lead.source
                )
                val isArabic = _uiState.value.language == AppLanguage.AR
                val msg = if (isArabic) {
                    "تم حفظ ${lead.name} في قاعدة البيانات (POTENTIAL)"
                } else {
                    "${lead.name} enregistré dans Room (POTENTIAL)"
                }
                _uiState.update {
                    it.copy(
                        savedLeadIds = it.savedLeadIds + lead.id,
                        greenToastMessage = msg
                    )
                }
                scheduleBackgroundSync()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "savePotentialLead failed", e)
                showBanner(e.localizedMessage ?: "Failed to save lead")
            }
        }
    }

    private fun observeOperationalMetrics() {
        viewModelScope.launch(Dispatchers.IO) {
            combine(
                operationalStore.shifts,
                operationalStore.reconciliations,
                localDb.transactionDao().getCashBalanceUSD(),
                localDb.transactionDao().getCashBalanceCDF()
            ) { shifts, reconciliations, cashUsd, cashCdf ->
                val today = TimeUtils.todayKey()
                val now = TimeUtils.nowMillis()
                val dayShifts = shifts.filter { it.dateKey == today }
                val activeShift = dayShifts.firstOrNull { it.checkOutMillis == null }
                val workedHours = dayShifts.sumOf { shift ->
                    val end = shift.checkOutMillis ?: now
                    (end - shift.checkInMillis).coerceAtLeast(0L)
                }.toDouble() / 3_600_000.0
                Triple(
                    Triple(activeShift != null, activeShift?.checkInMillis ?: 0L, workedHours),
                    Pair(cashUsd ?: 0.0, cashCdf ?: 0.0),
                    reconciliations
                )
            }.catch { err ->
                CrashReporter.recordNonFatal("KasaViewModel", "Operational metrics error", err)
            }.collect { (shiftTuple, cashPair, reconciliations) ->
                _uiState.update { current ->
                    current.copy(
                        isShiftActive = shiftTuple.first,
                        activeShiftStartMillis = shiftTuple.second,
                        todayWorkedHours = shiftTuple.third,
                        expectedCashUsd = cashPair.first,
                        expectedCashCdf = cashPair.second,
                        reconciliations = reconciliations,
                        financialSummary = current.financialSummary.copy(
                            expectedCashUsd = cashPair.first,
                            expectedCashCdf = cashPair.second
                        )
                    )
                }
            }
        }
        // Live ticker every 30s so active shift worked hours stay fresh
        viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                delay(30_000L)
                if (_uiState.value.isShiftActive) {
                    val hours = operationalStore.computeWorkedHoursForDay(TimeUtils.todayKey())
                    _uiState.update { it.copy(todayWorkedHours = hours) }
                }
            }
        }
    }

    fun toggleWorkShift() {
        viewModelScope.launch(Dispatchers.IO) {
            val today = TimeUtils.todayKey()
            val actor = _uiState.value.userClaims?.email?.substringBefore("@")?.ifBlank { "Agent Kolwezi" } ?: "Agent Kolwezi"
            val role = _uiState.value.userClaims?.role ?: "collector"
            val isArabic = _uiState.value.language == AppLanguage.AR
            if (operationalStore.getActiveShift(today) != null) {
                operationalStore.checkOut()
                val worked = operationalStore.computeWorkedHoursForDay(today)
                _uiState.update {
                    it.copy(
                        isShiftActive = false,
                        activeShiftStartMillis = 0L,
                        todayWorkedHours = worked,
                        greenToastMessage = if (isArabic) {
                            "تم إنهاء الدوام (${String.format(java.util.Locale.US, "%.2f", worked)} ساعة)"
                        } else {
                            "Fin de service enregistrée (${String.format(java.util.Locale.US, "%.2f", worked)} h)"
                        }
                    )
                }
            } else {
                val shift = operationalStore.checkIn(userName = actor, role = role)
                _uiState.update {
                    it.copy(
                        isShiftActive = true,
                        activeShiftStartMillis = shift.checkInMillis,
                        todayWorkedHours = operationalStore.computeWorkedHoursForDay(today),
                        greenToastMessage = if (isArabic) {
                            "تم تسجيل بدء الدوام بنجاح"
                        } else {
                            "Prise de service enregistrée"
                        }
                    )
                }
            }
            scheduleBackgroundSync()
        }
    }

    fun submitCashReconciliation(actualUsd: Double, actualCdf: Double, note: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val stateSnap = _uiState.value
                val actor = stateSnap.userClaims?.email?.substringBefore("@")?.ifBlank { "Caissier" } ?: "Caissier"
                val record = operationalStore.saveReconciliation(
                    userName = actor,
                    expectedUsd = stateSnap.expectedCashUsd,
                    actualUsd = actualUsd,
                    expectedCdf = stateSnap.expectedCashCdf,
                    actualCdf = actualCdf,
                    note = note
                )
                val now = TimeUtils.nowMillis()
                localDb.chatDao().insert(
                    ChatEntity(
                        remoteId = "reconcile_${record.id}",
                        senderRole = "OWNER",
                        senderName = actor,
                        text = "[CAISSE] Clôture ${record.status.name} | USD: attendu=${record.expectedUsd}, réel=${record.actualUsd} (écart=${record.differenceUsd}) | CDF: attendu=${record.expectedCdf}, réel=${record.actualCdf} (écart=${record.differenceCdf}). ${if (record.note.isNotBlank()) "Note: ${record.note}" else ""}",
                        createdAt = now,
                        isSynced = false
                    )
                )
                val isArabic = stateSnap.language == AppLanguage.AR
                val statusMsg = if (record.status == ReconciliationStatus.MATCHED) {
                    if (isArabic) "مطابقة الصندوق ناجحة (متطابق)" else "Rapprochement Caisse: CONFORME"
                } else {
                    if (isArabic) "تم تسجيل مطابقة الصندوق مع وجود فارق" else "Rapprochement Caisse enregistré avec ÉCART"
                }
                _uiState.update { it.copy(greenToastMessage = statusMsg) }
                scheduleBackgroundSync()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "submitCashReconciliation failed", e)
                showBanner(e.localizedMessage ?: "Reconciliation failed")
            }
        }
    }

    fun setSelectedFleetDayKey(dayKey: String) {
        if (dayKey.isNotBlank()) {
            _uiState.update { it.copy(selectedFleetDayKey = dayKey) }
        }
    }

    fun saveVehicle(id: Long = 0L, name: String, plateNumber: String) {
        if (isVerifiedAgentLocked()) {
            val strings = if (_uiState.value.language == AppLanguage.FR) FrenchStrings else ArabicStrings
            showBanner(strings.ownerOnlyActionNotice)
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val res = repository.saveVehicle(
                id = id,
                name = name,
                plateNumber = plateNumber
            )
            res.onSuccess { veh ->
                val isArabic = _uiState.value.language == AppLanguage.AR
                _uiState.update {
                    it.copy(
                        greenToastMessage = if (isArabic) {
                            "تم حفظ المركبة: ${veh.name}"
                        } else {
                            "Véhicule enregistré : ${veh.name}"
                        }
                    )
                }
                scheduleBackgroundSync()
            }
            res.onFailure { err ->
                showBanner(err.localizedMessage ?: "Erreur véhicule")
            }
        }
    }

    fun startTrackedWorkSession(
        vehicleId: Long?,
        consentAcceptedAtMillis: Long,
        initialLat: Double? = null,
        initialLng: Double? = null
    ) {
        val isArabic = _uiState.value.language == AppLanguage.AR
        if (consentAcceptedAtMillis <= 0L) {
            showBanner(
                if (isArabic) "موافقة الموظف الصريحة مطلوبة قبل بدء التتبع."
                else "Autorisation explicite de l'employé requise avant le suivi GPS."
            )
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val uid = resolveCurrentActorUid()
                val actor = _uiState.value.userClaims?.email?.substringBefore("@")?.ifBlank { null } ?: "Agent Kolwezi"
                val role = _uiState.value.userClaims?.role ?: "agent"
                val today = TimeUtils.todayKey()
                if (operationalStore.getActiveShift(today) == null) {
                    operationalStore.checkIn(userName = actor, role = role)
                }
                val result = repository.startConsentedTrip(
                    userId = uid,
                    userName = actor,
                    vehicleId = vehicleId,
                    consentAcceptedAtMillis = consentAcceptedAtMillis,
                    initialLat = initialLat,
                    initialLng = initialLng
                )
                result.fold(
                    onSuccess = { trip ->
                        val serviceStarted = runCatching {
                            FleetTrackingController.startTrackingService(getApplication(), trip.id)
                        }.getOrDefault(false)
                        _uiState.update {
                            it.copy(
                                isFleetTrackingActive = true,
                                greenToastMessage = if (isArabic) {
                                    if (serviceStarted) "تم تفعيل تتبع GPS لجلسة العمل" else "بدأت جلسة العمل الميداني (بانتظار إشارة GPS)"
                                } else {
                                    if (serviceStarted) "Suivi GPS actif pour la session de travail" else "Session démarrée (en attente de signal GPS)"
                                }
                            )
                        }
                        scheduleBackgroundSync()
                    },
                    onFailure = { err ->
                        showBanner(err.localizedMessage ?: "Erreur démarrage suivi GPS")
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "startTrackedWorkSession failed", e)
                showBanner(e.localizedMessage ?: "Erreur démarrage suivi GPS")
            }
        }
    }

    fun stopTrackedWorkSession() {
        val isArabic = _uiState.value.language == AppLanguage.AR
        viewModelScope.launch(Dispatchers.IO) {
            try {
                runCatching { FleetTrackingController.stopTrackingService(getApplication()) }
                val res = repository.stopActiveTrip()
                if (operationalStore.getActiveShift(TimeUtils.todayKey()) != null) {
                    operationalStore.checkOut()
                }
                res.fold(
                    onSuccess = { trip ->
                        val kmText = String.format(Locale.US, "%.2f", trip?.totalDistanceKm ?: 0.0)
                        _uiState.update {
                            it.copy(
                                isFleetTrackingActive = false,
                                isFleetServiceRunning = false,
                                greenToastMessage = if (isArabic) {
                                    "تم إيقاف التتبع · المسافة المسجلة: $kmText كم"
                                } else {
                                    "Suivi GPS arrêté · Distance : $kmText km"
                                }
                            )
                        }
                        scheduleBackgroundSync()
                    },
                    onFailure = { err ->
                        showBanner(err.localizedMessage ?: "Erreur arrêt suivi GPS")
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReporter.recordNonFatal("KasaViewModel", "stopTrackedWorkSession failed", e)
                showBanner(e.localizedMessage ?: "Erreur arrêt suivi GPS")
            }
        }
    }

    fun checkInCustomerVisit(
        customer: CustomerEntity,
        lat: Double,
        lng: Double,
        note: String = ""
    ) {
        val isArabic = _uiState.value.language == AppLanguage.AR
        viewModelScope.launch(Dispatchers.IO) {
            val uid = resolveCurrentActorUid()
            val actor = _uiState.value.userClaims?.email?.substringBefore("@")?.ifBlank { null } ?: "Agent Kolwezi"
            val res = repository.checkInCustomerVisit(
                customer = customer,
                userId = uid,
                userName = actor,
                lat = lat,
                lng = lng,
                note = note
            )
            res.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            greenToastMessage = if (isArabic) {
                                "تم تسجيل الوصول عند ${customer.name}"
                            } else {
                                "Arrivée enregistrée chez ${customer.name}"
                            }
                        )
                    }
                    scheduleBackgroundSync()
                },
                onFailure = { err ->
                    showBanner(err.localizedMessage ?: "Erreur check-in client")
                }
            )
        }
    }

    fun checkOutCustomerVisit(
        visitId: Long,
        lat: Double,
        lng: Double,
        outcome: String,
        note: String
    ) {
        val isArabic = _uiState.value.language == AppLanguage.AR
        viewModelScope.launch(Dispatchers.IO) {
            val res = repository.checkOutCustomerVisit(
                visitId = visitId,
                lat = lat,
                lng = lng,
                outcome = outcome,
                note = note
            )
            res.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            greenToastMessage = if (isArabic) {
                                "تم تسجيل المغادرة وإغلاق الزيارة"
                            } else {
                                "Départ enregistré · Visite clôturée"
                            }
                        )
                    }
                    scheduleBackgroundSync()
                },
                onFailure = { err ->
                    showBanner(err.localizedMessage ?: "Erreur check-out client")
                }
            )
        }
    }

    fun refreshWhatsAppStatus() {
        viewModelScope.launch(Dispatchers.IO) {
            val status = runCatching { repository.refreshWhatsAppApiStatus() }.getOrNull() ?: return@launch
            _uiState.update { it.copy(whatsAppApiStatus = status) }
        }
    }

    fun runReminderScanNow() {
        if (_uiState.value.isScanningReminders) return
        _uiState.update { it.copy(isScanningReminders = true) }
        viewModelScope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    repository.runReminderScanNow(TimeUtils.nowMillis())
                }
                res.fold(
                    onSuccess = { summary ->
                        _uiState.update {
                            it.copy(
                                lastReminderScanSummary = summary,
                                whatsAppApiStatus = summary.apiStatus,
                                greenToastMessage = if (summary.newlyCreatedCount > 0) {
                                    "${summary.newlyCreatedCount} rappel(s) généré(s) · API=${summary.sentViaApiCount} · Manuel=${summary.pendingManualCount}"
                                } else {
                                    "Échéances vérifiées (${summary.evaluatedSchedules} actives, 0 nouveau rappel)."
                                }
                            )
                        }
                        if (summary.newlyCreatedCount > 0) scheduleBackgroundSync()
                    },
                    onFailure = { err ->
                        showBanner(err.localizedMessage ?: "Échec du scan des échéances")
                    }
                )
            } finally {
                _uiState.update { it.copy(isScanningReminders = false) }
            }
        }
    }

    fun markReminderSentManual(reminderId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = repository.markReminderSentManual(reminderId)
            res.fold(
                onSuccess = {
                    _uiState.update { it.copy(greenToastMessage = "Rappel WhatsApp marqué comme envoyé manuellement.") }
                    scheduleBackgroundSync()
                },
                onFailure = { err ->
                    showBanner(err.localizedMessage ?: "Impossible de mettre à jour le statut du rappel")
                }
            )
        }
    }

    fun retryReminderApi(reminderId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = repository.retryReminderApi(reminderId)
            res.fold(
                onSuccess = { sent ->
                    _uiState.update {
                        it.copy(greenToastMessage = "Rappel envoyé via WhatsApp Cloud API (${sent.providerMessageId}).")
                    }
                    scheduleBackgroundSync()
                },
                onFailure = { err ->
                    showBanner(err.localizedMessage ?: "Échec envoi API : utilisez l'envoi manuel WhatsApp")
                }
            )
        }
    }

    fun rescheduleInstallment(
        scheduleId: Long,
        newDueDateMillis: Long,
        reason: String,
        onSuccess: (RescheduleOutcome) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        if (isVerifiedAgentLocked()) {
            val strings = if (_uiState.value.language == AppLanguage.FR) FrenchStrings else ArabicStrings
            showBanner(strings.ownerOnlyActionNotice)
            onError(strings.ownerOnlyActionNotice)
            return
        }
        viewModelScope.launch {
            val actorUid = resolveCurrentActorUid()
            val actorName = _uiState.value.userClaims?.email?.substringBefore("@")?.ifBlank { "Propriétaire" }
                ?: "Propriétaire"
            val actorRole = if (_uiState.value.userClaims?.isAgent == true && _uiState.value.userClaims?.isOwner != true) {
                "AGENT"
            } else {
                "OWNER"
            }
            val result = withContext(Dispatchers.IO) {
                repository.rescheduleInstallment(
                    scheduleId = scheduleId,
                    newDueDateMillis = newDueDateMillis,
                    reason = reason,
                    actorUid = actorUid,
                    actorName = actorName,
                    actorRole = actorRole
                )
            }
            result.fold(
                onSuccess = { outcome ->
                    _uiState.update {
                        it.copy(greenToastMessage = "Échéance #${outcome.updatedSchedule.installmentNumber} reportée (audit enregistré).")
                    }
                    scheduleBackgroundSync()
                    onSuccess(outcome)
                },
                onFailure = { err ->
                    val msg = err.localizedMessage ?: "Impossible de reporter l'échéance"
                    showBanner(msg)
                    onError(msg)
                }
            )
        }
    }

    fun refreshMyAccessRequest(shopId: String = _uiState.value.defaultShopIdInput) {
        val cleanShop = shopId.trim().ifBlank { return }
        viewModelScope.launch(Dispatchers.IO) {
            val req = repository.fetchMyAccessRequest(cleanShop)
            _uiState.update {
                it.copy(
                    myAccessRequest = req ?: it.myAccessRequest,
                    defaultShopIdInput = cleanShop
                )
            }
        }
    }

    fun submitAccessRequest(
        shopId: String,
        fullName: String,
        phone: String,
        requestedRole: String,
        note: String
    ) {
        val cleanShop = shopId.trim()
        val cleanName = fullName.trim()
        val isArabic = _uiState.value.language == AppLanguage.AR
        if (!Regex("^[A-Za-z0-9_-]{1,64}$").matches(cleanShop)) {
            showBanner(
                if (isArabic) "معرّف المتجر غير صالح (مثال: kasa_kolwezi_main)"
                else "Identifiant boutique invalide (ex: kasa_kolwezi_main)"
            )
            return
        }
        if (cleanName.length < 2) {
            showBanner(
                if (isArabic) "يرجى إدخال الاسم الكامل (حرفين على الأقل)"
                else "Veuillez saisir votre nom complet (min. 2 caractères)"
            )
            return
        }
        if (_uiState.value.isSubmittingAccessRequest) return
        _uiState.update { it.copy(isSubmittingAccessRequest = true) }
        viewModelScope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    repository.submitAccessRequest(
                        shopId = cleanShop,
                        fullName = cleanName,
                        phone = phone,
                        requestedRole = requestedRole,
                        note = note
                    )
                }
                res.fold(
                    onSuccess = { record ->
                        _uiState.update {
                            it.copy(
                                myAccessRequest = record,
                                defaultShopIdInput = cleanShop,
                                greenToastMessage = if (isArabic) {
                                    "تم إرسال طلب الانضمام إلى قائمة الانتظار بنجاح"
                                } else {
                                    "Demande envoyée dans la liste d'attente avec succès"
                                }
                            )
                        }
                    },
                    onFailure = { err ->
                        showBanner(
                            err.localizedMessage ?: if (isArabic) {
                                "تعذر إرسال طلب الانضمام"
                            } else {
                                "Impossible d'envoyer la demande d'accès"
                            }
                        )
                    }
                )
            } finally {
                _uiState.update { it.copy(isSubmittingAccessRequest = false) }
            }
        }
    }

    fun resolveAccessRequest(
        targetUid: String,
        decision: String,
        assignedRole: String = "agent",
        reason: String = ""
    ) {
        val isArabic = _uiState.value.language == AppLanguage.AR
        if (isVerifiedAgentLocked()) {
            val strings = if (_uiState.value.language == AppLanguage.FR) FrenchStrings else ArabicStrings
            showBanner(strings.ownerOnlyActionNotice)
            return
        }
        if (_uiState.value.isResolvingAccessRequest) return
        _uiState.update { it.copy(isResolvingAccessRequest = true) }
        viewModelScope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    repository.resolveAccessRequest(
                        targetUid = targetUid,
                        decision = decision,
                        assignedRole = assignedRole,
                        reason = reason
                    )
                }
                res.fold(
                    onSuccess = {
                        _uiState.update {
                            val approved = decision.equals(AccessRequestStatus.APPROVED, ignoreCase = true)
                            it.copy(
                                greenToastMessage = when {
                                    approved && isArabic -> "تمت الموافقة وتفعيل الصلاحية ($assignedRole)"
                                    approved -> "Demande approuvée · Rôle $assignedRole activé"
                                    isArabic -> "تم رفض الطلب وتسجيل السبب"
                                    else -> "Demande refusée et enregistrée"
                                }
                            )
                        }
                    },
                    onFailure = { err ->
                        showBanner(
                            err.localizedMessage ?: if (isArabic) {
                                "تعذر تحديث حالة الطلب"
                            } else {
                                "Impossible de traiter la demande"
                            }
                        )
                    }
                )
            } finally {
                _uiState.update { it.copy(isResolvingAccessRequest = false) }
            }
        }
    }

    fun assignUserRoleByUid(targetUid: String, role: String) {
        val isArabic = _uiState.value.language == AppLanguage.AR
        if (isVerifiedAgentLocked()) {
            val strings = if (_uiState.value.language == AppLanguage.FR) FrenchStrings else ArabicStrings
            showBanner(strings.ownerOnlyActionNotice)
            return
        }
        val cleanUid = targetUid.trim()
        if (cleanUid.isBlank()) {
            showBanner(if (isArabic) "يرجى إدخال UID صالح" else "Veuillez saisir un UID valide")
            return
        }
        if (_uiState.value.isResolvingAccessRequest) return
        _uiState.update { it.copy(isResolvingAccessRequest = true) }
        viewModelScope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    repository.assignUserRoleDirect(cleanUid, role)
                }
                res.fold(
                    onSuccess = {
                        _uiState.update {
                            it.copy(
                                greenToastMessage = if (isArabic) {
                                    "تم منح الصلاحية ($role) للمستخدم بنجاح"
                                } else {
                                    "Accès accordé ($role) pour UID $cleanUid"
                                }
                            )
                        }
                    },
                    onFailure = { err ->
                        showBanner(
                            err.localizedMessage ?: if (isArabic) {
                                "فشل تعيين الصلاحية"
                            } else {
                                "Échec d'attribution du rôle"
                            }
                        )
                    }
                )
            } finally {
                _uiState.update { it.copy(isResolvingAccessRequest = false) }
            }
        }
    }

    private fun resolveCurrentActorUid(): String =
        runCatching { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid }
            .getOrNull()
            .orEmpty()
            .ifBlank { "local_agent" }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}

internal fun mergeFleetVehicles(
    local: List<FleetVehicleEntity>,
    remote: List<FleetVehicleEntity>
): List<FleetVehicleEntity> {
    if (remote.isEmpty()) return local
    val merged = LinkedHashMap<String, FleetVehicleEntity>()
    local.forEach { v ->
        val key = v.remoteId.ifBlank { "local_${v.id}" }
        merged[key] = v
    }
    remote.forEach { r ->
        val key = r.remoteId.ifBlank { "remote_${r.name}_${r.plateNumber}" }
        val existing = merged[key]
        if (existing == null) {
            merged[key] = r
        } else if (existing.isSynced || r.updatedAt > existing.updatedAt) {
            merged[key] = existing.copy(
                driverUid = r.driverUid.ifBlank { existing.driverUid },
                driverName = r.driverName.ifBlank { existing.driverName },
                status = r.status,
                lastLat = r.lastLat,
                lastLng = r.lastLng,
                speedKmh = r.speedKmh,
                lastUpdatedMillis = maxOf(existing.lastUpdatedMillis, r.lastUpdatedMillis),
                updatedAt = maxOf(existing.updatedAt, r.updatedAt)
            )
        }
    }
    return merged.values.sortedBy {
        when (it.status) {
            com.example.data.local.FleetVehicleStatus.ON_TRIP -> 0
            com.example.data.local.FleetVehicleStatus.IDLE -> 1
            else -> 2
        }
    }
}

internal fun mergeFleetTrips(
    local: List<FleetTripEntity>,
    remote: List<FleetTripEntity>
): List<FleetTripEntity> {
    if (remote.isEmpty()) return local
    val merged = LinkedHashMap<String, FleetTripEntity>()
    local.forEach { t ->
        val key = t.remoteId.ifBlank { "local_${t.id}" }
        merged[key] = t
    }
    remote.forEach { r ->
        val key = r.remoteId.ifBlank { "remote_${r.userId}_${r.startMillis}" }
        val existing = merged[key]
        if (existing == null) {
            merged[key] = r
        } else if (existing.isSynced || r.updatedAt > existing.updatedAt) {
            merged[key] = existing.copy(
                status = r.status,
                endMillis = r.endMillis ?: existing.endMillis,
                totalDistanceKm = maxOf(existing.totalDistanceKm, r.totalDistanceKm),
                routePointCount = maxOf(existing.routePointCount, r.routePointCount),
                visitCount = maxOf(existing.visitCount, r.visitCount),
                lastLat = if (r.lastLat != 0.0) r.lastLat else existing.lastLat,
                lastLng = if (r.lastLng != 0.0) r.lastLng else existing.lastLng,
                updatedAt = maxOf(existing.updatedAt, r.updatedAt)
            )
        }
    }
    return merged.values.sortedByDescending { it.startMillis }
}

internal fun mergeChatRecords(
    remote: List<ChatMessageRecord>,
    local: List<ChatEntity>
): List<ChatMessageRecord> {
    if (remote.isEmpty()) {
        return local.sortedBy { it.createdAt }.map {
            ChatMessageRecord(
                id = it.remoteId.ifBlank { "local_${it.id}" },
                senderRole = it.senderRole,
                senderName = it.senderName,
                text = it.text,
                createdAtMillis = it.createdAt,
                isPendingSync = !it.isSynced
            )
        }
    }
    val merged = LinkedHashMap<String, ChatMessageRecord>()
    remote.forEach { record ->
        merged[record.id] = record.copy(isPendingSync = false)
    }
    local.filter { !it.isSynced }.forEach { pending ->
        val key = pending.remoteId.ifBlank { "local_${pending.id}" }
        if (!merged.containsKey(key)) {
            merged[key] = ChatMessageRecord(
                id = key,
                senderRole = pending.senderRole,
                senderName = pending.senderName,
                text = pending.text,
                createdAtMillis = pending.createdAt,
                isPendingSync = true
            )
        }
    }
    return merged.values.sortedBy { it.createdAtMillis }
}
