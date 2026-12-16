package com.example.data.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.core.AppErrorLogger
import com.example.core.CrashReporter
import com.example.core.KasaPreferences
import com.example.data.OperationType
import com.example.data.firebase.KasaFirebaseService
import com.example.data.handleFirestoreError
import com.example.data.local.CashReconciliationEntity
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
import com.example.data.local.InstallmentScheduleStatus
import com.example.data.local.KasaDatabase
import com.example.data.local.PaymentChannel
import com.example.data.local.PaymentEntity
import com.example.data.local.ProductCategory
import com.example.data.local.ProductEntity
import com.example.data.local.ReminderChannelMode
import com.example.data.local.ReminderDispatchStatus
import com.example.data.local.ReminderTriggerType
import com.example.data.local.SaleEntity
import com.example.data.local.SaleType
import com.example.data.local.StockMovementEntity
import com.example.data.local.SupplierDebtEntity
import com.example.data.local.SupplierDebtStatus
import com.example.data.local.SyncStatus
import com.example.data.local.TransactionEntity
import com.example.data.local.TransactionType
import com.example.data.local.VisitOutcome
import com.example.data.local.WorkShiftEntity
import com.example.domain.InstallmentEngine
import com.example.utils.ResilienceUtils
import com.example.utils.TimeUtils
import com.google.firebase.FirebaseApp
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.UUID

private const val TAG = "FirebaseSyncManager"

enum class ConflictOutcome {
    INSERT_REMOTE,
    UPDATE_FROM_CLOUD,
    KEEP_LOCAL
}

object SyncConflictResolver {
    fun resolveMutableConflict(
        localIsSynced: Boolean?,
        localUpdatedAtMillis: Long,
        remoteUpdatedAtMillis: Long
    ): ConflictOutcome {
        if (localIsSynced == null) return ConflictOutcome.INSERT_REMOTE
        if (!localIsSynced) return ConflictOutcome.KEEP_LOCAL
        return if (remoteUpdatedAtMillis > localUpdatedAtMillis) {
            ConflictOutcome.UPDATE_FROM_CLOUD
        } else {
            ConflictOutcome.KEEP_LOCAL
        }
    }

    fun resolveSaleConflict(
        local: SaleEntity?,
        remoteUpdatedAtMillis: Long,
        remotePaidAmount: Double,
        remoteIsCancelled: Boolean
    ): ConflictOutcome {
        if (local == null) return ConflictOutcome.INSERT_REMOTE
        if (!local.isSynced) return ConflictOutcome.KEEP_LOCAL
        if (remoteIsCancelled && !local.isCancelled) return ConflictOutcome.UPDATE_FROM_CLOUD
        if (remotePaidAmount + 0.001 < local.paidAmount) return ConflictOutcome.KEEP_LOCAL
        if (remotePaidAmount > local.paidAmount + 0.001) return ConflictOutcome.UPDATE_FROM_CLOUD
        return if (remoteUpdatedAtMillis > local.createdAt) {
            ConflictOutcome.UPDATE_FROM_CLOUD
        } else {
            ConflictOutcome.KEEP_LOCAL
        }
    }
}

data class SyncReport(
    val syncedCustomers: Int,
    val syncedProducts: Int,
    val syncedSales: Int,
    val syncedPayments: Int,
    val syncedExpenses: Int,
    val syncedChatMessages: Int = 0,
    val syncedWorkShifts: Int = 0,
    val syncedReconciliations: Int = 0,
    val syncedCurrencyExchanges: Int = 0,
    val syncedStockMovements: Int = 0,
    val syncedSupplierDebts: Int = 0,
    val syncedVehicles: Int = 0,
    val syncedFleetTrips: Int = 0,
    val syncedRoutePoints: Int = 0,
    val syncedCustomerVisits: Int = 0,
    val syncedInstallmentSchedules: Int = 0,
    val syncedInstallmentReminders: Int = 0,
    val pulledRemoteRecords: Int = 0,
    val failedTables: Map<String, String> = emptyMap(),
    val syncedAtMillis: Long = System.currentTimeMillis()
) {
    val totalSynced: Int
        get() = syncedCustomers + syncedProducts + syncedSales + syncedPayments + syncedExpenses +
            syncedChatMessages + syncedWorkShifts + syncedReconciliations +
            syncedCurrencyExchanges + syncedStockMovements + syncedSupplierDebts +
            syncedVehicles + syncedFleetTrips + syncedRoutePoints + syncedCustomerVisits +
            syncedInstallmentSchedules + syncedInstallmentReminders +
            pulledRemoteRecords
}

/**
 * Client record for cash vault drops.
 * Zero plaintext OTP or secret hash is stored in documents.
 */
data class CashDropRecord(
    val id: String,
    val amount: Double,
    val currency: String,
    val status: String, // pending, confirmed, locked, expired
    val agentName: String = "",
    val note: String = "",
    val attempts: Int = 0,
    val createdAtMillis: Long = 0L,
    val confirmedAtMillis: Long? = null,
    val expiresAtMillis: Long? = null
)

data class CashDropCreationResult(
    val dropId: String,
    val plainOtp: String,
    val expiresAt: String
)

data class ChatMessageRecord(
    val id: String,
    val senderRole: String, // OWNER or AGENT
    val senderName: String,
    val text: String,
    val createdAtMillis: Long,
    val isPendingSync: Boolean = false
)

object AccessRequestStatus {
    const val PENDING = "PENDING"
    const val APPROVED = "APPROVED"
    const val REJECTED = "REJECTED"
}

data class AccessRequestRecord(
    val uid: String,
    val email: String = "",
    val shopId: String = "",
    val fullName: String = "",
    val phone: String = "",
    val requestedRole: String = "agent",
    val assignedRole: String = "",
    val note: String = "",
    val status: String = AccessRequestStatus.PENDING,
    val rejectionReason: String = "",
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
    val resolvedAtMillis: Long = 0L
)

class FirebaseSyncManager(
    private val context: Context,
    private val localDb: KasaDatabase
) {
    companion object {
        private val syncMutex = Mutex()
    }

    private fun getAuthOrNull(): FirebaseAuth? = KasaFirebaseService.getAuthOrNull(context)

    private fun getFirestoreOrNull(): FirebaseFirestore? = KasaFirebaseService.getFirestoreOrNull(context)

    private fun getFunctionsOrNull(): FirebaseFunctions? = runCatching {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        if (FirebaseApp.getApps(context).isEmpty()) return@runCatching null
        FirebaseFunctions.getInstance()
    }.onFailure { err ->
        CrashReporter.logBreadcrumb(TAG, "FirebaseFunctions unavailable: ${err.message}")
    }.getOrNull()

    fun isOnline(): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return@runCatching false
        val network = cm.activeNetwork ?: return@runCatching false
        val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(false)

    fun isFirebaseAvailable(): Boolean = getAuthOrNull() != null && getFirestoreOrNull() != null

    fun isCloudSignedIn(): Boolean = runCatching { getAuthOrNull()?.currentUser != null }.getOrDefault(false)

    suspend fun <T> withSyncRetry(
        maxRetries: Int = 3,
        initialDelayMs: Long = 250L,
        maxDelayMs: Long = 2000L,
        block: suspend () -> T
    ): T = ResilienceUtils.withExponentialBackoffAndJitter(
        maxRetries = maxRetries,
        initialDelayMs = initialDelayMs,
        maxDelayMs = maxDelayMs,
        shouldRetry = { t ->
            t !is CancellationException && (
                t is java.io.IOException ||
                (t is FirebaseFirestoreException && (
                    t.code == FirebaseFirestoreException.Code.UNAVAILABLE ||
                    t.code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED
                )) ||
                t.message?.contains("UNAVAILABLE", ignoreCase = true) == true ||
                t.message?.contains("network", ignoreCase = true) == true ||
                t.message?.contains("timeout", ignoreCase = true) == true
            )
        }
    ) {
        block()
    }

    suspend fun getActiveShopId(): String? = try {
        val user = getAuthOrNull()?.currentUser ?: return null
        val token = user.getIdToken(false).await()
        var shopId = token.claims["shopId"] as? String
        if (shopId.isNullOrBlank() && isOnline()) {
            val freshToken = user.getIdToken(true).await()
            shopId = freshToken.claims["shopId"] as? String
        }
        shopId
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        CrashReporter.logBreadcrumb(TAG, "getActiveShopId skipped: ${e.message}")
        null
    }

    private fun mapFunctionsError(e: Throwable): String {
        if (e is FirebaseFunctionsException) {
            return when (e.code) {
                FirebaseFunctionsException.Code.INVALID_ARGUMENT -> "Code OTP incorrect. Veuillez réessayer."
                FirebaseFunctionsException.Code.RESOURCE_EXHAUSTED -> "Dépôt verrouillé : 5 tentatives échouées."
                FirebaseFunctionsException.Code.DEADLINE_EXCEEDED -> "Le code OTP a expiré (validité 5 minutes dépassée)."
                FirebaseFunctionsException.Code.PERMISSION_DENIED -> "Accès refusé : Seul le propriétaire peut confirmer un versement d'un agent tiers."
                FirebaseFunctionsException.Code.FAILED_PRECONDITION -> e.message ?: "Le versement n'est plus en attente."
                FirebaseFunctionsException.Code.NOT_FOUND -> "Versement introuvable."
                FirebaseFunctionsException.Code.UNAVAILABLE -> "Service de fonctions indisponible ou hors-ligne."
                else -> e.message ?: "Une erreur est survenue lors de l'opération."
            }
        }
        return e.localizedMessage ?: "Erreur de communication avec le serveur."
    }

    fun observeCashDrops(): Flow<List<CashDropRecord>> = callbackFlow {
        var registration: ListenerRegistration? = null
        try {
            val user = getAuthOrNull()?.currentUser
            val db = if (user != null) getFirestoreOrNull() else null
            val shopId = getActiveShopId()
            if (user == null || db == null || shopId == null) {
                trySend(emptyList())
                close()
                return@callbackFlow
            }

            val path = "shops/$shopId/cash_drops"
            registration = db.collection("shops").document(shopId)
                .collection("cash_drops")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        handleFirestoreError(error, OperationType.LIST, path)
                        trySend(emptyList())
                        return@addSnapshotListener
                    }
                    val list = snapshot?.documents?.mapNotNull { doc ->
                        runCatching {
                            val amount = (doc.get("amount") as? Number)?.toDouble() ?: return@runCatching null
                            val currency = (doc.get("currency") as? String) ?: "USD"
                            val status = (doc.get("status") as? String) ?: "pending"
                            val agentName = (doc.get("agentName") as? String) ?: "Agent"
                            val note = (doc.get("note") as? String) ?: ""
                            val attempts = (doc.get("attempts") as? Number)?.toInt() ?: 0
                            val createdAt = (doc.get("createdAt") as? Timestamp)?.toDate()?.time
                                ?: System.currentTimeMillis()
                            val confirmedAt = (doc.get("confirmedAt") as? Timestamp)?.toDate()?.time
                            val expiresAt = (doc.get("expiresAt") as? Timestamp)?.toDate()?.time

                            CashDropRecord(
                                id = doc.id,
                                amount = amount,
                                currency = currency,
                                status = status,
                                agentName = agentName,
                                note = note,
                                attempts = attempts,
                                createdAtMillis = createdAt,
                                confirmedAtMillis = confirmedAt,
                                expiresAtMillis = expiresAt
                            )
                        }.getOrNull()
                    } ?: emptyList()
                    trySend(list)
                }
        } catch (t: Throwable) {
            CrashReporter.logBreadcrumb(TAG, "observeCashDrops running in local-only mode: ${t.message}")
            trySend(emptyList())
            close()
        }
        awaitClose {
            runCatching { registration?.remove() }
        }
    }

    suspend fun createCashDrop(
        amount: Double,
        currency: String,
        agentName: String,
        note: String
    ): Result<CashDropCreationResult> = withContext(Dispatchers.IO) {
        if (!isOnline()) return@withContext Result.failure(IllegalStateException("Appareil hors ligne. Connexion requise pour créer un versement."))
        val user = getAuthOrNull()?.currentUser
            ?: return@withContext Result.failure(IllegalStateException("Connexion Google requise."))
        val functions = getFunctionsOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Cloud Functions indisponible."))
        val shopId = getActiveShopId()
            ?: return@withContext Result.failure(IllegalStateException("Boutique non assignée. En attente de validation du propriétaire."))

        try {
            val callable = functions.getHttpsCallable("createCashDrop")
            val data = hashMapOf(
                "amount" to amount,
                "currency" to currency,
                "note" to note.trim().take(200)
            )
            val result = callable.call(data).await()
            val dataMap = result.getData() as? Map<*, *>
                ?: return@withContext Result.failure(IllegalStateException("Réponse serveur inattendue."))

            val dropId = (dataMap["dropId"] as? String) ?: ""
            val plainOtp = (dataMap["plainOtp"] as? String) ?: ""
            val expiresAt = (dataMap["expiresAt"] as? String) ?: ""

            Result.success(CashDropCreationResult(dropId, plainOtp, expiresAt))
        } catch (e: Exception) {
            val friendlyMsg = mapFunctionsError(e)
            CrashReporter.logBreadcrumb(TAG, "createCashDrop error: $friendlyMsg")
            Result.failure(Exception(friendlyMsg, e))
        }
    }

    suspend fun confirmCashDropWithOtp(dropId: String, enteredOtp: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (!isOnline()) return@withContext Result.failure(IllegalStateException("Appareil hors ligne. Connexion requise pour valider le versement."))
            val user = getAuthOrNull()?.currentUser
                ?: return@withContext Result.failure(IllegalStateException("Connexion Google requise."))
            val functions = getFunctionsOrNull()
                ?: return@withContext Result.failure(IllegalStateException("Cloud Functions indisponible."))
            val shopId = getActiveShopId()
                ?: return@withContext Result.failure(IllegalStateException("Boutique non assignée. En attente de validation."))

            try {
                val callable = functions.getHttpsCallable("confirmCashDrop")
                val data = hashMapOf(
                    "dropId" to dropId,
                    "enteredOtp" to enteredOtp.trim()
                )
                callable.call(data).await()
                Result.success(Unit)
            } catch (e: Exception) {
                val friendlyMsg = mapFunctionsError(e)
                CrashReporter.logBreadcrumb(TAG, "confirmCashDrop error: $friendlyMsg")
                Result.failure(Exception(friendlyMsg, e))
            }
        }

    fun observeChatMessages(): Flow<List<ChatMessageRecord>> = callbackFlow {
        var registration: ListenerRegistration? = null
        try {
            val user = getAuthOrNull()?.currentUser
            val db = if (user != null) getFirestoreOrNull() else null
            val shopId = getActiveShopId()
            if (user == null || db == null || shopId == null) {
                trySend(emptyList())
                close()
                return@callbackFlow
            }

            val path = "shops/$shopId/chat_messages"
            registration = db.collection("shops").document(shopId)
                .collection("chat_messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        handleFirestoreError(error, OperationType.LIST, path)
                        trySend(emptyList())
                        return@addSnapshotListener
                    }
                    val list = snapshot?.documents?.mapNotNull { doc ->
                        runCatching {
                            val role = (doc.get("senderRole") as? String) ?: "AGENT"
                            val name = (doc.get("senderName") as? String) ?: role
                            val text = (doc.get("text") as? String) ?: return@runCatching null
                            val createdAt = (doc.get("createdAt") as? Timestamp)?.toDate()?.time
                                ?: System.currentTimeMillis()
                            ChatMessageRecord(
                                id = doc.id,
                                senderRole = role,
                                senderName = name,
                                text = text,
                                createdAtMillis = createdAt,
                                isPendingSync = false
                            )
                        }.getOrNull()
                    } ?: emptyList()
                    trySend(list)
                }
        } catch (t: Throwable) {
            CrashReporter.logBreadcrumb(TAG, "observeChatMessages: ${t.message}")
            trySend(emptyList())
            close()
        }
        awaitClose {
            runCatching { registration?.remove() }
        }
    }

    suspend fun sendChatMessage(
        senderRole: String,
        senderName: String,
        text: String
    ): Result<Unit> = sendChatMessageWithId(
        docId = "msg_${System.currentTimeMillis()}_${UUID.randomUUID().toString().replace("-", "").take(8)}",
        senderName = senderName,
        text = text
    )

    suspend fun sendChatMessageWithId(
        docId: String,
        senderName: String,
        text: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isOnline()) return@withContext Result.failure(IllegalStateException("Mode hors-ligne · Enregistré localement"))
        val user = getAuthOrNull()?.currentUser
            ?: return@withContext Result.failure(IllegalStateException("Non connecté à Google"))
        val db = getFirestoreOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Cloud indisponible"))
        val shopId = getActiveShopId()
            ?: return@withContext Result.failure(IllegalStateException("Boutique non assignée"))

        val safeDocId = docId.ifBlank {
            "msg_${System.currentTimeMillis()}_${UUID.randomUUID().toString().replace("-", "").take(8)}"
        }
        val path = "shops/$shopId/chat_messages/$safeDocId"
        try {
            val cleanText = text.trim()
            require(cleanText.isNotEmpty()) { "Message vide" }
            val claims = KasaFirebaseService.resolveShopClaims(context, forceRefresh = false)
            if (claims == null || claims.shopId != shopId) {
                return@withContext Result.failure(IllegalStateException("Session boutique non vérifiée"))
            }
            val resolvedRole = when (claims.role) {
                "owner" -> "OWNER"
                "agent" -> "AGENT"
                else -> return@withContext Result.failure(IllegalStateException("Rôle boutique manquant ou non autorisé"))
            }
            val docRef = db.collection("shops").document(shopId)
                .collection("chat_messages").document(safeDocId)
            withSyncRetry {
                if (!docRef.get().await().exists()) {
                    docRef.set(
                        mapOf(
                            "senderId" to user.uid,
                            "senderRole" to resolvedRole,
                            "senderName" to senderName.trim().ifBlank { resolvedRole }.take(80),
                            "text" to cleanText.take(1000),
                            "remoteId" to safeDocId,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun syncPendingData(): Result<SyncReport> = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            if (!isOnline()) {
                return@withContext Result.failure(IllegalStateException("Appareil hors ligne — mode Local-only actif (Room)."))
            }
            if (!isFirebaseAvailable()) {
                return@withContext Result.failure(IllegalStateException("Firebase indisponible — fonctionnement en mode Local-only."))
            }
            val user = getAuthOrNull()?.currentUser
                ?: return@withContext Result.failure(IllegalStateException("Non authentifié"))
            val db = getFirestoreOrNull()
                ?: return@withContext Result.failure(IllegalStateException("Firebase indisponible — fonctionnement en mode Local-only."))
            val shopId = getActiveShopId()
                ?: return@withContext Result.failure(IllegalStateException("Boutique non assignée. En attente d'approbation."))

            val failedTablesMap = mutableMapOf<String, String>()
            var currentPath = "shops/$shopId"

            val shopDoc = db.collection("shops").document(shopId)
            val claims = runCatching { KasaFirebaseService.resolveShopClaims(context, forceRefresh = false) }.getOrNull()
            val roleClaim = claims?.role ?: "owner"
            val isOwner = roleClaim == "owner"
            val isAgent = roleClaim == "agent"

            var syncedCustomersCount = 0
            try {
                val unsyncedCustomers = localDb.customerDao().getUnsynced()
                for (c in unsyncedCustomers) {
                    val docId = c.remoteId.ifBlank { "cust_${c.id}" }
                    val docRef = shopDoc.collection("customers").document(docId)
                    currentPath = docRef.path
                    withSyncRetry {
                        val exists = docRef.get().await().exists()
                        if (exists) {
                            docRef.update(
                                mapOf(
                                    "name" to c.name.take(120),
                                    "phone" to c.phone.take(40),
                                    "address" to c.address.take(200),
                                    "zone" to c.zone.take(80),
                                    "notes" to c.notes.take(400),
                                    "gpsLat" to c.gpsLat,
                                    "gpsLng" to c.gpsLng,
                                    "source" to c.source.take(50),
                                    "status" to c.status.take(30),
                                    "loyaltyPoints" to c.loyaltyPoints,
                                    "remoteId" to docId,
                                    "updatedAtMillis" to c.updatedAt,
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            ).await()
                        } else {
                            docRef.set(
                                mapOf(
                                    "userId" to user.uid,
                                    "localId" to c.id,
                                    "remoteId" to docId,
                                    "name" to c.name.take(120),
                                    "phone" to c.phone.take(40),
                                    "address" to c.address.take(200),
                                    "zone" to c.zone.take(80),
                                    "notes" to c.notes.take(400),
                                    "gpsLat" to c.gpsLat,
                                    "gpsLng" to c.gpsLng,
                                    "source" to c.source.take(50),
                                    "status" to c.status.take(30),
                                    "loyaltyPoints" to c.loyaltyPoints,
                                    "updatedAtMillis" to c.updatedAt,
                                    "createdAt" to FieldValue.serverTimestamp(),
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            ).await()
                        }
                    }
                    localDb.customerDao().markSyncedWithRemoteId(c.id, docId)
                    syncedCustomersCount++
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.WRITE, currentPath)
                AppErrorLogger.logNonFatal(TAG, "Sync failed for customers", e)
                failedTablesMap["customers"] = e.localizedMessage ?: e.message ?: "Unknown error"
            }

            var syncedProductsCount = 0
            if (!isAgent) {
                try {
                    val unsyncedProducts = localDb.productDao().getUnsynced()
                    for (p in unsyncedProducts) {
                        val safeCategory = if (p.category in ProductCategory.ALL) p.category else ProductCategory.CUISINE
                        val docId = p.remoteId.ifBlank { "prod_${p.id}" }
                        val docRef = shopDoc.collection("products").document(docId)
                        currentPath = docRef.path
                        val exists = docRef.get().await().exists()
                        if (exists) {
                            docRef.update(
                                mapOf(
                                    "name" to p.name.take(120),
                                    "sku" to p.sku.take(60),
                                    "category" to safeCategory,
                                    "costUsd" to p.costUsd,
                                    "costCdf" to p.costCdf,
                                    "priceUsd" to p.priceUsd,
                                    "priceCdf" to p.priceCdf,
                                    "installmentPriceUsd" to p.installmentPriceUsd,
                                    "installmentPriceCdf" to p.installmentPriceCdf,
                                    "minStockThreshold" to p.minStockThreshold,
                                    "stockQuantity" to p.stockQuantity,
                                    "videoUrl" to p.videoUrl.take(500),
                                    "remoteId" to docId,
                                    "updatedAtMillis" to p.updatedAt,
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            ).await()
                        } else {
                            docRef.set(
                                mapOf(
                                    "userId" to user.uid,
                                    "localId" to p.id,
                                    "remoteId" to docId,
                                    "name" to p.name.take(120),
                                    "sku" to p.sku.take(60),
                                    "category" to safeCategory,
                                    "costUsd" to p.costUsd,
                                    "costCdf" to p.costCdf,
                                    "priceUsd" to p.priceUsd,
                                    "priceCdf" to p.priceCdf,
                                    "installmentPriceUsd" to p.installmentPriceUsd,
                                    "installmentPriceCdf" to p.installmentPriceCdf,
                                    "minStockThreshold" to p.minStockThreshold,
                                    "stockQuantity" to p.stockQuantity,
                                    "videoUrl" to p.videoUrl.take(500),
                                    "updatedAtMillis" to p.updatedAt,
                                    "createdAt" to FieldValue.serverTimestamp(),
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            ).await()
                        }
                        localDb.productDao().markSyncedWithRemoteId(p.id, docId)
                        syncedProductsCount++
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    handleFirestoreError(e, OperationType.WRITE, currentPath)
                    AppErrorLogger.logNonFatal(TAG, "Sync failed for products", e)
                    failedTablesMap["products"] = e.localizedMessage ?: e.message ?: "Unknown error"
                }
            }

            var syncedSalesCount = 0
            try {
                val unsyncedSales = localDb.saleDao().getUnsynced()
                for (s in unsyncedSales) {
                    val docId = s.remoteId.ifBlank { "sale_${s.id}" }
                    val docRef = shopDoc.collection("sales").document(docId)
                    currentPath = docRef.path
                    val exists = docRef.get().await().exists()
                    if (exists) {
                        val updatePayload = mutableMapOf<String, Any>(
                            "paidAmount" to s.paidAmount,
                            "remainingAmount" to s.remainingAmount,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                        if (isOwner) {
                            updatePayload["isCancelled"] = s.isCancelled
                            updatePayload["cancellationReason"] = s.cancellationReason.take(300)
                            updatePayload["cancelledAt"] = s.cancelledAt
                        }
                        docRef.update(updatePayload).await()
                    } else {
                        docRef.set(
                            mapOf(
                                "userId" to user.uid,
                                "localId" to s.id,
                                "remoteId" to docId,
                                "amount" to s.totalPrice,
                                "currency" to if (s.currency in listOf("USD", "CDF")) s.currency else "USD",
                                "customerId" to s.customerId,
                                "productId" to s.productId,
                                "customerName" to s.customerName.take(120),
                                "productName" to s.productName.take(120),
                                "customerSource" to s.customerSource.take(50),
                                "type" to s.type,
                                "quantity" to s.quantity,
                                "totalPrice" to s.totalPrice,
                                "profitAmount" to s.profitAmount,
                                "paidAmount" to s.paidAmount,
                                "remainingAmount" to s.remainingAmount,
                                "dueDate" to s.dueDate,
                                "signaturePath" to s.signaturePath.take(300),
                                "isGiveawayEntry" to s.isGiveawayEntry,
                                "installmentCount" to s.installmentCount,
                                "isCancelled" to s.isCancelled,
                                "cancellationReason" to s.cancellationReason.take(300),
                                "cancelledAt" to s.cancelledAt,
                                "dayKey" to s.dayKey,
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    }
                    localDb.saleDao().markSyncedWithRemoteId(s.id, docId)
                    syncedSalesCount++
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.WRITE, currentPath)
                AppErrorLogger.logNonFatal(TAG, "Sync failed for sales", e)
                failedTablesMap["sales"] = e.localizedMessage ?: e.message ?: "Unknown error"
            }

            var syncedPaymentsCount = 0
            try {
                val unsyncedPayments = localDb.paymentDao().getUnsynced()
                for (pay in unsyncedPayments) {
                    val docId = pay.remoteId.ifBlank { "inst_${pay.id}" }
                    val docRef = shopDoc.collection("installments").document(docId)
                    currentPath = docRef.path
                    if (!docRef.get().await().exists()) {
                        docRef.set(
                            mapOf(
                                "userId" to user.uid,
                                "localId" to pay.id,
                                "remoteId" to docId,
                                "saleId" to pay.saleId,
                                "customerName" to pay.customerName.take(120),
                                "amount" to pay.amount,
                                "discountApplied" to pay.discountApplied,
                                "currency" to if (pay.currency in listOf("USD", "CDF")) pay.currency else "USD",
                                "paymentDate" to pay.paymentDate,
                                "dayKey" to pay.dayKey,
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    }
                    localDb.paymentDao().markSyncedWithRemoteId(pay.id, docId)
                    syncedPaymentsCount++
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.WRITE, currentPath)
                AppErrorLogger.logNonFatal(TAG, "Sync failed for payments", e)
                failedTablesMap["payments"] = e.localizedMessage ?: e.message ?: "Unknown error"
            }

            var syncedExpensesCount = 0
            try {
                val unsyncedExpenses = localDb.expenseDao().getUnsynced()
                for (exp in unsyncedExpenses) {
                    val docId = exp.remoteId.ifBlank { "exp_${exp.id}" }
                    val docRef = shopDoc.collection("expenses").document(docId)
                    currentPath = docRef.path
                    if (!docRef.get().await().exists()) {
                        docRef.set(
                            mapOf(
                                "userId" to user.uid,
                                "localId" to exp.id,
                                "remoteId" to docId,
                                "title" to exp.title.take(200),
                                "amount" to exp.amount,
                                "currency" to if (exp.currency in listOf("USD", "CDF")) exp.currency else "USD",
                                "category" to exp.category.take(50),
                                "responsibleName" to exp.responsibleName.take(100),
                                "note" to exp.note.take(300),
                                "receiptUri" to exp.receiptUri.take(300),
                                "dayKey" to exp.dayKey,
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    }
                    localDb.expenseDao().markSyncedWithRemoteId(exp.id, docId)
                    syncedExpensesCount++
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.WRITE, currentPath)
                AppErrorLogger.logNonFatal(TAG, "Sync failed for expenses", e)
                failedTablesMap["expenses"] = e.localizedMessage ?: e.message ?: "Unknown error"
            }

            val expectedRole = when (roleClaim) {
                "owner" -> "OWNER"
                "agent" -> "AGENT"
                else -> null
            }
            var syncedChatsCount = 0
            try {
                if (expectedRole != null) {
                    val unsyncedChats = localDb.chatDao().getUnsynced()
                    for (msg in unsyncedChats) {
                        val docId = msg.remoteId.ifBlank { "chat_${msg.id}" }
                        val docRef = shopDoc.collection("chat_messages").document(docId)
                        currentPath = docRef.path
                        if (!docRef.get().await().exists()) {
                            docRef.set(
                                mapOf(
                                    "senderId" to user.uid,
                                    "senderRole" to expectedRole,
                                    "senderName" to msg.senderName.trim().ifBlank { expectedRole }.take(80),
                                    "text" to msg.text.take(1000),
                                    "remoteId" to docId,
                                    "createdAt" to FieldValue.serverTimestamp(),
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            ).await()
                        }
                        localDb.chatDao().markSyncedWithRemoteId(msg.id, docId)
                        syncedChatsCount++
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.WRITE, currentPath)
                AppErrorLogger.logNonFatal(TAG, "Sync failed for chat_messages", e)
                failedTablesMap["chat_messages"] = e.localizedMessage ?: e.message ?: "Unknown error"
            }

            var syncedShiftsCount = 0
            try {
                val unsyncedShifts = localDb.workShiftDao().getUnsynced()
                for (shift in unsyncedShifts) {
                    val docId = shift.remoteId.ifBlank { "shift_${shift.id}" }
                    val docRef = shopDoc.collection("work_shifts").document(docId)
                    currentPath = docRef.path
                    docRef.set(
                        mapOf(
                            "userId" to user.uid,
                            "localId" to shift.id,
                            "remoteId" to docId,
                            "dateKey" to shift.dateKey,
                            "userName" to shift.userName.take(100),
                            "role" to shift.role.take(40),
                            "zone" to shift.zone.take(80),
                            "checkInMillis" to shift.checkInMillis,
                            "checkOutMillis" to (shift.checkOutMillis ?: 0L),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                    localDb.workShiftDao().markSyncedWithRemoteId(shift.id, docId)
                    syncedShiftsCount++
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                failedTablesMap["work_shifts"] = e.localizedMessage ?: e.message ?: "Error"
            }

            var syncedReconsCount = 0
            try {
                val unsyncedRecons = localDb.cashReconciliationDao().getUnsynced()
                for (rec in unsyncedRecons) {
                    val docId = rec.remoteId.ifBlank { "recon_${rec.id}" }
                    val docRef = shopDoc.collection("cash_reconciliations").document(docId)
                    currentPath = docRef.path
                    if (!docRef.get().await().exists()) {
                        docRef.set(
                            mapOf(
                                "userId" to user.uid,
                                "localId" to rec.id,
                                "remoteId" to docId,
                                "dateKey" to rec.dateKey,
                                "userName" to rec.userName.take(100),
                                "expectedUsd" to rec.expectedUsd,
                                "actualUsd" to rec.actualUsd,
                                "expectedCdf" to rec.expectedCdf,
                                "actualCdf" to rec.actualCdf,
                                "differenceUsd" to rec.differenceUsd,
                                "differenceCdf" to rec.differenceCdf,
                                "status" to rec.status,
                                "note" to rec.note.take(300),
                                "isLocked" to rec.isLocked,
                                "createdAtMillis" to rec.createdAt,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    }
                    localDb.cashReconciliationDao().markSyncedWithRemoteId(rec.id, docId)
                    syncedReconsCount++
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                failedTablesMap["cash_reconciliations"] = e.localizedMessage ?: e.message ?: "Error"
            }

            var syncedExchangesCount = 0
            try {
                val unsyncedExchanges = localDb.currencyExchangeDao().getUnsynced()
                for (fx in unsyncedExchanges) {
                    val docId = fx.remoteId.ifBlank { "fx_${fx.id}" }
                    val docRef = shopDoc.collection("currency_exchanges").document(docId)
                    currentPath = docRef.path
                    if (!docRef.get().await().exists()) {
                        docRef.set(
                            mapOf(
                                "userId" to user.uid,
                                "localId" to fx.id,
                                "remoteId" to docId,
                                "fromCurrency" to fx.fromCurrency,
                                "fromAmount" to fx.fromAmount,
                                "rate" to fx.rate,
                                "toCurrency" to fx.toCurrency,
                                "toAmount" to fx.toAmount,
                                "actorName" to fx.actorName.take(100),
                                "note" to fx.note.take(300),
                                "dayKey" to fx.dayKey,
                                "createdAtMillis" to fx.createdAt,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    }
                    localDb.currencyExchangeDao().markSyncedWithRemoteId(fx.id, docId)
                    syncedExchangesCount++
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                failedTablesMap["currency_exchanges"] = e.localizedMessage ?: e.message ?: "Error"
            }

            var syncedMovementsCount = 0
            try {
                val unsyncedMovements = localDb.stockMovementDao().getUnsynced()
                for (mv in unsyncedMovements) {
                    val docId = mv.remoteId.ifBlank { "sm_${mv.id}" }
                    val docRef = shopDoc.collection("stock_movements").document(docId)
                    currentPath = docRef.path
                    if (!docRef.get().await().exists()) {
                        docRef.set(
                            mapOf(
                                "userId" to user.uid,
                                "localId" to mv.id,
                                "remoteId" to docId,
                                "productId" to mv.productId,
                                "productName" to mv.productName.take(120),
                                "delta" to mv.delta,
                                "quantityBefore" to mv.quantityBefore,
                                "quantityAfter" to mv.quantityAfter,
                                "reason" to mv.reason,
                                "note" to mv.note.take(300),
                                "createdAtMillis" to mv.createdAt,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    }
                    localDb.stockMovementDao().markSyncedWithRemoteId(mv.id, docId)
                    syncedMovementsCount++
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                failedTablesMap["stock_movements"] = e.localizedMessage ?: e.message ?: "Error"
            }

            var syncedSupplierDebtsCount = 0
            if (isOwner) {
                try {
                    val unsyncedSupplierDebts = localDb.supplierDebtDao().getUnsynced()
                    for (sup in unsyncedSupplierDebts) {
                        val docId = sup.remoteId.ifBlank { "sup_${sup.id}" }
                        val docRef = shopDoc.collection("supplier_debts").document(docId)
                        currentPath = docRef.path
                        val payload = mapOf(
                            "userId" to user.uid,
                            "localId" to sup.id,
                            "remoteId" to docId,
                            "supplierName" to sup.supplierName.take(120),
                            "phone" to sup.phone.take(40),
                            "description" to sup.description.take(300),
                            "currency" to if (sup.currency in listOf("USD", "CDF")) sup.currency else "USD",
                            "totalAmount" to sup.totalAmount,
                            "paidAmount" to sup.paidAmount,
                            "remainingAmount" to sup.remainingAmount,
                            "dueDate" to sup.dueDate,
                            "status" to if (sup.status == SupplierDebtStatus.PAID) SupplierDebtStatus.PAID else SupplierDebtStatus.ACTIVE,
                            "updatedAtMillis" to sup.updatedAt,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                        if (docRef.get().await().exists()) {
                            docRef.update(payload).await()
                        } else {
                            docRef.set(payload + ("createdAt" to FieldValue.serverTimestamp())).await()
                        }
                        localDb.supplierDebtDao().markSyncedWithRemoteId(sup.id, docId)
                        syncedSupplierDebtsCount++
                    }
                } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    failedTablesMap["supplier_debts"] = e.localizedMessage ?: e.message ?: "Error"
                }
            }

            var syncedVehiclesCount = 0
            try {
                val unsyncedVehicles = localDb.vehicleDao().getUnsynced()
                for (veh in unsyncedVehicles) {
                    if (!isOwner && veh.driverUid.isNotBlank() && veh.driverUid != user.uid) continue
                    val effectiveDriverUid = if (!isOwner && veh.driverUid.isBlank()) user.uid else veh.driverUid
                    val docId = veh.remoteId.ifBlank { "veh_${veh.id}" }
                    val docRef = shopDoc.collection("vehicles").document(docId)
                    currentPath = docRef.path
                    val payload = mapOf(
                        "userId" to user.uid,
                        "localId" to veh.id,
                        "remoteId" to docId,
                        "name" to veh.name.take(100),
                        "plateNumber" to veh.plateNumber.take(40),
                        "driverUid" to effectiveDriverUid,
                        "driverName" to veh.driverName.take(100),
                        "status" to if (veh.status in FleetVehicleStatus.ALL) veh.status else FleetVehicleStatus.IDLE,
                        "lastLat" to veh.lastLat.coerceIn(-90.0, 90.0),
                        "lastLng" to veh.lastLng.coerceIn(-180.0, 180.0),
                        "speedKmh" to veh.speedKmh.coerceAtLeast(0.0),
                        "lastUpdatedMillis" to veh.lastUpdatedMillis,
                        "updatedAtMillis" to veh.updatedAt,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (docRef.get().await().exists()) {
                        docRef.update(payload).await()
                    } else {
                        docRef.set(payload + ("createdAt" to FieldValue.serverTimestamp())).await()
                    }
                    localDb.vehicleDao().markSyncedWithRemoteId(veh.id, docId)
                    syncedVehiclesCount++
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                failedTablesMap["vehicles"] = e.localizedMessage ?: e.message ?: "Error"
            }

            var syncedTripsCount = 0
            try {
                val unsyncedTrips = localDb.fleetTripDao().getUnsynced()
                for (trip in unsyncedTrips) {
                    if (trip.consentAcceptedAtMillis <= 0L) continue
                    val docId = trip.remoteId.ifBlank { "trip_${trip.id}" }
                    val docRef = shopDoc.collection("fleet_trips").document(docId)
                    currentPath = docRef.path
                    val ownerOrOwnUid = if (isOwner) trip.userId.ifBlank { user.uid } else user.uid
                    val payload = mapOf(
                        "userId" to ownerOrOwnUid,
                        "localId" to trip.id,
                        "remoteId" to docId,
                        "userName" to trip.userName.take(100),
                        "vehicleId" to trip.vehicleId,
                        "vehicleName" to trip.vehicleName.take(100),
                        "dayKey" to trip.dayKey,
                        "startMillis" to trip.startMillis,
                        "endMillis" to (trip.endMillis ?: 0L),
                        "status" to trip.status,
                        "totalDistanceKm" to trip.totalDistanceKm.coerceAtLeast(0.0),
                        "routePointCount" to trip.routePointCount,
                        "visitCount" to trip.visitCount,
                        "consentAcceptedAtMillis" to trip.consentAcceptedAtMillis,
                        "startLat" to trip.startLat,
                        "startLng" to trip.startLng,
                        "lastLat" to trip.lastLat,
                        "lastLng" to trip.lastLng,
                        "updatedAtMillis" to trip.updatedAt,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (docRef.get().await().exists()) {
                        docRef.update(payload).await()
                    } else {
                        docRef.set(payload + ("createdAt" to FieldValue.serverTimestamp())).await()
                    }
                    localDb.fleetTripDao().markSyncedWithRemoteId(trip.id, docId)
                    syncedTripsCount++
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                failedTablesMap["fleet_trips"] = e.localizedMessage ?: e.message ?: "Error"
            }

            var syncedPointsCount = 0
            try {
                val unsyncedPoints = localDb.gpsRoutePointDao().getUnsynced()
                for (pt in unsyncedPoints) {
                    if (pt.lat !in -90.0..90.0 || pt.lng !in -180.0..180.0) continue
                    val docId = pt.remoteId.ifBlank { "pt_${pt.id}" }
                    val docRef = shopDoc.collection("gps_route_points").document(docId)
                    currentPath = docRef.path
                    val tripRemote = pt.tripRemoteId.ifBlank {
                        localDb.fleetTripDao().getById(pt.tripId)?.remoteId.orEmpty()
                    }
                    if (!docRef.get().await().exists()) {
                        docRef.set(
                            mapOf(
                                "userId" to user.uid,
                                "localId" to pt.id,
                                "remoteId" to docId,
                                "tripId" to pt.tripId,
                                "tripRemoteId" to tripRemote,
                                "lat" to pt.lat,
                                "lng" to pt.lng,
                                "accuracyMeters" to pt.accuracyMeters.toDouble(),
                                "speedMps" to pt.speedMps.toDouble(),
                                "bearing" to pt.bearing.toDouble(),
                                "segmentDistanceKm" to pt.segmentDistanceKm,
                                "recordedAtMillis" to pt.recordedAtMillis,
                                "dayKey" to pt.dayKey,
                                "createdAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    }
                    localDb.gpsRoutePointDao().markSyncedWithRemoteId(pt.id, docId)
                    syncedPointsCount++
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                failedTablesMap["gps_route_points"] = e.localizedMessage ?: e.message ?: "Error"
            }

            var syncedVisitsCount = 0
            try {
                val unsyncedVisits = localDb.customerVisitDao().getUnsynced()
                for (visit in unsyncedVisits) {
                    if (visit.arrivalMillis <= 0L) continue
                    val docId = visit.remoteId.ifBlank { "visit_${visit.id}" }
                    val docRef = shopDoc.collection("customer_visits").document(docId)
                    currentPath = docRef.path
                    val ownerOrOwnUid = if (isOwner) visit.userId.ifBlank { user.uid } else user.uid
                    val payload = mutableMapOf<String, Any>(
                        "userId" to ownerOrOwnUid,
                        "localId" to visit.id,
                        "remoteId" to docId,
                        "tripId" to visit.tripId,
                        "userName" to visit.userName.take(100),
                        "customerId" to visit.customerId,
                        "customerRemoteId" to visit.customerRemoteId,
                        "customerName" to visit.customerName.take(120),
                        "customerZone" to visit.customerZone.take(80),
                        "checkInLat" to visit.checkInLat.coerceIn(-90.0, 90.0),
                        "checkInLng" to visit.checkInLng.coerceIn(-180.0, 180.0),
                        "arrivalMillis" to visit.arrivalMillis,
                        "distanceFromCustomerMeters" to visit.distanceFromCustomerMeters,
                        "outcome" to visit.outcome,
                        "note" to visit.note.take(400),
                        "dayKey" to visit.dayKey,
                        "updatedAtMillis" to visit.updatedAt,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (visit.checkOutLat != null && visit.checkOutLng != null) {
                        payload["checkOutLat"] = visit.checkOutLat.coerceIn(-90.0, 90.0)
                        payload["checkOutLng"] = visit.checkOutLng.coerceIn(-180.0, 180.0)
                    }
                    if (visit.departureMillis != null) {
                        payload["departureMillis"] = visit.departureMillis
                    }
                    if (docRef.get().await().exists()) {
                        docRef.update(payload).await()
                    } else {
                        docRef.set(payload + ("createdAt" to FieldValue.serverTimestamp())).await()
                    }
                    localDb.customerVisitDao().markSyncedWithRemoteId(visit.id, docId)
                    syncedVisitsCount++
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                failedTablesMap["customer_visits"] = e.localizedMessage ?: e.message ?: "Error"
            }

            var syncedSchedulesCount = 0
            try {
                val unsyncedSchedules = localDb.installmentScheduleDao().getUnsynced()
                for (schedule in unsyncedSchedules) {
                    if (schedule.saleId <= 0L || schedule.customerId <= 0L || schedule.amountDue <= 0.0) continue
                    val docId = schedule.remoteId.ifBlank { "sch_${schedule.id}" }
                    val docRef = shopDoc.collection("installment_schedules").document(docId)
                    currentPath = docRef.path
                    val linkedSale = localDb.saleDao().getById(schedule.saleId)
                    val linkedCustomer = localDb.customerDao().getById(schedule.customerId)
                    val currency = if (schedule.currency in listOf("USD", "CDF")) schedule.currency else "USD"
                    val existsRemote = docRef.get().await().exists()
                    if (existsRemote) {
                        val updatePayload = mutableMapOf<String, Any>(
                            "amountPaid" to schedule.amountPaid,
                            "status" to schedule.status,
                            "paidAt" to schedule.paidAt,
                            "updatedAtMillis" to schedule.updatedAt,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                        if (isOwner) {
                            updatePayload["dueDate"] = schedule.dueDate
                            updatePayload["originalDueDate"] = if (schedule.originalDueDate > 0L) schedule.originalDueDate else schedule.dueDate
                            updatePayload["rescheduleReason"] = schedule.rescheduleReason.take(300)
                            updatePayload["rescheduledBy"] = schedule.rescheduledBy.take(100)
                        }
                        docRef.update(updatePayload).await()
                    } else {
                        docRef.set(
                            mapOf(
                                "userId" to user.uid,
                                "localId" to schedule.id,
                                "remoteId" to docId,
                                "saleId" to schedule.saleId,
                                "saleRemoteId" to (linkedSale?.remoteId ?: ""),
                                "customerId" to schedule.customerId,
                                "customerRemoteId" to (linkedCustomer?.remoteId ?: ""),
                                "invoiceNumber" to schedule.invoiceNumber.ifBlank { "#KN-${schedule.saleId}" },
                                "installmentNumber" to schedule.installmentNumber,
                                "dueDate" to schedule.dueDate,
                                "originalDueDate" to if (schedule.originalDueDate > 0L) schedule.originalDueDate else schedule.dueDate,
                                "amountDue" to schedule.amountDue,
                                "amountPaid" to schedule.amountPaid,
                                "currency" to currency,
                                "status" to schedule.status,
                                "paidAt" to schedule.paidAt,
                                "rescheduleReason" to schedule.rescheduleReason.take(300),
                                "rescheduledBy" to schedule.rescheduledBy.take(100),
                                "updatedAtMillis" to schedule.updatedAt,
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    }
                    localDb.installmentScheduleDao().markSyncedWithRemoteId(schedule.id, docId)
                    syncedSchedulesCount++
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                failedTablesMap["installment_schedules"] = e.localizedMessage ?: e.message ?: "Error"
            }

            var syncedRemindersCount = 0
            try {
                val unsyncedReminders = localDb.installmentReminderDao().getUnsynced()
                for (reminder in unsyncedReminders) {
                    if (reminder.saleId <= 0L || reminder.dedupKey.isBlank()) continue
                    val docId = reminder.remoteId.ifBlank { "rem_${reminder.id}" }
                    val docRef = shopDoc.collection("installment_reminders").document(docId)
                    currentPath = docRef.path
                    val linkedSale = localDb.saleDao().getById(reminder.saleId)
                    val linkedSchedule = localDb.installmentScheduleDao().getById(reminder.scheduleId)
                    val payload = mapOf(
                        "userId" to user.uid,
                        "localId" to reminder.id,
                        "remoteId" to docId,
                        "dedupKey" to reminder.dedupKey.take(200),
                        "saleId" to reminder.saleId,
                        "saleRemoteId" to (linkedSale?.remoteId ?: ""),
                        "invoiceNumber" to reminder.invoiceNumber.take(40),
                        "scheduleId" to reminder.scheduleId,
                        "scheduleRemoteId" to (linkedSchedule?.remoteId ?: ""),
                        "installmentNumber" to reminder.installmentNumber,
                        "customerId" to reminder.customerId,
                        "customerName" to reminder.customerName.take(120),
                        "customerPhone" to reminder.customerPhone.take(40),
                        "currency" to if (reminder.currency in listOf("USD", "CDF")) reminder.currency else "USD",
                        "installmentAmount" to reminder.installmentAmount,
                        "remainingBalance" to reminder.remainingBalance,
                        "dueDate" to reminder.dueDate,
                        "triggerType" to reminder.triggerType,
                        "messageFr" to reminder.messageFr.take(2000),
                        "channelMode" to reminder.channelMode,
                        "status" to reminder.status,
                        "providerMessageId" to reminder.providerMessageId.take(200),
                        "failureReason" to reminder.failureReason.take(300),
                        "scheduledDayKey" to reminder.scheduledDayKey,
                        "sentAtMillis" to reminder.sentAtMillis,
                        "createdAtMillis" to reminder.createdAt,
                        "updatedAtMillis" to reminder.updatedAt,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (docRef.get().await().exists()) {
                        docRef.update(payload).await()
                    } else {
                        docRef.set(payload + ("createdAt" to FieldValue.serverTimestamp())).await()
                    }
                    localDb.installmentReminderDao().markSyncedWithRemoteId(reminder.id, docId)
                    syncedRemindersCount++
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                failedTablesMap["installment_reminders"] = e.localizedMessage ?: e.message ?: "Error"
            }

            val pulledCount = runCatching { pullRemoteUpdates(shopDoc, user.uid, isOwner) }.getOrDefault(0)

            val report = SyncReport(
                syncedCustomers = syncedCustomersCount,
                syncedProducts = syncedProductsCount,
                syncedSales = syncedSalesCount,
                syncedPayments = syncedPaymentsCount,
                syncedExpenses = syncedExpensesCount,
                syncedChatMessages = syncedChatsCount,
                syncedWorkShifts = syncedShiftsCount,
                syncedReconciliations = syncedReconsCount,
                syncedCurrencyExchanges = syncedExchangesCount,
                syncedStockMovements = syncedMovementsCount,
                syncedSupplierDebts = syncedSupplierDebtsCount,
                syncedVehicles = syncedVehiclesCount,
                syncedFleetTrips = syncedTripsCount,
                syncedRoutePoints = syncedPointsCount,
                syncedCustomerVisits = syncedVisitsCount,
                syncedInstallmentSchedules = syncedSchedulesCount,
                syncedInstallmentReminders = syncedRemindersCount,
                pulledRemoteRecords = pulledCount,
                failedTables = failedTablesMap,
                syncedAtMillis = System.currentTimeMillis()
            )
            KasaFirebaseService.trackCloudSync(
                context = context,
                success = failedTablesMap.isEmpty(),
                syncedCount = report.totalSynced
            )
            Result.success(report)
        }
    }

    private suspend fun pullRemoteUpdates(
        shopDoc: DocumentReference,
        uid: String,
        isOwner: Boolean
    ): Int {
        var pulled = 0
        runCatching {
            val remoteCustomers = shopDoc.collection("customers").get().await()
            val localCustomers = localDb.customerDao().getAllNow()
            val byId = localCustomers.associateBy { it.id }
            for (doc in remoteCustomers.documents) {
                val remoteId = doc.getString("remoteId")?.ifBlank { doc.id } ?: doc.id
                val localId = (doc.get("localId") as? Number)?.toLong() ?: 0L
                val name = doc.getString("name")?.takeIf { it.isNotBlank() } ?: continue
                val phone = doc.getString("phone") ?: ""
                val existing = localDb.customerDao().findByRemoteId(doc.id)
                    ?: localDb.customerDao().findByRemoteId(remoteId)
                    ?: (if (localId > 0L) byId[localId] else null)
                    ?: localCustomers.firstOrNull {
                        it.name.equals(name, ignoreCase = true) && it.phone == phone
                    }
                val remoteUpdated = (doc.get("updatedAtMillis") as? Number)?.toLong()
                    ?: (doc.get("updatedAt") as? Timestamp)?.toDate()?.time
                    ?: 0L
                when (SyncConflictResolver.resolveMutableConflict(existing?.isSynced, existing?.updatedAt ?: 0L, remoteUpdated)) {
                    ConflictOutcome.INSERT_REMOTE -> {
                        val created = (doc.get("createdAt") as? Timestamp)?.toDate()?.time ?: System.currentTimeMillis()
                        localDb.customerDao().insert(
                            CustomerEntity(
                                name = name,
                                phone = phone,
                                address = doc.getString("address") ?: "Kolwezi",
                                zone = doc.getString("zone") ?: "",
                                notes = doc.getString("notes") ?: "",
                                gpsLat = (doc.get("gpsLat") as? Number)?.toDouble() ?: -10.7167,
                                gpsLng = (doc.get("gpsLng") as? Number)?.toDouble() ?: 25.4667,
                                source = doc.getString("source") ?: CustomerSource.WHATSAPP,
                                status = doc.getString("status") ?: CustomerStatus.ACTIVE,
                                loyaltyPoints = (doc.get("loyaltyPoints") as? Number)?.toInt() ?: 0,
                                createdAt = created,
                                isSynced = true,
                                updatedAt = remoteUpdated.takeIf { it > 0L } ?: created,
                                remoteId = doc.id
                            )
                        )
                        pulled++
                    }
                    ConflictOutcome.UPDATE_FROM_CLOUD -> if (existing != null) {
                        localDb.customerDao().update(
                            existing.copy(
                                name = name,
                                phone = phone,
                                address = doc.getString("address") ?: existing.address,
                                zone = doc.getString("zone") ?: existing.zone,
                                notes = doc.getString("notes") ?: existing.notes,
                                gpsLat = (doc.get("gpsLat") as? Number)?.toDouble() ?: existing.gpsLat,
                                gpsLng = (doc.get("gpsLng") as? Number)?.toDouble() ?: existing.gpsLng,
                                source = doc.getString("source") ?: existing.source,
                                status = doc.getString("status") ?: existing.status,
                                loyaltyPoints = (doc.get("loyaltyPoints") as? Number)?.toInt() ?: existing.loyaltyPoints,
                                updatedAt = remoteUpdated,
                                isSynced = true,
                                remoteId = existing.remoteId.ifBlank { doc.id }
                            )
                        )
                        pulled++
                    }
                    ConflictOutcome.KEEP_LOCAL -> if (existing != null && existing.remoteId.isBlank() && existing.isSynced) {
                        localDb.customerDao().markSyncedWithRemoteId(existing.id, doc.id)
                    }
                }
            }
        }.onFailure { err -> CrashReporter.logBreadcrumb(TAG, "Pull customers skipped: ${err.message}") }

        runCatching {
            val remoteProducts = shopDoc.collection("products").get().await()
            val localProducts = localDb.productDao().getAllNow()
            val byId = localProducts.associateBy { it.id }
            for (doc in remoteProducts.documents) {
                val remoteId = doc.getString("remoteId")?.ifBlank { doc.id } ?: doc.id
                val localId = (doc.get("localId") as? Number)?.toLong() ?: 0L
                val name = doc.getString("name")?.takeIf { it.isNotBlank() } ?: continue
                val existing = localDb.productDao().findByRemoteId(doc.id)
                    ?: localDb.productDao().findByRemoteId(remoteId)
                    ?: (if (localId > 0L) byId[localId] else null)
                    ?: localProducts.firstOrNull { it.name.equals(name, ignoreCase = true) }
                val remoteUpdated = (doc.get("updatedAtMillis") as? Number)?.toLong()
                    ?: (doc.get("updatedAt") as? Timestamp)?.toDate()?.time
                    ?: 0L
                when (SyncConflictResolver.resolveMutableConflict(existing?.isSynced, existing?.updatedAt ?: 0L, remoteUpdated)) {
                    ConflictOutcome.INSERT_REMOTE -> {
                        val created = (doc.get("createdAt") as? Timestamp)?.toDate()?.time ?: System.currentTimeMillis()
                        localDb.productDao().insert(
                            ProductEntity(
                                name = name,
                                sku = doc.getString("sku") ?: "",
                                category = doc.getString("category") ?: ProductCategory.CUISINE,
                                costUsd = (doc.get("costUsd") as? Number)?.toDouble() ?: 0.0,
                                costCdf = (doc.get("costCdf") as? Number)?.toDouble() ?: 0.0,
                                priceUsd = (doc.get("priceUsd") as? Number)?.toDouble() ?: 0.0,
                                priceCdf = (doc.get("priceCdf") as? Number)?.toDouble() ?: 0.0,
                                installmentPriceUsd = (doc.get("installmentPriceUsd") as? Number)?.toDouble() ?: 0.0,
                                installmentPriceCdf = (doc.get("installmentPriceCdf") as? Number)?.toDouble() ?: 0.0,
                                minStockThreshold = (doc.get("minStockThreshold") as? Number)?.toInt() ?: 5,
                                stockQuantity = (doc.get("stockQuantity") as? Number)?.toInt() ?: 0,
                                videoUrl = doc.getString("videoUrl") ?: "",
                                createdAt = created,
                                isSynced = true,
                                updatedAt = remoteUpdated.takeIf { it > 0L } ?: created,
                                remoteId = doc.id
                            )
                        )
                        pulled++
                    }
                    ConflictOutcome.UPDATE_FROM_CLOUD -> if (existing != null) {
                        localDb.productDao().update(
                            existing.copy(
                                name = name,
                                sku = doc.getString("sku") ?: existing.sku,
                                category = doc.getString("category") ?: existing.category,
                                costUsd = (doc.get("costUsd") as? Number)?.toDouble() ?: existing.costUsd,
                                costCdf = (doc.get("costCdf") as? Number)?.toDouble() ?: existing.costCdf,
                                priceUsd = (doc.get("priceUsd") as? Number)?.toDouble() ?: existing.priceUsd,
                                priceCdf = (doc.get("priceCdf") as? Number)?.toDouble() ?: existing.priceCdf,
                                installmentPriceUsd = (doc.get("installmentPriceUsd") as? Number)?.toDouble() ?: existing.installmentPriceUsd,
                                installmentPriceCdf = (doc.get("installmentPriceCdf") as? Number)?.toDouble() ?: existing.installmentPriceCdf,
                                minStockThreshold = (doc.get("minStockThreshold") as? Number)?.toInt() ?: existing.minStockThreshold,
                                stockQuantity = (doc.get("stockQuantity") as? Number)?.toInt() ?: existing.stockQuantity,
                                videoUrl = doc.getString("videoUrl") ?: existing.videoUrl,
                                updatedAt = remoteUpdated,
                                isSynced = true,
                                remoteId = existing.remoteId.ifBlank { doc.id }
                            )
                        )
                        pulled++
                    }
                    ConflictOutcome.KEEP_LOCAL -> if (existing != null && existing.remoteId.isBlank() && existing.isSynced) {
                        localDb.productDao().markSyncedWithRemoteId(existing.id, doc.id)
                    }
                }
            }
        }.onFailure { err -> CrashReporter.logBreadcrumb(TAG, "Pull products skipped: ${err.message}") }

        runCatching {
            val salesQuery = if (isOwner) {
                shopDoc.collection("sales")
            } else {
                shopDoc.collection("sales").whereEqualTo("userId", uid)
            }
            val remoteSales = salesQuery.get().await()
            val localSales = localDb.saleDao().getAllNow()
            val byId = localSales.associateBy { it.id }
            for (doc in remoteSales.documents) {
                val remoteId = doc.getString("remoteId")?.ifBlank { doc.id } ?: doc.id
                val localId = (doc.get("localId") as? Number)?.toLong() ?: 0L
                val existing = localDb.saleDao().findByRemoteId(doc.id)
                    ?: localDb.saleDao().findByRemoteId(remoteId)
                    ?: (if (localId > 0L) byId[localId] else null)
                val remoteUpdated = (doc.get("updatedAt") as? Timestamp)?.toDate()?.time
                    ?: (doc.get("createdAt") as? Timestamp)?.toDate()?.time
                    ?: 0L
                val paidAmount = (doc.get("paidAmount") as? Number)?.toDouble() ?: 0.0
                val totalPrice = (doc.get("totalPrice") as? Number)?.toDouble()
                    ?: (doc.get("amount") as? Number)?.toDouble()
                    ?: continue
                val remainingAmount = (doc.get("remainingAmount") as? Number)?.toDouble()
                    ?: (totalPrice - paidAmount).coerceAtLeast(0.0)
                val isCancelled = (doc.get("isCancelled") as? Boolean) ?: false
                when (SyncConflictResolver.resolveSaleConflict(existing, remoteUpdated, paidAmount, isCancelled)) {
                    ConflictOutcome.INSERT_REMOTE -> {
                        val created = (doc.get("createdAt") as? Timestamp)?.toDate()?.time ?: System.currentTimeMillis()
                        localDb.saleDao().insertSale(
                            SaleEntity(
                                customerId = (doc.get("customerId") as? Number)?.toLong() ?: 0L,
                                productId = (doc.get("productId") as? Number)?.toLong() ?: 0L,
                                customerName = doc.getString("customerName") ?: "",
                                productName = doc.getString("productName") ?: "",
                                customerSource = doc.getString("customerSource") ?: CustomerSource.WHATSAPP,
                                type = doc.getString("type") ?: SaleType.CASH,
                                quantity = (doc.get("quantity") as? Number)?.toInt() ?: 1,
                                totalPrice = totalPrice,
                                profitAmount = (doc.get("profitAmount") as? Number)?.toDouble() ?: 0.0,
                                currency = doc.getString("currency") ?: CurrencyCode.USD,
                                paidAmount = paidAmount,
                                remainingAmount = remainingAmount,
                                dueDate = (doc.get("dueDate") as? Number)?.toLong() ?: 0L,
                                signaturePath = doc.getString("signaturePath") ?: "",
                                isGiveawayEntry = (doc.get("isGiveawayEntry") as? Boolean) ?: false,
                                installmentCount = (doc.get("installmentCount") as? Number)?.toInt() ?: 1,
                                isCancelled = isCancelled,
                                cancellationReason = doc.getString("cancellationReason") ?: "",
                                cancelledAt = (doc.get("cancelledAt") as? Number)?.toLong() ?: 0L,
                                createdAt = created,
                                dayKey = doc.getString("dayKey") ?: TimeUtils.todayKey(created),
                                isSynced = true,
                                remoteId = doc.id
                            )
                        )
                        pulled++
                    }
                    ConflictOutcome.UPDATE_FROM_CLOUD -> if (existing != null) {
                        localDb.saleDao().updateSale(
                            existing.copy(
                                paidAmount = paidAmount.coerceAtLeast(existing.paidAmount),
                                remainingAmount = remainingAmount.coerceAtLeast(0.0),
                                isCancelled = isCancelled || existing.isCancelled,
                                cancellationReason = doc.getString("cancellationReason") ?: existing.cancellationReason,
                                cancelledAt = (doc.get("cancelledAt") as? Number)?.toLong() ?: existing.cancelledAt,
                                isSynced = true,
                                remoteId = existing.remoteId.ifBlank { doc.id }
                            )
                        )
                        pulled++
                    }
                    ConflictOutcome.KEEP_LOCAL -> if (existing != null && existing.remoteId.isBlank() && existing.isSynced) {
                        localDb.saleDao().markSyncedWithRemoteId(existing.id, doc.id)
                    }
                }
            }
        }.onFailure { err -> CrashReporter.logBreadcrumb(TAG, "Pull sales skipped: ${err.message}") }

        runCatching {
            val payQuery = if (isOwner) {
                shopDoc.collection("installments")
            } else {
                shopDoc.collection("installments").whereEqualTo("userId", uid)
            }
            val remotePayments = payQuery.get().await()
            val localPayments = localDb.paymentDao().getAllNow()
            val byId = localPayments.associateBy { it.id }
            for (doc in remotePayments.documents) {
                val remoteId = doc.getString("remoteId")?.ifBlank { doc.id } ?: doc.id
                val localId = (doc.get("localId") as? Number)?.toLong() ?: 0L
                val existing = localDb.paymentDao().findByRemoteId(doc.id)
                    ?: localDb.paymentDao().findByRemoteId(remoteId)
                    ?: (if (localId > 0L) byId[localId] else null)
                if (existing == null) {
                    val payTime = (doc.get("paymentDate") as? Number)?.toLong()
                        ?: (doc.get("createdAt") as? Timestamp)?.toDate()?.time
                        ?: System.currentTimeMillis()
                    val payAmount = (doc.get("amount") as? Number)?.toDouble() ?: 0.0
                    val payCurr = doc.getString("currency") ?: CurrencyCode.USD
                    val custName = doc.getString("customerName") ?: ""
                    localDb.paymentDao().insert(
                        PaymentEntity(
                            saleId = (doc.get("saleId") as? Number)?.toLong() ?: 0L,
                            customerName = custName,
                            amount = payAmount,
                            discountApplied = (doc.get("discountApplied") as? Number)?.toDouble() ?: 0.0,
                            currency = payCurr,
                            paymentDate = payTime,
                            dayKey = doc.getString("dayKey") ?: TimeUtils.todayKey(payTime),
                            isSynced = true,
                            remoteId = doc.id
                        )
                    )
                    if (payAmount > 0.0) {
                        val txCurr = if (payCurr == CurrencyCode.CDF) CurrencyType.CDF else CurrencyType.USD
                        val txChannel = if (payCurr == CurrencyCode.CDF) PaymentChannel.CASH_CDF else PaymentChannel.CASH_USD
                        localDb.transactionDao().insertTransaction(
                            TransactionEntity(
                                type = TransactionType.COLLECTION,
                                amount = payAmount,
                                currency = txCurr,
                                paymentChannel = txChannel,
                                customerName = custName,
                                description = "Encaissement restauré (${doc.id})",
                                timestamp = payTime,
                                syncStatus = SyncStatus.SYNCED
                            )
                        )
                    }
                    pulled++
                }
            }
        }.onFailure { err -> CrashReporter.logBreadcrumb(TAG, "Pull payments skipped: ${err.message}") }

        runCatching {
            val expQuery = if (isOwner) {
                shopDoc.collection("expenses")
            } else {
                shopDoc.collection("expenses").whereEqualTo("userId", uid)
            }
            val remoteExpenses = expQuery.get().await()
            val localExpenses = localDb.expenseDao().getAllNow()
            val byId = localExpenses.associateBy { it.id }
            for (doc in remoteExpenses.documents) {
                val remoteId = doc.getString("remoteId")?.ifBlank { doc.id } ?: doc.id
                val localId = (doc.get("localId") as? Number)?.toLong() ?: 0L
                val existing = localDb.expenseDao().findByRemoteId(doc.id)
                    ?: localDb.expenseDao().findByRemoteId(remoteId)
                    ?: (if (localId > 0L) byId[localId] else null)
                if (existing == null) {
                    val amount = (doc.get("amount") as? Number)?.toDouble() ?: continue
                    val expDate = (doc.get("createdAt") as? Timestamp)?.toDate()?.time ?: System.currentTimeMillis()
                    val title = doc.getString("title") ?: "Dépense"
                    val expCurr = doc.getString("currency") ?: CurrencyCode.USD
                    val category = doc.getString("category") ?: ExpenseCategory.OTHER
                    localDb.expenseDao().insert(
                        ExpenseEntity(
                            title = title,
                            amount = amount,
                            currency = expCurr,
                            expenseDate = expDate,
                            dayKey = doc.getString("dayKey") ?: TimeUtils.todayKey(expDate),
                            category = category,
                            responsibleName = doc.getString("responsibleName") ?: "",
                            note = doc.getString("note") ?: "",
                            receiptUri = doc.getString("receiptUri") ?: "",
                            isSynced = true,
                            remoteId = doc.id
                        )
                    )
                    if (amount > 0.0) {
                        val txCurr = if (expCurr == CurrencyCode.CDF) CurrencyType.CDF else CurrencyType.USD
                        val txChannel = if (expCurr == CurrencyCode.CDF) PaymentChannel.CASH_CDF else PaymentChannel.CASH_USD
                        localDb.transactionDao().insertTransaction(
                            TransactionEntity(
                                type = TransactionType.EXPENSE,
                                amount = amount,
                                currency = txCurr,
                                paymentChannel = txChannel,
                                description = "[$category] $title",
                                timestamp = expDate,
                                syncStatus = SyncStatus.SYNCED
                            )
                        )
                    }
                    pulled++
                }
            }
        }.onFailure { err -> CrashReporter.logBreadcrumb(TAG, "Pull expenses skipped: ${err.message}") }

        runCatching {
            val shiftQuery = if (isOwner) {
                shopDoc.collection("work_shifts")
            } else {
                shopDoc.collection("work_shifts").whereEqualTo("userId", uid)
            }
            val remoteShifts = shiftQuery.get().await()
            val localShifts = localDb.workShiftDao().getAllNow()
            val byId = localShifts.associateBy { it.id }
            for (doc in remoteShifts.documents) {
                val remoteId = doc.getString("remoteId")?.ifBlank { doc.id } ?: doc.id
                val localId = (doc.get("localId") as? Number)?.toLong() ?: 0L
                val existing = localDb.workShiftDao().findByRemoteId(doc.id)
                    ?: localDb.workShiftDao().findByRemoteId(remoteId)
                    ?: (if (localId > 0L) byId[localId] else null)
                val checkOutRaw = (doc.get("checkOutMillis") as? Number)?.toLong() ?: 0L
                val checkOut = if (checkOutRaw > 0L) checkOutRaw else null
                if (existing == null) {
                    localDb.workShiftDao().insert(
                        WorkShiftEntity(
                            dateKey = doc.getString("dateKey") ?: TimeUtils.todayKey(),
                            userName = doc.getString("userName") ?: "Agent",
                            role = doc.getString("role") ?: "agent",
                            checkInMillis = (doc.get("checkInMillis") as? Number)?.toLong() ?: System.currentTimeMillis(),
                            checkOutMillis = checkOut,
                            zone = doc.getString("zone") ?: "Kolwezi",
                            isSynced = true,
                            remoteId = doc.id
                        )
                    )
                    pulled++
                } else if (existing.isSynced && existing.checkOutMillis == null && checkOut != null) {
                    localDb.workShiftDao().update(existing.copy(checkOutMillis = checkOut, isSynced = true))
                    pulled++
                }
            }
        }.onFailure { err -> CrashReporter.logBreadcrumb(TAG, "Pull shifts skipped: ${err.message}") }

        runCatching {
            val reconQuery = if (isOwner) {
                shopDoc.collection("cash_reconciliations")
            } else {
                shopDoc.collection("cash_reconciliations").whereEqualTo("userId", uid)
            }
            val remoteRecons = reconQuery.get().await()
            for (doc in remoteRecons.documents) {
                val remoteId = doc.getString("remoteId")?.ifBlank { doc.id } ?: doc.id
                if (localDb.cashReconciliationDao().findByRemoteId(doc.id) == null &&
                    localDb.cashReconciliationDao().findByRemoteId(remoteId) == null
                ) {
                    localDb.cashReconciliationDao().insert(
                        CashReconciliationEntity(
                            dateKey = doc.getString("dateKey") ?: TimeUtils.todayKey(),
                            userName = doc.getString("userName") ?: "Caissier",
                            expectedUsd = (doc.get("expectedUsd") as? Number)?.toDouble() ?: 0.0,
                            actualUsd = (doc.get("actualUsd") as? Number)?.toDouble() ?: 0.0,
                            expectedCdf = (doc.get("expectedCdf") as? Number)?.toDouble() ?: 0.0,
                            actualCdf = (doc.get("actualCdf") as? Number)?.toDouble() ?: 0.0,
                            differenceUsd = (doc.get("differenceUsd") as? Number)?.toDouble() ?: 0.0,
                            differenceCdf = (doc.get("differenceCdf") as? Number)?.toDouble() ?: 0.0,
                            status = doc.getString("status") ?: "MATCHED",
                            note = doc.getString("note") ?: "",
                            createdAt = (doc.get("createdAtMillis") as? Number)?.toLong() ?: System.currentTimeMillis(),
                            isLocked = (doc.get("isLocked") as? Boolean) ?: true,
                            isSynced = true,
                            remoteId = doc.id
                        )
                    )
                    pulled++
                }
            }
        }.onFailure { err -> CrashReporter.logBreadcrumb(TAG, "Pull reconciliations skipped: ${err.message}") }

        runCatching {
            val fxQuery = if (isOwner) {
                shopDoc.collection("currency_exchanges")
            } else {
                shopDoc.collection("currency_exchanges").whereEqualTo("userId", uid)
            }
            val remoteFx = fxQuery.get().await()
            for (doc in remoteFx.documents) {
                val remoteId = doc.getString("remoteId")?.ifBlank { doc.id } ?: doc.id
                if (localDb.currencyExchangeDao().findByRemoteId(doc.id) == null &&
                    localDb.currencyExchangeDao().findByRemoteId(remoteId) == null
                ) {
                    val created = (doc.get("createdAtMillis") as? Number)?.toLong() ?: System.currentTimeMillis()
                    val fromCurr = doc.getString("fromCurrency") ?: CurrencyCode.USD
                    val fromAmount = (doc.get("fromAmount") as? Number)?.toDouble() ?: 0.0
                    val rate = (doc.get("rate") as? Number)?.toDouble() ?: 1.0
                    val toCurr = doc.getString("toCurrency") ?: CurrencyCode.CDF
                    val toAmount = (doc.get("toAmount") as? Number)?.toDouble() ?: 0.0
                    localDb.currencyExchangeDao().insert(
                        CurrencyExchangeEntity(
                            fromCurrency = fromCurr,
                            fromAmount = fromAmount,
                            rate = rate,
                            toCurrency = toCurr,
                            toAmount = toAmount,
                            actorName = doc.getString("actorName") ?: "Caissier",
                            note = doc.getString("note") ?: "",
                            createdAt = created,
                            dayKey = doc.getString("dayKey") ?: TimeUtils.todayKey(created),
                            isSynced = true,
                            remoteId = doc.id
                        )
                    )
                    if (fromAmount > 0.0 && toAmount > 0.0) {
                        val outCurr = if (fromCurr == CurrencyCode.USD) CurrencyType.USD else CurrencyType.CDF
                        val outChannel = if (fromCurr == CurrencyCode.USD) PaymentChannel.CASH_USD else PaymentChannel.CASH_CDF
                        val inCurr = if (toCurr == CurrencyCode.USD) CurrencyType.USD else CurrencyType.CDF
                        val inChannel = if (toCurr == CurrencyCode.USD) PaymentChannel.CASH_USD else PaymentChannel.CASH_CDF
                        localDb.transactionDao().insertTransaction(
                            TransactionEntity(
                                type = TransactionType.EXPENSE,
                                amount = fromAmount,
                                currency = outCurr,
                                paymentChannel = outChannel,
                                description = "Change restauré sortie ($fromCurr -> $toCurr @ $rate)",
                                timestamp = created,
                                syncStatus = SyncStatus.SYNCED
                            )
                        )
                        localDb.transactionDao().insertTransaction(
                            TransactionEntity(
                                type = TransactionType.COLLECTION,
                                amount = toAmount,
                                currency = inCurr,
                                paymentChannel = inChannel,
                                description = "Change restauré entrée ($fromCurr -> $toCurr @ $rate)",
                                timestamp = created,
                                syncStatus = SyncStatus.SYNCED
                            )
                        )
                    }
                    pulled++
                }
            }
        }.onFailure { err -> CrashReporter.logBreadcrumb(TAG, "Pull currency_exchanges skipped: ${err.message}") }

        runCatching {
            val remoteMovements = shopDoc.collection("stock_movements").get().await()
            for (doc in remoteMovements.documents) {
                val remoteId = doc.getString("remoteId")?.ifBlank { doc.id } ?: doc.id
                if (localDb.stockMovementDao().findByRemoteId(doc.id) == null &&
                    localDb.stockMovementDao().findByRemoteId(remoteId) == null
                ) {
                    localDb.stockMovementDao().insert(
                        StockMovementEntity(
                            productId = (doc.get("productId") as? Number)?.toLong() ?: 0L,
                            productName = doc.getString("productName") ?: "",
                            delta = (doc.get("delta") as? Number)?.toInt() ?: 0,
                            quantityBefore = (doc.get("quantityBefore") as? Number)?.toInt() ?: 0,
                            quantityAfter = (doc.get("quantityAfter") as? Number)?.toInt() ?: 0,
                            reason = doc.getString("reason") ?: "ADJUSTMENT",
                            note = doc.getString("note") ?: "",
                            createdAt = (doc.get("createdAtMillis") as? Number)?.toLong() ?: System.currentTimeMillis(),
                            isSynced = true,
                            remoteId = doc.id
                        )
                    )
                    pulled++
                }
            }
        }.onFailure { err -> CrashReporter.logBreadcrumb(TAG, "Pull stock_movements skipped: ${err.message}") }

        runCatching {
            val remoteSup = shopDoc.collection("supplier_debts").get().await()
            for (doc in remoteSup.documents) {
                val remoteId = doc.getString("remoteId")?.ifBlank { doc.id } ?: doc.id
                val existing = localDb.supplierDebtDao().findByRemoteId(doc.id)
                    ?: localDb.supplierDebtDao().findByRemoteId(remoteId)
                val remoteUpdated = (doc.get("updatedAtMillis") as? Number)?.toLong()
                    ?: (doc.get("updatedAt") as? Timestamp)?.toDate()?.time
                    ?: 0L
                when (SyncConflictResolver.resolveMutableConflict(existing?.isSynced, existing?.updatedAt ?: 0L, remoteUpdated)) {
                    ConflictOutcome.INSERT_REMOTE -> {
                        val name = doc.getString("supplierName")?.takeIf { it.isNotBlank() } ?: continue
                        val total = (doc.get("totalAmount") as? Number)?.toDouble() ?: continue
                        val created = (doc.get("createdAt") as? Timestamp)?.toDate()?.time ?: System.currentTimeMillis()
                        localDb.supplierDebtDao().insert(
                            SupplierDebtEntity(
                                remoteId = doc.id,
                                supplierName = name,
                                phone = doc.getString("phone") ?: "",
                                description = doc.getString("description") ?: "",
                                currency = doc.getString("currency") ?: CurrencyCode.USD,
                                totalAmount = total,
                                paidAmount = (doc.get("paidAmount") as? Number)?.toDouble() ?: 0.0,
                                remainingAmount = (doc.get("remainingAmount") as? Number)?.toDouble() ?: total,
                                dueDate = (doc.get("dueDate") as? Number)?.toLong() ?: 0L,
                                status = doc.getString("status") ?: SupplierDebtStatus.ACTIVE,
                                createdAt = created,
                                updatedAt = remoteUpdated.takeIf { it > 0L } ?: created,
                                isSynced = true
                            )
                        )
                        pulled++
                    }
                    ConflictOutcome.UPDATE_FROM_CLOUD -> if (existing != null) {
                        val paid = (doc.get("paidAmount") as? Number)?.toDouble() ?: existing.paidAmount
                        val remaining = (doc.get("remainingAmount") as? Number)?.toDouble() ?: existing.remainingAmount
                        localDb.supplierDebtDao().update(
                            existing.copy(
                                paidAmount = paid,
                                remainingAmount = remaining,
                                status = doc.getString("status") ?: existing.status,
                                updatedAt = remoteUpdated,
                                isSynced = true,
                                remoteId = existing.remoteId.ifBlank { doc.id }
                            )
                        )
                        pulled++
                    }
                    ConflictOutcome.KEEP_LOCAL -> Unit
                }
            }
        }.onFailure { err -> CrashReporter.logBreadcrumb(TAG, "Pull supplier_debts skipped: ${err.message}") }

        runCatching {
            val remoteChats = shopDoc.collection("chat_messages").get().await()
            for (doc in remoteChats.documents) {
                val remoteId = doc.getString("remoteId")?.ifBlank { doc.id } ?: doc.id
                if (localDb.chatDao().findByRemoteId(doc.id) == null &&
                    localDb.chatDao().findByRemoteId(remoteId) == null
                ) {
                    val text = doc.getString("text")?.takeIf { it.isNotBlank() } ?: continue
                    val createdAt = (doc.get("createdAt") as? Timestamp)?.toDate()?.time ?: System.currentTimeMillis()
                    localDb.chatDao().insert(
                        ChatEntity(
                            remoteId = doc.id,
                            senderRole = doc.getString("senderRole") ?: "AGENT",
                            senderName = doc.getString("senderName") ?: "Agent",
                            text = text,
                            createdAt = createdAt,
                            isSynced = true
                        )
                    )
                    pulled++
                }
            }
        }.onFailure { err -> CrashReporter.logBreadcrumb(TAG, "Pull chat_messages skipped: ${err.message}") }

        runCatching {
            val remoteVehicles = shopDoc.collection("vehicles").get().await()
            for (doc in remoteVehicles.documents) {
                val remoteId = doc.getString("remoteId")?.ifBlank { doc.id } ?: doc.id
                val name = doc.getString("name")?.takeIf { it.isNotBlank() } ?: continue
                val existing = localDb.vehicleDao().findByRemoteId(doc.id)
                    ?: localDb.vehicleDao().findByRemoteId(remoteId)
                val remoteUpdated = (doc.get("updatedAtMillis") as? Number)?.toLong()
                    ?: (doc.get("updatedAt") as? Timestamp)?.toDate()?.time
                    ?: 0L
                when (SyncConflictResolver.resolveMutableConflict(existing?.isSynced, existing?.updatedAt ?: 0L, remoteUpdated)) {
                    ConflictOutcome.INSERT_REMOTE -> {
                        localDb.vehicleDao().insert(
                            FleetVehicleEntity(
                                remoteId = doc.id,
                                name = name,
                                plateNumber = doc.getString("plateNumber") ?: "",
                                driverUid = doc.getString("driverUid") ?: "",
                                driverName = doc.getString("driverName") ?: "",
                                status = doc.getString("status") ?: FleetVehicleStatus.IDLE,
                                lastLat = (doc.get("lastLat") as? Number)?.toDouble() ?: TimeUtils.GOLF_ISTM_LAT,
                                lastLng = (doc.get("lastLng") as? Number)?.toDouble() ?: TimeUtils.GOLF_ISTM_LNG,
                                speedKmh = (doc.get("speedKmh") as? Number)?.toDouble() ?: 0.0,
                                lastUpdatedMillis = (doc.get("lastUpdatedMillis") as? Number)?.toLong() ?: remoteUpdated,
                                isSynced = true,
                                updatedAt = remoteUpdated.takeIf { it > 0L } ?: System.currentTimeMillis()
                            )
                        )
                        pulled++
                    }
                    ConflictOutcome.UPDATE_FROM_CLOUD -> if (existing != null) {
                        localDb.vehicleDao().update(
                            existing.copy(
                                name = name,
                                plateNumber = doc.getString("plateNumber") ?: existing.plateNumber,
                                driverUid = doc.getString("driverUid") ?: existing.driverUid,
                                driverName = doc.getString("driverName") ?: existing.driverName,
                                status = doc.getString("status") ?: existing.status,
                                lastLat = (doc.get("lastLat") as? Number)?.toDouble() ?: existing.lastLat,
                                lastLng = (doc.get("lastLng") as? Number)?.toDouble() ?: existing.lastLng,
                                speedKmh = (doc.get("speedKmh") as? Number)?.toDouble() ?: existing.speedKmh,
                                lastUpdatedMillis = (doc.get("lastUpdatedMillis") as? Number)?.toLong() ?: existing.lastUpdatedMillis,
                                updatedAt = remoteUpdated,
                                isSynced = true,
                                remoteId = existing.remoteId.ifBlank { doc.id }
                            )
                        )
                        pulled++
                    }
                    ConflictOutcome.KEEP_LOCAL -> Unit
                }
            }
        }.onFailure { err -> CrashReporter.logBreadcrumb(TAG, "Pull vehicles skipped: ${err.message}") }

        runCatching {
            val tripQuery = if (isOwner) {
                shopDoc.collection("fleet_trips")
            } else {
                shopDoc.collection("fleet_trips").whereEqualTo("userId", uid)
            }
            val remoteTrips = tripQuery.get().await()
            for (doc in remoteTrips.documents) {
                val remoteId = doc.getString("remoteId")?.ifBlank { doc.id } ?: doc.id
                val existing = localDb.fleetTripDao().findByRemoteId(doc.id)
                    ?: localDb.fleetTripDao().findByRemoteId(remoteId)
                val remoteUpdated = (doc.get("updatedAtMillis") as? Number)?.toLong()
                    ?: (doc.get("updatedAt") as? Timestamp)?.toDate()?.time
                    ?: 0L
                val endRaw = (doc.get("endMillis") as? Number)?.toLong() ?: 0L
                val endMillis = if (endRaw > 0L) endRaw else null
                when (SyncConflictResolver.resolveMutableConflict(existing?.isSynced, existing?.updatedAt ?: 0L, remoteUpdated)) {
                    ConflictOutcome.INSERT_REMOTE -> {
                        val startMillis = (doc.get("startMillis") as? Number)?.toLong() ?: System.currentTimeMillis()
                        localDb.fleetTripDao().insert(
                            FleetTripEntity(
                                remoteId = doc.id,
                                userId = doc.getString("userId") ?: "",
                                userName = doc.getString("userName") ?: "Agent",
                                vehicleId = (doc.get("vehicleId") as? Number)?.toLong() ?: 0L,
                                vehicleName = doc.getString("vehicleName") ?: "",
                                dayKey = doc.getString("dayKey") ?: TimeUtils.todayKey(startMillis),
                                startMillis = startMillis,
                                endMillis = endMillis,
                                status = doc.getString("status") ?: FleetTripStatus.COMPLETED,
                                totalDistanceKm = (doc.get("totalDistanceKm") as? Number)?.toDouble() ?: 0.0,
                                routePointCount = (doc.get("routePointCount") as? Number)?.toInt() ?: 0,
                                visitCount = (doc.get("visitCount") as? Number)?.toInt() ?: 0,
                                consentAcceptedAtMillis = (doc.get("consentAcceptedAtMillis") as? Number)?.toLong() ?: startMillis,
                                startLat = (doc.get("startLat") as? Number)?.toDouble() ?: 0.0,
                                startLng = (doc.get("startLng") as? Number)?.toDouble() ?: 0.0,
                                lastLat = (doc.get("lastLat") as? Number)?.toDouble() ?: 0.0,
                                lastLng = (doc.get("lastLng") as? Number)?.toDouble() ?: 0.0,
                                isSynced = true,
                                updatedAt = remoteUpdated.takeIf { it > 0L } ?: startMillis
                            )
                        )
                        pulled++
                    }
                    ConflictOutcome.UPDATE_FROM_CLOUD -> if (existing != null) {
                        localDb.fleetTripDao().update(
                            existing.copy(
                                endMillis = endMillis ?: existing.endMillis,
                                status = doc.getString("status") ?: existing.status,
                                totalDistanceKm = maxOf(existing.totalDistanceKm, (doc.get("totalDistanceKm") as? Number)?.toDouble() ?: 0.0),
                                routePointCount = maxOf(existing.routePointCount, (doc.get("routePointCount") as? Number)?.toInt() ?: 0),
                                visitCount = maxOf(existing.visitCount, (doc.get("visitCount") as? Number)?.toInt() ?: 0),
                                lastLat = (doc.get("lastLat") as? Number)?.toDouble() ?: existing.lastLat,
                                lastLng = (doc.get("lastLng") as? Number)?.toDouble() ?: existing.lastLng,
                                updatedAt = remoteUpdated,
                                isSynced = true,
                                remoteId = existing.remoteId.ifBlank { doc.id }
                            )
                        )
                        pulled++
                    }
                    ConflictOutcome.KEEP_LOCAL -> Unit
                }
            }
        }.onFailure { err -> CrashReporter.logBreadcrumb(TAG, "Pull fleet_trips skipped: ${err.message}") }

        runCatching {
            val ptQuery = if (isOwner) {
                shopDoc.collection("gps_route_points")
            } else {
                shopDoc.collection("gps_route_points").whereEqualTo("userId", uid)
            }
            val remotePts = ptQuery.get().await()
            for (doc in remotePts.documents) {
                val remoteId = doc.getString("remoteId")?.ifBlank { doc.id } ?: doc.id
                if (localDb.gpsRoutePointDao().findByRemoteId(doc.id) == null &&
                    localDb.gpsRoutePointDao().findByRemoteId(remoteId) == null
                ) {
                    val lat = (doc.get("lat") as? Number)?.toDouble() ?: continue
                    val lng = (doc.get("lng") as? Number)?.toDouble() ?: continue
                    val tripRemoteId = doc.getString("tripRemoteId") ?: ""
                    val linkedTrip = if (tripRemoteId.isNotBlank()) {
                        localDb.fleetTripDao().findByRemoteId(tripRemoteId)
                    } else null
                    val recordedAt = (doc.get("recordedAtMillis") as? Number)?.toLong() ?: System.currentTimeMillis()
                    localDb.gpsRoutePointDao().insert(
                        GpsRoutePointEntity(
                            remoteId = doc.id,
                            tripId = linkedTrip?.id ?: ((doc.get("tripId") as? Number)?.toLong() ?: 0L),
                            tripRemoteId = tripRemoteId,
                            userId = doc.getString("userId") ?: "",
                            lat = lat,
                            lng = lng,
                            accuracyMeters = (doc.get("accuracyMeters") as? Number)?.toFloat() ?: 0f,
                            speedMps = (doc.get("speedMps") as? Number)?.toFloat() ?: 0f,
                            bearing = (doc.get("bearing") as? Number)?.toFloat() ?: 0f,
                            segmentDistanceKm = (doc.get("segmentDistanceKm") as? Number)?.toDouble() ?: 0.0,
                            recordedAtMillis = recordedAt,
                            dayKey = doc.getString("dayKey") ?: TimeUtils.todayKey(recordedAt),
                            isSynced = true
                        )
                    )
                    pulled++
                }
            }
        }.onFailure { err -> CrashReporter.logBreadcrumb(TAG, "Pull gps_route_points skipped: ${err.message}") }

        runCatching {
            val visitQuery = if (isOwner) {
                shopDoc.collection("customer_visits")
            } else {
                shopDoc.collection("customer_visits").whereEqualTo("userId", uid)
            }
            val remoteVisits = visitQuery.get().await()
            for (doc in remoteVisits.documents) {
                val remoteId = doc.getString("remoteId")?.ifBlank { doc.id } ?: doc.id
                val existing = localDb.customerVisitDao().findByRemoteId(doc.id)
                    ?: localDb.customerVisitDao().findByRemoteId(remoteId)
                val remoteUpdated = (doc.get("updatedAtMillis") as? Number)?.toLong()
                    ?: (doc.get("updatedAt") as? Timestamp)?.toDate()?.time
                    ?: 0L
                val depRaw = (doc.get("departureMillis") as? Number)?.toLong() ?: 0L
                val departureMillis = if (depRaw > 0L) depRaw else null
                when (SyncConflictResolver.resolveMutableConflict(existing?.isSynced, existing?.updatedAt ?: 0L, remoteUpdated)) {
                    ConflictOutcome.INSERT_REMOTE -> {
                        val arrival = (doc.get("arrivalMillis") as? Number)?.toLong() ?: System.currentTimeMillis()
                        localDb.customerVisitDao().insert(
                            CustomerVisitEntity(
                                remoteId = doc.id,
                                tripId = (doc.get("tripId") as? Number)?.toLong() ?: 0L,
                                userId = doc.getString("userId") ?: "",
                                userName = doc.getString("userName") ?: "Agent",
                                customerId = (doc.get("customerId") as? Number)?.toLong() ?: 0L,
                                customerRemoteId = doc.getString("customerRemoteId") ?: "",
                                customerName = doc.getString("customerName") ?: "Client",
                                customerZone = doc.getString("customerZone") ?: "",
                                checkInLat = (doc.get("checkInLat") as? Number)?.toDouble() ?: TimeUtils.GOLF_ISTM_LAT,
                                checkInLng = (doc.get("checkInLng") as? Number)?.toDouble() ?: TimeUtils.GOLF_ISTM_LNG,
                                checkOutLat = (doc.get("checkOutLat") as? Number)?.toDouble(),
                                checkOutLng = (doc.get("checkOutLng") as? Number)?.toDouble(),
                                arrivalMillis = arrival,
                                departureMillis = departureMillis,
                                distanceFromCustomerMeters = (doc.get("distanceFromCustomerMeters") as? Number)?.toDouble() ?: 0.0,
                                outcome = doc.getString("outcome") ?: VisitOutcome.IN_PROGRESS,
                                note = doc.getString("note") ?: "",
                                dayKey = doc.getString("dayKey") ?: TimeUtils.todayKey(arrival),
                                isSynced = true,
                                updatedAt = remoteUpdated.takeIf { it > 0L } ?: arrival
                            )
                        )
                        pulled++
                    }
                    ConflictOutcome.UPDATE_FROM_CLOUD -> if (existing != null) {
                        localDb.customerVisitDao().update(
                            existing.copy(
                                checkOutLat = (doc.get("checkOutLat") as? Number)?.toDouble() ?: existing.checkOutLat,
                                checkOutLng = (doc.get("checkOutLng") as? Number)?.toDouble() ?: existing.checkOutLng,
                                departureMillis = departureMillis ?: existing.departureMillis,
                                outcome = doc.getString("outcome") ?: existing.outcome,
                                note = doc.getString("note") ?: existing.note,
                                updatedAt = remoteUpdated,
                                isSynced = true,
                                remoteId = existing.remoteId.ifBlank { doc.id }
                            )
                        )
                        pulled++
                    }
                    ConflictOutcome.KEEP_LOCAL -> Unit
                }
            }
        }.onFailure { err -> CrashReporter.logBreadcrumb(TAG, "Pull customer_visits skipped: ${err.message}") }

        runCatching {
            val scheduleQuery = if (isOwner) {
                shopDoc.collection("installment_schedules")
            } else {
                shopDoc.collection("installment_schedules").whereEqualTo("userId", uid)
            }
            val remoteSchedules = scheduleQuery.get().await()
            for (doc in remoteSchedules.documents) {
                val remoteId = doc.getString("remoteId")?.ifBlank { doc.id } ?: doc.id
                val existing = localDb.installmentScheduleDao().findByRemoteId(doc.id)
                    ?: localDb.installmentScheduleDao().findByRemoteId(remoteId)
                val remoteUpdated = (doc.get("updatedAtMillis") as? Number)?.toLong()
                    ?: (doc.get("updatedAt") as? Timestamp)?.toDate()?.time
                    ?: 0L
                val saleRemoteId = doc.getString("saleRemoteId").orEmpty()
                val resolvedSale = if (saleRemoteId.isNotBlank()) localDb.saleDao().findByRemoteId(saleRemoteId) else null
                val resolvedSaleId = resolvedSale?.id ?: ((doc.get("saleId") as? Number)?.toLong() ?: 0L)
                val customerRemoteId = doc.getString("customerRemoteId").orEmpty()
                val resolvedCustomer = if (customerRemoteId.isNotBlank()) localDb.customerDao().findByRemoteId(customerRemoteId) else null
                val resolvedCustomerId = resolvedCustomer?.id ?: resolvedSale?.customerId ?: ((doc.get("customerId") as? Number)?.toLong() ?: 0L)
                if (resolvedSaleId <= 0L || resolvedCustomerId <= 0L) continue

                when (SyncConflictResolver.resolveMutableConflict(existing?.isSynced, existing?.updatedAt ?: 0L, remoteUpdated)) {
                    ConflictOutcome.INSERT_REMOTE -> {
                        val dueDate = (doc.get("dueDate") as? Number)?.toLong() ?: continue
                        val amountDue = (doc.get("amountDue") as? Number)?.toDouble() ?: continue
                        val originalDue = (doc.get("originalDueDate") as? Number)?.toLong()?.takeIf { it > 0L } ?: dueDate
                        localDb.installmentScheduleDao().insert(
                            InstallmentScheduleEntity(
                                remoteId = doc.id,
                                saleId = resolvedSaleId,
                                customerId = resolvedCustomerId,
                                invoiceNumber = doc.getString("invoiceNumber")?.ifBlank { "#KN-$resolvedSaleId" } ?: "#KN-$resolvedSaleId",
                                installmentNumber = (doc.get("installmentNumber") as? Number)?.toInt() ?: 1,
                                dueDate = dueDate,
                                originalDueDate = originalDue,
                                amountDue = amountDue,
                                amountPaid = (doc.get("amountPaid") as? Number)?.toDouble() ?: 0.0,
                                currency = doc.getString("currency") ?: CurrencyCode.USD,
                                status = doc.getString("status") ?: InstallmentScheduleStatus.UPCOMING,
                                paidAt = (doc.get("paidAt") as? Number)?.toLong() ?: 0L,
                                rescheduleReason = doc.getString("rescheduleReason") ?: "",
                                rescheduledBy = doc.getString("rescheduledBy") ?: "",
                                updatedAt = remoteUpdated.takeIf { it > 0L } ?: System.currentTimeMillis(),
                                isSynced = true
                            )
                        )
                        pulled++
                    }
                    ConflictOutcome.UPDATE_FROM_CLOUD -> if (existing != null) {
                        localDb.installmentScheduleDao().update(
                            existing.copy(
                                dueDate = (doc.get("dueDate") as? Number)?.toLong() ?: existing.dueDate,
                                originalDueDate = (doc.get("originalDueDate") as? Number)?.toLong()?.takeIf { it > 0L } ?: existing.originalDueDate,
                                amountPaid = maxOf(existing.amountPaid, (doc.get("amountPaid") as? Number)?.toDouble() ?: 0.0),
                                status = doc.getString("status") ?: existing.status,
                                paidAt = maxOf(existing.paidAt, (doc.get("paidAt") as? Number)?.toLong() ?: 0L),
                                rescheduleReason = doc.getString("rescheduleReason") ?: existing.rescheduleReason,
                                rescheduledBy = doc.getString("rescheduledBy") ?: existing.rescheduledBy,
                                updatedAt = remoteUpdated,
                                isSynced = true,
                                remoteId = existing.remoteId.ifBlank { doc.id }
                            )
                        )
                        pulled++
                    }
                    ConflictOutcome.KEEP_LOCAL -> Unit
                }
            }
        }.onFailure { err -> CrashReporter.logBreadcrumb(TAG, "Pull installment_schedules skipped: ${err.message}") }

        runCatching {
            val reminderQuery = if (isOwner) {
                shopDoc.collection("installment_reminders")
            } else {
                shopDoc.collection("installment_reminders").whereEqualTo("userId", uid)
            }
            val remoteReminders = reminderQuery.get().await()
            for (doc in remoteReminders.documents) {
                val dedupKey = doc.getString("dedupKey")?.takeIf { it.isNotBlank() } ?: continue
                val remoteId = doc.getString("remoteId")?.ifBlank { doc.id } ?: doc.id
                val existing = localDb.installmentReminderDao().findByDedupKey(dedupKey)
                    ?: localDb.installmentReminderDao().findByRemoteId(doc.id)
                    ?: localDb.installmentReminderDao().findByRemoteId(remoteId)
                val remoteUpdated = (doc.get("updatedAtMillis") as? Number)?.toLong()
                    ?: (doc.get("updatedAt") as? Timestamp)?.toDate()?.time
                    ?: 0L
                val saleRemoteId = doc.getString("saleRemoteId").orEmpty()
                val resolvedSale = if (saleRemoteId.isNotBlank()) localDb.saleDao().findByRemoteId(saleRemoteId) else null
                val resolvedSaleId = resolvedSale?.id ?: ((doc.get("saleId") as? Number)?.toLong() ?: 0L)
                val scheduleRemoteId = doc.getString("scheduleRemoteId").orEmpty()
                val resolvedSchedule = if (scheduleRemoteId.isNotBlank()) localDb.installmentScheduleDao().findByRemoteId(scheduleRemoteId) else null
                val resolvedScheduleId = resolvedSchedule?.id ?: ((doc.get("scheduleId") as? Number)?.toLong() ?: 0L)
                if (resolvedSaleId <= 0L) continue

                when (SyncConflictResolver.resolveMutableConflict(existing?.isSynced, existing?.updatedAt ?: 0L, remoteUpdated)) {
                    ConflictOutcome.INSERT_REMOTE -> {
                        val created = (doc.get("createdAtMillis") as? Number)?.toLong() ?: System.currentTimeMillis()
                        localDb.installmentReminderDao().insertIgnore(
                            InstallmentReminderEntity(
                                remoteId = doc.id,
                                dedupKey = dedupKey,
                                saleId = resolvedSaleId,
                                invoiceNumber = doc.getString("invoiceNumber")?.ifBlank { "#KN-$resolvedSaleId" } ?: "#KN-$resolvedSaleId",
                                scheduleId = resolvedScheduleId,
                                installmentNumber = (doc.get("installmentNumber") as? Number)?.toInt() ?: 1,
                                customerId = resolvedSale?.customerId ?: ((doc.get("customerId") as? Number)?.toLong() ?: 0L),
                                customerName = doc.getString("customerName") ?: "Client",
                                customerPhone = doc.getString("customerPhone") ?: "",
                                currency = doc.getString("currency") ?: CurrencyCode.USD,
                                installmentAmount = (doc.get("installmentAmount") as? Number)?.toDouble() ?: 0.0,
                                remainingBalance = (doc.get("remainingBalance") as? Number)?.toDouble() ?: 0.0,
                                dueDate = (doc.get("dueDate") as? Number)?.toLong() ?: created,
                                triggerType = doc.getString("triggerType") ?: ReminderTriggerType.D_0,
                                messageFr = doc.getString("messageFr") ?: "",
                                channelMode = doc.getString("channelMode") ?: ReminderChannelMode.WHATSAPP_MANUAL,
                                status = doc.getString("status") ?: ReminderDispatchStatus.PENDING_MANUAL,
                                providerMessageId = doc.getString("providerMessageId") ?: "",
                                failureReason = doc.getString("failureReason") ?: "",
                                scheduledDayKey = doc.getString("scheduledDayKey") ?: TimeUtils.todayKey(created),
                                sentAtMillis = (doc.get("sentAtMillis") as? Number)?.toLong() ?: 0L,
                                createdAt = created,
                                updatedAt = remoteUpdated.takeIf { it > 0L } ?: created,
                                isSynced = true
                            )
                        )
                        pulled++
                    }
                    ConflictOutcome.UPDATE_FROM_CLOUD -> if (existing != null) {
                        localDb.installmentReminderDao().update(
                            existing.copy(
                                channelMode = doc.getString("channelMode") ?: existing.channelMode,
                                status = doc.getString("status") ?: existing.status,
                                providerMessageId = doc.getString("providerMessageId")?.ifBlank { existing.providerMessageId } ?: existing.providerMessageId,
                                failureReason = doc.getString("failureReason") ?: existing.failureReason,
                                sentAtMillis = maxOf(existing.sentAtMillis, (doc.get("sentAtMillis") as? Number)?.toLong() ?: 0L),
                                updatedAt = remoteUpdated,
                                isSynced = true,
                                remoteId = existing.remoteId.ifBlank { doc.id }
                            )
                        )
                        pulled++
                    }
                    ConflictOutcome.KEEP_LOCAL -> Unit
                }
            }
        }.onFailure { err -> CrashReporter.logBreadcrumb(TAG, "Pull installment_reminders skipped: ${err.message}") }

        return pulled
    }

    fun observeLiveVehicles(): Flow<List<FleetVehicleEntity>> = callbackFlow {
        var registration: ListenerRegistration? = null
        try {
            val user = getAuthOrNull()?.currentUser
            val db = if (user != null) getFirestoreOrNull() else null
            val shopId = getActiveShopId()
            if (user == null || db == null || shopId == null) {
                trySend(emptyList())
                close()
                return@callbackFlow
            }
            val path = "shops/$shopId/vehicles"
            registration = db.collection("shops").document(shopId)
                .collection("vehicles")
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        handleFirestoreError(error, OperationType.LIST, path)
                        trySend(emptyList())
                        return@addSnapshotListener
                    }
                    val list = snapshot?.documents?.mapNotNull { doc ->
                        runCatching {
                            val name = doc.getString("name")?.takeIf { it.isNotBlank() } ?: return@runCatching null
                            FleetVehicleEntity(
                                id = (doc.get("localId") as? Number)?.toLong() ?: 0L,
                                remoteId = doc.id,
                                name = name,
                                plateNumber = doc.getString("plateNumber") ?: "",
                                driverUid = doc.getString("driverUid") ?: "",
                                driverName = doc.getString("driverName") ?: "",
                                status = doc.getString("status") ?: FleetVehicleStatus.IDLE,
                                lastLat = (doc.get("lastLat") as? Number)?.toDouble() ?: TimeUtils.GOLF_ISTM_LAT,
                                lastLng = (doc.get("lastLng") as? Number)?.toDouble() ?: TimeUtils.GOLF_ISTM_LNG,
                                speedKmh = (doc.get("speedKmh") as? Number)?.toDouble() ?: 0.0,
                                lastUpdatedMillis = (doc.get("lastUpdatedMillis") as? Number)?.toLong() ?: 0L,
                                isSynced = true,
                                updatedAt = (doc.get("updatedAtMillis") as? Number)?.toLong() ?: 0L
                            )
                        }.getOrNull()
                    } ?: emptyList()
                    trySend(list)
                }
        } catch (t: Throwable) {
            CrashReporter.logBreadcrumb(TAG, "observeLiveVehicles skipped: ${t.message}")
            trySend(emptyList())
            close()
        }
        awaitClose {
            runCatching { registration?.remove() }
        }
    }

    fun observeLiveActiveTrips(isOwner: Boolean): Flow<List<FleetTripEntity>> = callbackFlow {
        var registration: ListenerRegistration? = null
        try {
            val user = getAuthOrNull()?.currentUser
            val db = if (user != null) getFirestoreOrNull() else null
            val shopId = getActiveShopId()
            if (user == null || db == null || shopId == null) {
                trySend(emptyList())
                close()
                return@callbackFlow
            }
            val path = "shops/$shopId/fleet_trips"
            val baseCol = db.collection("shops").document(shopId).collection("fleet_trips")
            val query = if (isOwner) {
                baseCol.whereEqualTo("status", FleetTripStatus.ACTIVE)
            } else {
                baseCol.whereEqualTo("userId", user.uid).whereEqualTo("status", FleetTripStatus.ACTIVE)
            }
            registration = query.addSnapshotListener { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.LIST, path)
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = snapshot?.documents?.mapNotNull { doc ->
                    runCatching {
                        val startMillis = (doc.get("startMillis") as? Number)?.toLong() ?: return@runCatching null
                        FleetTripEntity(
                            id = (doc.get("localId") as? Number)?.toLong() ?: 0L,
                            remoteId = doc.id,
                            userId = doc.getString("userId") ?: "",
                            userName = doc.getString("userName") ?: "Agent",
                            vehicleId = (doc.get("vehicleId") as? Number)?.toLong() ?: 0L,
                            vehicleName = doc.getString("vehicleName") ?: "",
                            dayKey = doc.getString("dayKey") ?: TimeUtils.todayKey(startMillis),
                            startMillis = startMillis,
                            endMillis = (doc.get("endMillis") as? Number)?.toLong()?.takeIf { it > 0L },
                            status = doc.getString("status") ?: FleetTripStatus.ACTIVE,
                            totalDistanceKm = (doc.get("totalDistanceKm") as? Number)?.toDouble() ?: 0.0,
                            routePointCount = (doc.get("routePointCount") as? Number)?.toInt() ?: 0,
                            visitCount = (doc.get("visitCount") as? Number)?.toInt() ?: 0,
                            consentAcceptedAtMillis = (doc.get("consentAcceptedAtMillis") as? Number)?.toLong() ?: startMillis,
                            startLat = (doc.get("startLat") as? Number)?.toDouble() ?: 0.0,
                            startLng = (doc.get("startLng") as? Number)?.toDouble() ?: 0.0,
                            lastLat = (doc.get("lastLat") as? Number)?.toDouble() ?: 0.0,
                            lastLng = (doc.get("lastLng") as? Number)?.toDouble() ?: 0.0,
                            isSynced = true,
                            updatedAt = (doc.get("updatedAtMillis") as? Number)?.toLong() ?: startMillis
                        )
                    }.getOrNull()
                } ?: emptyList()
                trySend(list)
            }
        } catch (t: Throwable) {
            CrashReporter.logBreadcrumb(TAG, "observeLiveActiveTrips skipped: ${t.message}")
            trySend(emptyList())
            close()
        }
        awaitClose {
            runCatching { registration?.remove() }
        }
    }

    fun getSavedPendingShopId(uid: String): String {
        if (uid.isBlank()) return "kasa_kolwezi_main"
        return runCatching {
            KasaPreferences.get(context)
                .getString("pending_request_shop_$uid", null)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
        }.getOrNull() ?: "kasa_kolwezi_main"
    }

    fun savePendingShopId(uid: String, shopId: String) {
        if (uid.isBlank() || shopId.isBlank()) return
        runCatching {
            KasaPreferences.get(context).edit()
                .putString("pending_request_shop_$uid", shopId.trim())
                .apply()
        }
    }

    private fun docToAccessRequestRecord(doc: com.google.firebase.firestore.DocumentSnapshot): AccessRequestRecord? {
        if (!doc.exists()) return null
        val uid = doc.getString("uid")?.takeIf { it.isNotBlank() } ?: doc.id
        val status = doc.getString("status")?.uppercase()?.takeIf { it.isNotBlank() } ?: AccessRequestStatus.PENDING
        return AccessRequestRecord(
            uid = uid,
            email = doc.getString("email") ?: "",
            shopId = doc.getString("shopId") ?: "",
            fullName = doc.getString("fullName") ?: "",
            phone = doc.getString("phone") ?: "",
            requestedRole = doc.getString("requestedRole") ?: "agent",
            assignedRole = doc.getString("assignedRole") ?: "",
            note = doc.getString("note") ?: "",
            status = status,
            rejectionReason = doc.getString("rejectionReason") ?: "",
            createdAtMillis = (doc.get("createdAt") as? Timestamp)?.toDate()?.time ?: 0L,
            updatedAtMillis = (doc.get("updatedAt") as? Timestamp)?.toDate()?.time ?: 0L,
            resolvedAtMillis = (doc.get("resolvedAt") as? Timestamp)?.toDate()?.time ?: 0L
        )
    }

    fun observeShopAccessRequests(): Flow<List<AccessRequestRecord>> = callbackFlow {
        var registration: ListenerRegistration? = null
        try {
            val user = getAuthOrNull()?.currentUser
            val db = if (user != null) getFirestoreOrNull() else null
            val claims = if (user != null) KasaFirebaseService.resolveShopClaims(context, forceRefresh = false) else null
            val shopId = claims?.shopId
            if (user == null || db == null || shopId.isNullOrBlank() || claims.role != "owner") {
                trySend(emptyList())
                close()
                return@callbackFlow
            }

            val path = "shops/$shopId/access_requests"
            registration = db.collection("shops").document(shopId)
                .collection("access_requests")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        handleFirestoreError(error, OperationType.LIST, path)
                        trySend(emptyList())
                        return@addSnapshotListener
                    }
                    val list = snapshot?.documents?.mapNotNull { docToAccessRequestRecord(it) } ?: emptyList()
                    trySend(list)
                }
        } catch (t: Throwable) {
            CrashReporter.logBreadcrumb(TAG, "observeShopAccessRequests skipped: ${t.message}")
            trySend(emptyList())
            close()
        }
        awaitClose {
            runCatching { registration?.remove() }
        }
    }

    suspend fun fetchMyAccessRequest(shopId: String): AccessRequestRecord? = withContext(Dispatchers.IO) {
        val cleanShopId = shopId.trim()
        if (cleanShopId.isBlank()) return@withContext null
        val user = getAuthOrNull()?.currentUser ?: return@withContext null
        val db = getFirestoreOrNull() ?: return@withContext null
        val path = "shops/$cleanShopId/access_requests/${user.uid}"
        try {
            val snap = db.collection("shops").document(cleanShopId)
                .collection("access_requests").document(user.uid)
                .get()
                .await()
            docToAccessRequestRecord(snap)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            null
        }
    }

    suspend fun submitAccessRequest(
        shopId: String,
        fullName: String,
        phone: String,
        requestedRole: String,
        note: String
    ): Result<AccessRequestRecord> = withContext(Dispatchers.IO) {
        val cleanShopId = shopId.trim()
        if (!Regex("^[A-Za-z0-9_-]{1,64}$").matches(cleanShopId)) {
            return@withContext Result.failure(IllegalArgumentException("Identifiant boutique invalide (ex: kasa_kolwezi_main)."))
        }
        val cleanName = fullName.trim().take(100)
        if (cleanName.length < 2) {
            return@withContext Result.failure(IllegalArgumentException("Nom complet requis (min. 2 caractères)."))
        }
        if (!isOnline()) {
            return@withContext Result.failure(IllegalStateException("Appareil hors ligne. Connexion requise pour envoyer la demande."))
        }
        val user = getAuthOrNull()?.currentUser
            ?: return@withContext Result.failure(IllegalStateException("Connexion Google requise."))

        val cleanPhone = phone.trim().take(40)
        val cleanRole = if (requestedRole == "owner") "owner" else "agent"
        val cleanNote = note.trim().take(200)
        savePendingShopId(user.uid, cleanShopId)

        val now = System.currentTimeMillis()
        val functions = getFunctionsOrNull()
        if (functions != null) {
            val fnOutcome = runCatching {
                functions.getHttpsCallable("submitAccessRequest").call(
                    hashMapOf(
                        "shopId" to cleanShopId,
                        "fullName" to cleanName,
                        "phone" to cleanPhone,
                        "requestedRole" to cleanRole,
                        "note" to cleanNote
                    )
                ).await()
            }
            if (fnOutcome.isSuccess) {
                return@withContext Result.success(
                    fetchMyAccessRequest(cleanShopId) ?: AccessRequestRecord(
                        uid = user.uid,
                        email = user.email.orEmpty(),
                        shopId = cleanShopId,
                        fullName = cleanName,
                        phone = cleanPhone,
                        requestedRole = cleanRole,
                        note = cleanNote,
                        status = AccessRequestStatus.PENDING,
                        createdAtMillis = now,
                        updatedAtMillis = now
                    )
                )
            }
            val fnErr = fnOutcome.exceptionOrNull()
            if (fnErr is CancellationException) throw fnErr
            val code = (fnErr as? FirebaseFunctionsException)?.code
            if (code != FirebaseFunctionsException.Code.NOT_FOUND &&
                code != FirebaseFunctionsException.Code.UNAVAILABLE
            ) {
                val friendly = fnErr?.let { mapFunctionsError(it) } ?: "Erreur d'envoi de la demande."
                return@withContext Result.failure(Exception(friendly, fnErr))
            }
        }

        // Authorized fallback write directly to own PENDING access_requests/{uid} doc per firestore.rules
        val db = getFirestoreOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Cloud Firestore indisponible."))
        val path = "shops/$cleanShopId/access_requests/${user.uid}"
        try {
            val docRef = db.collection("shops").document(cleanShopId)
                .collection("access_requests").document(user.uid)
            val existing = docRef.get().await()
            val payload = hashMapOf<String, Any>(
                "uid" to user.uid,
                "email" to (user.email ?: ""),
                "shopId" to cleanShopId,
                "fullName" to cleanName,
                "phone" to cleanPhone,
                "requestedRole" to cleanRole,
                "note" to cleanNote,
                "status" to AccessRequestStatus.PENDING,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (existing.exists()) {
                val createdAtVal = existing.get("createdAt")
                if (createdAtVal != null) {
                    payload["createdAt"] = createdAtVal
                } else {
                    payload["createdAt"] = FieldValue.serverTimestamp()
                }
            } else {
                payload["createdAt"] = FieldValue.serverTimestamp()
            }
            docRef.set(payload).await()
            Result.success(
                fetchMyAccessRequest(cleanShopId) ?: AccessRequestRecord(
                    uid = user.uid,
                    email = user.email.orEmpty(),
                    shopId = cleanShopId,
                    fullName = cleanName,
                    phone = cleanPhone,
                    requestedRole = cleanRole,
                    note = cleanNote,
                    status = AccessRequestStatus.PENDING,
                    createdAtMillis = now,
                    updatedAtMillis = now
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun resolveAccessRequest(
        targetUid: String,
        decision: String,
        assignedRole: String,
        reason: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanTarget = targetUid.trim()
        if (cleanTarget.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("UID utilisateur manquant."))
        }
        if (!isOnline()) {
            return@withContext Result.failure(IllegalStateException("Appareil hors ligne. Connexion requise pour valider."))
        }
        getAuthOrNull()?.currentUser
            ?: return@withContext Result.failure(IllegalStateException("Connexion Google requise."))
        val claims = KasaFirebaseService.resolveShopClaims(context, forceRefresh = false)
        val shopId = claims?.shopId
        if (shopId.isNullOrBlank() || claims.role != "owner") {
            return@withContext Result.failure(IllegalStateException("Seul le propriétaire de la boutique peut valider cette liste."))
        }
        val functions = getFunctionsOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Cloud Functions indisponible."))

        try {
            val safeDecision = if (decision.equals(AccessRequestStatus.REJECTED, ignoreCase = true)) {
                AccessRequestStatus.REJECTED
            } else {
                AccessRequestStatus.APPROVED
            }
            val safeRole = if (assignedRole == "owner") "owner" else "agent"
            functions.getHttpsCallable("resolveAccessRequest").call(
                hashMapOf(
                    "shopId" to shopId,
                    "targetUid" to cleanTarget,
                    "decision" to safeDecision,
                    "assignedRole" to safeRole,
                    "reason" to reason.trim().take(200)
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val friendly = mapFunctionsError(e)
            CrashReporter.logBreadcrumb(TAG, "resolveAccessRequest error: $friendly")
            Result.failure(Exception(friendly, e))
        }
    }

    suspend fun assignUserRoleDirect(targetUid: String, role: String): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanUid = targetUid.trim()
        if (cleanUid.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Veuillez saisir un UID valide."))
        }
        if (!isOnline()) {
            return@withContext Result.failure(IllegalStateException("Connexion Internet requise pour assigner un rôle."))
        }
        getAuthOrNull()?.currentUser
            ?: return@withContext Result.failure(IllegalStateException("Connexion Google requise."))
        val claims = KasaFirebaseService.resolveShopClaims(context, forceRefresh = false)
        val shopId = claims?.shopId
        if (shopId.isNullOrBlank() || claims.role != "owner") {
            return@withContext Result.failure(IllegalStateException("Action réservée au Propriétaire (OWNER)."))
        }
        val functions = getFunctionsOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Cloud Functions indisponible."))

        try {
            val safeRole = if (role == "owner") "owner" else "agent"
            functions.getHttpsCallable("setUserRole").call(
                hashMapOf(
                    "uid" to cleanUid,
                    "shopId" to shopId,
                    "role" to safeRole
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val friendly = mapFunctionsError(e)
            CrashReporter.logBreadcrumb(TAG, "assignUserRoleDirect error: $friendly")
            Result.failure(Exception(friendly, e))
        }
    }
}
