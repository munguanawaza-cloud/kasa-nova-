package com.example.data.firebase

import android.content.Context
import android.os.Build
import android.os.Bundle
import com.example.core.CrashReporter
import com.google.firebase.FirebaseApp
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.firestoreSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

import com.example.R

private const val TAG = "KasaFirebaseService"

data class ShopAuthClaims(
    val uid: String,
    val shopId: String?,
    val role: String?
)

data class FirestoreConnectionConfig(
    val databaseId: String,
    val projectId: String,
    val usesNamedDatabase: Boolean
)

/**
 * Unified Firebase service layer integrating with google-services.json
 * for FirebaseAuth, Cloud Firestore named database (offline persistence enabled),
 * and FirebaseAnalytics for business operational metrics.
 */
object KasaFirebaseService {

    private fun isRobolectric(): Boolean =
        "robolectric".equals(Build.FINGERPRINT, ignoreCase = true)

    fun getConfiguredDatabaseId(appContext: Context): String {
        return runCatching {
            appContext.getString(R.string.firestore_database_id).trim()
        }.getOrDefault("")
    }

    fun getFirestoreConfigDiagnostics(context: Context): FirestoreConnectionConfig {
        val appContext = context.applicationContext
        val dbId = getConfiguredDatabaseId(appContext)
        val projectId = runCatching {
            FirebaseApp.getApps(appContext).firstOrNull()?.options?.projectId
        }.getOrNull().orEmpty()
        return FirestoreConnectionConfig(
            databaseId = dbId,
            projectId = projectId,
            usesNamedDatabase = dbId.isNotBlank() && dbId != "(default)"
        )
    }

    private fun resolveFirestore(appContext: Context): FirebaseFirestore {
        val dbId = getConfiguredDatabaseId(appContext)
        require(dbId.isNotBlank() && dbId != "(default)") {
            "firestore_database_id must specify the provisioned named Firestore database"
        }
        return FirebaseFirestore.getInstance(FirebaseApp.getInstance(), dbId)
    }

    @Suppress("DEPRECATION")
    fun initialize(context: Context) {
        val appContext = context.applicationContext
        if (isRobolectric()) {
            CrashReporter.logBreadcrumb(TAG, "Firebase init skipped in Robolectric test environment")
            return
        }
        runCatching {
            if (FirebaseApp.getApps(appContext).isEmpty()) {
                FirebaseApp.initializeApp(appContext)
            }
            if (FirebaseApp.getApps(appContext).isNotEmpty()) {
                resolveFirestore(appContext).firestoreSettings = firestoreSettings {
                    isPersistenceEnabled = true
                }
                getAnalyticsOrNull(appContext)?.apply {
                    setAnalyticsCollectionEnabled(true)
                    setUserProperty("app_mode", "offline_first")
                }
                CrashReporter.logBreadcrumb(TAG, "Firebase Auth, Firestore named DB persistence, and Analytics initialized")
            }
        }.onFailure { err ->
            CrashReporter.logBreadcrumb(TAG, "Firebase initialization skipped: ${err.message}")
        }
    }

    fun isFirebaseAvailable(context: Context): Boolean {
        return getAuthOrNull(context) != null && getFirestoreOrNull(context) != null
    }

    fun getAuthOrNull(context: Context): FirebaseAuth? {
        if (isRobolectric()) return null
        val appContext = context.applicationContext
        return runCatching {
            if (FirebaseApp.getApps(appContext).isEmpty()) {
                FirebaseApp.initializeApp(appContext)
            }
            if (FirebaseApp.getApps(appContext).isEmpty()) return@runCatching null
            FirebaseAuth.getInstance()
        }.onFailure { err ->
            CrashReporter.logBreadcrumb(TAG, "FirebaseAuth unavailable: ${err.message}")
        }.getOrNull()
    }

    fun getFirestoreOrNull(context: Context): FirebaseFirestore? {
        if (isRobolectric()) return null
        val appContext = context.applicationContext
        return runCatching {
            if (FirebaseApp.getApps(appContext).isEmpty()) {
                FirebaseApp.initializeApp(appContext)
            }
            if (FirebaseApp.getApps(appContext).isEmpty()) return@runCatching null
            resolveFirestore(appContext)
        }.onFailure { err ->
            CrashReporter.logBreadcrumb(TAG, "FirebaseFirestore unavailable: ${err.message}")
        }.getOrNull()
    }

    fun getAnalyticsOrNull(context: Context): FirebaseAnalytics? {
        if (isRobolectric()) return null
        val appContext = context.applicationContext
        return runCatching {
            if (FirebaseApp.getApps(appContext).isEmpty()) {
                FirebaseApp.initializeApp(appContext)
            }
            if (FirebaseApp.getApps(appContext).isEmpty()) return@runCatching null
            FirebaseAnalytics.getInstance(appContext)
        }.onFailure { err ->
            CrashReporter.logBreadcrumb(TAG, "FirebaseAnalytics unavailable: ${err.message}")
        }.getOrNull()
    }

    fun currentUser(context: Context): FirebaseUser? =
        runCatching { getAuthOrNull(context)?.currentUser }.getOrNull()

    fun currentUid(context: Context): String? = currentUser(context)?.uid

    fun observeAuthState(context: Context): Flow<FirebaseUser?> = callbackFlow {
        val auth = getAuthOrNull(context)
        if (auth == null) {
            trySend(null)
            close()
            return@callbackFlow
        }
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            trySend(runCatching { firebaseAuth.currentUser }.getOrNull())
        }
        runCatching {
            auth.addAuthStateListener(listener)
        }.onFailure {
            trySend(null)
            close()
            return@callbackFlow
        }
        awaitClose {
            runCatching { auth.removeAuthStateListener(listener) }
        }
    }

    suspend fun resolveShopClaims(
        context: Context,
        forceRefresh: Boolean = false
    ): ShopAuthClaims? {
        val user = currentUser(context) ?: return null
        return try {
            val token = user.getIdToken(forceRefresh).await()
            val shopId = token.claims["shopId"] as? String
            val role = token.claims["role"] as? String
            ShopAuthClaims(uid = user.uid, shopId = shopId, role = role)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CrashReporter.logBreadcrumb(TAG, "resolveShopClaims skipped: ${e.message}")
            null
        }
    }

    fun trackSignInSuccess(context: Context, uid: String?, role: String? = null) {
        logMetricEvent(
            context = context,
            eventName = FirebaseAnalytics.Event.LOGIN,
            params = Bundle().apply {
                putString(FirebaseAnalytics.Param.METHOD, "google")
                if (!role.isNullOrBlank()) putString("shop_role", role)
            }
        )
        runCatching {
            val analytics = getAnalyticsOrNull(context) ?: return@runCatching
            analytics.setUserId(uid)
            if (!role.isNullOrBlank()) {
                analytics.setUserProperty("shop_role", role)
            }
        }
    }

    fun trackSaleRecorded(
        context: Context,
        saleType: String,
        currency: String,
        amount: Double,
        profitAmount: Double,
        quantity: Int
    ) {
        logMetricEvent(
            context = context,
            eventName = "kasa_sale_recorded",
            params = Bundle().apply {
                putString(FirebaseAnalytics.Param.CURRENCY, currency)
                putDouble(FirebaseAnalytics.Param.VALUE, amount)
                putDouble("profit_amount", profitAmount)
                putString("sale_type", saleType)
                putLong(FirebaseAnalytics.Param.QUANTITY, quantity.toLong())
            }
        )
    }

    fun trackScanImport(context: Context, itemCount: Int, currency: String) {
        logMetricEvent(
            context = context,
            eventName = "kasa_scan_import",
            params = Bundle().apply {
                putLong("item_count", itemCount.toLong())
                putString(FirebaseAnalytics.Param.CURRENCY, currency)
            }
        )
    }

    fun trackInstallmentCollected(
        context: Context,
        currency: String,
        netAmount: Double,
        discountApplied: Double,
        earlyBirdApplied: Boolean
    ) {
        logMetricEvent(
            context = context,
            eventName = "kasa_installment_collected",
            params = Bundle().apply {
                putString(FirebaseAnalytics.Param.CURRENCY, currency)
                putDouble(FirebaseAnalytics.Param.VALUE, netAmount)
                putDouble("discount_applied", discountApplied)
                putString("early_bird", earlyBirdApplied.toString())
            }
        )
    }

    fun trackExpenseLogged(context: Context, currency: String, amount: Double) {
        logMetricEvent(
            context = context,
            eventName = "kasa_expense_logged",
            params = Bundle().apply {
                putString(FirebaseAnalytics.Param.CURRENCY, currency)
                putDouble(FirebaseAnalytics.Param.VALUE, amount)
            }
        )
    }

    fun trackCloudSync(
        context: Context,
        success: Boolean,
        syncedCount: Int,
        errorType: String? = null
    ) {
        logMetricEvent(
            context = context,
            eventName = "kasa_cloud_sync",
            params = Bundle().apply {
                putString("sync_status", if (success) "success" else "failure")
                putLong("synced_count", syncedCount.toLong())
                if (!errorType.isNullOrBlank()) putString("error_type", errorType.take(80))
            }
        )
    }

    fun trackCashDropEvent(
        context: Context,
        action: String,
        currency: String,
        amount: Double
    ) {
        logMetricEvent(
            context = context,
            eventName = "kasa_cash_drop",
            params = Bundle().apply {
                putString("drop_action", action)
                putString(FirebaseAnalytics.Param.CURRENCY, currency)
                putDouble(FirebaseAnalytics.Param.VALUE, amount)
            }
        )
    }

    private fun logMetricEvent(context: Context, eventName: String, params: Bundle) {
        CrashReporter.logBreadcrumb(TAG, "metric=$eventName")
        runCatching {
            getAnalyticsOrNull(context)?.logEvent(eventName, params)
        }
    }
}
