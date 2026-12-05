package com.example.data.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.core.AppErrorLogger
import com.example.core.CrashReporter
import com.example.data.OperationType
import com.example.data.firebase.KasaFirebaseService
import com.example.data.handleFirestoreError
import com.example.data.local.CashReconciliationEntity
import com.example.data.local.ChatEntity
import com.example.data.local.CurrencyCode
import com.example.data.local.CurrencyExchangeEntity
import com.example.data.local.CustomerEntity
import com.example.data.local.CustomerSource
import com.example.data.local.CustomerStatus
import com.example.data.local.ExpenseCategory
import com.example.data.local.ExpenseEntity
import com.example.data.local.KasaDatabase
import com.example.data.local.PaymentEntity
import com.example.data.local.ProductCategory
import com.example.data.local.ProductEntity
import com.example.data.local.SaleEntity
import com.example.data.local.SaleType
import com.example.data.local.WorkShiftEntity
import com.google.firebase.FirebaseApp
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlin.random.Random

private const val TAG = "FirebaseSyncManager"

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
    val pulledRemoteRecords: Int = 0,
    val syncedAtMillis: Long = System.currentTimeMillis()
) {
    val totalSynced: Int
        get() = syncedCustomers + syncedProducts + syncedSales + syncedPayments + syncedExpenses +
            syncedChatMessages + syncedWorkShifts + syncedReconciliations +
            syncedCurrencyExchanges + syncedStockMovements + pulledRemoteRecords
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
    val createdAtMillis: Long
)

class FirebaseSyncManager(
    private val context: Context,
    private val localDb: KasaDatabase
) {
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
                                createdAtMillis = createdAt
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
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isOnline()) return@withContext Result.failure(IllegalStateException("Mode hors-ligne · Enregistré localement"))
        val user = getAuthOrNull()?.currentUser
            ?: return@withContext Result.failure(IllegalStateException("Non connecté à Google"))
        val db = getFirestoreOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Cloud indisponible"))
        val shopId = getActiveShopId()
            ?: return@withContext Result.failure(IllegalStateException("Boutique non assignée"))

        val msgId = "msg_${System.currentTimeMillis()}_${Random.nextInt(100, 999)}"
        val path = "shops/$shopId/chat_messages/$msgId"
        try {
            val cleanText = text.trim()
            require(cleanText.isNotEmpty()) { "Message vide" }
            val claims = KasaFirebaseService.resolveShopClaims(context, forceRefresh = false)
            val resolvedRole = when (claims?.role) {
                "owner" -> "OWNER"
                "agent" -> "AGENT"
                else -> if (senderRole == "OWNER") "OWNER" else "AGENT"
            }
            db.collection("shops").document(shopId)
                .collection("chat_messages").document(msgId)
                .set(
                    mapOf(
                        "senderId" to user.uid,
                        "senderRole" to resolvedRole,
                        "senderName" to senderName.trim().ifBlank { resolvedRole }.take(80),
                        "text" to cleanText.take(1000),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun syncPendingData(): Result<SyncReport> = withContext(Dispatchers.IO) {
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

        var currentPath = "shops/$shopId"
        try {
            val shopDoc = db.collection("shops").document(shopId)
            val claims = KasaFirebaseService.resolveShopClaims(context, forceRefresh = false)
            val isOwner = claims?.role == "owner"

            val unsyncedCustomers = localDb.customerDao().getUnsynced()
            for (c in unsyncedCustomers) {
                val docRef = shopDoc.collection("customers").document("cust_${c.id}")
                currentPath = docRef.path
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
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } else {
                    docRef.set(
                        mapOf(
                            "userId" to user.uid,
                            "localId" to c.id,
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
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            if (unsyncedCustomers.isNotEmpty()) {
                localDb.customerDao().markSynced(unsyncedCustomers.map { it.id })
            }

            var syncedProductsCount = 0
            val unsyncedProducts = localDb.productDao().getUnsynced()
            if (isOwner) {
                for (p in unsyncedProducts) {
                    val safeCategory = if (p.category in ProductCategory.ALL) p.category else ProductCategory.CUISINE
                    val docRef = shopDoc.collection("products").document("prod_${p.id}")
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
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    } else {
                        docRef.set(
                            mapOf(
                                "userId" to user.uid,
                                "localId" to p.id,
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
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    }
                    syncedProductsCount++
                }
                if (unsyncedProducts.isNotEmpty()) {
                    localDb.productDao().markSynced(unsyncedProducts.map { it.id })
                }
            }

            val unsyncedSales = localDb.saleDao().getUnsynced()
            for (s in unsyncedSales) {
                val docRef = shopDoc.collection("sales").document("sale_${s.id}")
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
            }
            if (unsyncedSales.isNotEmpty()) {
                localDb.saleDao().markSynced(unsyncedSales.map { it.id })
            }

            val unsyncedPayments = localDb.paymentDao().getUnsynced()
            for (pay in unsyncedPayments) {
                val docRef = shopDoc.collection("installments").document("inst_${pay.id}")
                currentPath = docRef.path
                if (!docRef.get().await().exists()) {
                    docRef.set(
                        mapOf(
                            "userId" to user.uid,
                            "localId" to pay.id,
                            "saleId" to pay.saleId,
                            "customerName" to pay.customerName.take(120),
                            "amount" to pay.amount,
                            "discountApplied" to pay.discountApplied,
                            "currency" to if (pay.currency in listOf("USD", "CDF")) pay.currency else "USD",
                            "dayKey" to pay.dayKey,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            if (unsyncedPayments.isNotEmpty()) {
                localDb.paymentDao().markSynced(unsyncedPayments.map { it.id })
            }

            val unsyncedExpenses = localDb.expenseDao().getUnsynced()
            for (exp in unsyncedExpenses) {
                val docRef = shopDoc.collection("expenses").document("exp_${exp.id}")
                currentPath = docRef.path
                if (!docRef.get().await().exists()) {
                    docRef.set(
                        mapOf(
                            "userId" to user.uid,
                            "localId" to exp.id,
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
            }
            if (unsyncedExpenses.isNotEmpty()) {
                localDb.expenseDao().markSynced(unsyncedExpenses.map { it.id })
            }

            val expectedRole = if (isOwner) "OWNER" else "AGENT"
            val unsyncedChats = localDb.chatDao().getUnsynced()
            for (msg in unsyncedChats) {
                val docRef = shopDoc.collection("chat_messages").document("chat_${msg.id}")
                currentPath = docRef.path
                if (!docRef.get().await().exists()) {
                    docRef.set(
                        mapOf(
                            "senderId" to user.uid,
                            "senderRole" to expectedRole,
                            "senderName" to msg.senderName.take(80),
                            "text" to msg.text.take(1000),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            if (unsyncedChats.isNotEmpty()) {
                localDb.chatDao().markSynced(unsyncedChats.map { it.id })
            }

            val unsyncedShifts = localDb.workShiftDao().getUnsynced()
            for (shift in unsyncedShifts) {
                val docRef = shopDoc.collection("work_shifts").document("shift_${shift.id}")
                currentPath = docRef.path
                docRef.set(
                    mapOf(
                        "userId" to user.uid,
                        "localId" to shift.id,
                        "dateKey" to shift.dateKey,
                        "userName" to shift.userName.take(100),
                        "role" to shift.role.take(40),
                        "zone" to shift.zone.take(80),
                        "checkInMillis" to shift.checkInMillis,
                        "checkOutMillis" to (shift.checkOutMillis ?: 0L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            if (unsyncedShifts.isNotEmpty()) {
                localDb.workShiftDao().markSynced(unsyncedShifts.map { it.id })
            }

            val unsyncedRecons = localDb.cashReconciliationDao().getUnsynced()
            for (rec in unsyncedRecons) {
                val docRef = shopDoc.collection("cash_reconciliations").document("recon_${rec.id}")
                currentPath = docRef.path
                if (!docRef.get().await().exists()) {
                    docRef.set(
                        mapOf(
                            "userId" to user.uid,
                            "localId" to rec.id,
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
            }
            if (unsyncedRecons.isNotEmpty()) {
                localDb.cashReconciliationDao().markSynced(unsyncedRecons.map { it.id })
            }

            val unsyncedExchanges = localDb.currencyExchangeDao().getUnsynced()
            for (fx in unsyncedExchanges) {
                val docRef = shopDoc.collection("currency_exchanges").document("fx_${fx.id}")
                currentPath = docRef.path
                if (!docRef.get().await().exists()) {
                    docRef.set(
                        mapOf(
                            "userId" to user.uid,
                            "localId" to fx.id,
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
            }
            if (unsyncedExchanges.isNotEmpty()) {
                localDb.currencyExchangeDao().markSynced(unsyncedExchanges.map { it.id })
            }

            val unsyncedMovements = localDb.stockMovementDao().getUnsynced()
            for (mv in unsyncedMovements) {
                val docRef = shopDoc.collection("stock_movements").document("sm_${mv.id}")
                currentPath = docRef.path
                if (!docRef.get().await().exists()) {
                    docRef.set(
                        mapOf(
                            "userId" to user.uid,
                            "localId" to mv.id,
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
            }
            if (unsyncedMovements.isNotEmpty()) {
                localDb.stockMovementDao().markSynced(unsyncedMovements.map { it.id })
            }

            val pulledCount = pullRemoteUpdates(shopDoc)

            val report = SyncReport(
                syncedCustomers = unsyncedCustomers.size,
                syncedProducts = syncedProductsCount,
                syncedSales = unsyncedSales.size,
                syncedPayments = unsyncedPayments.size,
                syncedExpenses = unsyncedExpenses.size,
                syncedChatMessages = unsyncedChats.size,
                syncedWorkShifts = unsyncedShifts.size,
                syncedReconciliations = unsyncedRecons.size,
                syncedCurrencyExchanges = unsyncedExchanges.size,
                syncedStockMovements = unsyncedMovements.size,
                pulledRemoteRecords = pulledCount,
                syncedAtMillis = System.currentTimeMillis()
            )
            KasaFirebaseService.trackCloudSync(
                context = context,
                success = true,
                syncedCount = report.totalSynced
            )
            Result.success(report)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, currentPath)
            AppErrorLogger.logNonFatal(TAG, "Cloud sync error at $currentPath", e)
            KasaFirebaseService.trackCloudSync(
                context = context,
                success = false,
                syncedCount = 0,
                errorType = e.javaClass.simpleName
            )
            Result.failure(e)
        }
    }

    private suspend fun pullRemoteUpdates(shopDoc: DocumentReference): Int {
        var pulled = 0
        runCatching {
            val remoteCustomers = shopDoc.collection("customers").get().await()
            val localCustomers = localDb.customerDao().getAllNow()
            val byId = localCustomers.associateBy { it.id }
            for (doc in remoteCustomers.documents) {
                val localId = (doc.get("localId") as? Number)?.toLong() ?: 0L
                val name = doc.getString("name")?.takeIf { it.isNotBlank() } ?: continue
                val existing = if (localId > 0L) byId[localId] else localCustomers.firstOrNull {
                    it.name.equals(name, ignoreCase = true) && it.phone == (doc.getString("phone") ?: "")
                }
                if (existing == null) {
                    localDb.customerDao().insert(
                        CustomerEntity(
                            name = name,
                            phone = doc.getString("phone") ?: "",
                            address = doc.getString("address") ?: "Kolwezi",
                            zone = doc.getString("zone") ?: "",
                            notes = doc.getString("notes") ?: "",
                            gpsLat = (doc.get("gpsLat") as? Number)?.toDouble() ?: -10.7167,
                            gpsLng = (doc.get("gpsLng") as? Number)?.toDouble() ?: 25.4667,
                            source = doc.getString("source") ?: CustomerSource.WHATSAPP,
                            status = doc.getString("status") ?: CustomerStatus.ACTIVE,
                            loyaltyPoints = (doc.get("loyaltyPoints") as? Number)?.toInt() ?: 0,
                            isSynced = true,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    pulled++
                }
            }
        }
        runCatching {
            val remoteProducts = shopDoc.collection("products").get().await()
            val localProducts = localDb.productDao().getAllNow()
            val byId = localProducts.associateBy { it.id }
            for (doc in remoteProducts.documents) {
                val localId = (doc.get("localId") as? Number)?.toLong() ?: 0L
                val name = doc.getString("name")?.takeIf { it.isNotBlank() } ?: continue
                val existing = if (localId > 0L) byId[localId] else localProducts.firstOrNull {
                    it.name.equals(name, ignoreCase = true)
                }
                if (existing == null) {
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
                            isSynced = true,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    pulled++
                }
            }
        }
        runCatching {
            val remoteChats = shopDoc.collection("chat_messages").get().await()
            for (doc in remoteChats.documents) {
                if (localDb.chatDao().findByRemoteId(doc.id) == null) {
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
        }
        return pulled
    }
}
