package com.example.data.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.core.CrashReporter
import com.example.data.OperationType
import com.example.data.handleFirestoreError
import com.example.data.local.KasaDatabase
import com.example.data.local.ProductCategory
import com.google.firebase.FirebaseApp
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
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
    val syncedExpenses: Int
) {
    val totalSynced: Int
        get() = syncedCustomers + syncedProducts + syncedSales + syncedPayments + syncedExpenses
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
    private fun getAuthOrNull(): FirebaseAuth? = runCatching {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        if (FirebaseApp.getApps(context).isEmpty()) return@runCatching null
        FirebaseAuth.getInstance()
    }.onFailure { err ->
        CrashReporter.logBreadcrumb(TAG, "FirebaseAuth unavailable: ${err.message}")
    }.getOrNull()

    private fun getFirestoreOrNull(): FirebaseFirestore? = runCatching {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        if (FirebaseApp.getApps(context).isEmpty()) return@runCatching null
        FirebaseFirestore.getInstance()
    }.onFailure { err ->
        CrashReporter.logBreadcrumb(TAG, "FirebaseFirestore unavailable: ${err.message}")
    }.getOrNull()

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
            db.collection("shops").document(shopId)
                .collection("chat_messages").document(msgId)
                .set(
                    mapOf(
                        "senderId" to user.uid,
                        "senderRole" to if (senderRole == "OWNER") "OWNER" else "AGENT",
                        "senderName" to senderName.trim().ifBlank { senderRole }.take(80),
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
                            "gpsLat" to c.gpsLat,
                            "gpsLng" to c.gpsLng,
                            "source" to c.source.take(50),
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
                            "gpsLat" to c.gpsLat,
                            "gpsLng" to c.gpsLng,
                            "source" to c.source.take(50),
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

            val unsyncedProducts = localDb.productDao().getUnsynced()
            for (p in unsyncedProducts) {
                val safeCategory = if (p.category in ProductCategory.ALL) p.category else ProductCategory.CUISINE
                val docRef = shopDoc.collection("products").document("prod_${p.id}")
                currentPath = docRef.path
                val exists = docRef.get().await().exists()
                if (exists) {
                    docRef.update(
                        mapOf(
                            "name" to p.name.take(120),
                            "category" to safeCategory,
                            "costUsd" to p.costUsd,
                            "costCdf" to p.costCdf,
                            "priceUsd" to p.priceUsd,
                            "priceCdf" to p.priceCdf,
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
                            "category" to safeCategory,
                            "costUsd" to p.costUsd,
                            "costCdf" to p.costCdf,
                            "priceUsd" to p.priceUsd,
                            "priceCdf" to p.priceCdf,
                            "stockQuantity" to p.stockQuantity,
                            "videoUrl" to p.videoUrl.take(500),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            if (unsyncedProducts.isNotEmpty()) {
                localDb.productDao().markSynced(unsyncedProducts.map { it.id })
            }

            val unsyncedSales = localDb.saleDao().getUnsynced()
            for (s in unsyncedSales) {
                val docRef = shopDoc.collection("sales").document("sale_${s.id}")
                currentPath = docRef.path
                val exists = docRef.get().await().exists()
                if (exists) {
                    docRef.update(
                        mapOf(
                            "paidAmount" to s.paidAmount,
                            "remainingAmount" to s.remainingAmount,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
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

            Result.success(
                SyncReport(
                    syncedCustomers = unsyncedCustomers.size,
                    syncedProducts = unsyncedProducts.size,
                    syncedSales = unsyncedSales.size,
                    syncedPayments = unsyncedPayments.size,
                    syncedExpenses = unsyncedExpenses.size
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, currentPath)
            Result.failure(e)
        }
    }
}
